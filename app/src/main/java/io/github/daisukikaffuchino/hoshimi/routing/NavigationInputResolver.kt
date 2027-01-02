package io.github.daisukikaffuchino.hoshimi.routing

import java.net.URLEncoder

/**
 * Pure Kotlin URL / search-query resolver shared by [ShellActivity], [TrampolineActivity],
 * and [SearchActivity].
 */
object NavigationInputResolver {

    const val DEFAULT_SEARCH_TEMPLATE = "https://www.bing.com/search?q=%s"

    private val DIRECT_SCHEME_PREFIXES = listOf(
        "http://",
        "https://",
        "file://",
        "content://",
        "hoshimi://",
        "about:",
        "javascript:",
        "data:",
        "chrome://",
        "view-source:"
    )

    private val URL_IN_TEXT_REGEX = Regex(
        """https?://[^\s<>'"()，。；！？、（）【】《》「」『』“”‘’]+""",
        RegexOption.IGNORE_CASE
    )

    private val IPV4_REGEX = Regex(
        """^(\d{1,3}\.){3}\d{1,3}(:\d+)?(/.*)?$"""
    )

    private val LOCALHOST_REGEX = Regex(
        """^localhost(:\d+)?(/.*)?$""",
        RegexOption.IGNORE_CASE
    )

    private val DOMAIN_LIKE_REGEX = Regex(
        """^[a-zA-Z0-9-]+(\.[a-zA-Z0-9-]+)*\.([a-zA-Z]{2,}|xn--[a-zA-Z0-9-]+)(:\d+)?(/.*)?$"""
    )

    fun resolveUserInput(
        rawInput: String,
        searchTemplate: String = DEFAULT_SEARCH_TEMPLATE
    ): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return ""

        val lower = trimmed.lowercase()
        if (lower.startsWith("inline:")) {
            val payload = trimmed.substringAfter(':').trim()
            return if (payload.isNotEmpty()) {
                "data:text/html;charset=utf-8," + encodeComponent(payload)
            } else {
                ""
            }
        }

        if (DIRECT_SCHEME_PREFIXES.any { lower.startsWith(it) }) {
            return trimmed
        }

        if (!trimmed.any { it.isWhitespace() }) {
            if (LOCALHOST_REGEX.matches(trimmed) || isValidIpv4Host(trimmed)) {
                return "http://$trimmed"
            }
            if (DOMAIN_LIKE_REGEX.matches(trimmed)) {
                return "https://$trimmed"
            }
        }

        SearchShortcutResolver.parse(trimmed)?.let { return it.resolvedUrl }

        return formatSearchUrl(trimmed, searchTemplate)
    }

    fun resolveSharedText(
        sharedText: String,
        searchTemplate: String = DEFAULT_SEARCH_TEMPLATE
    ): String {
        val trimmed = sharedText.trim()
        if (trimmed.isEmpty()) return ""

        val extractedUrl = URL_IN_TEXT_REGEX.find(trimmed)?.value
            ?.trimEnd('.', ',', ';', ')', ']', '!', '"', '。', '，', '；', '）', '】', '！', '》', '”', '’')
        if (!extractedUrl.isNullOrEmpty() && extractedUrl.isHttpOrHttpsUrl()) {
            return extractedUrl
        }
        val candidate = resolveUserInput(trimmed, searchTemplate)
        return if (candidate.isHttpOrHttpsUrl()) {
            candidate
        } else {
            formatSearchUrl(trimmed, searchTemplate)
        }
    }

    fun formatSearchUrl(
        query: String,
        searchTemplate: String = DEFAULT_SEARCH_TEMPLATE
    ): String {
        val encoded = encodeComponent(query.trim())
        val template = searchTemplate.ifBlank { DEFAULT_SEARCH_TEMPLATE }
        return if (template.contains("%s")) {
            template.replace("%s", encoded)
        } else {
            template + encoded
        }
    }

    private fun isValidIpv4Host(candidate: String): Boolean {
        if (!IPV4_REGEX.matches(candidate)) return false
        val hostPart = candidate.substringBefore('/').substringBefore(':')
        return hostPart.split('.').all { octet ->
            val n = octet.toIntOrNull()
            n != null && n in 0..255
        }
    }

    private fun encodeComponent(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")
}
