package io.github.daisukikaffuchino.hoshimi.internal

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import androidx.webkit.WebViewAssetLoader
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Serves internal HTML/CSS/JS pages from `assets/hoshimi/` under
 * `https://appassets.androidplatform.net/hoshimi/` using AndroidX [WebViewAssetLoader],
 * attaching frame-busting and Content-Security-Policy headers.
 */
@Singleton
class InternalAssetHandler @Inject constructor(
    @ApplicationContext context: Context
) {
    private val rawAssetsHandler = WebViewAssetLoader.AssetsPathHandler(context)

    private val assetLoader: WebViewAssetLoader = WebViewAssetLoader.Builder()
        .setDomain(InternalPageRoutes.ASSET_HOST)
        .addPathHandler(InternalPageRoutes.PATH_PREFIX) { relativePath ->
            val sanitized = relativePath.trimStart('/')
            if (sanitized.isEmpty() || sanitized.contains("..")) {
                return@addPathHandler null
            }
            rawAssetsHandler.handle("hoshimi/$sanitized")
        }
        .build()

    fun shouldInterceptRequest(uri: Uri): WebResourceResponse? {
        if (!InternalPageRoutes.ASSET_HOST.equals(uri.host, ignoreCase = true)) {
            return null
        }
        val response = assetLoader.shouldInterceptRequest(uri) ?: return null
        val headers = HashMap<String, String>(response.responseHeaders.orEmpty())
        headers["X-Frame-Options"] = "DENY"
        headers["X-Content-Type-Options"] = "nosniff"
        headers["Content-Security-Policy"] =
            "default-src 'self'; style-src 'self' 'unsafe-inline'; script-src 'self' 'unsafe-inline'; img-src 'self' data:; frame-ancestors 'none'"
        response.responseHeaders = headers
        return response
    }
}
