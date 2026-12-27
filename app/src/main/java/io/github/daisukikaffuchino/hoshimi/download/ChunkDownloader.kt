package io.github.daisukikaffuchino.hoshimi.download

import io.github.daisukikaffuchino.hoshimi.data.db.dao.DownloadDao
import io.github.daisukikaffuchino.hoshimi.data.db.entity.DownloadChunkEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.DownloadTaskEntity
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import io.github.daisukikaffuchino.hoshimi.di.DownloadOkHttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Multi-chunk HTTP downloader enforcing all architecture invariants:
 * - Explicit `Accept-Encoding: identity` on every probe & Range request (disables transparent gzip).
 * - HTTP/2 adaptive chunking (1–2 streams on HTTP/2, up to 4 on HTTP/1.1).
 * - Strict anti-hole write order: `FileChannel.force(false)` BEFORE Room `chunks.downloaded` & `tasks.downloaded_size`.
 * - Dual-path Android 10+ storage: MediaStore `openFileDescriptor("rw")` or SAF private cache temp copy.
 */
@Singleton
class ChunkDownloader @Inject constructor(
    @DownloadOkHttpClient private val okHttpClient: OkHttpClient,
    private val downloadDao: DownloadDao,
    private val storageManager: DownloadStorageManager,
    private val preferences: BrowserPreferences
) {
    suspend fun executeTask(taskId: Long) = withContext(Dispatchers.IO) {
        val task = downloadDao.getTask(taskId) ?: return@withContext
        val headers = parseHeadersJson(task.header)
        val now = System.currentTimeMillis()
        downloadDao.updateTaskState(taskId, DownloadState.RUNNING, null, now)

        var target: DownloadWriteTarget? = null
        try {
            var existingChunks = downloadDao.getChunksForTask(taskId)
            var resolvedName = task.name
            var resolvedMime = task.mimetype
            var totalSize = task.totalSize

            if (existingChunks.isEmpty()) {
                val probe = probeRemote(task.url, headers)
                totalSize = probe.totalSize
                resolvedMime = resolvedMime?.takeIf { it.isNotBlank() } ?: probe.mimeType
                resolvedName = if (resolvedName.isBlank()) {
                    ChunkPlanner.resolveFileName(task.url, probe.suggestedFileName, resolvedMime)
                } else {
                    resolvedName
                }
                val chunkCount = ChunkPlanner.chooseChunkCount(
                    totalSize = totalSize,
                    supportsRange = probe.supportsRange,
                    protocol = probe.protocol
                )
                val specs = ChunkPlanner.splitChunks(totalSize, chunkCount)
                val newEntities = specs.map { spec ->
                    DownloadChunkEntity(
                        taskId = taskId,
                        start = spec.start,
                        length = spec.length,
                        downloaded = 0L
                    )
                }
                downloadDao.insertChunks(newEntities)
                existingChunks = downloadDao.getChunksForTask(taskId)
            }

            val safTreeUri = preferences.settingsFlow.first().downloadTreeUri.takeIf { it.isNotBlank() }
            target = storageManager.prepareTarget(
                taskId = taskId,
                fileName = resolvedName,
                mimeType = resolvedMime ?: "application/octet-stream",
                existingFileUri = task.fileUri,
                existingTempPath = task.tempPath,
                safTreeUriString = safTreeUri
            )

            downloadDao.updateTaskPrepared(
                taskId = taskId,
                name = resolvedName,
                mimeType = resolvedMime,
                totalSize = totalSize,
                chunks = existingChunks.size,
                fileUri = target.fileUri ?: task.fileUri,
                tempPath = target.tempPath ?: task.tempPath,
                updatedAt = System.currentTimeMillis()
            )

            val initialDownloaded = existingChunks.sumOf { it.downloaded }
            val totalDownloaded = AtomicLong(initialDownloaded)
            val activeTarget = target

            if (existingChunks.size == 1 && totalSize <= 0L) {
                downloadSingleUnknownSizeStream(
                    taskId = taskId,
                    url = task.url,
                    headers = headers,
                    chunk = existingChunks.first(),
                    target = activeTarget,
                    totalDownloaded = totalDownloaded
                )
            } else {
                coroutineScope {
                    existingChunks.map { chunk ->
                        async(Dispatchers.IO) {
                            downloadRangeChunk(
                                taskId = taskId,
                                url = task.url,
                                headers = headers,
                                chunk = chunk,
                                useRangeHeader = existingChunks.size > 1 || chunk.downloaded > 0L,
                                target = activeTarget,
                                totalDownloaded = totalDownloaded
                            )
                        }
                    }.awaitAll()
                }
            }

            val finalUri = activeTarget.finalizeTarget(
                fileName = resolvedName,
                mimeType = resolvedMime ?: "application/octet-stream"
            )
            target = null // finalized and closed

            val finalBytes = totalDownloaded.get()
            val finalTotal = if (totalSize > 0L) totalSize else finalBytes
            downloadDao.markTaskCompleted(
                taskId = taskId,
                state = DownloadState.COMPLETED,
                fileUri = finalUri?.toString() ?: task.fileUri,
                downloadedSize = finalBytes,
                totalSize = finalTotal,
                updatedAt = System.currentTimeMillis()
            )
        } catch (cancel: CancellationException) {
            withContext(NonCancellable) {
                target?.close()
                val latest = downloadDao.getTask(taskId)
                if (latest != null && latest.state == DownloadState.RUNNING) {
                    downloadDao.updateTaskState(taskId, DownloadState.PAUSED, null, System.currentTimeMillis())
                }
            }
            throw cancel
        } catch (t: Throwable) {
            target?.close()
            downloadDao.updateTaskState(
                taskId = taskId,
                state = DownloadState.FAILED,
                errorMessage = t.message ?: t.javaClass.simpleName,
                updatedAt = System.currentTimeMillis()
            )
        }
    }

    private fun probeRemote(url: String, headers: Map<String, String>): DownloadProbeResult {
        // Attempt lightweight HEAD with explicit Accept-Encoding: identity first.
        val headReq = buildIdentityRequest(url, headers).head().build()
        val headResult = runCatching {
            okHttpClient.newCall(headReq).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                val acceptRanges = resp.header("Accept-Ranges").orEmpty()
                val supportsRange = acceptRanges.equals("bytes", ignoreCase = true) && contentLength > 0L
                DownloadProbeResult(
                    totalSize = contentLength,
                    supportsRange = supportsRange,
                    protocol = resp.protocol,
                    mimeType = resp.header("Content-Type")?.substringBefore(';')?.trim(),
                    suggestedFileName = resp.header("Content-Disposition")
                )
            }
        }.getOrNull()

        if (headResult != null && headResult.totalSize > 0L) {
            return headResult
        }

        // Fallback: 1-byte Range probe (`bytes=0-0`) with Accept-Encoding: identity.
        val rangeReq = buildIdentityRequest(url, headers)
            .header("Range", "bytes=0-0")
            .get()
            .build()
        return runCatching {
            okHttpClient.newCall(rangeReq).execute().use { resp ->
                val isPartial = resp.code == 206
                val contentRangeTotal = ChunkPlanner.parseTotalSizeFromContentRange(resp.header("Content-Range"))
                val total = when {
                    isPartial && contentRangeTotal > 0L -> contentRangeTotal
                    !isPartial -> resp.header("Content-Length")?.toLongOrNull() ?: -1L
                    else -> -1L
                }
                DownloadProbeResult(
                    totalSize = total,
                    supportsRange = isPartial && total > 0L,
                    protocol = resp.protocol,
                    mimeType = resp.header("Content-Type")?.substringBefore(';')?.trim(),
                    suggestedFileName = resp.header("Content-Disposition")
                )
            }
        }.getOrElse {
            DownloadProbeResult(
                totalSize = -1L,
                supportsRange = false,
                protocol = okhttp3.Protocol.HTTP_1_1,
                mimeType = null,
                suggestedFileName = null
            )
        }
    }

    private suspend fun downloadRangeChunk(
        taskId: Long,
        url: String,
        headers: Map<String, String>,
        chunk: DownloadChunkEntity,
        useRangeHeader: Boolean,
        target: DownloadWriteTarget,
        totalDownloaded: AtomicLong
    ) {
        if (chunk.length > 0L && chunk.downloaded >= chunk.length) return

        val resumeOffset = chunk.start + chunk.downloaded
        val endOffset = chunk.start + chunk.length - 1L
        val reqBuilder = buildIdentityRequest(url, headers).get()
        if (useRangeHeader && chunk.length > 0L) {
            reqBuilder.header("Range", "bytes=$resumeOffset-$endOffset")
        }

        val call = okHttpClient.newCall(reqBuilder.build())
        var chunkDownloaded = chunk.downloaded
        var writePosition = resumeOffset
        val pendingBuffer = ByteArrayOutputStream(FLUSH_THRESHOLD_BYTES)

        suspend fun flushPendingToDiskThenRoom() {
            if (pendingBuffer.size() <= 0) return
            val bytes = pendingBuffer.toByteArray()
            pendingBuffer.reset()
            // 1. Write & FileChannel.force(false) FIRST.
            target.writeAtOffsetAndFlush(writePosition, bytes, bytes.size)
            writePosition += bytes.size
            chunkDownloaded += bytes.size
            val newTaskTotal = totalDownloaded.addAndGet(bytes.size.toLong())
            // 2. ONLY AFTER disk flush succeeds, update Room chunks & tasks.
            downloadDao.updateChunkProgress(chunk.id, chunkDownloaded)
            downloadDao.updateTaskProgress(taskId, newTaskTotal, System.currentTimeMillis())
        }

        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code} downloading chunk ${chunk.id}")
                }
                if (useRangeHeader && response.code != 206) {
                    throw IOException("Server ignored Range header (HTTP ${response.code}) for chunk ${chunk.id}")
                }
                val bodyStream = response.body.byteStream()
                val readBuf = ByteArray(IO_BUFFER_BYTES)
                while (true) {
                    if (!kotlin.coroutines.coroutineContext.isActive) {
                        throw CancellationException("Download paused")
                    }
                    val remaining = if (chunk.length > 0L) {
                        chunk.length - chunkDownloaded - pendingBuffer.size()
                    } else {
                        Long.MAX_VALUE
                    }
                    if (remaining <= 0L) break
                    val toRead = minOf(readBuf.size.toLong(), remaining).toInt()
                    val read = bodyStream.read(readBuf, 0, toRead)
                    if (read <= 0) break
                    pendingBuffer.write(readBuf, 0, read)
                    if (pendingBuffer.size() >= FLUSH_THRESHOLD_BYTES) {
                        flushPendingToDiskThenRoom()
                    }
                }
                flushPendingToDiskThenRoom()
            }
        } catch (cancel: CancellationException) {
            call.cancel()
            withContext(NonCancellable) {
                runCatching { flushPendingToDiskThenRoom() }
            }
            throw cancel
        }
    }

    private suspend fun downloadSingleUnknownSizeStream(
        taskId: Long,
        url: String,
        headers: Map<String, String>,
        chunk: DownloadChunkEntity,
        target: DownloadWriteTarget,
        totalDownloaded: AtomicLong
    ) {
        val req = buildIdentityRequest(url, headers).get().build()
        val call = okHttpClient.newCall(req)
        var writePosition = 0L
        var chunkDownloaded = 0L
        totalDownloaded.set(0L)
        val pendingBuffer = ByteArrayOutputStream(FLUSH_THRESHOLD_BYTES)

        suspend fun flushPending() {
            if (pendingBuffer.size() <= 0) return
            val bytes = pendingBuffer.toByteArray()
            pendingBuffer.reset()
            target.writeAtOffsetAndFlush(writePosition, bytes, bytes.size)
            writePosition += bytes.size
            chunkDownloaded += bytes.size
            totalDownloaded.set(chunkDownloaded)
            downloadDao.updateChunkProgress(chunk.id, chunkDownloaded)
            downloadDao.updateTaskProgress(taskId, chunkDownloaded, System.currentTimeMillis())
        }

        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code} downloading stream")
                }
                val stream = response.body.byteStream()
                val readBuf = ByteArray(IO_BUFFER_BYTES)
                while (true) {
                    if (!kotlin.coroutines.coroutineContext.isActive) {
                        throw CancellationException("Download paused")
                    }
                    val read = stream.read(readBuf)
                    if (read <= 0) break
                    pendingBuffer.write(readBuf, 0, read)
                    if (pendingBuffer.size() >= FLUSH_THRESHOLD_BYTES) {
                        flushPending()
                    }
                }
                flushPending()
            }
        } catch (cancel: CancellationException) {
            call.cancel()
            withContext(NonCancellable) {
                runCatching { flushPending() }
            }
            throw cancel
        }
    }

    companion object {
        private const val IO_BUFFER_BYTES = 32 * 1024
        private const val FLUSH_THRESHOLD_BYTES = 256 * 1024

        /**
         * Always explicitly sets `Accept-Encoding: identity` so OkHttp never transparently
         * gunzips Range responses and corrupts byte offsets.
         */
        fun buildIdentityRequest(url: String, headers: Map<String, String>): Request.Builder {
            val builder = Request.Builder().url(url)
            headers.forEach { (k, v) ->
                if (!k.equals("Accept-Encoding", ignoreCase = true) && k.isNotBlank() && v.isNotBlank()) {
                    builder.header(k, v)
                }
            }
            builder.header("Accept-Encoding", "identity")
            return builder
        }

        fun encodeHeadersJson(headers: Map<String, String>): String? {
            if (headers.isEmpty()) return null
            val obj = JSONObject()
            headers.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank()) obj.put(k, v)
            }
            return obj.toString()
        }

        fun parseHeadersJson(raw: String?): Map<String, String> {
            if (raw.isNullOrBlank()) return emptyMap()
            return runCatching {
                val obj = JSONObject(raw)
                val map = LinkedHashMap<String, String>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    map[key] = obj.optString(key, "")
                }
                map
            }.getOrDefault(emptyMap())
        }
    }
}
