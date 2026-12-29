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

    @Test
    fun recommendedLiveCountAndThumbnailCacheScaleWithDeviceRam() {
        val gib = 1024L * 1024L * 1024L

        assertEquals(8, TabFreezePool.recommendedMaxLiveCount(0L, false))
        assertEquals(6, TabFreezePool.recommendedMaxLiveCount(3L * gib, false))
        assertEquals(6, TabFreezePool.recommendedMaxLiveCount(4L * gib, false))
        assertEquals(6, TabFreezePool.recommendedMaxLiveCount(16L * gib, true))
        assertEquals(12, TabFreezePool.recommendedMaxLiveCount(8L * gib, false))
        assertEquals(16, TabFreezePool.recommendedMaxLiveCount(12L * gib, false))
        assertEquals(20, TabFreezePool.recommendedMaxLiveCount(16L * gib, false))

        assertEquals(6 * 1024 * 1024, TabFreezePool.recommendedThumbnailCacheBytes(0L, false))
        assertEquals(6 * 1024 * 1024, TabFreezePool.recommendedThumbnailCacheBytes(4L * gib, false))
        assertEquals(6 * 1024 * 1024, TabFreezePool.recommendedThumbnailCacheBytes(12L * gib, true))
        assertEquals(10 * 1024 * 1024, TabFreezePool.recommendedThumbnailCacheBytes(8L * gib, false))
        assertEquals(16 * 1024 * 1024, TabFreezePool.recommendedThumbnailCacheBytes(12L * gib, false))
    }

    @Test
    fun trimToProtectsActiveTabAndEvictsLeastRecentlyUsed() {
        val pool = TabFreezePool(maxLiveCount = 12)
        for (i in 1..6) {
            pool.markLive("t$i", activeTabId = "t$i")
        }
        // Promote t1 so it stays alive during trim.
        pool.touch("t1")
        // t2, t3, t4, t5, t6, t1 (oldest -> newest)
        val evicted = pool.trimTo(targetMaxLiveCount = 3, protectedTabId = "t2")
        assertEquals(listOf("t3", "t4", "t5"), evicted)
        assertTrue(pool.isLive("t2"))
        assertTrue(pool.isLive("t6"))
        assertTrue(pool.isLive("t1"))
        assertEquals(3, pool.liveCount())
    }

    @Test
    fun decideTrimMapsAllAndroidTrimLevelsAppropriately() {
        assertEquals(
            TabTrimDecision(targetLiveWebViews = null, clearThumbnails = false, trimThumbnailsHalf = false),
            TabFreezePool.decideTrim(5, maxLiveCount = 12)
        )
        assertEquals(
            TabTrimDecision(targetLiveWebViews = null, clearThumbnails = false, trimThumbnailsHalf = false),
            TabFreezePool.decideTrim(TabFreezePool.TRIM_LEVEL_UI_HIDDEN, maxLiveCount = 12)
        )
        assertEquals(
            TabTrimDecision(targetLiveWebViews = 4, clearThumbnails = false, trimThumbnailsHalf = true),
            TabFreezePool.decideTrim(TabFreezePool.TRIM_LEVEL_RUNNING_LOW, maxLiveCount = 12)
        )
        assertEquals(
            TabTrimDecision(targetLiveWebViews = 4, clearThumbnails = false, trimThumbnailsHalf = true),
            TabFreezePool.decideTrim(TabFreezePool.TRIM_LEVEL_BACKGROUND, maxLiveCount = 12)
        )
        assertEquals(
            TabTrimDecision(targetLiveWebViews = 1, clearThumbnails = true, trimThumbnailsHalf = false),
            TabFreezePool.decideTrim(TabFreezePool.TRIM_LEVEL_RUNNING_CRITICAL, maxLiveCount = 12)
        )
        assertEquals(
            TabTrimDecision(targetLiveWebViews = 1, clearThumbnails = true, trimThumbnailsHalf = false),
            TabFreezePool.decideTrim(TabFreezePool.TRIM_LEVEL_MODERATE, maxLiveCount = 12)
        )
        assertEquals(
            TabTrimDecision(targetLiveWebViews = 1, clearThumbnails = true, trimThumbnailsHalf = false),
            TabFreezePool.decideTrim(TabFreezePool.TRIM_LEVEL_COMPLETE, maxLiveCount = 12)
        )
    }

    @Test
    fun supportsMaxLiveCountUpToFiftyAndRejectsOutOfRangeValues() {
        val pool = TabFreezePool(maxLiveCount = TabFreezePool.MAX_SUPPORTED_LIVE_WEBVIEWS)
        assertEquals(50, pool.maxLiveCount)

        val rejectedZero = runCatching { TabFreezePool(maxLiveCount = 0) }.isFailure
        val rejectedTooHigh = runCatching { TabFreezePool(maxLiveCount = 51) }.isFailure
        assertTrue(rejectedZero)
        assertTrue(rejectedTooHigh)
    }
}
