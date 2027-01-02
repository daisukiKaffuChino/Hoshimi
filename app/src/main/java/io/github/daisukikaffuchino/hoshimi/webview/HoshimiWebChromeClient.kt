package io.github.daisukikaffuchino.hoshimi.webview

import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.View
import android.webkit.GeolocationPermissions
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import io.github.daisukikaffuchino.hoshimi.data.model.SitePermissionMode
import io.github.daisukikaffuchino.hoshimi.routing.isHttpOrHttpsUrl
import io.github.daisukikaffuchino.hoshimi.site.EffectiveSiteConfig
import java.util.concurrent.atomic.AtomicBoolean

interface HoshimiChromeCallbacks {
    fun onProgressChanged(view: HoshimiWebView, progress: Int)
    fun onReceivedTitle(view: HoshimiWebView, title: String)
    fun onReceivedIcon(view: HoshimiWebView, icon: Bitmap)
    fun onEnterFullscreen(view: View, callback: WebChromeClient.CustomViewCallback)
    fun onExitFullscreen()
    fun onCreateNewWindow(url: String, isIncognito: Boolean) {}
    fun onShowFileChooser(
        view: HoshimiWebView,
        filePathCallback: ValueCallback<Array<Uri>>,
        fileChooserParams: WebChromeClient.FileChooserParams?
    ): Boolean = false
    fun onJsAlert(view: HoshimiWebView, url: String, message: String, result: JsResult): Boolean = false
    fun onJsConfirm(view: HoshimiWebView, url: String, message: String, result: JsResult): Boolean = false
    fun onJsPrompt(
        view: HoshimiWebView,
        url: String,
        message: String,
        defaultValue: String,
        result: JsPromptResult
    ): Boolean = false
    fun onJsBeforeUnload(view: HoshimiWebView, url: String, message: String, result: JsResult): Boolean = false
    fun onGeolocationPermissionRequest(
        origin: String?,
        callback: GeolocationPermissions.Callback,
        shouldPrompt: Boolean
    ): Boolean = false
    fun onMediaPermissionRequest(
        request: PermissionRequest,
        autoAllowResources: List<String>,
        askResources: List<String>
    ): Boolean = false
}

