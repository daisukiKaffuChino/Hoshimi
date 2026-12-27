package io.github.daisukikaffuchino.hoshimi.webview

import android.graphics.Bitmap
import android.os.Message
import android.view.View
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebView
import io.github.daisukikaffuchino.hoshimi.site.EffectiveSiteConfig

interface HoshimiChromeCallbacks {
    fun onProgressChanged(view: HoshimiWebView, progress: Int)
    fun onReceivedTitle(view: HoshimiWebView, title: String)
    fun onReceivedIcon(view: HoshimiWebView, icon: Bitmap)
    fun onEnterFullscreen(view: View, callback: WebChromeClient.CustomViewCallback)
    fun onExitFullscreen()
    fun onCreateNewWindow(url: String, isIncognito: Boolean) {}
}

class HoshimiWebChromeClient(
    private val callbacks: HoshimiChromeCallbacks,
    private val siteConfigProvider: (String?) -> EffectiveSiteConfig? = { null }
) : WebChromeClient() {

    override fun onProgressChanged(view: WebView?, newProgress: Int) {
        val hoshimiView = view as? HoshimiWebView ?: return
        callbacks.onProgressChanged(hoshimiView, newProgress.coerceIn(0, 100))
    }

    override fun onReceivedTitle(view: WebView?, title: String?) {
        val hoshimiView = view as? HoshimiWebView ?: return
        val safeTitle = title?.trim().orEmpty()
        if (safeTitle.isNotEmpty()) {
            callbacks.onReceivedTitle(hoshimiView, safeTitle)
        }
    }

    override fun onReceivedIcon(view: WebView?, icon: Bitmap?) {
        val hoshimiView = view as? HoshimiWebView ?: return
        if (icon != null) {
            callbacks.onReceivedIcon(hoshimiView, icon)
        }
    }

    override fun onGeolocationPermissionsShowPrompt(
        origin: String?,
        callback: GeolocationPermissions.Callback?
    ) {
        if (callback == null) return
        val allow = siteConfigProvider(origin)?.location == true
        callback.invoke(origin, allow, false)
    }

    override fun onPermissionRequest(request: PermissionRequest?) {
        if (request == null) return
        val origin = request.origin?.toString()
        val config = siteConfigProvider(origin)
        if (config == null) {
            request.deny()
            return
        }
        val granted = request.resources.filter { resource ->
            when (resource) {
                PermissionRequest.RESOURCE_VIDEO_CAPTURE -> config.camera
                PermissionRequest.RESOURCE_AUDIO_CAPTURE -> config.microphone
                else -> false
            }
        }
        if (granted.isNotEmpty()) {
            request.grant(granted.toTypedArray())
        } else {
            request.deny()
        }
    }

    override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
        if (view != null && callback != null) {
            callbacks.onEnterFullscreen(view, callback)
        }
    }

    override fun onHideCustomView() {
        callbacks.onExitFullscreen()
    }

    override fun onCreateWindow(
        view: WebView?,
        isDialog: Boolean,
        isUserGesture: Boolean,
        resultMsg: Message?
    ): Boolean {
        if (!isUserGesture) return false
        val hit = view?.hitTestResult
        val targetUrl = hit?.extra?.takeIf {
            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
        }
        if (targetUrl != null) {
            callbacks.onCreateNewWindow(targetUrl, false)
            return true
        }
        val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
        val opener = view ?: return false
        val tempWebView = WebView(opener.context)
        tempWebView.webViewClient = object : android.webkit.WebViewClient() {
            override fun shouldOverrideUrlLoading(
                v: WebView?,
                request: android.webkit.WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString().orEmpty()
                if (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)) {
                    callbacks.onCreateNewWindow(url, false)
                }
                runCatching { v?.destroy() }
                return true
            }
        }
        transport.webView = tempWebView
        resultMsg.sendToTarget()
        return true
    }
}
