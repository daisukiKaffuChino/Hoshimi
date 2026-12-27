package io.github.daisukikaffuchino.hoshimi.download

import okhttp3.Protocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChunkPlannerTest {

    @Test
    fun adaptsChunkCountForHttp1VsHttp2AndSmallOrNonRangeFiles() {
        // Non-range or small files always fall back to single stream.
        assertEquals(1, ChunkPlanner.chooseChunkCount(20L * 1024 * 1024, false, Protocol.HTTP_1_1))
        assertEquals(1, ChunkPlanner.chooseChunkCount(512L * 1024, true, Protocol.HTTP_1_1))

        // HTTP/1.1 scales up to 4 chunks for large files.
        assertEquals(4, ChunkPlanner.chooseChunkCount(24L * 1024 * 1024, true, Protocol.HTTP_1_1))
        assertEquals(3, ChunkPlanner.chooseChunkCount(6L * 1024 * 1024, true, Protocol.HTTP_1_1))
        assertEquals(2, ChunkPlanner.chooseChunkCount(2L * 1024 * 1024, true, Protocol.HTTP_1_1))

        // HTTP/2 stays single-stream under 8 MB and caps at 2 streams for larger files.
        assertEquals(1, ChunkPlanner.chooseChunkCount(5L * 1024 * 1024, true, Protocol.HTTP_2))
        assertEquals(2, ChunkPlanner.chooseChunkCount(24L * 1024 * 1024, true, Protocol.HTTP_2))
    }

    @Test
    fun splitsOddTotalSizeWithZeroGapsOrOverlaps() {
        val total = 10_000_003L
        val chunks = ChunkPlanner.splitChunks(total, 4)
        assertEquals(4, chunks.size)

        var cursor = 0L
        chunks.forEach { chunk ->
            assertEquals("Gap or overlap detected", cursor, chunk.start)
            assertTrue(chunk.length > 0L)
            cursor += chunk.length
        }
        assertEquals(total, cursor)
    }

    @Test
    fun resolvesFilenamesFromContentDispositionUrlAndMimeType() {
        assertEquals(
            "报告.pdf",
            ChunkPlanner.resolveFileName(
                url = "https://example.com/dl?id=1",
                contentDisposition = "attachment; filename*=UTF-8''%E6%8A%A5%E5%91%8A.pdf",
                mimeType = "application/pdf"
            )
        )
        assertEquals(
            "release.apk",
            ChunkPlanner.resolveFileName(
                url = "https://example.com/files/release.apk?token=xyz",
                contentDisposition = null,
                mimeType = "application/vnd.android.package-archive"
            )
        )
        assertEquals(
            "archive.zip",
            ChunkPlanner.resolveFileName(
                url = "https://example.com/download",
                contentDisposition = "attachment; filename=\"archive.zip\"",
                mimeType = "application/zip"
            )
        )
        assertEquals(123456L, ChunkPlanner.parseTotalSizeFromContentRange("bytes 0-0/123456"))
        assertEquals(-1L, ChunkPlanner.parseTotalSizeFromContentRange("bytes 0-0/*"))
    }

    @Test
    fun identityRequestAlwaysOverridesAcceptEncodingToIdentity() {
        val req = ChunkDownloader.buildIdentityRequest(
            url = "https://cdn.example.com/file.bin",
            headers = mapOf(
                "Accept-Encoding" to "gzip, br",
                "Referer" to "https://example.com/",
                "User-Agent" to "Hoshimi/1.0"
            )
        ).get().build()

        assertEquals("identity", req.header("Accept-Encoding"))
        assertEquals("https://example.com/", req.header("Referer"))
        assertEquals("Hoshimi/1.0", req.header("User-Agent"))
    }
}
