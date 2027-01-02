package io.github.daisukikaffuchino.hoshimi.backup

import android.content.Context
import android.net.Uri
import android.webkit.WebView
import androidx.room.withTransaction
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.daisukikaffuchino.hoshimi.BuildConfig
import io.github.daisukikaffuchino.hoshimi.adblock.AdBlockManager
import io.github.daisukikaffuchino.hoshimi.data.db.HoshimiDatabase
import io.github.daisukikaffuchino.hoshimi.data.db.dao.BookmarkDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.SettingRecordDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.SiteConfDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.UserScriptDao
import io.github.daisukikaffuchino.hoshimi.data.db.entity.BookmarkFolderEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.BookmarkItemEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.SettingRecordEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.SiteConfEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.UserScriptEntity
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import io.github.daisukikaffuchino.hoshimi.library.BookmarkUrlNormalizer
import io.github.daisukikaffuchino.hoshimi.network.ProxyConfig
import io.github.daisukikaffuchino.hoshimi.network.ProxyManager
import io.github.daisukikaffuchino.hoshimi.routing.RoutingFastPrefsCache
import io.github.daisukikaffuchino.hoshimi.routing.isHttpOrHttpsUrl
import io.github.daisukikaffuchino.hoshimi.settings.AppNightModeHelper
import io.github.daisukikaffuchino.hoshimi.ui.NipponThemeColors
import io.github.daisukikaffuchino.hoshimi.userscript.UserScriptManager
import io.github.daisukikaffuchino.hoshimi.userscript.UserScriptStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

data class RestoreResult(
    val bookmarksRestored: Int = 0,
    val foldersRestored: Int = 0,
    val siteConfsRestored: Int = 0,
    val scriptsRestored: Int = 0,
    val customAdRulesRestored: Int = 0,
    val adSubscriptionsRestored: Int = 0,
    val prefsRestored: Boolean = false,
    val skipped: Int = 0,
    val conflicts: Int = 0
)

/**
 * Pure local SAF `.zip` full backup and transactional restore manager.
 * Backs up:
 * - Bookmark folders & items (`bookmarks.json`, single-level folders with same-name merge)
 * - Per-site `conf` overrides (`site_conf.json`)
 * - Full DataStore global preferences (`preferences.json`)
 * - UserScripts metadata + script source files + variables (`scripts/`)
 * - Custom / marked ad-block rules (`adblock_custom_rules.json`)
 * - Ad-block filter list subscriptions (`adblock_subscriptions.json`)
 */
