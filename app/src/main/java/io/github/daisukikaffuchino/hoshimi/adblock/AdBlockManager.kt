package io.github.daisukikaffuchino.hoshimi.adblock

import android.content.Context
import android.webkit.WebResourceResponse
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.daisukikaffuchino.hoshimi.bridge.BridgeBootstrapScript
import io.github.daisukikaffuchino.hoshimi.routing.isHttpOrHttpsUrl
import io.github.daisukikaffuchino.hoshimi.data.db.dao.SettingRecordDao
import io.github.daisukikaffuchino.hoshimi.data.db.entity.SettingRecordEntity
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

data class SubscriptionSyncSummary(
    val updatedCount: Int,
    val notModifiedCount: Int,
    val failedCount: Int
)

/**
 * Coordinates two-layer ad-blocking:
 * 1. Network layer (`shouldBlockRequest`): lock-free reads of compiled domain hash + token index.
 * 2. Cosmetic layer (`cosmeticInjectionScriptForDomain`): pre-paint & post-load `<style>` hiding
 *    plus interactive element marking (`admarking.js`).
 *
 * Subscriptions & custom rules are persisted in Room `settings` (`type = 10 / 11`), with
 * downloaded EasyList filter texts cached in `files/adblock/sub_<id>.txt` and updated using
 * OkHttp3 `If-None-Match` (ETag).
 */
