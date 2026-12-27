package io.github.daisukikaffuchino.hoshimi.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import io.github.daisukikaffuchino.hoshimi.data.db.entity.DownloadChunkEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.DownloadTaskEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTask(task: DownloadTaskEntity): Long

    @Upsert
    suspend fun upsertTask(task: DownloadTaskEntity): Long

    @Query("SELECT * FROM tasks ORDER BY created_at DESC, id DESC")
    fun observeTasks(): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM tasks WHERE id = :taskId LIMIT 1")
    suspend fun getTask(taskId: Long): DownloadTaskEntity?

    @Query("SELECT * FROM tasks WHERE state IN (:states) ORDER BY priority DESC, created_at ASC")
    suspend fun getTasksByStates(states: List<Int>): List<DownloadTaskEntity>

    @Query("UPDATE tasks SET downloaded_size = :downloadedSize, updated_at = :updatedAt WHERE id = :taskId")
    suspend fun updateTaskProgress(taskId: Long, downloadedSize: Long, updatedAt: Long)

    @Query("UPDATE tasks SET state = :state, error_message = :errorMessage, updated_at = :updatedAt WHERE id = :taskId")
    suspend fun updateTaskState(taskId: Long, state: Int, errorMessage: String?, updatedAt: Long)

    @Query(
        "UPDATE tasks SET name = :name, mimetype = :mimeType, total_size = :totalSize, " +
            "chunks = :chunks, file_uri = :fileUri, temp_path = :tempPath, updated_at = :updatedAt " +
            "WHERE id = :taskId"
    )
    suspend fun updateTaskPrepared(
        taskId: Long,
        name: String,
        mimeType: String?,
        totalSize: Long,
        chunks: Int,
        fileUri: String?,
        tempPath: String?,
        updatedAt: Long
    )

    @Query(
        "UPDATE tasks SET state = :state, file_uri = :fileUri, temp_path = NULL, " +
            "downloaded_size = :downloadedSize, total_size = :totalSize, error_message = NULL, " +
            "updated_at = :updatedAt WHERE id = :taskId"
    )
    suspend fun markTaskCompleted(
        taskId: Long,
        state: Int,
        fileUri: String?,
        downloadedSize: Long,
        totalSize: Long,
        updatedAt: Long
    )

    @Query("DELETE FROM tasks WHERE id = :taskId")
    suspend fun deleteTask(taskId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChunks(chunks: List<DownloadChunkEntity>)

    @Query("SELECT * FROM chunks WHERE task_id = :taskId ORDER BY start ASC")
    suspend fun getChunksForTask(taskId: Long): List<DownloadChunkEntity>

    @Query("UPDATE chunks SET downloaded = :downloaded WHERE id = :chunkId")
    suspend fun updateChunkProgress(chunkId: Long, downloaded: Long)

    @Query("DELETE FROM chunks WHERE task_id = :taskId")
    suspend fun deleteChunksForTask(taskId: Long)
}
