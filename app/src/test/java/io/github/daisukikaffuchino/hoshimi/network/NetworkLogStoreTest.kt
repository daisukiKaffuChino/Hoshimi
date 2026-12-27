package io.github.daisukikaffuchino.hoshimi.network

import io.github.daisukikaffuchino.hoshimi.adblock.AdBlockResourceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkLogStoreTest {

    @Test
    fun recordsNewestFirstIgnoresNonHttpAndEvictsBeyondCap() {
        val store = NetworkLogStore()
        store.record("tab1", "data:text/html,hi", AdBlockResourceType.OTHER, blocked = false, isMainFrame = false)
        store.record("tab1", "https://appassets.androidplatform.net/favicon.ico", AdBlockResourceType.IMAGE, blocked = false, isMainFrame = false)
        assertEquals(0, store.countForTab("tab1"))

        store.record("tab1", "https://example.com/app.js?v=1", AdBlockResourceType.SCRIPT, blocked = false, isMainFrame = false, timestampMs = 100L)
        store.record("tab1", "https://ads.example.com/pixel.gif", AdBlockResourceType.IMAGE, blocked = true, isMainFrame = false, timestampMs = 200L)

        val items = store.getForTab("tab1")
        assertEquals(2, items.size)
        assertTrue(items[0].blocked)
        assertEquals("gif", items[0].extension)
        assertFalse(items[1].blocked)
        assertEquals("js", items[1].extension)

        for (i in 1..(NetworkLogStore.MAX_ENTRIES_PER_TAB + 10)) {
            store.record("tab2", "https://example.com/r/$i.png", AdBlockResourceType.IMAGE, blocked = false, isMainFrame = false)
        }
        assertEquals(NetworkLogStore.MAX_ENTRIES_PER_TAB, store.countForTab("tab2"))
        assertTrue(store.getForTab("tab2").first().url.endsWith("${NetworkLogStore.MAX_ENTRIES_PER_TAB + 10}.png"))

        store.clearForTab("tab1")
        assertEquals(0, store.countForTab("tab1"))
    }

    @Test
    fun extractsExtensionsAndBadgesCleanly() {
        assertEquals("js", NetworkLogStore.extractExtension("https://cdn.example.com/main.js?foo=1#bar"))
        assertEquals("woff2", NetworkLogStore.extractExtension("https://cdn.example.com/font.WOFF2"))
        assertEquals("", NetworkLogStore.extractExtension("https://example.com/noext"))
        assertEquals("doc", NetworkLogStore.badgeLabel(AdBlockResourceType.OTHER, "", isMainFrame = true))
        assertEquals("xhr", NetworkLogStore.badgeLabel(AdBlockResourceType.XMLHTTPREQUEST, "", isMainFrame = false))
        assertEquals("gif", NetworkLogStore.badgeLabel(AdBlockResourceType.IMAGE, "gif", isMainFrame = false))
    }
}
