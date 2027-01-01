package io.github.daisukikaffuchino.hoshimi.userscript

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.daisukikaffuchino.hoshimi.data.db.dao.UserScriptDao
import io.github.daisukikaffuchino.hoshimi.data.db.entity.UserScriptEntity
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import kotlinx.coroutines.CoroutineScope
import io.github.daisukikaffuchino.hoshimi.routing.isHttpOrHttpsUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

data class LoadedUserScript(
    val entity: UserScriptEntity,
    val sourceCode: String,
    val matches: List<String>,
    val excludeMatches: List<String>,
    val includes: List<String>,
    val excludes: List<String>,
    val requires: List<String>,
    val resources: Map<String, String>,
    val requiredSources: List<String>,
    val resourceTexts: Map<String, String>,
    val resourceDataUrls: Map<String, String>,
    val effectiveRunAt: Int = entity.runAt,
    val compiledRules: CompiledUserScriptRules = CompiledUserScriptRules(matches, excludeMatches, includes, excludes)
) {
    fun matchesUrl(url: String): Boolean = compiledRules.matchesUrl(url)

    fun matchesOrigin(origin: String): Boolean = compiledRules.matchesOrigin(origin)
}

data class RegisteredMenuCommand(
    val commandId: String,
    val scriptId: String,
    val scriptName: String,
    val caption: String,
    val dispatchKey: String,
    val token: String
)

sealed interface ScriptUpdateCheckResult {
    data class UpdateAvailable(
        val script: UserScriptEntity,
        val currentVersion: String,
        val remoteVersion: String,
        val parsed: ParsedUserScript
    ) : ScriptUpdateCheckResult

    data class AlreadyLatest(val script: UserScriptEntity, val version: String) : ScriptUpdateCheckResult
    data class Failed(val script: UserScriptEntity) : ScriptUpdateCheckResult
}

data class ScriptBatchUpdateSummary(
    val updatedCount: Int,
    val latestCount: Int,
    val failedCount: Int
)

data class ScriptDependencyStatus(
    val label: String,
    val url: String,
    val isResource: Boolean,
    val isCached: Boolean,
    val isBuiltIn: Boolean
)

/**
 * Coordinates installed UserScripts, lock-free memory mirror of `GM_*` storage variables,
 * `.user.js` download + parse + install flow, `@require`/`@resource` caching, and per-tab menu commands.
 */
