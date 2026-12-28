package io.github.daisukikaffuchino.hoshimi.shell

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.PictureInPictureParams
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.http.SslCertificate
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.format.Formatter
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.materialswitch.MaterialSwitch
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogChoices
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogInputs
import io.github.daisukikaffuchino.hoshimi.ui.SafeSystemLaunch
import io.github.daisukikaffuchino.hoshimi.ui.SafeSystemLaunch.launchSafely
import io.github.daisukikaffuchino.hoshimi.ui.MotionTokens
import io.github.daisukikaffuchino.hoshimi.ui.NipponThemeColors
import io.github.daisukikaffuchino.hoshimi.ui.ThemeAttrColors
import io.github.daisukikaffuchino.hoshimi.video.FullscreenVideoOverlayView
import io.github.daisukikaffuchino.hoshimi.video.VideoPlaybackBridge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.BuildConfig
import io.github.daisukikaffuchino.hoshimi.HoshimiApplication
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.adblock.AdBlockActivity
import io.github.daisukikaffuchino.hoshimi.adblock.AdBlockManager
import io.github.daisukikaffuchino.hoshimi.ai.AiAssistantActivity
import io.github.daisukikaffuchino.hoshimi.backup.BackupRestoreActivity
import io.github.daisukikaffuchino.hoshimi.bridge.BookmarkSnapshotItem
import io.github.daisukikaffuchino.hoshimi.bridge.BridgeGrant
import io.github.daisukikaffuchino.hoshimi.bridge.BridgeMemorySnapshot
import io.github.daisukikaffuchino.hoshimi.bridge.BridgeMemoryStore
import io.github.daisukikaffuchino.hoshimi.bridge.BridgePermissions
import io.github.daisukikaffuchino.hoshimi.bridge.BridgeTokenRegistry
import io.github.daisukikaffuchino.hoshimi.bridge.HoshimiBridgeListener
import io.github.daisukikaffuchino.hoshimi.bridge.HoshimiJsBridge
import io.github.daisukikaffuchino.hoshimi.cache.FaviconCache
import io.github.daisukikaffuchino.hoshimi.data.db.dao.BookmarkDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.HistoryDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.TabDao
import io.github.daisukikaffuchino.hoshimi.data.db.entity.BookmarkFolderEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.BookmarkItemEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.PasswordEntryEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.TabEntity
import io.github.daisukikaffuchino.hoshimi.data.model.SiteConfig
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot
import io.github.daisukikaffuchino.hoshimi.databinding.ActivityShellBinding
import io.github.daisukikaffuchino.hoshimi.databinding.DialogBookmarkEditorBinding
import io.github.daisukikaffuchino.hoshimi.databinding.DialogTranslatePageBinding
import io.github.daisukikaffuchino.hoshimi.download.BlobDownloadController
import io.github.daisukikaffuchino.hoshimi.download.ChunkPlanner
import io.github.daisukikaffuchino.hoshimi.download.DownloadCoordinator
import io.github.daisukikaffuchino.hoshimi.download.DownloadsActivity
import io.github.daisukikaffuchino.hoshimi.download.ExternalDownloaderDispatcher
import io.github.daisukikaffuchino.hoshimi.download.MediaSniffer
import io.github.daisukikaffuchino.hoshimi.events.BrowserEventBus
import io.github.daisukikaffuchino.hoshimi.events.BrowserTransientEvent
import io.github.daisukikaffuchino.hoshimi.gesture.BottomBarSwipeGesture
import io.github.daisukikaffuchino.hoshimi.internal.InternalAssetHandler
import io.github.daisukikaffuchino.hoshimi.internal.InternalPageRoutes
import io.github.daisukikaffuchino.hoshimi.library.LibraryActivity
import io.github.daisukikaffuchino.hoshimi.network.NetworkLogActivity
import io.github.daisukikaffuchino.hoshimi.network.NetworkLogStore
import io.github.daisukikaffuchino.hoshimi.network.ProxyConfig
import io.github.daisukikaffuchino.hoshimi.network.ProxyManager
import io.github.daisukikaffuchino.hoshimi.settings.AppNightModeHelper
import io.github.daisukikaffuchino.hoshimi.pass.PasswordVaultActivity
import io.github.daisukikaffuchino.hoshimi.pass.PasswordVaultRepository
import io.github.daisukikaffuchino.hoshimi.read.ReadAloudService
import io.github.daisukikaffuchino.hoshimi.read.ReadModeController
import io.github.daisukikaffuchino.hoshimi.routing.NavigationInputResolver
import io.github.daisukikaffuchino.hoshimi.routing.ShellIntents
import io.github.daisukikaffuchino.hoshimi.routing.UrlHighlightFormatter
import io.github.daisukikaffuchino.hoshimi.scanner.QrCodeGenerator
import io.github.daisukikaffuchino.hoshimi.scanner.ScannerActivity
import io.github.daisukikaffuchino.hoshimi.search.OmniboxSuggestion
import io.github.daisukikaffuchino.hoshimi.search.OmniboxSuggestionAdapter
import io.github.daisukikaffuchino.hoshimi.search.OmniboxSuggestionKind
import io.github.daisukikaffuchino.hoshimi.search.SearchSuggestionParser
import io.github.daisukikaffuchino.hoshimi.search.SearchSuggestionService
import io.github.daisukikaffuchino.hoshimi.settings.BrowserDataCleaner
import io.github.daisukikaffuchino.hoshimi.settings.SettingsActivity
import io.github.daisukikaffuchino.hoshimi.settings.SiteSettingsActivity
import io.github.daisukikaffuchino.hoshimi.shortcut.WebShortcutHelper
import io.github.daisukikaffuchino.hoshimi.site.SiteConfigRepository
import io.github.daisukikaffuchino.hoshimi.site.SiteSettingsResolver
import io.github.daisukikaffuchino.hoshimi.databinding.DialogDownloadConfirmBinding
import io.github.daisukikaffuchino.hoshimi.tabs.IncognitoSessionTransfer
import io.github.daisukikaffuchino.hoshimi.tabs.TabListAdapter
import io.github.daisukikaffuchino.hoshimi.tabs.TabManager
import io.github.daisukikaffuchino.hoshimi.tabs.TabManagerUiState
import io.github.daisukikaffuchino.hoshimi.tabs.TabRowItem
import io.github.daisukikaffuchino.hoshimi.tabs.TabStateStorage
import io.github.daisukikaffuchino.hoshimi.tools.ImageSearchEngine
import io.github.daisukikaffuchino.hoshimi.tools.PageToolsController
import io.github.daisukikaffuchino.hoshimi.tools.WebPageTranslator
import io.github.daisukikaffuchino.hoshimi.userscript.GmGrantFlags
import io.github.daisukikaffuchino.hoshimi.userscript.GmXhrRequest
import io.github.daisukikaffuchino.hoshimi.userscript.HoshimiGmBridge
import io.github.daisukikaffuchino.hoshimi.userscript.HoshimiGmBridgeListener
import io.github.daisukikaffuchino.hoshimi.userscript.ParsedUserScript
import io.github.daisukikaffuchino.hoshimi.userscript.RegisteredMenuCommand
import io.github.daisukikaffuchino.hoshimi.userscript.ScriptRunAt
import io.github.daisukikaffuchino.hoshimi.userscript.UserScriptHeaderParser
import io.github.daisukikaffuchino.hoshimi.userscript.UserScriptManager
import io.github.daisukikaffuchino.hoshimi.userscript.UserScriptsActivity
import io.github.daisukikaffuchino.hoshimi.webview.HoshimiChromeCallbacks
import io.github.daisukikaffuchino.hoshimi.webview.HoshimiWebChromeClient
import io.github.daisukikaffuchino.hoshimi.webview.HoshimiWebView
import io.github.daisukikaffuchino.hoshimi.webview.HoshimiWebViewCallbacks
import io.github.daisukikaffuchino.hoshimi.webview.HoshimiWebViewClient
import io.github.daisukikaffuchino.hoshimi.webview.RenderRecoveryAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * Primary browser shell Activity.
 * - Inherits directly from [FragmentActivity] (zero AppCompat / Material).
 * - Uses explicit Intent routing in [onCreate] & [onNewIntent] (never in-memory navigation bus).
 * - Manages multi-tab LRU freeze pool (max 4 live WebViews) and Multi-Profile incognito isolation
 *   through [TabManager] inside a dedicated [FrameLayout] container.
 * - Serves internal pages under `appassets.androidplatform.net/hoshimi/` with 128-bit Token JS Bridge.
 * - Live-applies 14 per-site `conf` settings + synchronized WebView/OkHttp proxy overrides.
 */
