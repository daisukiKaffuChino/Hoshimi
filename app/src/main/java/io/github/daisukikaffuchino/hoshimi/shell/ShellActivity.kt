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
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.format.Formatter
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.HttpAuthHandler
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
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
import io.github.daisukikaffuchino.hoshimi.ui.applySystemBarInsets
import io.github.daisukikaffuchino.hoshimi.ui.enableEdgeToEdgeAndSyncBars
import io.github.daisukikaffuchino.hoshimi.ui.isNightModeActive
import io.github.daisukikaffuchino.hoshimi.ui.syncEdgeToEdgeSystemBars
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
import io.github.daisukikaffuchino.hoshimi.adblock.AdBlockManager
import io.github.daisukikaffuchino.hoshimi.ai.AiAssistantActivity
import io.github.daisukikaffuchino.hoshimi.bridge.BookmarkSnapshotItem
import io.github.daisukikaffuchino.hoshimi.bridge.BridgeBootstrapScript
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
import io.github.daisukikaffuchino.hoshimi.download.DownloadFilenameHintCache
import io.github.daisukikaffuchino.hoshimi.download.DownloadsActivity
import io.github.daisukikaffuchino.hoshimi.download.ExternalDownloaderDispatcher
import io.github.daisukikaffuchino.hoshimi.download.MediaSniffer
import io.github.daisukikaffuchino.hoshimi.events.BrowserEventBus
import io.github.daisukikaffuchino.hoshimi.events.BrowserTransientEvent
import io.github.daisukikaffuchino.hoshimi.gesture.BottomBarSwipeGesture
import io.github.daisukikaffuchino.hoshimi.internal.InternalAssetHandler
import io.github.daisukikaffuchino.hoshimi.internal.InternalPageRoutes
import io.github.daisukikaffuchino.hoshimi.onboarding.OnboardingStore
import io.github.daisukikaffuchino.hoshimi.onboarding.WelcomeActivity
import io.github.daisukikaffuchino.hoshimi.library.BookmarkUrlNormalizer
import io.github.daisukikaffuchino.hoshimi.library.LibraryActivity
import io.github.daisukikaffuchino.hoshimi.network.NetworkLogStore
import io.github.daisukikaffuchino.hoshimi.network.ProxyConfig
import io.github.daisukikaffuchino.hoshimi.network.ProxyManager
import io.github.daisukikaffuchino.hoshimi.settings.AppNightModeHelper
import io.github.daisukikaffuchino.hoshimi.pass.PasswordVaultRepository
import io.github.daisukikaffuchino.hoshimi.read.ReadAloudService
import io.github.daisukikaffuchino.hoshimi.read.ReadAloudUiState
import io.github.daisukikaffuchino.hoshimi.read.ReadModeController
import io.github.daisukikaffuchino.hoshimi.routing.NavigationInputResolver
import io.github.daisukikaffuchino.hoshimi.routing.SearchShortcutResolver
import io.github.daisukikaffuchino.hoshimi.routing.ShellIntents
import io.github.daisukikaffuchino.hoshimi.routing.isHttpOrHttpsUrl
import io.github.daisukikaffuchino.hoshimi.routing.UrlHighlightFormatter
import io.github.daisukikaffuchino.hoshimi.scanner.QrCodeGenerator
import io.github.daisukikaffuchino.hoshimi.scanner.ScannerActivity
import io.github.daisukikaffuchino.hoshimi.search.OmniboxSuggestion
import io.github.daisukikaffuchino.hoshimi.search.OmniboxSuggestionAdapter
import io.github.daisukikaffuchino.hoshimi.search.OmniboxSuggestionKind
import io.github.daisukikaffuchino.hoshimi.search.SearchHistoryStore
import io.github.daisukikaffuchino.hoshimi.search.SearchSuggestionParser
import io.github.daisukikaffuchino.hoshimi.search.SearchSuggestionService
import io.github.daisukikaffuchino.hoshimi.settings.BrowserDataCleaner
import io.github.daisukikaffuchino.hoshimi.settings.SettingsActivity
import io.github.daisukikaffuchino.hoshimi.shortcut.WebShortcutHelper
import io.github.daisukikaffuchino.hoshimi.site.SiteConfigRepository
import io.github.daisukikaffuchino.hoshimi.site.SiteSettingsResolver
import io.github.daisukikaffuchino.hoshimi.databinding.DialogDownloadConfirmBinding
import io.github.daisukikaffuchino.hoshimi.tabs.IncognitoSessionTransfer
import io.github.daisukikaffuchino.hoshimi.tabs.SystemBackTabAction
import io.github.daisukikaffuchino.hoshimi.tabs.TabBackNavigationPolicy
import io.github.daisukikaffuchino.hoshimi.tabs.TabListAdapter
import io.github.daisukikaffuchino.hoshimi.tabs.TabManager
import io.github.daisukikaffuchino.hoshimi.tabs.TabManagerUiState
import io.github.daisukikaffuchino.hoshimi.tabs.TabRowItem
import io.github.daisukikaffuchino.hoshimi.tabs.TabStateStorage
import io.github.daisukikaffuchino.hoshimi.tabs.ToolbarBackAction
import io.github.daisukikaffuchino.hoshimi.tools.ImageSearchEngine
import io.github.daisukikaffuchino.hoshimi.tools.PageToolsController
import io.github.daisukikaffuchino.hoshimi.tools.WebImageToolsHelper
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
import io.github.daisukikaffuchino.hoshimi.webview.SslErrorSessionStore
import io.github.daisukikaffuchino.hoshimi.webview.WebPageErrorPolicy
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
    FloatingPromptHost {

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
    lateinit var searchHistoryStore: SearchHistoryStore

    @Inject
    lateinit var webImageToolsHelper: WebImageToolsHelper

    @Inject
    lateinit var siteConfigRepository: SiteConfigRepository

    @Inject
    lateinit var proxyManager: ProxyManager

    @Inject
    lateinit var eventBus: BrowserEventBus

    @Inject
    lateinit var downloadCoordinator: DownloadCoordinator

    @Inject
    lateinit var downloadFilenameHintCache: DownloadFilenameHintCache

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

    @Inject
    lateinit var sslErrorSessionStore: SslErrorSessionStore

    private lateinit var binding: ActivityShellBinding
    private lateinit var tabManager: TabManager
    private lateinit var tabListAdapter: TabListAdapter
    private lateinit var gmBridgeHandler: ShellGmBridgeHandler
    private lateinit var adMarkingController: ShellAdMarkingController
    private lateinit var omniboxController: ShellOmniboxController
    private lateinit var dialogsCoordinator: ShellDialogsCoordinator
    private lateinit var webPromptBar: ShellWebPromptBar
    private lateinit var webPromptCoordinator: ShellWebPromptCoordinator

    private var pendingFilePathCallback: ValueCallback<Array<Uri>>? = null
    private var pendingRuntimePermissionCallback: ((Map<String, Boolean>) -> Unit)? = null

    private val bridgeTokenRegistry = BridgeTokenRegistry()
    private val gmTokenRegistry = BridgeTokenRegistry()
    private val bridgeMemoryStore = BridgeMemoryStore(
        BridgeMemorySnapshot(appVersion = BuildConfig.VERSION_NAME)
    )
    private var activeSuggestJob: Job? = null
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val blobIoDispatcher = Dispatchers.IO.limitedParallelism(1)
    private var pendingCrashRecoveryTabs: List<TabEntity> = emptyList()

    private var globalSettings: BrowserSettingsSnapshot = BrowserSettingsSnapshot()
    private var hasCollectedInitialSettings: Boolean = false
    private var appliedProxySpec: String? = null
    private var isPageLoading: Boolean = false
    private var isImeVisible: Boolean = false
    private var isIncognitoChromeActive: Boolean = false
    private var lastCrashedUrl: String = ""

    private var customFullscreenView: View? = null
    private var customFullscreenOverlay: FullscreenVideoOverlayView? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var isFindBarOpen: Boolean = false
    private var isMenuOpen: Boolean = false
    private var isToolboxPageOpen: Boolean = false
    private var isBrowserFullscreen: Boolean = false
    private var isTabSwitcherOpen: Boolean = false
    private var isIncognitoMultiProfileSupported: Boolean = true
    private var appliedThemeColorId: String = ""
    private var lastRenderedActiveTabId: String? = null
    private var externalIntentTabId: String? = null
    private var lastBackExitPromptAtMs: Long = 0L
    private var exitPromptToast: Toast? = null
    private var isExitingApp: Boolean = false
    private var lastPagePrintTriggerAtMs: Long = 0L

    private val saveMhtSafLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("multipart/related")
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        val wv = tabManager.activeWebView() ?: return@registerForActivityResult
        lifecycleScope.launch {
            val ok = pageToolsController.saveOfflineMhtToUri(this@ShellActivity, wv, uri)
            Toast.makeText(
                this@ShellActivity,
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
        lifecycleScope.launch {
            val ok = pageToolsController.saveWebViewAsPdfToUri(this@ShellActivity, wv, uri)
            Toast.makeText(
                this@ShellActivity,
                if (ok) R.string.pdf_saved_toast else R.string.pdf_failed_toast,
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = pendingFilePathCallback
        pendingFilePathCallback = null
        callback?.onReceiveValue(
            io.github.daisukikaffuchino.hoshimi.webview.WebFileChooserHelper.extractResultUris(
                result.resultCode,
                result.data
            )
        )
    }

    private val runtimePermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val callback = pendingRuntimePermissionCallback
        pendingRuntimePermissionCallback = null
        callback?.invoke(results)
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
        if (!OnboardingStore.isCompleted(this)) {
            startActivity(WelcomeActivity.createIntent(this, forwardIntent = intent))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
                finish()
            } else {
                finish()
                @Suppress("DEPRECATION")
                overridePendingTransition(0, 0)
            }
            return
        }
        appliedThemeColorId = NipponThemeColors.getCachedId(this)
        isBrowserFullscreen = savedInstanceState?.getBoolean(STATE_BROWSER_FULLSCREEN, false) ?: false
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityShellBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyBrowserFullscreenState()

        gmBridgeHandler = ShellGmBridgeHandler(
            activity = this,
            okHttpClient = okHttpClient,
            userScriptManager = userScriptManager,
            downloadCoordinator = downloadCoordinator,
            tabManagerProvider = { tabManager },
            globalSettingsProvider = { globalSettings },
            onSyncActiveTabChrome = ::syncActiveTabChrome
        )
        adMarkingController = ShellAdMarkingController(
            activity = this,
            binding = binding,
            adBlockManager = adBlockManager,
            bridgeTokenRegistry = bridgeTokenRegistry,
            siteConfigRepository = siteConfigRepository,
            tabManagerProvider = { tabManager },
            globalSettingsProvider = { globalSettings },
            currentPageUrlProvider = ::currentPageUrl,
            isIncognitoChromeActiveProvider = { isIncognitoChromeActive },
            dismissConflictingOverlays = {
                closeFindBar()
                omniboxController.hidePageInfoPanel()
                omniboxController.hideOmniboxOverlay()
                hideMenuOverlay()
                hideTabSwitcher()
            }
        )
        omniboxController = ShellOmniboxController(
            activity = this,
            binding = binding,
            bookmarkDao = bookmarkDao,
            historyDao = historyDao,
            searchSuggestionService = searchSuggestionService,
            searchHistoryStore = searchHistoryStore,
            webImageToolsHelper = webImageToolsHelper,
            readModeController = readModeController,
            userScriptManager = userScriptManager,
            tabManagerProvider = { tabManager },
            globalSettingsProvider = { globalSettings },
            currentPageUrlProvider = ::currentPageUrl,
            currentExternalDomainProvider = ::currentExternalDomain,
            isPageLoadingProvider = { isPageLoading },
            isIncognitoChromeActiveProvider = { isIncognitoChromeActive },
            isFindBarOpenProvider = { isFindBarOpen },
            isFullscreenOrPipProvider = { customFullscreenView != null || isInPictureInPictureMode },
            onNavigateTo = ::navigateTo,
            onSyncActiveTabChrome = ::syncActiveTabChrome,
            onToggleReadMode = ::toggleReadMode
        )
        webPromptBar = ShellWebPromptBar(
            activity = this,
            banner = binding.webPromptBanner,
            iconView = binding.webPromptIcon,
            messageView = binding.webPromptText,
            actionButton = binding.webPromptActionButton
        )
        dialogsCoordinator = ShellDialogsCoordinator(
            activity = this,
            preferences = preferences,
            eventBus = eventBus,
            siteConfigRepository = siteConfigRepository,
            adBlockManager = adBlockManager,
            downloadCoordinator = downloadCoordinator,
            externalDownloaderDispatcher = externalDownloaderDispatcher,
            mediaSniffer = mediaSniffer,
            pageToolsController = pageToolsController,
            webPageTranslator = webPageTranslator,
            webImageToolsHelper = webImageToolsHelper,
            passwordVaultRepository = passwordVaultRepository,
            sslErrorSessionStore = sslErrorSessionStore,
            tabManagerProvider = { tabManager },
            globalSettingsProvider = { globalSettings },
            onUpdateGlobalSettings = { globalSettings = it },
            currentPageUrlProvider = ::currentPageUrl,
            currentExternalDomainProvider = ::currentExternalDomain,
            onSyncActiveTabChrome = ::syncActiveTabChrome,
            promptBar = webPromptBar
        )
        webPromptCoordinator = ShellWebPromptCoordinator(
            activity = this,
            preferences = preferences,
            passwordVaultRepository = passwordVaultRepository,
            siteConfigRepository = siteConfigRepository,
            globalSettingsProvider = { globalSettings },
            eventBus = eventBus,
            tabManagerProvider = { tabManager },
            promptBar = webPromptBar,
            requestRuntimePermissions = { permissions, onResult ->
                pendingRuntimePermissionCallback?.invoke(emptyMap())
                pendingRuntimePermissionCallback = onResult
                runCatching {
                    runtimePermissionsLauncher.launch(permissions)
                }.onFailure {
                    val cb = pendingRuntimePermissionCallback
                    pendingRuntimePermissionCallback = null
                    cb?.invoke(emptyMap())
                }
            }
        )

        setupWindowInsets()
        setupTabManager()
        setupTabSwitcher()
        setupMenuOverlay()
        setupControls()
        setupFindBar()
        adMarkingController.setupBar()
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
        if (!::tabManager.isInitialized) return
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
        lastBackExitPromptAtMs = 0L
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
        tabManager.syncClipboardModeForActiveTab()
    }

    override fun showFloatingPrompt(
        iconRes: Int,
        message: CharSequence,
        actionLabel: CharSequence,
        durationMs: Long,
        onAction: () -> Unit,
        onActionLongClick: (() -> Unit)?
    ) {
        if (::webPromptBar.isInitialized) {
            webPromptBar.show(
                iconRes = iconRes,
                message = message,
                actionLabel = actionLabel,
                durationMs = durationMs,
                onAction = onAction,
                onActionLongClick = onActionLongClick
            )
        }
    }

    override fun onPause() {
        lastBackExitPromptAtMs = 0L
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
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
            customFullscreenView != null &&
            supportsPictureInPicture()
        ) {
            runCatching {
                enterPictureInPictureMode(buildPictureInPictureParams(autoEnter = false))
            }
        }
    }

    private fun buildPictureInPictureParams(autoEnter: Boolean): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
        val sourceRect = android.graphics.Rect()
        if (binding.fullscreenContainer.getGlobalVisibleRect(sourceRect) && !sourceRect.isEmpty) {
            builder.setSourceRectHint(sourceRect)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter)
        }
        return builder.build()
    }

    private fun updatePictureInPictureParams(autoEnter: Boolean) {
        if (!supportsPictureInPicture()) return
        runCatching { setPictureInPictureParams(buildPictureInPictureParams(autoEnter)) }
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
            binding.readAloudBar.visibility = View.GONE
            binding.readAloudTopDivider.visibility = View.GONE
            if (::webPromptCoordinator.isInitialized) webPromptCoordinator.dismissFloatingPrompt()
            adMarkingController.exit()
            closeFindBar()
            omniboxController.clearAddressBarFocus()
            omniboxController.hidePageInfoPanel()
            hideTabSwitcher()
            hideMenuOverlay()
        } else {
            omniboxController.updateTopBarMode(currentPageUrl())
            renderReadAloudBar(ReadAloudService.uiState.value)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if ((code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) &&
            shouldInterceptVolumeKeyScroll()
        ) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                val activeTabId = tabManager.activeTab()?.id
                val wv = tabManager.activeWebView()
                if (wv != null && !wv.isDestroyedSafely) {
                    val isUp = code == KeyEvent.KEYCODE_VOLUME_UP
                    if (readModeController.isActive(activeTabId)) {
                        readModeController.scrollActiveOverlay(wv, if (isUp) -1 else 1)
                    } else {
                        if (isUp) wv.pageUp(false) else wv.pageDown(false)
                    }
                }
            }
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN &&
            event.repeatCount == 0 &&
            customFullscreenView == null &&
            !isInPictureInPictureMode
        ) {
            val action = ShellKeyboardShortcuts.resolve(
                keyCode = code,
                isCtrlPressed = event.isCtrlPressed,
                isAltPressed = event.isAltPressed,
                isShiftPressed = event.isShiftPressed,
                isMetaPressed = event.isMetaPressed
            )
            if (action != null && handleKeyboardShortcut(action)) {
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun shouldInterceptVolumeKeyScroll(): Boolean =
        ::tabManager.isInitialized &&
            globalSettings.volumeKeyPageScroll &&
            customFullscreenView == null &&
            !isInPictureInPictureMode &&
            !isMenuOpen &&
            !isTabSwitcherOpen &&
            !omniboxController.isPageInfoOpen &&
            !binding.addressInput.hasFocus() &&
            !binding.findQueryInput.hasFocus() &&
            !isImeVisible &&
            !ReadAloudService.uiState.value.active &&
            !InternalPageRoutes.isHomeUrl(currentPageUrl())

    private fun handleKeyboardShortcut(action: BrowserShortcutAction): Boolean {
        if (!::tabManager.isInitialized) return false
        return when (action) {
            BrowserShortcutAction.NEW_TAB -> {
                val isIncognito = tabManager.activeTab()?.isIncognito == true
                if (tabManager.openNewTab(resolvedHomeUrl(), isIncognito = isIncognito, activate = true) != null) {
                    lastBackExitPromptAtMs = 0L
                    externalIntentTabId = null
                    hideMenuOverlay()
                    hideTabSwitcher()
                    hideCrashBanner()
                    syncActiveTabChrome()
                }
                true
            }
            BrowserShortcutAction.CLOSE_TAB -> {
                tabManager.activeTab()?.id?.let { closeTabWithUndo(it) }
                true
            }
            BrowserShortcutAction.FOCUS_ADDRESS_BAR -> {
                hideMenuOverlay()
                hideTabSwitcher()
                omniboxController.focusAddressBarAndShowIme()
                true
            }
            BrowserShortcutAction.RELOAD -> {
                tabManager.activeWebView()?.reload()
                true
            }
            BrowserShortcutAction.FIND_IN_PAGE -> {
                if (!InternalPageRoutes.isInternalUrl(currentPageUrl())) {
                    openFindBar()
                }
                true
            }
            BrowserShortcutAction.GO_BACK -> {
                handleToolbarBackPressed()
                true
            }
            BrowserShortcutAction.GO_FORWARD -> {
                tabManager.activeWebView()?.takeIf { it.canGoForward() }?.goForward()
                true
            }
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.action == MotionEvent.ACTION_DOWN && omniboxController.isPageInfoOpen) {
            val insideOverlay = isPointInsideView(binding.pageInfoOverlay, ev.rawX, ev.rawY)
            val insideSecurityBtn = isPointInsideView(binding.securityButton, ev.rawX, ev.rawY)
            if (!insideOverlay && !insideSecurityBtn) {
                omniboxController.hidePageInfoPanel()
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

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::tabManager.isInitialized) {
            tabManager.onTrimMemory(level)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onLowMemory() {
        super.onLowMemory()
        if (::tabManager.isInitialized) {
            tabManager.onLowMemory()
        }
    }

    override fun onDestroy() {
        exitPromptToast?.cancel()
        exitPromptToast = null
        activeSuggestJob?.cancel()
        pendingFilePathCallback?.onReceiveValue(null)
        pendingFilePathCallback = null
        pendingRuntimePermissionCallback?.invoke(emptyMap())
        pendingRuntimePermissionCallback = null
        if (::webPromptCoordinator.isInitialized) webPromptCoordinator.cancelAllActivePrompts()
        if (::omniboxController.isInitialized) omniboxController.destroy()
        if (::dialogsCoordinator.isInitialized) dialogsCoordinator.destroy()
        if (::adMarkingController.isInitialized) adMarkingController.destroy()
        if (::gmBridgeHandler.isInitialized) gmBridgeHandler.destroy()
        blobDownloadController.abortAllSessions(bridgeTokenRegistry)
        exitFullscreenIfActive()
        if (isFinishing) {
            IncognitoSessionTransfer.clear()
        }
        if (::tabManager.isInitialized) {
            tabManager.destroy(preserveIncognitoProfile = !isFinishing)
        }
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
        val isDark = isNightModeActive() || isIncognitoChromeActive
        syncEdgeToEdgeSystemBars(lightStatusBars = !isDark, lightNavigationBars = !isDark)
    }

    private fun setupTabManager() {
        var managerRef: TabManager? = null
        val jsBridge = HoshimiJsBridge(
            tokenRegistry = bridgeTokenRegistry,
            memoryStore = bridgeMemoryStore,
            listener = this,
            tabOriginProvider = { tabId -> managerRef?.originForTab(tabId) },
            isTabIncognitoProvider = { tabId -> managerRef?.isTabIncognito(tabId) == true }
        )
        val gmBridge = HoshimiGmBridge(
            tokenRegistry = gmTokenRegistry,
            userScriptManager = userScriptManager,
            listener = gmBridgeHandler,
            tabOriginProvider = { tabId -> managerRef?.originForTab(tabId) }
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
            webChromeClient = HoshimiWebChromeClient(
                callbacks = this,
                siteConfigProvider = siteConfigProvider,
                isIncognitoProvider = { wv -> managerRef?.isWebViewIncognito(wv) == true },
                incognitoWebViewConfigurer = { wv -> managerRef?.configureTransientIncognitoPopupWebView(wv) }
            ),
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
                dialogsCoordinator.clearTranslatedTab(tabId)
                downloadFilenameHintCache.clearForTab(tabId)
                blobDownloadController.abortSessionsForTab(tabId, bridgeTokenRegistry)
            },
            onWebLongPressed = { target ->
                dialogsCoordinator.showWebLongPressDialog(target)
            },
            cosmeticScriptProvider = { url ->
                val effective = siteConfigRepository.resolveForUrl(url, globalSettings)
                if (effective.adBlock) {
                    adBlockManager.buildCosmeticInjectionScript(effective.domain, url)
                } else {
                    null
                }
            },
            ioScope = (application as HoshimiApplication).appScope,
            onTabLimitReached = {
                Toast.makeText(
                    this,
                    getString(R.string.tabs_limit_reached_toast, TabManager.MAX_TAB_COUNT),
                    Toast.LENGTH_SHORT
                ).show()
            }
        )
        managerRef = tabManager
    }

    private fun setupTabSwitcher() {
        tabListAdapter = TabListAdapter(
            faviconCache = faviconCache,
            thumbnailProvider = tabManager::getThumbnail,
            uiScope = lifecycleScope,
            onSelectTab = { tabId ->
                lastBackExitPromptAtMs = 0L
                externalIntentTabId = null
                if (::webPromptCoordinator.isInitialized) webPromptCoordinator.dismissFloatingPrompt()
                hideTabSwitcher()
                hideCrashBanner()
                tabManager.activateTab(tabId)
                syncActiveTabChrome()
            },
            onCloseTab = { tabId -> closeTabWithUndo(tabId) },
            onUnlockTab = { tabId ->
                if (tabManager.isTabLocked(tabId)) {
                    tabManager.toggleTabLocked(tabId)
                    Toast.makeText(this, R.string.tab_unlocked_toast, Toast.LENGTH_SHORT).show()
                }
            },
            onLongPressTab = { anchor, record ->
                showTabLongPressMenu(anchor, record)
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
        binding.tabCountButtonContainer.setOnLongClickListener { view ->
            view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            val isIncognito = tabManager.activeTab()?.isIncognito == true
            if (tabManager.openNewTab(resolvedHomeUrl(), isIncognito = isIncognito, activate = true) != null) {
                lastBackExitPromptAtMs = 0L
                externalIntentTabId = null
                hideMenuOverlay()
                hideTabSwitcher()
                hideCrashBanner()
                syncActiveTabChrome()
            }
            true
        }
        binding.tabSwitcherOverlay.setOnClickListener { hideTabSwitcher() }
        binding.newNormalTabButton.setOnClickListener {
            if (tabManager.openNewTab(resolvedHomeUrl(), isIncognito = false, activate = true) != null) {
                lastBackExitPromptAtMs = 0L
                externalIntentTabId = null
                if (::webPromptCoordinator.isInitialized) webPromptCoordinator.dismissFloatingPrompt()
                hideTabSwitcher()
                hideCrashBanner()
                syncActiveTabChrome()
            }
        }
        binding.newIncognitoTabButton.setOnClickListener {
            if (tabManager.openNewTab(resolvedHomeUrl(), isIncognito = true, activate = true) != null) {
                lastBackExitPromptAtMs = 0L
                externalIntentTabId = null
                if (::webPromptCoordinator.isInitialized) webPromptCoordinator.dismissFloatingPrompt()
                hideTabSwitcher()
                hideCrashBanner()
                syncActiveTabChrome()
                lifecycleScope.launch {
                    val alreadyShown = withContext(Dispatchers.IO) {
                        preferences.isIncognitoCloseHintShown()
                    }
                    if (!alreadyShown) {
                        withContext(Dispatchers.IO) {
                            preferences.markIncognitoCloseHintShown()
                        }
                        if (!isFinishing && !isDestroyed) {
                            Toast.makeText(
                                this@ShellActivity,
                                R.string.tabs_incognito_long_press_hint_toast,
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            }
        }
        binding.newIncognitoTabButton.setOnLongClickListener { view ->
            view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            if (tabManager.uiState.value.incognitoCount > 0) {
                lastBackExitPromptAtMs = 0L
                externalIntentTabId = null
                tabManager.closeAllIncognitoTabs(replacementHomeUrl = resolvedHomeUrl())
                syncActiveTabChrome()
                Toast.makeText(this, R.string.tabs_incognito_closed_toast, Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, R.string.tabs_incognito_none_toast, Toast.LENGTH_SHORT).show()
            }
            true
        }
        binding.sniffQuickButton.setOnClickListener {
            dialogsCoordinator.showSniffedMediaDialog()
        }
        binding.tabSheetClearAllButton.setOnClickListener {
            val hasUnlocked = tabManager.uiState.value.tabs.any { !it.isPinned || it.isIncognito }
            Toast.makeText(
                this,
                if (hasUnlocked) R.string.tab_clear_all_hint_toast else R.string.tab_all_locked_toast,
                Toast.LENGTH_SHORT
            ).show()
        }
        binding.tabSheetClearAllButton.setOnLongClickListener { view ->
            view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            val tabs = tabManager.uiState.value.tabs
            val lockedCount = tabs.count { it.isPinned && !it.isIncognito }
            val unlockedCount = tabs.size - lockedCount
            if (unlockedCount == 0) {
                Toast.makeText(this, R.string.tab_all_locked_toast, Toast.LENGTH_SHORT).show()
                return@setOnLongClickListener true
            }
            lastBackExitPromptAtMs = 0L
            externalIntentTabId = null
            val closedCount = tabManager.closeAllUnlockedTabs(replacementHomeUrl = resolvedHomeUrl())
            syncActiveTabChrome()
            val message = if (lockedCount > 0) {
                getString(R.string.tab_cleared_with_locked_toast, closedCount, lockedCount)
            } else {
                getString(R.string.tab_cleared_all_toast)
            }
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            true
        }
    }

    private fun showTabLongPressMenu(anchor: View, record: io.github.daisukikaffuchino.hoshimi.tabs.TabRecord) {
        val tabs = tabManager.uiState.value.tabs
        val idx = tabs.indexOfFirst { it.id == record.id }
        val popup = PopupMenu(this, anchor)
        val idToggleLock = 1
        val idDuplicate = 2
        val idCloseOthers = 3
        val idCloseBefore = 4
        val idCloseAfter = 5

        if (!record.isIncognito) {
            popup.menu.add(
                0,
                idToggleLock,
                0,
                if (record.isPinned) R.string.tab_action_unlock else R.string.tab_action_lock
            )
        }
        popup.menu.add(0, idDuplicate, 1, R.string.tab_action_duplicate)
        if (tabs.any { it.id != record.id && (!it.isPinned || it.isIncognito) }) {
            popup.menu.add(0, idCloseOthers, 2, R.string.tab_action_close_others)
        }
        if (idx > 0 && tabs.subList(0, idx).any { !it.isPinned || it.isIncognito }) {
            popup.menu.add(0, idCloseBefore, 3, R.string.tab_action_close_above)
        }
        if (idx in 0 until tabs.lastIndex && tabs.subList(idx + 1, tabs.size).any { !it.isPinned || it.isIncognito }) {
            popup.menu.add(0, idCloseAfter, 4, R.string.tab_action_close_below)
        }
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                idToggleLock -> {
                    tabManager.toggleTabLocked(record.id)
                    true
                }
                idDuplicate -> {
                    if (tabManager.duplicateTab(record.id) != null) {
                        lastBackExitPromptAtMs = 0L
                        externalIntentTabId = null
                        hideTabSwitcher()
                        hideCrashBanner()
                        syncActiveTabChrome()
                    }
                    true
                }
                idCloseOthers -> {
                    tabManager.closeOtherTabs(record.id, replacementHomeUrl = resolvedHomeUrl())
                    syncActiveTabChrome()
                    true
                }
                idCloseBefore -> {
                    tabManager.closeTabsAbove(record.id)
                    syncActiveTabChrome()
                    true
                }
                idCloseAfter -> {
                    tabManager.closeTabsBelow(record.id)
                    syncActiveTabChrome()
                    true
                }
                else -> false
            }
        }
        popup.show()
    }

    private fun setupMenuOverlay() {
        binding.menuButton.setOnClickListener {
            hideTabSwitcher()
            showMenuOverlay()
        }
        binding.menuOverlay.setOnClickListener { hideMenuOverlay() }

        binding.homeButton.setOnClickListener {
            lastBackExitPromptAtMs = 0L
            externalIntentTabId = null
            hideCrashBanner()
            val home = resolvedHomeUrl()
            tabManager.loadUrlInActiveTab(home)
            omniboxController.updateAddressText(home)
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
            if (omniboxController.isPageInfoOpen) {
                omniboxController.hidePageInfoPanel()
            } else {
                omniboxController.showPageInfoPanel()
            }
        }

        omniboxController.setup()

        binding.addressClearButton.setOnClickListener {
            binding.addressInput.setText("")
            binding.addressClearButton.visibility = View.GONE
            omniboxController.refreshOmniboxSuggestions("")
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
                omniboxController.hidePageInfoPanel()
                val editableUrl = InternalPageRoutes.toDisplayUrl(currentPageUrl())
                omniboxController.setAddressInputTextProgrammatically(editableUrl)
                binding.addressInput.selectAll()
                omniboxController.updateTopBarMode(currentPageUrl())
                omniboxController.showOmniboxOverlay()
                omniboxController.refreshOmniboxSuggestions("")
            } else {
                omniboxController.hideOmniboxOverlay()
                omniboxController.updateAddressText(currentPageUrl())
            }
            omniboxController.updateAddressBarIcons(currentPageUrl())
        }
        binding.addressInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (omniboxController.isUpdatingAddressTextProgrammatically) return
                if (binding.addressInput.hasFocus()) {
                    omniboxController.updateAddressBarIcons(currentPageUrl())
                    omniboxController.refreshOmniboxSuggestions(s?.toString().orEmpty())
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
            dialogsCoordinator.showQuickUserAgentDialog()
            true
        }

        binding.menuScanTile.setOnClickListener {
            hideMenuOverlay()
            startActivity(ScannerActivity.createIntent(this))
        }

        binding.toolMarkAdTile.setOnClickListener {
            hideMenuOverlay()
            adMarkingController.start()
        }

        binding.menuAdBlockTile.setOnClickListener {
            hideMenuOverlay()
            startActivity(SettingsActivity.createAdBlockIntent(this))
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
            dialogsCoordinator.showImageLoadModeDialog()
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
                tabManager.openNewTab(
                    "view-source:$url",
                    isIncognito = isIncognito,
                    activate = true,
                    insertAfterActive = true
                )
            }
        }
        binding.toolNetworkLogTile.setOnClickListener {
            val tab = tabManager.activeTab()
            val url = currentPageUrl()
            hideMenuOverlay()
            if (tab == null || networkLogStore.countForTab(tab.id) == 0) {
                Toast.makeText(this, R.string.network_log_empty_toast, Toast.LENGTH_SHORT).show()
            } else {
                startActivity(SettingsActivity.createNetworkLogIntent(this, tab.id, url, tab.isIncognito))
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
            if (wv != null) dialogsCoordinator.showTranslatePageDialog(wv)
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
                    dialogsCoordinator.showFreeSelectDialog(wv)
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
            hideMenuOverlay()
            if (wv == null || pageUrl.isBlank() || InternalPageRoutes.isInternalUrl(pageUrl)) {
                Toast.makeText(this, R.string.page_tool_internal_unavailable_toast, Toast.LENGTH_SHORT).show()
            } else {
                triggerPrintOrSavePdf(wv, pageUrl)
            }
        }
        binding.toolPinShortcutTile.setOnClickListener {
            hideMenuOverlay()
            pinCurrentPageToLauncher()
        }
        binding.toolAutofillPassTile.setOnClickListener {
            hideMenuOverlay()
            dialogsCoordinator.triggerAutofillForCurrentSite()
        }
        binding.toolSavePassTile.setOnClickListener {
            hideMenuOverlay()
            dialogsCoordinator.showSavePasswordForSiteDialog()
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
            performCleanExit(runClearData = true, removeFromRecents = true)
        }

        binding.menuVaultButton.setOnClickListener {
            hideMenuOverlay()
            startActivity(SettingsActivity.createPasswordVaultIntent(this))
        }

        binding.menuSniffedMediaButton.setOnClickListener {
            hideMenuOverlay()
            dialogsCoordinator.showSniffedMediaDialog()
        }

        binding.menuScriptCommandsButton.setOnClickListener {
            hideMenuOverlay()
            gmBridgeHandler.showScriptMenuCommandsDialog()
        }
    }

    private fun closeTabWithUndo(tabId: String) {
        if (tabManager.isTabLocked(tabId)) {
            Toast.makeText(this, R.string.tab_locked_cannot_close_toast, Toast.LENGTH_SHORT).show()
            return
        }
        lastBackExitPromptAtMs = 0L
        if (tabId == externalIntentTabId) {
            externalIntentTabId = null
        }
        val closed = tabManager.closeTab(tabId, replacementHomeUrl = resolvedHomeUrl())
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

    private fun setupReadAloudBar() {
        binding.readAloudPrevButton.setOnClickListener {
            ReadAloudService.sendControlAction(this, ReadAloudService.ACTION_REWIND)
        }
        binding.readAloudPlayPauseButton.setOnClickListener {
            val playing = ReadAloudService.uiState.value.isPlaying
            ReadAloudService.sendControlAction(
                this,
                if (playing) ReadAloudService.ACTION_PAUSE else ReadAloudService.ACTION_PLAY
            )
        }
        binding.readAloudNextButton.setOnClickListener {
            ReadAloudService.sendControlAction(this, ReadAloudService.ACTION_FAST_FORWARD)
        }
        binding.readAloudSpeedButton.setOnClickListener {
            ReadAloudService.sendControlAction(this, ReadAloudService.ACTION_CYCLE_SPEED)
        }
        binding.readAloudCloseButton.setOnClickListener {
            ReadAloudService.sendControlAction(this, ReadAloudService.ACTION_STOP)
        }
    }

    private fun renderReadAloudBar(state: ReadAloudUiState) {
        val visible = state.active && !isInPictureInPictureMode && customFullscreenView == null
        binding.readAloudTopDivider.visibility = if (visible) View.VISIBLE else View.GONE
        binding.readAloudBar.visibility = if (visible) View.VISIBLE else View.GONE
        if (!visible) return
        binding.readAloudTitle.text = state.title.ifBlank { getString(R.string.app_name) }
        val statusLabel = getString(
            if (state.isPlaying) R.string.readaloud_status_playing else R.string.readaloud_status_paused
        )
        val total = state.totalSegments.coerceAtLeast(1)
        val pos = (state.currentIndex + 1).coerceIn(1, total)
        binding.readAloudProgress.text = "$statusLabel $pos/$total"
        binding.readAloudPlayPauseButton.setImageResource(
            if (state.isPlaying) R.drawable.ic_sym_pause else R.drawable.ic_sym_play_arrow
        )
        binding.readAloudPlayPauseButton.contentDescription = getString(
            if (state.isPlaying) R.string.readaloud_pause else R.string.readaloud_play
        )
        binding.readAloudSpeedButton.text = ReadAloudService.formatSpeedBadge(state.speechRate)
    }

    private fun setupControls() {
        setupReadAloudBar()
        binding.backButton.setOnClickListener {
            handleToolbarBackPressed()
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
                        lastBackExitPromptAtMs = 0L
                        externalIntentTabId = null
                        syncActiveTabChrome()
                    }
                },
                onSwipePrevTab = {
                    if (tabManager.activateRelativeTab(-1)) {
                        lastBackExitPromptAtMs = 0L
                        externalIntentTabId = null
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

    private fun handleToolbarBackPressed() {
        lastBackExitPromptAtMs = 0L
        val activeTabId = tabManager.activeTab()?.id
        val activeWebView = tabManager.activeWebView()
        if (readModeController.isActive(activeTabId)) {
            readModeController.tryExitFromBack(activeTabId, activeWebView) {
                handleRemainingToolbarBack()
            }
            return
        }
        handleRemainingToolbarBack()
    }

    private fun handleRemainingToolbarBack() {
        val activeTabId = tabManager.activeTab()?.id
        val wv = tabManager.activeWebView()
        when (
            TabBackNavigationPolicy.decideToolbarBack(
                canWebViewGoBack = wv?.canGoBack() == true,
                isHomePage = isCurrentHomePage(),
                isExternalIntentTab = activeTabId != null && activeTabId == externalIntentTabId
            )
        ) {
            ToolbarBackAction.GO_BACK_IN_WEBVIEW -> performWebViewGoBack()
            ToolbarBackAction.CLOSE_CURRENT_TAB -> closeCurrentTabFromBack()
            ToolbarBackAction.CLOSE_EXTERNAL_TAB_AND_LEAVE -> closeExternalTabAndLeave()
            ToolbarBackAction.NONE -> Unit
        }
    }

    private fun handleRemainingBackPressed(callback: OnBackPressedCallback) {
        when {
            customFullscreenView != null -> exitFullscreenIfActive()
            adMarkingController.isOpen -> adMarkingController.exit()
            isFindBarVisible() -> closeFindBar()
            isMenuOverlayVisible() -> {
                if (isToolboxPageOpen) showMainMenuPage(animate = true) else hideMenuOverlay()
            }
            isTabSwitcherVisible() -> hideTabSwitcher()
            omniboxController.isPageInfoOpen -> omniboxController.hidePageInfoPanel()
            binding.addressInput.hasFocus() -> omniboxController.clearAddressBarFocus()
            else -> {
                val activeTabId = tabManager.activeTab()?.id
                val wv = tabManager.activeWebView()
                val now = SystemClock.elapsedRealtime()
                when (
                    TabBackNavigationPolicy.decideSystemBack(
                        canWebViewGoBack = wv?.canGoBack() == true,
                        isHomePage = isCurrentHomePage(),
                        tabCount = tabManager.uiState.value.tabs.size,
                        isExternalIntentTab = activeTabId != null && activeTabId == externalIntentTabId,
                        nowElapsedMs = now,
                        lastExitPromptElapsedMs = lastBackExitPromptAtMs
                    )
                ) {
                    SystemBackTabAction.GO_BACK_IN_WEBVIEW -> {
                        lastBackExitPromptAtMs = 0L
                        performWebViewGoBack()
                    }
                    SystemBackTabAction.CLOSE_CURRENT_TAB -> {
                        if (activeTabId != null && tabManager.isTabLocked(activeTabId)) {
                            if (lastBackExitPromptAtMs > 0L &&
                                now - lastBackExitPromptAtMs <= TabBackNavigationPolicy.DOUBLE_BACK_EXIT_WINDOW_MS
                            ) {
                                lastBackExitPromptAtMs = 0L
                                exitPromptToast?.cancel()
                                exitPromptToast = null
                                performCleanExit(runClearData = true, removeFromRecents = false)
                            } else {
                                lastBackExitPromptAtMs = now
                                exitPromptToast?.cancel()
                                exitPromptToast = Toast.makeText(
                                    this,
                                    R.string.back_press_again_to_exit_toast,
                                    Toast.LENGTH_SHORT
                                ).also { it.show() }
                            }
                        } else {
                            lastBackExitPromptAtMs = 0L
                            closeCurrentTabFromBack()
                        }
                    }
                    SystemBackTabAction.CLOSE_EXTERNAL_TAB_AND_LEAVE -> {
                        lastBackExitPromptAtMs = 0L
                        closeExternalTabAndLeave()
                    }
                    SystemBackTabAction.PROMPT_EXIT -> {
                        lastBackExitPromptAtMs = now
                        exitPromptToast?.cancel()
                        exitPromptToast = Toast.makeText(
                            this,
                            R.string.back_press_again_to_exit_toast,
                            Toast.LENGTH_SHORT
                        ).also { it.show() }
                    }
                    SystemBackTabAction.EXIT_APP -> {
                        lastBackExitPromptAtMs = 0L
                        exitPromptToast?.cancel()
                        exitPromptToast = null
                        performCleanExit(runClearData = true, removeFromRecents = false)
                    }
                }
            }
        }
    }

    private fun performWebViewGoBack() {
        val wv = tabManager.activeWebView() ?: return
        if (isPageLoading || wv.progress in 1..99) {
            wv.stopLoading()
        }
        if (wv.canGoBack()) {
            wv.goBack()
        }
        updateNavButtons()
    }

    private fun closeCurrentTabFromBack() {
        val activeId = tabManager.activeTab()?.id ?: return
        if (tabManager.isTabLocked(activeId)) {
            Toast.makeText(this, R.string.tab_locked_cannot_close_toast, Toast.LENGTH_SHORT).show()
            return
        }
        if (activeId == externalIntentTabId) {
            externalIntentTabId = null
        }
        tabManager.closeTab(
            tabId = activeId,
            replacementHomeUrl = resolvedHomeUrl(),
            createFallbackHomeIfEmpty = true
        )
        syncActiveTabChrome()
    }

    private fun closeExternalTabAndLeave() {
        val activeId = tabManager.activeTab()?.id
        externalIntentTabId = null
        if (activeId != null) {
            tabManager.closeTab(
                tabId = activeId,
                replacementHomeUrl = resolvedHomeUrl(),
                createFallbackHomeIfEmpty = false
            )
        }
        if (tabManager.uiState.value.tabs.isNotEmpty()) {
            syncActiveTabChrome()
            moveTaskToBack(true)
        } else {
            performCleanExit(runClearData = false, removeFromRecents = false)
        }
    }

    private fun performCleanExit(runClearData: Boolean, removeFromRecents: Boolean) {
        if (isExitingApp) return
        isExitingApp = true
        val clearMask = globalSettings.clearOnExitMask
        lifecycleScope.launch {
            if (runClearData && clearMask != 0) {
                browserDataCleaner.clear(clearMask) {
                    tabManager.activeWebView()?.clearCache(true)
                }
            }
            withContext(Dispatchers.IO) {
                preferences.setCleanExitMarker(true)
            }
            if (removeFromRecents) {
                finishAndRemoveTask()
            } else {
                finish()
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
                    ReadAloudService.uiState.collect { state ->
                        renderReadAloudBar(state)
                    }
                }
                launch {
                    preferences.settingsFlow.collect { snapshot ->
                        val prev = globalSettings
                        val hadInitial = hasCollectedInitialSettings
                        globalSettings = snapshot
                        hasCollectedInitialSettings = true
                        val overlayAlpha = snapshot.webOverlayAlpha.coerceIn(0, 70)
                        binding.webDimOverlay.alpha = overlayAlpha / 100f
                        binding.webDimOverlay.visibility = if (overlayAlpha > 0) View.VISIBLE else View.GONE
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
                        if (hadInitial) {
                            val uaChanged = prev.userAgentMode != snapshot.userAgentMode ||
                                prev.customUserAgent != snapshot.customUserAgent ||
                                prev.desktopUserAgentMode != snapshot.desktopUserAgentMode ||
                                prev.customDesktopUserAgent != snapshot.customDesktopUserAgent
                            val passiveChanged = prev.forceWebDark != snapshot.forceWebDark ||
                                prev.cookiePolicy != snapshot.cookiePolicy
                            if (uaChanged) {
                                tabManager.reapplySiteConfigToActiveTab(targetDomain = null, reload = true)
                            } else if (passiveChanged) {
                                tabManager.reapplySiteConfigToActiveTab(targetDomain = null, reload = false)
                            }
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
                                    reload = event.requiresReload
                                )
                                tabManager.syncClipboardModeForActiveTab()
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
                                    adMarkingController.injectCosmeticIfEnabled(wv, url)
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
            val (loadedSettings, savedTabs) = withContext(Dispatchers.IO) {
                val snap = preferences.settingsFlow.first()
                preferences.setCleanExitMarker(false)
                val persisted = tabDao.getAll()
                snap to persisted
            }
            globalSettings = loadedSettings
            val wasCleanExit = loadedSettings.cleanExitMarker
            val restoreMode = loadedSettings.startupRestoreMode

            if (handledExplicit) {
                if (externalIntentTabId != null && isCurrentHomePage(currentPageUrl())) {
                    externalIntentTabId = null
                    updateNavButtons()
                }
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

    private fun resolvedHomeUrl(): String = TabBackNavigationPolicy.resolveConfiguredHomeUrl(
        homePageMode = globalSettings.homePageMode,
        customHomePageUrl = globalSettings.customHomePageUrl
    )

    private fun isCurrentHomePage(url: String? = currentPageUrl()): Boolean =
        TabBackNavigationPolicy.isConfiguredHomePage(
            currentUrl = url,
            homePageMode = globalSettings.homePageMode,
            customHomePageUrl = globalSettings.customHomePageUrl
        )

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
            adMarkingController.exit()
        }
        lastRenderedActiveTabId = state.activeTabId
        val count = state.tabs.size.coerceAtLeast(1)
        binding.tabCountButton.text = count.toString()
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
        omniboxController.updateTopBarMode(currentPageUrl())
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
        omniboxController.updateAddressBarIcons(currentPageUrl())
        syncSystemBarAppearance()

        binding.tabSheetTitle.text = getString(R.string.tabs_sheet_title, state.tabs.size)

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
                    val isSafeExternal = url.isHttpOrHttpsUrl()
                    if (!isSafeExternal) return false
                    openUrlFromIntent(url, newTab = true, incognito = false, isExternalCaller = true)
                    return true
                }
                val newTab = incoming.getBooleanExtra(ShellIntents.EXTRA_NEW_TAB, false)
                val incognito = incoming.getBooleanExtra(ShellIntents.EXTRA_INCOGNITO, false)
                val isExternalCaller = incoming.getBooleanExtra(ShellIntents.EXTRA_EXTERNAL_CALLER, false)
                openUrlFromIntent(
                    url,
                    newTab = newTab,
                    incognito = incognito,
                    isExternalCaller = isExternalCaller
                )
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
                startActivity(SettingsActivity.createAdBlockIntent(this))
                true
            }

            ShellIntents.ACTION_START_AD_MARKING -> {
                if (!isInternal) return false
                ensureTabExists()
                adMarkingController.start()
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
                startActivity(SettingsActivity.createPasswordVaultIntent(this))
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
                startActivity(SettingsActivity.createBackupRestoreIntent(this))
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
                if (downloadUrl.isNotEmpty() && downloadUrl.isHttpOrHttpsUrl()) {
                    val fileName = ChunkPlanner.resolveFileName(downloadUrl, null, null)
                    lifecycleScope.launch {
                        downloadCoordinator.enqueue(url = downloadUrl, suggestedName = fileName)
                        io.github.daisukikaffuchino.hoshimi.download.DownloadSnackbarHelper.showDownloadStarted(
                            this@ShellActivity,
                            fileName
                        )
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
                    startActivity(SettingsActivity.createSiteSettingsIntent(this, explicitDomain))
                }
                true
            }

            ShellIntents.ACTION_FOCUS_SEARCH -> {
                ensureTabExists()
                omniboxController.focusAddressBarAndShowIme()
                true
            }

            ShellIntents.ACTION_SCAN -> {
                ensureTabExists()
                startActivity(ScannerActivity.createIntent(this))
                true
            }

            else -> {
                val fallbackData = incoming.dataString.orEmpty().trim()
                if (fallbackData.isHttpOrHttpsUrl()) {
                    openUrlFromIntent(fallbackData, newTab = true, incognito = false, isExternalCaller = true)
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

    private fun openUrlFromIntent(
        url: String,
        newTab: Boolean,
        incognito: Boolean,
        isExternalCaller: Boolean = false
    ) {
        lastBackExitPromptAtMs = 0L
        hideTabSwitcher()
        hideMenuOverlay()
        hideCrashBanner()
        omniboxController.clearAddressBarFocus()
        val resolved = InternalPageRoutes.resolveVirtualToAssetUrl(url)
        val active = tabManager.activeTab()
        val openedOrLoadedTabId = if (active == null || newTab || active.isIncognito != incognito) {
            tabManager.openNewTab(initialUrl = resolved, isIncognito = incognito, activate = true)?.id
        } else {
            tabManager.loadUrlInActiveTab(resolved)
            active.id
        }
        if (openedOrLoadedTabId != null) {
            externalIntentTabId = if (isExternalCaller && !isCurrentHomePage(resolved)) {
                openedOrLoadedTabId
            } else {
                null
            }
        }
        syncActiveTabChrome()
    }

    private fun submitAddressBar() {
        val raw = binding.addressInput.text?.toString().orEmpty()
        val target = NavigationInputResolver.resolveUserInput(raw, globalSettings.defaultSearchEngineUrl)
        omniboxController.clearAddressBarFocus()
        if (target.isNotEmpty()) {
            maybeRecordSearchHistory(raw, target)
            navigateTo(target)
        }
    }

    private fun maybeRecordSearchHistory(rawInput: String, resolvedUrl: String) {
        if (tabManager.activeTab()?.isIncognito == true) return
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return
        val shortcutMatch = SearchShortcutResolver.parse(trimmed)
        val queryToSave = when {
            shortcutMatch != null && shortcutMatch.resolvedUrl == resolvedUrl -> shortcutMatch.query
            resolvedUrl == NavigationInputResolver.formatSearchUrl(trimmed, globalSettings.defaultSearchEngineUrl) -> trimmed
            else -> null
        }
        if (!queryToSave.isNullOrBlank()) {
            lifecycleScope.launch {
                searchHistoryStore.record(queryToSave)
            }
        }
    }

    private fun navigateTo(url: String) {
        lastBackExitPromptAtMs = 0L
        omniboxController.hidePageInfoPanel()
        hideCrashBanner()
        omniboxController.clearAddressBarFocus()
        val assetOrExternal = InternalPageRoutes.resolveVirtualToAssetUrl(url)
        tabManager.loadUrlInActiveTab(assetOrExternal)
        omniboxController.updateAddressText(assetOrExternal)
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
        omniboxController.setIncognitoStyle(isIncognito)
        if (::webPromptBar.isInitialized) {
            webPromptBar.setIncognitoStyle(isIncognito)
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
        adMarkingController.applyTheme(accentLinkColor, fgColor)
        binding.adMarkCancelButton.setTextColor(fgColor)

        // In-page Read Aloud control bar
        binding.readAloudTopDivider.setBackgroundColor(outlineColor)
        binding.readAloudBar.setBackgroundColor(
            ContextCompat.getColor(
                this,
                if (isIncognito) R.color.hoshimi_incognito_bg else R.color.md_theme_surfaceContainer
            )
        )
        binding.readAloudIcon.imageTintList = ColorStateList.valueOf(mutedColor)
        binding.readAloudTitle.setTextColor(fgColor)
        binding.readAloudProgress.setTextColor(mutedColor)
        binding.readAloudPrevButton.imageTintList = fgTint
        binding.readAloudPlayPauseButton.imageTintList = fgTint
        binding.readAloudNextButton.imageTintList = fgTint
        binding.readAloudSpeedButton.setTextColor(accentLinkColor)
        binding.readAloudCloseButton.imageTintList = fgTint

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
        binding.tabSheetClearAllButton.imageTintList = fgTint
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
        omniboxController.hidePageInfoPanel()
        closeFindBar()
        omniboxController.clearAddressBarFocus()
        val currentUrl = tabManager.activeWebView()?.url
            ?: tabManager.activeTab()?.url
            ?: resolvedHomeUrl()
        omniboxController.updateAddressText(currentUrl)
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
        omniboxController.hidePageInfoPanel()
        omniboxController.clearAddressBarFocus()
        applyMenuSheetTheme(isIncognitoChromeActive)
        val domain = currentExternalDomain()
        val effective = siteConfigRepository.resolveForUrl(currentPageUrl(), globalSettings)
        val primaryColor = if (isIncognitoChromeActive) {
            ContextCompat.getColor(this, R.color.hoshimi_incognito_link)
        } else {
            ThemeAttrColors.toggleAccent(this)
        }
        val onSurfaceColor = ContextCompat.getColor(
            this,
            if (isIncognitoChromeActive) R.color.hoshimi_incognito_fg else R.color.md_theme_onSurface
        )

        binding.menuDesktopLabel.setText(R.string.menu_desktop_short)
        applyMenuTileActiveState(
            icon = binding.menuDesktopIcon,
            label = binding.menuDesktopLabel,
            isActive = effective.desktopMode,
            primaryColor = primaryColor,
            onSurfaceColor = onSurfaceColor
        )

        val isNightActive = NipponThemeColors.isNightMode(this)
        applyMenuTileActiveState(
            icon = binding.menuNightModeIcon,
            label = binding.menuNightModeLabel,
            isActive = isNightActive,
            primaryColor = primaryColor,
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
            icon = binding.menuBookmarkIcon,
            label = binding.menuBookmarkLabel,
            isActive = false,
            primaryColor = primaryColor,
            onSurfaceColor = onSurfaceColor
        )
        lifecycleScope.launch {
            val existing = if (bookmarkable) {
                withContext(Dispatchers.IO) {
                    BookmarkUrlNormalizer.findExisting(bookmarkDao.getAllItems(), currentUrl)
                }
            } else null
            val saved = existing != null
            binding.menuBookmarkIcon.setImageResource(
                if (saved) R.drawable.ic_sym_bookmark else R.drawable.ic_sym_bookmark_add
            )
            binding.menuBookmarkLabel.setText(
                if (saved) R.string.menu_bookmark_added_short else R.string.menu_bookmark_short
            )
            applyMenuTileActiveState(
                icon = binding.menuBookmarkIcon,
                label = binding.menuBookmarkLabel,
                isActive = saved,
                primaryColor = primaryColor,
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
        val translatedActive = dialogsCoordinator.isUrlTranslated(activeTabId, url)

        val primaryColor = if (isIncognitoChromeActive) {
            ContextCompat.getColor(this, R.color.hoshimi_incognito_link)
        } else {
            ThemeAttrColors.toggleAccent(this)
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
            icon = binding.toolReadModeIcon,
            label = binding.toolReadModeLabel,
            isActive = readActive,
            primaryColor = primaryColor,
            onSurfaceColor = onSurfaceColor
        )
        applyMenuTileActiveState(
            icon = binding.toolTranslateIcon,
            label = binding.toolTranslateLabel,
            isActive = translatedActive,
            primaryColor = primaryColor,
            onSurfaceColor = onSurfaceColor
        )

        binding.toolFullscreenIcon.setImageResource(
            if (isBrowserFullscreen) R.drawable.ic_sym_fullscreen_exit else R.drawable.ic_sym_fullscreen
        )
        binding.toolFullscreenLabel.setText(
            if (isBrowserFullscreen) R.string.toolbox_exit_fullscreen else R.string.toolbox_fullscreen
        )
        applyMenuTileActiveState(
            icon = binding.toolFullscreenIcon,
            label = binding.toolFullscreenLabel,
            isActive = isBrowserFullscreen,
            primaryColor = primaryColor,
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
            icon = binding.toolImageModeIcon,
            label = binding.toolImageModeLabel,
            isActive = imageHighlighted,
            primaryColor = primaryColor,
            onSurfaceColor = onSurfaceColor
        )

        val markDomain = currentExternalDomain()
        if (adMarkingController.isOpen) {
            binding.toolMarkAdTile.isEnabled = true
            binding.toolMarkAdTile.alpha = 1.0f
            binding.toolMarkAdLabel.setText(R.string.menu_mark_ad_exit)
            applyMenuTileActiveState(
                icon = binding.toolMarkAdIcon,
                label = binding.toolMarkAdLabel,
                isActive = true,
                primaryColor = primaryColor,
                onSurfaceColor = onSurfaceColor
            )
        } else {
            binding.toolMarkAdTile.isEnabled = markDomain != null
            binding.toolMarkAdTile.alpha = if (markDomain != null) 1.0f else 0.42f
            binding.toolMarkAdLabel.setText(R.string.menu_mark_ad)
            applyMenuTileActiveState(
                icon = binding.toolMarkAdIcon,
                label = binding.toolMarkAdLabel,
                isActive = false,
                primaryColor = primaryColor,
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
        icon: ImageView,
        label: TextView,
        isActive: Boolean,
        primaryColor: Int,
        onSurfaceColor: Int
    ) {
        val color = if (isActive) primaryColor else onSurfaceColor
        icon.imageTintList = ColorStateList.valueOf(color)
        label.setTextColor(color)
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

    private fun isMenuOverlayVisible(): Boolean = isMenuOpen

    private fun openBookmarkDialogForCurrentPage() {
        val url = currentPageUrl()
        if (url.isBlank() || InternalPageRoutes.isInternalUrl(url)) return
        val title = tabManager.activeWebView()?.title?.trim().takeUnless { it.isNullOrEmpty() } ?: url
        lifecycleScope.launch {
            val existing = withContext(Dispatchers.IO) {
                BookmarkUrlNormalizer.findExisting(bookmarkDao.getAllItems(), url)
            }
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

    private fun showTabSwitcher() {
        adMarkingController.exit()
        omniboxController.hidePageInfoPanel()
        omniboxController.clearAddressBarFocus()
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
        adMarkingController.exit()
        omniboxController.hidePageInfoPanel()
        omniboxController.clearAddressBarFocus()
        isFindBarOpen = true
        MotionTokens.showBar(binding.findBar)
        omniboxController.updateTopBarMode(currentPageUrl())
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
        omniboxController.updateTopBarMode(currentPageUrl())
        WindowCompat.getInsetsController(window, binding.findQueryInput)
            .hide(WindowInsetsCompat.Type.ime())
    }

    private fun isFindBarVisible(): Boolean = isFindBarOpen

    private fun currentReadModePrefs(): ReadModeController.ReadModePreferences =
        ReadModeController.ReadModePreferences(
            theme = globalSettings.readModeTheme,
            fontSize = globalSettings.readModeFontSize,
            lineHeight = globalSettings.readModeLineHeight,
            customCss = globalSettings.readModeCustomCss
        )

    private fun toggleReadMode() {
        val tabId = tabManager.activeTab()?.id ?: return
        val wv = tabManager.activeWebView() ?: return
        if (InternalPageRoutes.isInternalUrl(currentPageUrl())) {
            Toast.makeText(this, R.string.readmode_internal_unavailable_toast, Toast.LENGTH_SHORT).show()
            return
        }
        readModeController.toggle(
            tabId = tabId,
            webView = wv,
            prefs = currentReadModePrefs(),
            bridgeToken = tabManager.pageHelperTokenForTab(tabId),
            nativeInterfaceName = BridgeBootstrapScript.NATIVE_INTERFACE_NAME
        ) {
            omniboxController.updateAddressBarIcons(currentPageUrl())
        }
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

    private fun updateNavButtons() {
        val wv = tabManager.activeWebView()
        val canBack = TabBackNavigationPolicy.isToolbarBackEnabled(
            canWebViewGoBack = wv?.canGoBack() == true,
            isHomePage = isCurrentHomePage()
        )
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
                    maybeRecordSearchHistory(trimmed, resolved)
                    navigateTo(resolved)
                }
            }
            tabManager.deliverBridgeCallback(grant, callbackId, !isForbiddenScheme, "{\"ok\":${!isForbiddenScheme}}")
        }
    }

    private fun triggerPrintOrSavePdf(wv: HoshimiWebView, pageUrl: String) {
        if (pageUrl.isBlank() || InternalPageRoutes.isInternalUrl(pageUrl)) return
        val pageTitle = wv.title?.trim().orEmpty().ifBlank { currentExternalDomain().orEmpty() }
        if (!pageToolsController.printOrSavePdf(this, wv, pageTitle)) {
            Toast.makeText(this, R.string.pdf_fallback_saf_toast, Toast.LENGTH_SHORT).show()
            val safeBase = pageToolsController.sanitizeFileBase(pageTitle, "page_${System.currentTimeMillis()}")
            savePdfSafLauncher.launchSafely(this, "$safeBase.pdf")
        }
    }

    override fun onBridgeNavigateHome(grant: BridgeGrant, callbackId: String) {
        runOnUiThread {
            hideCrashBanner()
            val home = resolvedHomeUrl()
            tabManager.loadUrlInActiveTab(home)
            omniboxController.updateAddressText(home)
            tabManager.deliverBridgeCallback(grant, callbackId, true, "{\"ok\":true}")
        }
    }

    override fun onBridgePrint(grant: BridgeGrant) {
        runOnUiThread {
            if (grant.tabId != tabManager.activeTab()?.id) return@runOnUiThread
            val now = SystemClock.elapsedRealtime()
            if (now - lastPagePrintTriggerAtMs < 1500L) return@runOnUiThread
            val wv = tabManager.activeWebView() ?: return@runOnUiThread
            val pageUrl = currentPageUrl()
            if (pageUrl.isBlank() || InternalPageRoutes.isInternalUrl(pageUrl)) return@runOnUiThread
            lastPagePrintTriggerAtMs = now
            triggerPrintOrSavePdf(wv, pageUrl)
        }
    }

    override fun onBridgeDownloadFilenameHint(grant: BridgeGrant, url: String, fileName: String) {
        downloadFilenameHintCache.record(grant.tabId, url, fileName)
    }

    override fun onBridgeClipboardWrite(grant: BridgeGrant, text: String) {
        runOnUiThread {
            if (::webPromptCoordinator.isInitialized) {
                webPromptCoordinator.handleClipboardWrite(grant, text)
            }
        }
    }

    override fun onBridgePasswordSubmit(grant: BridgeGrant, username: String, password: String) {
        runOnUiThread {
            if (::webPromptCoordinator.isInitialized) {
                webPromptCoordinator.handlePasswordSubmit(grant, username, password)
            }
        }
    }

    override fun onBridgeReadModePrefsChanged(
        grant: BridgeGrant,
        theme: String,
        fontSize: Int,
        lineHeight: Float
    ) {
        runOnUiThread {
            globalSettings = globalSettings.copy(
                readModeTheme = theme,
                readModeFontSize = fontSize,
                readModeLineHeight = lineHeight
            )
            lifecycleScope.launch(Dispatchers.IO) {
                preferences.setReadModeTheme(theme)
                preferences.setReadModeFontSize(fontSize)
                preferences.setReadModeLineHeight(lineHeight)
            }
        }
    }

    override fun onBridgeReadModeExited(grant: BridgeGrant) {
        runOnUiThread {
            readModeController.onExitedFromPage(grant.tabId)
            omniboxController.updateAddressBarIcons(currentPageUrl())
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
                    val allItems = bookmarkDao.getAllItems()
                    (if (bookmarkId.isNotEmpty()) allItems.firstOrNull { it.id == bookmarkId } else null)
                        ?: (if (url.isNotEmpty()) BookmarkUrlNormalizer.findExisting(allItems, url) else null)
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
        io.github.daisukikaffuchino.hoshimi.library.BookmarkEditorDialog.show(
            context = this,
            layoutInflater = layoutInflater,
            scope = lifecycleScope,
            bookmarkDao = bookmarkDao,
            existing = existing,
            defaultTitle = defaultTitle,
            defaultUrl = defaultUrl,
            defaultPinnedToHome = defaultPinnedToHome,
            isAlive = { !isFinishing && !isDestroyed },
            onDelete = if (existing != null) ::deleteHomeShortcutWithUndo else null
        )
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
                    io.github.daisukikaffuchino.hoshimi.download.DownloadSnackbarHelper.showDownloadCompleted(
                        this@ShellActivity,
                        getString(R.string.download_blob_done_toast)
                    )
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
    // endregion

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
        val tabId = tabManager.findTabIdForWebView(view)
        val hintedName = tabId?.let { downloadFilenameHintCache.consume(it, url) }
        val fileName = hintedName ?: ChunkPlanner.resolveFileName(url, contentDisposition, mimeType)

        if (url.startsWith("blob:", ignoreCase = true)) {
            val activeTabId = tabId ?: return
            val origin = TabManager.extractOrigin(view.url.orEmpty())
            val grant = bridgeTokenRegistry.issueToken(
                tabId = activeTabId,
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
                        tabId = activeTabId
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
            view.url?.takeIf { it.isHttpOrHttpsUrl() }?.let { headers["Referer"] = it }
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
            gmBridgeHandler.promptInstallUserScriptFromUrl(url) {
                dialogsCoordinator.showDownloadChoiceDialog(
                    url = url,
                    fileName = fileName,
                    mimeType = mimeType,
                    contentLength = contentLength,
                    headers = headers
                )
            }
            return
        }

        dialogsCoordinator.showDownloadChoiceDialog(
            url = url,
            fileName = fileName,
            mimeType = mimeType,
            contentLength = contentLength,
            headers = headers
        )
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
            readModeController.onNavigationStarted(tabId, url)
            dialogsCoordinator.clearTranslatedTab(tabId)
            if (tabId == adMarkingController.activeTabId) {
                adMarkingController.exit(runJsCleanup = false)
            }
        }
        tabManager.onPageStarted(view, url)
        tabManager.syncClipboardModeForWebView(view, url)
        if (!tabManager.isActiveWebView(view)) return
        if (::webPromptCoordinator.isInitialized) webPromptCoordinator.dismissFloatingPrompt(force = false)
        omniboxController.hidePageInfoPanel()
        isPageLoading = !InternalPageRoutes.isHomeUrl(url)
        val showProgress = isPageLoading && !isInPictureInPictureMode && customFullscreenView == null
        binding.loadProgressBar.visibility = if (showProgress) View.VISIBLE else View.GONE
        renderSniffQuickButton()
        omniboxController.updateAddressText(url)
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
            gmBridgeHandler.promptInstallUserScriptFromUrl(url)
        }
    }

    override fun onPageCommitVisible(view: HoshimiWebView, url: String) {
        tabManager.onPageCommitVisible(view, url)
        tabManager.syncClipboardModeForWebView(view, url)
        adMarkingController.injectCosmeticIfEnabled(view, url)
        if (!tabManager.isActiveWebView(view)) return
        updateNavButtons()
    }

    override fun onPageFinished(view: HoshimiWebView, url: String) {
        tabManager.onPageFinished(view, url)
        adMarkingController.injectCosmeticIfEnabled(view, url)
        if (!InternalPageRoutes.isInternalUrl(url) && !tabManager.isTabIncognito(tabManager.findTabIdForWebView(view).orEmpty())) {
            lifecycleScope.launch {
                faviconCache.fetchFallbackIfMissing(url)
            }
        }
        if (!tabManager.isActiveWebView(view)) return
        isPageLoading = false
        binding.loadProgressBar.visibility = View.GONE
        omniboxController.updateAddressText(url)
        omniboxController.updateAddressBarIcons(url)
        updateNavButtons()
        scheduleActiveThumbnailCapture(view)
        val tabId = tabManager.findTabIdForWebView(view)
        if (tabId != null && !InternalPageRoutes.isInternalUrl(url)) {
            readModeController.tryAutoContinueOnPageFinished(
                tabId = tabId,
                webView = view,
                url = url,
                prefs = currentReadModePrefs(),
                bridgeToken = tabManager.pageHelperTokenForTab(tabId),
                nativeInterfaceName = BridgeBootstrapScript.NATIVE_INTERFACE_NAME
            ) {
                if (tabManager.isActiveWebView(view)) {
                    omniboxController.updateAddressBarIcons(url)
                }
            }
            readModeController.detectReadability(tabId, view, url) {
                if (tabManager.isActiveWebView(view)) {
                    omniboxController.updateAddressBarIcons(url)
                }
            }
        }
        if (tabId != null && !InternalPageRoutes.isInternalUrl(url) && !dialogsCoordinator.isUrlTranslated(tabId, url)) {
            val effective = siteConfigRepository.resolveForUrl(url, globalSettings)
            if (effective.autoTranslate) {
                dialogsCoordinator.runProgressiveTranslation(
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

        if (WebPageErrorPolicy.shouldShowCustomErrorPage(url, errorCode, description)) {
            tabManager.loadErrorInActiveTab(url, errorCode, description)
        }
    }

    override fun onSslError(
        view: HoshimiWebView,
        handler: android.webkit.SslErrorHandler,
        error: android.net.http.SslError
    ): Boolean = dialogsCoordinator.handleSslError(view, handler, error)

    override fun onHttpAuthRequest(
        view: HoshimiWebView,
        handler: HttpAuthHandler,
        host: String,
        realm: String
    ): Boolean = if (::webPromptCoordinator.isInitialized) {
        webPromptCoordinator.handleHttpAuth(view, handler, host, realm)
    } else {
        false
    }

    override fun onCrossOriginRedirectRequested(
        view: HoshimiWebView,
        targetUri: Uri,
        sourceUrl: String
    ): Boolean = if (::webPromptCoordinator.isInitialized) {
        webPromptCoordinator.handleCrossOriginRedirect(view, targetUri, sourceUrl)
    } else {
        false
    }

    override fun onExternalSchemeRequested(
        view: HoshimiWebView?,
        currentPageUrl: String,
        uri: Uri,
        isForMainFrame: Boolean,
        hasGesture: Boolean
    ): Boolean = if (::webPromptCoordinator.isInitialized) {
        webPromptCoordinator.handleExternalScheme(
            view = view,
            currentPageUrl = currentPageUrl,
            uri = uri,
            isForMainFrame = isForMainFrame,
            hasGesture = hasGesture
        )
    } else {
        true
    }

    override fun onShowFileChooser(
        view: HoshimiWebView,
        filePathCallback: ValueCallback<Array<Uri>>,
        fileChooserParams: WebChromeClient.FileChooserParams?
    ): Boolean {
        pendingFilePathCallback?.onReceiveValue(null)
        pendingFilePathCallback = filePathCallback
        val allowMultiple = fileChooserParams?.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
        val chooserIntent = io.github.daisukikaffuchino.hoshimi.webview.WebFileChooserHelper.buildChooserIntent(
            acceptTypes = fileChooserParams?.acceptTypes,
            allowMultiple = allowMultiple
        )
        return runCatching {
            fileChooserLauncher.launch(chooserIntent)
            true
        }.getOrElse {
            pendingFilePathCallback?.onReceiveValue(null)
            pendingFilePathCallback = null
            Toast.makeText(this, R.string.file_chooser_unavailable_toast, Toast.LENGTH_SHORT).show()
            true
        }
    }

    override fun onJsAlert(
        view: HoshimiWebView,
        url: String,
        message: String,
        result: JsResult
    ): Boolean = if (::webPromptCoordinator.isInitialized) {
        webPromptCoordinator.handleJsAlert(view, url, message, result)
    } else {
        false
    }

    override fun onJsConfirm(
        view: HoshimiWebView,
        url: String,
        message: String,
        result: JsResult
    ): Boolean = if (::webPromptCoordinator.isInitialized) {
        webPromptCoordinator.handleJsConfirm(view, url, message, result)
    } else {
        false
    }

    override fun onJsPrompt(
        view: HoshimiWebView,
        url: String,
        message: String,
        defaultValue: String,
        result: JsPromptResult
    ): Boolean = if (::webPromptCoordinator.isInitialized) {
        webPromptCoordinator.handleJsPrompt(view, url, message, defaultValue, result)
    } else {
        false
    }

    override fun onJsBeforeUnload(
        view: HoshimiWebView,
        url: String,
        message: String,
        result: JsResult
    ): Boolean = if (::webPromptCoordinator.isInitialized) {
        webPromptCoordinator.handleJsBeforeUnload(view, url, message, result)
    } else {
        false
    }

    override fun onGeolocationPermissionRequest(
        origin: String?,
        callback: GeolocationPermissions.Callback,
        shouldPrompt: Boolean
    ): Boolean = if (::webPromptCoordinator.isInitialized) {
        webPromptCoordinator.handleGeolocationRequest(origin, callback, shouldPrompt)
    } else {
        false
    }

    override fun onMediaPermissionRequest(
        request: PermissionRequest,
        autoAllowResources: List<String>,
        askResources: List<String>
    ): Boolean = if (::webPromptCoordinator.isInitialized) {
        webPromptCoordinator.handleMediaPermissionRequest(request, autoAllowResources, askResources)
    } else {
        false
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
            omniboxController.updateAddressBarIcons(currentPageUrl())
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
            omniboxController.updateAddressText(currentPageUrl())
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
        tabManager.openNewTab(
            url,
            isIncognito = isIncognito,
            activate = true,
            insertAfterActive = true
        )
        syncActiveTabChrome()
    }

    override fun onEnterFullscreen(view: View, callback: WebChromeClient.CustomViewCallback) {
        if (customFullscreenView != null) {
            callback.onCustomViewHidden()
            return
        }
        customFullscreenView = view
        customViewCallback = callback
        omniboxController.hidePageInfoPanel()
        hideMenuOverlay()
        hideTabSwitcher()
        adMarkingController.exit()
        closeFindBar()
        omniboxController.clearAddressBarFocus()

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
            onExternalPlayerRequested = { openActiveFullscreenVideoExternally() },
            onPipRequested = {
                if (supportsPictureInPicture()) {
                    runCatching {
                        enterPictureInPictureMode(buildPictureInPictureParams(autoEnter = true))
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
        binding.fullscreenContainer.post {
            if (!isDestroyed && !isFinishing && customFullscreenView != null) {
                updatePictureInPictureParams(autoEnter = true)
            }
        }
        binding.browserContent.visibility = View.GONE
        binding.readAloudBar.visibility = View.GONE
        binding.readAloudTopDivider.visibility = View.GONE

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
        updatePictureInPictureParams(autoEnter = false)
        val cb = customViewCallback
        customViewCallback = null
        runCatching { cb?.onCustomViewHidden() }

        omniboxController.updateTopBarMode(currentPageUrl())
        renderReadAloudBar(ReadAloudService.uiState.value)
        applyConfiguredScreenOrientation(globalSettings.screenOrientationMode)
        applyBrowserFullscreenState()
    }

    private fun openActiveFullscreenVideoExternally() {
        val wv = tabManager.activeWebView()
        val tabId = tabManager.activeTab()?.id
        if (wv == null || wv.isDestroyedSafely) {
            Toast.makeText(this, R.string.video_external_player_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        VideoPlaybackBridge.queryVideoSourceUrl(wv) { directUrl ->
            if (isFinishing || isDestroyed) return@queryVideoSourceUrl
            val resolvedUrl = directUrl ?: tabId?.let { id ->
                mediaSniffer.getForTab(id).firstOrNull {
                    it.mediaType.startsWith("video/") || it.extension == "m3u8" || it.extension == "mpd"
                }?.url
            }
            if (resolvedUrl.isNullOrBlank() || !resolvedUrl.isHttpOrHttpsUrl()) {
                Toast.makeText(this, R.string.video_external_player_unavailable, Toast.LENGTH_SHORT).show()
                return@queryVideoSourceUrl
            }
            VideoPlaybackBridge.pauseActiveVideo(wv)
            exitFullscreenIfActive()
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(resolvedUrl), VideoPlaybackBridge.inferVideoMimeType(resolvedUrl))
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val launched = runCatching {
                startActivity(Intent.createChooser(intent, getString(R.string.video_external_player_title)))
                true
            }.getOrDefault(false)
            if (!launched) {
                Toast.makeText(this, R.string.video_external_player_no_app, Toast.LENGTH_SHORT).show()
            }
        }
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
    }
}
