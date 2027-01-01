package io.github.daisukikaffuchino.hoshimi.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchShortcutResolverTest {

    @Test
    fun parsesAllBuiltinPrefixesCaseInsensitively() {
        val g = SearchShortcutResolver.parse("G kotlin coroutines")
        assertNotNull(g)
        assertEquals("Google", g!!.shortcut.engineName)
        assertEquals("kotlin coroutines", g.query)
        assertEquals("https://www.google.com/search?q=kotlin%20coroutines", g.resolvedUrl)

        assertEquals(
            "https://www.bing.com/search?q=weather",
            SearchShortcutResolver.parse("b weather")?.resolvedUrl
        )
        assertEquals(
            "https://www.baidu.com/s?wd=%E6%98%9F%E8%A7%81",
            SearchShortcutResolver.parse("bd 星见")?.resolvedUrl
        )
        assertEquals(
            "https://duckduckgo.com/?q=privacy",
            SearchShortcutResolver.parse("ddg privacy")?.resolvedUrl
        )
        assertEquals(
            "https://duckduckgo.com/?q=privacy",
            SearchShortcutResolver.parse("d privacy")?.resolvedUrl
        )
        assertEquals(
            "https://www.sogou.com/web?query=news",
            SearchShortcutResolver.parse("sg news")?.resolvedUrl
        )
        assertEquals(
            "https://github.com/search?q=hoshimi",
            SearchShortcutResolver.parse("gh hoshimi")?.resolvedUrl
        )
        assertEquals(
            "https://zh.wikipedia.org/wiki/Special:Search?search=Rust",
            SearchShortcutResolver.parse("w Rust")?.resolvedUrl
        )
        assertEquals(
            "https://zh.wikipedia.org/wiki/Special:Search?search=Rust",
            SearchShortcutResolver.parse("wiki Rust")?.resolvedUrl
        )
    }

    @Test
    fun ignoresUnknownPrefixesAndEmptyQueries() {
        assertNull(SearchShortcutResolver.parse("xyz hello"))
        assertNull(SearchShortcutResolver.parse("g"))
        assertNull(SearchShortcutResolver.parse("g   "))
        assertNull(SearchShortcutResolver.parse("https://example.com"))
    }

    @Test
    fun integratesWithNavigationInputResolver() {
        val resolved = NavigationInputResolver.resolveUserInput(
            "gh android browser",
            "https://www.bing.com/search?q=%s"
        )
        assertTrue(resolved.startsWith("https://github.com/search?q=android%20browser"))
    }
}
