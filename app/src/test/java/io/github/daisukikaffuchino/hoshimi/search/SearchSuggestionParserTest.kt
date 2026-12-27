package io.github.daisukikaffuchino.hoshimi.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchSuggestionParserTest {

    @Test
    fun buildsSuggestEndpointMatchingConfiguredEngine() {
        assertTrue(
            SearchSuggestionParser.buildSuggestEndpoint("kotlin", "https://www.google.com/search?q=%s")
                .startsWith("https://suggestqueries.google.com/")
        )
        assertTrue(
            SearchSuggestionParser.buildSuggestEndpoint("kotlin", "https://duckduckgo.com/?q=%s")
                .startsWith("https://duckduckgo.com/ac/")
        )
        assertTrue(
            SearchSuggestionParser.buildSuggestEndpoint("kotlin", "https://www.bing.com/search?q=%s")
                .startsWith("https://api.bing.com/osjson.aspx")
        )
        assertTrue(
            SearchSuggestionParser.buildSuggestEndpoint("kotlin", "https://www.baidu.com/s?wd=%s")
                .startsWith("https://suggestion.baidu.com/su")
        )
    }

    @Test
    fun parsesOpenSearchAndUnicodeEscapedSuggestions() {
        val payload = """["kot",["kotlin","kotlin coroutines","kotlin \u4e2d\u6587","kotlin \"dsl\""]]"""
        val items = SearchSuggestionParser.parseOpenSearchSuggestions(payload)
        assertEquals(
            listOf("kotlin", "kotlin coroutines", "kotlin 中文", "kotlin \"dsl\""),
            items
        )
    }

    @Test
    fun parsesDuckDuckGoPhraseObjectsAndHandlesMalformedJsonGracefully() {
        val ddg = """[{"phrase":"hoshimi"},{"phrase":"hoshimi browser"}]"""
        assertEquals(listOf("hoshimi", "hoshimi browser"), SearchSuggestionParser.parseOpenSearchSuggestions(ddg))
        assertEquals(emptyList<String>(), SearchSuggestionParser.parseOpenSearchSuggestions(""))
        assertEquals(emptyList<String>(), SearchSuggestionParser.parseOpenSearchSuggestions("{invalid"))
    }
}
