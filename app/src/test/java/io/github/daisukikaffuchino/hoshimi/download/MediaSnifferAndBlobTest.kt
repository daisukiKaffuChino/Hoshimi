package io.github.daisukikaffuchino.hoshimi.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaSnifferAndBlobTest {

    @Test
    fun classifiesStreamingAndMediaUrlsAndIgnoresWebAssets() {
        val hls = MediaSniffer.classifyMediaUrl("https://cdn.example.com/live/master.m3u8?token=abc")
        assertNotNull(hls)
        assertEquals("m3u8", hls!!.extension)

        val mp4 = MediaSniffer.classifyMediaUrl("https://cdn.example.com/video/clip.MP4#t=10")
        assertNotNull(mp4)
        assertEquals("video/mp4", mp4!!.mediaType)

        val mp3 = MediaSniffer.classifyMediaUrl("https://cdn.example.com/audio/song.mp3")
        assertNotNull(mp3)
        assertEquals("audio/mpeg", mp3!!.mediaType)

        assertNull(MediaSniffer.classifyMediaUrl("https://cdn.example.com/app.js"))
        assertNull(MediaSniffer.classifyMediaUrl("https://cdn.example.com/logo.png"))
        assertNull(MediaSniffer.classifyMediaUrl("blob:https://example.com/uuid"))
    }

    @Test
    fun isolatesSniffedMediaPerTabAndDeduplicates() {
        val sniffer = MediaSniffer()
        sniffer.inspectUrl("tab-1", "https://cdn.example.com/a.mp4")
        sniffer.inspectUrl("tab-1", "https://cdn.example.com/a.mp4")
        sniffer.inspectUrl("tab-1", "https://cdn.example.com/b.m3u8")
        sniffer.inspectUrl("tab-2", "https://cdn.example.com/c.mp3")

        assertEquals(2, sniffer.countForTab("tab-1"))
        assertEquals(1, sniffer.countForTab("tab-2"))

        sniffer.clearForTab("tab-1")
        assertEquals(0, sniffer.countForTab("tab-1"))
        assertEquals(1, sniffer.countForTab("tab-2"))
    }

    @Test
    fun blobFetchScriptUsesChunkedFileReaderAndIsolatedToken() {
        val script = BlobDownloadController.buildFetchScript(
            token = "0123456789abcdef0123456789abcdef",
            sessionId = "blob-test-1",
            blobUrl = "blob:https://example.com/1234"
        )
        assertTrue(script.contains("blob.slice(offset, offset + hSlice)"))
        assertTrue(script.contains("new FileReader()"))
        assertTrue(script.contains("post('blob.chunk'"))
        assertTrue(script.contains("post('blob.finish'"))
        assertTrue(script.contains("post('blob.error'"))
        assertFalse("Must not leak token to global window", script.contains("window.hToken"))
    }
}