@Singleton
class ZipBackupManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val database: HoshimiDatabase,
    private val bookmarkDao: BookmarkDao,
    private val siteConfDao: SiteConfDao,
    private val settingRecordDao: SettingRecordDao,
    private val userScriptDao: UserScriptDao,
    private val userScriptStorage: UserScriptStorage,
    private val userScriptManager: UserScriptManager,
    private val adBlockManager: AdBlockManager,
    private val proxyManager: ProxyManager,
    private val preferences: BrowserPreferences
) {
    private data class StagedVariableRestore(
        val key: String,
        val inlineValue: String?,
        val filePath: String?
    )

    private data class StagedScriptRestore(
        val scriptId: String,
        val name: String,
        val version: String?,
        val contentPath: String,
        val matches: String?,
        val excludeMatches: String?,
        val includes: String?,
        val excludes: String?,
        val runAt: Int,
        val requires: String?,
        val resources: String?,
        val enabled: Boolean,
        val flags: Int,
        val grant: Long,
        val downloadUrl: String?,
        val userOverrides: String?,
        val variables: List<StagedVariableRestore>
    )

    suspend fun exportToUri(targetUri: Uri, password: CharArray): Boolean = withContext(Dispatchers.IO) {
        context.contentResolver.openOutputStream(targetUri, "w")?.use { os ->
            exportToStream(os, password)
            true
        } ?: false
    }

    suspend fun exportToStream(outputStream: OutputStream, password: CharArray) = withContext(Dispatchers.IO) {
        require(password.isNotEmpty()) { "Backup ZIP password must not be empty" }
        val folders = bookmarkDao.getAllFolders()
        val items = bookmarkDao.getAllItems()
        val siteConfs = siteConfDao.getAll()
        val prefsJson = preferences.exportBackupJson()
        val customRules = settingRecordDao.getByType(AdBlockManager.TYPE_ADBLOCK_CUSTOM_RULE)
        val subscriptions = settingRecordDao.getByType(AdBlockManager.TYPE_ADBLOCK_SUBSCRIPTION)
        val scripts = userScriptDao.getAllScripts()

        val zipEntries = LinkedHashMap<String, ByteArray>()
        fun putText(entryName: String, content: String) {
            zipEntries[entryName] = content.toByteArray(Charsets.UTF_8)
        }

        putText(
            ENTRY_MANIFEST,
            JSONObject().apply {
                put("format", FORMAT_ID)
                put("appVersion", BuildConfig.VERSION_NAME)
                put("createdAt", System.currentTimeMillis())
            }.toString(2)
        )

        // 1. Bookmarks (single-level folders + items)
        val bookmarksJson = JSONObject().apply {
            put("folders", JSONArray().apply {
                folders.forEach { f ->
                    put(JSONObject().apply {
                        put("id", f.id)
                        put("title", f.title)
                        put("ordering", f.ordering)
                        put("createdAt", f.createdAt)
                        put("lastUpdatedAt", f.lastUpdatedAt)
                    })
                }
            })
            put("items", JSONArray().apply {
                items.forEach { it ->
                    put(JSONObject().apply {
                        put("id", it.id)
                        put("url", it.url)
                        put("title", it.title)
                        put("folderId", it.folderId ?: JSONObject.NULL)
                        put("ordering", it.ordering)
                        put("createdAt", it.createdAt)
                        put("lastUpdatedAt", it.lastUpdatedAt)
                        put("pinnedToHome", it.pinnedToHome)
                    })
                }
            })
        }
        putText(ENTRY_BOOKMARKS, bookmarksJson.toString(2))

        // 2. Site configs
        val confArr = JSONArray()
        siteConfs.forEach { c ->
            confArr.put(JSONObject().apply {
                put("domain", c.domain)
                put("data", c.data)
            })
        }
        putText(ENTRY_SITE_CONF, confArr.toString(2))

        // 3. Full typed DataStore preferences
        putText(ENTRY_PREFERENCES, prefsJson.toString(2))

        // 4. Custom & marked ad-block rules
        val rulesArr = JSONArray()
        customRules.forEach { r ->
            rulesArr.put(JSONObject().apply {
                put("title", r.title)
                put("content", r.content)
                put("note", r.note ?: JSONObject.NULL)
            })
        }
        putText(ENTRY_ADBLOCK_RULES, rulesArr.toString(2))

        // 5. Ad-block filter subscriptions
        val subsArr = JSONArray()
        subscriptions.forEach { sub ->
            subsArr.put(JSONObject().apply {
                put("title", sub.title)
                put("content", sub.content)
                put("flag", sub.flag)
            })
        }
        putText(ENTRY_ADBLOCK_SUBSCRIPTIONS, subsArr.toString(2))

        // 6. UserScripts + source files + variables
        val scriptsArr = JSONArray()
        for (script in scripts) {
            val safeId = sanitizeScriptId(script.scriptId)
            val sourceEntry = "scripts/$safeId.user.js"
            val varsEntry = "scripts/vars_$safeId.json"
            val sourceCode = userScriptStorage.readScriptSource(script.contentPath)
            putText(sourceEntry, sourceCode)

            val vars = userScriptDao.getVariablesForScript(script.scriptId)
            val varsObj = JSONObject()
            for (v in vars) {
                val value = userScriptStorage.readVariableValue(v)
                if (value != null) varsObj.put(v.name, value)
            }
            putText(varsEntry, varsObj.toString())

            scriptsArr.put(JSONObject().apply {
                put("scriptId", script.scriptId)
                put("name", script.name)
                put("version", script.version ?: JSONObject.NULL)
                put("runAt", script.runAt)
                put("grant", script.grant)
                put("matches", script.matches ?: JSONObject.NULL)
                put("excludeMatches", script.excludeMatches ?: JSONObject.NULL)
                put("includes", script.includes ?: JSONObject.NULL)
                put("excludes", script.excludes ?: JSONObject.NULL)
                put("requires", script.requires ?: JSONObject.NULL)
                put("resources", script.resources ?: JSONObject.NULL)
                put("enabled", script.enabled)
                put("flags", script.flags)
                put("downloadUrl", script.downloadUrl ?: JSONObject.NULL)
                put("userOverrides", script.userOverrides ?: JSONObject.NULL)
                put("sourceEntry", sourceEntry)
                put("varsEntry", varsEntry)
            })
        }
        putText(ENTRY_SCRIPTS_INDEX, scriptsArr.toString(2))

        EncryptedZipArchive.writeEncryptedZip(
            output = outputStream,
            entries = zipEntries,
            password = password
        )
    }

    suspend fun validateArchiveForRestore(sourceUri: Uri) = withContext(Dispatchers.IO) {
        val bytes = context.contentResolver.openInputStream(sourceUri)?.use { input ->
            EncryptedZipArchive.readBoundedBytes(input)
        } ?: throw InvalidZipArchiveException("Unable to open backup stream")
        EncryptedZipArchive.validateEncryptedArchive(bytes)
    }

    suspend fun restoreFromUri(sourceUri: Uri, password: CharArray): RestoreResult =
        withContext(Dispatchers.IO) {
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                restoreFromStream(input, password)
            } ?: throw InvalidZipArchiveException("Unable to open backup stream")
        }

    suspend fun restoreFromStream(
        inputStream: InputStream,
        password: CharArray
    ): RestoreResult = withContext(Dispatchers.IO) {
        val archiveBytes = EncryptedZipArchive.readBoundedBytes(inputStream)
        val rawEntries = EncryptedZipArchive.readEntries(archiveBytes, password)
        val entries = LinkedHashMap<String, String>(rawEntries.size)
        rawEntries.forEach { (k, v) -> entries[k] = String(v, Charsets.UTF_8) }

        val manifestObj = entries[ENTRY_MANIFEST]?.let { runCatching { JSONObject(it) }.getOrNull() }
        if (manifestObj == null || manifestObj.optString("format") != FORMAT_ID) {
            throw InvalidZipArchiveException("Not a valid Hoshimi backup archive")
        }

        // Phase 1: Parse and validate all JSON payloads BEFORE touching disk files or Room tables.
        val bookmarksObj = entries[ENTRY_BOOKMARKS]?.let(::JSONObject)
        val siteConfArr = entries[ENTRY_SITE_CONF]?.let(::JSONArray)
        val scriptsIndexArr = entries[ENTRY_SCRIPTS_INDEX]?.let(::JSONArray)
        val prefsObj = entries[ENTRY_PREFERENCES]?.let(::JSONObject)
        val customRulesArr = entries[ENTRY_ADBLOCK_RULES]?.let(::JSONArray)
        val subscriptionsArr = entries[ENTRY_ADBLOCK_SUBSCRIPTIONS]?.let(::JSONArray)

        val parsedScriptVars = HashMap<String, Map<String, String>>()
        if (scriptsIndexArr != null) {
            for (i in 0 until scriptsIndexArr.length()) {
                val s = scriptsIndexArr.optJSONObject(i) ?: continue
                val varsEntry = s.optString("varsEntry")
                val varsRaw = entries[varsEntry] ?: continue
                val varsObj = JSONObject(varsRaw)
                val map = LinkedHashMap<String, String>()
                val keys = varsObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    map[k] = varsObj.optString(k, "")
                }
                parsedScriptVars[varsEntry] = map
            }
        }

        var foldersRestored = 0
        var bookmarksRestored = 0
        var siteConfsRestored = 0
        var scriptsRestored = 0
        var customAdRulesRestored = 0
        var subscriptionsRestored = 0
        var prefsRestored = false
        var skipped = 0
        var conflicts = 0

        // Phase 2: Stage UserScript source & variable files on disk outside the DB transaction.
        val stagedScripts = ArrayList<StagedScriptRestore>()
        if (scriptsIndexArr != null) {
            for (i in 0 until scriptsIndexArr.length()) {
                val s = scriptsIndexArr.optJSONObject(i) ?: continue
                val scriptId = s.optString("scriptId").trim()
                val sourceEntry = s.optString("sourceEntry")
                val sourceCode = entries[sourceEntry].orEmpty()
                if (scriptId.isEmpty() || sourceCode.isEmpty()) {
                    skipped++
                    continue
                }
                val contentPath = userScriptStorage.writeScriptSource(scriptId, sourceCode)
                val varsEntry = s.optString("varsEntry")
                val stagedVars = parsedScriptVars[varsEntry].orEmpty().map { (k, v) ->
                    val (inlineVal, filePath) = userScriptStorage.prepareVariableForDb(scriptId, k, v)
                    StagedVariableRestore(key = k, inlineValue = inlineVal, filePath = filePath)
                }
                stagedScripts += StagedScriptRestore(
                    scriptId = scriptId,
                    name = s.optString("name", scriptId),
                    version = s.optNullableNonBlank("version"),
                    contentPath = contentPath,
                    matches = s.optNullableNonBlank("matches"),
                    excludeMatches = s.optNullableNonBlank("excludeMatches"),
                    includes = s.optNullableNonBlank("includes"),
                    excludes = s.optNullableNonBlank("excludes"),
                    runAt = s.optInt("runAt", 0),
                    requires = s.optNullableNonBlank("requires"),
                    resources = s.optNullableNonBlank("resources"),
                    enabled = s.optBoolean("enabled", true),
                    flags = s.optInt("flags", 0),
                    grant = s.optLong("grant", 0L),
                    downloadUrl = s.optNullableNonBlank("downloadUrl"),
                    userOverrides = s.optNullableNonBlank("userOverrides"),
                    variables = stagedVars
                )
            }
        }

        // Phase 3: Pure Room database transaction.
        database.withTransaction {
            // 1. Restore bookmarks (flat single-level folders; merge same-name folders into existing IDs)
            if (bookmarksObj != null) {
                val existingFolders = bookmarkDao.getAllFolders()
                val titleToFolderId = HashMap<String, String>(existingFolders.size * 2 + 8)
                val validFolderIds = HashSet<String>(existingFolders.size * 2 + 8)
                existingFolders.forEach { folder ->
                    titleToFolderId[folder.title.trim().lowercase()] = folder.id
                    validFolderIds += folder.id
                }

                val backupFolderIdMap = HashMap<String, String>()
                val foldersArr = bookmarksObj.optJSONArray("folders") ?: JSONArray()
                for (i in 0 until foldersArr.length()) {
                    val f = foldersArr.optJSONObject(i) ?: continue
                    val id = f.optString("id").trim()
                    val title = f.optString("title").trim()
                    if (id.isEmpty() || title.isEmpty()) continue
                    val lowerTitle = title.lowercase()
                    val existingId = titleToFolderId[lowerTitle]
                    if (existingId != null) {
                        backupFolderIdMap[id] = existingId
                        if (existingId != id) conflicts++
                        continue
                    }
                    bookmarkDao.upsertFolder(
                        BookmarkFolderEntity(
                            id = id,
                            title = title,
                            parentFolderId = null,
                            ordering = f.optInt("ordering", existingFolders.size + foldersRestored),
                            createdAt = f.optLong("createdAt", System.currentTimeMillis()),
                            lastUpdatedAt = f.optLong("lastUpdatedAt", System.currentTimeMillis())
                        )
                    )
                    titleToFolderId[lowerTitle] = id
                    validFolderIds += id
                    backupFolderIdMap[id] = id
                    foldersRestored++
                }

                val existingCanonical = bookmarkDao.getAllItems()
                    .mapTo(HashSet()) { BookmarkUrlNormalizer.canonicalKey(it.url) }
                val itemsArr = bookmarksObj.optJSONArray("items") ?: JSONArray()
                for (i in 0 until itemsArr.length()) {
                    val item = itemsArr.optJSONObject(i) ?: continue
                    val url = item.optString("url").trim()
                    if (url.isEmpty()) {
                        skipped++
                        continue
                    }
                    val canonical = BookmarkUrlNormalizer.canonicalKey(url)
                    if (canonical.isNotEmpty() && !existingCanonical.add(canonical)) {
                        conflicts++
                        continue
                    }
                    val rawFolderId = item.optNullableNonBlank("folderId")
                    val resolvedFolderId = rawFolderId?.let { backupFolderIdMap[it] ?: it.takeIf { id -> id in validFolderIds } }
                    bookmarkDao.upsertItem(
                        BookmarkItemEntity(
                            id = item.optString("id"),
                            url = url,
                            title = item.optString("title", url),
                            folderId = resolvedFolderId,
                            ordering = item.optInt("ordering", i),
                            createdAt = item.optLong("createdAt", System.currentTimeMillis()),
                            lastUpdatedAt = item.optLong("lastUpdatedAt", System.currentTimeMillis()),
                            pinnedToHome = item.optBoolean("pinnedToHome", false)
                        )
                    )
                    bookmarksRestored++
                }
            }

            // 2. Restore site configs
            if (siteConfArr != null) {
                for (i in 0 until siteConfArr.length()) {
                    val c = siteConfArr.optJSONObject(i) ?: continue
                    val domain = c.optString("domain").trim().lowercase()
                    val dataJson = c.optString("data")
                    if (domain.isNotEmpty() && dataJson.isNotEmpty()) {
                        siteConfDao.upsert(SiteConfEntity(domain = domain, data = dataJson))
                        siteConfsRestored++
                    }
                }
            }

            // 3. Restore staged UserScripts + variables
            val now = System.currentTimeMillis()
            for (staged in stagedScripts) {
                val existing = userScriptDao.getScriptById(staged.scriptId)
                if (existing != null) conflicts++
                userScriptDao.upsertScript(
                    UserScriptEntity(
                        id = existing?.id ?: 0L,
                        scriptId = staged.scriptId,
                        name = staged.name,
                        version = staged.version,
                        contentPath = staged.contentPath,
                        matches = staged.matches,
                        excludeMatches = staged.excludeMatches,
                        includes = staged.includes,
                        excludes = staged.excludes,
                        runAt = staged.runAt,
                        requires = staged.requires,
                        resources = staged.resources,
                        enabled = staged.enabled,
                        flags = staged.flags,
                        grant = staged.grant,
                        downloadUrl = staged.downloadUrl,
                        userOverrides = staged.userOverrides,
                        lastUpdatedAt = now,
                        createdAt = existing?.createdAt ?: now
                    )
                )
                for (v in staged.variables) {
                    userScriptDao.upsertVariable(staged.scriptId, v.key, v.inlineValue, v.filePath)
                }
                scriptsRestored++
            }

            // 4. Restore ad-block filter subscriptions (deduplicated by normalized URL)
            if (subscriptionsArr != null) {
                val existingSubUrls = settingRecordDao.getByType(AdBlockManager.TYPE_ADBLOCK_SUBSCRIPTION)
                    .mapTo(HashSet()) { AdBlockManager.normalizeSubscriptionUrl(it.content) }
                for (i in 0 until subscriptionsArr.length()) {
                    val subObj = subscriptionsArr.optJSONObject(i) ?: continue
                    val rawUrl = subObj.optString("content").trim()
                    if (!rawUrl.isHttpOrHttpsUrl()) {
                        skipped++
                        continue
                    }
                    val normalizedUrl = AdBlockManager.normalizeSubscriptionUrl(rawUrl)
                    if (!existingSubUrls.add(normalizedUrl)) {
                        conflicts++
                        continue
                    }
                    val title = subObj.optString("title").trim().ifBlank { rawUrl }
                    val flag = subObj.optInt("flag", 0) and AdBlockManager.FLAG_DISABLED
                    settingRecordDao.upsert(
                        SettingRecordEntity(
                            title = title,
                            content = rawUrl,
                            note = null,
                            flag = flag,
                            type = AdBlockManager.TYPE_ADBLOCK_SUBSCRIPTION,
                            createdAt = now,
                            updatedAt = now
                        )
                    )
                    subscriptionsRestored++
                }
            }

            // 5. Restore custom ad-block rules (batch insert inside transaction)
            if (customRulesArr != null) {
                val existingRules = settingRecordDao.getByType(AdBlockManager.TYPE_ADBLOCK_CUSTOM_RULE)
                    .mapTo(HashSet()) { it.content.trim() }
                for (i in 0 until customRulesArr.length()) {
                    val r = customRulesArr.optJSONObject(i) ?: continue
                    val ruleText = r.optString("content").trim()
                    if (ruleText.isEmpty()) continue
                    if (!existingRules.add(ruleText)) {
                        conflicts++
                    } else {
                        val label = r.optString("title").trim().ifBlank { ruleText.take(48) }
                        settingRecordDao.upsert(
                            SettingRecordEntity(
                                title = label,
                                content = ruleText,
                                type = AdBlockManager.TYPE_ADBLOCK_CUSTOM_RULE,
                                createdAt = now,
                                updatedAt = now
                            )
                        )
                        customAdRulesRestored++
                    }
                }
            }
        }

        // Phase 4: Restore full DataStore preferences & sync fast caches + engines once.
        if (prefsObj != null) {
            val restoredSnapshot = preferences.restoreBackupJson(prefsObj)
            NipponThemeColors.saveCachedId(context, restoredSnapshot.themeColorId)
            RoutingFastPrefsCache.save(
                context = context,
                disableCustomTabs = restoredSnapshot.disableCustomTabs,
                defaultSearchEngineUrl = restoredSnapshot.defaultSearchEngineUrl
            )
            withContext(Dispatchers.Main) {
                proxyManager.apply(ProxyConfig.parse(restoredSnapshot.customProxySpec))
                AppNightModeHelper.apply(context, restoredSnapshot.nightMode)
                WebView.setWebContentsDebuggingEnabled(restoredSnapshot.webDebuggingEnabled)
            }
            prefsRestored = true
        }

        if (customAdRulesRestored > 0 || subscriptionsRestored > 0 || prefsRestored) {
            adBlockManager.reloadRules()
        }
        if (scriptsRestored > 0 || prefsRestored) {
            userScriptManager.reloadAllEnabled()
        }

        RestoreResult(
            bookmarksRestored = bookmarksRestored,
            foldersRestored = foldersRestored,
            siteConfsRestored = siteConfsRestored,
            scriptsRestored = scriptsRestored,
            customAdRulesRestored = customAdRulesRestored,
            adSubscriptionsRestored = subscriptionsRestored,
            prefsRestored = prefsRestored,
            skipped = skipped,
            conflicts = conflicts
        )
    }

    private fun JSONObject.optNullableNonBlank(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

    private fun sanitizeScriptId(id: String): String =
        id.replace(Regex("[^a-zA-Z0-9_-]"), "_")

    companion object {
        const val FORMAT_ID = "hoshimi-backup-v1"
        private const val ENTRY_MANIFEST = "manifest.json"
        private const val ENTRY_BOOKMARKS = "bookmarks.json"
        private const val ENTRY_SITE_CONF = "site_conf.json"
        private const val ENTRY_PREFERENCES = "preferences.json"
        private const val ENTRY_ADBLOCK_RULES = "adblock_custom_rules.json"
        private const val ENTRY_ADBLOCK_SUBSCRIPTIONS = "adblock_subscriptions.json"
        private const val ENTRY_SCRIPTS_INDEX = "scripts/index.json"
    }
}