@AndroidEntryPoint
class ShellActivity : FragmentActivity(),
    HoshimiWebViewCallbacks,
    HoshimiChromeCallbacks,
    HoshimiBridgeListener,
    HoshimiGmBridgeListener {

    @Inject
    lateinit var preferences: BrowserPreferences

    @Inject
    lateinit var browserDataCleaner: BrowserDataCleaner

    @Inject
    lateinit var internalAssetHandler: InternalAssetHandler

    @Inject
    lateinit var bookmarkDao: BookmarkDao

    @Inject
    lateinit var historyDao: HistoryDao

    @Inject
    lateinit var tabDao: TabDao

    @Inject
    lateinit var tabStateStorage: TabStateStorage

    @Inject
    lateinit var faviconCache: FaviconCache

    @Inject
    lateinit var searchSuggestionService: SearchSuggestionService

    @Inject
    lateinit var siteConfigRepository: SiteConfigRepository

    @Inject
    lateinit var proxyManager: ProxyManager

    @Inject
    lateinit var eventBus: BrowserEventBus

    @Inject
    lateinit var downloadCoordinator: DownloadCoordinator

    @Inject
    lateinit var blobDownloadController: BlobDownloadController

    @Inject
    lateinit var mediaSniffer: MediaSniffer

    @Inject
    lateinit var networkLogStore: NetworkLogStore

    @Inject
    lateinit var externalDownloaderDispatcher: ExternalDownloaderDispatcher

    @Inject
    lateinit var adBlockManager: AdBlockManager

    @Inject
    lateinit var userScriptManager: UserScriptManager

    @Inject
    lateinit var okHttpClient: OkHttpClient

    @Inject
    lateinit var readModeController: ReadModeController

    @Inject
    lateinit var pageToolsController: PageToolsController

    @Inject
    lateinit var webPageTranslator: WebPageTranslator

    @Inject
    lateinit var passwordVaultRepository: PasswordVaultRepository

    private lateinit var binding: ActivityShellBinding
    private lateinit var tabManager: TabManager
    private lateinit var tabListAdapter: TabListAdapter
    private lateinit var omniboxAdapter: OmniboxSuggestionAdapter

    private val bridgeTokenRegistry = BridgeTokenRegistry()
    private val gmTokenRegistry = BridgeTokenRegistry()
    private val activeGmXhrCalls = ConcurrentHashMap<String, Call>()
    private val bridgeMemoryStore = BridgeMemoryStore(
        BridgeMemorySnapshot(appVersion = BuildConfig.VERSION_NAME)
    )
    private var activeSuggestJob: Job? = null
    private var omniboxSuggestJob: Job? = null
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val blobIoDispatcher = Dispatchers.IO.limitedParallelism(1)
    private var isUpdatingAddressTextProgrammatically: Boolean = false
    private var pendingCrashRecoveryTabs: List<TabEntity> = emptyList()

    private var globalSettings: BrowserSettingsSnapshot = BrowserSettingsSnapshot()
    private var appliedProxySpec: String? = null
    private var isPageLoading: Boolean = false
    private var isImeVisible: Boolean = false
    private var isIncognitoChromeActive: Boolean = false
    private var lastCrashedUrl: String = ""

    private var customFullscreenView: View? = null
    private var customFullscreenOverlay: FullscreenVideoOverlayView? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var isPageInfoOpen: Boolean = false
    private var isFindBarOpen: Boolean = false
    private var isMenuOpen: Boolean = false
    private var isToolboxPageOpen: Boolean = false
    private var isBrowserFullscreen: Boolean = false
    private var isTabSwitcherOpen: Boolean = false
    private var isIncognitoMultiProfileSupported: Boolean = true
    private var appliedThemeColorId: String = ""

    private var isAdMarkModeOpen: Boolean = false
    private var activeAdMarkToken: String? = null
    private var activeAdMarkTabId: String? = null
    private var adMarkPreviewing: Boolean = false
    private var adMarkBarAtTop: Boolean = false
    private var adMarkHasSelector: Boolean = false
    private var lastRenderedActiveTabId: String? = null

    private val translatedTabUrls = HashMap<String, String>()
    private var activeTranslationJob: Job? = null

    private val saveMhtSafLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("multipart/related")
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        val wv = tabManager.activeWebView() ?: return@registerForActivityResult
        pageToolsController.saveOfflineMhtToUri(this, wv, uri) { ok ->
            Toast.makeText(
                this,
                if (ok) R.string.mht_saved_saf_toast else R.string.mht_failed_toast,
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private val savePdfSafLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        val wv = tabManager.activeWebView() ?: return@registerForActivityResult
        pageToolsController.saveWebViewAsPdfToUri(this, wv, uri) { ok ->
            Toast.makeText(
                this,
                if (ok) R.string.pdf_saved_toast else R.string.pdf_failed_toast,
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        // installSplashScreen() switches to postSplashScreenTheme, clearing the Nippon color
        // overlay applied in HoshimiApplication.onActivityPreCreated(); re-apply it here.
        NipponThemeColors.applyToActivity(this)
        splashScreen.setOnExitAnimationListener { splashViewProvider ->
            if (MotionTokens.isReducedMotionEnabled(this)) {
                splashViewProvider.remove()
                return@setOnExitAnimationListener
            }
            val splashView = splashViewProvider.view
            val iconView = runCatching { splashViewProvider.iconView }.getOrNull()
            val interpolator = FastOutSlowInInterpolator()
            iconView?.animate()
                ?.scaleX(1.06f)
                ?.scaleY(1.06f)
                ?.alpha(0f)
                ?.setDuration(180L)
                ?.setInterpolator(interpolator)
                ?.start()
            splashView.animate()
                .alpha(0f)
                .setDuration(180L)
                .setInterpolator(interpolator)
                .withEndAction { splashViewProvider.remove() }
                .start()
        }
        super.onCreate(savedInstanceState)
        appliedThemeColorId = NipponThemeColors.getCachedId(this)
        isBrowserFullscreen = savedInstanceState?.getBoolean(STATE_BROWSER_FULLSCREEN, false) ?: false
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityShellBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyBrowserFullscreenState()

        setupWindowInsets()
        setupTabManager()
        setupTabSwitcher()
        setupMenuOverlay()
        setupControls()
        setupFindBar()
        setupAdMarkBar()
        setupGestures()
        setupBackDispatcher()
        observeStateAndPreferences()

        if (savedInstanceState == null) {
            bootstrapInitialSession(intent)
        } else {
            restoreAfterConfigurationChange(savedInstanceState)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val activeTab = tabManager.activeTab()
        val isIncognito = activeTab?.isIncognito == true
        val activeUrl = currentPageUrl()
        if (!isIncognito && activeUrl.isNotBlank()) {
            outState.putString(STATE_ACTIVE_URL, activeUrl)
        }
        outState.putString(STATE_ACTIVE_TAB_ID, activeTab?.id)
        outState.putBoolean(STATE_ACTIVE_INCOGNITO, isIncognito)
        outState.putBoolean(STATE_BROWSER_FULLSCREEN, isBrowserFullscreen)
        if (!isFinishing) {
            IncognitoSessionTransfer.stash(tabManager.exportSessionForConfigChange())
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && (isBrowserFullscreen || customFullscreenView != null)) {
            applyBrowserFullscreenState()
        }
    }

    private fun restoreAfterConfigurationChange(savedInstanceState: Bundle) {
        val fallbackUrl = savedInstanceState.getString(STATE_ACTIVE_URL).orEmpty().trim()
        val savedActiveTabId = savedInstanceState.getString(STATE_ACTIVE_TAB_ID)
        val transfer = IncognitoSessionTransfer.consume()
        lifecycleScope.launch {
            if (transfer != null && (transfer.normalTabs.isNotEmpty() || transfer.incognitoTabs.isNotEmpty())) {
                tabManager.restoreSessionFromConfigChange(transfer)
            } else {
                val savedTabs = withContext(Dispatchers.IO) { tabDao.getAll() }
                if (savedTabs.isNotEmpty()) {
                    tabManager.restorePersistedTabs(savedTabs, activateTab = false)
                }
            }
            val targetActiveId = transfer?.activeTabId ?: savedActiveTabId
            val allTabs = tabManager.uiState.value.tabs
            when {
                !targetActiveId.isNullOrBlank() && tabManager.hasTab(targetActiveId) -> {
                    tabManager.activateTab(targetActiveId)
                }
                allTabs.isNotEmpty() -> {
                    val candidate = allTabs.maxByOrNull { it.lastVisitedAt }?.id ?: allTabs.last().id
                    tabManager.activateTab(candidate)
                }
                transfer != null -> {
                    val fallbackTab = (transfer.normalTabs + transfer.incognitoTabs.map {
                        io.github.daisukikaffuchino.hoshimi.tabs.TabRecord(id = it.id, url = it.url, isIncognito = true, lastVisitedAt = it.lastVisitedAt)
                    }).maxByOrNull { it.lastVisitedAt }
                    if (fallbackTab != null && tabManager.hasTab(fallbackTab.id)) {
                        tabManager.activateTab(fallbackTab.id)
                    } else {
                        tabManager.openNewTab(InternalPageRoutes.HOME_ASSET_URL, isIncognito = false, activate = true)
                    }
                }
                else -> {
                    val target = fallbackUrl.ifEmpty { InternalPageRoutes.HOME_ASSET_URL }
                    tabManager.openNewTab(
                        InternalPageRoutes.resolveVirtualToAssetUrl(target),
                        isIncognito = false,
                        activate = true
                    )
                }
            }
            renderTabState(tabManager.uiState.value)
            syncActiveTabChrome()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleExplicitIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        val cachedColor = NipponThemeColors.getCachedId(this)
        if (appliedThemeColorId.isNotEmpty() && cachedColor != appliedThemeColorId) {
            recreate()
            return
        }
        tabManager.onResume()
        tabManager.syncUserScriptsForLiveTabs()
    }

    override fun onPause() {
        tabManager.onPause()
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        if (isFinishing) {
            val appScope = (applicationContext as? io.github.daisukikaffuchino.hoshimi.HoshimiApplication)?.appScope
                ?: lifecycleScope
            appScope.launch(Dispatchers.IO) {
                preferences.setCleanExitMarker(true)
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (customFullscreenView != null && supportsPictureInPicture()) {
            runCatching {
                enterPictureInPictureMode(PictureInPictureParams.Builder().build())
            }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        customFullscreenOverlay?.setInPipMode(isInPictureInPictureMode)
        binding.bottomBar.visibility = if (!isInPictureInPictureMode && !isImeVisible) View.VISIBLE else View.GONE
        binding.bottomBarDivider.visibility = if (!isInPictureInPictureMode && !isImeVisible) View.VISIBLE else View.GONE
        if (isInPictureInPictureMode) {
            binding.topBar.visibility = View.GONE
            binding.topBarDivider.visibility = View.GONE
            binding.loadProgressBar.visibility = View.GONE
            binding.crashBanner.visibility = View.GONE
            binding.sessionRecoveryBanner.visibility = View.GONE
            exitInteractiveAdMarking()
            closeFindBar()
            clearAddressBarFocus()
            hidePageInfoPanel()
            hideTabSwitcher()
            hideMenuOverlay()
        } else {
            updateTopBarMode(currentPageUrl())
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.action == MotionEvent.ACTION_DOWN && isPageInfoVisible()) {
            val insideOverlay = isPointInsideView(binding.pageInfoOverlay, ev.rawX, ev.rawY)
            val insideSecurityBtn = isPointInsideView(binding.securityButton, ev.rawX, ev.rawY)
            if (!insideOverlay && !insideSecurityBtn) {
                hidePageInfoPanel()
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun isPointInsideView(view: View, rawX: Float, rawY: Float): Boolean {
        if (view.visibility != View.VISIBLE) return false
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        val left = loc[0].toFloat()
        val top = loc[1].toFloat()
        return rawX >= left && rawX <= left + view.width && rawY >= top && rawY <= top + view.height
    }

    override fun onDestroy() {
        activeSuggestJob?.cancel()
        activeGmXhrCalls.values.forEach { runCatching { it.cancel() } }
        activeGmXhrCalls.clear()
        blobDownloadController.abortAllSessions(bridgeTokenRegistry)
        exitFullscreenIfActive()
        if (isFinishing) {
            IncognitoSessionTransfer.clear()
        }
        tabManager.destroy()
        bridgeTokenRegistry.revokeAll()
        gmTokenRegistry.revokeAll()
        super.onDestroy()
    }

    private fun setupWindowInsets() {
        val baseTopBarPaddingTop = binding.topBar.paddingTop
        val baseBottomBarPaddingBottom = binding.bottomBar.paddingBottom
        val baseTabSheetPaddingBottom = binding.tabSwitcherSheet.paddingBottom
        val baseMenuSheetPaddingBottom = binding.menuSheet.paddingBottom
        val baseRootPaddingLeft = binding.rootContainer.paddingLeft
        val baseRootPaddingRight = binding.rootContainer.paddingRight

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootContainer) { view, windowInsets ->
            val systemBars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            val cutout = windowInsets.getInsets(WindowInsetsCompat.Type.displayCutout())
            val imeInsets = windowInsets.getInsets(WindowInsetsCompat.Type.ime())
            val imeShown = windowInsets.isVisible(WindowInsetsCompat.Type.ime())
            isImeVisible = imeShown

            view.setPadding(
                baseRootPaddingLeft + maxOf(systemBars.left, cutout.left),
                view.paddingTop,
                baseRootPaddingRight + maxOf(systemBars.right, cutout.right),
                view.paddingBottom
            )

            val topInset = if (customFullscreenView != null || isInPictureInPictureMode || isBrowserFullscreen) {
                0
            } else {
                maxOf(systemBars.top, cutout.top)
            }
            binding.topBar.setPadding(
                binding.topBar.paddingLeft,
                baseTopBarPaddingTop + topInset,
                binding.topBar.paddingRight,
                binding.topBar.paddingBottom
            )

            val showBottomChrome = customFullscreenView == null && !isInPictureInPictureMode && !imeShown
            binding.bottomBar.visibility = if (showBottomChrome) View.VISIBLE else View.GONE
            binding.bottomBarDivider.visibility = if (showBottomChrome) View.VISIBLE else View.GONE
            val bottomNavInset = if (isBrowserFullscreen) 0 else systemBars.bottom
            binding.bottomBar.setPadding(
                binding.bottomBar.paddingLeft,
                binding.bottomBar.paddingTop,
                binding.bottomBar.paddingRight,
                baseBottomBarPaddingBottom + bottomNavInset
            )

            // Push web content and findBar cleanly above the soft keyboard when IME is visible.
            binding.browserContent.setPadding(
                binding.browserContent.paddingLeft,
                binding.browserContent.paddingTop,
                binding.browserContent.paddingRight,
                if (imeShown) imeInsets.bottom else 0
            )

            binding.tabSwitcherSheet.setPadding(
                binding.tabSwitcherSheet.paddingLeft,
                binding.tabSwitcherSheet.paddingTop,
                binding.tabSwitcherSheet.paddingRight,
                baseTabSheetPaddingBottom + systemBars.bottom
            )
            binding.menuSheet.setPadding(
                binding.menuSheet.paddingLeft,
                binding.menuSheet.paddingTop,
                binding.menuSheet.paddingRight,
                baseMenuSheetPaddingBottom + systemBars.bottom
            )
            syncSystemBarAppearance()
            windowInsets
        }
        ViewCompat.requestApplyInsets(binding.rootContainer)
    }

    private fun syncSystemBarAppearance() {
        val isSystemDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !isSystemDark && !isIncognitoChromeActive
        controller.isAppearanceLightNavigationBars = !isSystemDark && !isIncognitoChromeActive
    }

    private fun setupTabManager() {
        var managerRef: TabManager? = null
        val jsBridge = HoshimiJsBridge(
            tokenRegistry = bridgeTokenRegistry,
            memoryStore = bridgeMemoryStore,
            listener = this,
            currentOriginProvider = { managerRef?.currentActiveOrigin() },
            isTabIncognitoProvider = { tabId -> managerRef?.isTabIncognito(tabId) == true }
        )
        val gmBridge = HoshimiGmBridge(
            tokenRegistry = gmTokenRegistry,
            userScriptManager = userScriptManager,
            listener = this,
            currentOriginProvider = { managerRef?.currentActiveOrigin() }
        )
        val siteConfigProvider: (String?) -> io.github.daisukikaffuchino.hoshimi.site.EffectiveSiteConfig =
            { url -> siteConfigRepository.resolveForUrl(url, globalSettings) }

        tabManager = TabManager(
            context = this,
            container = binding.webViewContainer,
            webViewClient = HoshimiWebViewClient(
                callbacks = this,
                internalAssetHandler = internalAssetHandler,
                adBlockManager = adBlockManager,
                pageUrlForWebViewProvider = { wv -> managerRef?.findPageUrlForWebView(wv) },
                tabIdForWebViewProvider = { wv -> managerRef?.findTabIdForWebView(wv) },
                siteConfigProvider = siteConfigProvider,
                ignoreSslErrorsProvider = { globalSettings.ignoreSslErrors },
                networkLogStore = networkLogStore
            ),
            webChromeClient = HoshimiWebChromeClient(this, siteConfigProvider),
            tokenRegistry = bridgeTokenRegistry,
            jsBridge = jsBridge,
            gmTokenRegistry = gmTokenRegistry,
            gmBridge = gmBridge,
            userScriptManager = userScriptManager,
            appVersion = BuildConfig.VERSION_NAME,
            tabDao = tabDao,
            historyDao = historyDao,
            stateStorage = tabStateStorage,
            siteConfigRepository = siteConfigRepository,
            globalSettingsProvider = { globalSettings },
            downloadListener = ::handleWebViewDownload,
            onTabCleared = { tabId ->
                mediaSniffer.clearForTab(tabId)
                networkLogStore.clearForTab(tabId)
                adBlockManager.clearTabCounter(tabId)
                readModeController.clearTab(tabId)
                blobDownloadController.abortSessionsForTab(tabId, bridgeTokenRegistry)
            },
            onImageLongPressed = { imageUrl ->
                showImageLongPressDialog(imageUrl)
            },
            cosmeticScriptProvider = { url ->
                val effective = siteConfigRepository.resolveForUrl(url, globalSettings)
                if (effective.adBlock) {
                    adBlockManager.buildCosmeticInjectionScript(effective.domain, url)
                } else {
                    null
                }
            },
            ioScope = lifecycleScope
        )
        managerRef = tabManager
    }

    private fun setupTabSwitcher() {
        tabListAdapter = TabListAdapter(
            faviconCache = faviconCache,
            thumbnailProvider = tabManager::getThumbnail,
            uiScope = lifecycleScope,
            onSelectTab = { tabId ->
                hideTabSwitcher()
                hideCrashBanner()
                tabManager.activateTab(tabId)
                syncActiveTabChrome()
            },
            onCloseTab = { tabId ->
                val closed = tabManager.closeTab(tabId)
                syncActiveTabChrome()
                if (closed != null &&
                    !closed.isIncognito &&
                    globalSettings.showUndoCloseTabToast &&
                    closed.url.isNotBlank() &&
                    !InternalPageRoutes.isInternalUrl(closed.url)
                ) {
                    val label = getString(R.string.snackbar_tab_closed, closed.title.ifBlank { closed.url })
                    Snackbar.make(binding.root, label, Snackbar.LENGTH_LONG)
                        .setAction(R.string.snackbar_undo) {
                            tabManager.openNewTab(closed.url, isIncognito = false, activate = true)
                            syncActiveTabChrome()
                        }
                        .show()
                }
            }
        )
        binding.tabsRecyclerView.layoutManager = GridLayoutManager(
            this,
            resources.getInteger(R.integer.tab_grid_span_count)
        )
        binding.tabsRecyclerView.adapter = tabListAdapter

        binding.tabCountButtonContainer.setOnClickListener {
            hideMenuOverlay()
            showTabSwitcher()
        }
        binding.tabSwitcherOverlay.setOnClickListener { hideTabSwitcher() }
        binding.newNormalTabButton.setOnClickListener {
            hideTabSwitcher()
            hideCrashBanner()
            tabManager.openNewTab(resolvedHomeUrl(), isIncognito = false, activate = true)
            syncActiveTabChrome()
        }
        binding.newIncognitoTabButton.setOnClickListener {
            hideTabSwitcher()
            hideCrashBanner()
            tabManager.openNewTab(resolvedHomeUrl(), isIncognito = true, activate = true)
            syncActiveTabChrome()
        }
        binding.sniffQuickButton.setOnClickListener {
            showSniffedMediaDialog()
        }
        binding.closeAllIncognitoButton.setOnClickListener {
            tabManager.closeAllIncognitoTabs()
            syncActiveTabChrome()
        }
    }

    private fun setupMenuOverlay() {
        binding.menuButton.setOnClickListener {
            hideTabSwitcher()
            showMenuOverlay()
        }
        binding.menuOverlay.setOnClickListener { hideMenuOverlay() }

        binding.homeButton.setOnClickListener {
            hideCrashBanner()
            val home = resolvedHomeUrl()
            tabManager.loadUrlInActiveTab(home)
            updateAddressText(home)
            updateNavButtons()
        }

        binding.homeIncognitoButton.setOnClickListener {
            promptExitIncognitoMode()
        }
        binding.addressIncognitoIndicator.setOnClickListener {
            promptExitIncognitoMode()
        }

        binding.securityButton.setOnClickListener {
            if (binding.addressInput.hasFocus()) return@setOnClickListener
            val url = currentPageUrl()
            if (InternalPageRoutes.isInternalUrl(url) || currentExternalDomain() == null) {
                return@setOnClickListener
            }
            if (isPageInfoVisible()) {
                hidePageInfoPanel()
            } else {
                showPageInfoPanel()
            }
        }

        setupOmniboxAndPageInfo()

        binding.addressClearButton.setOnClickListener {
            binding.addressInput.setText("")
            binding.addressClearButton.visibility = View.GONE
            refreshOmniboxSuggestions("")
        }
        binding.addressGoButton.setOnClickListener {
            submitAddressBar()
        }

        binding.addressActionButton.setOnClickListener {
            val wv = tabManager.activeWebView() ?: return@setOnClickListener
            if (isPageLoading) {
                wv.stopLoading()
            } else {
                hideCrashBanner()
                val current = wv.url.orEmpty()
                if (InternalPageRoutes.isInternalUrl(current) &&
                    current.substringBefore('?').equals(InternalPageRoutes.ERROR_ASSET_URL, ignoreCase = true)
                ) {
                    val retryUrl = InternalPageRoutes.extractQueryParam(current, "url").orEmpty()
                    if (retryUrl.isNotBlank()) {
                        navigateTo(retryUrl)
                        return@setOnClickListener
                    }
                }
                tabManager.syncUserScriptsForLiveTabs()
                wv.reload()
            }
        }

        binding.addressInput.setOnFocusChangeListener { _, hasFocus ->
            MotionTokens.animateTopBarTransition(binding.topBar, enteringEdit = hasFocus)
            if (hasFocus) {
                hidePageInfoPanel()
                val editableUrl = InternalPageRoutes.toDisplayUrl(currentPageUrl())
                setAddressInputTextProgrammatically(editableUrl)
                binding.addressInput.selectAll()
                updateTopBarMode(currentPageUrl())
                showOmniboxOverlay()
                refreshOmniboxSuggestions("")
            } else {
                hideOmniboxOverlay()
                updateAddressText(currentPageUrl())
            }
            updateAddressBarIcons(currentPageUrl())
        }
        binding.addressInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (isUpdatingAddressTextProgrammatically) return
                if (binding.addressInput.hasFocus()) {
                    updateAddressBarIcons(currentPageUrl())
                    refreshOmniboxSuggestions(s?.toString().orEmpty())
                }
            }
        })

        binding.menuBookmarkTile.setOnClickListener {
            hideMenuOverlay()
            openBookmarkDialogForCurrentPage()
        }

        binding.menuBookmarksTile.setOnClickListener {
            hideMenuOverlay()
            startActivity(LibraryActivity.createIntent(this, LibraryActivity.PAGE_BOOKMARKS))
        }

        binding.menuHistoryTile.setOnClickListener {
            hideMenuOverlay()
            startActivity(LibraryActivity.createIntent(this, LibraryActivity.PAGE_HISTORY))
        }

        binding.menuDownloadsTile.setOnClickListener {
            hideMenuOverlay()
            startActivity(DownloadsActivity.createIntent(this))
        }

        binding.menuDesktopTile.setOnClickListener {
            hideMenuOverlay()
            toggleDesktopModeForCurrentSiteOrGlobal()
        }
        binding.menuDesktopTile.setOnLongClickListener {
            hideMenuOverlay()
            showQuickUserAgentDialog()
            true
        }

        binding.menuScanTile.setOnClickListener {
            hideMenuOverlay()
            startActivity(ScannerActivity.createIntent(this))
        }

        binding.toolMarkAdTile.setOnClickListener {
            hideMenuOverlay()
            startInteractiveAdMarking()
        }

        binding.menuAdBlockTile.setOnClickListener {
            hideMenuOverlay()
            startActivity(AdBlockActivity.createIntent(this))
        }

        binding.menuToolsTile.setOnClickListener {
            showToolboxMenuPage(animate = true)
        }

        binding.menuToolboxBackButton.setOnClickListener {
            showMainMenuPage(animate = true)
        }

        binding.toolFullscreenTile.setOnClickListener {
            hideMenuOverlay()
            toggleBrowserFullscreen()
        }
        binding.toolImageModeTile.setOnClickListener {
            hideMenuOverlay()
            showImageLoadModeDialog()
        }
        binding.toolAiTile.setOnClickListener {
            hideMenuOverlay()
            openAiAssistantWithPageContext()
        }
        binding.toolOpenOtherAppTile.setOnClickListener {
            val url = currentPageUrl()
            hideMenuOverlay()
            if (url.isBlank() || InternalPageRoutes.isInternalUrl(url)) {
                Toast.makeText(this, R.string.page_tool_internal_unavailable_toast, Toast.LENGTH_SHORT).show()
            } else {
                SafeSystemLaunch.openUrlInOtherApp(this, url, getString(R.string.toolbox_open_in_other_app))
            }
        }
        binding.toolViewSourceTile.setOnClickListener {
            val url = currentPageUrl()
            val isIncognito = tabManager.activeTab()?.isIncognito == true
            hideMenuOverlay()
            if (url.isBlank() || InternalPageRoutes.isInternalUrl(url) ||
                url.startsWith("view-source:", ignoreCase = true)
            ) {
                Toast.makeText(this, R.string.page_tool_internal_unavailable_toast, Toast.LENGTH_SHORT).show()
            } else {
                tabManager.openNewTab("view-source:$url", isIncognito = isIncognito, activate = true)
            }
        }
        binding.toolNetworkLogTile.setOnClickListener {
            val tab = tabManager.activeTab()
            val url = currentPageUrl()
            hideMenuOverlay()
            if (tab == null || networkLogStore.countForTab(tab.id) == 0) {
                Toast.makeText(this, R.string.network_log_empty_toast, Toast.LENGTH_SHORT).show()
            } else {
                startActivity(NetworkLogActivity.createIntent(this, tab.id, url, tab.isIncognito))
            }
        }

        binding.toolReadModeTile.setOnClickListener {
            hideMenuOverlay()
            toggleReadMode()
        }
        binding.toolReadAloudTile.setOnClickListener {
            hideMenuOverlay()
            startReadAloudForCurrentPage()
        }
        binding.toolTranslateTile.setOnClickListener {
            val wv = tabManager.activeWebView()
            hideMenuOverlay()
            if (wv != null) showTranslatePageDialog(wv)
        }
        binding.toolFindTile.setOnClickListener {
            hideMenuOverlay()
            openFindBar()
        }
        binding.toolFreeSelectTile.setOnClickListener {
            val wv = tabManager.activeWebView()
            hideMenuOverlay()
            if (wv != null) {
                val url = currentPageUrl()
                if (url.isBlank() || InternalPageRoutes.isInternalUrl(url)) {
                    Toast.makeText(this, R.string.page_tool_internal_unavailable_toast, Toast.LENGTH_SHORT).show()
                } else {
                    showFreeSelectDialog(wv)
                }
            }
        }
        binding.toolSaveMhtTile.setOnClickListener {
            val wv = tabManager.activeWebView()
            val pageUrl = currentPageUrl()
            val pageTitle = wv?.title?.trim().orEmpty().ifBlank { currentExternalDomain().orEmpty() }
            hideMenuOverlay()
            if (wv == null || pageUrl.isBlank() || InternalPageRoutes.isInternalUrl(pageUrl)) {
                Toast.makeText(this, R.string.page_tool_internal_unavailable_toast, Toast.LENGTH_SHORT).show()
            } else {
                val safeBase = pageToolsController.sanitizeFileBase(pageTitle, "page_${System.currentTimeMillis()}")
                saveMhtSafLauncher.launchSafely(this, "$safeBase.mht")
            }
        }
        binding.toolPrintPdfTile.setOnClickListener {
            val wv = tabManager.activeWebView()
            val pageUrl = currentPageUrl()
            val pageTitle = wv?.title?.trim().orEmpty().ifBlank { currentExternalDomain().orEmpty() }
            hideMenuOverlay()
            if (wv == null || pageUrl.isBlank() || InternalPageRoutes.isInternalUrl(pageUrl)) {
                Toast.makeText(this, R.string.page_tool_internal_unavailable_toast, Toast.LENGTH_SHORT).show()
            } else if (!pageToolsController.printOrSavePdf(this, wv, pageTitle)) {
                Toast.makeText(this, R.string.pdf_fallback_saf_toast, Toast.LENGTH_SHORT).show()
                val safeBase = pageToolsController.sanitizeFileBase(pageTitle, "page_${System.currentTimeMillis()}")
                savePdfSafLauncher.launchSafely(this, "$safeBase.pdf")
            }
        }
        binding.toolPinShortcutTile.setOnClickListener {
            hideMenuOverlay()
            pinCurrentPageToLauncher()
        }
        binding.toolAutofillPassTile.setOnClickListener {
            hideMenuOverlay()
            triggerAutofillForCurrentSite()
        }
        binding.toolSavePassTile.setOnClickListener {
            hideMenuOverlay()
            showSavePasswordForSiteDialog()
        }

        binding.menuShareTile.setOnClickListener {
            val url = currentPageUrl()
            val title = tabManager.activeWebView()?.title?.trim().orEmpty()
            hideMenuOverlay()
            if (url.isBlank() || InternalPageRoutes.isInternalUrl(url)) {
                Toast.makeText(this, R.string.menu_share_unavailable, Toast.LENGTH_SHORT).show()
            } else {
                val shareText = if (title.isNotEmpty()) "$title\n$url" else url
                SafeSystemLaunch.shareTextSafely(this, shareText, getString(R.string.menu_share_short))
            }
        }

        binding.menuNightModeTile.setOnClickListener {
            hideMenuOverlay()
            toggleNightModeFromMenu()
        }

        binding.menuSettingsTile.setOnClickListener {
            hideMenuOverlay()
            startActivity(SettingsActivity.createIntent(this))
        }

        binding.menuExitTile.setOnClickListener {
            hideMenuOverlay()
            val clearMask = globalSettings.clearOnExitMask
            lifecycleScope.launch {
                if (clearMask != 0) {
                    browserDataCleaner.clear(clearMask) {
                        tabManager.activeWebView()?.clearCache(true)
                    }
                }
                withContext(Dispatchers.IO) {
                    preferences.setCleanExitMarker(true)
                }
                finishAndRemoveTask()
            }
        }

        binding.menuVaultButton.setOnClickListener {
            hideMenuOverlay()
            startActivity(PasswordVaultActivity.createIntent(this))
        }

        binding.menuSniffedMediaButton.setOnClickListener {
            hideMenuOverlay()
            showSniffedMediaDialog()
        }

        binding.menuScriptCommandsButton.setOnClickListener {
            hideMenuOverlay()
            showScriptMenuCommandsDialog()
        }
    }

    private fun setupControls() {
        binding.backButton.setOnClickListener {
            tabManager.activeWebView()?.takeIf { it.canGoBack() }?.goBack()
        }
        binding.forwardButton.setOnClickListener {
            tabManager.activeWebView()?.takeIf { it.canGoForward() }?.goForward()
        }
        binding.sessionRecoveryRestoreButton.setOnClickListener {
            val toRestore = pendingCrashRecoveryTabs
            pendingCrashRecoveryTabs = emptyList()
            binding.sessionRecoveryBanner.visibility = View.GONE
            if (toRestore.isNotEmpty()) {
                tabManager.restorePersistedTabs(toRestore)
                syncActiveTabChrome()
            }
        }
        binding.sessionRecoveryDismissButton.setOnClickListener {
            pendingCrashRecoveryTabs = emptyList()
            binding.sessionRecoveryBanner.visibility = View.GONE
            lifecycleScope.launch(Dispatchers.IO) {
                tabDao.clearAll()
                tabStateStorage.pruneOrphanPersistentStates(
                    tabManager.uiState.value.tabs.filter { !it.isIncognito }.mapTo(HashSet()) { it.id }
                )
            }
        }
        binding.crashReloadButton.setOnClickListener {
            val target = lastCrashedUrl
            hideCrashBanner()
            if (target.isNotBlank()) {
                tabManager.loadUrlInActiveTab(target)
            } else {
                tabManager.loadHomeInActiveTab()
            }
        }
        binding.crashHomeButton.setOnClickListener {
            hideCrashBanner()
            tabManager.loadHomeInActiveTab()
        }
        binding.addressInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                submitAddressBar()
                true
            } else {
                false
            }
        }
        updateNavButtons()
    }

    private fun setupFindBar() {
        binding.findQueryInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val query = s?.toString().orEmpty()
                val wv = tabManager.activeWebView() ?: return
                wv.setFindListener { activeMatchOrdinal, numberOfMatches, _ ->
                    val current = if (numberOfMatches > 0) activeMatchOrdinal + 1 else 0
                    binding.findMatchesLabel.text = "$current/$numberOfMatches"
                }
                if (query.isEmpty()) {
                    wv.clearMatches()
                    binding.findMatchesLabel.text = "0/0"
                } else {
                    wv.findAllAsync(query)
                }
            }
        })
        binding.findQueryInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                tabManager.activeWebView()?.findNext(true)
                true
            } else {
                false
            }
        }
        binding.findPrevButton.setOnClickListener {
            tabManager.activeWebView()?.findNext(false)
        }
        binding.findNextButton.setOnClickListener {
            tabManager.activeWebView()?.findNext(true)
        }
        binding.findCloseButton.setOnClickListener {
            closeFindBar()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupGestures() {
        val thresholdPx = 48f * resources.displayMetrics.density
        binding.bottomBar.setOnTouchListener(
            BottomBarSwipeGesture(
                swipeThresholdPx = thresholdPx,
                onSwipeNextTab = {
                    if (tabManager.activateRelativeTab(+1)) {
                        syncActiveTabChrome()
                    }
                },
                onSwipePrevTab = {
                    if (tabManager.activateRelativeTab(-1)) {
                        syncActiveTabChrome()
                    }
                }
            )
        )
    }

    private fun openAiAssistantWithPageContext() {
        val wv = tabManager.activeWebView()
        val url = currentPageUrl()
        if (wv == null || InternalPageRoutes.isInternalUrl(url)) {
            startActivity(AiAssistantActivity.createIntent(this))
            return
        }
        readModeController.extractReadableText(wv) { title, plainText ->
            startActivity(
                AiAssistantActivity.createIntent(
                    context = this,
                    pageTitle = title.ifBlank { wv.title.orEmpty() },
                    pageUrl = url,
                    pageText = plainText.take(6000)
                )
            )
        }
    }

    private fun pinCurrentPageToLauncher() {
        val url = currentPageUrl()
        if (url.isBlank() || InternalPageRoutes.isInternalUrl(url)) {
            Toast.makeText(this, R.string.shortcut_internal_unavailable_toast, Toast.LENGTH_SHORT).show()
            return
        }
        val title = tabManager.activeWebView()?.title?.trim().orEmpty().ifBlank { currentExternalDomain().orEmpty() }
        lifecycleScope.launch {
            val icon = faviconCache.getOrLoad(url)
            val ok = WebShortcutHelper.pinWebPage(this@ShellActivity, url, title, icon)
            Toast.makeText(
                this@ShellActivity,
                if (ok) R.string.shortcut_pinned_toast else R.string.shortcut_unsupported_toast,
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun setupBackDispatcher() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    val activeTabId = tabManager.activeTab()?.id
                    val activeWebView = tabManager.activeWebView()
                    if (readModeController.isActive(activeTabId)) {
                        readModeController.tryExitFromBack(activeTabId, activeWebView) {
                            handleRemainingBackPressed(this)
                        }
                        return
                    }
                    handleRemainingBackPressed(this)
                }
            }
        )
    }

    private fun handleRemainingBackPressed(callback: OnBackPressedCallback) {
        when {
            customFullscreenView != null -> exitFullscreenIfActive()
            isAdMarkModeOpen -> exitInteractiveAdMarking()
            isFindBarVisible() -> closeFindBar()
            isMenuOverlayVisible() -> {
                if (isToolboxPageOpen) showMainMenuPage(animate = true) else hideMenuOverlay()
            }
            isTabSwitcherVisible() -> hideTabSwitcher()
            isPageInfoVisible() -> hidePageInfoPanel()
            binding.addressInput.hasFocus() -> clearAddressBarFocus()
            tabManager.activeWebView()?.canGoBack() == true -> {
                tabManager.activeWebView()?.goBack()
            }
            else -> {
                callback.isEnabled = false
                onBackPressedDispatcher.onBackPressed()
            }
        }
    }

    private fun observeStateAndPreferences() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    tabManager.uiState.collect { state ->
                        renderTabState(state)
                    }
                }
                launch {
                    preferences.settingsFlow.collect { snapshot ->
                        globalSettings = snapshot
                        renderSniffQuickButton()
                        if (customFullscreenOverlay == null) {
                            applyConfiguredScreenOrientation(snapshot.screenOrientationMode)
                        }
                        if (appliedProxySpec != snapshot.customProxySpec) {
                            appliedProxySpec = snapshot.customProxySpec
                            proxyManager.apply(ProxyConfig.parse(snapshot.customProxySpec))
                        }
                        val cachedTheme = NipponThemeColors.getCachedId(this@ShellActivity)
                        if (snapshot.themeColorId != cachedTheme) {
                            NipponThemeColors.saveCachedId(this@ShellActivity, snapshot.themeColorId)
                        }
                        val themeChanged = bridgeMemoryStore.get().themeColorId != snapshot.themeColorId
                        bridgeMemoryStore.update { current ->
                            current.copy(
                                searchEngineTemplate = snapshot.defaultSearchEngineUrl,
                                engineHost = SearchSuggestionParser.extractHostFromTemplate(
                                    snapshot.defaultSearchEngineUrl
                                ),
                                themeColorId = snapshot.themeColorId
                            )
                        }
                        if (themeChanged) {
                            tabManager.notifyInternalBookmarksUpdated()
                        }
                    }
                }
                launch {
                    bookmarkDao.observeHomePinnedItems().collect { pinnedBookmarks ->
                        val items = pinnedBookmarks.map { entity ->
                            BookmarkSnapshotItem(
                                id = entity.id,
                                title = entity.title,
                                url = entity.url
                            )
                        }
                        bridgeMemoryStore.update { it.copy(bookmarks = items) }
                        tabManager.notifyInternalBookmarksUpdated()
                    }
                }
                launch {
                    eventBus.events.collect { event ->
                        when (event) {
                            is BrowserTransientEvent.SiteConfigUpdated -> {
                                tabManager.reapplySiteConfigToActiveTab(
                                    targetDomain = event.domain,
                                    reload = true
                                )
                            }

                            BrowserTransientEvent.GlobalSettingsUpdated -> {
                                tabManager.reapplySiteConfigToActiveTab(
                                    targetDomain = null,
                                    reload = true
                                )
                            }

                            BrowserTransientEvent.AdBlockRulesUpdated -> {
                                // Refresh cosmetic CSS and reload so restored marked elements immediately reappear.
                                val wv = tabManager.activeWebView()
                                val url = currentPageUrl()
                                if (wv != null && !InternalPageRoutes.isInternalUrl(url)) {
                                    injectCosmeticAdBlockIfEnabled(wv, url)
                                    tabManager.syncUserScriptsForLiveTabs()
                wv.reload()
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun bootstrapInitialSession(initialIntent: Intent?) {
        val handledExplicit = handleExplicitIntent(initialIntent)
        lifecycleScope.launch {
            val (wasCleanExit, restoreMode, savedTabs) = withContext(Dispatchers.IO) {
                val snap = preferences.settingsFlow.first()
                preferences.setCleanExitMarker(false)
                val persisted = tabDao.getAll()
                Triple(snap.cleanExitMarker, snap.startupRestoreMode, persisted)
            }

            if (handledExplicit) {
                if (!wasCleanExit && savedTabs.isNotEmpty()) {
                    when (restoreMode) {
                        BrowserSettingsSnapshot.RESTORE_ASK -> showSessionRecoveryBanner(savedTabs)
                        else -> Unit
                    }
                }
                return@launch
            }

            when {
                restoreMode == BrowserSettingsSnapshot.RESTORE_DISABLED || savedTabs.isEmpty() -> {
                    tabManager.openNewTab(resolvedHomeUrl(), isIncognito = false, activate = true)
                    syncActiveTabChrome()
                }

                restoreMode == BrowserSettingsSnapshot.RESTORE_ALWAYS -> {
                    tabManager.restorePersistedTabs(savedTabs)
                    syncActiveTabChrome()
                }

                !wasCleanExit -> {
                    tabManager.openNewTab(resolvedHomeUrl(), isIncognito = false, activate = true)
                    showSessionRecoveryBanner(savedTabs)
                }

                else -> {
                    tabManager.restorePersistedTabs(savedTabs)
                    syncActiveTabChrome()
                }
            }
        }
    }

    private fun resolvedHomeUrl(): String = when (globalSettings.homePageMode) {
        BrowserSettingsSnapshot.HOME_BLANK -> "about:blank"
        BrowserSettingsSnapshot.HOME_CUSTOM -> {
            val raw = globalSettings.customHomePageUrl.trim()
            if (raw.isEmpty()) {
                InternalPageRoutes.HOME_ASSET_URL
            } else if (raw.contains("://")) {
                raw
            } else {
                "https://$raw"
            }
        }
        else -> InternalPageRoutes.HOME_ASSET_URL
    }

    private fun renderSniffQuickButton() {
        val tabId = tabManager.activeTab()?.id
        val count = if (tabId != null) mediaSniffer.countForTab(tabId) else 0
        if (globalSettings.autoShowSniffButton && count > 0 && !isInPictureInPictureMode) {
            binding.sniffQuickButton.text = getString(R.string.sniff_quick_button_label, count)
            binding.sniffQuickButton.visibility = View.VISIBLE
        } else {
            binding.sniffQuickButton.visibility = View.GONE
        }
    }

    private fun showSessionRecoveryBanner(savedTabs: List<TabEntity>) {
        pendingCrashRecoveryTabs = savedTabs
        binding.sessionRecoveryText.text = getString(R.string.session_recovery_message, savedTabs.size)
        binding.sessionRecoveryBanner.visibility = View.VISIBLE
    }

    private fun renderTabState(state: TabManagerUiState) {
        if (lastRenderedActiveTabId != null && lastRenderedActiveTabId != state.activeTabId) {
            exitInteractiveAdMarking()
        }
        lastRenderedActiveTabId = state.activeTabId
        val count = state.tabs.size.coerceAtLeast(1)
        binding.tabCountButton.text = if (count > 99) "99+" else count.toString()
        val isIncognito = state.isActiveIncognito
        isIncognitoChromeActive = isIncognito
        isIncognitoMultiProfileSupported = state.incognitoMultiProfileSupported
        binding.tabCountButton.background = createTabCountDrawable(isIncognito)
        binding.tabCountButton.setTextColor(
            ContextCompat.getColor(
                this,
                if (isIncognito) R.color.hoshimi_incognito_accent else R.color.md_theme_onSurface
            )
        )
        binding.topBar.setBackgroundColor(
            ContextCompat.getColor(
                this,
                if (isIncognito) R.color.hoshimi_incognito_bg else R.color.md_theme_surfaceContainerLow
            )
        )
        binding.rootContainer.setBackgroundColor(
            ContextCompat.getColor(
                this,
                if (isIncognito) R.color.hoshimi_incognito_bg else R.color.md_theme_surface
            )
        )
        binding.webViewContainer.setBackgroundColor(
            ContextCompat.getColor(
                this,
                if (isIncognito) R.color.hoshimi_incognito_bg else R.color.md_theme_surface
            )
        )
        binding.bottomBar.setBackgroundColor(
            ContextCompat.getColor(
                this,
                if (isIncognito) R.color.hoshimi_incognito_bg else R.color.md_theme_surfaceContainerLow
            )
        )
        binding.bottomBarDivider.setBackgroundColor(
            ContextCompat.getColor(
                this,
                if (isIncognito) R.color.hoshimi_incognito_outline else R.color.md_theme_outlineVariant
            )
        )
        val navIconTint = ColorStateList.valueOf(
            ContextCompat.getColor(
                this,
                if (isIncognito) R.color.hoshimi_incognito_fg else R.color.md_theme_onSurface
            )
        )
        binding.backButton.imageTintList = navIconTint
        binding.forwardButton.imageTintList = navIconTint
        binding.homeButton.imageTintList = navIconTint
        binding.menuButton.imageTintList = navIconTint
        binding.addressPill.background = createAddressPillDrawable(isIncognito)
        updateTopBarMode(currentPageUrl())
        binding.addressInput.setTextColor(
            ContextCompat.getColor(
                this,
                if (isIncognito) R.color.hoshimi_incognito_fg else R.color.md_theme_onSurface
            )
        )
        binding.addressInput.setHintTextColor(
            ContextCompat.getColor(
                this,
                if (isIncognito) R.color.hoshimi_incognito_accent else R.color.md_theme_onSurfaceVariant
            )
        )
        val actionTint = ColorStateList.valueOf(
            ContextCompat.getColor(
                this,
                if (isIncognito) R.color.hoshimi_incognito_fg else R.color.md_theme_onSurfaceVariant
            )
        )
        binding.addressActionButton.imageTintList = actionTint
        binding.addressClearButton.imageTintList = actionTint
        binding.addressGoButton.imageTintList = actionTint
        applyIncognitoChromeTheme(isIncognito)
        updateAddressBarIcons(currentPageUrl())
        syncSystemBarAppearance()

        binding.tabSheetTitle.text = getString(R.string.tabs_sheet_title, state.tabs.size)
        binding.closeAllIncognitoButton.visibility =
            if (state.incognitoCount > 0) View.VISIBLE else View.GONE

        tabListAdapter.submitList(
            state.tabs.map { tab ->
                TabRowItem(
                    record = tab,
                    isActive = tab.id == state.activeTabId,
                    thumbnailVersion = state.thumbnailVersions[tab.id] ?: 0L
                )
            }
        )
    }

    private fun handleExplicitIntent(incoming: Intent?): Boolean {
        if (incoming == null) return false
        val isInternal = ShellIntents.isInternalIntent(incoming)
        return when (incoming.action) {
            ShellIntents.ACTION_OPEN_URL -> {
                val url = incoming.getStringExtra(ShellIntents.EXTRA_URL).orEmpty().trim()
                if (url.isEmpty()) return false
                if (!isInternal) {
                    val isSafeExternal = url.startsWith("http://", ignoreCase = true) ||
                        url.startsWith("https://", ignoreCase = true)
                    if (!isSafeExternal) return false
                    openUrlFromIntent(url, newTab = true, incognito = false)
                    return true
                }
                val newTab = incoming.getBooleanExtra(ShellIntents.EXTRA_NEW_TAB, false)
                val incognito = incoming.getBooleanExtra(ShellIntents.EXTRA_INCOGNITO, false)
                openUrlFromIntent(url, newTab = newTab, incognito = incognito)
                true
            }

            ShellIntents.ACTION_OPEN_TABS -> {
                ensureTabExists()
                showTabSwitcher()
                true
            }

            ShellIntents.ACTION_OPEN_LIBRARY -> {
                if (!isInternal) return false
                ensureTabExists()
                val page = incoming.getIntExtra(ShellIntents.EXTRA_LIBRARY_PAGE, LibraryActivity.PAGE_BOOKMARKS)
                startActivity(LibraryActivity.createIntent(this, page))
                true
            }

            ShellIntents.ACTION_OPEN_SETTINGS -> {
                if (!isInternal) return false
                ensureTabExists()
                startActivity(SettingsActivity.createIntent(this))
                true
            }

            ShellIntents.ACTION_OPEN_DOWNLOADS -> {
                ensureTabExists()
                startActivity(DownloadsActivity.createIntent(this))
                true
            }

            ShellIntents.ACTION_OPEN_ADBLOCK -> {
                if (!isInternal) return false
                ensureTabExists()
                startActivity(AdBlockActivity.createIntent(this))
                true
            }

            ShellIntents.ACTION_START_AD_MARKING -> {
                if (!isInternal) return false
                ensureTabExists()
                startInteractiveAdMarking()
                true
            }

            ShellIntents.ACTION_OPEN_USERSCRIPTS -> {
                if (!isInternal) return false
                ensureTabExists()
                startActivity(UserScriptsActivity.createIntent(this))
                true
            }

            ShellIntents.ACTION_OPEN_VAULT -> {
                if (!isInternal) return false
                ensureTabExists()
                startActivity(PasswordVaultActivity.createIntent(this))
                true
            }

            ShellIntents.ACTION_TOGGLE_READ_MODE -> {
                if (!isInternal) return false
                ensureTabExists()
                toggleReadMode()
                true
            }

            ShellIntents.ACTION_OPEN_FIND -> {
                if (!isInternal) return false
                ensureTabExists()
                openFindBar()
                true
            }

            ShellIntents.ACTION_OPEN_BACKUP -> {
                if (!isInternal) return false
                ensureTabExists()
                startActivity(BackupRestoreActivity.createIntent(this))
                true
            }

            ShellIntents.ACTION_OPEN_AI -> {
                if (!isInternal) return false
                ensureTabExists()
                openAiAssistantWithPageContext()
                true
            }

            ShellIntents.ACTION_ENQUEUE_DOWNLOAD -> {
                if (!isInternal) return false
                ensureTabExists()
                val downloadUrl = incoming.getStringExtra(ShellIntents.EXTRA_URL).orEmpty().trim()
                if (downloadUrl.isNotEmpty() &&
                    (downloadUrl.startsWith("http://", ignoreCase = true) ||
                        downloadUrl.startsWith("https://", ignoreCase = true))
                ) {
                    val fileName = ChunkPlanner.resolveFileName(downloadUrl, null, null)
                    lifecycleScope.launch {
                        downloadCoordinator.enqueue(url = downloadUrl, suggestedName = fileName)
                        Toast.makeText(
                            this@ShellActivity,
                            getString(R.string.download_enqueued_toast, fileName),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    true
                } else {
                    false
                }
            }

            ShellIntents.ACTION_OPEN_SITE_SETTINGS -> {
                if (!isInternal) return false
                ensureTabExists()
                val explicitDomain = incoming.getStringExtra(ShellIntents.EXTRA_URL)
                    ?.let { SiteSettingsResolver.extractDomain(it) ?: it.trim().lowercase() }
                    ?.takeIf { it.isNotBlank() }
                    ?: currentExternalDomain()
                if (explicitDomain != null) {
                    startActivity(SiteSettingsActivity.createIntent(this, explicitDomain))
                }
                true
            }

            ShellIntents.ACTION_FOCUS_SEARCH -> {
                ensureTabExists()
                focusAddressBarAndShowIme()
                true
            }

            ShellIntents.ACTION_SCAN -> {
                ensureTabExists()
                startActivity(ScannerActivity.createIntent(this))
                true
            }

            else -> {
                val fallbackData = incoming.dataString.orEmpty().trim()
                if (fallbackData.startsWith("http://", ignoreCase = true) ||
                    fallbackData.startsWith("https://", ignoreCase = true)
                ) {
                    openUrlFromIntent(fallbackData, newTab = true, incognito = false)
                    true
                } else {
                    false
                }
            }
        }
    }

    private fun ensureTabExists() {
        if (tabManager.activeTab() == null) {
            tabManager.openNewTab(InternalPageRoutes.HOME_ASSET_URL, isIncognito = false, activate = true)
        }
    }

    private fun openUrlFromIntent(url: String, newTab: Boolean, incognito: Boolean) {
        hideCrashBanner()
        clearAddressBarFocus()
        val resolved = InternalPageRoutes.resolveVirtualToAssetUrl(url)
        val active = tabManager.activeTab()
        if (active == null || newTab || active.isIncognito != incognito) {
            tabManager.openNewTab(initialUrl = resolved, isIncognito = incognito, activate = true)
        } else {
            tabManager.loadUrlInActiveTab(resolved)
        }
        syncActiveTabChrome()
    }

    private fun submitAddressBar() {
        val raw = binding.addressInput.text?.toString().orEmpty()
        val target = NavigationInputResolver.resolveUserInput(raw, globalSettings.defaultSearchEngineUrl)
        clearAddressBarFocus()
        if (target.isNotEmpty()) {
            navigateTo(target)
        }
    }

    private fun navigateTo(url: String) {
        hidePageInfoPanel()
        hideCrashBanner()
        clearAddressBarFocus()
        val assetOrExternal = InternalPageRoutes.resolveVirtualToAssetUrl(url)
        tabManager.loadUrlInActiveTab(assetOrExternal)
        updateAddressText(assetOrExternal)
    }

    private fun promptExitIncognitoMode() {
        val messageRes = if (isIncognitoMultiProfileSupported) {
            R.string.incognito_banner_isolated
        } else {
            R.string.incognito_banner_degraded
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.incognito_exit_dialog_title)
            .setMessage(messageRes)
            .setPositiveButton(R.string.incognito_banner_exit) { _, _ ->
                tabManager.closeAllIncognitoTabs()
                syncActiveTabChrome()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun applyIncognitoChromeTheme(isIncognito: Boolean) {
        val fgColor = ContextCompat.getColor(
            this,
            if (isIncognito) R.color.hoshimi_incognito_fg else R.color.md_theme_onSurface
        )
        val mutedColor = ContextCompat.getColor(
            this,
            if (isIncognito) R.color.hoshimi_incognito_accent else R.color.md_theme_onSurfaceVariant
        )
        val outlineColor = ContextCompat.getColor(
            this,
            if (isIncognito) R.color.hoshimi_incognito_outline else R.color.md_theme_outlineVariant
        )
        val accentLinkColor = if (isIncognito) {
            ContextCompat.getColor(this, R.color.hoshimi_incognito_link)
        } else {
            ThemeAttrColors.primary(this)
        }
        val fgTint = ColorStateList.valueOf(fgColor)

        binding.topBarDivider.setBackgroundColor(outlineColor)
        binding.loadProgressBar.setIndicatorColor(accentLinkColor)

        // Find-in-page bar
        binding.findBar.setBackgroundColor(
            ContextCompat.getColor(
                this,
                if (isIncognito) R.color.hoshimi_incognito_bg else R.color.md_theme_surfaceContainer
            )
        )
        binding.findQueryInput.background = createAddressPillDrawable(isIncognito)
        binding.findQueryInput.setTextColor(fgColor)
        binding.findQueryInput.setHintTextColor(mutedColor)
        binding.findMatchesLabel.setTextColor(mutedColor)
        binding.findPrevButton.imageTintList = fgTint
        binding.findNextButton.imageTintList = fgTint
        binding.findCloseButton.imageTintList = fgTint

        // Omnibox suggestions dropdown
        binding.omniboxCard.setCardBackgroundColor(
            ContextCompat.getColor(
                this,
                if (isIncognito) R.color.hoshimi_incognito_surface_container else R.color.md_theme_surfaceContainerLowest
            )
        )
        if (::omniboxAdapter.isInitialized) {
            omniboxAdapter.setIncognitoStyle(isIncognito)
        }

        // Page info dropdown
        binding.pageInfoCard.setCardBackgroundColor(
            ContextCompat.getColor(
                this,
                if (isIncognito) R.color.hoshimi_incognito_surface_container else R.color.md_theme_surfaceContainerLowest
            )
        )
        binding.pageInfoTitle.setTextColor(fgColor)
        binding.pageInfoHistoryButton.imageTintList = fgTint
        binding.pageInfoQrButton.imageTintList = fgTint
        binding.pageInfoCertAction.setTextColor(accentLinkColor)
        binding.pageInfoCookiesAction.setTextColor(accentLinkColor)
        binding.pageInfoSiteSettingsAction.setTextColor(accentLinkColor)
        binding.pageInfoScriptsAction.setTextColor(accentLinkColor)
        binding.pageInfoReadModeAction.setTextColor(accentLinkColor)

        // Floating session recovery banner
        binding.sessionRecoveryBanner.setCardBackgroundColor(
            ContextCompat.getColor(
                this,
                if (isIncognito) R.color.hoshimi_incognito_surface_container else R.color.md_theme_surfaceContainerHigh
            )
        )
        binding.sessionRecoveryBanner.strokeColor = outlineColor
        binding.sessionRecoveryText.setTextColor(fgColor)
        binding.sessionRecoveryRestoreButton.setTextColor(accentLinkColor)
        binding.sessionRecoveryDismissButton.setTextColor(mutedColor)

        // Native Ad-Marking floating bar
        binding.adMarkBar.setCardBackgroundColor(
            ContextCompat.getColor(
                this,
                if (isIncognito) R.color.hoshimi_incognito_surface_container else R.color.md_theme_surfaceContainerHigh
            )
        )
        binding.adMarkBar.strokeColor = outlineColor
        binding.adMarkSelectorText.setTextColor(mutedColor)
        binding.adMarkMoveButton.imageTintList = fgTint
        binding.adMarkExpandButton.setTextColor(fgColor)
        binding.adMarkShrinkButton.setTextColor(fgColor)
        binding.adMarkPreviewButton.setTextColor(if (adMarkPreviewing) accentLinkColor else fgColor)
        binding.adMarkSaveButton.setTextColor(if (adMarkHasSelector) accentLinkColor else fgColor)
        binding.adMarkCancelButton.setTextColor(fgColor)

        applyMenuSheetTheme(isIncognito)
    }

    private fun createAddressPillDrawable(isIncognito: Boolean): GradientDrawable {
        val density = resources.displayMetrics.density
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = resources.getDimension(R.dimen.radius_address)
            setColor(
                ContextCompat.getColor(
                    this@ShellActivity,
                    if (isIncognito) R.color.hoshimi_incognito_surface_container else R.color.md_theme_surfaceContainerLowest
                )
            )
            setStroke(
                (1f * density).toInt().coerceAtLeast(1),
                ContextCompat.getColor(
                    this@ShellActivity,
                    if (isIncognito) R.color.hoshimi_incognito_outline else R.color.md_theme_outlineVariant
                )
            )
        }
    }

    private fun createTabCountDrawable(isIncognito: Boolean): GradientDrawable {
        val density = resources.displayMetrics.density
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 4f * density
            setColor(android.graphics.Color.TRANSPARENT)
            setStroke(
                (1.6f * density).toInt().coerceAtLeast(1),
                ContextCompat.getColor(
                    this@ShellActivity,
                    if (isIncognito) R.color.hoshimi_incognito_fg else R.color.md_theme_onSurface
                )
            )
        }
    }

    private fun applyMenuSheetTheme(isIncognito: Boolean) {
        val fgColor = ContextCompat.getColor(
            this,
            if (isIncognito) R.color.hoshimi_incognito_fg else R.color.md_theme_onSurface
        )
        val mutedColor = ContextCompat.getColor(
            this,
            if (isIncognito) R.color.hoshimi_incognito_accent else R.color.md_theme_onSurfaceVariant
        )
        val outlineColor = ContextCompat.getColor(
            this,
            if (isIncognito) R.color.hoshimi_incognito_outline else R.color.md_theme_outlineVariant
        )
        val fgTint = ColorStateList.valueOf(fgColor)
        val mutedTint = ColorStateList.valueOf(mutedColor)
        val sheetRadius = resources.getDimension(R.dimen.radius_lg)
        val sheetBgColor = ContextCompat.getColor(
            this,
            if (isIncognito) R.color.hoshimi_incognito_bg else R.color.md_theme_surfaceContainerLow
        )
        val sheetRadii = floatArrayOf(
            sheetRadius, sheetRadius,
            sheetRadius, sheetRadius,
            0f, 0f, 0f, 0f
        )

        binding.menuSheet.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(sheetBgColor)
            cornerRadii = sheetRadii
        }
        binding.tabSwitcherSheet.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(sheetBgColor)
            cornerRadii = sheetRadii
        }
        binding.tabSheetTitle.setTextColor(fgColor)
        binding.closeAllIncognitoButton.setTextColor(mutedColor)
        val newTabBg = ContextCompat.getColor(
            this,
            if (isIncognito) R.color.hoshimi_incognito_surface_container else R.color.md_theme_secondaryContainer
        )
        binding.newNormalTabButton.backgroundTintList = ColorStateList.valueOf(newTabBg)
        binding.newNormalTabButton.setTextColor(fgColor)
        binding.newNormalTabButton.iconTint = fgTint
        binding.menuDragHandle.backgroundTintList =
            if (isIncognito) ColorStateList.valueOf(outlineColor) else null
        binding.menuDivider.setBackgroundColor(outlineColor)

        val gridContainer = binding.menuGridContainer
        for (i in 0 until gridContainer.childCount) {
            val row = gridContainer.getChildAt(i) as? ViewGroup ?: continue
            for (j in 0 until row.childCount) {
                val tile = row.getChildAt(j) as? ViewGroup ?: continue
                for (k in 0 until tile.childCount) {
                    when (val child = tile.getChildAt(k)) {
                        is ImageView -> child.imageTintList = fgTint
                        is TextView -> child.setTextColor(fgColor)
                    }
                }
            }
        }

        binding.menuVaultButton.setTextColor(fgColor)
        binding.menuVaultButton.iconTint = mutedTint
        binding.menuSniffedMediaButton.setTextColor(fgColor)
        binding.menuSniffedMediaButton.iconTint = mutedTint
        binding.menuScriptCommandsButton.setTextColor(fgColor)
        binding.menuScriptCommandsButton.iconTint = mutedTint

        binding.menuToolboxBackButton.imageTintList = fgTint
        binding.menuToolboxTitle.setTextColor(fgColor)
        val toolboxContainer = binding.menuToolboxGridContainer
        for (i in 0 until toolboxContainer.childCount) {
            val row = toolboxContainer.getChildAt(i) as? ViewGroup ?: continue
            for (j in 0 until row.childCount) {
                val tile = row.getChildAt(j) as? ViewGroup ?: continue
                for (k in 0 until tile.childCount) {
                    when (val child = tile.getChildAt(k)) {
                        is ImageView -> child.imageTintList = fgTint
                        is TextView -> child.setTextColor(fgColor)
                    }
                }
            }
        }
    }

    private fun syncActiveTabChrome() {
        hidePageInfoPanel()
        closeFindBar()
        clearAddressBarFocus()
        val currentUrl = tabManager.activeWebView()?.url
            ?: tabManager.activeTab()?.url
            ?: resolvedHomeUrl()
        updateAddressText(currentUrl)
        updateNavButtons()
        renderSniffQuickButton()
    }

    private fun currentPageUrl(): String =
        tabManager.activeWebView()?.url ?: tabManager.activeTab()?.url.orEmpty()

    private fun currentExternalDomain(): String? {
        val url = currentPageUrl()
        if (InternalPageRoutes.isInternalUrl(url)) return null
        return SiteSettingsResolver.extractDomain(url)
    }

    private fun showMenuOverlay() {
        hidePageInfoPanel()
        clearAddressBarFocus()
        applyMenuSheetTheme(isIncognitoChromeActive)
        val domain = currentExternalDomain()
        val effective = siteConfigRepository.resolveForUrl(currentPageUrl(), globalSettings)
        val primaryColor = if (isIncognitoChromeActive) {
            ContextCompat.getColor(this, R.color.hoshimi_incognito_link)
        } else {
            ThemeAttrColors.primary(this)
        }
        val containerColor = if (isIncognitoChromeActive) {
            ContextCompat.getColor(this, R.color.hoshimi_incognito_surface_container)
        } else {
            ThemeAttrColors.primaryContainer(this)
        }
        val onSurfaceColor = ContextCompat.getColor(
            this,
            if (isIncognitoChromeActive) R.color.hoshimi_incognito_fg else R.color.md_theme_onSurface
        )

        binding.menuDesktopLabel.setText(R.string.menu_desktop_short)
        applyMenuTileActiveState(
            tile = binding.menuDesktopTile,
            icon = binding.menuDesktopIcon,
            label = binding.menuDesktopLabel,
            isActive = effective.desktopMode,
            primaryColor = primaryColor,
            containerColor = containerColor,
            onSurfaceColor = onSurfaceColor
        )

        val isNightActive = NipponThemeColors.isNightMode(this)
        applyMenuTileActiveState(
            tile = binding.menuNightModeTile,
            icon = binding.menuNightModeIcon,
            label = binding.menuNightModeLabel,
            isActive = isNightActive,
            primaryColor = primaryColor,
            containerColor = containerColor,
            onSurfaceColor = onSurfaceColor
        )

        val activeTabId = tabManager.activeTab()?.id
        val networkBlockedCount = activeTabId?.let { adBlockManager.blockedCountForTab(it) } ?: 0
        val markedDomainCount = adBlockManager.customRuleCountForDomain(domain)
        val combinedAdCount = networkBlockedCount + markedDomainCount
        binding.menuAdBlockLabel.text = getString(R.string.menu_adblock_short, combinedAdCount)

        val scriptCommandsCount = activeTabId?.let { userScriptManager.getMenuCommandsForTab(it).size } ?: 0
        if (scriptCommandsCount > 0) {
            binding.menuScriptCommandsButton.text = getString(R.string.menu_script_commands, scriptCommandsCount)
            binding.menuScriptCommandsButton.isEnabled = true
            binding.menuScriptCommandsButton.alpha = 1.0f
        } else {
            binding.menuScriptCommandsButton.text = getString(R.string.menu_script_commands_empty)
            binding.menuScriptCommandsButton.isEnabled = false
            binding.menuScriptCommandsButton.alpha = 0.45f
        }

        val sniffedCount = activeTabId?.let { mediaSniffer.countForTab(it) } ?: 0
        if (sniffedCount > 0) {
            binding.menuSniffedMediaButton.text = getString(R.string.menu_sniffed_media, sniffedCount)
            binding.menuSniffedMediaButton.isEnabled = true
            binding.menuSniffedMediaButton.alpha = 1.0f
        } else {
            binding.menuSniffedMediaButton.text = getString(R.string.menu_sniffed_media_empty)
            binding.menuSniffedMediaButton.isEnabled = false
            binding.menuSniffedMediaButton.alpha = 0.45f
        }

        val currentUrl = currentPageUrl()
        val bookmarkable = !InternalPageRoutes.isInternalUrl(currentUrl) && currentUrl.isNotBlank()
        binding.menuBookmarkTile.isEnabled = bookmarkable
        binding.menuBookmarkTile.alpha = if (bookmarkable) 1.0f else 0.42f
        binding.menuShareTile.isEnabled = bookmarkable
        binding.menuShareTile.alpha = if (bookmarkable) 1.0f else 0.42f
        binding.menuBookmarkIcon.setImageResource(R.drawable.ic_sym_bookmark_add)
        binding.menuBookmarkLabel.setText(R.string.menu_bookmark_short)
        applyMenuTileActiveState(
            tile = binding.menuBookmarkTile,
            icon = binding.menuBookmarkIcon,
            label = binding.menuBookmarkLabel,
            isActive = false,
            primaryColor = primaryColor,
            containerColor = containerColor,
            onSurfaceColor = onSurfaceColor
        )
        lifecycleScope.launch {
            val existing = if (bookmarkable) withContext(Dispatchers.IO) { bookmarkDao.findByUrl(currentUrl) } else null
            val saved = existing != null
            binding.menuBookmarkIcon.setImageResource(
                if (saved) R.drawable.ic_sym_bookmark else R.drawable.ic_sym_bookmark_add
            )
            binding.menuBookmarkLabel.setText(
                if (saved) R.string.menu_bookmark_added_short else R.string.menu_bookmark_short
            )
            applyMenuTileActiveState(
                tile = binding.menuBookmarkTile,
                icon = binding.menuBookmarkIcon,
                label = binding.menuBookmarkLabel,
                isActive = saved,
                primaryColor = primaryColor,
                containerColor = containerColor,
                onSurfaceColor = onSurfaceColor
            )
        }
        showMainMenuPage(animate = false)
        isMenuOpen = true
        MotionTokens.showSheet(binding.menuOverlay, binding.menuSheet)
    }

    private fun showMainMenuPage(animate: Boolean = false) {
        isToolboxPageOpen = false
        if (animate && binding.menuToolboxPage.visibility == View.VISIBLE) {
            MotionTokens.switchMenuPage(
                container = binding.menuPageContainer,
                fromPage = binding.menuToolboxPage,
                toPage = binding.menuMainPage,
                forward = false
            )
        } else {
            MotionTokens.resetMenuPageContainer(
                container = binding.menuPageContainer,
                mainPage = binding.menuMainPage,
                toolboxPage = binding.menuToolboxPage
            )
            binding.menuToolboxPage.visibility = View.GONE
            binding.menuMainPage.visibility = View.VISIBLE
        }
    }

    private fun showToolboxMenuPage(animate: Boolean = true) {
        isToolboxPageOpen = true
        val url = currentPageUrl()
        val isExternal = url.isNotBlank() && !InternalPageRoutes.isInternalUrl(url)
        val isViewSource = url.startsWith("view-source:", ignoreCase = true)
        val activeTabId = tabManager.activeTab()?.id
        val readActive = readModeController.isActive(activeTabId)
        val translatedActive = activeTabId != null && translatedTabUrls[activeTabId] == url

        val primaryColor = if (isIncognitoChromeActive) {
            ContextCompat.getColor(this, R.color.hoshimi_incognito_link)
        } else {
            ThemeAttrColors.primary(this)
        }
        val containerColor = if (isIncognitoChromeActive) {
            ContextCompat.getColor(this, R.color.hoshimi_incognito_surface_container)
        } else {
            ThemeAttrColors.primaryContainer(this)
        }
        val onSurfaceColor = ContextCompat.getColor(
            this,
            if (isIncognitoChromeActive) R.color.hoshimi_incognito_fg else R.color.md_theme_onSurface
        )

        val pageOnlyTiles = listOf(
            binding.toolReadModeTile,
            binding.toolReadAloudTile,
            binding.toolTranslateTile,
            binding.toolFreeSelectTile,
            binding.toolSaveMhtTile,
            binding.toolPrintPdfTile,
            binding.toolPinShortcutTile,
            binding.toolAutofillPassTile,
            binding.toolSavePassTile
        )
        pageOnlyTiles.forEach { tile ->
            tile.isEnabled = isExternal
            tile.alpha = if (isExternal) 1.0f else 0.42f
        }
        val canViewSource = isExternal && !isViewSource
        binding.toolViewSourceTile.isEnabled = canViewSource
        binding.toolViewSourceTile.alpha = if (canViewSource) 1.0f else 0.42f
        binding.toolOpenOtherAppTile.isEnabled = canViewSource
        binding.toolOpenOtherAppTile.alpha = if (canViewSource) 1.0f else 0.42f

        applyMenuTileActiveState(
            tile = binding.toolReadModeTile,
            icon = binding.toolReadModeIcon,
            label = binding.toolReadModeLabel,
            isActive = readActive,
            primaryColor = primaryColor,
            containerColor = containerColor,
            onSurfaceColor = onSurfaceColor
        )
        applyMenuTileActiveState(
            tile = binding.toolTranslateTile,
            icon = binding.toolTranslateIcon,
            label = binding.toolTranslateLabel,
            isActive = translatedActive,
            primaryColor = primaryColor,
            containerColor = containerColor,
            onSurfaceColor = onSurfaceColor
        )

        binding.toolFullscreenIcon.setImageResource(
            if (isBrowserFullscreen) R.drawable.ic_sym_fullscreen_exit else R.drawable.ic_sym_fullscreen
        )
        binding.toolFullscreenLabel.setText(
            if (isBrowserFullscreen) R.string.toolbox_exit_fullscreen else R.string.toolbox_fullscreen
        )
        applyMenuTileActiveState(
            tile = binding.toolFullscreenTile,
            icon = binding.toolFullscreenIcon,
            label = binding.toolFullscreenLabel,
            isActive = isBrowserFullscreen,
            primaryColor = primaryColor,
            containerColor = containerColor,
            onSurfaceColor = onSurfaceColor
        )

        val imageMode = globalSettings.imageLoadMode
        val imageHighlighted = imageMode != BrowserSettingsSnapshot.IMAGE_MODE_ALL
        binding.toolImageModeIcon.setImageResource(
            if (imageMode == BrowserSettingsSnapshot.IMAGE_MODE_NONE) R.drawable.ic_sym_hide_image else R.drawable.ic_sym_image
        )
        binding.toolImageModeLabel.setText(
            when (imageMode) {
                BrowserSettingsSnapshot.IMAGE_MODE_NONE -> R.string.image_mode_none
                BrowserSettingsSnapshot.IMAGE_MODE_WIFI_ONLY -> R.string.image_mode_wifi_only
                else -> R.string.image_mode_all
            }
        )
        applyMenuTileActiveState(
            tile = binding.toolImageModeTile,
            icon = binding.toolImageModeIcon,
            label = binding.toolImageModeLabel,
            isActive = imageHighlighted,
            primaryColor = primaryColor,
            containerColor = containerColor,
            onSurfaceColor = onSurfaceColor
        )

        val markDomain = currentExternalDomain()
        if (isAdMarkModeOpen) {
            binding.toolMarkAdTile.isEnabled = true
            binding.toolMarkAdTile.alpha = 1.0f
            binding.toolMarkAdLabel.setText(R.string.menu_mark_ad_exit)
            applyMenuTileActiveState(
                tile = binding.toolMarkAdTile,
                icon = binding.toolMarkAdIcon,
                label = binding.toolMarkAdLabel,
                isActive = true,
                primaryColor = primaryColor,
                containerColor = containerColor,
                onSurfaceColor = onSurfaceColor
            )
        } else {
            binding.toolMarkAdTile.isEnabled = markDomain != null
            binding.toolMarkAdTile.alpha = if (markDomain != null) 1.0f else 0.42f
            binding.toolMarkAdLabel.setText(R.string.menu_mark_ad)
            applyMenuTileActiveState(
                tile = binding.toolMarkAdTile,
                icon = binding.toolMarkAdIcon,
                label = binding.toolMarkAdLabel,
                isActive = false,
                primaryColor = primaryColor,
                containerColor = containerColor,
                onSurfaceColor = onSurfaceColor
            )
        }

        if (animate && binding.menuMainPage.visibility == View.VISIBLE) {
            MotionTokens.switchMenuPage(
                container = binding.menuPageContainer,
                fromPage = binding.menuMainPage,
                toPage = binding.menuToolboxPage,
                forward = true
            )
        } else {
            MotionTokens.resetMenuPageContainer(
                container = binding.menuPageContainer,
                mainPage = binding.menuMainPage,
                toolboxPage = binding.menuToolboxPage
            )
            binding.menuMainPage.visibility = View.GONE
            binding.menuToolboxPage.visibility = View.VISIBLE
        }
    }

    private fun applyMenuTileActiveState(
        tile: View,
        icon: ImageView,
        label: TextView,
        isActive: Boolean,
        primaryColor: Int,
        containerColor: Int,
        onSurfaceColor: Int
    ) {
        if (isActive) {
            icon.imageTintList = ColorStateList.valueOf(primaryColor)
            label.setTextColor(primaryColor)
            tile.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 12f * resources.displayMetrics.density
                setColor(containerColor)
            }
        } else {
            icon.imageTintList = ColorStateList.valueOf(onSurfaceColor)
            label.setTextColor(onSurfaceColor)
            val tv = android.util.TypedValue()
            if (theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) {
                tile.setBackgroundResource(tv.resourceId)
            } else {
                tile.background = null
            }
        }
    }

    private fun hideMenuOverlay() {
        if (!isMenuOpen && binding.menuOverlay.visibility != View.VISIBLE) return
        isMenuOpen = false
        isToolboxPageOpen = false
        MotionTokens.resetMenuPageContainer(
            container = binding.menuPageContainer,
            mainPage = binding.menuMainPage,
            toolboxPage = binding.menuToolboxPage
        )
        MotionTokens.hideSheet(binding.menuOverlay, binding.menuSheet)
    }

    private fun toggleNightModeFromMenu() {
        val currentlyDark = NipponThemeColors.isNightMode(this)
        val systemDark = AppNightModeHelper.isSystemDarkMode()
        val nextMode = AppNightModeHelper.computeToggledNightMode(currentlyDark, systemDark)
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                preferences.setNightMode(nextMode)
            }
            if (nextMode == BrowserSettingsSnapshot.NIGHT_FOLLOW_SYSTEM) {
                Toast.makeText(
                    this@ShellActivity,
                    R.string.night_mode_follow_system_enabled_toast,
                    Toast.LENGTH_SHORT
                ).show()
            }
            AppNightModeHelper.applyAndRecreateIfNeeded(this@ShellActivity, nextMode)
        }
    }

    private fun toggleBrowserFullscreen() {
        isBrowserFullscreen = !isBrowserFullscreen
        applyBrowserFullscreenState()
        Toast.makeText(
            this,
            if (isBrowserFullscreen) R.string.fullscreen_enabled_toast else R.string.fullscreen_disabled_toast,
            Toast.LENGTH_SHORT
        ).show()
    }

    @Suppress("DEPRECATION")
    private fun applyBrowserFullscreenState() {
        val fullscreen = isBrowserFullscreen || customFullscreenView != null
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        if (fullscreen) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
            insetsController.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insetsController.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
            insetsController.show(WindowInsetsCompat.Type.systemBars())
        }
        ViewCompat.requestApplyInsets(binding.rootContainer)
    }

    private fun showImageLoadModeDialog() {
        val options = listOf(
            getString(R.string.image_mode_all),
            getString(R.string.image_mode_none),
            getString(R.string.image_mode_wifi_only)
        )
        val currentIdx = globalSettings.imageLoadMode.coerceIn(0, 2)
        MaterialDialogChoices.showSingleChoice(
            context = this,
            title = getString(R.string.image_mode_dialog_title),
            options = options,
            selectedIndex = currentIdx,
            onSelected = { idx ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        preferences.setImageLoadMode(idx)
                    }
                    globalSettings = globalSettings.copy(
                        imageLoadMode = idx,
                        loadImages = idx != BrowserSettingsSnapshot.IMAGE_MODE_NONE
                    )
                    tabManager.reapplySiteConfigToActiveTab(targetDomain = null, reload = true)
                    Toast.makeText(this@ShellActivity, options[idx], Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    private fun isMenuOverlayVisible(): Boolean = isMenuOpen

    private fun openBookmarkDialogForCurrentPage() {
        val url = currentPageUrl()
        if (url.isBlank() || InternalPageRoutes.isInternalUrl(url)) return
        val title = tabManager.activeWebView()?.title?.trim().takeUnless { it.isNullOrEmpty() } ?: url
        lifecycleScope.launch {
            val existing = withContext(Dispatchers.IO) { bookmarkDao.findByUrl(url) }
            showBookmarkEditorDialog(
                existing = existing,
                defaultTitle = title,
                defaultUrl = url,
                defaultPinnedToHome = existing?.pinnedToHome ?: false
            )
        }
    }

    private fun toggleDesktopModeForCurrentSiteOrGlobal() {
        val domain = currentExternalDomain()
        if (domain == null) {
            Toast.makeText(this, R.string.desktop_mode_unavailable_toast, Toast.LENGTH_SHORT).show()
            return
        }
        lifecycleScope.launch {
            val current = siteConfigRepository.getOverrideSync(domain) ?: SiteConfig()
            val effective = siteConfigRepository.resolveForUrl(currentPageUrl(), globalSettings)
            siteConfigRepository.saveOverride(
                domain,
                current.copy(enabled = true, desktopMode = !effective.desktopMode)
            )
            tabManager.reapplySiteConfigToActiveTab(targetDomain = domain, reload = true)
        }
    }

    private fun showQuickUserAgentDialog() {
        val uaOptions = listOf(
            BrowserSettingsSnapshot.UA_DEFAULT to getString(R.string.settings_ua_default),
            BrowserSettingsSnapshot.UA_ANDROID to getString(R.string.settings_ua_android),
            BrowserSettingsSnapshot.UA_IPHONE to getString(R.string.settings_ua_iphone),
            BrowserSettingsSnapshot.UA_DESKTOP to getString(R.string.settings_ua_desktop),
            BrowserSettingsSnapshot.UA_CUSTOM to getString(R.string.settings_ua_custom)
        )
        val currentIdx = uaOptions.indexOfFirst { it.first == globalSettings.userAgentMode }.coerceAtLeast(0)
        MaterialDialogChoices.showSingleChoice(
            context = this,
            titleRes = R.string.settings_ua_title,
            options = uaOptions.map { it.second },
            selectedIndex = currentIdx
        ) { which ->
            val chosen = uaOptions[which].first
            if (chosen == BrowserSettingsSnapshot.UA_CUSTOM) {
                val (field, input) = MaterialDialogInputs.createField(
                    context = this,
                    hint = getString(R.string.settings_ua_custom_hint),
                    initialValue = globalSettings.customUserAgent
                )
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.settings_ua_title)
                    .setView(MaterialDialogInputs.createContainer(this, field))
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        val value = input.text?.toString()?.trim().orEmpty()
                        applyQuickUserAgentChoice(
                            mode = if (value.isBlank()) BrowserSettingsSnapshot.UA_DEFAULT else BrowserSettingsSnapshot.UA_CUSTOM,
                            customUa = value
                        )
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            } else {
                applyQuickUserAgentChoice(mode = chosen, customUa = null)
            }
        }
    }

    private fun applyQuickUserAgentChoice(mode: String, customUa: String?) {
        val domain = currentExternalDomain()
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                if (customUa != null) {
                    preferences.setCustomUserAgent(customUa)
                }
                preferences.setUserAgentMode(mode)
            }
            if (domain != null) {
                val existing = siteConfigRepository.getOverrideSync(domain)
                if (existing != null && (existing.desktopMode != null || !existing.userAgent.isNullOrBlank())) {
                    siteConfigRepository.saveOverride(
                        domain,
                        existing.copy(desktopMode = null, userAgent = null)
                    )
                }
            }
            eventBus.emit(BrowserTransientEvent.GlobalSettingsUpdated)
            tabManager.reapplySiteConfigToActiveTab(reload = true)
        }
    }

    private fun showTabSwitcher() {
        exitInteractiveAdMarking()
        hidePageInfoPanel()
        clearAddressBarFocus()
        val bgColor = ContextCompat.getColor(
            this,
            if (isIncognitoChromeActive) R.color.hoshimi_incognito_bg else R.color.md_theme_surface
        )
        tabManager.captureActiveTabThumbnail(bgColor)
        isTabSwitcherOpen = true
        MotionTokens.showSheet(binding.tabSwitcherOverlay, binding.tabSwitcherSheet)
    }

    private fun hideTabSwitcher() {
        if (!isTabSwitcherOpen && binding.tabSwitcherOverlay.visibility != View.VISIBLE) return
        isTabSwitcherOpen = false
        MotionTokens.hideSheet(binding.tabSwitcherOverlay, binding.tabSwitcherSheet)
    }

    private fun isTabSwitcherVisible(): Boolean = isTabSwitcherOpen

    private fun openFindBar() {
        exitInteractiveAdMarking()
        hidePageInfoPanel()
        clearAddressBarFocus()
        isFindBarOpen = true
        MotionTokens.showBar(binding.findBar)
        updateTopBarMode(currentPageUrl())
        binding.findQueryInput.requestFocus()
        binding.findQueryInput.post {
            WindowCompat.getInsetsController(window, binding.findQueryInput)
                .show(WindowInsetsCompat.Type.ime())
        }
    }

    private fun closeFindBar() {
        if (!isFindBarOpen && binding.findBar.visibility != View.VISIBLE) return
        isFindBarOpen = false
        MotionTokens.hideBar(binding.findBar)
        binding.findQueryInput.setText("")
        binding.findMatchesLabel.text = "0/0"
        tabManager.activeWebView()?.let { wv ->
            wv.setFindListener(null)
            wv.clearMatches()
        }
        updateTopBarMode(currentPageUrl())
        WindowCompat.getInsetsController(window, binding.findQueryInput)
            .hide(WindowInsetsCompat.Type.ime())
    }

    private fun isFindBarVisible(): Boolean = isFindBarOpen

    private fun toggleReadMode() {
        val tabId = tabManager.activeTab()?.id ?: return
        val wv = tabManager.activeWebView() ?: return
        if (InternalPageRoutes.isInternalUrl(currentPageUrl())) {
            Toast.makeText(this, R.string.readmode_internal_unavailable_toast, Toast.LENGTH_SHORT).show()
            return
        }
        readModeController.toggle(tabId, wv)
    }

    private fun startReadAloudForCurrentPage() {
        val wv = tabManager.activeWebView() ?: return
        readModeController.extractReadableText(wv) { title, plainText ->
            if (plainText.isBlank()) {
                Toast.makeText(this, R.string.readaloud_empty_toast, Toast.LENGTH_SHORT).show()
            } else {
                val started = ReadAloudService.startReading(
                    this,
                    title.ifBlank { getString(R.string.app_name) },
                    plainText
                )
                Toast.makeText(
                    this,
                    if (started) R.string.readaloud_started_toast else R.string.readaloud_no_tts_toast,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun showTranslatePageDialog(wv: HoshimiWebView) {
        val tabId = tabManager.activeTab()?.id ?: return
        val url = currentPageUrl()
        if (url.isBlank() || InternalPageRoutes.isInternalUrl(url)) {
            Toast.makeText(this, R.string.page_tool_internal_unavailable_toast, Toast.LENGTH_SHORT).show()
            return
        }
        val domain = SiteSettingsResolver.extractDomain(url)
        val dialogBinding = DialogTranslatePageBinding.inflate(layoutInflater)

        var selectedLangId = globalSettings.translateTargetLang
        var selectedProvider = globalSettings.translateProvider
        var selectedMode = globalSettings.translateDisplayMode
        var autoSiteEnabled = domain?.let {
            siteConfigRepository.resolveForUrl(url, globalSettings).autoTranslate
        } ?: false
        val caiyunToken = globalSettings.caiyunTranslateToken

        fun providerLabel(provider: String): String = when (provider) {
            BrowserSettingsSnapshot.TRANSLATE_PROVIDER_CAIYUN ->
                getString(R.string.translate_provider_caiyun)
            BrowserSettingsSnapshot.TRANSLATE_PROVIDER_GOOGLE ->
                getString(R.string.translate_provider_google)
            else ->
                getString(R.string.translate_provider_microsoft)
        }

        fun modeLabel(mode: Int): String =
            if (mode == BrowserSettingsSnapshot.TRANSLATE_MODE_BILINGUAL) {
                getString(R.string.translate_mode_bilingual)
            } else {
                getString(R.string.translate_mode_only)
            }

        fun syncLabels() {
            dialogBinding.translateLangValue.text = WebPageTranslator.findLanguage(selectedLangId).label
            dialogBinding.translateModeValue.text = modeLabel(selectedMode)
            dialogBinding.translateProviderValue.text = providerLabel(selectedProvider)
            dialogBinding.translateAutoSiteCheckbox.isChecked = autoSiteEnabled
            dialogBinding.translateAutoSiteRow.isEnabled = domain != null
            dialogBinding.translateAutoSiteRow.alpha = if (domain != null) 1.0f else 0.42f
        }
        syncLabels()

        var probeJob: Job? = null
        var dismissed = false
        fun runConnectivityProbe() {
            probeJob?.cancel()
            val targetProvider = selectedProvider
            if (targetProvider == BrowserSettingsSnapshot.TRANSLATE_PROVIDER_CAIYUN && caiyunToken.isBlank()) {
                dialogBinding.translateProviderLoading.visibility = View.GONE
                dialogBinding.translateProviderStatusButton.visibility = View.VISIBLE
                dialogBinding.translateProviderStatusButton.setImageResource(R.drawable.ic_sym_warning)
                dialogBinding.translateProviderStatusButton.imageTintList =
                    ColorStateList.valueOf(ContextCompat.getColor(this@ShellActivity, R.color.md_theme_error))
                dialogBinding.translateProviderStatusButton.contentDescription =
                    getString(R.string.translate_caiyun_token_missing)
                return
            }
            dialogBinding.translateProviderLoading.visibility = View.VISIBLE
            dialogBinding.translateProviderStatusButton.visibility = View.GONE
            dialogBinding.translateProviderStatusButton.contentDescription =
                getString(R.string.translate_provider_testing)
            probeJob = lifecycleScope.launch {
                val ok = webPageTranslator.testProviderConnectivity(targetProvider, caiyunToken)
                if (dismissed || targetProvider != selectedProvider) return@launch
                dialogBinding.translateProviderLoading.visibility = View.GONE
                dialogBinding.translateProviderStatusButton.visibility = View.VISIBLE
                if (ok) {
                    dialogBinding.translateProviderStatusButton.setImageResource(R.drawable.ic_sym_check_circle)
                    dialogBinding.translateProviderStatusButton.imageTintList =
                        ColorStateList.valueOf(ThemeAttrColors.primary(this@ShellActivity))
                    dialogBinding.translateProviderStatusButton.contentDescription =
                        getString(R.string.translate_provider_ok)
                } else {
                    dialogBinding.translateProviderStatusButton.setImageResource(R.drawable.ic_sym_warning)
                    dialogBinding.translateProviderStatusButton.imageTintList =
                        ColorStateList.valueOf(ContextCompat.getColor(this@ShellActivity, R.color.md_theme_error))
                    dialogBinding.translateProviderStatusButton.contentDescription =
                        getString(R.string.translate_provider_fail)
                }
            }
        }

        dialogBinding.translateLangRow.setOnClickListener {
            val langs = WebPageTranslator.SUPPORTED_LANGUAGES
            val idx = langs.indexOfFirst { it.id.equals(selectedLangId, ignoreCase = true) }.coerceAtLeast(0)
            MaterialDialogChoices.showSingleChoice(
                context = this,
                titleRes = R.string.translate_target_language,
                options = langs.map { it.label },
                selectedIndex = idx
            ) { which ->
                selectedLangId = langs[which].id
                syncLabels()
            }
        }

        dialogBinding.translateModeRow.setOnClickListener {
            val options = listOf(
                getString(R.string.translate_mode_only),
                getString(R.string.translate_mode_bilingual)
            )
            MaterialDialogChoices.showSingleChoice(
                context = this,
                titleRes = R.string.translate_display_mode,
                options = options,
                selectedIndex = selectedMode.coerceIn(0, 1)
            ) { which ->
                selectedMode = which
                syncLabels()
            }
        }

        dialogBinding.translateProviderRow.setOnClickListener {
            val providers = listOf(
                BrowserSettingsSnapshot.TRANSLATE_PROVIDER_MICROSOFT to getString(R.string.translate_provider_microsoft),
                BrowserSettingsSnapshot.TRANSLATE_PROVIDER_CAIYUN to getString(R.string.translate_provider_caiyun),
                BrowserSettingsSnapshot.TRANSLATE_PROVIDER_GOOGLE to getString(R.string.translate_provider_google)
            )
            val idx = providers.indexOfFirst { it.first == selectedProvider }.coerceAtLeast(0)
            MaterialDialogChoices.showSingleChoice(
                context = this,
                titleRes = R.string.translate_provider,
                options = providers.map { it.second },
                selectedIndex = idx
            ) { which ->
                val next = providers[which].first
                if (next != selectedProvider) {
                    selectedProvider = next
                    syncLabels()
                    runConnectivityProbe()
                }
            }
        }

        dialogBinding.translateProviderStatusButton.setOnClickListener {
            runConnectivityProbe()
        }

        dialogBinding.translateAutoSiteRow.setOnClickListener {
            if (domain == null) return@setOnClickListener
            autoSiteEnabled = !autoSiteEnabled
            dialogBinding.translateAutoSiteCheckbox.isChecked = autoSiteEnabled
        }

        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.translate_dialog_title)
            .setView(dialogBinding.root)
            .setPositiveButton(R.string.translate_action_translate) { _, _ ->
                if (selectedProvider == BrowserSettingsSnapshot.TRANSLATE_PROVIDER_CAIYUN && caiyunToken.isBlank()) {
                    MaterialAlertDialogBuilder(this)
                        .setMessage(R.string.translate_caiyun_token_missing)
                        .setPositiveButton(R.string.translate_caiyun_go_settings) { _, _ ->
                            startActivity(
                                SettingsActivity.createIntent(
                                    context = this,
                                    highlightRowId = "caiyun_translate_token",
                                    category = SettingsActivity.SettingsCategory.TRANSLATION_SETTINGS
                                )
                            )
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                    return@setPositiveButton
                }
                if (selectedProvider == BrowserSettingsSnapshot.TRANSLATE_PROVIDER_CAIYUN &&
                    WebPageTranslator.caiyunTransType(selectedLangId) == null
                ) {
                    Toast.makeText(this, R.string.translate_caiyun_lang_unsupported, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        preferences.setTranslateTargetLang(selectedLangId)
                        preferences.setTranslateProvider(selectedProvider)
                        preferences.setTranslateDisplayMode(selectedMode)
                    }
                    if (domain != null) {
                        val existing = siteConfigRepository.getOverrideSync(domain) ?: SiteConfig()
                        siteConfigRepository.saveOverride(
                            domain,
                            existing.copy(enabled = true, autoTranslate = autoSiteEnabled)
                        )
                    }
                    runProgressiveTranslation(
                        wv = wv,
                        tabId = tabId,
                        url = url,
                        targetLangId = selectedLangId,
                        provider = selectedProvider,
                        displayMode = selectedMode
                    )
                }
            }
            .setNegativeButton(android.R.string.cancel, null)

        if (translatedTabUrls[tabId] == url) {
            builder.setNeutralButton(R.string.translate_action_restore) { _, _ ->
                activeTranslationJob?.cancel()
                webPageTranslator.restoreOriginal(wv)
                translatedTabUrls.remove(tabId)
                Toast.makeText(this, R.string.translate_restored_toast, Toast.LENGTH_SHORT).show()
            }
        }

        val dialog = builder.create()
        dialog.setOnDismissListener {
            dismissed = true
            probeJob?.cancel()
        }
        dialog.show()
        runConnectivityProbe()
    }

    private fun runProgressiveTranslation(
        wv: HoshimiWebView,
        tabId: String,
        url: String,
        targetLangId: String,
        provider: String,
        displayMode: Int,
        silent: Boolean = false
    ) {
        activeTranslationJob?.cancel()
        val token = globalSettings.caiyunTranslateToken
        if (provider == BrowserSettingsSnapshot.TRANSLATE_PROVIDER_CAIYUN &&
            (token.isBlank() || WebPageTranslator.caiyunTransType(targetLangId) == null)
        ) {
            if (!silent) {
                Toast.makeText(
                    this,
                    if (token.isBlank()) R.string.translate_caiyun_token_missing else R.string.translate_caiyun_lang_unsupported,
                    Toast.LENGTH_SHORT
                ).show()
            }
            return
        }
        val bilingual = displayMode == BrowserSettingsSnapshot.TRANSLATE_MODE_BILINGUAL
        if (!silent) {
            Toast.makeText(this, R.string.translate_working_toast, Toast.LENGTH_SHORT).show()
        }
        webPageTranslator.collectNodesForTranslation(wv) { texts ->
            if (texts.isEmpty()) {
                if (!silent) {
                    Toast.makeText(this, R.string.translate_nothing_toast, Toast.LENGTH_SHORT).show()
                }
                return@collectNodesForTranslation
            }
            activeTranslationJob = lifecycleScope.launch {
                var idx = 0
                var consecutiveFailures = 0
                var succeededBatches = 0
                while (idx < texts.size) {
                    val end = minOf(idx + WebPageTranslator.BATCH_SIZE, texts.size)
                    val slice = texts.subList(idx, end)
                    val translated = webPageTranslator.translateChunk(slice, targetLangId, provider, token)
                    if (translated != null && translated.size == slice.size) {
                        webPageTranslator.applyBatch(wv, idx, translated, bilingual)
                        consecutiveFailures = 0
                        succeededBatches++
                    } else {
                        consecutiveFailures++
                        if (consecutiveFailures >= WebPageTranslator.MAX_CONSECUTIVE_FAILURES) {
                            Toast.makeText(this@ShellActivity, R.string.translate_paused_toast, Toast.LENGTH_SHORT).show()
                            return@launch
                        }
                    }
                    idx = end
                }
                if (succeededBatches > 0) {
                    translatedTabUrls[tabId] = url
                    if (!silent) {
                        Toast.makeText(this@ShellActivity, R.string.translate_done_toast, Toast.LENGTH_SHORT).show()
                    }
                } else if (!silent) {
                    Toast.makeText(this@ShellActivity, R.string.translate_failed_toast, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun showFreeSelectDialog(wv: HoshimiWebView) {
        pageToolsController.enableFreeSelect(wv) { extractedText ->
            val pad = (16 * resources.displayMetrics.density).toInt()
            val textView = TextView(this).apply {
                text = extractedText.ifBlank { getString(R.string.readaloud_empty_toast) }
                setTextIsSelectable(true)
                textSize = 14f
                setPadding(pad, pad, pad, pad)
            }
            val scroll = ScrollView(this).apply { addView(textView) }
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.free_select_title)
                .setView(scroll)
                .setPositiveButton(R.string.free_select_copy_all) { _, _ ->
                    val cm = getSystemService(ClipboardManager::class.java)
                    cm?.setPrimaryClip(ClipData.newPlainText("Hoshimi Text", extractedText))
                    Toast.makeText(this, R.string.pass_copied_toast, Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    private fun triggerAutofillForCurrentSite() {
        val url = currentPageUrl()
        val wv = tabManager.activeWebView() ?: return
        lifecycleScope.launch {
            val entries = passwordVaultRepository.findForUrl(url)
            if (entries.isEmpty()) {
                Toast.makeText(this@ShellActivity, R.string.pass_no_saved_for_site, Toast.LENGTH_SHORT).show()
                return@launch
            }
            if (entries.size == 1) {
                authenticateAndAutofill(wv, entries.first())
            } else {
                val labels = entries.map { "${it.username} (${it.url})" }.toTypedArray()
                MaterialAlertDialogBuilder(this@ShellActivity)
                    .setTitle(R.string.tool_autofill_password)
                    .setItems(labels) { _, which ->
                        authenticateAndAutofill(wv, entries[which])
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
        }
    }

    private fun authenticateAndAutofill(wv: HoshimiWebView, entry: PasswordEntryEntity) {
        val expectedDomain = entry.url.trim().lowercase()
        io.github.daisukikaffuchino.hoshimi.pass.DeviceAuthHelper.authenticate(
            activity = this,
            title = getString(R.string.pass_biometric_title),
            subtitle = "${entry.url} · ${entry.username}",
            onSuccess = {
                if (isFinishing || isDestroyed || wv.isDestroyedSafely) return@authenticate
                val liveDomain = SiteSettingsResolver.extractDomain(wv.url).orEmpty().lowercase()
                if (expectedDomain.isNotEmpty() && liveDomain != expectedDomain) {
                    Toast.makeText(this, R.string.pass_decrypt_failed, Toast.LENGTH_SHORT).show()
                    return@authenticate
                }
                runCatching {
                    val plain = passwordVaultRepository.decryptPassword(entry)
                    val script = PasswordVaultRepository.buildAutofillScript(entry.username, plain)
                    wv.evaluateJavascript(script, null)
                    Toast.makeText(this, R.string.pass_autofilled_toast, Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(this, R.string.pass_decrypt_failed, Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    private fun showSavePasswordForSiteDialog() {
        val host = currentExternalDomain().orEmpty()
        val (hostField, hostInput) = MaterialDialogInputs.createField(
            context = this,
            hint = "域名，例如 example.com",
            initialValue = host
        )
        val (userField, userInput) = MaterialDialogInputs.createField(
            context = this,
            hint = "用户名 / 邮箱",
            topMarginDp = 12
        )
        val (passField, passInput) = MaterialDialogInputs.createField(
            context = this,
            hint = "密码",
            isPassword = true,
            topMarginDp = 12
        )
        val box = MaterialDialogInputs.createContainer(this, hostField, userField, passField)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.tool_save_password)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val h = hostInput.text?.toString()?.trim().orEmpty()
                val u = userInput.text?.toString()?.trim().orEmpty()
                val p = passInput.text?.toString().orEmpty()
                if (h.isNotEmpty() && u.isNotEmpty() && p.isNotEmpty()) {
                    lifecycleScope.launch {
                        passwordVaultRepository.saveCredential(h, u, p)
                        Toast.makeText(this@ShellActivity, R.string.pass_saved_toast, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showImageLongPressDialog(imageUrl: String) {
        val options = arrayOf(
            getString(R.string.img_action_save),
            getString(R.string.img_action_view),
            getString(R.string.img_action_copy_url),
            getString(R.string.img_action_share),
            getString(R.string.img_action_block),
            getString(R.string.img_action_search)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.img_menu_title)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        val fileName = ChunkPlanner.resolveFileName(imageUrl, null, "image/*")
                        lifecycleScope.launch {
                            downloadCoordinator.enqueue(
                                url = imageUrl,
                                suggestedName = fileName,
                                mimeType = "image/*",
                                headers = mapOf("Referer" to currentPageUrl()).filterValues { it.startsWith("http") }
                            )
                            Toast.makeText(
                                this@ShellActivity,
                                getString(R.string.download_enqueued_toast, fileName),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                    1 -> {
                        val isIncognito = tabManager.activeTab()?.isIncognito == true
                        tabManager.openNewTab(imageUrl, isIncognito = isIncognito, activate = true)
                        syncActiveTabChrome()
                    }
                    2 -> {
                        val cm = getSystemService(ClipboardManager::class.java)
                        cm?.setPrimaryClip(ClipData.newPlainText("Image URL", imageUrl))
                        Toast.makeText(this, R.string.pass_copied_toast, Toast.LENGTH_SHORT).show()
                    }
                    3 -> {
                        SafeSystemLaunch.shareTextSafely(this, imageUrl, getString(R.string.img_action_share))
                    }
                    4 -> {
                        lifecycleScope.launch {
                            adBlockManager.addCustomRule(imageUrl, label = "Image block")
                            tabManager.activeWebView()?.reload()
                            Toast.makeText(this@ShellActivity, R.string.adblock_rule_saved_toast, Toast.LENGTH_SHORT).show()
                        }
                    }
                    5 -> showImageSearchEngineDialog(imageUrl)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showImageSearchEngineDialog(imageUrl: String) {
        val engines = ImageSearchEngine.entries
        val names = engines.map { it.displayName }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.img_search_dialog_title)
            .setItems(names) { _, which ->
                val searchUrl = engines[which].buildSearchUrl(imageUrl)
                val isIncognito = tabManager.activeTab()?.isIncognito == true
                tabManager.openNewTab(searchUrl, isIncognito = isIncognito, activate = true)
                syncActiveTabChrome()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun focusAddressBarAndShowIme() {
        binding.topBar.visibility = View.VISIBLE
        binding.topBar.setBackgroundColor(
            ContextCompat.getColor(
                this,
                if (isIncognitoChromeActive) R.color.hoshimi_incognito_bg else R.color.md_theme_surfaceContainerLow
            )
        )
        binding.addressPill.visibility = View.VISIBLE
        binding.homeTopBar.visibility = View.GONE
        binding.topBarDivider.visibility = View.VISIBLE
        binding.addressInput.requestFocus()
        binding.addressInput.selectAll()
        binding.addressInput.post {
            WindowCompat.getInsetsController(window, binding.addressInput)
                .show(WindowInsetsCompat.Type.ime())
        }
    }

    private fun updateTopBarMode(url: String) {
        if (customFullscreenView != null || isInPictureInPictureMode) {
            binding.topBar.visibility = View.GONE
            binding.topBarDivider.visibility = View.GONE
            return
        }
        val isHomeIdle = InternalPageRoutes.isHomeUrl(url) &&
            !binding.addressInput.hasFocus() &&
            !isFindBarOpen
        binding.topBar.visibility = View.VISIBLE
        if (isHomeIdle) {
            binding.topBar.setBackgroundColor(
                ContextCompat.getColor(
                    this,
                    if (isIncognitoChromeActive) R.color.hoshimi_incognito_bg else R.color.md_theme_surface
                )
            )
            binding.addressPill.visibility = View.GONE
            binding.homeTopBar.visibility = if (isIncognitoChromeActive) View.VISIBLE else View.GONE
            binding.homeIncognitoButton.visibility = if (isIncognitoChromeActive) View.VISIBLE else View.GONE
            binding.homeIncognitoButton.imageTintList = ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.hoshimi_incognito_fg)
            )
            binding.topBarDivider.visibility = View.GONE
            binding.loadProgressBar.visibility = View.GONE
        } else {
            binding.topBar.setBackgroundColor(
                ContextCompat.getColor(
                    this,
                    if (isIncognitoChromeActive) R.color.hoshimi_incognito_bg else R.color.md_theme_surfaceContainerLow
                )
            )
            binding.addressPill.visibility = View.VISIBLE
            binding.homeTopBar.visibility = View.GONE
            binding.homeIncognitoButton.visibility = View.GONE
            binding.topBarDivider.visibility = View.VISIBLE
        }
    }

    private fun clearAddressBarFocus() {
        binding.addressInput.clearFocus()
        WindowCompat.getInsetsController(window, binding.addressInput)
            .hide(WindowInsetsCompat.Type.ime())
    }

    private fun setAddressInputTextProgrammatically(value: String) {
        if (binding.addressInput.text?.toString() == value) return
        isUpdatingAddressTextProgrammatically = true
        binding.addressInput.setText(value)
        isUpdatingAddressTextProgrammatically = false
    }

    private fun computeIdleAddressDisplay(url: String): String {
        if (InternalPageRoutes.isInternalUrl(url) || url.isBlank()) {
            return InternalPageRoutes.toDisplayUrl(url)
        }
        val title = tabManager.activeWebView()?.title?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals("about:blank", ignoreCase = true) }
            ?: tabManager.activeTab()?.title?.trim()
                ?.takeIf { it.isNotEmpty() && !it.equals("about:blank", ignoreCase = true) }
        return title ?: InternalPageRoutes.toDisplayUrl(url)
    }

    private fun updateAddressText(url: String) {
        if (!binding.addressInput.hasFocus()) {
            setAddressInputTextProgrammatically(computeIdleAddressDisplay(url))
        }
        updateAddressBarIcons(url)
        updateTopBarMode(url)
    }

    private fun updateAddressBarIcons(url: String) {
        val isEditing = binding.addressInput.hasFocus()
        val isInternal = InternalPageRoutes.isInternalUrl(url) || url.isBlank()
        val isHttps = !isEditing && !isInternal && url.startsWith("https://", ignoreCase = true)
        val isHttp = !isEditing && !isInternal && url.startsWith("http://", ignoreCase = true)

        binding.addressIncognitoIndicator.visibility =
            if (isIncognitoChromeActive && !isEditing) View.VISIBLE else View.GONE
        binding.addressIncognitoIndicator.imageTintList = ColorStateList.valueOf(
            ContextCompat.getColor(this, R.color.hoshimi_incognito_accent)
        )

        when {
            isHttps -> {
                binding.securityButton.setImageResource(R.drawable.ic_sym_lock)
                binding.securityButton.imageTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(
                        this,
                        if (isIncognitoChromeActive) R.color.hoshimi_incognito_https else R.color.md_theme_tertiary
                    )
                )
                binding.securityButton.contentDescription = getString(R.string.security_https_desc)
                binding.securityButton.isClickable = true
                binding.securityButton.isFocusable = true
            }
            isHttp -> {
                binding.securityButton.setImageResource(R.drawable.ic_sym_warning)
                binding.securityButton.imageTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(
                        this,
                        if (isIncognitoChromeActive) R.color.hoshimi_incognito_error else R.color.md_theme_error
                    )
                )
                binding.securityButton.contentDescription = getString(R.string.security_http_desc)
                binding.securityButton.isClickable = true
                binding.securityButton.isFocusable = true
            }
            else -> {
                binding.securityButton.setImageResource(R.drawable.ic_sym_search)
                val tintColor = if (isIncognitoChromeActive) {
                    R.color.hoshimi_incognito_accent
                } else {
                    R.color.md_theme_onSurfaceVariant
                }
                binding.securityButton.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(this, tintColor))
                binding.securityButton.contentDescription = getString(R.string.address_bar_hint)
                binding.securityButton.isClickable = false
                binding.securityButton.isFocusable = false
            }
        }

        if (isEditing) {
            val hasText = !binding.addressInput.text.isNullOrEmpty()
            binding.addressClearButton.visibility = if (hasText) View.VISIBLE else View.GONE
            binding.addressGoButton.visibility = View.VISIBLE
            binding.addressActionButton.visibility = View.GONE
        } else {
            binding.addressClearButton.visibility = View.GONE
            binding.addressGoButton.visibility = View.GONE
            binding.addressActionButton.visibility = View.VISIBLE
            if (isPageLoading) {
                binding.addressActionButton.setImageResource(R.drawable.ic_sym_close)
                binding.addressActionButton.contentDescription = getString(R.string.cd_nav_stop)
            } else {
                binding.addressActionButton.setImageResource(R.drawable.ic_sym_refresh)
                binding.addressActionButton.contentDescription = getString(R.string.cd_nav_reload)
            }
        }
    }

    private fun setupOmniboxAndPageInfo() {
        omniboxAdapter = OmniboxSuggestionAdapter(
            onSelect = { item ->
                clearAddressBarFocus()
                if (item.kind == OmniboxSuggestionKind.OPEN_TAB && item.tabId != null) {
                    tabManager.activateTab(item.tabId)
                    syncActiveTabChrome()
                } else {
                    val resolved = NavigationInputResolver.resolveUserInput(
                        item.targetUrl,
                        globalSettings.defaultSearchEngineUrl
                    )
                    if (resolved.isNotEmpty()) navigateTo(resolved)
                }
            },
            onFill = { item ->
                binding.addressInput.setText(item.fillText)
                binding.addressInput.setSelection(item.fillText.length)
                updateAddressBarIcons(currentPageUrl())
                refreshOmniboxSuggestions(item.fillText)
            }
        )
        binding.omniboxRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.omniboxRecyclerView.adapter = omniboxAdapter
        binding.omniboxOverlay.setOnClickListener { clearAddressBarFocus() }

        binding.pageInfoOverlay.setOnClickListener { hidePageInfoPanel() }
        binding.pageInfoHistoryButton.setOnClickListener {
            val domain = currentExternalDomain()
            hidePageInfoPanel()
            startActivity(
                LibraryActivity.createIntent(
                    context = this,
                    initialPage = LibraryActivity.PAGE_HISTORY,
                    initialHistoryQuery = domain
                )
            )
        }
        binding.pageInfoQrButton.setOnClickListener {
            val url = currentPageUrl()
            val title = tabManager.activeWebView()?.title?.ifBlank { url } ?: url
            hidePageInfoPanel()
            showPageQrDialog(title, url)
        }
        binding.pageInfoCertAction.setOnClickListener {
            val cert = tabManager.activeWebView()?.certificate
            hidePageInfoPanel()
            showCertificateInfoDialog(cert)
        }
        binding.pageInfoCookiesAction.setOnClickListener {
            val url = currentPageUrl()
            hidePageInfoPanel()
            showSiteCookiesDialog(url)
        }
        binding.pageInfoSiteSettingsAction.setOnClickListener {
            val domain = currentExternalDomain() ?: return@setOnClickListener
            hidePageInfoPanel()
            startActivity(SiteSettingsActivity.createIntent(this, domain))
        }
        binding.pageInfoScriptsAction.setOnClickListener {
            val domain = currentExternalDomain() ?: return@setOnClickListener
            val url = currentPageUrl()
            hidePageInfoPanel()
            showSiteScriptsDialog(domain, url)
        }
        binding.pageInfoReadModeAction.setOnClickListener {
            hidePageInfoPanel()
            toggleReadMode()
        }
    }

    private fun showOmniboxOverlay() {
        MotionTokens.showTopSheet(binding.omniboxOverlay, binding.omniboxCard)
    }

    private fun hideOmniboxOverlay() {
        omniboxSuggestJob?.cancel()
        omniboxSuggestJob = null
        MotionTokens.hideTopSheet(binding.omniboxOverlay, binding.omniboxCard)
    }

    private fun isPageInfoVisible(): Boolean = isPageInfoOpen

    private fun showPageInfoPanel() {
        val url = currentPageUrl()
        if (InternalPageRoutes.isInternalUrl(url)) return
        val title = tabManager.activeWebView()?.title?.trim()
            ?.takeIf { it.isNotEmpty() } ?: url
        binding.pageInfoTitle.text = title
        val mutedColor = ContextCompat.getColor(
            this,
            if (isIncognitoChromeActive) R.color.hoshimi_incognito_accent else R.color.md_theme_onSurfaceVariant
        )
        binding.pageInfoUrl.setTextColor(mutedColor)
        val segments = UrlHighlightFormatter.parse(url)
        if (segments != null) {
            val schemeColor = ContextCompat.getColor(
                this,
                if (segments.isHttps) {
                    if (isIncognitoChromeActive) R.color.hoshimi_incognito_https else R.color.md_theme_tertiary
                } else {
                    if (isIncognitoChromeActive) R.color.hoshimi_incognito_error else R.color.md_theme_error
                }
            )
            val hostColor = ContextCompat.getColor(
                this,
                if (isIncognitoChromeActive) R.color.hoshimi_incognito_fg else R.color.md_theme_onSurface
            )
            val spannable = SpannableString(url).apply {
                setSpan(
                    ForegroundColorSpan(schemeColor),
                    segments.schemeRange.first,
                    segments.schemeRange.last + 1,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                setSpan(
                    ForegroundColorSpan(hostColor),
                    segments.hostRange.first,
                    segments.hostRange.last + 1,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                segments.tailRange?.let { tail ->
                    setSpan(
                        ForegroundColorSpan(mutedColor),
                        tail.first,
                        tail.last + 1,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
            }
            binding.pageInfoUrl.text = spannable
        } else {
            binding.pageInfoUrl.text = url
        }
        val tabId = tabManager.activeTab()?.id
        val webView = tabManager.activeWebView()
        binding.pageInfoReadModeAction.setText(
            if (readModeController.isActive(tabId)) {
                R.string.page_info_exit_read_mode
            } else {
                R.string.page_info_read_mode
            }
        )
        isPageInfoOpen = true
        MotionTokens.showTopSheet(binding.pageInfoOverlay, binding.pageInfoCard)
        if (tabId != null && webView != null) {
            readModeController.syncActiveState(tabId, webView) { active ->
                if (tabManager.activeTab()?.id == tabId && isPageInfoVisible()) {
                    binding.pageInfoReadModeAction.setText(
                        if (active) {
                            R.string.page_info_exit_read_mode
                        } else {
                            R.string.page_info_read_mode
                        }
                    )
                }
            }
        }
    }

    private fun hidePageInfoPanel() {
        if (!isPageInfoOpen && binding.pageInfoOverlay.visibility != View.VISIBLE) return
        isPageInfoOpen = false
        MotionTokens.hideTopSheet(binding.pageInfoOverlay, binding.pageInfoCard)
    }

    private fun refreshOmniboxSuggestions(rawQuery: String) {
        omniboxSuggestJob?.cancel()
        val query = rawQuery.trim()
        val lower = query.lowercase()
        val openTabsSnapshot = tabManager.uiState.value.tabs
        val searchTemplate = globalSettings.defaultSearchEngineUrl

        omniboxSuggestJob = lifecycleScope.launch {
            if (query.isNotEmpty()) delay(120L)
            val result = withContext(Dispatchers.IO) {
                val list = ArrayList<OmniboxSuggestion>()
                val seenKeys = HashSet<String>()

                // 1. Open tabs (max 2, never leak incognito tabs into normal-tab suggestions)
                val activeIsIncognito = tabManager.activeTab()?.isIncognito == true
                if ((globalSettings.searchSuggestionsMask and BrowserSettingsSnapshot.SUGGEST_TABS) != 0) {
                    openTabsSnapshot
                        .filter { tab ->
                            (!tab.isIncognito || activeIsIncognito) &&
                                !InternalPageRoutes.isInternalUrl(tab.url) &&
                                (query.isEmpty() ||
                                    tab.title.lowercase().contains(lower) ||
                                    tab.url.lowercase().contains(lower))
                        }
                        .take(2)
                        .forEach { tab ->
                            val key = tab.url.lowercase()
                            if (seenKeys.add("tab:$key")) {
                                list += OmniboxSuggestion(
                                    id = "tab_${tab.id}",
                                    kind = OmniboxSuggestionKind.OPEN_TAB,
                                    title = tab.title.ifBlank { tab.url },
                                    subtitle = tab.url,
                                    targetUrl = tab.url,
                                    fillText = tab.url,
                                    tabId = tab.id
                                )
                            }
                        }
                }

                // 2. Bookmarks (max 3)
                if ((globalSettings.searchSuggestionsMask and BrowserSettingsSnapshot.SUGGEST_BOOKMARKS) != 0) {
                    val bookmarks = bookmarkDao.getAllItems()
                    bookmarks
                        .filter { bm ->
                            query.isEmpty() ||
                                bm.title.lowercase().contains(lower) ||
                                bm.url.lowercase().contains(lower)
                        }
                        .take(3)
                        .forEach { bm ->
                            val key = bm.url.lowercase()
                            if (seenKeys.add("bm:$key")) {
                                list += OmniboxSuggestion(
                                    id = "bm_${bm.id}",
                                    kind = OmniboxSuggestionKind.BOOKMARK,
                                    title = bm.title.ifBlank { bm.url },
                                    subtitle = bm.url,
                                    targetUrl = bm.url,
                                    fillText = bm.url
                                )
                            }
                        }
                }

                // 3. History (max 4)
                if ((globalSettings.searchSuggestionsMask and BrowserSettingsSnapshot.SUGGEST_HISTORY) != 0) {
                    val history = historyDao.observeRecent(100).first()
                    history
                        .filter { h ->
                            query.isEmpty() ||
                                h.title.lowercase().contains(lower) ||
                                h.url.lowercase().contains(lower)
                        }
                        .take(4)
                        .forEach { h ->
                            val key = h.url.lowercase()
                            if (seenKeys.add("his:$key")) {
                                list += OmniboxSuggestion(
                                    id = "his_${h.id}",
                                    kind = OmniboxSuggestionKind.HISTORY,
                                    title = h.title.ifBlank { h.url },
                                    subtitle = h.url,
                                    targetUrl = h.url,
                                    fillText = h.url
                                )
                            }
                        }
                }

                // 4. Remote OpenSearch suggestions (max 4, skip in incognito)
                if (query.isNotEmpty() &&
                    !activeIsIncognito &&
                    (globalSettings.searchSuggestionsMask and BrowserSettingsSnapshot.SUGGEST_ENGINE) != 0
                ) {
                    val remote = runCatching {
                        searchSuggestionService.suggest(
                            query = query,
                            searchEngineTemplate = searchTemplate,
                            localBookmarks = emptyList(),
                            maxItems = 4
                        )
                    }.getOrDefault(emptyList())
                    remote.forEachIndexed { idx, s ->
                        if (seenKeys.add("q:${s.text.lowercase()}")) {
                            list += OmniboxSuggestion(
                                id = "srch_${idx}_${s.text}",
                                kind = OmniboxSuggestionKind.SEARCH,
                                title = s.text,
                                subtitle = "",
                                targetUrl = s.url ?: s.text,
                                fillText = s.text
                            )
                        }
                    }
                }
                list
            }
            if (binding.addressInput.hasFocus()) {
                omniboxAdapter.submitList(result)
            }
        }
    }

    private fun showPageQrDialog(title: String, url: String) {
        val bmp = QrCodeGenerator.generate(url, sizePx = 560) ?: return
        val pad = (20 * resources.displayMetrics.density).toInt()
        val qrSize = (220 * resources.displayMetrics.density).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(pad, pad, pad, pad / 2)
            addView(
                ImageView(this@ShellActivity).apply {
                    setImageBitmap(bmp)
                    contentDescription = getString(R.string.page_qr_dialog_title)
                },
                LinearLayout.LayoutParams(qrSize, qrSize)
            )
            addView(
                TextView(this@ShellActivity).apply {
                    text = title
                    setTextAppearance(R.style.TextAppearance_Hoshimi_BodyMedium)
                    gravity = Gravity.CENTER
                    setPadding(0, pad / 2, 0, 2)
                    maxLines = 2
                }
            )
            addView(
                TextView(this@ShellActivity).apply {
                    text = url
                    setTextAppearance(R.style.TextAppearance_Hoshimi_BodySmall)
                    gravity = Gravity.CENTER
                    maxLines = 2
                }
            )
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.page_qr_dialog_title)
            .setView(container)
            .setNeutralButton(R.string.page_qr_copy_link) { _, _ ->
                val cm = getSystemService(ClipboardManager::class.java)
                cm?.setPrimaryClip(ClipData.newPlainText("Hoshimi URL", url))
                Toast.makeText(this, R.string.pass_copied_toast, Toast.LENGTH_SHORT).show()
            }
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun showCertificateInfoDialog(cert: SslCertificate?) {
        if (cert == null) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.cert_dialog_title)
                .setMessage(R.string.cert_unavailable)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        val dateFormat = SimpleDateFormat("yyyy年M月d日 HH:mm", Locale.getDefault())
        val issued = cert.validNotBeforeDate?.let { dateFormat.format(it) } ?: "-"
        val expires = cert.validNotAfterDate?.let { dateFormat.format(it) } ?: "-"
        val subject = cert.issuedTo
        val issuer = cert.issuedBy

        val message = buildString {
            append(getString(R.string.cert_section_subject)).append('\n')
            append(getString(R.string.cert_field_cn)).append('\n')
            append(subject?.cName?.ifBlank { "-" } ?: "-").append('\n')
            append(getString(R.string.cert_field_o)).append('\n')
            append(subject?.oName?.ifBlank { "-" } ?: "-").append('\n')
            append(getString(R.string.cert_field_ou)).append('\n')
            append(subject?.uName?.ifBlank { "-" } ?: "-").append("\n\n")

            append(getString(R.string.cert_section_issuer)).append('\n')
            append(getString(R.string.cert_field_cn)).append('\n')
            append(issuer?.cName?.ifBlank { "-" } ?: "-").append('\n')
            append(getString(R.string.cert_field_o)).append('\n')
            append(issuer?.oName?.ifBlank { "-" } ?: "-").append("\n\n")

            append(getString(R.string.cert_section_validity)).append('\n')
            append(getString(R.string.cert_field_issued)).append('\n')
            append(issued).append('\n')
            append(getString(R.string.cert_field_expires)).append('\n')
            append(expires)
        }

        val padH = (24 * resources.displayMetrics.density).toInt()
        val padV = (12 * resources.displayMetrics.density).toInt()
        val scroll = ScrollView(this).apply {
            addView(
                TextView(this@ShellActivity).apply {
                    text = message
                    setTextIsSelectable(true)
                    setTextAppearance(R.style.TextAppearance_Hoshimi_BodyMedium)
                    setLineSpacing(0f, 1.25f)
                    setPadding(padH, padV, padH, padV)
                }
            )
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.cert_dialog_title)
            .setView(scroll)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun showSiteCookiesDialog(url: String) {
        if (isFinishing || isDestroyed) return
        val isIncognito = tabManager.activeTab()?.isIncognito == true
        val cm = if (isIncognito) {
            tabManager.getIncognitoCookieManager()
        } else {
            CookieManager.getInstance()
        }
        if (cm == null) {
            Toast.makeText(this, R.string.incognito_banner_degraded, Toast.LENGTH_SHORT).show()
            return
        }
        val rawCookies = cm.getCookie(url).orEmpty().trim()
        val formatted = if (rawCookies.isEmpty()) {
            getString(R.string.cookies_empty)
        } else {
            rawCookies.split(";").joinToString("\n\n") { it.trim() }
        }
        val padH = (24 * resources.displayMetrics.density).toInt()
        val padV = (12 * resources.displayMetrics.density).toInt()
        val scroll = ScrollView(this).apply {
            addView(
                TextView(this@ShellActivity).apply {
                    text = formatted
                    setTextIsSelectable(true)
                    setTextAppearance(R.style.TextAppearance_Hoshimi_BodySmall)
                    setLineSpacing(0f, 1.25f)
                    setPadding(padH, padV, padH, padV)
                }
            )
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.cookies_dialog_title)
            .setView(scroll)
            .setNeutralButton(R.string.cookies_clear) { _, _ ->
                if (rawCookies.isNotEmpty()) {
                    val host = Uri.parse(url).host.orEmpty()
                    rawCookies.split(";").forEach { pair ->
                        val name = pair.substringBefore('=').trim()
                        if (name.isNotEmpty()) {
                            cm.setCookie(url, "$name=; Max-Age=0; path=/")
                            if (host.isNotEmpty()) {
                                cm.setCookie(url, "$name=; Max-Age=0; domain=$host; path=/")
                            }
                        }
                    }
                    cm.flush()
                }
                Toast.makeText(this, R.string.cookies_cleared_toast, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.scanner_action_copy) { _, _ ->
                val clip = getSystemService(ClipboardManager::class.java)
                clip?.setPrimaryClip(ClipData.newPlainText("Cookies", rawCookies))
                Toast.makeText(this, R.string.pass_copied_toast, Toast.LENGTH_SHORT).show()
            }
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun showSiteScriptsDialog(domain: String, url: String) {
        lifecycleScope.launch {
            val matched = userScriptManager.getAllScriptsMatchingUrl(url)
            val padH = (20 * resources.displayMetrics.density).toInt()
            val padV = (12 * resources.displayMetrics.density).toInt()
            val root = LinearLayout(this@ShellActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(padH, padV, padH, padV)
            }
            val header = LinearLayout(this@ShellActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(
                    TextView(this@ShellActivity).apply {
                        text = getString(R.string.site_scripts_dialog_title, domain)
                        setTextAppearance(R.style.TextAppearance_Hoshimi_TitleMedium)
                    },
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                )
            }
            var dialogRef: androidx.appcompat.app.AlertDialog? = null
            header.addView(
                ImageButton(this@ShellActivity).apply {
                    setImageResource(R.drawable.ic_sym_add)
                    contentDescription = getString(R.string.cd_site_scripts_add)
                    background = null
                    imageTintList = ColorStateList.valueOf(
                        ContextCompat.getColor(this@ShellActivity, R.color.md_theme_onSurface)
                    )
                    setOnClickListener {
                        dialogRef?.dismiss()
                        startActivity(UserScriptsActivity.createEditorIntent(this@ShellActivity, defaultDomain = domain))
                    }
                },
                LinearLayout.LayoutParams(
                    resources.getDimensionPixelSize(R.dimen.touch_target_min),
                    resources.getDimensionPixelSize(R.dimen.touch_target_min)
                )
            )
            root.addView(header)

            if (matched.isEmpty()) {
                root.addView(
                    TextView(this@ShellActivity).apply {
                        text = getString(R.string.site_scripts_empty)
                        setTextAppearance(R.style.TextAppearance_Hoshimi_BodyMedium)
                        setTextColor(ContextCompat.getColor(this@ShellActivity, R.color.md_theme_onSurfaceVariant))
                        setPadding(0, padV, 0, padV)
                    }
                )
            } else {
                matched.forEach { script ->
                    val row = LinearLayout(this@ShellActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        minimumHeight = resources.getDimensionPixelSize(R.dimen.touch_target_min)
                    }
                    val label = TextView(this@ShellActivity).apply {
                        text = script.name
                        setTextAppearance(R.style.TextAppearance_Hoshimi_BodyLarge)
                        setPadding(0, (10 * resources.displayMetrics.density).toInt(), 0, (10 * resources.displayMetrics.density).toInt())
                        setOnClickListener {
                            dialogRef?.dismiss()
                            startActivity(UserScriptsActivity.createDetailIntent(this@ShellActivity, script.scriptId))
                        }
                    }
                    val toggle = MaterialSwitch(this@ShellActivity).apply {
                        isChecked = script.enabled
                        setOnCheckedChangeListener { _, checked ->
                            lifecycleScope.launch {
                                userScriptManager.setScriptEnabled(script.scriptId, checked)
                                withContext(Dispatchers.Main) {
                                    tabManager.syncUserScriptsForLiveTabs()
                                }
                            }
                        }
                    }
                    row.addView(label, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    row.addView(toggle)
                    root.addView(row)
                }
            }

            dialogRef = MaterialAlertDialogBuilder(this@ShellActivity)
                .setView(root)
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }
    }

    private fun updateNavButtons() {
        val wv = tabManager.activeWebView()
        val canBack = wv?.canGoBack() == true
        val canForward = wv?.canGoForward() == true

        binding.backButton.isEnabled = canBack
        binding.backButton.alpha = if (canBack) 1.0f else 0.35f
        binding.forwardButton.isEnabled = canForward
        binding.forwardButton.alpha = if (canForward) 1.0f else 0.35f
    }

    private fun hideCrashBanner() {
        binding.crashBanner.visibility = View.GONE
    }

    private fun supportsPictureInPicture(): Boolean =
        packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    // region HoshimiBridgeListener
    override fun onBridgeNavigate(grant: BridgeGrant, callbackId: String, rawInput: String) {
        runOnUiThread {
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
                    globalSettings.defaultSearchEngineUrl
                )
                if (resolved.isNotEmpty()) {
                    navigateTo(resolved)
                }
            }
            tabManager.deliverBridgeCallback(grant, callbackId, !isForbiddenScheme, "{\"ok\":${!isForbiddenScheme}}")
        }
    }

    override fun onBridgeNavigateHome(grant: BridgeGrant, callbackId: String) {
        runOnUiThread {
            hideCrashBanner()
            tabManager.loadHomeInActiveTab()
            updateAddressText(InternalPageRoutes.HOME_ASSET_URL)
            tabManager.deliverBridgeCallback(grant, callbackId, true, "{\"ok\":true}")
        }
    }

    override fun onBridgeReload(grant: BridgeGrant, callbackId: String) {
        runOnUiThread {
            tabManager.activeWebView()?.reload()
            tabManager.deliverBridgeCallback(grant, callbackId, true, "{\"ok\":true}")
        }
    }

    override fun onBridgeSearchSuggest(grant: BridgeGrant, callbackId: String, query: String) {
        runOnUiThread {
            val isIncognito = tabManager.isTabIncognito(grant.tabId)
            val mask = globalSettings.searchSuggestionsMask
            activeSuggestJob?.cancel()
            activeSuggestJob = lifecycleScope.launch {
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
                        io.github.daisukikaffuchino.hoshimi.search.SearchSuggestionItem(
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
        runOnUiThread {
            lifecycleScope.launch {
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
                tabManager.deliverBridgeCallback(grant, callbackId, true, payload)
            }
        }
    }

    override fun onBridgeOpenNativeBookmarks(grant: BridgeGrant, callbackId: String) {
        runOnUiThread {
            startActivity(LibraryActivity.createIntent(this, LibraryActivity.PAGE_BOOKMARKS))
            tabManager.deliverBridgeCallback(grant, callbackId, true, "{\"ok\":true}")
        }
    }

    override fun onBridgeAddHomeBookmark(grant: BridgeGrant, callbackId: String) {
        runOnUiThread {
            showBookmarkEditorDialog(
                existing = null,
                defaultTitle = "",
                defaultUrl = "",
                defaultPinnedToHome = true
            )
            tabManager.deliverBridgeCallback(grant, callbackId, true, "{\"ok\":true}")
        }
    }

    override fun onBridgeManageHomeBookmark(
        grant: BridgeGrant,
        callbackId: String,
        bookmarkId: String,
        title: String,
        url: String
    ) {
        runOnUiThread {
            lifecycleScope.launch {
                val existing = withContext(Dispatchers.IO) {
                    (if (bookmarkId.isNotEmpty()) bookmarkDao.findById(bookmarkId) else null)
                        ?: (if (url.isNotEmpty()) bookmarkDao.findByUrl(url) else null)
                }
                if (existing != null) {
                    val displayTitle = existing.title.ifBlank { existing.url }
                    val actions = arrayOf(
                        getString(R.string.home_shortcut_action_edit),
                        getString(R.string.home_shortcut_action_delete)
                    )
                    MaterialAlertDialogBuilder(this@ShellActivity)
                        .setTitle(displayTitle)
                        .setItems(actions) { _, which ->
                            when (which) {
                                0 -> showBookmarkEditorDialog(
                                    existing = existing,
                                    defaultTitle = existing.title,
                                    defaultUrl = existing.url,
                                    defaultPinnedToHome = existing.pinnedToHome
                                )
                                1 -> deleteHomeShortcutWithUndo(existing)
                            }
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
                tabManager.deliverBridgeCallback(grant, callbackId, true, "{\"ok\":true}")
            }
        }
    }

    private fun showBookmarkEditorDialog(
        existing: BookmarkItemEntity?,
        defaultTitle: String,
        defaultUrl: String,
        defaultPinnedToHome: Boolean
    ) {
        lifecycleScope.launch {
            val allFolders = withContext(Dispatchers.IO) { bookmarkDao.getAllFolders() }.toMutableList()
            val editorBinding = DialogBookmarkEditorBinding.inflate(layoutInflater)
            var selectedFolderId: String? = existing?.folderId
            val rootLabel = getString(R.string.bookmarks_root_folder)

            fun updateFolderLabel() {
                editorBinding.bookmarkFolderText.text = allFolders
                    .firstOrNull { it.id == selectedFolderId }
                    ?.title
                    ?: rootLabel
            }

            editorBinding.bookmarkTitleInput.setText(existing?.title ?: defaultTitle)
            editorBinding.bookmarkUrlInput.setText(existing?.url ?: defaultUrl)
            editorBinding.bookmarkPinHomeCheckbox.isChecked = existing?.pinnedToHome ?: defaultPinnedToHome
            updateFolderLabel()

            editorBinding.bookmarkFolderRow.setOnClickListener {
                val labels = ArrayList<String>(allFolders.size + 2)
                labels += rootLabel
                allFolders.forEach { labels += it.title }
                labels += "+ ${getString(R.string.bookmarks_add_folder)}"

                MaterialAlertDialogBuilder(this@ShellActivity)
                    .setTitle(R.string.bookmark_dialog_choose_folder)
                    .setItems(labels.toTypedArray()) { _, which ->
                        when (which) {
                            0 -> {
                                selectedFolderId = null
                                updateFolderLabel()
                            }
                            labels.lastIndex -> {
                                val (folderField, folderInput) = MaterialDialogInputs.createField(
                                    context = this@ShellActivity,
                                    hint = getString(R.string.bookmarks_folder_name_hint)
                                )
                                val wrap = MaterialDialogInputs.createContainer(this@ShellActivity, folderField)
                                MaterialAlertDialogBuilder(this@ShellActivity)
                                    .setTitle(R.string.bookmarks_add_folder)
                                    .setView(wrap)
                                    .setPositiveButton(android.R.string.ok) { _, _ ->
                                        val name = folderInput.text?.toString()?.trim().orEmpty()
                                        if (name.isNotEmpty()) {
                                            if (allFolders.any { it.title.trim().equals(name, ignoreCase = true) }) {
                                                Toast.makeText(
                                                    this@ShellActivity,
                                                    R.string.bookmarks_folder_duplicate_toast,
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                                return@setPositiveButton
                                            }
                                            val now = System.currentTimeMillis()
                                            val newFolder = BookmarkFolderEntity(
                                                id = "fld-${UUID.randomUUID()}",
                                                title = name,
                                                parentFolderId = null,
                                                createdAt = now,
                                                lastUpdatedAt = now
                                            )
                                            lifecycleScope.launch {
                                                withContext(Dispatchers.IO) {
                                                    bookmarkDao.upsertFolder(newFolder)
                                                }
                                                allFolders += newFolder
                                                selectedFolderId = newFolder.id
                                                updateFolderLabel()
                                            }
                                        }
                                    }
                                    .setNegativeButton(android.R.string.cancel, null)
                                    .show()
                            }
                            else -> {
                                selectedFolderId = allFolders[which - 1].id
                                updateFolderLabel()
                            }
                        }
                    }
                    .show()
            }

            val builder = MaterialAlertDialogBuilder(this@ShellActivity)
                .setTitle(
                    if (existing == null) R.string.bookmark_dialog_add_title
                    else R.string.bookmark_dialog_edit_title
                )
                .setView(editorBinding.root)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    val rawUrl = editorBinding.bookmarkUrlInput.text?.toString()?.trim().orEmpty()
                    val rawTitle = editorBinding.bookmarkTitleInput.text?.toString()?.trim().orEmpty()
                    if (rawUrl.isEmpty()) {
                        Toast.makeText(this@ShellActivity, R.string.home_shortcut_invalid_url, Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                    val normalizedUrl = if (rawUrl.contains("://")) rawUrl else "https://$rawUrl"
                    val finalTitle = rawTitle.ifBlank {
                        runCatching { Uri.parse(normalizedUrl).host }.getOrNull().orEmpty()
                            .ifBlank { normalizedUrl }
                    }
                    val pinned = editorBinding.bookmarkPinHomeCheckbox.isChecked
                    val now = System.currentTimeMillis()
                    lifecycleScope.launch(Dispatchers.IO) {
                        val entity = if (existing != null) {
                            existing.copy(
                                title = finalTitle,
                                url = normalizedUrl,
                                folderId = selectedFolderId,
                                lastUpdatedAt = now,
                                pinnedToHome = pinned
                            )
                        } else {
                            val ordering = bookmarkDao.countItems()
                            BookmarkItemEntity(
                                id = "bm-${UUID.randomUUID()}",
                                url = normalizedUrl,
                                title = finalTitle,
                                folderId = selectedFolderId,
                                ordering = ordering,
                                createdAt = now,
                                lastUpdatedAt = now,
                                pinnedToHome = pinned
                            )
                        }
                        bookmarkDao.upsertItem(entity)
                        withContext(Dispatchers.Main) {
                            Toast.makeText(
                                this@ShellActivity,
                                if (existing == null) R.string.menu_bookmark_added else R.string.bookmark_updated_toast,
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)

            if (existing != null) {
                builder.setNeutralButton(R.string.bookmark_dialog_delete) { _, _ ->
                    deleteHomeShortcutWithUndo(existing)
                }
            }

            val dialog = builder.show()
            if (existing != null) {
                dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEUTRAL)
                    ?.setTextColor(ContextCompat.getColor(this@ShellActivity, R.color.md_theme_error))
            }
        }
    }

    private fun deleteHomeShortcutWithUndo(item: BookmarkItemEntity) {
        val label = getString(R.string.snackbar_deleted_one, item.title.ifBlank { item.url })
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { bookmarkDao.deleteItem(item.id) }
            Snackbar.make(binding.root, label, Snackbar.LENGTH_LONG)
                .setAction(R.string.snackbar_undo) {
                    lifecycleScope.launch(Dispatchers.IO) {
                        bookmarkDao.upsertItem(item)
                    }
                }
                .show()
        }
    }

    override fun onBridgeBlobChunk(grant: BridgeGrant, sessionId: String, base64Data: String) {
        lifecycleScope.launch(blobIoDispatcher) {
            blobDownloadController.appendBase64Chunk(sessionId, grant.token, base64Data)
        }
    }

    override fun onBridgeBlobFinish(grant: BridgeGrant, sessionId: String, mimeType: String) {
        lifecycleScope.launch(blobIoDispatcher) {
            blobDownloadController.finishSession(sessionId, grant, mimeType, bridgeTokenRegistry)
            withContext(Dispatchers.Main) {
                if (!isFinishing && !isDestroyed) {
                    Toast.makeText(this@ShellActivity, R.string.download_blob_done_toast, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    override fun onBridgeBlobError(grant: BridgeGrant, sessionId: String, message: String) {
        lifecycleScope.launch(blobIoDispatcher) {
            blobDownloadController.abortSession(sessionId, grant, bridgeTokenRegistry)
            withContext(Dispatchers.Main) {
                if (!isFinishing && !isDestroyed) {
                    Toast.makeText(
                        this@ShellActivity,
                        getString(R.string.download_blob_failed_toast, message),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    override fun onBridgeAdMarkingAddRule(grant: BridgeGrant, domain: String, selector: String) {
        bridgeTokenRegistry.revokeToken(grant.token)
        val cleanDomain = domain.trim().lowercase()
        val rule = if (cleanDomain.isNotEmpty()) "$cleanDomain##$selector" else "##$selector"
        lifecycleScope.launch {
            adBlockManager.addCustomRule(rule, label = selector.take(40))
            withContext(Dispatchers.Main) {
                exitInteractiveAdMarking(runJsCleanup = false)
                Toast.makeText(this@ShellActivity, R.string.adblock_rule_saved_toast, Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onBridgeAdMarkingState(
        grant: BridgeGrant,
        selector: String,
        matchCount: Int,
        canExpand: Boolean,
        canShrink: Boolean,
        previewing: Boolean
    ) {
        runOnUiThread {
            if (!isAdMarkModeOpen || grant.token != activeAdMarkToken) return@runOnUiThread
            adMarkPreviewing = previewing
            adMarkHasSelector = selector.isNotEmpty()
            binding.adMarkSelectorText.text = when {
                selector.isEmpty() -> getString(R.string.admark_prompt_hint)
                matchCount > 0 -> getString(R.string.admark_selector_matches, selector, matchCount)
                else -> selector
            }
            setAdMarkActionEnabled(binding.adMarkExpandButton, canExpand)
            setAdMarkActionEnabled(binding.adMarkShrinkButton, canShrink)
            setAdMarkActionEnabled(binding.adMarkPreviewButton, adMarkHasSelector)
            setAdMarkActionEnabled(binding.adMarkSaveButton, adMarkHasSelector)

            val primaryColor = if (isIncognitoChromeActive) {
                ContextCompat.getColor(this, R.color.hoshimi_incognito_link)
            } else {
                ThemeAttrColors.primary(this)
            }
            val fgColor = ContextCompat.getColor(
                this,
                if (isIncognitoChromeActive) R.color.hoshimi_incognito_fg else R.color.md_theme_onSurface
            )
            binding.adMarkPreviewButton.setTextColor(if (previewing) primaryColor else fgColor)
            binding.adMarkPreviewButton.setTypeface(null, if (previewing) Typeface.BOLD else Typeface.NORMAL)
            binding.adMarkSaveButton.setTextColor(if (adMarkHasSelector) primaryColor else fgColor)
        }
    }
    // endregion

    private fun setupAdMarkBar() {
        binding.adMarkMoveButton.setOnClickListener {
            adMarkBarAtTop = !adMarkBarAtTop
            val lp = binding.adMarkBar.layoutParams as FrameLayout.LayoutParams
            lp.gravity = if (adMarkBarAtTop) Gravity.TOP else Gravity.BOTTOM
            binding.adMarkBar.layoutParams = lp
            binding.adMarkMoveButton.setImageResource(
                if (adMarkBarAtTop) R.drawable.ic_sym_keyboard_arrow_down else R.drawable.ic_sym_keyboard_arrow_up
            )
        }
        binding.adMarkExpandButton.setOnClickListener {
            sendAdMarkCommand("expand")
        }
        binding.adMarkShrinkButton.setOnClickListener {
            sendAdMarkCommand("shrink")
        }
        binding.adMarkPreviewButton.setOnClickListener {
            sendAdMarkCommand("togglePreview")
        }
        binding.adMarkSaveButton.setOnClickListener {
            sendAdMarkCommand("confirmAndHide")
        }
        binding.adMarkCancelButton.setOnClickListener {
            exitInteractiveAdMarking()
        }
    }

    private fun setAdMarkActionEnabled(view: View, enabled: Boolean) {
        view.isEnabled = enabled
        view.isClickable = enabled
        view.alpha = if (enabled) 1.0f else 0.38f
    }

    private fun sendAdMarkCommand(command: String) {
        val targetView = activeAdMarkTabId?.let { tabManager.findWebViewByTabId(it) }
            ?: tabManager.activeWebView()
            ?: return
        targetView.evaluateJavascript(adBlockManager.buildAdMarkingCommandScript(command), null)
    }

    private fun startInteractiveAdMarking() {
        if (isAdMarkModeOpen) {
            exitInteractiveAdMarking()
            return
        }
        closeFindBar()
        hidePageInfoPanel()
        hideOmniboxOverlay()
        hideMenuOverlay()
        hideTabSwitcher()
        binding.sessionRecoveryBanner.visibility = View.GONE
        binding.adMarkBar.bringToFront()

        val webView = tabManager.activeWebView() ?: return
        val tabId = tabManager.activeTab()?.id ?: return
        val url = currentPageUrl()
        if (InternalPageRoutes.isInternalUrl(url) ||
            (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true))
        ) {
            Toast.makeText(this, R.string.adblock_mark_unavailable_toast, Toast.LENGTH_SHORT).show()
            return
        }
        val origin = TabManager.extractOrigin(url)
        val grant = bridgeTokenRegistry.issueToken(
            tabId = tabId,
            origin = origin,
            grantMask = BridgePermissions.AD_MARKING
        )
        val script = adBlockManager.buildAdMarkingScript(grant.token)
        if (script.isNotEmpty()) {
            isAdMarkModeOpen = true
            activeAdMarkToken = grant.token
            activeAdMarkTabId = tabId
            adMarkPreviewing = false
            adMarkHasSelector = false
            adMarkBarAtTop = false
            val lp = binding.adMarkBar.layoutParams as FrameLayout.LayoutParams
            lp.gravity = Gravity.BOTTOM
            binding.adMarkBar.layoutParams = lp
            binding.adMarkMoveButton.setImageResource(R.drawable.ic_sym_keyboard_arrow_up)
            binding.adMarkSelectorText.setText(R.string.admark_prompt_hint)
            setAdMarkActionEnabled(binding.adMarkExpandButton, false)
            setAdMarkActionEnabled(binding.adMarkShrinkButton, false)
            setAdMarkActionEnabled(binding.adMarkPreviewButton, false)
            setAdMarkActionEnabled(binding.adMarkSaveButton, false)
            binding.adMarkPreviewButton.setTypeface(null, Typeface.NORMAL)
            binding.adMarkBar.visibility = View.VISIBLE
            webView.evaluateJavascript(script, null)
        } else {
            bridgeTokenRegistry.revokeToken(grant.token)
        }
    }

    private fun exitInteractiveAdMarking(runJsCleanup: Boolean = true) {
        if (!isAdMarkModeOpen && binding.adMarkBar.visibility != View.VISIBLE) return
        val targetView = activeAdMarkTabId?.let { tabManager.findWebViewByTabId(it) }
            ?: tabManager.activeWebView()
        if (runJsCleanup && targetView != null) {
            targetView.evaluateJavascript(adBlockManager.buildAdMarkingCommandScript("cleanup"), null)
        }
        activeAdMarkToken?.let { bridgeTokenRegistry.revokeToken(it) }
        activeAdMarkToken = null
        activeAdMarkTabId = null
        isAdMarkModeOpen = false
        adMarkPreviewing = false
        adMarkHasSelector = false
        binding.adMarkBar.visibility = View.GONE
    }

    private fun injectCosmeticAdBlockIfEnabled(view: HoshimiWebView, url: String) {
        if (InternalPageRoutes.isInternalUrl(url)) return
        val effective = siteConfigRepository.resolveForUrl(url, globalSettings)
        val script = if (effective.adBlock) {
            adBlockManager.buildCosmeticInjectionScript(effective.domain, url)
        } else {
            // Remove previously injected cosmetic style if ad-blocking was disabled for this site.
            adBlockManager.buildCosmeticInjectionScript(null, null)
        }
        view.evaluateJavascript(script, null)
    }

    // region HoshimiGmBridgeListener (UserScript GM_* async operations)
    @SuppressLint("RequiresFeature")
    override fun onGmXmlHttpRequest(grant: BridgeGrant, request: GmXhrRequest) {
        val targetView = tabManager.findWebViewByTabId(grant.tabId)
        val cookieHeader: String? = if (!request.anonymous &&
            request.headers.keys.none { it.equals("Cookie", ignoreCase = true) } &&
            (request.url.startsWith("http://", ignoreCase = true) || request.url.startsWith("https://", ignoreCase = true))
        ) {
            runCatching {
                val cm = if (targetView != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                    WebViewCompat.getProfile(targetView).cookieManager
                } else if (tabManager.isTabIncognito(grant.tabId)) {
                    tabManager.getIncognitoCookieManager()
                } else {
                    CookieManager.getInstance()
                }
                cm?.getCookie(request.url)?.takeIf { it.isNotBlank() }
            }.getOrNull()
        } else {
            null
        }
        val defaultUa = targetView?.settings?.userAgentString?.takeIf { it.isNotBlank() }

        lifecycleScope.launch(Dispatchers.IO) {
            val timeoutMs = request.timeoutMs.coerceIn(1_000L, 120_000L)
            val client = okHttpClient.newBuilder()
                .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .build()

            val callKey = "${grant.token}:${request.requestId}"
            var call: okhttp3.Call? = null
            try {
                if (!request.url.startsWith("http://", ignoreCase = true) &&
                    !request.url.startsWith("https://", ignoreCase = true)
                ) {
                    throw IllegalArgumentException("Unsupported GM_xmlhttpRequest URL scheme")
                }
                val reqBuilder = Request.Builder().url(request.url)
                var hasUa = false
                request.headers.forEach { (k, v) ->
                    if (k.isNotBlank() && v.isNotBlank()) {
                        if (k.equals("User-Agent", ignoreCase = true)) hasUa = true
                        reqBuilder.header(k, v)
                    }
                }
                if (!cookieHeader.isNullOrBlank()) {
                    reqBuilder.header("Cookie", cookieHeader)
                }
                if (!hasUa && !defaultUa.isNullOrBlank()) {
                    reqBuilder.header("User-Agent", defaultUa)
                }
                val method = request.method.uppercase()
                val body = if (method in setOf("POST", "PUT", "PATCH", "DELETE") && request.data != null) {
                    val contentType = request.headers.entries
                        .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
                        ?.value?.toMediaTypeOrNull()
                    request.data.toRequestBody(contentType)
                } else if (method in setOf("POST", "PUT", "PATCH")) {
                    ByteArray(0).toRequestBody(null)
                } else {
                    null
                }
                reqBuilder.method(method, body)
                call = client.newCall(reqBuilder.build())
                activeGmXhrCalls[callKey] = call

                call.execute().use { response ->
                    val rawOut = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    var total = 0
                    val stream = response.body.byteStream()
                    while (true) {
                        val n = stream.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_GM_XHR_BYTES) {
                            throw IllegalStateException("Response exceeds 16 MB limit")
                        }
                        rawOut.write(buf, 0, n)
                    }
                    val rawBytes = rawOut.toByteArray()
                    val detectedMime = request.overrideMimeType
                        ?: response.header("Content-Type")?.substringBefore(';')?.trim()
                        ?: "text/plain"
                    val headersStr = buildString {
                        for (i in 0 until response.headers.size) {
                            append(response.headers.name(i)).append(": ").append(response.headers.value(i)).append("\r\n")
                        }
                    }
                    val isBinary = request.responseType == "arraybuffer" || request.responseType == "blob"
                    val respObj = JSONObject().apply {
                        put("status", response.code)
                        put("statusText", response.message)
                        put("finalUrl", response.request.url.toString())
                        put("readyState", 4)
                        put("responseHeaders", headersStr)
                        put("responseMimeType", detectedMime)
                        if (isBinary) {
                            put(
                                "responseBase64",
                                android.util.Base64.encodeToString(rawBytes, android.util.Base64.NO_WRAP)
                            )
                            put("responseText", "")
                        } else {
                            val charset = runCatching {
                                response.body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
                            }.getOrDefault(Charsets.UTF_8)
                            val responseText = String(rawBytes, charset)
                            put("responseText", responseText)
                            put("response", responseText)
                        }
                    }
                    val envelope = JSONObject().apply {
                        put("event", "load")
                        put("response", respObj)
                    }.toString()
                    runOnUiThread {
                        tabManager.deliverGmCallback(grant, "xhr", request.requestId, envelope)
                    }
                }
            } catch (t: Throwable) {
                val eventName = if (t is java.io.InterruptedIOException) "timeout" else "error"
                val envelope = JSONObject().apply {
                    put("event", eventName)
                    put(
                        "response",
                        JSONObject().apply {
                            put("status", 0)
                            put("statusText", t.message ?: t.javaClass.simpleName)
                            put("readyState", 4)
                        }
                    )
                }.toString()
                runOnUiThread {
                    tabManager.deliverGmCallback(grant, "xhr", request.requestId, envelope)
                }
            } finally {
                activeGmXhrCalls.remove(callKey)
            }
        }
    }

    override fun onGmXmlHttpRequestAbort(grant: BridgeGrant, requestId: String) {
        activeGmXhrCalls.remove("${grant.token}:$requestId")?.cancel()
    }

    override fun onGmDownload(
        grant: BridgeGrant,
        url: String,
        fileName: String,
        headers: Map<String, String>
    ) {
        lifecycleScope.launch {
            val resolvedName = fileName.ifBlank { ChunkPlanner.resolveFileName(url, null, null) }
            downloadCoordinator.enqueue(url = url, suggestedName = resolvedName, headers = headers)
            Toast.makeText(
                this@ShellActivity,
                getString(R.string.download_enqueued_toast, resolvedName),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    override fun onGmOpenInTab(grant: BridgeGrant, url: String, active: Boolean) {
        runOnUiThread {
            val resolved = NavigationInputResolver.resolveUserInput(url, globalSettings.defaultSearchEngineUrl)
            if (resolved.isNotEmpty()) {
                val isIncognito = tabManager.activeTab()?.isIncognito == true
                tabManager.openNewTab(initialUrl = resolved, isIncognito = isIncognito, activate = active)
                if (active) syncActiveTabChrome()
            }
        }
    }

    override fun onGmSetClipboard(grant: BridgeGrant, text: String) {
        runOnUiThread {
            val clipboard = getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(ClipData.newPlainText("Hoshimi UserScript", text))
            Toast.makeText(this, R.string.userscripts_clipboard_toast, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onGmNotification(grant: BridgeGrant, title: String, text: String) {
        runOnUiThread {
            val notification = NotificationCompat.Builder(this, HoshimiApplication.CHANNEL_ALERTS)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .build()
            runCatching {
                getSystemService(NotificationManager::class.java)
                    ?.notify(title.hashCode() xor text.hashCode(), notification)
            }
        }
    }

    override fun onGmRegisterMenuCommand(grant: BridgeGrant, commandId: String, caption: String) {
        val scriptId = grant.scriptId ?: return
        val scriptName = userScriptManager.findLoadedScript(scriptId)?.entity?.name ?: "UserScript"
        userScriptManager.registerMenuCommand(
            tabId = grant.tabId,
            command = RegisteredMenuCommand(
                commandId = commandId,
                scriptId = scriptId,
                scriptName = scriptName,
                caption = caption,
                dispatchKey = grant.dispatchKey,
                token = grant.token
            )
        )
    }

    override fun onGmUnregisterMenuCommand(grant: BridgeGrant, commandId: String) {
        userScriptManager.unregisterMenuCommand(grant.tabId, commandId)
    }
    // endregion

    private fun showScriptMenuCommandsDialog() {
        val tabId = tabManager.activeTab()?.id ?: return
        val commands = userScriptManager.getMenuCommandsForTab(tabId)
        if (commands.isEmpty()) return
        val labels = commands.map { "${it.caption} (${it.scriptName})" }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.userscripts_commands_dialog_title)
            .setItems(labels) { _, which ->
                tabManager.invokeGmMenuCommand(tabId, commands[which])
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun promptInstallUserScriptFromUrl(
        url: String,
        fallbackDownload: (() -> Unit)? = null
    ) {
        Toast.makeText(this, R.string.userscripts_fetching_toast, Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val parsed = userScriptManager.fetchAndParseFromUrl(url)
            if (parsed == null) {
                if (fallbackDownload != null) {
                    fallbackDownload()
                } else {
                    Toast.makeText(this@ShellActivity, R.string.userscripts_fetch_failed_toast, Toast.LENGTH_SHORT).show()
                }
                return@launch
            }
            showUserScriptInstallDialog(parsed, fallbackDownload)
        }
    }

    private fun showUserScriptInstallDialog(
        parsed: ParsedUserScript,
        fallbackDownload: (() -> Unit)?
    ) {
        val permissionsText = GmGrantFlags.describeGrants(parsed.grantMask)
            .takeIf { it.isNotEmpty() }
            ?.joinToString("\n• ", prefix = "• ")
            ?: getString(R.string.userscripts_no_special_grants)
        val matchPreview = (parsed.matches + parsed.includes).take(5).joinToString("\n• ", prefix = "• ")

        val message = buildString {
            append("名称：").append(parsed.name).append(" (v").append(parsed.version).append(")\n")
            append("注入时机：").append(ScriptRunAt.label(parsed.runAt)).append("\n")
            if (parsed.description.isNotBlank()) {
                append("简介：").append(parsed.description).append("\n")
            }
            append("\n匹配站点：\n").append(matchPreview).append("\n")
            append("\n申请权限：\n").append(permissionsText)
        }

        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.userscripts_install_confirm_title)
            .setMessage(message)
            .setPositiveButton(R.string.userscripts_install_button) { _, _ ->
                lifecycleScope.launch {
                    userScriptManager.installScript(parsed)
                    Toast.makeText(
                        this@ShellActivity,
                        getString(R.string.userscripts_installed_toast, parsed.name),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)

        if (fallbackDownload != null) {
            builder.setNeutralButton(R.string.userscripts_download_only_button) { _, _ ->
                fallbackDownload()
            }
        }
        builder.show()
    }

    @SuppressLint("RequiresFeature")
    private fun handleWebViewDownload(
        view: HoshimiWebView,
        url: String,
        userAgent: String,
        contentDisposition: String,
        mimeType: String,
        contentLength: Long
    ) {
        if (url.isBlank()) return
        val fileName = ChunkPlanner.resolveFileName(url, contentDisposition, mimeType)

        if (url.startsWith("blob:", ignoreCase = true)) {
            val tabId = tabManager.findTabIdForWebView(view) ?: return
            val origin = TabManager.extractOrigin(view.url.orEmpty())
            val grant = bridgeTokenRegistry.issueToken(
                tabId = tabId,
                origin = origin,
                grantMask = BridgePermissions.BLOB_DOWNLOAD
            )
            lifecycleScope.launch {
                runCatching {
                    val (_, script) = blobDownloadController.startSession(
                        token = grant.token,
                        blobUrl = url,
                        fileName = fileName,
                        mimeType = mimeType,
                        tabId = tabId
                    )
                    Toast.makeText(
                        this@ShellActivity,
                        getString(R.string.download_blob_started_toast, fileName),
                        Toast.LENGTH_SHORT
                    ).show()
                    view.evaluateJavascript(script, null)
                }.onFailure { err ->
                    bridgeTokenRegistry.revokeToken(grant.token)
                    Toast.makeText(
                        this@ShellActivity,
                        getString(R.string.download_blob_failed_toast, err.message ?: "error"),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            return
        }

        val headers = LinkedHashMap<String, String>()
        if (userAgent.isNotBlank()) headers["User-Agent"] = userAgent
        val isTabIncognito = tabManager.findTabIdForWebView(view)?.let { tabManager.isTabIncognito(it) } == true
        if (!isTabIncognito) {
            view.url?.takeIf { it.startsWith("http", ignoreCase = true) }?.let { headers["Referer"] = it }
            runCatching {
                val cm = if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                    WebViewCompat.getProfile(view).cookieManager
                } else {
                    CookieManager.getInstance()
                }
                cm.getCookie(url)?.takeIf { it.isNotBlank() }?.let { headers["Cookie"] = it }
            }
        }

        if (UserScriptHeaderParser.isUserScriptUrl(url)) {
            promptInstallUserScriptFromUrl(url) {
                showDownloadChoiceDialog(
                    url = url,
                    fileName = fileName,
                    mimeType = mimeType,
                    contentLength = contentLength,
                    headers = headers
                )
            }
            return
        }

        showDownloadChoiceDialog(
            url = url,
            fileName = fileName,
            mimeType = mimeType,
            contentLength = contentLength,
            headers = headers
        )
    }

    private fun showDownloadChoiceDialog(
        url: String,
        fileName: String,
        mimeType: String,
        contentLength: Long,
        headers: Map<String, String>
    ) {
        if (isFinishing || isDestroyed) return
        val externalApps = externalDownloaderDispatcher.discoverInstalled()
        val downloaderLabels = mutableListOf(getString(R.string.download_dialog_builtin))
        externalApps.forEach { app ->
            downloaderLabels += app.displayName
        }
        var selectedDownloaderIdx = 0

        val dialogBinding = DialogDownloadConfirmBinding.inflate(layoutInflater)
        dialogBinding.downloadFileNameInput.setText(fileName)
        val dotIdx = fileName.lastIndexOf('.')
        if (dotIdx > 0) {
            dialogBinding.downloadFileNameInput.setSelection(0, dotIdx)
        } else {
            dialogBinding.downloadFileNameInput.setSelection(fileName.length)
        }

        val sizeLabel = if (contentLength > 0L) {
            Formatter.formatShortFileSize(this, contentLength)
        } else {
            getString(R.string.download_field_size_unknown)
        }
        dialogBinding.downloadFileSizeText.text = getString(R.string.download_field_size, sizeLabel)
        dialogBinding.downloadUrlText.text = url
        dialogBinding.downloadCopyUrlButton.setOnClickListener {
            val cm = getSystemService(ClipboardManager::class.java)
            cm?.setPrimaryClip(ClipData.newPlainText("Download URL", url))
            Toast.makeText(this, R.string.download_link_copied_toast, Toast.LENGTH_SHORT).show()
        }

        dialogBinding.downloadDownloaderValue.text = downloaderLabels[0]
        val hasExternal = externalApps.isNotEmpty()
        dialogBinding.downloadDownloaderRow.isClickable = hasExternal
        dialogBinding.downloadDownloaderRow.isFocusable = hasExternal
        dialogBinding.downloadDownloaderChevron.visibility = if (hasExternal) View.VISIBLE else View.GONE
        if (hasExternal) {
            dialogBinding.downloadDownloaderRow.setOnClickListener {
                MaterialDialogChoices.showSingleChoice(
                    context = this,
                    title = getString(R.string.download_field_downloader),
                    options = downloaderLabels,
                    selectedIndex = selectedDownloaderIdx,
                    onSelected = { idx ->
                        selectedDownloaderIdx = idx
                        dialogBinding.downloadDownloaderValue.text = downloaderLabels[idx]
                    }
                )
            }
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.download_dialog_title)
            .setView(dialogBinding.root)
            .setPositiveButton(R.string.download_action_start) { _, _ ->
                val chosenName = dialogBinding.downloadFileNameInput.text
                    ?.toString()
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: fileName
                if (selectedDownloaderIdx == 0) {
                    lifecycleScope.launch {
                        downloadCoordinator.enqueue(
                            url = url,
                            suggestedName = chosenName,
                            mimeType = mimeType.ifBlank { null },
                            headers = headers
                        )
                        Toast.makeText(
                            this@ShellActivity,
                            getString(R.string.download_enqueued_toast, chosenName),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                } else {
                    val chosenApp = externalApps[selectedDownloaderIdx - 1]
                    externalDownloaderDispatcher.dispatch(
                        activityContext = this,
                        targetPackage = chosenApp.packageName,
                        url = url,
                        fileName = chosenName,
                        mimeType = mimeType.ifBlank { null },
                        headers = headers
                    )
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showSniffedMediaDialog() {
        val tabId = tabManager.activeTab()?.id ?: return
        val items = mediaSniffer.getForTab(tabId)
        if (items.isEmpty()) return

        val labels = items.map { "[${it.extension.uppercase()}] ${it.url}" }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.download_sniffed_dialog_title)
            .setItems(labels) { _, which ->
                val selected = items[which]
                val fileName = ChunkPlanner.resolveFileName(selected.url, null, selected.mediaType)
                showDownloadChoiceDialog(
                    url = selected.url,
                    fileName = fileName,
                    mimeType = selected.mediaType,
                    contentLength = -1L,
                    headers = mapOf("Referer" to currentPageUrl()).filterValues { it.startsWith("http") }
                )
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // region HoshimiWebViewCallbacks
    override fun onMainFrameNavigationPending(view: HoshimiWebView, url: String) {
        tabManager.onMainFrameNavigationPending(view, url)
    }

    override fun onPageStarted(view: HoshimiWebView, url: String) {
        tabManager.findTabIdForWebView(view)?.let { tabId ->
            mediaSniffer.clearForTab(tabId)
            networkLogStore.clearForTab(tabId)
            adBlockManager.resetBlockedCountForTab(tabId)
            readModeController.clearTab(tabId)
            translatedTabUrls.remove(tabId)
            if (tabId == activeAdMarkTabId) {
                exitInteractiveAdMarking(runJsCleanup = false)
            }
        }
        tabManager.onPageStarted(view, url)
        if (!tabManager.isActiveWebView(view)) return
        hidePageInfoPanel()
        isPageLoading = !InternalPageRoutes.isHomeUrl(url)
        val showProgress = isPageLoading && !isInPictureInPictureMode && customFullscreenView == null
        binding.loadProgressBar.visibility = if (showProgress) View.VISIBLE else View.GONE
        renderSniffQuickButton()
        updateAddressText(url)
        updateNavButtons()
    }

    override fun onSubresourceRequested(view: HoshimiWebView, url: String) {
        val tabId = tabManager.findTabIdForWebView(view) ?: return
        val before = mediaSniffer.countForTab(tabId)
        mediaSniffer.inspectUrl(tabId, url)
        if (mediaSniffer.countForTab(tabId) > before && tabManager.isActiveWebView(view)) {
            runOnUiThread { renderSniffQuickButton() }
        }
    }

    override fun onUserScriptInstallRequested(url: String) {
        runOnUiThread {
            promptInstallUserScriptFromUrl(url)
        }
    }

    override fun onPageCommitVisible(view: HoshimiWebView, url: String) {
        tabManager.onPageCommitVisible(view, url)
        injectCosmeticAdBlockIfEnabled(view, url)
        if (!tabManager.isActiveWebView(view)) return
        updateNavButtons()
    }

    override fun onPageFinished(view: HoshimiWebView, url: String) {
        tabManager.onPageFinished(view, url)
        injectCosmeticAdBlockIfEnabled(view, url)
        if (!InternalPageRoutes.isInternalUrl(url) && !tabManager.isTabIncognito(tabManager.findTabIdForWebView(view).orEmpty())) {
            lifecycleScope.launch {
                faviconCache.fetchFallbackIfMissing(url)
            }
        }
        if (!tabManager.isActiveWebView(view)) return
        isPageLoading = false
        binding.loadProgressBar.visibility = View.GONE
        updateAddressText(url)
        updateAddressBarIcons(url)
        updateNavButtons()
        scheduleActiveThumbnailCapture(view)
        val tabId = tabManager.findTabIdForWebView(view)
        if (tabId != null && !InternalPageRoutes.isInternalUrl(url) && translatedTabUrls[tabId] != url) {
            val effective = siteConfigRepository.resolveForUrl(url, globalSettings)
            if (effective.autoTranslate) {
                runProgressiveTranslation(
                    wv = view,
                    tabId = tabId,
                    url = url,
                    targetLangId = globalSettings.translateTargetLang,
                    provider = globalSettings.translateProvider,
                    displayMode = globalSettings.translateDisplayMode,
                    silent = true
                )
            }
        }
    }

    override fun onPageError(
        view: HoshimiWebView,
        url: String,
        errorCode: Int,
        description: String
    ) {
        if (!tabManager.isActiveWebView(view)) return
        isPageLoading = false
        binding.loadProgressBar.visibility = View.GONE
        updateNavButtons()

        if (errorCode != WebViewClient.ERROR_UNKNOWN &&
            url.isNotBlank() &&
            !InternalPageRoutes.isInternalUrl(url) &&
            !url.startsWith("chrome://", ignoreCase = true)
        ) {
            tabManager.loadErrorInActiveTab(url, errorCode, description)
        }
    }

    override fun onExternalSchemeRequested(uri: Uri): Boolean {
        val raw = uri.toString()
        val intent = if (raw.startsWith("intent://", ignoreCase = true)) {
            runCatching {
                Intent.parseUri(raw, Intent.URI_INTENT_SCHEME).apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    component = null
                    selector = null
                }
            }.getOrNull() ?: return true
        } else {
            Intent(Intent.ACTION_VIEW, uri).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
            }
        }
        return runCatching {
            startActivity(intent)
            true
        }.getOrDefault(true)
    }

    override fun onRenderProcessGone(
        view: HoshimiWebView,
        didCrash: Boolean,
        rendererPriorityAtExit: Int
    ) {
        val wasActive = tabManager.isActiveWebView(view)
        if (wasActive) {
            isPageLoading = false
            binding.loadProgressBar.visibility = View.GONE
            exitFullscreenIfActive()
        }

        val result = tabManager.recoverFromRenderProcessGone(
            crashedView = view,
            didCrash = didCrash,
            rendererPriorityAtExit = rendererPriorityAtExit
        )
        if (!wasActive) return

        lastCrashedUrl = result.failedUrl
        when (result.action) {
            RenderRecoveryAction.AUTO_RELOAD -> {
                hideCrashBanner()
                Toast.makeText(this, R.string.renderer_restarted_toast, Toast.LENGTH_SHORT).show()
            }

            RenderRecoveryAction.SHOW_CRASH_PLACEHOLDER -> {
                binding.crashBannerText.text = buildString {
                    append(getString(R.string.renderer_crash_banner_title))
                    if (result.failedUrl.isNotBlank()) {
                        append(": ")
                        append(result.failedUrl)
                    }
                }
                binding.crashBanner.visibility = View.VISIBLE
            }
        }
        updateNavButtons()
    }
    // endregion

    // region HoshimiChromeCallbacks
    override fun onProgressChanged(view: HoshimiWebView, progress: Int) {
        if (!tabManager.isActiveWebView(view)) return
        binding.loadProgressBar.setProgressCompat(progress, !MotionTokens.isReducedMotionEnabled(this))
        if (progress >= 100) {
            isPageLoading = false
            binding.loadProgressBar.visibility = View.GONE
            updateAddressBarIcons(currentPageUrl())
            updateNavButtons()
        } else if (isPageLoading &&
            !isInPictureInPictureMode &&
            customFullscreenView == null &&
            !InternalPageRoutes.isHomeUrl(currentPageUrl())
        ) {
            binding.loadProgressBar.visibility = View.VISIBLE
        }
    }

    override fun onReceivedTitle(view: HoshimiWebView, title: String) {
        tabManager.onReceivedTitle(view, title)
        if (tabManager.isActiveWebView(view) && !binding.addressInput.hasFocus()) {
            updateAddressText(currentPageUrl())
        }
    }

    override fun onReceivedIcon(view: HoshimiWebView, icon: Bitmap) {
        val url = view.url ?: return
        if (InternalPageRoutes.isInternalUrl(url)) return
        if (tabManager.isTabIncognito(tabManager.findTabIdForWebView(view).orEmpty())) return
        lifecycleScope.launch {
            faviconCache.putBitmap(url, icon)
        }
    }

    override fun onCreateNewWindow(url: String, isIncognito: Boolean) {
        val activeIncognito = tabManager.activeTab()?.isIncognito == true
        tabManager.openNewTab(url, isIncognito = isIncognito || activeIncognito, activate = true)
        syncActiveTabChrome()
    }

    override fun onEnterFullscreen(view: View, callback: WebChromeClient.CustomViewCallback) {
        if (customFullscreenView != null) {
            callback.onCustomViewHidden()
            return
        }
        customFullscreenView = view
        customViewCallback = callback
        hidePageInfoPanel()
        hideMenuOverlay()
        hideTabSwitcher()
        exitInteractiveAdMarking()
        closeFindBar()
        clearAddressBarFocus()

        val initialTitle = tabManager.activeWebView()?.title?.trim()
            ?.takeIf { it.isNotEmpty() } ?: currentExternalDomain().orEmpty()
        val overlay = FullscreenVideoOverlayView(
            activity = this,
            webViewProvider = { tabManager.activeWebView() },
            supportsPip = supportsPictureInPicture(),
            initialTitle = initialTitle,
            initialGestureMask = globalSettings.videoGestureMask,
            initialOrientationMode = globalSettings.videoFullscreenOrientation,
            onExitRequested = { exitFullscreenIfActive() },
            onPipRequested = {
                if (supportsPictureInPicture()) {
                    runCatching {
                        enterPictureInPictureMode(PictureInPictureParams.Builder().build())
                    }
                }
            },
            onGestureMaskChanged = { mask ->
                lifecycleScope.launch(Dispatchers.IO) {
                    preferences.setVideoGestureMask(mask)
                }
            },
            onOrientationModeChanged = { mode ->
                lifecycleScope.launch(Dispatchers.IO) {
                    preferences.setVideoFullscreenOrientation(mode)
                }
            }
        )
        customFullscreenOverlay = overlay
        binding.fullscreenContainer.removeAllViews()
        binding.fullscreenContainer.addView(
            overlay,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        overlay.attachCustomView(view)
        binding.fullscreenContainer.postDelayed({ overlay.refreshVideoInfoAndOrientation() }, 450L)
        binding.fullscreenContainer.visibility = View.VISIBLE
        binding.browserContent.visibility = View.GONE

        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        insetsController.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insetsController.hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun onExitFullscreen() {
        exitFullscreenIfActive()
    }
    // endregion

    private fun applyConfiguredScreenOrientation(mode: Int) {
        val targetOrientation = when (mode) {
            BrowserSettingsSnapshot.ORIENTATION_PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            BrowserSettingsSnapshot.ORIENTATION_LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        if (requestedOrientation != targetOrientation) {
            requestedOrientation = targetOrientation
        }
    }

    private fun exitFullscreenIfActive() {
        val activeView = customFullscreenView ?: return
        customFullscreenOverlay?.let { overlay ->
            overlay.release()
            overlay.removeView(activeView)
        }
        binding.fullscreenContainer.removeAllViews()
        binding.fullscreenContainer.visibility = View.GONE
        binding.browserContent.visibility = View.VISIBLE
        customFullscreenOverlay = null
        customFullscreenView = null
        val cb = customViewCallback
        customViewCallback = null
        runCatching { cb?.onCustomViewHidden() }

        updateTopBarMode(currentPageUrl())
        applyConfiguredScreenOrientation(globalSettings.screenOrientationMode)
        applyBrowserFullscreenState()
    }

    private fun scheduleActiveThumbnailCapture(view: HoshimiWebView) {
        val bgColor = ContextCompat.getColor(
            this,
            if (isIncognitoChromeActive) R.color.hoshimi_incognito_bg else R.color.md_theme_surface
        )
        val captureIfActive = {
            if (!isDestroyed && !isFinishing && tabManager.isActiveWebView(view) && !view.isDestroyedSafely) {
                tabManager.captureActiveTabThumbnail(bgColor)
            }
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.VISUAL_STATE_CALLBACK)) {
            WebViewCompat.postVisualStateCallback(
                view,
                System.nanoTime(),
                object : WebViewCompat.VisualStateCallback {
                    override fun onComplete(requestId: Long) {
                        view.post { captureIfActive() }
                    }
                }
            )
        }
        view.postDelayed({ captureIfActive() }, 180L)
    }

    companion object {
        private const val STATE_ACTIVE_URL = "state_active_url"
        private const val STATE_ACTIVE_TAB_ID = "state_active_tab_id"
        private const val STATE_ACTIVE_INCOGNITO = "state_active_incognito"
        private const val STATE_BROWSER_FULLSCREEN = "state_browser_fullscreen"
        private const val MAX_GM_XHR_BYTES = 16 * 1024 * 1024
    }
}
