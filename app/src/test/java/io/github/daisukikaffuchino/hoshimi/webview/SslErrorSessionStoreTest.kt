package io.github.daisukikaffuchino.hoshimi.webview

import android.net.http.SslError
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.webview.SslErrorSessionStore.SslSessionDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SslErrorSessionStoreTest {

    @Test
    fun extractHost_normalizesPortsAndCase_andHandlesInvalidUrls() {
        assertEquals(
            "tls-v1-0.badssl.com",
            SslErrorSessionStore.extractHost("https://tls-v1-0.badssl.com:1010/")
        )
        assertEquals(
            "example.com",
            SslErrorSessionStore.extractHost("HTTPS://EXAMPLE.COM/path?q=1")
        )
        assertEquals("", SslErrorSessionStore.extractHost(""))
        assertEquals("", SslErrorSessionStore.extractHost(null))
        assertEquals("", SslErrorSessionStore.extractHost("not a valid url"))
    }

    @Test
    fun computeErrorMask_setsDistinctBitsAndCombinations() {
        assertEquals(
            0,
            SslErrorSessionStore.computeErrorMask(
                hasUntrusted = false,
                hasDateInvalid = false,
                hasExpired = false,
                hasIdMismatch = false,
                hasNotYetValid = false,
                hasInvalid = false
            )
        )
        val combined = SslErrorSessionStore.computeErrorMask(
            hasUntrusted = true,
            hasDateInvalid = false,
            hasExpired = true,
            hasIdMismatch = false,
            hasNotYetValid = false,
            hasInvalid = true
        )
        assertEquals(
            SslErrorSessionStore.MASK_UNTRUSTED or
                SslErrorSessionStore.MASK_EXPIRED or
                SslErrorSessionStore.MASK_INVALID,
            combined
        )
    }

    @Test
    fun errorReasonResIds_preservesOrderAndFallsBackToInvalid() {
        assertEquals(
            listOf(
                R.string.ssl_error_untrusted,
                R.string.ssl_error_date_invalid,
                R.string.ssl_error_expired,
                R.string.ssl_error_id_mismatch,
                R.string.ssl_error_not_yet_valid,
                R.string.ssl_error_invalid
            ),
            SslErrorSessionStore.errorReasonResIds(
                hasUntrusted = true,
                hasDateInvalid = true,
                hasExpired = true,
                hasIdMismatch = true,
                hasNotYetValid = true,
                hasInvalid = true
            )
        )
        assertEquals(
            listOf(R.string.ssl_error_invalid),
            SslErrorSessionStore.errorReasonResIds(
                hasUntrusted = false,
                hasDateInvalid = false,
                hasExpired = false,
                hasIdMismatch = false,
                hasNotYetValid = false,
                hasInvalid = false
            )
        )
    }

    @Test
    fun shouldSilentlyCancelSubresource_matchesPolicy() {
        assertFalse(
            SslErrorSessionStore.shouldSilentlyCancelSubresource(
                errorHost = "example.com",
                pageHost = "example.com",
                primaryError = SslError.SSL_EXPIRED
            )
        )
        assertTrue(
            SslErrorSessionStore.shouldSilentlyCancelSubresource(
                errorHost = "cdn.other.com",
                pageHost = "example.com",
                primaryError = SslError.SSL_EXPIRED
            )
        )
        assertFalse(
            SslErrorSessionStore.shouldSilentlyCancelSubresource(
                errorHost = "cdn.other.com",
                pageHost = "example.com",
                primaryError = SslError.SSL_UNTRUSTED
            )
        )
        assertFalse(
            SslErrorSessionStore.shouldSilentlyCancelSubresource(
                errorHost = "",
                pageHost = "example.com",
                primaryError = SslError.SSL_EXPIRED
            )
        )
        assertFalse(
            SslErrorSessionStore.shouldSilentlyCancelSubresource(
                errorHost = "cdn.other.com",
                pageHost = "",
                primaryError = SslError.SSL_EXPIRED
            )
        )
    }

    @Test
    fun sessionDecisions_areCaseInsensitiveAndIgnoreBlankHost() {
        val store = SslErrorSessionStore()
        assertEquals(SslSessionDecision.NONE, store.getDecision("Example.com"))

        store.recordDecision("Example.COM", SslSessionDecision.PROCEED)
        assertEquals(SslSessionDecision.PROCEED, store.getDecision("example.com"))

        store.recordDecision("  ", SslSessionDecision.CANCEL)
        assertEquals(SslSessionDecision.NONE, store.getDecision(""))

        store.recordDecision("example.com", SslSessionDecision.CANCEL)
        assertEquals(SslSessionDecision.CANCEL, store.getDecision("EXAMPLE.COM"))
    }

    @Test
    fun pendingHandlers_coalesceAndDrainInOrder() {
        val store = SslErrorSessionStore()
        assertFalse(store.enqueuePending("Example.com", 32, "h1"))
        assertTrue(store.enqueuePending("example.com", 32, "h2"))
        assertFalse(store.enqueuePending("other.com", 1, "h3"))

        assertEquals(listOf("h1", "h2"), store.drainPending<String>("EXAMPLE.COM", 32))
        assertTrue(store.drainPending<String>("example.com", 32).isEmpty())

        assertEquals(listOf("h3"), store.drainAllPending<String>())
        assertTrue(store.drainAllPending<String>().isEmpty())
    }
}
