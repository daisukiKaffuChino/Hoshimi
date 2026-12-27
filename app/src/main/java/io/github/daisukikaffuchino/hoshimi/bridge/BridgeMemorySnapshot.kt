package io.github.daisukikaffuchino.hoshimi.bridge

import java.util.concurrent.atomic.AtomicReference

data class BookmarkSnapshotItem(
    val id: String,
    val title: String,
    val url: String
)

data class BridgeMemorySnapshot(
    val appVersion: String = "",
    val searchEngineTemplate: String = "https://www.google.com/search?q=%s",
    val engineHost: String = "www.google.com",
    val bookmarks: List<BookmarkSnapshotItem> = emptyList(),
    val themeColorId: String = "seitai"
)

/**
 * Lock-free in-memory mirror read by synchronous JS bridge `call()`.
 * Updated asynchronously from Room/DataStore so `call()` never performs blocking IO on the JS thread.
 */
class BridgeMemoryStore(initial: BridgeMemorySnapshot = BridgeMemorySnapshot()) {
    private val ref = AtomicReference(initial)

    fun get(): BridgeMemorySnapshot = ref.get()

    fun update(transform: (BridgeMemorySnapshot) -> BridgeMemorySnapshot) {
        while (true) {
            val current = ref.get()
            val next = transform(current)
            if (ref.compareAndSet(current, next)) return
        }
    }
}
