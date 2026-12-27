package io.github.daisukikaffuchino.hoshimi.tabs

/**
 * Pure-Kotlin LRU coordinator enforcing the 4–5 live WebView memory cap.
 *
 * Whenever activating/mounting a tab causes live WebViews to exceed [maxLiveCount],
 * selects the least-recently-used non-active live tab(s) to freeze using `WebView.saveState()`.
 */
class TabFreezePool(
    val maxLiveCount: Int = DEFAULT_MAX_LIVE_WEBVIEWS
) {
    init {
        require(maxLiveCount in 1..16) { "maxLiveCount must be in 1..16, got $maxLiveCount" }
    }

    // Insertion-ordered map with accessOrder = true tracks recency cleanly in O(1).
    private val liveOrder = LinkedHashMap<String, Unit>(maxLiveCount + 2, 0.75f, true)

    @Synchronized
    fun markLive(tabId: String, activeTabId: String?): List<String> {
        liveOrder[tabId] = Unit
        return collectEvictions(protectedTabId = activeTabId ?: tabId)
    }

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

    private fun collectEvictions(protectedTabId: String): List<String> {
        if (liveOrder.size <= maxLiveCount) return emptyList()
        val victims = mutableListOf<String>()
        val iterator = liveOrder.keys.iterator()
        while (liveOrder.size > maxLiveCount && iterator.hasNext()) {
            val candidate = iterator.next()
            if (candidate == protectedTabId) continue
            iterator.remove()
            victims += candidate
        }
        return victims
    }

    companion object {
        const val DEFAULT_MAX_LIVE_WEBVIEWS = 4
    }
}
