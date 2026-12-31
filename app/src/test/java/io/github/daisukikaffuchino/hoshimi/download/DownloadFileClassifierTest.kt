package io.github.daisukikaffuchino.hoshimi.download

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadFileClassifierTest {

    @Test
    fun `classifies apk and xapk packages`() {
        assertEquals(DownloadFileCategory.APK, DownloadFileClassifier.classify("coolapk.apk", null))
        assertEquals(DownloadFileCategory.APK, DownloadFileClassifier.classify("bundle.XAPK", "application/octet-stream"))
        assertEquals(
            DownloadFileCategory.APK,
            DownloadFileClassifier.classify("installer", "application/vnd.android.package-archive")
        )
    }

    @Test
    fun `classifies archives by extension and mime`() {
        assertEquals(DownloadFileCategory.ARCHIVE, DownloadFileClassifier.classify("backup.tar.gz", null))
        assertEquals(DownloadFileCategory.ARCHIVE, DownloadFileClassifier.classify("assets.7z", null))
        assertEquals(DownloadFileCategory.ARCHIVE, DownloadFileClassifier.classify("dump", "application/zip"))
    }

    @Test
    fun `classifies audio image video and documents`() {
        assertEquals(DownloadFileCategory.AUDIO, DownloadFileClassifier.classify("track.flac", null))
        assertEquals(DownloadFileCategory.AUDIO, DownloadFileClassifier.classify("stream", "audio/mpeg"))

        assertEquals(DownloadFileCategory.IMAGE, DownloadFileClassifier.classify("wallpaper.webp", null))
        assertEquals(DownloadFileCategory.IMAGE, DownloadFileClassifier.classify("photo", "image/jpeg; charset=utf-8"))

        assertEquals(DownloadFileCategory.VIDEO, DownloadFileClassifier.classify("clip.mp4", null))
        assertEquals(DownloadFileCategory.VIDEO, DownloadFileClassifier.classify("stream", "video/webm"))

        assertEquals(DownloadFileCategory.DOCUMENT, DownloadFileClassifier.classify("page.mht", null))
        assertEquals(DownloadFileCategory.DOCUMENT, DownloadFileClassifier.classify("book.epub", null))
        assertEquals(DownloadFileCategory.DOCUMENT, DownloadFileClassifier.classify("notes", "text/plain; charset=utf-8"))
        assertEquals(DownloadFileCategory.DOCUMENT, DownloadFileClassifier.classify("report.pdf", null))
    }

    @Test
    fun `falls back to other for unknown binary files`() {
        assertEquals(DownloadFileCategory.OTHER, DownloadFileClassifier.classify("firmware.bin", "application/octet-stream"))
        assertEquals(DownloadFileCategory.OTHER, DownloadFileClassifier.classify("README_NO_EXT", null))
    }
}
