package io.github.daisukikaffuchino.hoshimi.download

import android.net.Uri
import io.github.daisukikaffuchino.hoshimi.data.db.dao.DownloadDao
import io.github.daisukikaffuchino.hoshimi.data.db.entity.DownloadChunkEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.DownloadTaskEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketException
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicBoolean

class DownloadNetworkRetryPolicyTest {

    @Test
    fun waitsForNetworkOnlyOnOfflineIoErrorsAndNeverOnHttpOrCancel() {
        assertTrue(
            DownloadNetworkRetryPolicy.shouldWaitForNetwork(
                SocketException("Software caused connection abort"),
                hasValidatedNetwork = false
            )
        )
        assertTrue(
            DownloadNetworkRetryPolicy.shouldWaitForNetwork(
                RuntimeException("wrapped", UnknownHostException("host")),
                hasValidatedNetwork = false
            )
        )
        assertFalse(
            DownloadNetworkRetryPolicy.shouldWaitForNetwork(
                UnknownHostException("nonexistent.invalid"),
                hasValidatedNetwork = true
            )
        )
        assertFalse(
            DownloadNetworkRetryPolicy.shouldWaitForNetwork(
                DownloadHttpStatusException(404, "HTTP 404"),
                hasValidatedNetwork = false
            )
        )
        assertFalse(
            DownloadNetworkRetryPolicy.shouldWaitForNetwork(
                CancellationException("paused"),
                hasValidatedNetwork = false
            )
        )
        assertTrue(DownloadNetworkRetryPolicy.isTransientNetworkException(SocketException("reset")))
        assertFalse(DownloadNetworkRetryPolicy.isTransientNetworkException(DownloadHttpStatusException(500, "HTTP 500")))
    }

    @Test
    fun chunkDownloaderTransitionsToWaitingNetworkWhenOfflineBeforeStart() = runBlocking {
        val dao = SingleTaskDao(
            DownloadTaskEntity(
                id = 7L,
                name = "archive.zip",
                url = "https://example.com/archive.zip",
                state = DownloadState.QUEUED
            )
        )
        val callbackFired = AtomicBoolean(false)
        ChunkDownloader.executeTaskInternal(
            taskId = 7L,
            okHttpClient = OkHttpClient(),
            downloadDao = dao,
            safTreeUriProvider = { null },
            targetFactory = { _, _, _, _, _, _ -> error("Should not open target while offline") },
            hasValidatedNetwork = { false },
            networkDropGraceMs = 0L,
            onWaitingForNetwork = { callbackFired.set(true) }
        )
        assertEquals(DownloadState.WAITING_NETWORK, dao.task?.state)
        assertTrue(callbackFired.get())
    }

    @Test
    fun chunkDownloaderTransitionsToWaitingNetworkWhenSocketDropsMidTransfer() = runBlocking {
        val dao = SingleTaskDao(
            DownloadTaskEntity(
                id = 8L,
                name = "video.mp4",
                url = "https://example.com/video.mp4",
                totalSize = 1024L,
                downloadedSize = 256L,
                chunks = 1,
                state = DownloadState.QUEUED
            ),
            chunks = listOf(
                DownloadChunkEntity(id = 80L, taskId = 8L, start = 0L, length = 1024L, downloaded = 256L)
            )
        )
        val online = AtomicBoolean(true)
        val waitingNotified = AtomicBoolean(false)
        val client = OkHttpClient.Builder()
            .addInterceptor {
                online.set(false)
                throw SocketException("Network is unreachable")
            }
            .build()

        ChunkDownloader.executeTaskInternal(
            taskId = 8L,
            okHttpClient = client,
            downloadDao = dao,
            safTreeUriProvider = { null },
            targetFactory = { _, _, _, _, _, _ ->
                object : DownloadWriteTarget {
                    override val fileUri: String? = null
                    override val tempPath: String? = "/tmp/video.mp4"
                    override fun writeAtOffsetAndFlush(offset: Long, data: ByteArray, length: Int) = Unit
                    override fun truncateToZero() = Unit
                    override fun finalizeTarget(fileName: String, mimeType: String): Uri? = null
                    override fun close() = Unit
                }
            },
            hasValidatedNetwork = { online.get() },
            networkDropGraceMs = 0L,
            onWaitingForNetwork = { waitingNotified.set(true) }
        )

        assertEquals(DownloadState.WAITING_NETWORK, dao.task?.state)
        assertEquals(null, dao.task?.errorMessage)
        assertTrue(waitingNotified.get())
    }

    private class SingleTaskDao(
        var task: DownloadTaskEntity?,
        chunks: List<DownloadChunkEntity> = emptyList()
    ) : DownloadDao {
        private val chunkList = chunks.toMutableList()
        override suspend fun insertTask(task: DownloadTaskEntity): Long = task.id
        override suspend fun upsertTask(task: DownloadTaskEntity): Long = task.id
        override fun observeTasks(): Flow<List<DownloadTaskEntity>> = emptyFlow()
        override suspend fun getTask(taskId: Long): DownloadTaskEntity? = task?.takeIf { it.id == taskId }
        override suspend fun getTasksByStates(states: List<Int>): List<DownloadTaskEntity> =
            listOfNotNull(task?.takeIf { it.state in states })
        override suspend fun updateTaskProgress(taskId: Long, downloadedSize: Long, updatedAt: Long) {
            task = task?.copy(downloadedSize = downloadedSize, updatedAt = updatedAt)
        }
        override suspend fun updateTaskState(taskId: Long, state: Int, errorMessage: String?, updatedAt: Long) {
            task = task?.copy(state = state, errorMessage = errorMessage, updatedAt = updatedAt)
        }
        override suspend fun updateTaskPrepared(
            taskId: Long,
            name: String,
            mimeType: String?,
            totalSize: Long,
            chunks: Int,
            fileUri: String?,
            tempPath: String?,
            updatedAt: Long
        ) {
            task = task?.copy(name = name, mimetype = mimeType, totalSize = totalSize, chunks = chunks)
        }
        override suspend fun markTaskCompleted(
            taskId: Long,
            state: Int,
            fileUri: String?,
            downloadedSize: Long,
            totalSize: Long,
            updatedAt: Long
        ) {
            task = task?.copy(state = state, downloadedSize = downloadedSize, totalSize = totalSize)
        }
        override suspend fun deleteTask(taskId: Long) {
            if (task?.id == taskId) task = null
        }
        override suspend fun insertChunks(chunks: List<DownloadChunkEntity>) {
            chunkList.addAll(chunks)
        }
        override suspend fun getChunksForTask(taskId: Long): List<DownloadChunkEntity> =
            chunkList.filter { it.taskId == taskId }
        override suspend fun updateChunkProgress(chunkId: Long, downloaded: Long) {
            val idx = chunkList.indexOfFirst { it.id == chunkId }
            if (idx >= 0) chunkList[idx] = chunkList[idx].copy(downloaded = downloaded)
        }
        override suspend fun deleteChunksForTask(taskId: Long) {
            chunkList.removeAll { it.taskId == taskId }
        }
    }
}
