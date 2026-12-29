package io.github.daisukikaffuchino.hoshimi.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationInputResolverTest {

    @Test
    fun resolvesDirectSchemesVerbatim() {
        assertEquals("https://example.com/a?b=1", NavigationInputResolver.resolveUserInput("https://example.com/a?b=1"))
        assertEquals("http://192.168.1.1", NavigationInputResolver.resolveUserInput("http://192.168.1.1"))
        assertEquals("hoshimi://bookmarks", NavigationInputResolver.resolveUserInput("hoshimi://bookmarks"))
        assertEquals("chrome://crash", NavigationInputResolver.resolveUserInput("chrome://crash"))
        assertEquals("file:///sdcard/index.html", NavigationInputResolver.resolveUserInput("file:///sdcard/index.html"))
        assertEquals("content://media/external/file/1", NavigationInputResolver.resolveUserInput("content://media/external/file/1"))
        assertEquals("view-source:https://example.com", NavigationInputResolver.resolveUserInput("view-source:https://example.com"))
    }

    @Test
    fun resolvesBareDomainsLocalhostAndIpv4() {
        assertEquals("https://kotlinlang.org/docs", NavigationInputResolver.resolveUserInput("kotlinlang.org/docs"))
        assertEquals("http://localhost:8080/api", NavigationInputResolver.resolveUserInput("localhost:8080/api"))
        assertEquals("http://192.168.1.10:3000", NavigationInputResolver.resolveUserInput("192.168.1.10:3000"))
    }

    @Test
    fun formatsPlainSearchQueriesAndInvalidIpsAsSearch() {
        assertEquals(
            "https://www.bing.com/search?q=hoshimi%20browser",
            NavigationInputResolver.resolveUserInput("hoshimi browser")
        )
        assertEquals(
            "https://duckduckgo.com/?q=999.999.1.1",
            NavigationInputResolver.resolveUserInput("999.999.1.1", "https://duckduckgo.com/?q=%s")
        )
    }

    @Test
    fun extractsUrlFromSharedTextOrFallsBackToSearch() {
        assertEquals(
            "https://example.com/post/42",
            NavigationInputResolver.resolveSharedText("Look at this: https://example.com/post/42.")
        )
        assertEquals(
            "https://www.bing.com/search?q=plain%20shared%20note",
            NavigationInputResolver.resolveSharedText("plain shared note")
        )
    }

    @Test
    fun convertsInlineSchemeToDataHtmlUri() {
        val resolved = NavigationInputResolver.resolveUserInput("inline:<h1>Hi</h1>")
        assertTrue(resolved.startsWith("data:text/html;charset=utf-8,"))
        assertTrue(resolved.contains("Hi"))
    }

    @Test
    fun checksHttpAndHttpsSchemesStrictlyAndCaseInsensitively() {
        assertTrue("http://example.com".isHttpOrHttpsUrl())
        assertTrue("https://example.com/path".isHttpOrHttpsUrl())
        assertTrue("HTTPS://EXAMPLE.COM".isHttpOrHttpsUrl())
        assertTrue("Http://localhost:8080".isHttpOrHttpsUrl())
        assertFalse("http-bad://example.com".isHttpOrHttpsUrl())
        assertFalse("http".isHttpOrHttpsUrl())
        assertFalse("javascript:alert(1)".isHttpOrHttpsUrl())
        assertFalse("file:///etc/hosts".isHttpOrHttpsUrl())
        assertFalse("".isHttpOrHttpsUrl())
    }
}
