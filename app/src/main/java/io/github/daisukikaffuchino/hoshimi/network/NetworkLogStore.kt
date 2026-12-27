package io.github.daisukikaffuchino.hoshimi.network

import io.github.daisukikaffuchino.hoshimi.adblock.AdBlockResourceType
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

data class NetworkLogEntry(
    val id: Long,
    val timestampMs: Long,
    val url: String,
    val resourceType: Int,
    val extension: String,
    val blocked: Boolean,
    val isMainFrame: Boolean
)

/**
 * Bounded per-tab ring buffer storing intercepted HTTP(S) requests for Network Log inspection.
 * Thread-safe for concurrent writes from Chromium's IO thread inside `shouldInterceptRequest()`.
 */
@Singleton
class NetworkLogStore @Inject constructor() {

    private val idGenerator = AtomicLong(1L)
    private val perTabLogs = ConcurrentHashMap<String, ArrayDeque<NetworkLogEntry>>()

    fun record(
        tabId: String,
        url: String,
        resourceType: Int,
        blocked: Boolean,
        isMainFrame: Boolean,
        timestampMs: Long = System.currentTimeMillis()
    ) {
        if (!url.startsWith("http://", ignoreCase = true) &&
            !url.startsWith("https://", ignoreCase = true)
        ) {
            return
        }
        if (url.contains("://appassets.androidplatform.net/", ignoreCase = true)) {
            return
        }
        val entry = NetworkLogEntry(
            id = idGenerator.getAndIncrement(),
            timestampMs = timestampMs,
            url = url,
            resourceType = resourceType,
            extension = extractExtension(url),
            blocked = blocked,
            isMainFrame = isMainFrame
        )
        val queue = perTabLogs.computeIfAbsent(tabId) { ArrayDeque() }
        synchronized(queue) {
            if (queue.size >= MAX_ENTRIES_PER_TAB) {
                queue.removeFirst()
            }
            queue.addLast(entry)
        }
    }

    fun getForTab(tabId: String): List<NetworkLogEntry> {
        val queue = perTabLogs[tabId] ?: return emptyList()
        return synchronized(queue) { queue.toList().asReversed() }
    }

    fun countForTab(tabId: String): Int {
        val queue = perTabLogs[tabId] ?: return 0
        return synchronized(queue) { queue.size }
    }

    fun clearForTab(tabId: String) {
        perTabLogs.remove(tabId)
    }

    companion object {
        const val MAX_ENTRIES_PER_TAB = 300

        fun extractExtension(url: String): String {
            val withoutFragment = url.substringBefore('#').substringBefore('?')
            val lastSegment = withoutFragment.substringAfterLast('/', "")
            val dotIdx = lastSegment.lastIndexOf('.')
            if (dotIdx <= 0 || dotIdx == lastSegment.length - 1) return ""
            val ext = lastSegment.substring(dotIdx + 1).lowercase()
            return if (ext.length in 1..5 && ext.all { it.isLetterOrDigit() }) ext else ""
        }

        fun badgeLabel(resourceType: Int, extension: String, isMainFrame: Boolean): String =
            when {
                extension.isNotEmpty() -> extension
                isMainFrame -> "doc"
                resourceType == AdBlockResourceType.SCRIPT -> "js"
                resourceType == AdBlockResourceType.IMAGE -> "img"
                resourceType == AdBlockResourceType.STYLESHEET -> "css"
                resourceType == AdBlockResourceType.XMLHTTPREQUEST -> "xhr"
                resourceType == AdBlockResourceType.SUBDOCUMENT -> "frame"
                resourceType == AdBlockResourceType.MEDIA -> "media"
                resourceType == AdBlockResourceType.FONT -> "font"
                else -> "res"
            }
    }
}
