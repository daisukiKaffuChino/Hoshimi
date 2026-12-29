package io.github.daisukikaffuchino.hoshimi.webview

import android.net.http.SslError
import io.github.daisukikaffuchino.hoshimi.R
import java.net.URI
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * In-memory session store for per-host SSL error decisions and coalesced pending
 * `SslErrorHandler` instances so concurrent requests to the same failing host
 * share a single confirmation dialog.
 */
@Singleton
class SslErrorSessionStore @Inject constructor() {

    enum class SslSessionDecision {
        NONE,
        PROCEED,
        CANCEL
    }

    private val lock = Any()
    private val sessionDecisions = HashMap<String, SslSessionDecision>()
    private val pendingHandlers = HashMap<String, MutableList<Any>>()

    fun getDecision(host: String): SslSessionDecision {
        val normalized = host.trim().lowercase(Locale.ROOT)
        if (normalized.isEmpty()) return SslSessionDecision.NONE
        return synchronized(lock) {
            sessionDecisions[normalized] ?: SslSessionDecision.NONE
        }
    }

    fun recordDecision(host: String, decision: SslSessionDecision) {
        val normalized = host.trim().lowercase(Locale.ROOT)
        if (normalized.isEmpty()) return
        synchronized(lock) {
            if (decision == SslSessionDecision.NONE) {
                sessionDecisions.remove(normalized)
            } else {
                sessionDecisions[normalized] = decision
            }
        }
    }

    /**
     * Queues [handler] under `(host, errorMask)`.
     * Returns `true` if a dialog is already pending for this key, or `false` if the
     * caller is the first and should present the dialog.
     */
    fun <T : Any> enqueuePending(host: String, errorMask: Int, handler: T): Boolean {
        val key = pendingKey(host, errorMask)
        return synchronized(lock) {
            val existing = pendingHandlers[key]
            if (existing != null) {
                existing.add(handler)
                true
            } else {
                pendingHandlers[key] = mutableListOf(handler)
                false
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> drainPending(host: String, errorMask: Int): List<T> {
        val key = pendingKey(host, errorMask)
        return synchronized(lock) {
            pendingHandlers.remove(key)?.map { it as T }.orEmpty()
        }
    }

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> drainAllPending(): List<T> {
        return synchronized(lock) {
            if (pendingHandlers.isEmpty()) return emptyList()
            val all = ArrayList<T>()
            for (list in pendingHandlers.values) {
                for (item in list) {
                    all.add(item as T)
                }
            }
            pendingHandlers.clear()
            all
        }
    }

    private fun pendingKey(host: String, errorMask: Int): String =
        "${host.trim().lowercase(Locale.ROOT)}:$errorMask"

    companion object {
        const val MASK_UNTRUSTED = 1 shl 0
        const val MASK_DATE_INVALID = 1 shl 1
        const val MASK_EXPIRED = 1 shl 2
        const val MASK_ID_MISMATCH = 1 shl 3
        const val MASK_NOT_YET_VALID = 1 shl 4
        const val MASK_INVALID = 1 shl 5

        fun extractHost(url: String?): String {
            val trimmed = url?.trim().orEmpty()
            if (trimmed.isEmpty()) return ""
            return runCatching {
                URI(trimmed).host?.trim()?.lowercase(Locale.ROOT).orEmpty()
            }.getOrDefault("")
        }

        fun computeErrorMask(
            hasUntrusted: Boolean,
            hasDateInvalid: Boolean,
            hasExpired: Boolean,
            hasIdMismatch: Boolean,
            hasNotYetValid: Boolean,
            hasInvalid: Boolean
        ): Int {
            var mask = 0
            if (hasUntrusted) mask = mask or MASK_UNTRUSTED
            if (hasDateInvalid) mask = mask or MASK_DATE_INVALID
            if (hasExpired) mask = mask or MASK_EXPIRED
            if (hasIdMismatch) mask = mask or MASK_ID_MISMATCH
            if (hasNotYetValid) mask = mask or MASK_NOT_YET_VALID
            if (hasInvalid) mask = mask or MASK_INVALID
            return mask
        }

        fun computeErrorMask(error: SslError?): Int {
            if (error == null) return 0
            return computeErrorMask(
                hasUntrusted = error.hasError(SslError.SSL_UNTRUSTED),
                hasDateInvalid = error.hasError(SslError.SSL_DATE_INVALID),
                hasExpired = error.hasError(SslError.SSL_EXPIRED),
                hasIdMismatch = error.hasError(SslError.SSL_IDMISMATCH),
                hasNotYetValid = error.hasError(SslError.SSL_NOTYETVALID),
                hasInvalid = error.hasError(SslError.SSL_INVALID)
            )
        }

        fun shouldSilentlyCancelSubresource(
            errorHost: String,
            pageHost: String,
            primaryError: Int
        ): Boolean =
            errorHost.isNotEmpty() &&
                pageHost.isNotEmpty() &&
                !errorHost.equals(pageHost, ignoreCase = true) &&
                primaryError != SslError.SSL_UNTRUSTED

        fun errorReasonResIds(
            hasUntrusted: Boolean,
            hasDateInvalid: Boolean,
            hasExpired: Boolean,
            hasIdMismatch: Boolean,
            hasNotYetValid: Boolean,
            hasInvalid: Boolean
        ): List<Int> {
            val reasons = ArrayList<Int>(6)
            if (hasUntrusted) reasons.add(R.string.ssl_error_untrusted)
            if (hasDateInvalid) reasons.add(R.string.ssl_error_date_invalid)
            if (hasExpired) reasons.add(R.string.ssl_error_expired)
            if (hasIdMismatch) reasons.add(R.string.ssl_error_id_mismatch)
            if (hasNotYetValid) reasons.add(R.string.ssl_error_not_yet_valid)
            if (hasInvalid) reasons.add(R.string.ssl_error_invalid)
            if (reasons.isEmpty()) reasons.add(R.string.ssl_error_invalid)
            return reasons
        }

        fun errorReasonResIds(error: SslError): List<Int> = errorReasonResIds(
            hasUntrusted = error.hasError(SslError.SSL_UNTRUSTED),
            hasDateInvalid = error.hasError(SslError.SSL_DATE_INVALID),
            hasExpired = error.hasError(SslError.SSL_EXPIRED),
            hasIdMismatch = error.hasError(SslError.SSL_IDMISMATCH),
            hasNotYetValid = error.hasError(SslError.SSL_NOTYETVALID),
            hasInvalid = error.hasError(SslError.SSL_INVALID)
        )
    }
}
