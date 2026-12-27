package io.github.daisukikaffuchino.hoshimi.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlHighlightFormatterTest {

    @Test
    fun parsesHttpsWithPath() {
        val url = "https://coser.tv/zh-hans/"
        val seg = UrlHighlightFormatter.parse(url)
        assertNotNull(seg)
        seg!!
        assertTrue(seg.isHttps)
        assertFalse(seg.isHttp)
        assertEquals("https://", url.substring(seg.schemeRange))
        assertEquals("coser.tv", url.substring(seg.hostRange))
        assertEquals("/zh-hans/", url.substring(seg.tailRange!!))
    }

    @Test
    fun parsesHttpsWithRootSlash() {
        val url = "https://0fff.top/"
        val seg = UrlHighlightFormatter.parse(url)!!
        assertTrue(seg.isHttps)
        assertEquals("https://", url.substring(seg.schemeRange))
        assertEquals("0fff.top", url.substring(seg.hostRange))
        assertEquals("/", url.substring(seg.tailRange!!))
    }

    @Test
    fun parsesHttpsWithoutTail() {
        val url = "https://example.com"
        val seg = UrlHighlightFormatter.parse(url)!!
        assertTrue(seg.isHttps)
        assertEquals("https://", url.substring(seg.schemeRange))
        assertEquals("example.com", url.substring(seg.hostRange))
        assertNull(seg.tailRange)
    }

    @Test
    fun parsesHttpWithPortQueryAndFragment() {
        val url = "http://111.228.57.63:8080/admin?x=1#top"
        val seg = UrlHighlightFormatter.parse(url)!!
        assertFalse(seg.isHttps)
        assertTrue(seg.isHttp)
        assertEquals("http://", url.substring(seg.schemeRange))
        assertEquals("111.228.57.63:8080", url.substring(seg.hostRange))
        assertEquals("/admin?x=1#top", url.substring(seg.tailRange!!))
    }

    @Test
    fun parsesHttpsWithUserInfo() {
        val url = "https://user:pass@example.com/p"
        val seg = UrlHighlightFormatter.parse(url)!!
        assertTrue(seg.isHttps)
        assertEquals("https://", url.substring(seg.schemeRange))
        assertEquals("example.com", url.substring(seg.hostRange))
        assertEquals("/p", url.substring(seg.tailRange!!))
    }

    @Test
    fun returnsNullForNonHttpAndMalformedUrls() {
        assertNull(UrlHighlightFormatter.parse("about:home"))
        assertNull(UrlHighlightFormatter.parse("file:///tmp/a.html"))
        assertNull(UrlHighlightFormatter.parse("https:///only-path"))
    }
}