class HoshimiWebChromeClient(
    private val callbacks: HoshimiChromeCallbacks,
    private val siteConfigProvider: (String?) -> EffectiveSiteConfig? = { null },
    private val isIncognitoProvider: (WebView) -> Boolean = { false },
    private val incognitoWebViewConfigurer: (WebView) -> Unit = {}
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

    override fun onShowFileChooser(
        webView: WebView?,
        filePathCallback: ValueCallback<Array<Uri>>?,
        fileChooserParams: FileChooserParams?
    ): Boolean {
        val callback = filePathCallback ?: return false
        val hoshimiView = webView as? HoshimiWebView ?: return false
        return callbacks.onShowFileChooser(hoshimiView, callback, fileChooserParams)
    }

    override fun onJsAlert(
        view: WebView?,
        url: String?,
        message: String?,
        result: JsResult?
    ): Boolean {
        val hoshimiView = view as? HoshimiWebView ?: return false
        val jsResult = result ?: return false
        return callbacks.onJsAlert(hoshimiView, url.orEmpty(), message.orEmpty(), jsResult)
    }

    override fun onJsConfirm(
        view: WebView?,
        url: String?,
        message: String?,
        result: JsResult?
    ): Boolean {
        val hoshimiView = view as? HoshimiWebView ?: return false
        val jsResult = result ?: return false
        return callbacks.onJsConfirm(hoshimiView, url.orEmpty(), message.orEmpty(), jsResult)
    }

    override fun onJsPrompt(
        view: WebView?,
        url: String?,
        message: String?,
        defaultValue: String?,
        result: JsPromptResult?
    ): Boolean {
        val hoshimiView = view as? HoshimiWebView ?: return false
        val promptResult = result ?: return false
        return callbacks.onJsPrompt(
            hoshimiView,
            url.orEmpty(),
            message.orEmpty(),
            defaultValue.orEmpty(),
            promptResult
        )
    }

    override fun onJsBeforeUnload(
        view: WebView?,
        url: String?,
        message: String?,
        result: JsResult?
    ): Boolean {
        val hoshimiView = view as? HoshimiWebView ?: return false
        val jsResult = result ?: return false
        return callbacks.onJsBeforeUnload(hoshimiView, url.orEmpty(), message.orEmpty(), jsResult)
    }

    override fun onGeolocationPermissionsShowPrompt(
        origin: String?,
        callback: GeolocationPermissions.Callback?
    ) {
        if (callback == null) return
        val mode = siteConfigProvider(origin)?.location ?: SitePermissionMode.ASK
        if (mode == SitePermissionMode.BLOCK) {
            callback.invoke(origin, false, false)
            return
        }
        val handled = callbacks.onGeolocationPermissionRequest(
            origin = origin,
            callback = callback,
            shouldPrompt = mode == SitePermissionMode.ASK
        )
        if (!handled) {
            callback.invoke(origin, mode == SitePermissionMode.ALLOW, false)
        }
    }

    override fun onPermissionRequest(request: PermissionRequest?) {
        if (request == null) return
        val origin = request.origin?.toString()
        val config = siteConfigProvider(origin)
        if (config == null) {
            request.deny()
            return
        }
        val autoAllow = ArrayList<String>()
        val askList = ArrayList<String>()
        for (resource in request.resources) {
            val mode = when (resource) {
                PermissionRequest.RESOURCE_VIDEO_CAPTURE -> config.camera
                PermissionRequest.RESOURCE_AUDIO_CAPTURE -> config.microphone
                else -> SitePermissionMode.BLOCK
            }
            when (mode) {
                SitePermissionMode.ALLOW -> autoAllow.add(resource)
                SitePermissionMode.ASK -> askList.add(resource)
                SitePermissionMode.BLOCK -> Unit
            }
        }
        if (autoAllow.isEmpty() && askList.isEmpty()) {
            request.deny()
            return
        }
        val handled = callbacks.onMediaPermissionRequest(request, autoAllow, askList)
        if (!handled) {
            if (autoAllow.isNotEmpty()) {
                request.grant(autoAllow.toTypedArray())
            } else {
                request.deny()
            }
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
        val opener = view ?: return false
        val openerIncognito = isIncognitoProvider(opener)
        val hit = opener.hitTestResult
        val targetUrl = hit.extra?.takeIf {
            it.isHttpOrHttpsUrl()
        }
        if (targetUrl != null) {
            callbacks.onCreateNewWindow(targetUrl, openerIncognito)
            return true
        }
        val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
        val tempWebView = WebView(opener.context)
        if (openerIncognito) {
            incognitoWebViewConfigurer(tempWebView)
        }
        val mainHandler = Handler(Looper.getMainLooper())
        val destroyed = AtomicBoolean(false)
        val dispatched = AtomicBoolean(false)
        lateinit var timeoutCleanup: Runnable

        fun destroyTempOnce() {
            if (destroyed.compareAndSet(false, true)) {
                mainHandler.removeCallbacks(timeoutCleanup)
                runCatching {
                    tempWebView.stopLoading()
                    tempWebView.webViewClient = NoOpSafeWebViewClient
                    tempWebView.destroy()
                }
            }
        }

        fun dispatchUrlAndDestroy(rawUrl: String?) {
            val url = rawUrl.orEmpty()
            if (url.isHttpOrHttpsUrl() && dispatched.compareAndSet(false, true)) {
                callbacks.onCreateNewWindow(url, openerIncognito)
            }
            destroyTempOnce()
        }

        timeoutCleanup = Runnable { destroyTempOnce() }
        mainHandler.postDelayed(timeoutCleanup, POPUP_TRANSPORT_TIMEOUT_MS)

        tempWebView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                v: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                dispatchUrlAndDestroy(request?.url?.toString())
                return true
            }

            override fun onPageStarted(v: WebView?, url: String?, favicon: Bitmap?) {
                if (!url.isNullOrBlank() && !url.equals("about:blank", ignoreCase = true)) {
                    dispatchUrlAndDestroy(url)
                }
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?
            ): Boolean {
                destroyTempOnce()
                return true
            }
        }
        transport.webView = tempWebView
        resultMsg.sendToTarget()
        return true
    }

    companion object {
        private const val POPUP_TRANSPORT_TIMEOUT_MS = 3_000L
    }
}
