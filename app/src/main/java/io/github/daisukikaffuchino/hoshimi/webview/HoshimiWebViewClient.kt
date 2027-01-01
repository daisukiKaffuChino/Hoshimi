package io.github.daisukikaffuchino.hoshimi.webview

import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.webkit.HttpAuthHandler
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import io.github.daisukikaffuchino.hoshimi.adblock.AdBlockManager
import io.github.daisukikaffuchino.hoshimi.adblock.AdBlockResourceType
import io.github.daisukikaffuchino.hoshimi.adblock.AdBlockRuleEngine
import io.github.daisukikaffuchino.hoshimi.data.model.SitePermissionMode
import io.github.daisukikaffuchino.hoshimi.internal.InternalAssetHandler
import io.github.daisukikaffuchino.hoshimi.internal.InternalPageRoutes
import io.github.daisukikaffuchino.hoshimi.network.NetworkLogStore
import io.github.daisukikaffuchino.hoshimi.site.EffectiveSiteConfig
import io.github.daisukikaffuchino.hoshimi.site.SiteSettingsResolver
import io.github.daisukikaffuchino.hoshimi.userscript.UserScriptHeaderParser

interface HoshimiWebViewCallbacks {
    fun onMainFrameNavigationPending(view: HoshimiWebView, url: String) {}
    fun onPageStarted(view: HoshimiWebView, url: String)
    fun onPageCommitVisible(view: HoshimiWebView, url: String)
    fun onPageFinished(view: HoshimiWebView, url: String)
    fun onPageError(view: HoshimiWebView, url: String, errorCode: Int, description: String)
    fun onSslError(view: HoshimiWebView, handler: SslErrorHandler, error: SslError): Boolean = false
    fun onHttpAuthRequest(
        view: HoshimiWebView,
        handler: HttpAuthHandler,
        host: String,
        realm: String
    ): Boolean = false
    fun onCrossOriginRedirectRequested(
        view: HoshimiWebView,
        targetUri: Uri,
        sourceUrl: String
    ): Boolean = false
    fun onSubresourceRequested(view: HoshimiWebView, url: String) {}
    fun onUserScriptInstallRequested(url: String) {}
    fun onExternalSchemeRequested(
        view: HoshimiWebView?,
        currentPageUrl: String,
        uri: Uri,
        isForMainFrame: Boolean,
        hasGesture: Boolean
    ): Boolean
    fun onRenderProcessGone(
        view: HoshimiWebView,
        didCrash: Boolean,
        rendererPriorityAtExit: Int
    )
}

