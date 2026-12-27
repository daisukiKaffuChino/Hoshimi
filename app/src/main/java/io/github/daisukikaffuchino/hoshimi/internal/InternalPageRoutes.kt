package io.github.daisukikaffuchino.hoshimi.internal

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Bidirectional mapper between user-facing virtual internal URLs (`hoshimi://...`, `about:home`)
 * and `WebViewAssetLoader` reserved-origin URLs (`https://appassets.androidplatform.net/hoshimi/...`).
 */
object InternalPageRoutes {
    const val ASSET_HOST = "appassets.androidplatform.net"
    const val INTERNAL_ORIGIN = "https://$ASSET_HOST"
    const val PATH_PREFIX = "/hoshimi/"
    const val INTERNAL_URL_PREFIX = "$INTERNAL_ORIGIN$PATH_PREFIX"

    const val HOME_ASSET_URL = "${INTERNAL_URL_PREFIX}home.html"
    const val BOOKMARKS_ASSET_URL = "${INTERNAL_URL_PREFIX}bookmarks.html"
    const val ERROR_ASSET_URL = "${INTERNAL_URL_PREFIX}error.html"

    const val VIRTUAL_HOME = "hoshimi://home"
    const val VIRTUAL_BOOKMARKS = "hoshimi://bookmarks"
    const val VIRTUAL_ERROR = "hoshimi://error"

    fun isInternalUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return url.startsWith(INTERNAL_URL_PREFIX, ignoreCase = true)
    }

    fun isHomeUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val withoutQuery = url.substringBefore('?').substringBefore('#')
        return withoutQuery.equals(HOME_ASSET_URL, ignoreCase = true)
    }

    fun resolveVirtualToAssetUrl(url: String): String {
        val trimmed = url.trim()
        val lower = trimmed.lowercase()
        return when {
            lower == VIRTUAL_HOME || lower == "about:home" || lower == "hoshimi://home/" -> HOME_ASSET_URL
            lower == VIRTUAL_BOOKMARKS || lower == "hoshimi://bookmarks/" -> BOOKMARKS_ASSET_URL
            lower == VIRTUAL_ERROR || lower == "hoshimi://error/" -> ERROR_ASSET_URL
            else -> trimmed
        }
    }

    fun buildErrorPageUrl(failedUrl: String, errorCode: Int, description: String): String {
        val encodedUrl = encodeQuery(failedUrl)
        val encodedDesc = encodeQuery(description)
        return "$ERROR_ASSET_URL?url=$encodedUrl&code=$errorCode&desc=$encodedDesc"
    }

    /**
     * Converts an internal `appassets.androidplatform.net` URL into a clean address-bar string:
     * - Home page -> empty string (displays search hint)
     * - Bookmarks page -> `hoshimi://bookmarks`
     * - Error page -> original failing URL extracted from `?url=...`
     */
    fun toDisplayUrl(actualUrl: String): String {
        if (!isInternalUrl(actualUrl)) return actualUrl
        val withoutQuery = actualUrl.substringBefore('?').substringBefore('#')
        return when {
            withoutQuery.equals(HOME_ASSET_URL, ignoreCase = true) -> ""
            withoutQuery.equals(BOOKMARKS_ASSET_URL, ignoreCase = true) -> VIRTUAL_BOOKMARKS
            withoutQuery.equals(ERROR_ASSET_URL, ignoreCase = true) -> {
                extractQueryParam(actualUrl, "url")?.takeIf { it.isNotBlank() } ?: VIRTUAL_ERROR
            }
            else -> {
                val relative = withoutQuery.removePrefix(INTERNAL_URL_PREFIX).removeSuffix(".html")
                "hoshimi://$relative"
            }
        }
    }

    fun extractQueryParam(url: String, key: String): String? {
        val query = url.substringAfter('?', missingDelimiterValue = "")
            .substringBefore('#')
        if (query.isEmpty()) return null
        for (pair in query.split('&')) {
            val eqIdx = pair.indexOf('=')
            val k = if (eqIdx >= 0) pair.substring(0, eqIdx) else pair
            if (k == key) {
                val rawValue = if (eqIdx >= 0) pair.substring(eqIdx + 1) else ""
                return runCatching {
                    URLDecoder.decode(rawValue, Charsets.UTF_8.name())
                }.getOrDefault(rawValue)
            }
        }
        return null
    }

    private fun encodeQuery(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())
}
