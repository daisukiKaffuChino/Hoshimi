package io.github.daisukikaffuchino.hoshimi.video

import android.content.pm.ActivityInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoPlaybackBridgeTest {

    @Test
    fun formatsSpeedLabelsAndHoldBoost() {
        assertEquals("1X", VideoPlaybackBridge.formatSpeedLabel(1.0f))
        assertEquals("1.25X", VideoPlaybackBridge.formatSpeedLabel(1.25f))
        assertEquals("1.5X", VideoPlaybackBridge.formatSpeedLabel(1.5f))
        assertEquals("2X", VideoPlaybackBridge.formatSpeedLabel(2.0f))
        assertEquals("0.75X", VideoPlaybackBridge.formatSpeedLabel(0.75f))
        assertEquals("0.5X", VideoPlaybackBridge.formatSpeedLabel(0.5f))
        assertEquals("5X", VideoPlaybackBridge.formatSpeedLabel(5.0f))

        assertEquals(3.0f, VideoPlaybackBridge.resolveHoldSpeed(1.0f), 0.001f)
        assertEquals(3.0f, VideoPlaybackBridge.resolveHoldSpeed(2.0f), 0.001f)
        assertEquals(0.5f, VideoPlaybackBridge.resolveHoldSpeed(3.0f), 0.001f)
    }

    @Test
    fun formatsSeekDelta() {
        assertEquals("+00:15", VideoPlaybackBridge.formatSeekDelta(15))
        assertEquals("+01:30", VideoPlaybackBridge.formatSeekDelta(90))
        assertEquals("-00:10", VideoPlaybackBridge.formatSeekDelta(-10))
        assertEquals("-02:05", VideoPlaybackBridge.formatSeekDelta(-125))
    }

    @Test
    fun resolvesAutoOrientationFromAspectRatio() {
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            VideoPlaybackBridge.resolveAutoOrientation(1920, 1080)
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT,
            VideoPlaybackBridge.resolveAutoOrientation(1080, 1920)
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            VideoPlaybackBridge.resolveAutoOrientation(0, 0)
        )
    }

    @Test
    fun parsesVideoInfoCsv() {
        val info = VideoPlaybackBridge.parseVideoInfoCsv("\"120.5,1.5,1280,720,0,15.2\"")
        assertNotNull(info)
        info!!
        assertEquals(120.5, info.duration, 0.01)
        assertEquals(1.5f, info.playbackRate, 0.01f)
        assertEquals(1280, info.videoWidth)
        assertEquals(720, info.videoHeight)
        assertFalse(info.paused)
        assertEquals(15.2, info.currentTime, 0.01)

        val paused = VideoPlaybackBridge.parseVideoInfoCsv("\"-1,1,0,0,1,0\"")!!
        assertEquals(-1.0, paused.duration, 0.01)
        assertTrue(paused.paused)

        assertNull(VideoPlaybackBridge.parseVideoInfoCsv("\"\""))
        assertNull(VideoPlaybackBridge.parseVideoInfoCsv("null"))
    }

    @Test
    fun parsesExternalVideoUrlSafely() {
        assertEquals(
            "https://cdn.example.com/video.mp4?token=1",
            VideoPlaybackBridge.parseExternalVideoUrl("\"https://cdn.example.com/video.mp4?token=1\"")
        )
        assertEquals(
            "http://127.0.0.1:8080/live.m3u8",
            VideoPlaybackBridge.parseExternalVideoUrl("\"http://127.0.0.1:8080/live.m3u8\"")
        )
        assertNull(VideoPlaybackBridge.parseExternalVideoUrl("\"blob:https://example.com/abc\""))
        assertNull(VideoPlaybackBridge.parseExternalVideoUrl("\"data:video/mp4;base64,AAAA\""))
        assertNull(VideoPlaybackBridge.parseExternalVideoUrl("\"javascript:alert(1)\""))
        assertNull(VideoPlaybackBridge.parseExternalVideoUrl("\"file:///sdcard/a.mp4\""))
        assertNull(VideoPlaybackBridge.parseExternalVideoUrl("\"\""))
        assertNull(VideoPlaybackBridge.parseExternalVideoUrl("null"))
    }

    @Test
    fun infersVideoMimeTypes() {
        assertEquals(
            "application/vnd.apple.mpegurl",
            VideoPlaybackBridge.inferVideoMimeType("https://example.com/stream/index.m3u8?auth=x")
        )
        assertEquals(
            "application/dash+xml",
            VideoPlaybackBridge.inferVideoMimeType("https://example.com/manifest.mpd")
        )
        assertEquals("video/webm", VideoPlaybackBridge.inferVideoMimeType("https://example.com/a.webm"))
        assertEquals("video/x-matroska", VideoPlaybackBridge.inferVideoMimeType("https://example.com/a.mkv"))
        assertEquals("video/mp4", VideoPlaybackBridge.inferVideoMimeType("https://example.com/a.mp4"))
        assertEquals("video/*", VideoPlaybackBridge.inferVideoMimeType("https://example.com/watch?id=1"))
    }
}
