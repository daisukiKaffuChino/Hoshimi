package io.github.daisukikaffuchino.hoshimi.search

import java.net.URLEncoder

data class SearchSuggestionItem(
    val text: String,
    val url: String? = null,
    val isBookmark: Boolean = false
)

/**
 * Pure Kotlin search suggestion endpoint builder and JSON parser (zero external JSON library).
 * Supports OpenSearch (`["query", ["s1", "s2"]]`) and DuckDuckGo (`[{"phrase":"s1"}]`) responses.
 */
object SearchSuggestionParser {

    fun buildSuggestEndpoint(query: String, searchEngineTemplate: String): String {
        val encoded = URLEncoder.encode(query.trim(), Charsets.UTF_8.name())
        val lower = searchEngineTemplate.lowercase()
        return when {
            lower.contains("duckduckgo.com") -> "https://duckduckgo.com/ac/?q=$encoded&type=list"
            lower.contains("bing.com") -> "https://api.bing.com/osjson.aspx?query=$encoded"
            lower.contains("baidu.com") -> "https://suggestion.baidu.com/su?wd=$encoded&action=opensearch"
            else -> "https://suggestqueries.google.com/complete/search?client=firefox&q=$encoded"
        }
    }

    fun parseOpenSearchSuggestions(rawJson: String, maxItems: Int = 8): List<String> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return emptyList()

        // Format 1: OpenSearch JSON array -> ["query", ["sug1", "sug2", ...]]
        if (trimmed.startsWith("[")) {
            val suggestionsArray = extractSecondArrayElement(trimmed)
            if (suggestionsArray != null) {
                return extractJsonStrings(suggestionsArray, maxItems)
            }
            // Format 2: DuckDuckGo object array -> [{"phrase": "sug1"}, ...]
            return extractPhraseFields(trimmed, maxItems)
        }
        return emptyList()
    }

    fun extractHostFromTemplate(template: String): String {
        val afterScheme = template.substringAfter("://", template)
        return afterScheme.substringBefore('/').substringBefore('?').ifBlank { "search" }
    }

    private fun extractSecondArrayElement(json: String): String? {
        var i = 1 // skip outer '['
        var inString = false
        var escaped = false
        var depth = 0
        var seenFirstComma = false

        while (i < json.length) {
            val c = json[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == '"') {
                    inString = false
                }
            } else {
                when (c) {
                    '"' -> inString = true
                    '[', '{' -> {
                        if (seenFirstComma && depth == 0 && c == '[') {
                            val start = i
                            val end = findMatchingBracket(json, start)
                            return if (end > start) json.substring(start, end + 1) else null
                        }
                        depth++
                    }
                    ']', '}' -> depth--
                    ',' -> if (depth == 0 && !seenFirstComma) {
                        seenFirstComma = true
                    }
                }
            }
            i++
        }
        return null
    }

    private fun findMatchingBracket(json: String, openIndex: Int): Int {
        var depth = 0
        var inString = false
        var escaped = false
        for (i in openIndex until json.length) {
            val c = json[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == '"') {
                    inString = false
                }
            } else {
                when (c) {
                    '"' -> inString = true
                    '[' -> depth++
                    ']' -> {
                        depth--
                        if (depth == 0) return i
                    }
                }
            }
        }
        return -1
    }

    private fun extractJsonStrings(arrayJson: String, maxItems: Int): List<String> {
        val results = ArrayList<String>(maxItems)
        var i = 1
        while (i < arrayJson.length && results.size < maxItems) {
            if (arrayJson[i] == '"') {
                val (value, nextIdx) = readJsonString(arrayJson, i)
                val clean = value.trim()
                if (clean.isNotEmpty()) {
                    results += clean
                }
                i = nextIdx
            } else {
                i++
            }
        }
        return results
    }

    private fun extractPhraseFields(json: String, maxItems: Int): List<String> {
        val results = ArrayList<String>(maxItems)
        val needle = "\"phrase\""
        var idx = 0
        while (results.size < maxItems) {
            val found = json.indexOf(needle, idx)
            if (found < 0) break
            val colon = json.indexOf(':', found + needle.length)
            if (colon < 0) break
            val quoteStart = json.indexOf('"', colon + 1)
            if (quoteStart < 0) break
            val (value, nextIdx) = readJsonString(json, quoteStart)
            val clean = value.trim()
            if (clean.isNotEmpty()) {
                results += clean
            }
            idx = nextIdx
        }
        return results
    }

    private fun readJsonString(json: String, openQuoteIdx: Int): Pair<String, Int> {
        val sb = StringBuilder()
        var i = openQuoteIdx + 1
        while (i < json.length) {
            val c = json[i]
            if (c == '\\' && i + 1 < json.length) {
                when (val next = json[i + 1]) {
                    '"', '\\', '/' -> {
                        sb.append(next)
                        i += 2
                    }
                    'n' -> {
                        sb.append('\n')
                        i += 2
                    }
                    'r' -> {
                        sb.append('\r')
                        i += 2
                    }
                    't' -> {
                        sb.append('\t')
                        i += 2
                    }
                    'u' -> {
                        if (i + 5 < json.length) {
                            val code = json.substring(i + 2, i + 6).toIntOrNull(16)
                            if (code != null) {
                                sb.append(code.toChar())
                            }
                            i += 6
                        } else {
                            i += 2
                        }
                    }
                    else -> {
                        sb.append(next)
                        i += 2
                    }
                }
            } else if (c == '"') {
                return sb.toString() to (i + 1)
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString() to json.length
    }
}
