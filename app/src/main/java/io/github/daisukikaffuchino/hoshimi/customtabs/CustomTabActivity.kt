package io.github.daisukikaffuchino.hoshimi.customtabs

import android.annotation.SuppressLint
import androidx.activity.addCallback

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.adblock.AdBlockManager
import io.github.daisukikaffuchino.hoshimi.adblock.AdBlockRuleEngine
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot
import io.github.daisukikaffuchino.hoshimi.databinding.ActivityCustomTabBinding
import io.github.daisukikaffuchino.hoshimi.routing.ShellIntents
import io.github.daisukikaffuchino.hoshimi.site.SiteConfigApplier
import io.github.daisukikaffuchino.hoshimi.site.SiteConfigRepository
import io.github.daisukikaffuchino.hoshimi.ui.SafeSystemLaunch
import io.github.daisukikaffuchino.hoshimi.ui.applySystemBarInsets
import io.github.daisukikaffuchino.hoshimi.ui.enableEdgeToEdgeAndSyncBars
import io.github.daisukikaffuchino.hoshimi.ui.isNightModeActive
import io.github.daisukikaffuchino.hoshimi.ui.syncEdgeToEdgeSystemBars
import io.github.daisukikaffuchino.hoshimi.webview.HoshimiWebView
import io.github.daisukikaffuchino.hoshimi.webview.RenderCrashGuard
import io.github.daisukikaffuchino.hoshimi.webview.RenderRecoveryAction
import io.github.daisukikaffuchino.hoshimi.webview.SslErrorSessionStore
import io.github.daisukikaffuchino.hoshimi.webview.WebFileChooserHelper
import kotlinx.coroutines.launch
import javax.inject.Inject
import androidx.core.net.toUri
import androidx.core.view.isVisible

/**
 * Lightweight Custom Tabs viewer Activity (`FragmentActivity`, zero AppCompat).
 * Shares subresource ad-blocking, per-site configuration, SSL session decisions, and
 * privacy/advanced script injection with the main browser shell.
 */
@AndroidEntryPoint
class CustomTabActivity : FragmentActivity() {

    @Inject
    lateinit var adBlockManager: AdBlockManager

    @Inject
    lateinit var preferences: BrowserPreferences

    @Inject
    lateinit var siteConfigRepository: SiteConfigRepository

    @Inject
    lateinit var sslErrorSessionStore: SslErrorSessionStore

