package io.github.daisukikaffuchino.hoshimi.download

import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

data class SniffedMediaItem(
    val url: String,
    val mediaType: String,
    val extension: String,
    val detectedAtMs: Long = System.currentTimeMillis()
)

/**
 * Passive O(1) media sniffer detecting stream & media URLs (`.m3u8`, `.mp4`, `.mp3`, `.webm`,
 * `.m4a`, `.flac`, `.mpd`, `.mkv`, `.aac`, `.ogg`) per tab during WebView requests.
 */
@Singleton
class MediaSniffer @Inject constructor() {

    private val perTabItems = ConcurrentHashMap<String, LinkedHashMap<String, SniffedMediaItem>>()

    fun inspectUrl(tabId: String, url: String) {
        val detected = classifyMediaUrl(url) ?: return
        val bucket = perTabItems.computeIfAbsent(tabId) { LinkedHashMap() }
        synchronized(bucket) {
            if (!bucket.containsKey(url) && bucket.size < MAX_ITEMS_PER_TAB) {
                bucket[url] = detected
            }
        }
    }

    fun getForTab(tabId: String): List<SniffedMediaItem> {
        val bucket = perTabItems[tabId] ?: return emptyList()
        return synchronized(bucket) { bucket.values.toList().reversed() }
    }

    fun countForTab(tabId: String): Int {
        val bucket = perTabItems[tabId] ?: return 0
        return synchronized(bucket) { bucket.size }
    }

    fun clearForTab(tabId: String) {
        perTabItems.remove(tabId)
    }

    companion object {
        private const val MAX_ITEMS_PER_TAB = 64

        private val EXTENSION_TO_MIME = mapOf(
            "m3u8" to "application/vnd.apple.mpegurl",
            "mpd" to "application/dash+xml",
            "mp4" to "video/mp4",
            "m4v" to "video/mp4",
            "webm" to "video/webm",
            "mkv" to "video/x-matroska",
            "mov" to "video/quicktime",
            "mp3" to "audio/mpeg",
            "m4a" to "audio/mp4",
            "aac" to "audio/aac",
            "ogg" to "audio/ogg",
            "flac" to "audio/flac",
            "wav" to "audio/wav"
        )

        fun classifyMediaUrl(url: String): SniffedMediaItem? {
            if (!url.startsWith("http://", ignoreCase = true) &&
                !url.startsWith("https://", ignoreCase = true)
            ) {
                return null
            }
            val cleanPath = url.substringBefore('?').substringBefore('#')
            val lastSegment = cleanPath.substringAfterLast('/', "")
            val ext = lastSegment.substringAfterLast('.', "").lowercase()
            val mime = EXTENSION_TO_MIME[ext] ?: return null
            return SniffedMediaItem(
                url = url,
                mediaType = mime,
                extension = ext
            )
        }
    }
}
