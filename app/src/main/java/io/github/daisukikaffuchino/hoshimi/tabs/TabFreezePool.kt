package io.github.daisukikaffuchino.hoshimi.tabs

/**
 * Decision produced for an Android `onTrimMemory` callback level.
 */
data class TabTrimDecision(
    val targetLiveWebViews: Int?,
    val clearThumbnails: Boolean,
    val trimThumbnailsHalf: Boolean
)

/**
 * Pure-Kotlin LRU coordinator enforcing an adaptive live WebView memory cap
 * and handling system memory-trim requests.
 *
 * Whenever activating/mounting a tab causes live WebViews to exceed [maxLiveCount],
 * selects the least-recently-used non-active live tab(s) to freeze using `WebView.saveState()`.
 */
class TabFreezePool(
    val maxLiveCount: Int = DEFAULT_MAX_LIVE_WEBVIEWS
) {
    init {
        require(maxLiveCount in 1..MAX_SUPPORTED_LIVE_WEBVIEWS) {
            "maxLiveCount must be in 1..$MAX_SUPPORTED_LIVE_WEBVIEWS, got $maxLiveCount"
        }
    }

    // Insertion-ordered map with accessOrder = true tracks recency cleanly in O(1).
    private val liveOrder = LinkedHashMap<String, Unit>(maxLiveCount + 2, 0.75f, true)

    @Synchronized
    fun markLive(tabId: String, activeTabId: String?): List<String> {
        liveOrder[tabId] = Unit
        return collectEvictionsTo(targetLimit = maxLiveCount, protectedTabId = activeTabId ?: tabId)
    }

    @Synchronized
    fun trimTo(targetMaxLiveCount: Int, protectedTabId: String?): List<String> =
        collectEvictionsTo(
            targetLimit = targetMaxLiveCount.coerceAtLeast(1),
            protectedTabId = protectedTabId
        )

    @Synchronized
    fun touch(tabId: String) {
        if (liveOrder.containsKey(tabId)) {
            liveOrder[tabId] = Unit
        }
    }

    @Synchronized
    fun markRemovedOrFrozen(tabId: String) {
        liveOrder.remove(tabId)
    }

    @Synchronized
    fun isLive(tabId: String): Boolean = liveOrder.containsKey(tabId)

    @Synchronized
    fun liveCount(): Int = liveOrder.size

    @Synchronized
    fun liveTabIdsMostRecentLast(): List<String> = liveOrder.keys.toList()

    @Synchronized
    fun clear() {
        liveOrder.clear()
    }

    private fun collectEvictionsTo(targetLimit: Int, protectedTabId: String?): List<String> {
        if (liveOrder.size <= targetLimit) return emptyList()
        val victims = mutableListOf<String>()
        val iterator = liveOrder.keys.iterator()
        while (liveOrder.size > targetLimit && iterator.hasNext()) {
            val candidate = iterator.next()
            if (candidate == protectedTabId) continue
            iterator.remove()
            victims += candidate
        }
        return victims
    }

    companion object {
        const val DEFAULT_MAX_LIVE_WEBVIEWS = 8
        const val MAX_SUPPORTED_LIVE_WEBVIEWS = 50
        private const val BYTES_PER_GIB = 1024L * 1024L * 1024L

        // Mirrors android.content.ComponentCallbacks2 constants for pure JVM testing.
        const val TRIM_LEVEL_RUNNING_LOW = 10
        const val TRIM_LEVEL_RUNNING_CRITICAL = 15
        const val TRIM_LEVEL_UI_HIDDEN = 20
        const val TRIM_LEVEL_BACKGROUND = 40
        const val TRIM_LEVEL_MODERATE = 60
        const val TRIM_LEVEL_COMPLETE = 80

        fun recommendedMaxLiveCount(totalRamBytes: Long, isLowRamDevice: Boolean): Int {
            if (totalRamBytes <= 0L) return DEFAULT_MAX_LIVE_WEBVIEWS
            return when {
                isLowRamDevice || totalRamBytes <= 4L * BYTES_PER_GIB -> 6
                totalRamBytes <= 8L * BYTES_PER_GIB -> 12
                totalRamBytes <= 12L * BYTES_PER_GIB -> 16
                else -> 20
            }
        }

        fun recommendedThumbnailCacheBytes(totalRamBytes: Long, isLowRamDevice: Boolean): Int {
            if (totalRamBytes <= 0L) return TabThumbnailCache.DEFAULT_MAX_BYTES
            return when {
                isLowRamDevice || totalRamBytes <= 4L * BYTES_PER_GIB -> 6 * 1024 * 1024
                totalRamBytes <= 8L * BYTES_PER_GIB -> 10 * 1024 * 1024
                else -> 16 * 1024 * 1024
            }
        }

        fun decideTrim(level: Int, maxLiveCount: Int): TabTrimDecision = when {
            level >= TRIM_LEVEL_MODERATE || level == TRIM_LEVEL_RUNNING_CRITICAL -> {
                TabTrimDecision(
                    targetLiveWebViews = 1,
                    clearThumbnails = true,
                    trimThumbnailsHalf = false
                )
            }
            level == TRIM_LEVEL_BACKGROUND || level == TRIM_LEVEL_RUNNING_LOW -> {
                TabTrimDecision(
                    targetLiveWebViews = minOf(4, maxLiveCount),
                    clearThumbnails = false,
                    trimThumbnailsHalf = true
                )
            }
            else -> {
                TabTrimDecision(
                    targetLiveWebViews = null,
                    clearThumbnails = false,
                    trimThumbnailsHalf = false
                )
            }
        }
    }
}