    private lateinit var binding: ActivityCustomTabBinding
    private var webView: HoshimiWebView? = null
    private var pendingFilePathCallback: ValueCallback<Array<Uri>>? = null
    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = pendingFilePathCallback
        pendingFilePathCallback = null
        callback?.onReceiveValue(WebFileChooserHelper.extractResultUris(result.resultCode, result.data))
    }
    @Volatile
    private var currentUrl: String = ""
    @Volatile
    private var latestSettings: BrowserSettingsSnapshot = BrowserSettingsSnapshot()
    private var pendingInitialUrl: String? = null
    private val renderCrashGuard = RenderCrashGuard()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCustomTabBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applyToolbarColorFromIntent(intent)
        enableEdgeToEdgeAndSyncBars(
            lightStatusBars = resolveLightStatusBars(),
            lightNavigationBars = !isNightModeActive()
        )
        binding.customTabRoot.applySystemBarInsets(
            headerView = binding.customTabToolbar,
            contentView = binding.customTabWebContainer,
            includeIme = true
        )
        setupControls()
        setupBackHandler()
        mountWebView()

        val initialUrl = intent?.dataString.orEmpty().trim()
        if (initialUrl.isEmpty()) {
            finish()
            return
        }
        pendingInitialUrl = initialUrl
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                preferences.settingsFlow.collect { settings ->
                    latestSettings = settings
                    webView?.let { syncSettingsToWebView(it, currentUrl.ifBlank { initialUrl }, settings) }
                    pendingInitialUrl?.let { url ->
                        pendingInitialUrl = null
                        loadUrl(url)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyToolbarColorFromIntent(intent)
        intent.dataString?.trim()?.takeIf { it.isNotEmpty() }?.let { url ->
            pendingInitialUrl = null
            loadUrl(url)
        }
    }

    override fun onDestroy() {
        pendingFilePathCallback?.onReceiveValue(null)
        pendingFilePathCallback = null
        webView?.destroySafely()
        webView = null
        super.onDestroy()
    }

    private fun resolveLightStatusBars(): Boolean {
        if (intent?.hasExtra(CustomTabsIntent.EXTRA_TOOLBAR_COLOR) == true) {
            val bg = intent.getIntExtra(CustomTabsIntent.EXTRA_TOOLBAR_COLOR, Color.TRANSPARENT)
            if (bg != Color.TRANSPARENT) {
                val luminance = (0.299 * Color.red(bg) + 0.587 * Color.green(bg) + 0.114 * Color.blue(bg)) / 255.0
                return luminance > 0.55
            }
        }
        return !isNightModeActive()
    }

    private fun applyToolbarColorFromIntent(incoming: Intent?) {
        if (incoming?.hasExtra(CustomTabsIntent.EXTRA_TOOLBAR_COLOR) == true) {
            val bg = incoming.getIntExtra(CustomTabsIntent.EXTRA_TOOLBAR_COLOR, Color.TRANSPARENT)
            if (bg != Color.TRANSPARENT) {
                binding.customTabToolbar.setBackgroundColor(bg)
                val luminance = (0.299 * Color.red(bg) + 0.587 * Color.green(bg) + 0.114 * Color.blue(bg)) / 255.0
                val fg = if (luminance > 0.55) Color.BLACK else Color.WHITE
                val fgTint = ColorStateList.valueOf(fg)
                binding.customTabTitle.setTextColor(fg)
                binding.customTabSubtitle.setTextColor(fg)
                binding.customTabCloseButton.imageTintList = fgTint
                binding.customTabShareButton.imageTintList = fgTint
                binding.customTabOpenBrowserButton.imageTintList = fgTint
                syncEdgeToEdgeSystemBars(
                    lightStatusBars = luminance > 0.55,
                    lightNavigationBars = !isNightModeActive()
                )
            }
        }
    }

    private fun setupControls() {
        binding.customTabCloseButton.setOnClickListener { finish() }
        binding.customTabShareButton.setOnClickListener {
            if (currentUrl.isNotBlank()) {
                SafeSystemLaunch.shareTextSafely(this, currentUrl, getString(R.string.custom_tab_share))
            }
        }
        binding.customTabOpenBrowserButton.setOnClickListener {
            if (currentUrl.isNotBlank()) {
                startActivity(ShellIntents.openUrl(this, currentUrl, newTab = true, source = "custom_tab"))
                finish()
            }
        }
    }

    private fun setupBackHandler() {
        onBackPressedDispatcher.addCallback(this) {
            if (webView?.canGoBack() == true) {
                webView?.goBack()
            } else {
                finish()
            }
        }
    }

    private fun mountWebView() {
        val wv = HoshimiWebView(this)
        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                if (request != null && !request.isForMainFrame) {
                    val reqUrl = request.url?.toString().orEmpty()
                    if (reqUrl.isNotEmpty()) {
                        val settings = latestSettings
                        val effective = siteConfigRepository.resolveForUrl(currentUrl, settings)
                        val resourceType = AdBlockRuleEngine.inferResourceTypeFromHeaders(
                            urlString = reqUrl,
                            headers = request.requestHeaders
                        )
                        adBlockManager.interceptSubresourceIfBlocked(
                            requestUrl = reqUrl,
                            resourceType = resourceType,
                            pageUrl = currentUrl,
                            siteAdBlockEnabled = effective.adBlock
                        )?.let { return it }
                    }
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                val resolved = url.orEmpty()
                if (resolved.isNotBlank()) {
                    currentUrl = resolved
                    (view as? HoshimiWebView)?.let { syncSettingsToWebView(it, resolved, latestSettings) }
                }
            }

            override fun onPageCommitVisible(view: WebView?, url: String?) {
                super.onPageCommitVisible(view, url)
                (view as? HoshimiWebView)?.evaluateFallbackPrivacyScriptIfNeeded(url)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                val resolved = url.orEmpty()
                if (resolved.isNotBlank()) {
                    currentUrl = resolved
                    binding.customTabSubtitle.text = resolved.toUri().host ?: resolved
                }
                binding.customTabProgress.isVisible = false
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val uri = request?.url ?: return false
                val scheme = uri.scheme?.lowercase().orEmpty()
                if (scheme == "http" || scheme == "https" || scheme == "about" || scheme == "blob") {
                    return false
                }
                if (scheme == "tel" || scheme == "mailto" || scheme == "sms") {
                    SafeSystemLaunch.startActivitySafely(
                        this@CustomTabActivity,
                        Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
                    )
                }
                return true
            }

            // Proceeds only when the user explicitly enabled ignoreSslErrors or confirmed the host for this session.
            @SuppressLint("WebViewClientOnReceivedSslError")
            override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: SslError?
            ) {
                if (handler == null) return
                if (latestSettings.ignoreSslErrors) {
                    handler.proceed()
                    return
                }
                val errorHost = SslErrorSessionStore.extractHost(error?.url)
                if (errorHost.isNotEmpty() &&
                    sslErrorSessionStore.getDecision(errorHost) == SslErrorSessionStore.SslSessionDecision.PROCEED
                ) {
                    handler.proceed()
                    return
                }
                handler.cancel()
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?
            ): Boolean {
                (view as? HoshimiWebView)?.destroySafely() ?: run {
                    binding.customTabWebContainer.removeAllViews()
                    runCatching { view?.destroy() }
                }
                webView = null
                if (isFinishing || isDestroyed) return true
                if (renderCrashGuard.onRendererGone(currentUrl) != RenderRecoveryAction.AUTO_RELOAD) {
                    Toast.makeText(this@CustomTabActivity, R.string.renderer_crash_banner_title, Toast.LENGTH_SHORT).show()
                    finish()
                    return true
                }
                mountWebView()
                webView?.let { syncSettingsToWebView(it, currentUrl, latestSettings) }
                if (currentUrl.isNotBlank()) webView?.loadUrl(currentUrl)
                return true
            }
        }
        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                binding.customTabProgress.progress = newProgress
                binding.customTabProgress.isVisible = newProgress in 1..99
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank()) binding.customTabTitle.text = title
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                val callback = filePathCallback ?: return false
                pendingFilePathCallback?.onReceiveValue(null)
                pendingFilePathCallback = callback
                val allowMultiple = fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE
                val chooserIntent = WebFileChooserHelper.buildChooserIntent(
                    acceptTypes = fileChooserParams?.acceptTypes,
                    allowMultiple = allowMultiple
                )
                return runCatching {
                    fileChooserLauncher.launch(chooserIntent)
                    true
                }.getOrElse {
                    pendingFilePathCallback?.onReceiveValue(null)
                    pendingFilePathCallback = null
                    Toast.makeText(
                        this@CustomTabActivity,
                        R.string.file_chooser_unavailable_toast,
                        Toast.LENGTH_SHORT
                    ).show()
                    true
                }
            }
        }
        binding.customTabWebContainer.addView(
            wv,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        webView = wv
    }

    private fun syncSettingsToWebView(
        wv: HoshimiWebView,
        url: String,
        settings: BrowserSettingsSnapshot
    ) {
        val effective = siteConfigRepository.resolveForUrl(url, settings)
        SiteConfigApplier.apply(
            webView = wv,
            config = effective,
            defaultMobileUserAgent = wv.defaultMobileUserAgent,
            isIncognito = false
        )
        // Custom Tab is a single-window preview container: open target="_blank" links in place.
        wv.settings.setSupportMultipleWindows(false)
        wv.applyWebDarkening(forceWebDark = settings.forceWebDark)
        wv.syncPrivacyAndAdvancedSettings(
            doNotTrack = settings.doNotTrack,
            disableWebRtc = settings.disableWebRtc,
            globalPrivacyControl = settings.globalPrivacyControl,
            forceZoom = settings.forceZoom
        )
    }

    private fun loadUrl(url: String) {
        currentUrl = url
        binding.customTabTitle.text = url
        binding.customTabSubtitle.text = url.toUri().host ?: url
        webView?.let { wv ->
            syncSettingsToWebView(wv, url, latestSettings)
            wv.loadUrl(url)
        }
    }

    companion object {
        private const val EXTRA_TOOLBAR_COLOR_OVERRIDE = "extra_toolbar_color_override"

        fun isCustomTabIntent(intent: Intent?): Boolean {
            if (intent == null) return false
            val extras = intent.extras ?: return false
            return extras.containsKey(CustomTabsIntent.EXTRA_SESSION)
        }

        fun createIntent(context: Context, url: String, toolbarColor: Int?): Intent =
            Intent(context, CustomTabActivity::class.java).apply {
                data = url.toUri()
                if (toolbarColor != null) {
                    putExtra(CustomTabsIntent.EXTRA_TOOLBAR_COLOR, toolbarColor)
                    putExtra(EXTRA_TOOLBAR_COLOR_OVERRIDE, toolbarColor)
                }
            }
    }
}