@Singleton
class AdBlockManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val preferences: BrowserPreferences,
    private val settingRecordDao: SettingRecordDao,
    private val okHttpClient: OkHttpClient
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val subscriptionMutex = Mutex()
    private val reloadMutex = Mutex()
    private val subscriptionDir = File(context.filesDir, "adblock")
    private val snapshotRef = AtomicReference(CompiledAdBlockSnapshot.EMPTY)

    private val _stats = MutableStateFlow(AdBlockStats())
    val stats: StateFlow<AdBlockStats> = _stats.asStateFlow()

    private val _totalBlockedSession = MutableStateFlow(0)
    val totalBlockedSession: StateFlow<Int> = _totalBlockedSession.asStateFlow()

    private val blockedByTab = ConcurrentHashMap<String, AtomicInteger>()
    private val pendingBlockedDelta = AtomicLong(0L)
    private val pendingSavedBytesDelta = AtomicLong(0L)
    private val flushLock = Any()
    @Volatile
    private var statsFlushJob: Job? = null

    init {
        scope.launch {
            reloadRules()
            maybeAutoSyncSubscriptions()
        }
    }

    fun observeSubscriptions(): Flow<List<SettingRecordEntity>> =
        settingRecordDao.observeByType(TYPE_ADBLOCK_SUBSCRIPTION)

    fun observeCustomRules(): Flow<List<SettingRecordEntity>> =
        settingRecordDao.observeByType(TYPE_ADBLOCK_CUSTOM_RULE)

    fun shouldBlockRequest(
        requestUrl: String,
        pageUrl: String?,
        tabId: String? = null,
        resourceType: Int = AdBlockResourceType.ALL
    ): Boolean {
        val blocked = snapshotRef.get().shouldBlock(requestUrl, pageUrl, resourceType)
        if (blocked) {
            _totalBlockedSession.update { it + 1 }
            if (tabId != null) {
                blockedByTab.computeIfAbsent(tabId) { AtomicInteger(0) }.incrementAndGet()
            }
            recordBlockedMetrics(resourceType)
        }
        return blocked
    }

    private fun recordBlockedMetrics(resourceType: Int) {
        pendingBlockedDelta.incrementAndGet()
        pendingSavedBytesDelta.addAndGet(AdBlockRuleEngine.estimateSavedBytesForResourceType(resourceType))
        synchronized(flushLock) {
            if (statsFlushJob?.isActive == true) return
            statsFlushJob = scope.launch {
                delay(STATS_FLUSH_DEBOUNCE_MS)
                flushDeltasNow()
            }
        }
    }

    fun flushPendingStats() {
        synchronized(flushLock) {
            statsFlushJob?.cancel()
            statsFlushJob = null
        }
        scope.launch { flushDeltasNow() }
    }

    private suspend fun flushDeltasNow() {
        val count = pendingBlockedDelta.getAndSet(0L)
        val bytes = pendingSavedBytesDelta.getAndSet(0L)
        if (count > 0L || bytes > 0L) {
            runCatching { preferences.incrementAdBlockStats(count, bytes) }
        }
    }

    /**
     * Shared subresource network ad-block interception helper used by both
     * [io.github.daisukikaffuchino.hoshimi.webview.HoshimiWebViewClient] and
     * [io.github.daisukikaffuchino.hoshimi.customtabs.CustomTabActivity].
     */
    fun interceptSubresourceIfBlocked(
        requestUrl: String,
        resourceType: Int,
        pageUrl: String?,
        tabId: String? = null,
        siteAdBlockEnabled: Boolean = true
    ): WebResourceResponse? {
        if (!siteAdBlockEnabled) return null
        if (!shouldBlockRequest(requestUrl, pageUrl, tabId, resourceType)) return null
        return createEmptyBlockedResponse(isImage = resourceType == AdBlockResourceType.IMAGE)
    }

    fun blockedCountForTab(tabId: String): Int = blockedByTab[tabId]?.get() ?: 0

    fun resetBlockedCountForTab(tabId: String) {
        blockedByTab[tabId]?.set(0)
    }

    fun clearTabCounter(tabId: String) {
        blockedByTab.remove(tabId)
    }

    fun createEmptyBlockedResponse(isImage: Boolean = false): WebResourceResponse =
        if (isImage) {
            WebResourceResponse(
                "image/gif",
                null,
                200,
                "OK",
                emptyMap(),
                ByteArrayInputStream(TRANSPARENT_GIF_BYTES)
            )
        } else {
            WebResourceResponse(
                "text/plain",
                "utf-8",
                200,
                "OK",
                emptyMap(),
                ByteArrayInputStream(ByteArray(0))
            )
        }

    fun cosmeticCssForDomain(domain: String?, pageUrl: String? = null): String =
        snapshotRef.get().cosmeticCssForDomain(domain, pageUrl)

    fun customRuleCountForDomain(domain: String?): Int {
        val clean = domain?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return 0
        return customRulesSnapshot.count { rule ->
            val trimmed = rule.trim().lowercase()
            val sep = trimmed.indexOf("##")
            if (sep <= 0) {
                false
            } else {
                trimmed.substring(0, sep).split(',').any { d ->
                    val candidate = d.trim()
                    candidate == clean || clean.endsWith(".$candidate")
                }
            }
        }
    }

    @Volatile
    private var customRulesSnapshot: List<String> = emptyList()

    fun buildCosmeticInjectionScript(domain: String?, pageUrl: String? = null): String {
        val css = cosmeticCssForDomain(domain, pageUrl)
        val qCss = BridgeBootstrapScript.quoteJs(css)
        return """
            (function(cssText) {
              'use strict';
              var id = 'hoshimi-cosmetic-adblock';
              var existing = document.getElementById(id);
              if (!cssText) {
                if (existing && existing.parentNode) existing.parentNode.removeChild(existing);
                return;
              }
              if (existing) {
                if (existing.textContent !== cssText) existing.textContent = cssText;
                return;
              }
              var style = document.createElement('style');
              style.id = id;
              style.textContent = cssText;
              var mount = function() {
                var target = document.head || document.documentElement;
                if (target && !document.getElementById(id)) {
                  target.appendChild(style);
                }
              };
              if (document.head || document.documentElement) {
                mount();
              } else {
                document.addEventListener('DOMContentLoaded', mount, { once: true });
              }
            })($qCss);
        """.trimIndent()
    }

    fun buildAdMarkingScript(token: String): String {
        val rawAsset = runCatching {
            context.assets.open(ADMARKING_ASSET_PATH).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrDefault("")
        if (rawAsset.isEmpty()) return ""
        val qToken = BridgeBootstrapScript.quoteJs(token)
        val qNative = BridgeBootstrapScript.quoteJs(BridgeBootstrapScript.NATIVE_INTERFACE_NAME)
        return "(function(hToken, hNativeName){\n$rawAsset\n})($qToken, $qNative);"
    }

    fun buildAdMarkingCommandScript(commandCall: String): String =
        "(function(){var m=window[Symbol.for('hoshimi.admarking.active')];if(m&&typeof m.$commandCall==='function'){m.$commandCall();}})();"

    suspend fun reloadRules() = reloadMutex.withLock {
        withContext(Dispatchers.IO) {
            val sources = ArrayList<String>()
            val settings = preferences.settingsFlow.first()

            // 1. Built-in clean-room baseline list (optional toggle)
            if (settings.adBlockBuiltInEnabled) {
                runCatching {
                    context.assets.open(BASELINE_ASSET_PATH).bufferedReader(Charsets.UTF_8).use { it.readText() }
                }.onSuccess { sources += it }
            }

            // 2. Enabled remote subscriptions cached on disk
            val subscriptions = settingRecordDao.getByType(TYPE_ADBLOCK_SUBSCRIPTION)
            subscriptions.filter { (it.flag and FLAG_DISABLED) == 0 }.forEach { sub ->
                val file = subscriptionFile(sub.id)
                if (file.isFile) {
                    runCatching { file.readText(Charsets.UTF_8) }.onSuccess { sources += it }
                }
            }

            // 3. User custom rules (including interactive "Mark Ad" cosmetic rules)
            val customRules = settingRecordDao.getByType(TYPE_ADBLOCK_CUSTOM_RULE)
            customRulesSnapshot = customRules.map { it.content }
            if (customRules.isNotEmpty()) {
                sources += customRules.joinToString("\n") { it.content }
            }

            val compiled = AdBlockRuleEngine.compile(sources)
            snapshotRef.set(compiled)
            _stats.value = compiled.stats
        }
    }

    suspend fun addCustomRule(rule: String, label: String = ""): Long {
        val trimmed = rule.trim()
        if (trimmed.isEmpty()) return -1L
        val now = System.currentTimeMillis()
        val id = withContext(Dispatchers.IO) {
            settingRecordDao.upsert(
                SettingRecordEntity(
                    title = label.ifBlank { trimmed.take(48) },
                    content = trimmed,
                    type = TYPE_ADBLOCK_CUSTOM_RULE,
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
        reloadRules()
        return id
    }

    suspend fun addCustomRules(rules: List<Pair<String, String>>): Int {
        val cleaned = rules.mapNotNull { (rule, label) ->
            val trimmed = rule.trim()
            if (trimmed.isEmpty()) null else trimmed to label.ifBlank { trimmed.take(48) }
        }
        if (cleaned.isEmpty()) return 0
        val now = System.currentTimeMillis()
        withContext(Dispatchers.IO) {
            cleaned.forEach { (rule, label) ->
                settingRecordDao.upsert(
                    SettingRecordEntity(
                        title = label,
                        content = rule,
                        type = TYPE_ADBLOCK_CUSTOM_RULE,
                        createdAt = now,
                        updatedAt = now
                    )
                )
            }
        }
        reloadRules()
        return cleaned.size
    }

    suspend fun deleteRuleOrSubscription(id: Long, isSubscription: Boolean) {
        withContext(Dispatchers.IO) {
            settingRecordDao.deleteById(id)
            if (isSubscription) {
                runCatching { subscriptionFile(id).delete() }
            }
        }
        reloadRules()
    }

    suspend fun clearAllCustomRules() {
        withContext(Dispatchers.IO) {
            val existing = settingRecordDao.getByType(TYPE_ADBLOCK_CUSTOM_RULE)
            existing.forEach { settingRecordDao.deleteById(it.id) }
        }
        reloadRules()
    }

    suspend fun replaceAllCustomRules(lines: List<String>): Int {
        val cleaned = lines.map { it.trim() }.filter { it.isNotEmpty() }
        val now = System.currentTimeMillis()
        withContext(Dispatchers.IO) {
            val existing = settingRecordDao.getByType(TYPE_ADBLOCK_CUSTOM_RULE)
            existing.forEach { settingRecordDao.deleteById(it.id) }
            cleaned.forEach { rule ->
                settingRecordDao.upsert(
                    SettingRecordEntity(
                        title = rule.take(48),
                        content = rule,
                        type = TYPE_ADBLOCK_CUSTOM_RULE,
                        createdAt = now,
                        updatedAt = now
                    )
                )
            }
        }
        reloadRules()
        return cleaned.size
    }

    suspend fun addSubscription(title: String, url: String): Long {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty()) return -1L
        val normalized = normalizeSubscriptionUrl(cleanUrl)
        val duplicate = withContext(Dispatchers.IO) {
            settingRecordDao.getByType(TYPE_ADBLOCK_SUBSCRIPTION).any { existing ->
                normalizeSubscriptionUrl(existing.content) == normalized
            }
        }
        if (duplicate) return RESULT_DUPLICATE
        val now = System.currentTimeMillis()
        val id = withContext(Dispatchers.IO) {
            settingRecordDao.upsert(
                SettingRecordEntity(
                    title = title.ifBlank { cleanUrl },
                    content = cleanUrl,
                    note = null, // ETag stored here after first sync
                    flag = 0,
                    type = TYPE_ADBLOCK_SUBSCRIPTION,
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
        syncSubscriptionById(id)
        return id
    }

    suspend fun syncSubscriptionNow(record: SettingRecordEntity): Boolean {
        val outcome = withContext(Dispatchers.IO) {
            val result = syncSingleSubscription(record)
            if (result == SyncOutcome.UPDATED) {
                reloadRules()
            }
            result
        }
        return outcome != SyncOutcome.FAILED
    }

    suspend fun setSubscriptionEnabled(recordId: Long, enabled: Boolean) {
        val changed = subscriptionMutex.withLock {
            withContext(Dispatchers.IO) {
                val record = settingRecordDao.getById(recordId) ?: return@withContext false
                val newFlag = if (enabled) {
                    record.flag and FLAG_DISABLED.inv()
                } else {
                    record.flag or FLAG_DISABLED
                }
                if (newFlag == record.flag) return@withContext false
                settingRecordDao.upsert(record.copy(flag = newFlag, updatedAt = System.currentTimeMillis()))
                true
            }
        }
        if (changed) {
            reloadRules()
        }
    }

    suspend fun syncAllSubscriptions(): SubscriptionSyncSummary = withContext(Dispatchers.IO) {
        val subs = settingRecordDao.getByType(TYPE_ADBLOCK_SUBSCRIPTION)
            .filter { (it.flag and FLAG_DISABLED) == 0 }
        var updated = 0
        var notModified = 0
        var failed = 0

        for (sub in subs) {
            when (syncSingleSubscription(sub)) {
                SyncOutcome.UPDATED -> updated++
                SyncOutcome.NOT_MODIFIED -> notModified++
                SyncOutcome.FAILED -> failed++
            }
        }
        preferences.setAdBlockLastAutoSyncMs(System.currentTimeMillis())
        if (updated > 0) {
            reloadRules()
        }
        SubscriptionSyncSummary(updated, notModified, failed)
    }

    private suspend fun maybeAutoSyncSubscriptions() {
        val settings = preferences.settingsFlow.first()
        val days = settings.adBlockAutoUpdateDays
        if (days <= 0) return
        val intervalMs = days.toLong() * 24L * 60L * 60L * 1000L
        val now = System.currentTimeMillis()
        if (now - settings.adBlockLastAutoSyncMs < intervalMs) return
        val hasEnabledSubs = settingRecordDao.getByType(TYPE_ADBLOCK_SUBSCRIPTION)
            .any { (it.flag and FLAG_DISABLED) == 0 }
        if (!hasEnabledSubs) return
        try {
            syncAllSubscriptions()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
        }
    }

    private suspend fun syncSubscriptionById(id: Long) = withContext(Dispatchers.IO) {
        val target = settingRecordDao.getByType(TYPE_ADBLOCK_SUBSCRIPTION).firstOrNull { it.id == id }
            ?: return@withContext
        if (syncSingleSubscription(target) == SyncOutcome.UPDATED) {
            reloadRules()
        }
    }

    private enum class SyncOutcome { UPDATED, NOT_MODIFIED, FAILED }

    private suspend fun syncSingleSubscription(sub: SettingRecordEntity): SyncOutcome {
        val url = sub.content.trim()
        if (!url.isHttpOrHttpsUrl()) {
            return SyncOutcome.FAILED
        }
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "text/plain, */*")
        sub.note?.takeIf { it.isNotBlank() }?.let { validator ->
            if (validator.startsWith("W/\"", ignoreCase = false) || validator.startsWith("\"")) {
                reqBuilder.header("If-None-Match", validator)
            } else {
                reqBuilder.header("If-Modified-Since", validator)
            }
        }
        val client = okHttpClient.newBuilder()
            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        val call = client.newCall(reqBuilder.build())
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                call.cancel()
            }
        }
        return try {
            call.execute().use { response ->
                when (response.code) {
                    304 -> SyncOutcome.NOT_MODIFIED
                    in 200..299 -> {
                        val body = readBoundedUtf8(response.body.byteStream(), MAX_SUB_BYTES)
                        if (!subscriptionDir.exists()) subscriptionDir.mkdirs()
                        val target = subscriptionFile(sub.id)
                        val tmp = File(subscriptionDir, "sub_${sub.id}.txt.tmp")
                        tmp.writeText(body, Charsets.UTF_8)
                        if (!tmp.renameTo(target)) {
                            tmp.copyTo(target, overwrite = true)
                            tmp.delete()
                        }
                        val newValidator = response.header("ETag") ?: response.header("Last-Modified") ?: sub.note
                        settingRecordDao.upsert(
                            sub.copy(note = newValidator, updatedAt = System.currentTimeMillis())
                        )
                        SyncOutcome.UPDATED
                    }
                    else -> SyncOutcome.FAILED
                }
            }
        } catch (ce: CancellationException) {
            call.cancel()
            throw ce
        } catch (t: Throwable) {
            if (!currentCoroutineContext().isActive) {
                call.cancel()
                throw CancellationException("Subscription sync cancelled").apply { initCause(t) }
            }
            SyncOutcome.FAILED
        } finally {
            cancelHandle?.dispose()
        }
    }

    private fun readBoundedUtf8(input: java.io.InputStream, maxBytes: Int): String {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) {
                throw java.io.IOException("Subscription exceeds max size ($maxBytes bytes)")
            }
            out.write(buf, 0, n)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun subscriptionFile(id: Long): File = File(subscriptionDir, "sub_$id.txt")

    companion object {
        private const val MAX_SUB_BYTES = 16 * 1024 * 1024
        private const val STATS_FLUSH_DEBOUNCE_MS = 2_000L
        const val RESULT_DUPLICATE = -2L
        const val TYPE_ADBLOCK_SUBSCRIPTION = 10
        const val TYPE_ADBLOCK_CUSTOM_RULE = 11
        const val FLAG_DISABLED = 1 shl 0

        const val BASELINE_ASSET_PATH = "hoshimi/adblock_baseline.txt"
        const val ADMARKING_ASSET_PATH = "hoshimi/admarking.js"

        fun normalizeSubscriptionUrl(raw: String): String {
            val trimmed = raw.trim().substringBefore('#')
            if (trimmed.isEmpty()) return ""
            val schemeIdx = trimmed.indexOf("://")
            if (schemeIdx < 0) return trimmed.lowercase().trimEnd('/')
            val scheme = trimmed.substring(0, schemeIdx).lowercase()
            val rest = trimmed.substring(schemeIdx + 3)
            val queryIdx = rest.indexOf('?')
            val pathAndHost = if (queryIdx >= 0) rest.substring(0, queryIdx) else rest
            val query = if (queryIdx >= 0) rest.substring(queryIdx) else ""
            val slashIdx = pathAndHost.indexOf('/')
            val authorityRaw = if (slashIdx >= 0) pathAndHost.substring(0, slashIdx) else pathAndHost
            val pathRaw = if (slashIdx >= 0) pathAndHost.substring(slashIdx) else ""
            var authority = authorityRaw.lowercase()
            if (scheme == "https" && authority.endsWith(":443")) {
                authority = authority.removeSuffix(":443")
            } else if (scheme == "http" && authority.endsWith(":80")) {
                authority = authority.removeSuffix(":80")
            }
            val cleanPath = if (pathRaw == "/") "" else pathRaw.trimEnd('/')
            return "$scheme://$authority$cleanPath$query"
        }

        val PRESET_SUBSCRIPTIONS = listOf(
            "EasyList" to "https://easylist.to/easylist/easylist.txt",
            "EasyList China" to "https://easylist-downloads.adblockplus.org/easylistchina.txt",
            "EasyPrivacy" to "https://easylist.to/easylist/easyprivacy.txt"
        )

        // 1x1 transparent GIF (43 bytes) so blocked images avoid broken-image boxes & onerror retries.
        private val TRANSPARENT_GIF_BYTES: ByteArray = byteArrayOf(
            0x47, 0x49, 0x46, 0x38, 0x39, 0x61, 0x01, 0x00, 0x01, 0x00, 0x80.toByte(),
            0x00, 0x00, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x00, 0x00, 0x00,
            0x21, 0xF9.toByte(), 0x04, 0x01, 0x00, 0x00, 0x00, 0x00, 0x2C, 0x00, 0x00,
            0x00, 0x00, 0x01, 0x00, 0x01, 0x00, 0x00, 0x02, 0x02, 0x44, 0x01, 0x00, 0x3B
        )
    }
}
