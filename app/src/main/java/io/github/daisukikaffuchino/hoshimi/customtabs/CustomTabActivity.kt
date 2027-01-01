package io.github.daisukikaffuchino.hoshimi.customtabs

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.view.View
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.adblock.AdBlockManager
import io.github.daisukikaffuchino.hoshimi.adblock.AdBlockResourceType
import io.github.daisukikaffuchino.hoshimi.adblock.AdBlockRuleEngine
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot
import io.github.daisukikaffuchino.hoshimi.databinding.ActivityCustomTabBinding
import io.github.daisukikaffuchino.hoshimi.routing.ShellIntents
import io.github.daisukikaffuchino.hoshimi.ui.SafeSystemLaunch
import io.github.daisukikaffuchino.hoshimi.ui.applySystemBarInsets
import io.github.daisukikaffuchino.hoshimi.ui.enableEdgeToEdgeAndSyncBars
import io.github.daisukikaffuchino.hoshimi.ui.isNightModeActive
import io.github.daisukikaffuchino.hoshimi.ui.syncEdgeToEdgeSystemBars
import io.github.daisukikaffuchino.hoshimi.webview.HoshimiWebView
import io.github.daisukikaffuchino.hoshimi.webview.WebFileChooserHelper
import io.github.daisukikaffuchino.hoshimi.webview.WebPageInjectedScripts
import android.view.ViewGroup
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Lightweight Custom Tabs viewer Activity (`FragmentActivity`, zero AppCompat).
 * Applies caller toolbar color, ad-blocking, predictive back, and one-tap handoff to [ShellActivity].
 */
@AndroidEntryPoint
class CustomTabActivity : FragmentActivity() {

    @Inject
    lateinit var adBlockManager: AdBlockManager

    @Inject
    lateinit var preferences: BrowserPreferences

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
    private var adBlockEnabled: Boolean = true
    @Volatile
    private var ignoreSslErrors: Boolean = false
    private var latestSettings: BrowserSettingsSnapshot = BrowserSettingsSnapshot()
    private var privacyScriptHandler: ScriptHandler? = null
    private var appliedPrivacyFlags: Int = -1
    private var pendingInitialUrl: String? = null
    private val renderCrashGuard = io.github.daisukikaffuchino.hoshimi.webview.RenderCrashGuard()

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
                    adBlockEnabled = settings.adBlockEnabled
                    ignoreSslErrors = settings.ignoreSslErrors
                    webView?.let { syncPrivacySettingsToWebView(it, settings) }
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
        clearPrivacyScript()
        pendingFilePathCallback?.onReceiveValue(null)
        pendingFilePathCallback = null
        webView?.let { wv ->
            binding.customTabWebContainer.removeView(wv)
            wv.destroy()
        }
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
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView?.canGoBack() == true) {
                    webView?.goBack()
                } else {
                    finish()
                }
            }
        })
    }

    private fun mountWebView() {
        val wv = HoshimiWebView(this)
        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): android.webkit.WebResourceResponse? {
                if (request != null && !request.isForMainFrame && adBlockEnabled) {
                    val reqUrl = request.url?.toString().orEmpty()
                    if (reqUrl.isNotEmpty()) {
                        val headers = request.requestHeaders
                        val resourceType = AdBlockRuleEngine.inferResourceType(
                            urlLower = reqUrl.lowercase(),
                            acceptHeader = headerIgnoreCase(headers, "Accept"),
                            requestedWithHeader = headerIgnoreCase(headers, "X-Requested-With"),
                            secFetchDest = headerIgnoreCase(headers, "Sec-Fetch-Dest")
                        )
                        if (adBlockManager.shouldBlockRequest(reqUrl, currentUrl, tabId = null, resourceType = resourceType)) {
                            return adBlockManager.createEmptyBlockedResponse(
                                isImage = resourceType == AdBlockResourceType.IMAGE
                            )
                        }
                    }
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                val resolved = url.orEmpty()
                if (resolved.isNotBlank()) {
                    currentUrl = resolved
                    binding.customTabSubtitle.text = Uri.parse(resolved).host ?: resolved
                }
                binding.customTabProgress.visibility = View.GONE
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
                    runCatching {
                        startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
                    }
                }
                return true
            }

            override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: SslError?
            ) {
                if (handler == null) return
                if (ignoreSslErrors) {
                    handler.proceed()
                } else {
                    handler.cancel()
                }
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?
            ): Boolean {
                clearPrivacyScript()
                binding.customTabWebContainer.removeAllViews()
                runCatching { view?.destroy() }
                webView = null
                if (isFinishing || isDestroyed) return true
                if (renderCrashGuard.onRendererGone(currentUrl) !=
                    io.github.daisukikaffuchino.hoshimi.webview.RenderRecoveryAction.AUTO_RELOAD
                ) {
                    Toast.makeText(this@CustomTabActivity, R.string.renderer_crash_banner_title, Toast.LENGTH_SHORT).show()
                    finish()
                    return true
                }
                mountWebView()
                webView?.let { syncPrivacySettingsToWebView(it, latestSettings) }
                if (currentUrl.isNotBlank()) webView?.loadUrl(currentUrl)
                return true
            }
        }
        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                binding.customTabProgress.progress = newProgress
                binding.customTabProgress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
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

    @SuppressLint("RequiresFeature")
    private fun syncPrivacySettingsToWebView(wv: HoshimiWebView, settings: BrowserSettingsSnapshot) {
        val flags = (if (settings.doNotTrack) 1 else 0) or
            (if (settings.disableWebRtc) 2 else 0) or
            (if (settings.globalPrivacyControl) 4 else 0) or
            (if (settings.forceZoom) 8 else 0)
        if (appliedPrivacyFlags == flags) return
        clearPrivacyScript()
        appliedPrivacyFlags = flags
        wv.defaultPrivacyHeaders = buildMap {
            if (settings.doNotTrack) put("DNT", "1")
            if (settings.globalPrivacyControl) put("Sec-GPC", "1")
        }
        if (flags == 0) return
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        val script = WebPageInjectedScripts.buildPrivacyAndAdvancedScript(
            doNotTrack = settings.doNotTrack,
            disableWebRtc = settings.disableWebRtc,
            globalPrivacyControl = settings.globalPrivacyControl,
            forceZoom = settings.forceZoom
        ) ?: return
        privacyScriptHandler = runCatching {
            WebViewCompat.addDocumentStartJavaScript(wv, script, setOf("*"))
        }.getOrNull()
    }

    private fun clearPrivacyScript() {
        runCatching { privacyScriptHandler?.remove() }
        privacyScriptHandler = null
        appliedPrivacyFlags = -1
    }

    private fun loadUrl(url: String) {
        currentUrl = url
        binding.customTabTitle.text = url
        binding.customTabSubtitle.text = Uri.parse(url).host ?: url
        webView?.loadUrl(url)
    }

    private fun headerIgnoreCase(headers: Map<String, String>?, name: String): String? {
        if (headers.isNullOrEmpty()) return null
        headers[name]?.let { return it }
        return headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
    }

    companion object {
        fun isCustomTabIntent(intent: Intent?): Boolean =
            intent != null && intent.hasExtra(CustomTabsIntent.EXTRA_SESSION)

        fun createIntent(context: Context, url: String, toolbarColor: Int? = null): Intent =
            Intent(context, CustomTabActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = Uri.parse(url)
                if (toolbarColor != null) {
                    putExtra(CustomTabsIntent.EXTRA_TOOLBAR_COLOR, toolbarColor)
                }
            }
    }
}
