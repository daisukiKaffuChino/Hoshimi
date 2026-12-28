package io.github.daisukikaffuchino.hoshimi.tabs

/**
 * Pure domain metadata for a browser tab.
 * Incognito tabs are strictly memory-only and never persisted to Room `tabs` or `history`.
 */
data class TabRecord(
    val id: String,
    val url: String = "",
    val title: String = "",
    val isIncognito: Boolean = false,
    val isFrozen: Boolean = false,
    val isPinned: Boolean = false,
    val stateFilePath: String? = null,
    val ordering: Int = 0,
    val lastVisitedAt: Long = System.currentTimeMillis()
) {
    fun toFlags(): Int {
        var mask = 0
        if (isPinned) mask = mask or FLAG_PINNED
        if (isFrozen) mask = mask or FLAG_FROZEN
        return mask
    }

    companion object {
        const val FLAG_PINNED = 1 shl 0
        const val FLAG_FROZEN = 1 shl 1
    }
}

data class TabManagerUiState(
    val tabs: List<TabRecord> = emptyList(),
    val activeTabId: String? = null,
    val liveWebViewCount: Int = 0,
    val incognitoMultiProfileSupported: Boolean = true,
    val thumbnailVersions: Map<String, Long> = emptyMap()
) {
    val activeTab: TabRecord?
        get() = tabs.firstOrNull { it.id == activeTabId }

    val incognitoCount: Int
        get() = tabs.count { it.isIncognito }

    val isActiveIncognito: Boolean
        get() = activeTab?.isIncognito == true
}
