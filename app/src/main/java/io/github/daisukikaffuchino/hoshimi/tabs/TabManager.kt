package io.github.daisukikaffuchino.hoshimi.tabs

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import io.github.daisukikaffuchino.hoshimi.bridge.BridgeBootstrapScript
import io.github.daisukikaffuchino.hoshimi.bridge.BridgeGrant
import io.github.daisukikaffuchino.hoshimi.bridge.BridgePermissions
import io.github.daisukikaffuchino.hoshimi.bridge.BridgeTokenRegistry
import io.github.daisukikaffuchino.hoshimi.bridge.HoshimiJsBridge
import io.github.daisukikaffuchino.hoshimi.data.db.dao.HistoryDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.TabDao
import io.github.daisukikaffuchino.hoshimi.data.db.entity.TabEntity
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot
import io.github.daisukikaffuchino.hoshimi.internal.InternalPageRoutes
import io.github.daisukikaffuchino.hoshimi.routing.isHttpOrHttpsUrl
import io.github.daisukikaffuchino.hoshimi.site.SiteConfigApplier
import io.github.daisukikaffuchino.hoshimi.site.SiteConfigRepository
import io.github.daisukikaffuchino.hoshimi.site.SiteSettingsResolver
import io.github.daisukikaffuchino.hoshimi.userscript.GmSandboxBuilder
import io.github.daisukikaffuchino.hoshimi.userscript.HoshimiGmBridge
import io.github.daisukikaffuchino.hoshimi.userscript.ScriptRunAt
import io.github.daisukikaffuchino.hoshimi.userscript.UserScriptManager
import io.github.daisukikaffuchino.hoshimi.userscript.UserScriptUrlMatcher
import io.github.daisukikaffuchino.hoshimi.webview.HoshimiWebChromeClient
import io.github.daisukikaffuchino.hoshimi.webview.HoshimiWebView
import io.github.daisukikaffuchino.hoshimi.webview.HoshimiWebViewClient
import io.github.daisukikaffuchino.hoshimi.webview.RenderCrashGuard
import io.github.daisukikaffuchino.hoshimi.webview.RenderCrashRecoveryResult
import io.github.daisukikaffuchino.hoshimi.webview.RenderRecoveryAction
import io.github.daisukikaffuchino.hoshimi.webview.WebPageInjectedScripts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

/**
 * Multi-tab lifecycle controller implementing:
 * - Strict [FrameLayout] single-active WebView mounting (never ViewPager2).
 * - Adaptive LRU live WebView pool (scaled by device RAM, with `onTrimMemory()` dynamic freezing)
 *   saving excess tabs using `saveState()` + scroll position into [TabStateStorage] (`files/tabs/<tabId>.state`)
 *   and thawing with `restoreState()` on switch.
 * - Hard maximum tab count capped at [MAX_TAB_COUNT] (50).
 * - Multi-Profile `"incognito"` isolation managed by [IncognitoProfileManager], destroying the profile when
 *   the final incognito tab closes, and never writing incognito tabs to Room `tabs` or `history`.
 * - Per-tab 128-bit Token JS Bridge sessions and `onRenderProcessGone()` per-tab recovery.
 */
data class WebLongPressTarget(
    val linkUrl: String? = null,
    val linkText: String? = null,
    val imageUrl: String? = null
)

