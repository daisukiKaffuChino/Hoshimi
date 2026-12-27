package io.github.daisukikaffuchino.hoshimi.tabs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TabFreezePoolTest {

    @Test
    fun capsLiveWebViewsAtFourAndEvictsLeastRecentlyUsedAcrossTwelveTabs() {
        val pool = TabFreezePool(maxLiveCount = 4)
        val allEvicted = mutableListOf<String>()

        for (i in 1..12) {
            val id = "tab-$i"
            val evicted = pool.markLive(id, activeTabId = id)
            allEvicted += evicted
            assertTrue("Live count must never exceed 4 (at $id)", pool.liveCount() <= 4)
            assertTrue("Active tab $id must remain live", pool.isLive(id))
        }

        assertEquals(4, pool.liveCount())
        assertEquals(listOf("tab-9", "tab-10", "tab-11", "tab-12"), pool.liveTabIdsMostRecentLast())
        assertEquals(
            listOf("tab-1", "tab-2", "tab-3", "tab-4", "tab-5", "tab-6", "tab-7", "tab-8"),
            allEvicted
        )
    }

    @Test
    fun touchingTabPromotesRecencyBeforeEviction() {
        val pool = TabFreezePool(maxLiveCount = 4)
        pool.markLive("t1", "t1")
        pool.markLive("t2", "t2")
        pool.markLive("t3", "t3")
        pool.markLive("t4", "t4")

        // Touch t1 so t2 becomes least recently used.
        pool.touch("t1")

        val evicted = pool.markLive("t5", activeTabId = "t5")
        assertEquals(listOf("t2"), evicted)
        assertTrue(pool.isLive("t1"))
        assertFalse(pool.isLive("t2"))
        assertEquals(4, pool.liveCount())
    }

    @Test
    fun closingLiveTabFreesCapacityWithoutUnnecessaryEviction() {
        val pool = TabFreezePool(maxLiveCount = 4)
        pool.markLive("t1", "t1")
        pool.markLive("t2", "t2")
        pool.markLive("t3", "t3")
        pool.markLive("t4", "t4")
        pool.markRemovedOrFrozen("t3")

        val evicted = pool.markLive("t5", activeTabId = "t5")
        assertTrue(evicted.isEmpty())
        assertEquals(4, pool.liveCount())
    }
}
