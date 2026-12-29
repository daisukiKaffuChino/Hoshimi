package io.github.daisukikaffuchino.hoshimi.bridge

import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

object BridgePermissions {
    const val INTERNAL_NAVIGATE: Long = 1L shl 0
    const val SEARCH_SUGGEST: Long = 1L shl 1
    const val BOOKMARKS_READ: Long = 1L shl 2
    const val SNAPSHOT_READ: Long = 1L shl 3
    const val BLOB_DOWNLOAD: Long = 1L shl 4
    const val AD_MARKING: Long = 1L shl 5
    const val BOOKMARKS_WRITE: Long = 1L shl 6
    const val PAGE_HELPERS: Long = 1L shl 7

    const val INTERNAL_PAGE_ALL: Long =
        INTERNAL_NAVIGATE or SEARCH_SUGGEST or BOOKMARKS_READ or SNAPSHOT_READ or BOOKMARKS_WRITE
}

data class BridgeGrant(
    val token: String,
    val dispatchKey: String,
    val tabId: String,
    val origin: String,
    val grantMask: Long,
    val scriptId: String? = null,
    val issuedAtMs: Long = System.currentTimeMillis(),
    val originPredicate: ((String) -> Boolean)? = null
)

/**
 * Native-side registry binding one-time 128-bit random tokens to `(tabId, origin, scriptId, grantMask)`.
 * Tokens are revoked immediately on page navigation, reload, or WebView teardown.
 */
class BridgeTokenRegistry(
    private val secureRandom: SecureRandom = SecureRandom()
) {
    private val grantsByToken = ConcurrentHashMap<String, BridgeGrant>()

    fun issueToken(
        tabId: String,
        origin: String,
        grantMask: Long,
        scriptId: String? = null,
        originPredicate: ((String) -> Boolean)? = null
    ): BridgeGrant {
        val token = generateRandom128BitHex()
        val dispatchKey = "hoshimi.cb.${generateRandom128BitHex()}"
        val grant = BridgeGrant(
            token = token,
            dispatchKey = dispatchKey,
            tabId = tabId,
            origin = origin,
            grantMask = grantMask,
            scriptId = scriptId,
            originPredicate = originPredicate
        )
        grantsByToken[token] = grant
        return grant
    }

    fun validate(
        token: String?,
        requiredPermission: Long,
        currentOrigin: String? = null
    ): BridgeGrant? {
        if (token.isNullOrEmpty() || token.length != TOKEN_HEX_LENGTH) return null
        val grant = grantsByToken[token] ?: return null
        if (grant.origin == ORIGIN_PREDICATE_SCOPED) {
            if (currentOrigin.isNullOrEmpty() ||
                currentOrigin.equals(INTERNAL_ORIGIN_DENY, ignoreCase = true) ||
                grant.originPredicate?.invoke(currentOrigin) != true
            ) {
                return null
            }
        } else if (currentOrigin != null && !grant.origin.equals(currentOrigin, ignoreCase = true)) {
            return null
        }
        if ((grant.grantMask and requiredPermission) != requiredPermission) {
            return null
        }
        return grant
    }

    /**
     * Validates a token against the invoking grant's own tab origin (fail-closed if tab origin
     * is missing/null, e.g. tab already closed or frozen).
     */
    fun validate(
        token: String?,
        requiredPermission: Long,
        originForTabProvider: (tabId: String) -> String?
    ): BridgeGrant? {
        if (token.isNullOrEmpty() || token.length != TOKEN_HEX_LENGTH) return null
        val grant = grantsByToken[token] ?: return null
        if ((grant.grantMask and requiredPermission) != requiredPermission) {
            return null
        }
        val tabOrigin = originForTabProvider(grant.tabId)
        if (tabOrigin.isNullOrEmpty()) return null
        if (grant.origin == ORIGIN_PREDICATE_SCOPED) {
            if (tabOrigin.equals(INTERNAL_ORIGIN_DENY, ignoreCase = true) ||
                grant.originPredicate?.invoke(tabOrigin) != true
            ) {
                return null
            }
        } else if (!grant.origin.equals(tabOrigin, ignoreCase = true)) {
            return null
        }
        return grant
    }

    fun revokeToken(token: String) {
        grantsByToken.remove(token)
    }

    fun revokeForTab(tabId: String) {
        val iterator = grantsByToken.entries.iterator()
        while (iterator.hasNext()) {
            if (iterator.next().value.tabId == tabId) {
                iterator.remove()
            }
        }
    }

    fun revokeAll() {
        grantsByToken.clear()
    }

    fun activeTokenCount(): Int = grantsByToken.size

    private fun generateRandom128BitHex(): String {
        val bytes = ByteArray(TOKEN_BYTES)
        secureRandom.nextBytes(bytes)
        val hexChars = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            hexChars[i * 2] = HEX_DIGITS[v ushr 4]
            hexChars[i * 2 + 1] = HEX_DIGITS[v and 0x0F]
        }
        return String(hexChars)
    }

    companion object {
        const val TOKEN_BYTES = 16 // 128 bits
        const val TOKEN_HEX_LENGTH = TOKEN_BYTES * 2
        const val ORIGIN_PREDICATE_SCOPED = "predicate:*"
        private const val INTERNAL_ORIGIN_DENY = "https://appassets.androidplatform.net"
        private val HEX_DIGITS = "0123456789abcdef".toCharArray()
    }
}
