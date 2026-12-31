package io.github.daisukikaffuchino.hoshimi.download

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.daisukikaffuchino.hoshimi.data.db.dao.DownloadDao
import io.github.daisukikaffuchino.hoshimi.data.db.entity.DownloadTaskEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single coordinator driving Room `tasks` / `chunks` (SSOT) and coordinating [DownloadService].
 */
@Singleton
class DownloadCoordinator @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val downloadDao: DownloadDao,
    private val chunkDownloader: ChunkDownloader,
    private val storageManager: DownloadStorageManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    internal val jobRegistry = DownloadJobRegistry(scope)
    val speedTracker = DownloadSpeedTracker()
    val speedsFlow: StateFlow<Map<Long, Long>> = speedTracker.speedsFlow
    internal var taskRunner: suspend (Long) -> Unit = { taskId ->
        try {
            chunkDownloader.executeTask(taskId) { downloaded, total ->
                speedTracker.recordProgress(taskId, downloaded, total)
            }
        } finally {
            speedTracker.clear(taskId)
        }
    }

    val tasksFlow = downloadDao.observeTasks()

    fun activeTaskCount(): Int = jobRegistry.activeCount()

    suspend fun enqueue(
        url: String,
        suggestedName: String? = null,
        mimeType: String? = null,
        headers: Map<String, String> = emptyMap()
    ): Long {
        val fileName = suggestedName?.takeIf { it.isNotBlank() }
            ?: ChunkPlanner.resolveFileName(url, null, mimeType)
        val now = System.currentTimeMillis()
        val taskId = withContext(Dispatchers.IO) {
            downloadDao.insertTask(
                DownloadTaskEntity(
                    name = fileName,
                    url = url,
                    header = ChunkDownloader.encodeHeadersJson(headers),
                    mimetype = mimeType,
                    state = DownloadState.QUEUED,
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
        startServiceForAction(DownloadService.ACTION_START_TASK, taskId)
        return taskId
    }

    fun startTaskInService(taskId: Long, onAllIdle: () -> Unit) {
        jobRegistry.start(taskId, taskRunner, onAllIdle)
    }

    suspend fun pauseTask(taskId: Long) {
        jobRegistry.cancelAndJoin(taskId)
        speedTracker.clear(taskId)
        withContext(Dispatchers.IO) {
            val task = downloadDao.getTask(taskId)
            if (task != null && (task.state == DownloadState.RUNNING || task.state == DownloadState.QUEUED)) {
                downloadDao.updateTaskState(taskId, DownloadState.PAUSED, null, System.currentTimeMillis())
            }
        }
    }

    suspend fun pauseAllActive(): Int {
        jobRegistry.cancelAndJoinAll()
        speedTracker.clearAll()
        return withContext(Dispatchers.IO) {
            val active = downloadDao.getTasksByStates(listOf(DownloadState.RUNNING, DownloadState.QUEUED))
            val now = System.currentTimeMillis()
            active.forEach { task ->
                downloadDao.updateTaskState(task.id, DownloadState.PAUSED, null, now)
            }
            active.size
        }
    }

    suspend fun resumeTask(taskId: Long) {
        withContext(Dispatchers.IO) {
            downloadDao.updateTaskState(taskId, DownloadState.QUEUED, null, System.currentTimeMillis())
        }
        startServiceForAction(DownloadService.ACTION_START_TASK, taskId)
    }

    suspend fun resumeAllPaused() {
        val paused = withContext(Dispatchers.IO) {
            downloadDao.getTasksByStates(listOf(DownloadState.PAUSED, DownloadState.FAILED))
        }
        paused.forEach { task -> resumeTask(task.id) }
    }

    suspend fun redownloadTask(taskId: Long) {
        jobRegistry.cancelAndJoin(taskId)
        speedTracker.clear(taskId)
        withContext(Dispatchers.IO) {
            val existing = downloadDao.getTask(taskId) ?: return@withContext
            storageManager.deleteArtifacts(existing.fileUri, existing.tempPath)
            downloadDao.deleteChunksForTask(taskId)
            downloadDao.upsertTask(
                existing.copy(
                    fileUri = null,
                    tempPath = null,
                    downloadedSize = 0L,
                    totalSize = -1L,
                    chunks = 1,
                    state = DownloadState.QUEUED,
                    errorMessage = null,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
        startServiceForAction(DownloadService.ACTION_START_TASK, taskId)
    }

    suspend fun deleteTask(taskId: Long, deleteFile: Boolean = false) {
        jobRegistry.cancelAndJoin(taskId)
        speedTracker.clear(taskId)
        withContext(Dispatchers.IO) {
            val existing = downloadDao.getTask(taskId)
            if (deleteFile && existing != null) {
                storageManager.deleteArtifacts(existing.fileUri, existing.tempPath)
            }
            downloadDao.deleteTask(taskId)
        }
    }

    suspend fun clearCompletedTasks(deleteFiles: Boolean = false): Int {
        return withContext(Dispatchers.IO) {
            val completed = downloadDao.getTasksByStates(listOf(DownloadState.COMPLETED))
            completed.forEach { task ->
                if (deleteFiles) {
                    storageManager.deleteArtifacts(task.fileUri, task.tempPath)
                }
                downloadDao.deleteTask(task.id)
                speedTracker.clear(task.id)
            }
            completed.size
        }
    }

    fun deleteTasksAsync(tasks: List<Pair<Long, Boolean>>) {
        if (tasks.isEmpty()) return
        scope.launch {
            tasks.forEach { (taskId, deleteFile) ->
                deleteTask(taskId, deleteFile)
            }
        }
    }

    private fun startServiceForAction(action: String, taskId: Long) {
        val intent = Intent(context, DownloadService::class.java).apply {
            this.action = action
            putExtra(DownloadService.EXTRA_TASK_ID, taskId)
        }
        runCatching {
            ContextCompat.startForegroundService(context, intent)
        }.onFailure {
            // Fallback if FGS launch is restricted in background: execute directly in coordinator scope.
            startTaskInService(taskId) {}
        }
    }
}

internal class DownloadJobRegistry(private val scope: CoroutineScope) {
    private val runningJobs = ConcurrentHashMap<Long, Job>()

    fun activeCount(): Int = runningJobs.size

    fun start(
        taskId: Long,
        runner: suspend (Long) -> Unit,
        onAllIdle: () -> Unit
    ): Boolean {
        if (runningJobs.containsKey(taskId)) return false
        lateinit var job: Job
        job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                runner(taskId)
            } finally {
                runningJobs.remove(taskId, job)
                if (runningJobs.isEmpty()) {
                    onAllIdle()
                }
            }
        }
        if (runningJobs.putIfAbsent(taskId, job) != null) {
            job.cancel()
            return false
        }
        job.start()
        return true
    }

    suspend fun cancelAndJoin(taskId: Long) {
        runningJobs.remove(taskId)?.cancelAndJoin()
    }

    suspend fun cancelAndJoinAll() {
        val jobs = runningJobs.keys.toList().mapNotNull { runningJobs.remove(it) }
        jobs.forEach { it.cancel() }
        jobs.forEach { it.join() }
    }
}
