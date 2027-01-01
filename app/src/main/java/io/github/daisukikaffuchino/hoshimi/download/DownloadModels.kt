package io.github.daisukikaffuchino.hoshimi.download

import kotlinx.coroutines.CancellationException
import okhttp3.Protocol
import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

object DownloadState {
    const val QUEUED = 0
    const val RUNNING = 1
    const val PAUSED = 2
    const val COMPLETED = 3
    const val FAILED = 4
    const val CANCELED = 5
    const val WAITING_NETWORK = 6
}

/**
 * Distinguishes server HTTP errors (4xx/5xx or Range rejections) from local connectivity drops.
 */
class DownloadHttpStatusException(
    val statusCode: Int,
    message: String
) : IOException(message)

/**
 * Pure policy deciding whether a download exception represents a local network disconnect
 * that should enter [DownloadState.WAITING_NETWORK] and auto-resume once validated connectivity returns.
 */
object DownloadNetworkRetryPolicy {

    fun isTransientNetworkException(throwable: Throwable): Boolean {
        var sawTransient = false
        var current: Throwable? = throwable
        var depth = 0
        while (current != null && depth < 8) {
            if (current is CancellationException || current is DownloadHttpStatusException) {
                return false
            }
            if (current is UnknownHostException ||
                current is NoRouteToHostException ||
                current is ConnectException ||
                current is SocketTimeoutException ||
                current is SocketException ||
                current is EOFException ||
                current is SSLException
            ) {
                sawTransient = true
            }
            current = current.cause
            depth++
        }
        return sawTransient
    }

    fun shouldWaitForNetwork(throwable: Throwable, hasValidatedNetwork: Boolean): Boolean {
        var sawIo = false
        var current: Throwable? = throwable
        var depth = 0
        while (current != null && depth < 8) {
            if (current is CancellationException || current is DownloadHttpStatusException) {
                return false
            }
            if (current is IOException) {
                sawIo = true
            }
            current = current.cause
            depth++
        }
        return !hasValidatedNetwork && sawIo
    }
}

data class ChunkSpec(
    val start: Long,
    val length: Long
)

data class DownloadProbeResult(
    val totalSize: Long,
    val supportsRange: Boolean,
    val protocol: Protocol,
    val mimeType: String?,
    val suggestedFileName: String?
)

/**
 * Pure-Kotlin chunk planning, filename sanitization, and HTTP/2 adaptive stream selector.
 */
object ChunkPlanner {

    const val MIN_MULTICHUNK_SIZE_BYTES = 1L * 1024L * 1024L // 1 MB
    const val HTTP2_SPLIT_THRESHOLD_BYTES = 8L * 1024L * 1024L // 8 MB
    const val MAX_HTTP1_CHUNKS = 4
    const val MAX_HTTP2_CHUNKS = 2

    fun chooseChunkCount(
        totalSize: Long,
        supportsRange: Boolean,
        protocol: Protocol,
        requestedMaxChunks: Int = MAX_HTTP1_CHUNKS
    ): Int {
        if (!supportsRange || totalSize < MIN_MULTICHUNK_SIZE_BYTES) {
            return 1
        }
        val cappedRequest = requestedMaxChunks.coerceIn(1, MAX_HTTP1_CHUNKS)
        if (protocol == Protocol.HTTP_2 || protocol == Protocol.QUIC) {
            // HTTP/2 multiplexes streams over one TCP connection; cap at 1–2 streams to avoid overhead.
            return if (totalSize >= HTTP2_SPLIT_THRESHOLD_BYTES) {
                minOf(cappedRequest, MAX_HTTP2_CHUNKS)
            } else {
                1
            }
        }
        return when {
            totalSize >= 16L * 1024L * 1024L -> cappedRequest
            totalSize >= 4L * 1024L * 1024L -> minOf(cappedRequest, 3)
            else -> minOf(cappedRequest, 2)
        }
    }

    fun splitChunks(totalSize: Long, chunkCount: Int): List<ChunkSpec> {
        if (totalSize <= 0L || chunkCount <= 1) {
            return listOf(ChunkSpec(start = 0L, length = totalSize))
        }
        val count = chunkCount.coerceAtMost(totalSize.toInt().coerceAtLeast(1))
        val baseSize = totalSize / count
        val remainder = totalSize % count
        val specs = ArrayList<ChunkSpec>(count)
        var offset = 0L
        for (i in 0 until count) {
            val len = baseSize + if (i == count - 1) remainder else 0L
            specs += ChunkSpec(start = offset, length = len)
            offset += len
        }
        return specs
    }

    fun resolveFileName(
        url: String,
        contentDisposition: String?,
        mimeType: String?
    ): String {
        val fromCd = parseContentDispositionFileName(contentDisposition)
        val fromUrl = url.substringBefore('?')
            .substringBefore('#')
            .substringAfterLast('/')
            .takeIf { it.isNotBlank() && !it.startsWith("http") }

        val candidate = (fromCd ?: fromUrl ?: "download_${System.currentTimeMillis()}").trim()
        val sanitized = candidate
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .trim('.')
            .ifBlank { "download_${System.currentTimeMillis()}" }

        if (sanitized.contains('.')) return sanitized
        val ext = extensionForMimeType(mimeType)
        return if (ext != null) "$sanitized.$ext" else sanitized
    }

    fun parseContentDispositionFileName(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val utf8Match = Regex("""filename\*\s*=\s*UTF-8''([^;\s]+)""", RegexOption.IGNORE_CASE)
            .find(header)
        if (utf8Match != null) {
            return runCatching {
                java.net.URLDecoder.decode(utf8Match.groupValues[1], Charsets.UTF_8.name())
            }.getOrNull()
        }
        val quotedMatch = Regex("""filename\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE).find(header)
        if (quotedMatch != null) return quotedMatch.groupValues[1]
        val bareMatch = Regex("""filename\s*=\s*([^;\s]+)""", RegexOption.IGNORE_CASE).find(header)
        return bareMatch?.groupValues?.get(1)
    }

    fun parseTotalSizeFromContentRange(contentRange: String?): Long {
        if (contentRange.isNullOrBlank()) return -1L
        val totalPart = contentRange.substringAfter('/', "").trim()
        if (totalPart.isEmpty() || totalPart == "*") return -1L
        return totalPart.toLongOrNull() ?: -1L
    }

    private fun extensionForMimeType(mimeType: String?): String? = when (mimeType?.lowercase()?.substringBefore(';')?.trim()) {
        "application/pdf" -> "pdf"
        "application/zip" -> "zip"
        "application/vnd.android.package-archive" -> "apk"
        "application/javascript", "text/javascript" -> "js"
        "text/html" -> "html"
        "text/plain" -> "txt"
        "image/png" -> "png"
        "image/jpeg" -> "jpg"
        "image/webp" -> "webp"
        "video/mp4" -> "mp4"
        "audio/mpeg" -> "mp3"
        else -> null
    }
}
