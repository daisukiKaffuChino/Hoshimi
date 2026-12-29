package io.github.daisukikaffuchino.hoshimi.webview

import android.webkit.WebViewClient
import io.github.daisukikaffuchino.hoshimi.internal.InternalPageRoutes

/**
 * Decides whether a main-frame `onReceivedError` callback should replace the page
 * with Hoshimi's custom error page.
 *
 * Chromium reports many modern `net::ERR_*` failures (such as
 * `net::ERR_CLEARTEXT_NOT_PERMITTED`, `net::ERR_SSL_VERSION_OR_CIPHER_MISMATCH`,
 * `net::ERR_HTTP2_PROTOCOL_ERROR`, and `net::ERR_ADDRESS_UNREACHABLE`) with
 * [WebViewClient.ERROR_UNKNOWN] (`-1`), placing the real reason in `description`.
 * Filtering by `description` avoids showing error pages for cancelled/non-page
 * navigations while keeping genuine network errors on the custom error page.
 */
object WebPageErrorPolicy {
    private val IGNORED_UNKNOWN_ERROR_TOKENS = listOf(
        "ERR_CACHE_MISS",
        "ERR_UNKNOWN_URL_SCHEME"
    )

    fun shouldShowCustomErrorPage(
        url: String,
        errorCode: Int,
        description: String
    ): Boolean {
        if (url.isBlank() ||
            InternalPageRoutes.isInternalUrl(url) ||
            url.startsWith("chrome://", ignoreCase = true)
        ) {
            return false
        }

        val normalizedDesc = description.trim()
        if (normalizedDesc.contains("ERR_ABORTED", ignoreCase = true)) {
            return false
        }

        if (errorCode == WebViewClient.ERROR_UNKNOWN) {
            if (normalizedDesc.isEmpty()) return false
            if (IGNORED_UNKNOWN_ERROR_TOKENS.any { token ->
                    normalizedDesc.contains(token, ignoreCase = true)
                }
            ) {
                return false
            }
        }

        return true
    }
}
