package io.github.daisukikaffuchino.hoshimi.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadFilenameHintCacheTest {

    @Test
    fun sanitizesRawDownloadHintsSafely() {
        assertEquals("report.pdf", DownloadFilenameHintCache.sanitizeFileName("  report.pdf  "))
        assertEquals("secret.txt", DownloadFilenameHintCache.sanitizeFileName("../../dir/secret.txt"))
        assertEquals("a_b_c.zip", DownloadFilenameHintCache.sanitizeFileName("a:b*c.zip"))
        assertNull(DownloadFilenameHintCache.sanitizeFileName(""))
        assertNull(DownloadFilenameHintCache.sanitizeFileName("undefined"))
        assertNull(DownloadFilenameHintCache.sanitizeFileName("null"))
        assertNull(DownloadFilenameHintCache.sanitizeFileName("..."))
    }

    @Test
    fun consumesMatchingTabHintOnceAndIgnoresFragmentOrExpiredEntries() {
        val cache = DownloadFilenameHintCache()
        cache.record("tab-1", "https://example.com/file?id=1#section", "export.json", nowMs = 1_000L)

        // Different tab cannot consume another tab's hint
        assertNull(cache.consume("tab-2", "https://example.com/file?id=1", nowMs = 2_000L))

        // Same tab matches ignoring URL fragment
        assertEquals(
            "export.json",
            cache.consume("tab-1", "https://example.com/file?id=1", nowMs = 3_000L)
        )
        // Consumed once
        assertNull(cache.consume("tab-1", "https://example.com/file?id=1", nowMs = 3_500L))

        // Expired hints are dropped
        cache.record("tab-1", "https://example.com/old.bin", "old.bin", nowMs = 1_000L)
        assertNull(
            cache.consume(
                "tab-1",
                "https://example.com/old.bin",
                nowMs = 1_000L + DownloadFilenameHintCache.DEFAULT_TTL_MS + 1L
            )
        )
    }

    @Test
    fun clearsHintsForClosedTab() {
        val cache = DownloadFilenameHintCache()
        cache.record("tab-1", "https://example.com/a.png", "a.png", nowMs = 100L)
        cache.record("tab-2", "https://example.com/b.png", "b.png", nowMs = 100L)

        cache.clearForTab("tab-1")

        assertNull(cache.consume("tab-1", "https://example.com/a.png", nowMs = 200L))
        assertEquals("b.png", cache.consume("tab-2", "https://example.com/b.png", nowMs = 200L))
    }
}
