package io.github.daisukikaffuchino.hoshimi.library

import io.github.daisukikaffuchino.hoshimi.data.db.entity.BookmarkItemEntity
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * RFC 3986-aware canonicalizer for bookmark deduplication and lookup.
 * Uses OkHttp's [okhttp3.HttpUrl] parser so punycode/IDN hosts, dot segments, percent-encoding,
 * default ports, query parameter ordering, tracking parameters, and plain anchors are compared
 * semantically rather than by naive string equality.
 */
object BookmarkUrlNormalizer {

    private val TRACKING_PARAMS: Set<String> = setOf(
        "utm_source",
        "utm_medium",
        "utm_campaign",
        "utm_term",
        "utm_content",
        "utm_id",
        "fbclid",
        "gclid",
        "yclid",
        "mc_cid",
        "mc_eid",
        "spm",
        "from",
        "isappinstalled"
    )

    fun canonicalKey(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return ""

        val parsed = trimmed.toHttpUrlOrNull()
        if (parsed != null) {
            val isDefaultPort = (parsed.scheme == "http" && parsed.port == 80) ||
                (parsed.scheme == "https" && parsed.port == 443)
            val scheme = if (isDefaultPort) "https" else parsed.scheme
            val host = parsed.host.lowercase().trimEnd('.')
            val portPart = if (isDefaultPort) "" else ":${parsed.port}"

            val collapsedPath = parsed.encodedPath
                .replace(Regex("/+"), "/")
                .let { path ->
                    when {
                        path.isEmpty() || path == "/" -> ""
                        path.endsWith("/") -> path.trimEnd('/')
                        else -> path
                    }
                }

            val queryPairs = ArrayList<Pair<String, String>>(parsed.querySize)
            for (i in 0 until parsed.querySize) {
                val name = parsed.queryParameterName(i)
                if (name.lowercase() in TRACKING_PARAMS) continue
                val value = parsed.queryParameterValue(i).orEmpty()
                queryPairs += name to value
            }
            queryPairs.sortWith(compareBy({ it.first }, { it.second }))
            val queryPart = if (queryPairs.isEmpty()) {
                ""
            } else {
                "?" + queryPairs.joinToString("&") { (k, v) -> "$k=$v" }
            }

            val rawFragment = parsed.fragment?.trim().orEmpty()
            val fragmentPart = when {
                rawFragment.startsWith("/") || rawFragment.startsWith("!") -> {
                    "#" + rawFragment.trimEnd('/')
                }
                else -> ""
            }

            return "$scheme://$host$portPart$collapsedPath$queryPart$fragmentPart"
        }

        // Fallback for non-HTTP(S) schemes (hoshimi://, about:, file:, javascript:, etc.)
        val withoutEmptyFragment = trimmed.substringBefore('#')
        val schemeIdx = withoutEmptyFragment.indexOf(':')
        val normalized = if (schemeIdx > 0) {
            val scheme = withoutEmptyFragment.substring(0, schemeIdx).lowercase()
            val rest = withoutEmptyFragment.substring(schemeIdx)
            "$scheme$rest"
        } else {
            withoutEmptyFragment
        }
        return normalized.trimEnd('/')
    }

    fun areEquivalent(a: String, b: String): Boolean {
        val ka = canonicalKey(a)
        val kb = canonicalKey(b)
        return ka.isNotEmpty() && ka == kb
    }

    fun findExisting(
        items: List<BookmarkItemEntity>,
        url: String,
        excludeId: String? = null
    ): BookmarkItemEntity? {
        val targetKey = canonicalKey(url)
        if (targetKey.isEmpty()) return null
        return items.firstOrNull { item ->
            (excludeId == null || item.id != excludeId) && canonicalKey(item.url) == targetKey
        }
    }
}
