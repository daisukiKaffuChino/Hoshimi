package io.github.daisukikaffuchino.hoshimi.webview

import android.webkit.WebViewClient
import io.github.daisukikaffuchino.hoshimi.internal.InternalPageRoutes
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebPageErrorPolicyTest {

    @Test
    fun errorUnknown_withRealNetworkErrors_showsCustomErrorPage() {
        val url = "https://example.com/page"
        assertTrue(
            WebPageErrorPolicy.shouldShowCustomErrorPage(
                url = url,
                errorCode = WebViewClient.ERROR_UNKNOWN,
                description = "net::ERR_CLEARTEXT_NOT_PERMITTED"
            )
        )
        assertTrue(
            WebPageErrorPolicy.shouldShowCustomErrorPage(
                url = url,
                errorCode = WebViewClient.ERROR_UNKNOWN,
                description = "net::ERR_SSL_VERSION_OR_CIPHER_MISMATCH"
            )
        )
        assertTrue(
            WebPageErrorPolicy.shouldShowCustomErrorPage(
                url = url,
                errorCode = WebViewClient.ERROR_UNKNOWN,
                description = "net::ERR_HTTP2_PROTOCOL_ERROR"
            )
        )
        assertTrue(
            WebPageErrorPolicy.shouldShowCustomErrorPage(
                url = url,
                errorCode = WebViewClient.ERROR_UNKNOWN,
                description = "net::ERR_ADDRESS_UNREACHABLE"
            )
        )
    }

    @Test
    fun errorUnknown_withIgnoredOrBlankDescriptions_skipsCustomErrorPage() {
        val url = "https://example.com/page"
        assertFalse(
            WebPageErrorPolicy.shouldShowCustomErrorPage(
                url = url,
                errorCode = WebViewClient.ERROR_UNKNOWN,
                description = "net::ERR_ABORTED"
            )
        )
        assertFalse(
            WebPageErrorPolicy.shouldShowCustomErrorPage(
                url = url,
                errorCode = WebViewClient.ERROR_UNKNOWN,
                description = "net::ERR_CACHE_MISS"
            )
        )
        assertFalse(
            WebPageErrorPolicy.shouldShowCustomErrorPage(
                url = url,
                errorCode = WebViewClient.ERROR_UNKNOWN,
                description = "net::ERR_UNKNOWN_URL_SCHEME"
            )
        )
        assertFalse(
            WebPageErrorPolicy.shouldShowCustomErrorPage(
                url = url,
                errorCode = WebViewClient.ERROR_UNKNOWN,
                description = ""
            )
        )
        assertFalse(
            WebPageErrorPolicy.shouldShowCustomErrorPage(
                url = url,
                errorCode = WebViewClient.ERROR_UNKNOWN,
                description = "   "
            )
        )
    }

    @Test
    fun errAborted_withNonUnknownCode_skipsCustomErrorPage() {
        assertFalse(
            WebPageErrorPolicy.shouldShowCustomErrorPage(
                url = "https://example.com/file.zip",
                errorCode = WebViewClient.ERROR_CONNECT,
                description = "net::ERR_ABORTED"
            )
        )
    }

    @Test
    fun standardWebViewClientErrors_showCustomErrorPage() {
        val url = "https://example.com/"
        assertTrue(
            WebPageErrorPolicy.shouldShowCustomErrorPage(
                url = url,
                errorCode = WebViewClient.ERROR_HOST_LOOKUP,
                description = "net::ERR_NAME_NOT_RESOLVED"
            )
        )
        assertTrue(
            WebPageErrorPolicy.shouldShowCustomErrorPage(
                url = url,
                errorCode = WebViewClient.ERROR_CONNECT,
                description = ""
            )
        )
    }

    @Test
    fun blankOrInternalOrChromeUrls_skipCustomErrorPage() {
        assertFalse(
            WebPageErrorPolicy.shouldShowCustomErrorPage(
                url = "",
                errorCode = WebViewClient.ERROR_HOST_LOOKUP,
                description = "net::ERR_NAME_NOT_RESOLVED"
            )
        )
        assertFalse(
            WebPageErrorPolicy.shouldShowCustomErrorPage(
                url = InternalPageRoutes.HOME_ASSET_URL,
                errorCode = WebViewClient.ERROR_CONNECT,
                description = "net::ERR_CONNECTION_REFUSED"
            )
        )
        assertFalse(
            WebPageErrorPolicy.shouldShowCustomErrorPage(
                url = InternalPageRoutes.ERROR_ASSET_URL,
                errorCode = WebViewClient.ERROR_UNKNOWN,
                description = "net::ERR_FAILED"
            )
        )
        assertFalse(
            WebPageErrorPolicy.shouldShowCustomErrorPage(
                url = "chrome://version",
                errorCode = WebViewClient.ERROR_UNKNOWN,
                description = "net::ERR_FAILED"
            )
        )
    }
}
