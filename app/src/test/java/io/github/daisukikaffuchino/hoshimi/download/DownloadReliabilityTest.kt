package io.github.daisukikaffuchino.hoshimi.download

import android.net.Uri
import io.github.daisukikaffuchino.hoshimi.data.db.dao.DownloadDao
import io.github.daisukikaffuchino.hoshimi.data.db.entity.DownloadChunkEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.DownloadTaskEntity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicInteger

class DownloadReliabilityTest {

    private class InMemoryDownloadDao(
        task: DownloadTaskEntity,
        chunks: List<DownloadChunkEntity>
    ) : DownloadDao {
        var currentTask: DownloadTaskEntity? = task
        val chunkMap = LinkedHashMap<Long, DownloadChunkEntity>().apply {
            chunks.forEach { put(it.id, it) }
        }

        override suspend fun insertTask(task: DownloadTaskEntity): Long {
            currentTask = task
            return task.id
        }

        override suspend fun upsertTask(task: DownloadTaskEntity): Long {
            currentTask = task
            return task.id
        }

        override fun observeTasks(): Flow<List<DownloadTaskEntity>> = emptyFlow()

        override suspend fun getTask(taskId: Long): DownloadTaskEntity? =
            currentTask?.takeIf { it.id == taskId }

        override suspend fun getTasksByStates(states: List<Int>): List<DownloadTaskEntity> =
            listOfNotNull(currentTask?.takeIf { it.state in states })

        override suspend fun updateTaskProgress(taskId: Long, downloadedSize: Long, updatedAt: Long) {
            currentTask = currentTask?.copy(downloadedSize = downloadedSize, updatedAt = updatedAt)
        }

        override suspend fun updateTaskState(taskId: Long, state: Int, errorMessage: String?, updatedAt: Long) {
            currentTask = currentTask?.copy(state = state, errorMessage = errorMessage, updatedAt = updatedAt)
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
            currentTask = currentTask?.copy(
                name = name,
                mimetype = mimeType,
                totalSize = totalSize,
                chunks = chunks,
                fileUri = fileUri,
                tempPath = tempPath,
                updatedAt = updatedAt
            )
        }

        override suspend fun markTaskCompleted(
            taskId: Long,
            state: Int,
            fileUri: String?,
            downloadedSize: Long,
            totalSize: Long,
            updatedAt: Long
        ) {
            currentTask = currentTask?.copy(
                state = state,
                fileUri = fileUri,
                tempPath = null,
                downloadedSize = downloadedSize,
                totalSize = totalSize,
                errorMessage = null,
                updatedAt = updatedAt
            )
        }

        override suspend fun deleteTask(taskId: Long) {
            if (currentTask?.id == taskId) currentTask = null
        }

        override suspend fun insertChunks(chunks: List<DownloadChunkEntity>) {
            chunks.forEach { chunkMap[it.id] = it }
        }

        override suspend fun getChunksForTask(taskId: Long): List<DownloadChunkEntity> =
            chunkMap.values.filter { it.taskId == taskId }.sortedBy { it.start }

        override suspend fun updateChunkProgress(chunkId: Long, downloaded: Long) {
            chunkMap[chunkId]?.let { chunkMap[chunkId] = it.copy(downloaded = downloaded) }
        }

        override suspend fun deleteChunksForTask(taskId: Long) {
            chunkMap.entries.removeAll { it.value.taskId == taskId }
        }
    }

    private class InMemoryWriteTarget(initialData: ByteArray = ByteArray(0)) : DownloadWriteTarget {
        override val fileUri: String? = null
        override val tempPath: String? = "/mem/file.bin"

        private var data = initialData.copyOf()
        var truncateCalls = 0
            private set

        @Synchronized
        override fun writeAtOffsetAndFlush(offset: Long, data: ByteArray, length: Int) {
            val end = (offset + length).toInt()
            if (end > this.data.size) {
                this.data = this.data.copyOf(end)
            }
            System.arraycopy(data, 0, this.data, offset.toInt(), length)
        }

        @Synchronized
        override fun truncateToZero() {
            truncateCalls++
            data = ByteArray(0)
        }

        override fun finalizeTarget(fileName: String, mimeType: String): Uri? = null
        override fun close() = Unit

        fun snapshot(): ByteArray = data.copyOf()
    }

