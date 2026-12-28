package io.github.daisukikaffuchino.hoshimi.tabs

import android.os.Bundle

/**
 * In-memory snapshot of an incognito tab used strictly to survive Activity configuration
 * changes / theme / night-mode `recreate()` inside the same process. Never written to disk.
 */
data class IncognitoTabSnapshot(
    val id: String,
    val url: String,
    val title: String,
    val ordering: Int,
    val lastVisitedAt: Long,
    val webViewBundle: Bundle?
)

data class SessionTransferSnapshot(
    val activeTabId: String?,
    val activeWasIncognito: Boolean,
    val normalTabs: List<TabRecord>,
    val incognitoTabs: List<IncognitoTabSnapshot>
)

/**
 * Process-scoped RAM-only handoff slot for incognito tabs across `Activity.recreate()`.
 * Consumed once on restore and cleared whenever the Activity finishes.
 */
object IncognitoSessionTransfer {
    @Volatile
    private var pending: SessionTransferSnapshot? = null

    fun stash(snapshot: SessionTransferSnapshot) {
        pending = snapshot
    }

    fun consume(): SessionTransferSnapshot? {
        val current = pending
        pending = null
        return current
    }

    fun clear() {
        pending = null
    }
}
