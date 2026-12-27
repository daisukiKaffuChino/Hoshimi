package io.github.daisukikaffuchino.hoshimi.routing

/**
 * Pure-Kotlin helper that splits an HTTP(S) URL into security scheme, host/authority,
 * and trailing path/query/fragment ranges for Page Info display highlighting.
 */
object UrlHighlightFormatter {

    data class UrlHighlightSegments(
        val isHttps: Boolean,
        val isHttp: Boolean,
        val schemeRange: IntRange,
        val hostRange: IntRange,
        val tailRange: IntRange?
    )

    fun parse(url: String): UrlHighlightSegments? {
        val isHttps = url.startsWith("https://", ignoreCase = true)
        val isHttp = !isHttps && url.startsWith("http://", ignoreCase = true)
        if (!isHttps && !isHttp) return null

        val schemeEnd = if (isHttps) 8 else 7
        var authorityEnd = url.length
        for (i in schemeEnd until url.length) {
            val ch = url[i]
            if (ch == '/' || ch == '?' || ch == '#') {
                authorityEnd = i
                break
            }
        }

        val atIndex = url.indexOf('@', startIndex = schemeEnd)
        val hostStart = if (atIndex in schemeEnd until authorityEnd) atIndex + 1 else schemeEnd
        if (hostStart >= authorityEnd) return null

        val tailRange = if (authorityEnd < url.length) authorityEnd until url.length else null
        return UrlHighlightSegments(
            isHttps = isHttps,
            isHttp = isHttp,
            schemeRange = 0 until schemeEnd,
            hostRange = hostStart until authorityEnd,
            tailRange = tailRange
        )
    }
}
