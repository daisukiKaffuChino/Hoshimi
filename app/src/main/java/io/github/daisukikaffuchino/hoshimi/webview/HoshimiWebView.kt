package io.github.daisukikaffuchino.hoshimi.webview

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.util.AttributeSet
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.content.ContextCompat
import androidx.webkit.ScriptHandler
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.internal.InternalPageRoutes
import io.github.daisukikaffuchino.hoshimi.routing.isHttpOrHttpsUrl

/**
 * Core browser WebView component configured with hardened defaults and safe destruction.
 */
class HoshimiWebView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.webViewStyle
) : WebView(context, attrs, defStyleAttr) {

    val defaultMobileUserAgent: String

    var lastRequestedUrl: String = ""
        private set

    var isDestroyedSafely: Boolean = false
        private set

    @Volatile
    var defaultPrivacyHeaders: Map<String, String> = emptyMap()

    private var privacyScriptHandler: ScriptHandler? = null
    private var appliedPrivacyFlags: Int = -1
    private var fallbackPrivacyScript: String? = null

    init {
        defaultMobileUserAgent = settings.userAgentString.orEmpty()
        configureDefaultSettings()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureDefaultSettings() {
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = true
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            allowFileAccess = false
            allowContentAccess = true
            safeBrowsingEnabled = true
        }
        isFocusable = true
        isFocusableInTouchMode = true
        setBackgroundColor(ContextCompat.getColor(context, R.color.md_theme_surface))
        configureThemeDarkening()
    }

    @Suppress("DEPRECATION")
    private fun configureThemeDarkening() {
        applyWebDarkening(forceWebDark = false)
    }

    @Suppress("DEPRECATION")
    fun applyWebDarkening(forceWebDark: Boolean) {
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
                WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, forceWebDark)
            }
        } else {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK_STRATEGY)) {
                WebSettingsCompat.setForceDarkStrategy(
                    settings,
                    if (forceWebDark) {
                        WebSettingsCompat.DARK_STRATEGY_PREFER_WEB_THEME_OVER_USER_AGENT_DARKENING
                    } else {
                        WebSettingsCompat.DARK_STRATEGY_WEB_THEME_DARKENING_ONLY
                    }
                )
            }
            if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
                WebSettingsCompat.setForceDark(
                    settings,
                    if (forceWebDark || isDark) WebSettingsCompat.FORCE_DARK_ON else WebSettingsCompat.FORCE_DARK_OFF
                )
            }
        }
    }

    override fun loadUrl(url: String) {
        if (isDestroyedSafely) return
        lastRequestedUrl = url
        val headers = defaultPrivacyHeaders
        if (headers.isNotEmpty() && shouldAttachPrivacyHeaders(url)) {
            super.loadUrl(url, LinkedHashMap(headers))
        } else {
            super.loadUrl(url)
        }
    }

    override fun loadUrl(url: String, additionalHttpHeaders: MutableMap<String, String>) {
        if (isDestroyedSafely) return
        lastRequestedUrl = url
        val headers = defaultPrivacyHeaders
        if (headers.isNotEmpty() && shouldAttachPrivacyHeaders(url)) {
            val merged = LinkedHashMap<String, String>(headers.size + additionalHttpHeaders.size)
            merged.putAll(headers)
            merged.putAll(additionalHttpHeaders)
            super.loadUrl(url, merged)
        } else {
            super.loadUrl(url, additionalHttpHeaders)
        }
    }

    private fun shouldAttachPrivacyHeaders(url: String): Boolean =
        url.isHttpOrHttpsUrl() && !InternalPageRoutes.isInternalUrl(url)

    fun recordCurrentUrl(url: String?) {
        if (!url.isNullOrBlank()) {
            lastRequestedUrl = url
        }
    }

    @SuppressLint("RequiresFeature")
    fun syncPrivacyAndAdvancedSettings(
        doNotTrack: Boolean,
        disableWebRtc: Boolean,
        globalPrivacyControl: Boolean,
        forceZoom: Boolean
    ) {
        if (isDestroyedSafely) return
        val flags = (if (doNotTrack) 1 else 0) or
            (if (disableWebRtc) 2 else 0) or
            (if (globalPrivacyControl) 4 else 0) or
            (if (forceZoom) 8 else 0)
        if (appliedPrivacyFlags == flags) return
        clearPrivacyScript()
        appliedPrivacyFlags = flags
        defaultPrivacyHeaders = buildMap {
            if (doNotTrack) put("DNT", "1")
            if (globalPrivacyControl) put("Sec-GPC", "1")
        }
        if (flags == 0) return
        val script = WebPageInjectedScripts.buildPrivacyAndAdvancedScript(
            doNotTrack = doNotTrack,
            disableWebRtc = disableWebRtc,
            globalPrivacyControl = globalPrivacyControl,
            forceZoom = forceZoom
        ) ?: return
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            privacyScriptHandler = runCatching {
                WebViewCompat.addDocumentStartJavaScript(this, script, setOf("*"))
            }.getOrNull()
        } else {
            fallbackPrivacyScript = script
        }
    }

    /**
     * Evaluates the privacy/advanced helper script on `onPageCommitVisible` / `onPageStarted`
     * when the system WebView does not support `DOCUMENT_START_SCRIPT`.
     */
    fun evaluateFallbackPrivacyScriptIfNeeded(url: String?) {
        if (isDestroyedSafely) return
        val script = fallbackPrivacyScript ?: return
        if (!url.isNullOrBlank() && !InternalPageRoutes.isInternalUrl(url)) {
            evaluateJavascript(script, null)
        }
    }

    fun clearPrivacyScript() {
        runCatching { privacyScriptHandler?.remove() }
        privacyScriptHandler = null
        fallbackPrivacyScript = null
        appliedPrivacyFlags = -1
    }

    fun destroySafely() {
        if (isDestroyedSafely) return
        isDestroyedSafely = true
        clearPrivacyScript()
        runCatching { stopLoading() }
        runCatching { webChromeClient = null }
        runCatching { webViewClient = NoOpSafeWebViewClient }
        (parent as? ViewGroup)?.removeView(this)
        runCatching { destroy() }
    }
}

internal object NoOpSafeWebViewClient : WebViewClient() {
    override fun onRenderProcessGone(
        view: WebView?,
        detail: RenderProcessGoneDetail?
    ): Boolean = true
}