class HoshimiWebViewClient(
    private val callbacks: HoshimiWebViewCallbacks,
    private val internalAssetHandler: InternalAssetHandler,
    private val adBlockManager: AdBlockManager? = null,
    private val pageUrlForWebViewProvider: (HoshimiWebView) -> String? = { null },
    private val tabIdForWebViewProvider: (HoshimiWebView) -> String? = { null },
    private val siteConfigProvider: (String?) -> EffectiveSiteConfig? = { null },
    private val ignoreSslErrorsProvider: () -> Boolean = { false },
    private val networkLogStore: NetworkLogStore? = null
) : WebViewClient() {

    override fun shouldInterceptRequest(
        view: WebView,
        request: WebResourceRequest
    ): WebResourceResponse? {
        val uri = request.url
        internalAssetHandler.shouldInterceptRequest(uri)?.let { return it }

        val urlString = uri?.toString().orEmpty()
        val hoshimiView = view as? HoshimiWebView
        if (hoshimiView != null && urlString.isNotEmpty()) {
            val tabId = tabIdForWebViewProvider(hoshimiView)
            val headers = request.requestHeaders
            val resourceType = AdBlockRuleEngine.inferResourceType(
                urlLower = urlString.lowercase(),
                acceptHeader = headerIgnoreCase(headers, "Accept"),
                requestedWithHeader = headerIgnoreCase(headers, "X-Requested-With"),
                secFetchDest = headerIgnoreCase(headers, "Sec-Fetch-Dest")
            )
            // Layer 1: Network-level AdBlock on subresources (runs lock-free on Chromium IO thread).
            if (adBlockManager != null && !request.isForMainFrame) {
                val pageUrl = pageUrlForWebViewProvider(hoshimiView)
                val siteConfig = siteConfigProvider(pageUrl)
                if (siteConfig == null || siteConfig.adBlock) {
                    if (adBlockManager.shouldBlockRequest(urlString, pageUrl, tabId, resourceType)) {
                        if (tabId != null) {
                            networkLogStore?.record(
                                tabId = tabId,
                                url = urlString,
                                resourceType = resourceType,
                                blocked = true,
                                isMainFrame = false
                            )
                        }
                        return adBlockManager.createEmptyBlockedResponse(
                            isImage = resourceType == AdBlockResourceType.IMAGE
                        )
                    }
                }
            }
            if (tabId != null) {
                networkLogStore?.record(
                    tabId = tabId,
                    url = urlString,
                    resourceType = resourceType,
                    blocked = false,
                    isMainFrame = request.isForMainFrame
                )
            }
            callbacks.onSubresourceRequested(hoshimiView, urlString)
        }
        return super.shouldInterceptRequest(view, request)
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val uri = request.url ?: return false
        val scheme = uri.scheme?.lowercase().orEmpty()
        val currentConfig = siteConfigProvider(view.url)

        if (scheme in IN_WEBVIEW_SCHEMES) {
            // Block untrusted external pages from navigating/framing reserved internal origin.
            if (InternalPageRoutes.ASSET_HOST.equals(uri.host, ignoreCase = true) &&
                !InternalPageRoutes.isInternalUrl(view.url)
            ) {
                return true
            }
            // Intercept .user.js installation links on main-frame navigations.
            if (request.isForMainFrame && UserScriptHeaderParser.isUserScriptUrl(uri.toString())) {
                callbacks.onUserScriptInstallRequested(uri.toString())
                return true
            }
            // Respect per-site three-state PageRedirection policy on non-gesture redirects.
            if (request.isRedirect && !request.hasGesture() && (scheme == "http" || scheme == "https")) {
                val redirectMode = currentConfig?.pageRedirection ?: SitePermissionMode.ALLOW
                if (redirectMode == SitePermissionMode.BLOCK) {
                    return true
                }
                if (redirectMode == SitePermissionMode.ASK) {
                    val sourceUrl = view.url.orEmpty()
                    val currentHost = SiteSettingsResolver.extractDomain(sourceUrl)
                    val targetHost = SiteSettingsResolver.extractDomain(uri.toString())
                    val isCrossOrigin = currentHost != null &&
                        targetHost != null &&
                        !currentHost.equals(targetHost, ignoreCase = true)
                    if (isCrossOrigin) {
                        val hoshimiView = view as? HoshimiWebView
                        if (hoshimiView != null &&
                            callbacks.onCrossOriginRedirectRequested(hoshimiView, uri, sourceUrl)
                        ) {
                            return true
                        }
                    }
                }
            }
            if (request.isForMainFrame && (scheme == "http" || scheme == "https")) {
                (view as? HoshimiWebView)?.let { hoshimiView ->
                    callbacks.onMainFrameNavigationPending(hoshimiView, uri.toString())
                }
            }
            return false
        }

        // Respect per-site three-state OpenApp policy for external app schemes (intent://, tel:, etc.).
        if ((currentConfig?.openApp ?: SitePermissionMode.ASK) == SitePermissionMode.BLOCK) {
            return true
        }
        return callbacks.onExternalSchemeRequested(
            view = view as? HoshimiWebView,
            currentPageUrl = view.url.orEmpty(),
            uri = uri,
            isForMainFrame = request.isForMainFrame,
            hasGesture = request.hasGesture()
        )
    }

    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
        val hoshimiView = view as? HoshimiWebView ?: return
        val safeUrl = url.orEmpty()
        hoshimiView.recordCurrentUrl(safeUrl)
        callbacks.onPageStarted(hoshimiView, safeUrl)
    }

    override fun onPageCommitVisible(view: WebView, url: String?) {
        val hoshimiView = view as? HoshimiWebView ?: return
        val safeUrl = url.orEmpty()
        hoshimiView.recordCurrentUrl(safeUrl)
        callbacks.onPageCommitVisible(hoshimiView, safeUrl)
    }

    override fun onPageFinished(view: WebView, url: String?) {
        val hoshimiView = view as? HoshimiWebView ?: return
        val safeUrl = url.orEmpty()
        hoshimiView.recordCurrentUrl(safeUrl)
        callbacks.onPageFinished(hoshimiView, safeUrl)
    }

    override fun onReceivedError(
        view: WebView,
        request: WebResourceRequest,
        error: WebResourceError
    ) {
        if (!request.isForMainFrame) return
        val hoshimiView = view as? HoshimiWebView ?: return
        callbacks.onPageError(
            view = hoshimiView,
            url = request.url?.toString().orEmpty(),
            errorCode = error.errorCode,
            description = error.description?.toString().orEmpty()
        )
    }

    override fun onReceivedSslError(
        view: WebView?,
        handler: SslErrorHandler?,
        error: SslError?
    ) {
        if (handler == null) return
        if (ignoreSslErrorsProvider()) {
            handler.proceed()
            return
        }
        val hoshimiView = view as? HoshimiWebView
        if (hoshimiView != null && error != null && callbacks.onSslError(hoshimiView, handler, error)) {
            return
        }
        handler.cancel()
    }

    override fun onReceivedHttpAuthRequest(
        view: WebView?,
        handler: HttpAuthHandler?,
        host: String?,
        realm: String?
    ) {
        if (handler == null) return
        val hoshimiView = view as? HoshimiWebView
        if (hoshimiView != null &&
            callbacks.onHttpAuthRequest(hoshimiView, handler, host.orEmpty(), realm.orEmpty())
        ) {
            return
        }
        handler.cancel()
    }

    /**
     * Mandatory crash guard: always returns `true` after delegating teardown + rebuild so a
     * WebView renderer crash never kills the browser process.
     */
    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        val hoshimiView = view as? HoshimiWebView
        if (hoshimiView != null) {
            callbacks.onRenderProcessGone(
                view = hoshimiView,
                didCrash = detail.didCrash(),
                rendererPriorityAtExit = detail.rendererPriorityAtExit()
            )
        } else {
            runCatching { view.destroy() }
        }
        return true
    }

    private fun headerIgnoreCase(headers: Map<String, String>?, name: String): String? {
        if (headers.isNullOrEmpty()) return null
        headers[name]?.let { return it }
        for ((k, v) in headers) {
            if (k.equals(name, ignoreCase = true)) return v
        }
        return null
    }

    companion object {
        private val IN_WEBVIEW_SCHEMES = setOf(
            "http",
            "https",
            "about",
            "data",
            "javascript",
            "file",
            "content",
            "chrome",
            "hoshimi",
            "blob",
            "view-source"
        )
    }
}
