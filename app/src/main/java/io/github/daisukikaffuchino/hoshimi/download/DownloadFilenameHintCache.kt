package io.github.daisukikaffuchino.hoshimi.download

import javax.inject.Inject
import javax.inject.Singleton

/**
 * In-memory, per-tab TTL cache capturing `<a download="filename">` hints shortly before
 * Android WebView invokes `DownloadListener` (which drops the HTML `download` attribute).
 */
@Singleton
class DownloadFilenameHintCache @Inject constructor() {
    private data class HintKey(val tabId: String, val url: String)
    private data class HintEntry(val fileName: String, val recordedAtMs: Long)

    private val entries = LinkedHashMap<HintKey, HintEntry>()

    @Synchronized
    fun record(
        tabId: String,
        url: String,
        rawFileName: String,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val cleanUrl = url.trim()
        if (tabId.isBlank() || cleanUrl.isEmpty()) return
        val sanitized = sanitizeFileName(rawFileName) ?: return
        pruneExpiredLocked(nowMs)
        val key = HintKey(tabId, cleanUrl)
        entries.remove(key)
        entries[key] = HintEntry(fileName = sanitized, recordedAtMs = nowMs)
        while (entries.size > MAX_ENTRIES) {
            val eldest = entries.entries.iterator()
            if (!eldest.hasNext()) break
            eldest.next()
            eldest.remove()
        }
    }

    @Synchronized
    fun consume(
        tabId: String,
        url: String,
        nowMs: Long = System.currentTimeMillis()
    ): String? {
        val cleanUrl = url.trim()
        if (tabId.isBlank() || cleanUrl.isEmpty()) return null
        pruneExpiredLocked(nowMs)

        val exactKey = HintKey(tabId, cleanUrl)
        entries.remove(exactKey)?.let { return it.fileName }

        val targetNoFragment = cleanUrl.substringBefore('#')
        val iter = entries.entries.iterator()
        while (iter.hasNext()) {
            val e = iter.next()
            if (e.key.tabId == tabId && e.key.url.substringBefore('#') == targetNoFragment) {
                iter.remove()
                return e.value.fileName
            }
        }
        return null
    }

    @Synchronized
    fun clearForTab(tabId: String) {
        val iter = entries.entries.iterator()
        while (iter.hasNext()) {
            if (iter.next().key.tabId == tabId) {
                iter.remove()
            }
        }
    }

    private fun pruneExpiredLocked(nowMs: Long) {
        val iter = entries.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next().value
            if (nowMs - entry.recordedAtMs > DEFAULT_TTL_MS || nowMs < entry.recordedAtMs) {
                iter.remove()
            }
        }
    }

    companion object {
        const val MAX_ENTRIES = 32
        const val DEFAULT_TTL_MS = 15_000L
        private val FORBIDDEN_CHARS = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")

        fun sanitizeFileName(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            val trimmed = raw.trim()
            if (trimmed.equals("undefined", ignoreCase = true) || trimmed.equals("null", ignoreCase = true)) {
                return null
            }
            val base = trimmed
                .substringAfterLast('/')
                .substringAfterLast('\\')
                .replace(FORBIDDEN_CHARS, "_")
                .trim()
                .trimStart('.')
                .trim()
                .take(128)
            return base.takeIf { it.isNotEmpty() }
        }
    }
}
