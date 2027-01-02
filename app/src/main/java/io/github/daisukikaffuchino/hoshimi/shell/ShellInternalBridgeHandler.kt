package io.github.daisukikaffuchino.hoshimi.shell

import android.os.SystemClock
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.bridge.BridgeGrant
import io.github.daisukikaffuchino.hoshimi.bridge.BridgeMemoryStore
import io.github.daisukikaffuchino.hoshimi.bridge.BridgeTokenRegistry
import io.github.daisukikaffuchino.hoshimi.bridge.HoshimiBridgeListener
import io.github.daisukikaffuchino.hoshimi.data.db.dao.BookmarkDao
import io.github.daisukikaffuchino.hoshimi.data.db.entity.BookmarkItemEntity
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot
import io.github.daisukikaffuchino.hoshimi.download.BlobDownloadController
import io.github.daisukikaffuchino.hoshimi.download.DownloadFilenameHintCache
import io.github.daisukikaffuchino.hoshimi.download.DownloadSnackbarHelper
import io.github.daisukikaffuchino.hoshimi.internal.InternalPageRoutes
import io.github.daisukikaffuchino.hoshimi.library.BookmarkUrlNormalizer
import io.github.daisukikaffuchino.hoshimi.library.LibraryActivity
import io.github.daisukikaffuchino.hoshimi.read.ReadModeController
import io.github.daisukikaffuchino.hoshimi.routing.NavigationInputResolver
import io.github.daisukikaffuchino.hoshimi.search.SearchSuggestionItem
import io.github.daisukikaffuchino.hoshimi.search.SearchSuggestionService
import io.github.daisukikaffuchino.hoshimi.tabs.TabManager
import io.github.daisukikaffuchino.hoshimi.webview.HoshimiWebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Handles internal page (`home.html` / `error.html`), page-helper, reader-mode, ad-marking,
 * and `blob:` download JS bridge callbacks (`window.__hoshimiNative`) on behalf of [ShellActivity].
 */