class TabManager(
    private val context: Context,
    private val container: FrameLayout,
    private val webViewClient: HoshimiWebViewClient,
    private val webChromeClient: HoshimiWebChromeClient,
    private val tokenRegistry: BridgeTokenRegistry,
    private val jsBridge: HoshimiJsBridge,
    private val gmTokenRegistry: BridgeTokenRegistry,
    private val gmBridge: HoshimiGmBridge,
    private val userScriptManager: UserScriptManager,
    private val appVersion: String,
    private val tabDao: TabDao,
    private val historyDao: HistoryDao,
    private val stateStorage: TabStateStorage,
    private val siteConfigRepository: SiteConfigRepository,
    private val globalSettingsProvider: () -> BrowserSettingsSnapshot,
    private val downloadListener: (
        view: HoshimiWebView,
        url: String,
        userAgent: String,
        contentDisposition: String,
        mimeType: String,
        contentLength: Long
    ) -> Unit = { _, _, _, _, _, _ -> },
    private val onTabCleared: (tabId: String) -> Unit = {},
    private val onWebLongPressed: (target: WebLongPressTarget) -> Unit = {},
    private val cosmeticScriptProvider: (url: String) -> String? = { null },
    private val ioScope: CoroutineScope,
    private val incognitoProfileManager: IncognitoProfileManager = IncognitoProfileManager.createDefault(context),
    maxLiveWebViews: Int = resolveAdaptiveMaxLiveWebViews(context),
    thumbnailCacheMaxBytes: Int = resolveAdaptiveThumbnailCacheBytes(context),
    private val maxTabCount: Int = MAX_TAB_COUNT,
    private val onTabLimitReached: () -> Unit = {}
) {
    private class LiveTabEntry(
        val tabId: String,
        val isIncognito: Boolean,
        val webView: HoshimiWebView,
        val activeOriginRef: AtomicReference<String> = AtomicReference(""),
        val crashGuard: RenderCrashGuard = RenderCrashGuard(),
        var internalScriptHandler: ScriptHandler? = null,
        var activeInternalGrant: BridgeGrant? = null,
        var cosmeticScriptHandler: ScriptHandler? = null,
        var privacyAdvancedScriptHandler: ScriptHandler? = null,
        var desktopViewportScriptHandler: ScriptHandler? = null,
        var desktopViewportOrigin: String? = null,
        var pageHelperScriptHandler: ScriptHandler? = null,
        var pageHelperGrant: BridgeGrant? = null,
        var registeredPrivacyFlags: Int = -1,
        var registeredScriptsRevision: Long = -1L,
        var registeredUserScriptsEnabled: Boolean = true,
        var pendingRestoreScrollX: Int = 0,
        var pendingRestoreScrollY: Int = 0,
        var hasPendingScrollRestore: Boolean = false,
        val persistentDocStartGrants: MutableList<String> = mutableListOf(),
        val registeredDocStartScriptIds: MutableSet<String> = HashSet(),
        val pagePhaseGrants: MutableList<String> = mutableListOf(),
        val documentStartUserScriptHandlers: MutableList<ScriptHandler> = mutableListOf()
    )

    private val freezePool = TabFreezePool(maxLiveWebViews)
    private val thumbnailCache = TabThumbnailCache(thumbnailCacheMaxBytes)
    private val thumbnailVersions = HashMap<String, Long>()
    private val records = mutableListOf<TabRecord>()
    private val liveEntries = LinkedHashMap<String, LiveTabEntry>()
    // Incognito freeze bundles live strictly in RAM (never written to disk).
    private val incognitoFrozenBundles = HashMap<String, Bundle>()
    // Normal freeze bundles stay hot in RAM while background IO persists them to disk.
    private val pendingNormalFrozenBundles = HashMap<String, Pair<Long, Bundle>>()
    private var freezeGeneration: Long = 0L
    private val closedTabIds = ConcurrentHashMap.newKeySet<String>()
    // Thread-safe snapshots read from Chromium IO thread & WebView JavaBridge thread.
    private val webViewToTabId = ConcurrentHashMap<HoshimiWebView, String>()
    private val webViewToPageUrl = ConcurrentHashMap<HoshimiWebView, String>()
    private val tabIncognitoSnapshot = ConcurrentHashMap<String, Boolean>()
    private val tabOriginSnapshot = ConcurrentHashMap<String, String>()
    private val tabUserAgentSnapshot = ConcurrentHashMap<String, String>()
    private val activeOriginSnapshot = AtomicReference("")
    private var activeTabId: String? = null

    private val _uiState = MutableStateFlow(
        TabManagerUiState(incognitoMultiProfileSupported = incognitoProfileManager.isMultiProfileSupported)
    )
    val uiState: StateFlow<TabManagerUiState> = _uiState.asStateFlow()

    val isMultiProfileSupported: Boolean
        get() = incognitoProfileManager.isMultiProfileSupported

    fun currentActiveOrigin(): String = activeOriginSnapshot.get()

    fun activeWebView(): HoshimiWebView? =
        activeTabId?.let { liveEntries[it]?.webView }?.takeIf { !it.isDestroyedSafely }

    fun activeTab(): TabRecord? =
        activeTabId?.let { id -> records.firstOrNull { it.id == id } }

    fun isActiveWebView(view: HoshimiWebView): Boolean = view === activeWebView()

    fun getIncognitoCookieManager(): android.webkit.CookieManager? =
        incognitoProfileManager.getCookieManager()

    fun findWebViewByTabId(tabId: String): HoshimiWebView? =
        liveEntries[tabId]?.webView?.takeIf { !it.isDestroyedSafely }

    fun isTabIncognito(tabId: String): Boolean =
        tabIncognitoSnapshot[tabId] == true

    fun originForTab(tabId: String): String? =
        tabOriginSnapshot[tabId]

    fun userAgentForTab(tabId: String): String? =
        tabUserAgentSnapshot[tabId]

    fun findTabIdForWebView(view: HoshimiWebView): String? =
        webViewToTabId[view]

    fun findPageUrlForWebView(view: HoshimiWebView): String? =
        webViewToPageUrl[view]

    fun canOpenNewTab(): Boolean = records.size < maxTabCount

    fun openNewTab(
        initialUrl: String = InternalPageRoutes.HOME_ASSET_URL,
        isIncognito: Boolean = false,
        activate: Boolean = true,
        insertAfterActive: Boolean = false
    ): TabRecord? {
        if (records.size >= maxTabCount) {
            onTabLimitReached()
            return null
        }
        val resolvedUrl = InternalPageRoutes.resolveVirtualToAssetUrl(
            initialUrl.ifBlank { InternalPageRoutes.HOME_ASSET_URL }
        )
        val activeIdx = activeTabId?.let { id -> records.indexOfFirst { it.id == id } } ?: -1
        val insertIdx = TabBackNavigationPolicy.computeInsertIndex(
            activeIndex = activeIdx,
            currentSize = records.size,
            insertAfterActive = insertAfterActive
        )
        val now = System.currentTimeMillis()
        val record = TabRecord(
            id = "tab-${UUID.randomUUID()}",
            url = resolvedUrl,
            title = "",
            isIncognito = isIncognito,
            isFrozen = !activate,
            ordering = insertIdx,
            lastVisitedAt = now
        )
        records.add(insertIdx, record)
        tabIncognitoSnapshot[record.id] = record.isIncognito
        if (insertIdx < records.lastIndex) {
            reindexOrderings()
        }

        if (activate) {
            activateTab(record.id, initialUrlOverride = resolvedUrl)
        } else {
            persistNormalTabAsync(record)
            publishState()
        }
        return records.first { it.id == record.id }
    }

    /**
     * Restores persisted normal tabs from Room `tabs`. Background tabs remain frozen metadata
     * (zero WebView allocated) until selected; only the most recently visited tab is mounted live.
     */
    fun restorePersistedTabs(savedEntities: List<TabEntity>, activateTab: Boolean = true): Boolean {
        if (savedEntities.isEmpty()) return false
        clearNormalTabsInMemory()

        val keptEntities = if (savedEntities.size > maxTabCount) {
            val ranked = savedEntities.sortedByDescending { it.lastVisitedAt }
            val dropped = ranked.drop(maxTabCount)
            dropped.forEach { entity ->
                stateStorage.deleteState(entity.stateFilePath)
                ioScope.launch(Dispatchers.IO) {
                    tabDao.deleteById(entity.id)
                }
            }
            ranked.take(maxTabCount)
        } else {
            savedEntities
        }

        val sorted = keptEntities.sortedBy { it.ordering }
        sorted.forEachIndexed { idx, entity ->
            records += TabRecord(
                id = entity.id,
                url = entity.url.ifBlank { InternalPageRoutes.HOME_ASSET_URL },
                title = entity.title,
                isIncognito = false,
                isFrozen = true,
                isPinned = (entity.flags and TabRecord.FLAG_PINNED) != 0,
                stateFilePath = entity.stateFilePath,
                ordering = idx,
                lastVisitedAt = entity.lastVisitedAt
            )
            tabIncognitoSnapshot[entity.id] = false
        }

        if (activateTab) {
            val target = records.maxByOrNull { it.lastVisitedAt } ?: records.last()
            activateTab(target.id)
        }
        return true
    }

    /**
     * Exports all live and frozen incognito tabs strictly into RAM so they survive
     * configuration changes / night-mode `recreate()` without ever touching disk.
     */
    fun exportSessionForConfigChange(): SessionTransferSnapshot {
        val normalRecords = records.filter { !it.isIncognito }.map { it.copy(isFrozen = true) }
        val incognitoSnapshots = records.filter { it.isIncognito }.mapIndexed { idx, rec ->
            val bundle = liveEntries[rec.id]?.webView
                ?.takeIf { !it.isDestroyedSafely }
                ?.let { wv ->
                    val b = Bundle()
                    if (runCatching { saveWebViewStateWithScroll(wv, b) }.getOrDefault(false) && !b.isEmpty) b else null
                }
                ?: incognitoFrozenBundles[rec.id]?.let { Bundle(it) }
            IncognitoTabSnapshot(
                id = rec.id,
                url = rec.url.ifBlank { InternalPageRoutes.HOME_ASSET_URL },
                title = rec.title,
                ordering = rec.ordering.takeIf { it >= 0 } ?: idx,
                lastVisitedAt = rec.lastVisitedAt,
                webViewBundle = bundle
            )
        }
        val active = activeTab()
        return SessionTransferSnapshot(
            activeTabId = active?.id,
            activeWasIncognito = active?.isIncognito == true,
            normalTabs = normalRecords,
            incognitoTabs = incognitoSnapshots
        )
    }

    /**
     * Restores exact in-memory tab list (both normal and incognito) across `recreate()`
     * without resurrecting stale un-restored Room rows from an earlier session.
     */
    fun restoreSessionFromConfigChange(snapshot: SessionTransferSnapshot) {
        records.clear()
        tabIncognitoSnapshot.clear()
        val combined = ArrayList<Triple<String, Long, Any>>(
            snapshot.normalTabs.size + snapshot.incognitoTabs.size
        )
        snapshot.normalTabs.forEach { rec ->
            combined += Triple(rec.id, rec.lastVisitedAt, rec)
        }
        snapshot.incognitoTabs.forEach { snap ->
            combined += Triple(snap.id, snap.lastVisitedAt, snap)
        }
        val kept = if (combined.size > maxTabCount) {
            combined.sortedWith(
                compareByDescending<Triple<String, Long, Any>> { it.first == snapshot.activeTabId }
                    .thenByDescending { it.second }
            ).take(maxTabCount)
        } else {
            combined
        }
        val keptIncognito = ArrayList<IncognitoTabSnapshot>()
        kept.forEach { (_, _, payload) ->
            when (payload) {
                is TabRecord -> {
                    records += payload.copy(isFrozen = true)
                    tabIncognitoSnapshot[payload.id] = false
                }
                is IncognitoTabSnapshot -> keptIncognito += payload
            }
        }
        restoreIncognitoTabs(keptIncognito)
        records.sortBy { it.ordering }
        reindexOrderings()
    }

    /**
     * Restores RAM-only incognito tabs exported by [exportSessionForConfigChange].
     * Leaves tabs frozen in memory until activated so only the active tab allocates a WebView.
     */
    fun restoreIncognitoTabs(snapshots: List<IncognitoTabSnapshot>) {
        if (snapshots.isEmpty()) return
        val remaining = (maxTabCount - records.size).coerceAtLeast(0)
        if (remaining == 0) return
        val toRestore = snapshots
            .filter { snap -> records.none { it.id == snap.id } }
            .sortedByDescending { it.lastVisitedAt }
            .take(remaining)
        if (toRestore.isEmpty()) return
        toRestore.forEach { snap ->
            val rec = TabRecord(
                id = snap.id,
                url = snap.url.ifBlank { InternalPageRoutes.HOME_ASSET_URL },
                title = snap.title,
                isIncognito = true,
                isFrozen = true,
                ordering = records.size,
                lastVisitedAt = snap.lastVisitedAt
            )
            records += rec
            tabIncognitoSnapshot[rec.id] = true
            if (snap.webViewBundle != null && !snap.webViewBundle.isEmpty) {
                incognitoFrozenBundles[snap.id] = Bundle(snap.webViewBundle)
            }
        }
        incognitoProfileManager.markProfileActive()
        reindexOrderings()
    }

    fun hasTab(tabId: String): Boolean = records.any { it.id == tabId }

    fun getThumbnail(tabId: String): android.graphics.Bitmap? = thumbnailCache.get(tabId)

    fun captureActiveTabThumbnail(fallbackBgColor: Int? = null): Boolean {
        val id = activeTabId ?: return false
        val wv = liveEntries[id]?.webView?.takeIf { !it.isDestroyedSafely } ?: return false
        val captured = thumbnailCache.capture(id, wv, fallbackBgColor) ?: return false
        thumbnailVersions[id] = (thumbnailVersions[id] ?: 0L) + 1L
        publishState()
        return captured.width > 0
    }

    fun activateTab(tabId: String, initialUrlOverride: String? = null) {
        val idx = records.indexOfFirst { it.id == tabId }
        if (idx < 0) return

        // Capture preview of the tab we are leaving before pausing/swapping it.
        if (activeTabId != null && activeTabId != tabId) {
            captureActiveTabThumbnail()
        }
        // Pause previously active WebView (keep alive in pool until LRU evicts it).
        activeWebView()?.onPause()

        activeTabId = tabId
        val record = records[idx]
        var entry = liveEntries[tabId]

        if (entry == null || entry.webView.isDestroyedSafely) {
            entry = createAndMountLiveEntry(record, initialUrlOverride)
        } else {
            freezePool.touch(tabId)
            attachWebViewToContainer(entry.webView)
            entry.webView.onResume()
            if (!initialUrlOverride.isNullOrBlank()) {
                loadUrlIntoEntry(entry, initialUrlOverride)
            }
        }

        activeOriginSnapshot.set(entry.activeOriginRef.get())

        val updated = records[idx].copy(
            isFrozen = false,
            lastVisitedAt = System.currentTimeMillis()
        )
        records[idx] = updated
        persistNormalTabAsync(updated)
        publishState()
    }

    fun activateRelativeTab(offset: Int): Boolean {
        if (records.size <= 1) return false
        val idx = records.indexOfFirst { it.id == activeTabId }
        if (idx < 0) return false
        val nextIdx = (idx + offset).coerceIn(0, records.lastIndex)
        if (nextIdx == idx) return false
        activateTab(records[nextIdx].id)
        return true
    }

    fun loadUrlInActiveTab(url: String) {
        val activeId = activeTabId ?: run {
            openNewTab(initialUrl = url, isIncognito = false, activate = true)
            return
        }
        val entry = liveEntries[activeId] ?: run {
            activateTab(activeId, initialUrlOverride = url)
            return
        }
        loadUrlIntoEntry(entry, url)
    }

    fun loadHomeInActiveTab() {
        loadUrlInActiveTab(InternalPageRoutes.HOME_ASSET_URL)
    }

    fun loadErrorInActiveTab(failedUrl: String, errorCode: Int, description: String) {
        val errorUrl = InternalPageRoutes.buildErrorPageUrl(failedUrl, errorCode, description)
        loadUrlInActiveTab(errorUrl)
    }

    fun isTabLocked(tabId: String): Boolean =
        records.firstOrNull { it.id == tabId }?.let { it.isPinned && !it.isIncognito } == true

    fun toggleTabLocked(tabId: String): Boolean? {
        val idx = records.indexOfFirst { it.id == tabId }
        if (idx < 0 || records[idx].isIncognito) return null
        val updated = records[idx].copy(isPinned = !records[idx].isPinned)
        records[idx] = updated
        persistNormalTabAsync(updated)
        publishState()
        return updated.isPinned
    }

    fun duplicateTab(tabId: String): TabRecord? {
        val rec = records.firstOrNull { it.id == tabId } ?: return null
        val targetUrl = rec.url.ifBlank { InternalPageRoutes.HOME_ASSET_URL }
        return openNewTab(
            initialUrl = targetUrl,
            isIncognito = rec.isIncognito,
            activate = true,
            insertAfterActive = true
        )
    }

    fun closeOtherTabs(keepTabId: String, replacementHomeUrl: String = InternalPageRoutes.HOME_ASSET_URL): Int {
        val targets = records.filter { it.id != keepTabId && !it.isPinned }.map { it.id }
        return closeBatchInternal(targets, replacementHomeUrl, preferredActiveId = keepTabId)
    }

    fun closeTabsAbove(anchorTabId: String): Int {
        val idx = records.indexOfFirst { it.id == anchorTabId }
        if (idx <= 0) return 0
        val targets = records.subList(0, idx).filter { !it.isPinned }.map { it.id }
        return closeBatchInternal(targets, InternalPageRoutes.HOME_ASSET_URL, preferredActiveId = activeTabId)
    }

    fun closeTabsBelow(anchorTabId: String): Int {
        val idx = records.indexOfFirst { it.id == anchorTabId }
        if (idx < 0 || idx >= records.lastIndex) return 0
        val targets = records.subList(idx + 1, records.size).filter { !it.isPinned }.map { it.id }
        return closeBatchInternal(targets, InternalPageRoutes.HOME_ASSET_URL, preferredActiveId = activeTabId)
    }

    fun closeAllUnlockedTabs(replacementHomeUrl: String = InternalPageRoutes.HOME_ASSET_URL): Int {
        val targets = records.filter { !it.isPinned }.map { it.id }
        return closeBatchInternal(targets, replacementHomeUrl, preferredActiveId = activeTabId)
    }

    private fun removeTabInternal(tabId: String): TabRecord? {
        val idx = records.indexOfFirst { it.id == tabId }
        if (idx < 0) return null
        val removed = records.removeAt(idx)
        closedTabIds.add(tabId)
        incognitoFrozenBundles.remove(tabId)
        pendingNormalFrozenBundles.remove(tabId)
        tabIncognitoSnapshot.remove(tabId)

        teardownLiveEntry(tabId)
        thumbnailCache.remove(tabId)
        thumbnailVersions.remove(tabId)
        onTabCleared(tabId)
        stateStorage.deleteState(removed.stateFilePath)

        if (!removed.isIncognito) {
            ioScope.launch(Dispatchers.IO) {
                tabDao.deleteById(tabId)
            }
        }
        return removed
    }

    private fun closeBatchInternal(
        targetIds: List<String>,
        replacementHomeUrl: String,
        preferredActiveId: String?
    ): Int {
        if (targetIds.isEmpty()) return 0
        var removedIncognito = false
        var removedCount = 0
        targetIds.forEach { id ->
            val removed = removeTabInternal(id)
            if (removed != null) {
                removedCount++
                if (removed.isIncognito) removedIncognito = true
            }
        }
        if (removedCount == 0) return 0
        if (removedIncognito) {
            cleanupIncognitoIfNoneRemaining()
        }
        reindexOrderings()
        if (records.isEmpty()) {
            activeTabId = null
            activeOriginSnapshot.set("")
            openNewTab(replacementHomeUrl, isIncognito = false, activate = true)
            return removedCount
        }
        val currentActive = activeTabId
        val nextId: String = when {
            preferredActiveId != null && records.any { it.id == preferredActiveId } -> preferredActiveId
            currentActive != null && records.any { it.id == currentActive } -> currentActive
            else -> records.last().id
        }
        if (nextId != currentActive) {
            activateTab(nextId)
        } else {
            publishState()
        }
        return removedCount
    }

    fun closeTab(
        tabId: String,
        replacementHomeUrl: String = InternalPageRoutes.HOME_ASSET_URL,
        createFallbackHomeIfEmpty: Boolean = true,
        allowCloseLocked: Boolean = false
    ): TabRecord? {
        val idx = records.indexOfFirst { it.id == tabId }
        if (idx < 0) return null
        if (records[idx].isPinned && !allowCloseLocked) return null
        val wasActive = (tabId == activeTabId)
        val removed = removeTabInternal(tabId) ?: return null
        if (removed.isIncognito) {
            cleanupIncognitoIfNoneRemaining()
        }

        reindexOrderings()

        if (records.isEmpty()) {
            activeTabId = null
            activeOriginSnapshot.set("")
            if (createFallbackHomeIfEmpty) {
                openNewTab(replacementHomeUrl, isIncognito = false, activate = true)
            } else {
                publishState()
            }
            return removed
        }

        if (wasActive) {
            val nextIdx = (idx - 1).coerceAtLeast(0).coerceAtMost(records.lastIndex)
            activateTab(records[nextIdx].id)
        } else {
            publishState()
        }
        return removed
    }

    fun closeAllIncognitoTabs(replacementHomeUrl: String = InternalPageRoutes.HOME_ASSET_URL) {
        val incognitoIds = records.filter { it.isIncognito }.map { it.id }
        if (incognitoIds.isEmpty()) return

        val wasActiveIncognito = activeTab()?.isIncognito == true
        incognitoIds.forEach { id ->
            closedTabIds.add(id)
            val rec = records.firstOrNull { it.id == id }
            teardownLiveEntry(id)
            thumbnailCache.remove(id)
            thumbnailVersions.remove(id)
            incognitoFrozenBundles.remove(id)
            stateStorage.deleteState(rec?.stateFilePath)
            records.removeAll { it.id == id }
            tabIncognitoSnapshot.remove(id)
            onTabCleared(id)
        }
        cleanupIncognitoIfNoneRemaining()
        reindexOrderings()

        if (records.isEmpty()) {
            activeTabId = null
            openNewTab(replacementHomeUrl, isIncognito = false, activate = true)
        } else if (wasActiveIncognito) {
            activateTab(records.last().id)
        } else {
            publishState()
        }
    }

    fun onMainFrameNavigationPending(view: HoshimiWebView, url: String) {
        val tabId = findTabIdForWebView(view) ?: return
        val entry = liveEntries[tabId] ?: return
        webViewToPageUrl[view] = url
        val origin = extractOrigin(url)
        entry.activeOriginRef.set(origin)
        tabOriginSnapshot[tabId] = origin
        if (tabId == activeTabId) {
            activeOriginSnapshot.set(origin)
        }
        syncPersistentDocumentStartUserScripts(entry)
        syncPrivacyAndAdvancedScript(entry)
        registerDocumentStartCosmeticCss(entry, url)
    }

    fun onPageStarted(view: HoshimiWebView, url: String) {
        val tabId = findTabIdForWebView(view) ?: return
        val entry = liveEntries[tabId] ?: return
        webViewToPageUrl[view] = url
        applyEffectiveConfig(entry, url)
        val origin = extractOrigin(url)
        entry.activeOriginRef.set(origin)
        tabOriginSnapshot[tabId] = origin
        if (tabId == activeTabId) {
            activeOriginSnapshot.set(origin)
        }
        syncPersistentDocumentStartUserScripts(entry)
        syncPrivacyAndAdvancedScript(entry)
        clearPagePhaseUserScripts(entry)
        if (!InternalPageRoutes.isInternalUrl(url)) {
            registerDocumentStartCosmeticCss(entry, url)
        }
        updateTabMetadata(tabId, url = url)
    }

    fun reapplySiteConfigToActiveTab(targetDomain: String? = null, reload: Boolean = true) {
        val activeId = activeTabId ?: return
        val entry = liveEntries[activeId] ?: return
        val currentUrl = entry.webView.url
            ?.takeIf { it.isNotBlank() }
            ?: records.firstOrNull { it.id == activeId }?.url
            ?: return
        if (targetDomain != null) {
            val activeDomain = SiteSettingsResolver.extractDomain(currentUrl)
            if (!targetDomain.equals(activeDomain, ignoreCase = true)) {
                return
            }
        }
        applyEffectiveConfig(entry, currentUrl)
        syncPersistentDocumentStartUserScripts(entry)
        syncPrivacyAndAdvancedScript(entry)
        if (reload && !InternalPageRoutes.isInternalUrl(currentUrl)) {
            entry.webView.reload()
        }
    }

    fun onPageCommitVisible(view: HoshimiWebView, url: String) {
        val tabId = findTabIdForWebView(view) ?: return
        val entry = liveEntries[tabId] ?: return
        entry.crashGuard.onPageCommitted(url)

        if (InternalPageRoutes.isInternalUrl(url)) {
            val grant = entry.activeInternalGrant ?: rotateInternalBridgeSession(entry)
            view.evaluateJavascript(
                BridgeBootstrapScript.build(grant.token, grant.dispatchKey),
                null
            )
        } else if (!InternalPageRoutes.isInternalUrl(url)) {
            injectPhaseUserScripts(
                entry,
                url,
                ScriptRunAt.DOCUMENT_START,
                excludeScriptIds = entry.registeredDocStartScriptIds
            )
            injectPhaseUserScripts(entry, url, ScriptRunAt.DOCUMENT_END)
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                buildPrivacyAndAdvancedScript()?.let { view.evaluateJavascript(it, null) }
            }
            injectPageHelpersIfNeeded(entry, url)
        }
    }

    fun notifyInternalBookmarksUpdated() {
        val js = BridgeBootstrapScript.buildBookmarksUpdatedEventJs()
        liveEntries.values.forEach { entry ->
            if (entry.webView.isDestroyedSafely) return@forEach
            val currentUrl = webViewToPageUrl[entry.webView] ?: entry.webView.url
            if (InternalPageRoutes.isInternalUrl(currentUrl)) {
                entry.webView.evaluateJavascript(js, null)
            }
        }
    }

    fun onPageFinished(view: HoshimiWebView, url: String) {
        val tabId = findTabIdForWebView(view) ?: return
        val idx = records.indexOfFirst { it.id == tabId }
        if (idx < 0) return
        val record = records[idx]
        val title = view.title?.trim().takeUnless { it.isNullOrEmpty() } ?: record.title
        updateTabMetadata(tabId, url = url, title = title)

        liveEntries[tabId]?.let { entry ->
            if (!InternalPageRoutes.isInternalUrl(url)) {
                injectPageHelpersIfNeeded(entry, url)
                injectPhaseUserScripts(entry, url, ScriptRunAt.DOCUMENT_IDLE)
            }
            if (entry.hasPendingScrollRestore) {
                view.postDelayed({ applyPendingScrollIfNeeded(entry, isFinalAttempt = true) }, 80L)
            }
        }

        // Never persist history for incognito tabs or internal pages.
        if (!record.isIncognito &&
            !InternalPageRoutes.isInternalUrl(url) &&
            url.isHttpOrHttpsUrl()
        ) {
            val now = System.currentTimeMillis()
            ioScope.launch(Dispatchers.IO) {
                historyDao.upsertVisit(url = url, title = title, updatedAt = now)
            }
        }
    }

    fun onReceivedTitle(view: HoshimiWebView, title: String) {
        val tabId = findTabIdForWebView(view) ?: return
        updateTabMetadata(tabId, title = title)
    }

    fun deliverBridgeCallback(
        grant: BridgeGrant,
        callbackId: String,
        ok: Boolean,
        dataJsonLiteral: String
    ) {
        if (callbackId.isEmpty()) return
        val entry = liveEntries[grant.tabId] ?: return
        if (entry.webView.isDestroyedSafely) return
        if (tokenRegistry.validate(grant.token, 0L, entry.activeOriginRef.get()) == null) return
        val js = BridgeBootstrapScript.buildCallbackInvocationJs(
            dispatchKey = grant.dispatchKey,
            callbackId = callbackId,
            ok = ok,
            dataJsonLiteral = dataJsonLiteral
        )
        entry.webView.evaluateJavascript(js, null)
    }

    fun deliverGmCallback(
        grant: BridgeGrant,
        kind: String,
        id: String,
        payloadJsonLiteral: String
    ) {
        val entry = liveEntries[grant.tabId] ?: return
        if (entry.webView.isDestroyedSafely) return
        if (gmTokenRegistry.validate(grant.token, 0L, entry.activeOriginRef.get()) == null) return
        val js = GmSandboxBuilder.buildDispatchJs(
            dispatchKey = grant.dispatchKey,
            kind = kind,
            id = id,
            payloadJsonLiteral = payloadJsonLiteral
        )
        entry.webView.evaluateJavascript(js, null)
    }

    fun invokeGmMenuCommand(tabId: String, command: io.github.daisukikaffuchino.hoshimi.userscript.RegisteredMenuCommand) {
        val entry = liveEntries[tabId] ?: return
        if (entry.webView.isDestroyedSafely) return
        if (gmTokenRegistry.validate(command.token, 0L, entry.activeOriginRef.get()) == null) return
        val js = GmSandboxBuilder.buildDispatchJs(
            dispatchKey = command.dispatchKey,
            kind = "menu",
            id = command.commandId,
            payloadJsonLiteral = "{}"
        )
        entry.webView.evaluateJavascript(js, null)
    }

    fun recoverFromRenderProcessGone(
        crashedView: HoshimiWebView,
        didCrash: Boolean,
        rendererPriorityAtExit: Int
    ): RenderCrashRecoveryResult {
        val tabId = findTabIdForWebView(crashedView) ?: activeTabId
        val entry = tabId?.let { liveEntries[it] }
        val failedUrl = crashedView.url
            ?.takeIf { it.isNotBlank() }
            ?: crashedView.lastRequestedUrl
            ?: tabId?.let { id -> records.firstOrNull { it.id == id }?.url }.orEmpty()

        val guard = entry?.crashGuard ?: RenderCrashGuard()
        val action = guard.onRendererGone(failedUrl)

        if (tabId != null) {
            teardownLiveEntry(tabId)
            val record = records.firstOrNull { it.id == tabId }
            if (record != null) {
                val rebuilt = createAndMountLiveEntry(
                    record = record.copy(stateFilePath = null),
                    initialUrlOverride = if (action == RenderRecoveryAction.AUTO_RELOAD && failedUrl.isNotBlank()) {
                        failedUrl
                    } else {
                        null
                    },
                    existingGuard = guard
                )
                if (tabId == activeTabId) {
                    attachWebViewToContainer(rebuilt.webView)
                    activeOriginSnapshot.set(rebuilt.activeOriginRef.get())
                }
            }
        } else {
            crashedView.destroySafely()
        }

        publishState()
        return RenderCrashRecoveryResult(
            failedUrl = failedUrl,
            didCrash = didCrash,
            rendererPriorityAtExit = rendererPriorityAtExit,
            action = action
        )
    }

    /**
     * Snapshots live normal tabs on background/stop so state files stay warm across process restarts.
     */
    fun snapshotAllLiveNormalTabs() {
        liveEntries.values.filter { !it.isIncognito }.forEach { entry ->
            if (entry.webView.isDestroyedSafely) return@forEach
            val bundle = Bundle()
            if (saveWebViewStateWithScroll(entry.webView, bundle)) {
                val tabId = entry.tabId
                val snapshotRecord = records.firstOrNull { it.id == tabId } ?: return@forEach
                ioScope.launch(Dispatchers.IO) {
                    val path = withContext(NonCancellable) {
                        if (closedTabIds.contains(tabId)) return@withContext null
                        val savedPath = stateStorage.saveBundle(tabId, bundle, isIncognito = false)
                        if (savedPath != null && !closedTabIds.contains(tabId)) {
                            tabDao.upsert(
                                TabEntity(
                                    id = snapshotRecord.id,
                                    url = snapshotRecord.url,
                                    title = snapshotRecord.title,
                                    stateFilePath = savedPath,
                                    flags = snapshotRecord.toFlags(),
                                    ordering = snapshotRecord.ordering,
                                    lastVisitedAt = snapshotRecord.lastVisitedAt
                                )
                            )
                        }
                        savedPath
                    }
                    if (path != null && !isManagerDestroyed) {
                        withContext(Dispatchers.Main) {
                            if (isManagerDestroyed) return@withContext
                            val idx = records.indexOfFirst { it.id == tabId }
                            if (idx >= 0) {
                                records[idx] = records[idx].copy(stateFilePath = path)
                            }
                        }
                    }
                }
            }
        }
    }

    fun onTrimMemory(level: Int) {
        val decision = TabFreezePool.decideTrim(level, freezePool.maxLiveCount)
        if (decision.targetLiveWebViews != null) {
            val victims = freezePool.trimTo(decision.targetLiveWebViews, protectedTabId = activeTabId)
            victims.forEach { victimId -> freezeLiveTab(victimId, captureThumbnail = false) }
            if (victims.isNotEmpty()) {
                publishState()
            }
        }
        when {
            decision.clearThumbnails -> thumbnailCache.clear()
            decision.trimThumbnailsHalf -> thumbnailCache.trimToHalf()
        }
    }

    fun onLowMemory() {
        onTrimMemory(TabFreezePool.TRIM_LEVEL_COMPLETE)
    }

    fun onResume() {
        activeWebView()?.onResume()
    }

    fun onPause() {
        activeWebView()?.onPause()
        snapshotAllLiveNormalTabs()
    }

    @Volatile
    private var isManagerDestroyed: Boolean = false

    fun isWebViewIncognito(view: WebView): Boolean {
        val hoshimiView = view as? HoshimiWebView ?: return false
        val tabId = findTabIdForWebView(hoshimiView) ?: return false
        return isTabIncognito(tabId)
    }

    fun configureTransientIncognitoPopupWebView(webView: WebView) {
        incognitoProfileManager.attachIncognitoProfile(webView)
        webView.settings.cacheMode = WebSettings.LOAD_NO_CACHE
        @Suppress("DEPRECATION")
        webView.settings.saveFormData = false
        webView.settings.domStorageEnabled = false
    }

    fun destroy(preserveIncognitoProfile: Boolean = false) {
        isManagerDestroyed = true
        val hadIncognito = records.any { it.isIncognito }
        val ids = liveEntries.keys.toList()
        ids.forEach { teardownLiveEntry(it) }
        container.removeAllViews()
        freezePool.clear()
        thumbnailCache.clear()
        pendingNormalFrozenBundles.clear()
        tabIncognitoSnapshot.clear()
        tabOriginSnapshot.clear()
        tabUserAgentSnapshot.clear()
        tokenRegistry.revokeAll()
        gmTokenRegistry.revokeAll()
        if (!preserveIncognitoProfile && hadIncognito) {
            incognitoFrozenBundles.clear()
            stateStorage.purgeAllIncognitoStates()
            incognitoProfileManager.destroyProfileIfNoIncognitoTabs(0)
        }
    }

    @SuppressLint("JavascriptInterface")
    private fun createAndMountLiveEntry(
        record: TabRecord,
        initialUrlOverride: String? = null,
        existingGuard: RenderCrashGuard? = null
    ): LiveTabEntry {
        val webView = HoshimiWebView(context)
        if (record.isIncognito) {
            // Must bind Multi-Profile BEFORE configuring caches / loading any URL.
            incognitoProfileManager.attachIncognitoProfile(webView)
            webView.settings.cacheMode = WebSettings.LOAD_NO_CACHE
            @Suppress("DEPRECATION")
            webView.settings.saveFormData = false
        }
        webView.webViewClient = webViewClient
        webView.webChromeClient = webChromeClient
        webView.addJavascriptInterface(jsBridge, BridgeBootstrapScript.NATIVE_INTERFACE_NAME)
        webView.addJavascriptInterface(gmBridge, GmSandboxBuilder.NATIVE_GM_INTERFACE_NAME)
        webView.setDownloadListener { url, userAgent, contentDisposition, mimetype, contentLength ->
            downloadListener(
                webView,
                url.orEmpty(),
                userAgent.orEmpty(),
                contentDisposition.orEmpty(),
                mimetype.orEmpty(),
                contentLength
            )
        }
        webView.setOnLongClickListener {
            val hit = webView.hitTestResult
            val extra = hit.extra?.takeIf { it.isNotBlank() }
            when (hit.type) {
                android.webkit.WebView.HitTestResult.IMAGE_TYPE -> {
                    if (extra != null) {
                        onWebLongPressed(WebLongPressTarget(imageUrl = extra))
                        true
                    } else {
                        false
                    }
                }
                android.webkit.WebView.HitTestResult.SRC_ANCHOR_TYPE,
                android.webkit.WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                    val hitType = hit.type
                    val weakView = java.lang.ref.WeakReference(webView)
                    val handler = android.os.Handler(android.os.Looper.getMainLooper()) { msg ->
                        val targetView = weakView.get()
                        if (targetView == null || targetView.isDestroyedSafely) return@Handler true
                        val data = msg.data
                        val resolvedLink = data?.getString("url")?.takeIf { it.isNotBlank() }
                            ?: if (hitType == android.webkit.WebView.HitTestResult.SRC_ANCHOR_TYPE) extra else null
                        val resolvedText = data?.getString("title")?.trim()?.takeIf { it.isNotEmpty() }
                        val resolvedImage = data?.getString("src")?.takeIf { it.isNotBlank() }
                            ?: if (hitType == android.webkit.WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) extra else null
                        if (resolvedLink != null || resolvedImage != null) {
                            onWebLongPressed(
                                WebLongPressTarget(
                                    linkUrl = resolvedLink,
                                    linkText = resolvedText,
                                    imageUrl = resolvedImage
                                )
                            )
                        }
                        true
                    }
                    webView.requestFocusNodeHref(handler.obtainMessage())
                    true
                }
                else -> false
            }
        }

        val entry = LiveTabEntry(
            tabId = record.id,
            isIncognito = record.isIncognito,
            webView = webView,
            crashGuard = existingGuard ?: RenderCrashGuard()
        )
        liveEntries[record.id] = entry
        webViewToTabId[webView] = record.id
        webViewToPageUrl[webView] = record.url
        tabIncognitoSnapshot[record.id] = record.isIncognito
        webView.settings.userAgentString?.takeIf { it.isNotBlank() }?.let { ua ->
            tabUserAgentSnapshot[record.id] = ua
        }
        rotateInternalBridgeSession(entry)
        installPageHelpersScript(entry, record.url)
        syncPrivacyAndAdvancedScript(entry)

        // Enforce adaptive live WebView memory cap BEFORE mounting heavy page content.
        val victims = freezePool.markLive(record.id, activeTabId = record.id)
        victims.forEach { victimId -> freezeLiveTab(victimId) }

        if (record.id == activeTabId) {
            attachWebViewToContainer(webView)
        }

        val savedBundle = if (initialUrlOverride.isNullOrBlank()) {
            if (record.isIncognito) {
                incognitoFrozenBundles.remove(record.id)
            } else {
                pendingNormalFrozenBundles.remove(record.id)?.second
                    ?: if (!record.stateFilePath.isNullOrBlank()) {
                        stateStorage.readBundle(record.stateFilePath)
                    } else {
                        null
                    }
            }
        } else {
            null
        }
        val restored = savedBundle != null && webView.restoreState(savedBundle) != null

        if (!restored) {
            val targetUrl = initialUrlOverride ?: record.url.ifBlank { InternalPageRoutes.HOME_ASSET_URL }
            loadUrlIntoEntry(entry, targetUrl)
        } else {
            val sx = savedBundle?.getInt(KEY_SAVED_SCROLL_X, 0) ?: 0
            val sy = savedBundle?.getInt(KEY_SAVED_SCROLL_Y, 0) ?: 0
            if (sx != 0 || sy != 0) {
                entry.pendingRestoreScrollX = sx
                entry.pendingRestoreScrollY = sy
                entry.hasPendingScrollRestore = true
                webView.postDelayed({ applyPendingScrollIfNeeded(entry, isFinalAttempt = false) }, 250L)
            }
            val restoredUrl = webView.url ?: record.url
            applyEffectiveConfig(entry, restoredUrl)
            val origin = extractOrigin(restoredUrl)
            entry.activeOriginRef.set(origin)
            tabOriginSnapshot[record.id] = origin
            if (record.id == activeTabId) {
                activeOriginSnapshot.set(origin)
            }
        }
        return entry
    }

    private fun saveWebViewStateWithScroll(webView: HoshimiWebView, outBundle: Bundle): Boolean {
        if (webView.isDestroyedSafely || webView.saveState(outBundle) == null) return false
        val sx = webView.scrollX
        val sy = webView.scrollY
        if (sx != 0 || sy != 0) {
            outBundle.putInt(KEY_SAVED_SCROLL_X, sx)
            outBundle.putInt(KEY_SAVED_SCROLL_Y, sy)
        }
        return true
    }

    private fun applyPendingScrollIfNeeded(entry: LiveTabEntry, isFinalAttempt: Boolean) {
        if (!entry.hasPendingScrollRestore || entry.webView.isDestroyedSafely) return
        val sx = entry.pendingRestoreScrollX
        val sy = entry.pendingRestoreScrollY
        if (entry.webView.scrollX != 0 || entry.webView.scrollY != 0) {
            entry.hasPendingScrollRestore = false
            return
        }
        if (sx != 0 || sy != 0) {
            entry.webView.scrollTo(sx, sy)
        }
        val reachedTarget = (sx == 0 || entry.webView.scrollX > 0) &&
            (sy == 0 || entry.webView.scrollY > 0)
        if (isFinalAttempt || reachedTarget) {
            entry.hasPendingScrollRestore = false
        }
    }

    private fun freezeLiveTab(tabId: String, captureThumbnail: Boolean = true) {
        val entry = liveEntries[tabId] ?: return
        val idx = records.indexOfFirst { it.id == tabId }
        if (captureThumbnail && !entry.webView.isDestroyedSafely) {
            thumbnailCache.capture(tabId, entry.webView)
        }
        val latestUrl = entry.webView.url?.takeIf { it.isNotBlank() } ?: entry.webView.lastRequestedUrl
        val latestTitle = entry.webView.title?.trim().orEmpty()
        val bundle = Bundle()
        val savedOk = saveWebViewStateWithScroll(entry.webView, bundle)
        var pendingGen: Long? = null
        if (savedOk) {
            if (entry.isIncognito) {
                incognitoFrozenBundles[tabId] = bundle
            } else {
                val gen = ++freezeGeneration
                pendingGen = gen
                pendingNormalFrozenBundles[tabId] = gen to bundle
            }
        }

        teardownLiveEntry(tabId)

        if (idx >= 0) {
            val current = records[idx]
            val updated = current.copy(
                url = latestUrl.ifBlank { current.url },
                title = latestTitle.ifBlank { current.title },
                isFrozen = true
            )
            records[idx] = updated
            if (savedOk && !entry.isIncognito && pendingGen != null) {
                val gen = pendingGen
                val bundleCopy = Bundle(bundle)
                ioScope.launch(Dispatchers.IO) {
                    val path = withContext(NonCancellable) {
                        if (closedTabIds.contains(tabId)) return@withContext null
                        val savedPath = stateStorage.saveBundle(tabId, bundleCopy, isIncognito = false)
                        if (!closedTabIds.contains(tabId)) {
                            tabDao.upsert(
                                TabEntity(
                                    id = updated.id,
                                    url = updated.url,
                                    title = updated.title,
                                    stateFilePath = savedPath ?: updated.stateFilePath,
                                    flags = updated.toFlags(),
                                    ordering = updated.ordering,
                                    lastVisitedAt = updated.lastVisitedAt
                                )
                            )
                        }
                        savedPath
                    }
                    if (!isManagerDestroyed) {
                        withContext(Dispatchers.Main) {
                            if (isManagerDestroyed) return@withContext
                            if (pendingNormalFrozenBundles[tabId]?.first == gen) {
                                pendingNormalFrozenBundles.remove(tabId)
                            }
                            if (path != null) {
                                val rIdx = records.indexOfFirst { it.id == tabId }
                                if (rIdx >= 0) {
                                    records[rIdx] = records[rIdx].copy(stateFilePath = path)
                                }
                            }
                        }
                    }
                }
            } else {
                persistNormalTabAsync(updated)
            }
        }
    }

    private fun teardownLiveEntry(tabId: String) {
        freezePool.markRemovedOrFrozen(tabId)
        val entry = liveEntries.remove(tabId) ?: return
        webViewToTabId.remove(entry.webView)
        webViewToPageUrl.remove(entry.webView)
        tabOriginSnapshot.remove(tabId)
        tabUserAgentSnapshot.remove(tabId)
        clearInternalBridgeSession(entry)
        clearPagePhaseUserScripts(entry)
        clearPersistentDocumentStartUserScripts(entry)
        clearCosmeticScriptHandler(entry)
        clearPrivacyScriptHandler(entry)
        clearDesktopViewportScriptHandler(entry)
        clearPageHelpersScript(entry)
        tokenRegistry.revokeForTab(tabId)
        entry.webView.destroySafely()
    }

    private fun loadUrlIntoEntry(entry: LiveTabEntry, rawUrl: String) {
        entry.hasPendingScrollRestore = false
        val resolved = InternalPageRoutes.resolveVirtualToAssetUrl(rawUrl)
        webViewToPageUrl[entry.webView] = resolved
        applyEffectiveConfig(entry, resolved)
        clearPagePhaseUserScripts(entry)
        if (InternalPageRoutes.isInternalUrl(resolved)) {
            clearCosmeticScriptHandler(entry)
            rotateInternalBridgeSession(entry)
            installPageHelpersScript(entry, resolved)
        } else {
            syncPersistentDocumentStartUserScripts(entry)
            syncPrivacyAndAdvancedScript(entry)
            registerDocumentStartCosmeticCss(entry, resolved)
        }
        val resolvedOrigin = extractOrigin(resolved)
        entry.activeOriginRef.set(resolvedOrigin)
        tabOriginSnapshot[entry.tabId] = resolvedOrigin
        if (entry.tabId == activeTabId) {
            activeOriginSnapshot.set(resolvedOrigin)
        }
        entry.webView.loadUrl(resolved)
        updateTabMetadata(entry.tabId, url = resolved)
    }

    @SuppressLint("RequiresFeature")
    private fun syncPersistentDocumentStartUserScripts(entry: LiveTabEntry) {
        val enabled = globalSettingsProvider().userScriptsEnabled
        val revision = userScriptManager.scriptsRevision.value
        if (entry.registeredScriptsRevision == revision && entry.registeredUserScriptsEnabled == enabled) return
        clearPersistentDocumentStartUserScripts(entry)
        entry.registeredScriptsRevision = revision
        entry.registeredUserScriptsEnabled = enabled
        if (!enabled) return

        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        val docStartScripts = userScriptManager.getEnabledScripts(ScriptRunAt.DOCUMENT_START)
        if (docStartScripts.isEmpty()) return

        docStartScripts.forEach { script ->
            val originRules = UserScriptUrlMatcher.toWebViewOriginRules(script.matches, script.includes)
            val urlGuardJs = UserScriptUrlMatcher.buildJsUrlCondition(
                matches = script.matches,
                excludeMatches = script.excludeMatches,
                includes = script.includes,
                excludes = script.excludes
            )
            val grant = gmTokenRegistry.issueToken(
                tabId = entry.tabId,
                origin = BridgeTokenRegistry.ORIGIN_PREDICATE_SCOPED,
                grantMask = script.entity.grant,
                scriptId = script.entity.scriptId,
                originPredicate = { origin -> script.compiledRules.matchesOrigin(origin) }
            )
            val wrapped = GmSandboxBuilder.buildWrappedScript(
                script = script,
                grant = grant,
                appVersion = appVersion,
                urlGuardJs = urlGuardJs
            )
            runCatching {
                WebViewCompat.addDocumentStartJavaScript(entry.webView, wrapped, originRules)
            }.onSuccess { handler ->
                entry.documentStartUserScriptHandlers += handler
                entry.persistentDocStartGrants += grant.token
                entry.registeredDocStartScriptIds += script.entity.scriptId
            }.onFailure {
                gmTokenRegistry.revokeToken(grant.token)
            }
        }
    }

    fun syncUserScriptsForLiveTabs() {
        liveEntries.values.forEach { entry ->
            if (!entry.webView.isDestroyedSafely) {
                syncPersistentDocumentStartUserScripts(entry)
                syncPrivacyAndAdvancedScript(entry)
            }
        }
    }

    @SuppressLint("RequiresFeature")
    private fun registerDocumentStartCosmeticCss(entry: LiveTabEntry, targetUrl: String) {
        clearCosmeticScriptHandler(entry)
        if (InternalPageRoutes.isInternalUrl(targetUrl)) return
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        val origin = extractOrigin(targetUrl)
        if (origin.isEmpty()) return
        val cssScript = cosmeticScriptProvider(targetUrl)?.takeIf { it.isNotBlank() } ?: return
        entry.cosmeticScriptHandler = runCatching {
            WebViewCompat.addDocumentStartJavaScript(entry.webView, cssScript, setOf(origin))
        }.getOrNull()
    }

    private fun clearCosmeticScriptHandler(entry: LiveTabEntry) {
        runCatching { entry.cosmeticScriptHandler?.remove() }
        entry.cosmeticScriptHandler = null
    }

    private fun buildPrivacyAndAdvancedScript(): String? {
        val g = globalSettingsProvider()
        return WebPageInjectedScripts.buildPrivacyAndAdvancedScript(
            doNotTrack = g.doNotTrack,
            disableWebRtc = g.disableWebRtc,
            globalPrivacyControl = g.globalPrivacyControl,
            forceZoom = g.forceZoom
        )
    }

    fun pageHelperTokenForTab(tabId: String): String? =
        liveEntries[tabId]?.let { ensurePageHelperGrant(it).token }

    private fun ensurePageHelperGrant(entry: LiveTabEntry): BridgeGrant {
        entry.pageHelperGrant?.let { return it }
        val grant = tokenRegistry.issueToken(
            tabId = entry.tabId,
            origin = BridgeTokenRegistry.ORIGIN_PREDICATE_SCOPED,
            grantMask = BridgePermissions.PAGE_HELPERS,
            originPredicate = { it.isHttpOrHttpsUrl() }
        )
        entry.pageHelperGrant = grant
        return grant
    }

    private fun shouldCapturePasswords(entry: LiveTabEntry, url: String?): Boolean {
        if (entry.isIncognito) return false
        val settings = globalSettingsProvider()
        if (!settings.promptSavePassword) return false
        if (url.isNullOrBlank()) return true
        if (InternalPageRoutes.isInternalUrl(url)) return false
        val domain = SiteSettingsResolver.extractDomain(url) ?: return false
        return settings.neverSavePasswordDomains.none { it.equals(domain, ignoreCase = true) }
    }

    @SuppressLint("RequiresFeature")
    private fun installPageHelpersScript(entry: LiveTabEntry, targetUrl: String? = null) {
        runCatching { entry.pageHelperScriptHandler?.remove() }
        entry.pageHelperScriptHandler = null
        val grant = ensurePageHelperGrant(entry)
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        val resolvedUrl = targetUrl ?: entry.webView.url
        val initialMode = siteConfigRepository
            .resolveForUrl(resolvedUrl, globalSettingsProvider())
            .clipboard
            .wireValue
        val passCapture = shouldCapturePasswords(entry, resolvedUrl)
        val script = WebPageInjectedScripts.buildPageHelpersScript(
            token = grant.token,
            nativeInterfaceName = BridgeBootstrapScript.NATIVE_INTERFACE_NAME,
            initialClipboardMode = initialMode,
            initialPasswordCaptureEnabled = passCapture
        )
        runCatching {
            WebViewCompat.addDocumentStartJavaScript(entry.webView, script, setOf("*"))
        }.onSuccess { handler ->
            entry.pageHelperScriptHandler = handler
        }
    }

    private fun injectPageHelpersIfNeeded(entry: LiveTabEntry, url: String) {
        if (entry.webView.isDestroyedSafely || url.isBlank() || InternalPageRoutes.isInternalUrl(url)) return
        val helperGrant = ensurePageHelperGrant(entry)
        val clipMode = siteConfigRepository.resolveForUrl(url, globalSettingsProvider()).clipboard.wireValue
        val passCapture = shouldCapturePasswords(entry, url)
        val helperScript = WebPageInjectedScripts.buildPageHelpersScript(
            token = helperGrant.token,
            nativeInterfaceName = BridgeBootstrapScript.NATIVE_INTERFACE_NAME,
            initialClipboardMode = clipMode,
            initialPasswordCaptureEnabled = passCapture
        )
        entry.webView.evaluateJavascript(helperScript, null)
    }

    fun syncClipboardModeForActiveTab(url: String? = null) {
        val entry = activeTabId?.let { liveEntries[it] } ?: return
        if (entry.webView.isDestroyedSafely) return
        val resolvedUrl = url ?: entry.webView.url.orEmpty()
        if (resolvedUrl.isBlank() || InternalPageRoutes.isInternalUrl(resolvedUrl)) return
        injectPageHelpersIfNeeded(entry, resolvedUrl)
    }

    fun syncClipboardModeForWebView(view: HoshimiWebView, url: String? = null) {
        if (view.isDestroyedSafely) return
        val resolvedUrl = url ?: view.url.orEmpty()
        if (resolvedUrl.isBlank() || InternalPageRoutes.isInternalUrl(resolvedUrl)) return
        val entry = findTabIdForWebView(view)?.let { liveEntries[it] } ?: return
        injectPageHelpersIfNeeded(entry, resolvedUrl)
    }

    private fun clearPageHelpersScript(entry: LiveTabEntry) {
        runCatching { entry.pageHelperScriptHandler?.remove() }
        entry.pageHelperScriptHandler = null
        entry.pageHelperGrant?.let { tokenRegistry.revokeToken(it.token) }
        entry.pageHelperGrant = null
    }

    @SuppressLint("RequiresFeature")
    private fun syncDesktopViewportScript(entry: LiveTabEntry, targetUrl: String, desktopMode: Boolean) {
        if (!desktopMode || InternalPageRoutes.isInternalUrl(targetUrl) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        ) {
            clearDesktopViewportScriptHandler(entry)
            return
        }
        val origin = extractOrigin(targetUrl)
        if (origin.isEmpty()) {
            clearDesktopViewportScriptHandler(entry)
            return
        }
        if (entry.desktopViewportOrigin == origin && entry.desktopViewportScriptHandler != null) {
            return
        }
        clearDesktopViewportScriptHandler(entry)
        val script = WebPageInjectedScripts.buildDesktopViewportScript()
        entry.desktopViewportScriptHandler = runCatching {
            WebViewCompat.addDocumentStartJavaScript(entry.webView, script, setOf(origin))
        }.getOrNull()
        entry.desktopViewportOrigin = if (entry.desktopViewportScriptHandler != null) origin else null
    }

    private fun clearDesktopViewportScriptHandler(entry: LiveTabEntry) {
        runCatching { entry.desktopViewportScriptHandler?.remove() }
        entry.desktopViewportScriptHandler = null
        entry.desktopViewportOrigin = null
    }

    @SuppressLint("RequiresFeature")
    private fun syncPrivacyAndAdvancedScript(entry: LiveTabEntry) {
        val g = globalSettingsProvider()
        val flags = (if (g.doNotTrack) 1 else 0) or
            (if (g.disableWebRtc) 2 else 0) or
            (if (g.globalPrivacyControl) 4 else 0) or
            (if (g.forceZoom) 8 else 0)
        if (entry.registeredPrivacyFlags == flags) return
        clearPrivacyScriptHandler(entry)
        entry.registeredPrivacyFlags = flags
        entry.webView.defaultPrivacyHeaders = buildMap {
            if (g.doNotTrack) put("DNT", "1")
            if (g.globalPrivacyControl) put("Sec-GPC", "1")
        }
        if (flags == 0) return
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return

        val script = buildPrivacyAndAdvancedScript() ?: return
        entry.privacyAdvancedScriptHandler = runCatching {
            WebViewCompat.addDocumentStartJavaScript(entry.webView, script, setOf("*"))
        }.getOrNull()
    }

    private fun clearPrivacyScriptHandler(entry: LiveTabEntry) {
        runCatching { entry.privacyAdvancedScriptHandler?.remove() }
        entry.privacyAdvancedScriptHandler = null
        entry.registeredPrivacyFlags = -1
    }

    private fun injectPhaseUserScripts(
        entry: LiveTabEntry,
        currentUrl: String,
        runAt: Int,
        excludeScriptIds: Set<String> = emptySet()
    ) {
        if (!globalSettingsProvider().userScriptsEnabled) return
        val origin = extractOrigin(currentUrl)
        if (origin.isEmpty()) return
        val scripts = userScriptManager.getMatchingScripts(currentUrl, runAt)
            .filter { it.entity.scriptId !in excludeScriptIds }
        if (scripts.isEmpty()) return

        scripts.forEach { script ->
            val grant = gmTokenRegistry.issueToken(
                tabId = entry.tabId,
                origin = origin,
                grantMask = script.entity.grant,
                scriptId = script.entity.scriptId
            )
            entry.pagePhaseGrants += grant.token
            val wrapped = GmSandboxBuilder.buildWrappedScript(script, grant, appVersion)
            entry.webView.evaluateJavascript(wrapped, null)
        }
    }

    private fun clearPagePhaseUserScripts(entry: LiveTabEntry) {
        entry.pagePhaseGrants.forEach { gmTokenRegistry.revokeToken(it) }
        entry.pagePhaseGrants.clear()
        userScriptManager.clearMenuCommandsForTab(entry.tabId)
    }

    private fun clearPersistentDocumentStartUserScripts(entry: LiveTabEntry) {
        entry.documentStartUserScriptHandlers.forEach { handler ->
            runCatching { handler.remove() }
        }
        entry.documentStartUserScriptHandlers.clear()
        entry.persistentDocStartGrants.forEach { gmTokenRegistry.revokeToken(it) }
        entry.persistentDocStartGrants.clear()
        entry.registeredDocStartScriptIds.clear()
        entry.registeredScriptsRevision = -1L
    }

    private fun applyEffectiveConfig(entry: LiveTabEntry, url: String) {
        if (entry.webView.isDestroyedSafely) return
        val global = globalSettingsProvider()
        val effective = if (InternalPageRoutes.isInternalUrl(url)) {
            // Internal pages always require JS and default mobile viewport for home/bookmarks/error UI.
            SiteSettingsResolver.resolve(
                domain = "",
                global = global.copy(javascriptEnabled = true, desktopMode = false),
                override = null
            )
        } else {
            siteConfigRepository.resolveForUrl(url, global)
        }
        SiteConfigApplier.apply(
            webView = entry.webView,
            config = effective,
            defaultMobileUserAgent = entry.webView.defaultMobileUserAgent,
            isIncognito = entry.isIncognito
        )
        entry.webView.applyWebDarkening(
            forceWebDark = !InternalPageRoutes.isInternalUrl(url) && global.forceWebDark
        )
        syncDesktopViewportScript(entry, url, effective.desktopMode)
        entry.webView.settings.userAgentString?.takeIf { it.isNotBlank() }?.let { ua ->
            tabUserAgentSnapshot[entry.tabId] = ua
        }
    }

    private fun attachWebViewToContainer(webView: HoshimiWebView) {
        if (container.childCount == 1 && container.getChildAt(0) === webView) {
            return
        }
        container.removeAllViews()
        (webView.parent as? ViewGroup)?.removeView(webView)
        container.addView(
            webView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
    }

    @SuppressLint("RequiresFeature")
    private fun rotateInternalBridgeSession(entry: LiveTabEntry): BridgeGrant {
        clearInternalBridgeSession(entry)
        val grant = tokenRegistry.issueToken(
            tabId = entry.tabId,
            origin = InternalPageRoutes.INTERNAL_ORIGIN,
            grantMask = BridgePermissions.INTERNAL_PAGE_ALL
        )
        entry.activeInternalGrant = grant

        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            entry.internalScriptHandler = WebViewCompat.addDocumentStartJavaScript(
                entry.webView,
                BridgeBootstrapScript.build(grant.token, grant.dispatchKey),
                setOf(InternalPageRoutes.INTERNAL_ORIGIN)
            )
        }
        return grant
    }

    private fun clearInternalBridgeSession(entry: LiveTabEntry) {
        runCatching { entry.internalScriptHandler?.remove() }
        entry.internalScriptHandler = null
        entry.activeInternalGrant?.let { tokenRegistry.revokeToken(it.token) }
        entry.activeInternalGrant = null
    }

    private fun cleanupIncognitoIfNoneRemaining() {
        val remaining = records.count { it.isIncognito }
        if (remaining == 0) {
            stateStorage.purgeAllIncognitoStates()
            incognitoProfileManager.destroyProfileIfNoIncognitoTabs(0)
        }
    }

    private fun clearNormalTabsInMemory() {
        val normalIds = records.filter { !it.isIncognito }.map { it.id }
        normalIds.forEach { id ->
            pendingNormalFrozenBundles.remove(id)
            tabIncognitoSnapshot.remove(id)
            teardownLiveEntry(id)
        }
        records.removeAll { !it.isIncognito }
    }

    private fun updateTabMetadata(tabId: String, url: String? = null, title: String? = null) {
        val idx = records.indexOfFirst { it.id == tabId }
        if (idx < 0) return
        val current = records[idx]
        val nextUrl = url?.takeIf { it.isNotBlank() } ?: current.url
        val nextTitle = title?.takeIf { it.isNotBlank() } ?: current.title
        if (nextUrl == current.url && nextTitle == current.title) return

        val updated = current.copy(
            url = nextUrl,
            title = nextTitle,
            lastVisitedAt = System.currentTimeMillis()
        )
        records[idx] = updated
        persistNormalTabAsync(updated)
        publishState()
    }

    private fun persistNormalTabAsync(record: TabRecord) {
        if (record.isIncognito || closedTabIds.contains(record.id)) return
        val entity = TabEntity(
            id = record.id,
            url = record.url,
            title = record.title,
            stateFilePath = record.stateFilePath,
            flags = record.toFlags(),
            ordering = record.ordering,
            lastVisitedAt = record.lastVisitedAt
        )
        ioScope.launch(Dispatchers.IO) {
            if (!closedTabIds.contains(record.id)) {
                tabDao.upsert(entity)
            }
        }
    }

    private fun reindexOrderings() {
        records.forEachIndexed { idx, rec ->
            if (rec.ordering != idx) {
                val updated = rec.copy(ordering = idx)
                records[idx] = updated
                persistNormalTabAsync(updated)
            }
        }
    }

    private fun publishState() {
        _uiState.value = TabManagerUiState(
            tabs = records.toList(),
            activeTabId = activeTabId,
            liveWebViewCount = freezePool.liveCount(),
            incognitoMultiProfileSupported = incognitoProfileManager.isMultiProfileSupported,
            thumbnailVersions = thumbnailVersions.toMap()
        )
    }

    companion object {
        const val MAX_TAB_COUNT = 50
        const val MAX_LIVE_WEBVIEWS = TabFreezePool.DEFAULT_MAX_LIVE_WEBVIEWS
        private const val KEY_SAVED_SCROLL_X = "hoshimi_saved_scroll_x"
        private const val KEY_SAVED_SCROLL_Y = "hoshimi_saved_scroll_y"

        fun resolveAdaptiveMaxLiveWebViews(context: Context): Int {
            val (totalMem, isLowRam) = readDeviceMemory(context)
            return TabFreezePool.recommendedMaxLiveCount(totalMem, isLowRam)
        }

        fun resolveAdaptiveThumbnailCacheBytes(context: Context): Int {
            val (totalMem, isLowRam) = readDeviceMemory(context)
            return TabFreezePool.recommendedThumbnailCacheBytes(totalMem, isLowRam)
        }

        private fun readDeviceMemory(context: Context): Pair<Long, Boolean> = runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am == null) {
                0L to false
            } else {
                val info = ActivityManager.MemoryInfo()
                am.getMemoryInfo(info)
                info.totalMem to am.isLowRamDevice
            }
        }.getOrDefault(0L to false)

        fun extractOrigin(url: String): String {
            if (url.isBlank()) return ""
            val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return ""
            val scheme = uri.scheme?.lowercase() ?: return ""
            val host = uri.host?.lowercase() ?: return ""
            val port = uri.port
            return if (port > 0) "$scheme://$host:$port" else "$scheme://$host"
        }
    }
}
