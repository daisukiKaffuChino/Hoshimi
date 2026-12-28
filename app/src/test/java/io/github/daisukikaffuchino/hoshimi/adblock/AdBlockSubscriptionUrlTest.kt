package io.github.daisukikaffuchino.hoshimi.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AdBlockSubscriptionUrlTest {

    @Test
    fun normalizesEquivalentSubscriptionUrls() {
        val base = "https://easylist.to/easylist/easylist.txt"
        assertEquals(base, AdBlockManager.normalizeSubscriptionUrl("  $base  "))
        assertEquals(base, AdBlockManager.normalizeSubscriptionUrl("HTTPS://EasyList.TO/easylist/easylist.txt"))
        assertEquals(base, AdBlockManager.normalizeSubscriptionUrl("https://easylist.to:443/easylist/easylist.txt"))
        assertEquals(base, AdBlockManager.normalizeSubscriptionUrl("https://easylist.to/easylist/easylist.txt#section"))
        assertEquals(base, AdBlockManager.normalizeSubscriptionUrl("https://easylist.to/easylist/easylist.txt/"))
    }

    @Test
    fun normalizesHttpDefaultPortAndPreservesQuery() {
        assertEquals(
            "http://example.com/list.txt?v=2",
            AdBlockManager.normalizeSubscriptionUrl("http://Example.COM:80/list.txt?v=2#frag")
        )
        assertNotEquals(
            AdBlockManager.normalizeSubscriptionUrl("https://example.com/list.txt?v=1"),
            AdBlockManager.normalizeSubscriptionUrl("https://example.com/list.txt?v=2")
        )
    }
}
