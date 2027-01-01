package io.github.daisukikaffuchino.hoshimi.routing

import java.net.URLEncoder

data class SearchShortcut(
    val keyword: String,
    val engineName: String,
    val template: String
)

data class SearchShortcutMatch(
    val shortcut: SearchShortcut,
    val query: String,
    val resolvedUrl: String
)

/**
 * Resolves quick omnibox search prefixes such as `g kotlin`, `b weather`, `bd map`, `gh repo`, `w rust`.
 */
object SearchShortcutResolver {

    val BUILTIN_SHORTCUTS: List<SearchShortcut> = listOf(
        SearchShortcut("g", "Google", "https://www.google.com/search?q=%s"),
        SearchShortcut("b", "Bing", "https://www.bing.com/search?q=%s"),
        SearchShortcut("bd", "百度", "https://www.baidu.com/s?wd=%s"),
        SearchShortcut("ddg", "DuckDuckGo", "https://duckduckgo.com/?q=%s"),
        SearchShortcut("d", "DuckDuckGo", "https://duckduckgo.com/?q=%s"),
        SearchShortcut("sg", "搜狗", "https://www.sogou.com/web?query=%s"),
        SearchShortcut("s", "搜狗", "https://www.sogou.com/web?query=%s"),
        SearchShortcut("gh", "GitHub", "https://github.com/search?q=%s"),
        SearchShortcut("w", "Wikipedia", "https://zh.wikipedia.org/wiki/Special:Search?search=%s"),
        SearchShortcut("wiki", "Wikipedia", "https://zh.wikipedia.org/wiki/Special:Search?search=%s")
    )

    private val BY_KEYWORD: Map<String, SearchShortcut> =
        BUILTIN_SHORTCUTS.associateBy { it.keyword.lowercase() }

    private val SHORTCUT_REGEX = Regex("""^([a-zA-Z]{1,6})\s+(.+)$""")

    fun parse(rawInput: String): SearchShortcutMatch? {
        val trimmed = rawInput.trim()
        val match = SHORTCUT_REGEX.matchEntire(trimmed) ?: return null
        val keyword = match.groupValues[1].lowercase()
        val query = match.groupValues[2].trim()
        if (query.isEmpty()) return null
        val shortcut = BY_KEYWORD[keyword] ?: return null
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name()).replace("+", "%20")
        val url = if (shortcut.template.contains("%s")) {
            shortcut.template.replace("%s", encoded)
        } else {
            shortcut.template + encoded
        }
        return SearchShortcutMatch(shortcut = shortcut, query = query, resolvedUrl = url)
    }
}