@Singleton
class UserScriptManager @Inject constructor(
    @param:ApplicationContext private val appContext: Context,
    private val preferences: BrowserPreferences,
    private val userScriptDao: UserScriptDao,
    private val storage: UserScriptStorage,
    private val okHttpClient: OkHttpClient
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val overridesMutex = Mutex()

    private val enabledScriptsRef = AtomicReference<List<LoadedUserScript>>(emptyList())
    private val _scriptsRevision = MutableStateFlow(0L)
    val scriptsRevision: StateFlow<Long> = _scriptsRevision.asStateFlow()
    // Hot memory mirror for synchronous GM_getValue / GM_listValues (zero blocking IO on JS thread).
    private val variableCache = ConcurrentHashMap<String, ConcurrentHashMap<String, String>>()
    // Active registered menu commands per tabId (`commandId -> RegisteredMenuCommand`).
    private val tabMenuCommands = ConcurrentHashMap<String, LinkedHashMap<String, RegisteredMenuCommand>>()

    init {
        scope.launch {
            seedBuiltInScriptsIfNeeded()
            reloadAllEnabled()
        }
    }

    private suspend fun seedBuiltInScriptsIfNeeded() {
        val parsed = UserScriptHeaderParser.parse(BuiltInUserScripts.DEVTOOLS_SCRIPT_SOURCE)
        val existing = userScriptDao.getScriptById(BuiltInUserScripts.DEVTOOLS_SCRIPT_ID)
        if (existing == null && parsed != null) {
            installScript(parsed, initialEnabled = false)
        }
        if (!preferences.isBuiltInDevToolsSeeded()) {
            preferences.markBuiltInDevToolsSeeded()
        }
    }

    fun observeAllScripts(): Flow<List<UserScriptEntity>> = userScriptDao.observeAllScripts()

    fun getMatchingScripts(url: String, runAt: Int): List<LoadedUserScript> {
        return enabledScriptsRef.get().filter { script ->
            script.effectiveRunAt == runAt && script.matchesUrl(url)
        }
    }

    fun getEnabledScripts(runAt: Int): List<LoadedUserScript> {
        return enabledScriptsRef.get().filter { script -> script.effectiveRunAt == runAt }
    }

    suspend fun readScriptSourceById(scriptId: String): Pair<UserScriptEntity, String>? =
        withContext(Dispatchers.IO) {
            val entity = userScriptDao.getScriptById(scriptId) ?: return@withContext null
            val source = storage.readScriptSource(entity.contentPath)
            entity to source
        }

    suspend fun saveEditedScript(
        parsed: ParsedUserScript,
        previousScriptId: String?
    ): UserScriptEntity = withContext(Dispatchers.IO) {
        if (previousScriptId != null && BuiltInUserScripts.isBuiltIn(previousScriptId)) {
            userScriptDao.getScriptById(previousScriptId)?.let { return@withContext it }
        }
        if (BuiltInUserScripts.isBuiltIn(parsed.scriptId)) {
            userScriptDao.getScriptById(parsed.scriptId)?.let { return@withContext it }
        }
        val oldEntity = previousScriptId?.let { userScriptDao.getScriptById(it) }
        val installed = installScript(parsed)
        if (previousScriptId != null && previousScriptId != parsed.scriptId) {
            if (oldEntity != null && !oldEntity.enabled) {
                setScriptEnabled(parsed.scriptId, false)
            }
            oldEntity?.userOverrides?.let { prevOverrides ->
                val newly = userScriptDao.getScriptById(parsed.scriptId)
                if (newly != null) {
                    userScriptDao.upsertScript(newly.copy(userOverrides = prevOverrides))
                }
            }
            deleteScript(previousScriptId)
        }
        userScriptDao.getScriptById(parsed.scriptId) ?: installed
    }

    fun decodeMatches(entity: UserScriptEntity): List<String> =
        decodeStringList(entity.matches) + decodeStringList(entity.includes)

    fun decodeExcludes(entity: UserScriptEntity): List<String> =
        decodeStringList(entity.excludeMatches) + decodeStringList(entity.excludes)

    suspend fun transformScriptOverrides(
        scriptId: String,
        transform: (UserScriptEntity, UserScriptOverrides) -> UserScriptOverrides
    ) = withContext(Dispatchers.IO) {
        overridesMutex.withLock {
            val current = userScriptDao.getScriptById(scriptId) ?: return@withLock
            val existing = UserScriptOverrides.fromJson(current.userOverrides)
            val updated = transform(current, existing)
            userScriptDao.upsertScript(
                current.copy(
                    userOverrides = updated.toJson(),
                    lastUpdatedAt = System.currentTimeMillis()
                )
            )
            reloadAllEnabled()
        }
    }

    suspend fun updateScriptOverrides(scriptId: String, overrides: UserScriptOverrides) =
        withContext(Dispatchers.IO) {
            overridesMutex.withLock {
                val current = userScriptDao.getScriptById(scriptId) ?: return@withLock
                userScriptDao.upsertScript(
                    current.copy(
                        userOverrides = overrides.toJson(),
                        lastUpdatedAt = System.currentTimeMillis()
                    )
                )
                reloadAllEnabled()
            }
        }

    suspend fun resetScriptOverrides(scriptId: String) = withContext(Dispatchers.IO) {
        overridesMutex.withLock {
            val current = userScriptDao.getScriptById(scriptId) ?: return@withLock
            userScriptDao.upsertScript(
                current.copy(
                    userOverrides = null,
                    lastUpdatedAt = System.currentTimeMillis()
                )
            )
            reloadAllEnabled()
        }
    }

    suspend fun getAllScriptsMatchingUrl(url: String): List<UserScriptEntity> =
        withContext(Dispatchers.IO) {
            userScriptDao.observeAllScripts().first().filter { entity ->
                val overrides = UserScriptOverrides.fromJson(entity.userOverrides)
                UserScriptUrlMatcher.matchesScript(
                    url = url,
                    matches = overrides.matchesOverride ?: decodeStringList(entity.matches),
                    excludeMatches = overrides.excludesOverride ?: decodeStringList(entity.excludeMatches),
                    includes = if (overrides.matchesOverride != null) emptyList() else decodeStringList(entity.includes),
                    excludes = if (overrides.excludesOverride != null) emptyList() else decodeStringList(entity.excludes)
                )
            }
        }

    fun findLoadedScript(scriptId: String): LoadedUserScript? =
        enabledScriptsRef.get().firstOrNull { it.entity.scriptId == scriptId }

    // region Lock-free in-memory GM_* storage (read synchronously from JS thread, flushed async on IO)
    fun getValueSync(scriptId: String, key: String): String? =
        variableCache[scriptId]?.get(key)

    fun listValuesSync(scriptId: String): List<String> =
        variableCache[scriptId]?.keys?.sorted().orEmpty()

    fun getValuesSync(scriptId: String, keys: List<String>?): Map<String, String> {
        val map = variableCache[scriptId] ?: return emptyMap()
        if (keys == null) return HashMap(map)
        val result = LinkedHashMap<String, String>()
        keys.forEach { k -> map[k]?.let { result[k] = it } }
        return result
    }

    fun setValue(scriptId: String, key: String, serializedValue: String) {
        val bucket = variableCache.computeIfAbsent(scriptId) { ConcurrentHashMap() }
        bucket[key] = serializedValue
        scope.launch {
            val (inlineVal, filePath) = storage.prepareVariableForDb(scriptId, key, serializedValue)
            userScriptDao.upsertVariable(scriptId, key, inlineVal, filePath)
        }
    }

    fun deleteValue(scriptId: String, key: String) {
        variableCache[scriptId]?.remove(key)
        scope.launch {
            userScriptDao.deleteVariable(scriptId, key)
            storage.deleteVariableFile(scriptId, key)
        }
    }
    // endregion

    // region Per-tab GM_registerMenuCommand
    fun registerMenuCommand(tabId: String, command: RegisteredMenuCommand) {
        val bucket = tabMenuCommands.computeIfAbsent(tabId) { LinkedHashMap() }
        synchronized(bucket) {
            bucket[command.commandId] = command
        }
    }

    fun unregisterMenuCommand(tabId: String, commandId: String) {
        val bucket = tabMenuCommands[tabId] ?: return
        synchronized(bucket) {
            bucket.remove(commandId)
        }
    }

    fun getMenuCommandsForTab(tabId: String): List<RegisteredMenuCommand> {
        val bucket = tabMenuCommands[tabId] ?: return emptyList()
        return synchronized(bucket) { bucket.values.toList() }
    }

    fun clearMenuCommandsForTab(tabId: String) {
        tabMenuCommands.remove(tabId)
    }
    // endregion

    suspend fun fetchAndParseFromUrl(url: String): ParsedUserScript? = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim()
        if (!cleanUrl.isHttpOrHttpsUrl()) {
            return@withContext null
        }
        val body = runCatching {
            val req = Request.Builder().url(cleanUrl).get().build()
            val client = okHttpClient.newBuilder()
                .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val bytes = readBoundedBytes(resp.body.byteStream(), MAX_DEP_BYTES) ?: return@use null
                String(bytes, Charsets.UTF_8)
            }
        }.getOrNull() ?: return@withContext null

        UserScriptHeaderParser.parse(body, fallbackUrl = cleanUrl)
    }

    suspend fun installScript(
        parsed: ParsedUserScript,
        initialEnabled: Boolean = true
    ): UserScriptEntity = withContext(Dispatchers.IO) {
        val existing = userScriptDao.getScriptById(parsed.scriptId)
        val contentPath = storage.writeScriptSource(parsed.scriptId, parsed.rawSource)
        val now = System.currentTimeMillis()

        val entity = UserScriptEntity(
            id = existing?.id ?: 0L,
            scriptId = parsed.scriptId,
            name = parsed.name,
            version = parsed.version,
            contentPath = contentPath,
            matches = encodeStringList(parsed.matches),
            excludeMatches = encodeStringList(parsed.excludeMatches),
            includes = encodeStringList(parsed.includes),
            excludes = encodeStringList(parsed.excludes),
            runAt = parsed.runAt,
            requires = encodeStringList(parsed.requires),
            resources = encodeStringMap(parsed.resources),
            enabled = existing?.enabled ?: initialEnabled,
            flags = if (parsed.noFrames) FLAG_NO_FRAMES else 0,
            grant = parsed.grantMask,
            iconUrl = parsed.iconUrl,
            homepageUrl = parsed.homepageUrl,
            supportUrl = parsed.supportUrl,
            downloadUrl = parsed.downloadUrl,
            userOverrides = existing?.userOverrides,
            lastUpdatedAt = now,
            createdAt = existing?.createdAt ?: now
        )
        userScriptDao.upsertScript(entity)

        // Prefetch external @require / @resource assets best-effort.
        parsed.requires.forEach { prefetchDependency(it) }
        parsed.resources.values.forEach { prefetchDependency(it) }

        reloadAllEnabled()
        userScriptDao.getScriptById(parsed.scriptId) ?: entity
    }

    suspend fun setScriptEnabled(scriptId: String, enabled: Boolean) = withContext(Dispatchers.IO) {
        val current = userScriptDao.getScriptById(scriptId) ?: return@withContext
        userScriptDao.upsertScript(
            current.copy(enabled = enabled, lastUpdatedAt = System.currentTimeMillis())
        )
        reloadAllEnabled()
    }

    suspend fun deleteScript(scriptId: String) = withContext(Dispatchers.IO) {
        if (BuiltInUserScripts.isBuiltIn(scriptId)) return@withContext
        val current = userScriptDao.getScriptById(scriptId)
        val vars = userScriptDao.getVariablesForScript(scriptId)
        userScriptDao.deleteScriptById(scriptId) // ON DELETE CASCADE deletes variables rows
        storage.deleteScriptSource(current?.contentPath)
        storage.deleteAllVariableFiles(vars.map { it.valueFilePath })
        variableCache.remove(scriptId)
        reloadAllEnabled()
    }

    suspend fun reloadAllEnabled() = withContext(Dispatchers.IO) {
        val enabledEntities = userScriptDao.observeEnabledScripts().first()
        val loaded = ArrayList<LoadedUserScript>(enabledEntities.size)

        for (entity in enabledEntities) {
            val source = storage.readScriptSource(entity.contentPath)
            if (source.isBlank()) continue

            val requires = decodeStringList(entity.requires)
            val resources = decodeStringMap(entity.resources)
            val reqSources = requires.mapNotNull {
                BuiltInUserScripts.resolveBuiltInRequire(appContext, it)
                    ?: storage.readCachedDependencyText(it)
            }
            val resTexts = LinkedHashMap<String, String>()
            val resDataUrls = LinkedHashMap<String, String>()
            resources.forEach { (resName, resUrl) ->
                storage.readCachedDependencyBytes(resUrl)?.let { bytes ->
                    resTexts[resName] = String(bytes, Charsets.UTF_8)
                    val mime = guessResourceMime(resUrl)
                    resDataUrls[resName] = "data:$mime;base64,${Base64.getEncoder().encodeToString(bytes)}"
                }
            }

            // Preload variables into memory mirror for lock-free synchronous GM_getValue().
            val vars = userScriptDao.getVariablesForScript(entity.scriptId)
            val bucket = ConcurrentHashMap<String, String>(vars.size)
            vars.forEach { row ->
                storage.readVariableValue(row)?.let { bucket[row.name] = it }
            }
            variableCache[entity.scriptId] = bucket

            val overrides = UserScriptOverrides.fromJson(entity.userOverrides)
            val effectiveMatches = overrides.matchesOverride ?: decodeStringList(entity.matches)
            val effectiveIncludes = if (overrides.matchesOverride != null) emptyList() else decodeStringList(entity.includes)
            val effectiveExcludeMatches = overrides.excludesOverride ?: decodeStringList(entity.excludeMatches)
            val effectiveExcludes = if (overrides.excludesOverride != null) emptyList() else decodeStringList(entity.excludes)
            val effectiveRunAt = overrides.runAtOverride ?: entity.runAt

            loaded += LoadedUserScript(
                entity = entity,
                sourceCode = source,
                matches = effectiveMatches,
                excludeMatches = effectiveExcludeMatches,
                includes = effectiveIncludes,
                excludes = effectiveExcludes,
                requires = requires,
                resources = resources,
                requiredSources = reqSources,
                resourceTexts = resTexts,
                resourceDataUrls = resDataUrls,
                effectiveRunAt = effectiveRunAt
            )
        }
        enabledScriptsRef.set(loaded)
        _scriptsRevision.value += 1L
    }

    suspend fun checkScriptUpdate(script: UserScriptEntity): ScriptUpdateCheckResult =
        withContext(Dispatchers.IO) {
            if (BuiltInUserScripts.isBuiltIn(script.scriptId)) {
                return@withContext ScriptUpdateCheckResult.AlreadyLatest(script, script.version ?: "1.0")
            }
            val currentSource = storage.readScriptSource(script.contentPath)
            val parsedLocal = UserScriptHeaderParser.parse(currentSource)
            val updateCheckUrl = parsedLocal?.updateUrl?.takeIf { it.isHttpOrHttpsUrl() }
                ?: script.downloadUrl?.takeIf { it.isHttpOrHttpsUrl() }
                ?: return@withContext ScriptUpdateCheckResult.Failed(script)
            val fullDownloadUrl = parsedLocal?.downloadUrl?.takeIf { it.isHttpOrHttpsUrl() }
                ?: script.downloadUrl?.takeIf { it.isHttpOrHttpsUrl() }
            val metaParsed = fetchAndParseFromUrl(updateCheckUrl)
                ?: return@withContext ScriptUpdateCheckResult.Failed(script)
            val currentVer = script.version?.takeIf { it.isNotBlank() } ?: "1.0"
            if (ScriptVersionComparator.isNewer(metaParsed.version, currentVer)) {
                val resolvedDownloadUrl = metaParsed.downloadUrl?.takeIf { it.isHttpOrHttpsUrl() }
                    ?: fullDownloadUrl
                val remoteParsed = if (resolvedDownloadUrl != null && resolvedDownloadUrl != updateCheckUrl) {
                    fetchAndParseFromUrl(resolvedDownloadUrl)
                        ?: return@withContext ScriptUpdateCheckResult.Failed(script)
                } else {
                    metaParsed
                }
                ScriptUpdateCheckResult.UpdateAvailable(
                    script = script,
                    currentVersion = currentVer,
                    remoteVersion = remoteParsed.version,
                    parsed = remoteParsed
                )
            } else {
                ScriptUpdateCheckResult.AlreadyLatest(script, currentVer)
            }
        }

    suspend fun applyScriptUpdate(
        existing: UserScriptEntity,
        remoteParsed: ParsedUserScript
    ): UserScriptEntity = withContext(Dispatchers.IO) {
        val patched = remoteParsed.copy(
            scriptId = existing.scriptId,
            downloadUrl = remoteParsed.downloadUrl ?: existing.downloadUrl,
            updateUrl = remoteParsed.updateUrl ?: existing.downloadUrl
        )
        installScript(patched, initialEnabled = existing.enabled)
    }

    suspend fun checkAndUpdateAllScripts(): ScriptBatchUpdateSummary = withContext(Dispatchers.IO) {
        val candidates = userScriptDao.observeAllScripts().first().filter { entity ->
            !BuiltInUserScripts.isBuiltIn(entity.scriptId) &&
                !entity.downloadUrl.isNullOrBlank() &&
                entity.downloadUrl.isHttpOrHttpsUrl()
        }
        var updated = 0
        var latest = 0
        var failed = 0
        for (script in candidates) {
            when (val res = checkScriptUpdate(script)) {
                is ScriptUpdateCheckResult.UpdateAvailable -> {
                    applyScriptUpdate(res.script, res.parsed)
                    updated++
                }
                is ScriptUpdateCheckResult.AlreadyLatest -> latest++
                is ScriptUpdateCheckResult.Failed -> failed++
            }
        }
        ScriptBatchUpdateSummary(updated, latest, failed)
    }

    fun inspectDependencies(script: UserScriptEntity): List<ScriptDependencyStatus> {
        val result = ArrayList<ScriptDependencyStatus>()
        decodeStringList(script.requires).forEach { reqUrl ->
            val isBuiltIn = BuiltInUserScripts.resolveBuiltInRequire(appContext, reqUrl) != null
            val isCached = isBuiltIn || storage.readCachedDependencyBytes(reqUrl) != null
            val shortName = reqUrl.substringBefore('?').substringAfterLast('/').ifBlank { reqUrl }
            result += ScriptDependencyStatus(
                label = shortName,
                url = reqUrl,
                isResource = false,
                isCached = isCached,
                isBuiltIn = isBuiltIn
            )
        }
        decodeStringMap(script.resources).forEach { (resName, resUrl) ->
            val isCached = storage.readCachedDependencyBytes(resUrl) != null
            result += ScriptDependencyStatus(
                label = resName,
                url = resUrl,
                isResource = true,
                isCached = isCached,
                isBuiltIn = false
            )
        }
        return result
    }

    suspend fun redownloadDependency(url: String): Boolean = withContext(Dispatchers.IO) {
        if (!url.isHttpOrHttpsUrl()) return@withContext false
        val ok = runCatching {
            val req = Request.Builder().url(url).get().build()
            val client = okHttpClient.newBuilder()
                .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use false
                val bytes = readBoundedBytes(resp.body.byteStream(), MAX_DEP_BYTES) ?: return@use false
                storage.writeCachedDependency(url, bytes)
                true
            }
        }.getOrDefault(false)
        if (ok) reloadAllEnabled()
        ok
    }

    suspend fun excludeDomainForScript(scriptId: String, domain: String): Boolean {
        val cleanDomain = domain.trim().lowercase()
        if (cleanDomain.isEmpty()) return false
        val pattern = "*://$cleanDomain/*"
        var added = false
        transformScriptOverrides(scriptId) { entity, ov ->
            val base = ov.excludesOverride ?: decodeExcludes(entity)
            if (pattern in base) {
                ov
            } else {
                added = true
                ov.copy(excludesOverride = base + pattern)
            }
        }
        return added
    }

    private fun prefetchDependency(url: String) {
        if (!url.isHttpOrHttpsUrl()) {
            return
        }
        if (storage.readCachedDependencyBytes(url) != null) return
        runCatching {
            val req = Request.Builder().url(url).get().build()
            val client = okHttpClient.newBuilder()
                .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val bytes = readBoundedBytes(resp.body.byteStream(), MAX_DEP_BYTES)
                    if (bytes != null) {
                        storage.writeCachedDependency(url, bytes)
                    }
                }
            }
        }
    }

    private fun readBoundedBytes(input: java.io.InputStream, maxBytes: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun encodeStringList(list: List<String>): String? =
        if (list.isEmpty()) null else JSONArray(list).toString()

    private fun decodeStringList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { arr.optString(it, "") }.filter { it.isNotEmpty() }
        }.getOrDefault(emptyList())
    }

    private fun encodeStringMap(map: Map<String, String>): String? {
        if (map.isEmpty()) return null
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        return obj.toString()
    }

    private fun decodeStringMap(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val result = LinkedHashMap<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                result[k] = obj.optString(k, "")
            }
            result
        }.getOrDefault(emptyMap())
    }

    private fun guessResourceMime(url: String): String {
        val lower = url.substringBefore('?').lowercase()
        return when {
            lower.endsWith(".css") -> "text/css"
            lower.endsWith(".json") -> "application/json"
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> "image/jpeg"
            lower.endsWith(".svg") -> "image/svg+xml"
            else -> "text/plain"
        }
    }

    companion object {
        const val FLAG_NO_FRAMES = 1 shl 0
        private const val MAX_DEP_BYTES = 4 * 1024 * 1024 // 4 MB cap per @require/@resource
    }
}