class ShellInternalBridgeHandler(
    private val activity: FragmentActivity,
    private val preferences: BrowserPreferences,
    private val bookmarkDao: BookmarkDao,
    private val searchSuggestionService: SearchSuggestionService,
    private val bridgeTokenRegistry: BridgeTokenRegistry,
    private val bridgeMemoryStore: BridgeMemoryStore,
    private val blobDownloadController: BlobDownloadController,
    private val downloadFilenameHintCache: DownloadFilenameHintCache,
    private val readModeController: ReadModeController,
    private val omniboxController: ShellOmniboxController,
    private val adMarkingController: ShellAdMarkingController,
    private val webPromptCoordinator: ShellWebPromptCoordinator,
    private val promptBar: ShellWebPromptBar,
    private val tabManagerProvider: () -> TabManager,
    private val globalSettingsProvider: () -> BrowserSettingsSnapshot,
    private val onUpdateGlobalSettings: (BrowserSettingsSnapshot) -> Unit,
    private val currentPageUrlProvider: () -> String,
    private val resolvedHomeUrlProvider: () -> String,
    private val onNavigateTo: (String) -> Unit,
    private val onRecordSearchHistory: (rawInput: String, resolvedUrl: String) -> Unit,
    private val onHideCrashBanner: () -> Unit,
    private val onTriggerPrintOrSavePdf: (HoshimiWebView, String) -> Unit,
    private val onShowBookmarkEditorDialog: (
        existing: BookmarkItemEntity?,
        defaultTitle: String,
        defaultUrl: String,
        defaultPinnedToHome: Boolean
    ) -> Unit,
    private val onDeleteHomeShortcutWithUndo: (BookmarkItemEntity) -> Unit
) : HoshimiBridgeListener {

    private var activeSuggestJob: Job? = null
    private var lastPagePrintTriggerAtMs: Long = 0L

    @OptIn(ExperimentalCoroutinesApi::class)
    private val blobIoDispatcher = Dispatchers.IO.limitedParallelism(1)

    override fun onBridgeNavigate(grant: BridgeGrant, callbackId: String, rawInput: String) {
        activity.runOnUiThread {
            val trimmed = rawInput.trim()
            val lower = trimmed.lowercase()
            val isForbiddenScheme = lower.startsWith("javascript:") ||
                lower.startsWith("data:") ||
                lower.startsWith("file:") ||
                lower.startsWith("content:") ||
                lower.startsWith("vbscript:")
            if (!isForbiddenScheme) {
                val resolved = NavigationInputResolver.resolveUserInput(
                    trimmed,
                    globalSettingsProvider().defaultSearchEngineUrl
                )
                if (resolved.isNotEmpty()) {
                    onRecordSearchHistory(trimmed, resolved)
                    onNavigateTo(resolved)
                }
            }
            tabManagerProvider().deliverBridgeCallback(
                grant,
                callbackId,
                !isForbiddenScheme,
                "{\"ok\":${!isForbiddenScheme}}"
            )
        }
    }

    override fun onBridgeNavigateHome(grant: BridgeGrant, callbackId: String) {
        activity.runOnUiThread {
            onHideCrashBanner()
            val home = resolvedHomeUrlProvider()
            val tabManager = tabManagerProvider()
            tabManager.loadUrlInActiveTab(home)
            omniboxController.updateAddressText(home)
            tabManager.deliverBridgeCallback(grant, callbackId, true, "{\"ok\":true}")
        }
    }

    override fun onBridgeReload(grant: BridgeGrant, callbackId: String) {
        activity.runOnUiThread {
            val tabManager = tabManagerProvider()
            tabManager.activeWebView()?.reload()
            tabManager.deliverBridgeCallback(grant, callbackId, true, "{\"ok\":true}")
        }
    }

    override fun onBridgeSearchSuggest(grant: BridgeGrant, callbackId: String, query: String) {
        activity.runOnUiThread {
            val tabManager = tabManagerProvider()
            val isIncognito = tabManager.isTabIncognito(grant.tabId)
            val mask = globalSettingsProvider().searchSuggestionsMask
            activeSuggestJob?.cancel()
            activeSuggestJob = activity.lifecycleScope.launch {
                val snapshot = bridgeMemoryStore.get()
                val localBookmarks = if ((mask and BrowserSettingsSnapshot.SUGGEST_BOOKMARKS) != 0) {
                    snapshot.bookmarks
                } else {
                    emptyList()
                }
                val items = if (!isIncognito && (mask and BrowserSettingsSnapshot.SUGGEST_ENGINE) != 0) {
                    searchSuggestionService.suggest(
                        query = query,
                        searchEngineTemplate = snapshot.searchEngineTemplate,
                        localBookmarks = localBookmarks
                    )
                } else {
                    val lower = query.lowercase()
                    localBookmarks.filter {
                        it.title.lowercase().contains(lower) || it.url.lowercase().contains(lower)
                    }.take(6).map {
                        SearchSuggestionItem(
                            text = it.title.ifBlank { it.url },
                            url = it.url,
                            isBookmark = true
                        )
                    }
                }
                val array = JSONArray()
                items.forEach { item ->
                    array.put(
                        JSONObject().apply {
                            put("text", item.text)
                            item.url?.let { put("url", it) }
                            put("isBookmark", item.isBookmark)
                        }
                    )
                }
                val payload = JSONObject().put("items", array).toString()
                tabManager.deliverBridgeCallback(grant, callbackId, true, payload)
            }
        }
    }

    override fun onBridgeListBookmarks(grant: BridgeGrant, callbackId: String) {
        activity.runOnUiThread {
            activity.lifecycleScope.launch {
                val list = withContext(Dispatchers.IO) {
                    bookmarkDao.getAllItems()
                }
                val array = JSONArray()
                list.forEach { item ->
                    array.put(
                        JSONObject().apply {
                            put("id", item.id)
                            put("title", item.title)
                            put("url", item.url)
                        }
                    )
                }
                val payload = JSONObject().put("items", array).toString()
                tabManagerProvider().deliverBridgeCallback(grant, callbackId, true, payload)
            }
        }
    }

    override fun onBridgeOpenNativeBookmarks(grant: BridgeGrant, callbackId: String) {
        activity.runOnUiThread {
            activity.startActivity(LibraryActivity.createIntent(activity, LibraryActivity.PAGE_BOOKMARKS))
            tabManagerProvider().deliverBridgeCallback(grant, callbackId, true, "{\"ok\":true}")
        }
    }

    override fun onBridgeAddHomeBookmark(grant: BridgeGrant, callbackId: String) {
        activity.runOnUiThread {
            onShowBookmarkEditorDialog(null, "", "", true)
            tabManagerProvider().deliverBridgeCallback(grant, callbackId, true, "{\"ok\":true}")
        }
    }

    override fun onBridgeManageHomeBookmark(
        grant: BridgeGrant,
        callbackId: String,
        bookmarkId: String,
        title: String,
        url: String
    ) {
        activity.runOnUiThread {
            activity.lifecycleScope.launch {
                val existing = withContext(Dispatchers.IO) {
                    val allItems = bookmarkDao.getAllItems()
                    (if (bookmarkId.isNotEmpty()) allItems.firstOrNull { it.id == bookmarkId } else null)
                        ?: (if (url.isNotEmpty()) BookmarkUrlNormalizer.findExisting(allItems, url) else null)
                }
                if (existing != null) {
                    val displayTitle = existing.title.ifBlank { existing.url }
                    val actions = arrayOf(
                        activity.getString(R.string.home_shortcut_action_edit),
                        activity.getString(R.string.home_shortcut_action_delete)
                    )
                    MaterialAlertDialogBuilder(activity)
                        .setTitle(displayTitle)
                        .setItems(actions) { _, which ->
                            when (which) {
                                0 -> onShowBookmarkEditorDialog(
                                    existing,
                                    existing.title,
                                    existing.url,
                                    existing.pinnedToHome
                                )
                                1 -> onDeleteHomeShortcutWithUndo(existing)
                            }
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
                tabManagerProvider().deliverBridgeCallback(grant, callbackId, true, "{\"ok\":true}")
            }
        }
    }

    override fun onBridgeBlobChunk(grant: BridgeGrant, sessionId: String, base64Data: String) {
        activity.lifecycleScope.launch(blobIoDispatcher) {
            blobDownloadController.appendBase64Chunk(sessionId, grant.token, base64Data)
        }
    }

    override fun onBridgeBlobFinish(grant: BridgeGrant, sessionId: String, mimeType: String) {
        activity.lifecycleScope.launch(blobIoDispatcher) {
            blobDownloadController.finishSession(sessionId, grant, mimeType, bridgeTokenRegistry)
            withContext(Dispatchers.Main) {
                if (!activity.isFinishing && !activity.isDestroyed) {
                    DownloadSnackbarHelper.showDownloadCompleted(
                        activity,
                        activity.getString(R.string.download_blob_done_toast),
                        promptBar
                    )
                }
            }
        }
    }

    override fun onBridgeBlobError(grant: BridgeGrant, sessionId: String, message: String) {
        activity.lifecycleScope.launch(blobIoDispatcher) {
            blobDownloadController.abortSession(sessionId, grant, bridgeTokenRegistry)
            withContext(Dispatchers.Main) {
                if (!activity.isFinishing && !activity.isDestroyed) {
                    Toast.makeText(
                        activity,
                        activity.getString(R.string.download_blob_failed_toast, message),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    override fun onBridgeAdMarkingAddRule(grant: BridgeGrant, domain: String, selector: String) {
        adMarkingController.onAddRule(grant, domain, selector)
    }

    override fun onBridgeAdMarkingState(
        grant: BridgeGrant,
        selector: String,
        matchCount: Int,
        canExpand: Boolean,
        canShrink: Boolean,
        previewing: Boolean
    ) {
        adMarkingController.onState(grant, selector, matchCount, canExpand, canShrink, previewing)
    }

    override fun onBridgePrint(grant: BridgeGrant) {
        activity.runOnUiThread {
            val tabManager = tabManagerProvider()
            if (grant.tabId != tabManager.activeTab()?.id) return@runOnUiThread
            val now = SystemClock.elapsedRealtime()
            if (now - lastPagePrintTriggerAtMs < 1500L) return@runOnUiThread
            val wv = tabManager.activeWebView() ?: return@runOnUiThread
            val pageUrl = currentPageUrlProvider()
            if (pageUrl.isBlank() || InternalPageRoutes.isInternalUrl(pageUrl)) return@runOnUiThread
            lastPagePrintTriggerAtMs = now
            onTriggerPrintOrSavePdf(wv, pageUrl)
        }
    }

    override fun onBridgeDownloadFilenameHint(grant: BridgeGrant, url: String, fileName: String) {
        downloadFilenameHintCache.record(grant.tabId, url, fileName)
    }

    override fun onBridgeClipboardWrite(grant: BridgeGrant, text: String) {
        activity.runOnUiThread {
            webPromptCoordinator.handleClipboardWrite(grant, text)
        }
    }

    override fun onBridgePasswordSubmit(grant: BridgeGrant, username: String, password: String) {
        activity.runOnUiThread {
            webPromptCoordinator.handlePasswordSubmit(grant, username, password)
        }
    }

    override fun onBridgeReadModePrefsChanged(
        grant: BridgeGrant,
        theme: String,
        fontSize: Int,
        lineHeight: Float
    ) {
        activity.runOnUiThread {
            onUpdateGlobalSettings(
                globalSettingsProvider().copy(
                    readModeTheme = theme,
                    readModeFontSize = fontSize,
                    readModeLineHeight = lineHeight
                )
            )
            activity.lifecycleScope.launch(Dispatchers.IO) {
                preferences.setReadModeTheme(theme)
                preferences.setReadModeFontSize(fontSize)
                preferences.setReadModeLineHeight(lineHeight)
            }
        }
    }

    override fun onBridgeReadModeExited(grant: BridgeGrant) {
        activity.runOnUiThread {
            readModeController.onExitedFromPage(grant.tabId)
            omniboxController.updateAddressBarIcons(currentPageUrlProvider())
        }
    }

    fun destroy() {
        activeSuggestJob?.cancel()
        activeSuggestJob = null
    }
}
