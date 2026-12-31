package io.github.daisukikaffuchino.hoshimi.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadSpeedTrackerTest {

    @Test
    fun `records ema smoothed speed and clears cleanly`() {
        val tracker = DownloadSpeedTracker(minSampleIntervalMs = 400L)
        tracker.recordProgress(taskId = 1L, downloadedBytes = 0L, totalBytes = 10_000L, nowMs = 1_000L)
        assertTrue(tracker.speedsFlow.value.isEmpty())

        // Too soon (< 400ms), ignored.
        tracker.recordProgress(taskId = 1L, downloadedBytes = 500L, totalBytes = 10_000L, nowMs = 1_200L)
        assertTrue(tracker.speedsFlow.value.isEmpty())

        // First real sample: 1000 bytes in 500ms => 2000 B/s.
        tracker.recordProgress(taskId = 1L, downloadedBytes = 1_000L, totalBytes = 10_000L, nowMs = 1_500L)
        assertEquals(2_000L, tracker.speedsFlow.value[1L])

        // Second sample: 2000 bytes in 500ms => 4000 B/s -> EMA = 0.6*2000 + 0.4*4000 = 2800 B/s.
        tracker.recordProgress(taskId = 1L, downloadedBytes = 3_000L, totalBytes = 10_000L, nowMs = 2_000L)
        assertEquals(2_800L, tracker.speedsFlow.value[1L])

        tracker.clear(1L)
        assertNull(tracker.speedsFlow.value[1L])
    }

    @Test
    fun `resets baseline when downloaded bytes drop on stream restart`() {
        val tracker = DownloadSpeedTracker(minSampleIntervalMs = 400L)
        tracker.recordProgress(taskId = 7L, downloadedBytes = 5_000L, totalBytes = 10_000L, nowMs = 1_000L)
        tracker.recordProgress(taskId = 7L, downloadedBytes = 7_000L, totalBytes = 10_000L, nowMs = 1_500L)
        assertEquals(4_000L, tracker.speedsFlow.value[7L])

        tracker.recordProgress(taskId = 7L, downloadedBytes = 0L, totalBytes = 10_000L, nowMs = 1_600L)
        assertNull(tracker.speedsFlow.value[7L])
    }

    @Test
    fun `computes progress permille and eta labels`() {
        assertEquals(0, DownloadSpeedTracker.computeProgressPermille(50L, -1L))
        assertEquals(0, DownloadSpeedTracker.computeProgressPermille(0L, 1_000L))
        assertEquals(500, DownloadSpeedTracker.computeProgressPermille(500L, 1_000L))
        assertEquals(1000, DownloadSpeedTracker.computeProgressPermille(1_500L, 1_000L))

        assertNull(DownloadSpeedTracker.formatEtaSeconds(0L, 100L))
        assertNull(DownloadSpeedTracker.formatEtaSeconds(100L, 0L))
        assertEquals(11L, DownloadSpeedTracker.formatEtaSeconds(1_050L, 100L))

        assertEquals("12秒", DownloadSpeedTracker.formatEtaLabel(12L))
        assertEquals("3分05秒", DownloadSpeedTracker.formatEtaLabel(185L))
        assertEquals("1小时12分", DownloadSpeedTracker.formatEtaLabel(4_320L))
        assertEquals(">24小时", DownloadSpeedTracker.formatEtaLabel(90_000L))
    }
}