    @Test
    fun singleChunkResumeRestartsCleanlyWhenServerIgnoresRangeWithHttp200() = runBlocking {
        val fullPayload = "0123456789ABCDEF-HOSHIMI-FULL-BODY".toByteArray(Charsets.UTF_8)
        val stalePrefix = "STALE-STALE-".toByteArray(Charsets.UTF_8)
        val dao = InMemoryDownloadDao(
            task = DownloadTaskEntity(
                id = 1L,
                name = "file.bin",
                url = "https://example.com/file.bin",
                totalSize = fullPayload.size.toLong(),
                downloadedSize = stalePrefix.size.toLong(),
                chunks = 1,
                state = DownloadState.PAUSED
            ),
            chunks = listOf(
                DownloadChunkEntity(
                    id = 10L,
                    taskId = 1L,
                    start = 0L,
                    length = fullPayload.size.toLong(),
                    downloaded = stalePrefix.size.toLong()
                )
            )
        )
        val target = InMemoryWriteTarget(stalePrefix)
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                // Simulate a server that ignores Range and returns 200 with full entity body.
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Length", fullPayload.size.toString())
                    .body(fullPayload.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            }
            .build()

        ChunkDownloader.executeTaskInternal(
            taskId = 1L,
            okHttpClient = client,
            downloadDao = dao,
            safTreeUriProvider = { null },
            targetFactory = { _, _, _, _, _, _ -> target }
        )

        assertEquals(DownloadState.COMPLETED, dao.currentTask?.state)
        assertEquals(1, target.truncateCalls)
        assertEquals(fullPayload.size.toLong(), dao.currentTask?.downloadedSize)
        assertArrayEquals(fullPayload, target.snapshot())
    }

    @Test
    fun multiChunkFailsWhenServerIgnoresRangeWithHttp200() = runBlocking {
        val bodyBytes = ByteArray(100) { it.toByte() }
        val dao = InMemoryDownloadDao(
            task = DownloadTaskEntity(
                id = 2L,
                name = "multi.bin",
                url = "https://example.com/multi.bin",
                totalSize = 100L,
                downloadedSize = 0L,
                chunks = 2,
                state = DownloadState.PAUSED
            ),
            chunks = listOf(
                DownloadChunkEntity(id = 20L, taskId = 2L, start = 0L, length = 50L, downloaded = 0L),
                DownloadChunkEntity(id = 21L, taskId = 2L, start = 50L, length = 50L, downloaded = 0L)
            )
        )
        val target = InMemoryWriteTarget()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Length", bodyBytes.size.toString())
                    .body(bodyBytes.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            }
            .build()

        ChunkDownloader.executeTaskInternal(
            taskId = 2L,
            okHttpClient = client,
            downloadDao = dao,
            safTreeUriProvider = { null },
            targetFactory = { _, _, _, _, _, _ -> target }
        )

        assertEquals(DownloadState.FAILED, dao.currentTask?.state)
        assertEquals(0, target.truncateCalls)
        assertTrue(dao.currentTask?.errorMessage?.contains("200") == true)
    }

    @Test
    fun jobRegistryPreventsDuplicateRunsCleansUpOnFinishAndJoinsOnCancel() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val registry = DownloadJobRegistry(scope)

        // 1. Fast-finishing job always removes itself and triggers onAllIdle (no lazy/put race)
        val idleSignal = CompletableDeferred<Unit>()
        val runs = AtomicInteger(0)
        assertTrue(
            registry.start(
                taskId = 42L,
                runner = { runs.incrementAndGet() },
                onAllIdle = { idleSignal.complete(Unit) }
            )
        )
        idleSignal.await()
        assertEquals(1, runs.get())
        assertEquals(0, registry.activeCount())

        // 2. Duplicate start for active task is rejected; cancelAndJoin awaits cleanup
        val started = CompletableDeferred<Unit>()
        var flushCompleted = false
        assertTrue(
            registry.start(
                taskId = 99L,
                runner = {
                    started.complete(Unit)
                    try {
                        awaitCancellation()
                    } finally {
                        withContext(NonCancellable) {
                            Thread.sleep(60L)
                            flushCompleted = true
                        }
                    }
                },
                onAllIdle = {}
            )
        )
        started.await()
        assertFalse(registry.start(taskId = 99L, runner = {}, onAllIdle = {}))
        registry.cancelAndJoin(99L)
        assertTrue("cancelAndJoin must wait for NonCancellable flush to complete", flushCompleted)
        assertEquals(0, registry.activeCount())
    }
}
