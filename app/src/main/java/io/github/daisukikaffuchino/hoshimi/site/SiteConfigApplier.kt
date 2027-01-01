package io.github.daisukikaffuchino.hoshimi.site

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import io.github.daisukikaffuchino.hoshimi.data.model.CookiePolicy

/**
 * Applies [EffectiveSiteConfig] live to a [WebView]'s `WebSettings` and its profile-scoped
 * `CookieManager` (respecting Multi-Profile incognito isolation).
 */
object SiteConfigApplier {

    @SuppressLint("SetJavaScriptEnabled", "RequiresFeature")
    fun apply(
        webView: WebView,
        config: EffectiveSiteConfig,
        defaultMobileUserAgent: String,
        isIncognito: Boolean
    ) {
        val settings = webView.settings
        settings.javaScriptEnabled = config.javascript
        settings.loadsImagesAutomatically = config.images
        settings.blockNetworkImage = !config.images
        settings.textZoom = config.textSize.coerceIn(50, 250)
        settings.javaScriptCanOpenWindowsAutomatically = config.popups
        settings.setSupportMultipleWindows(config.popups)
        settings.userAgentString = SiteSettingsResolver.effectiveUserAgent(config, defaultMobileUserAgent)
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.cacheMode = if (isIncognito) {
            WebSettings.LOAD_NO_CACHE
        } else if (config.goBackWithoutReloading) {
            WebSettings.LOAD_DEFAULT
        } else {
            WebSettings.LOAD_NO_CACHE
        }

        // Apply Cookie policy to the WebView's own Profile CookieManager so incognito stays isolated.
        runCatching {
            val cookieManager = if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                WebViewCompat.getProfile(webView).cookieManager
            } else {
                CookieManager.getInstance()
            }
            cookieManager.setAcceptCookie(config.cookies != CookiePolicy.BLOCK)
            cookieManager.setAcceptThirdPartyCookies(webView, config.cookies == CookiePolicy.ALLOW)
        }
    }
}
