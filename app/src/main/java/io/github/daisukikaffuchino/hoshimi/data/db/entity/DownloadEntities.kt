package io.github.daisukikaffuchino.hoshimi.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "tasks")
data class DownloadTaskEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "url")
    val url: String,
    @ColumnInfo(name = "header")
    val header: String? = null,
    @ColumnInfo(name = "mimetype")
    val mimetype: String? = null,
    @ColumnInfo(name = "temp_path")
    val tempPath: String? = null,
    @ColumnInfo(name = "file_uri")
    val fileUri: String? = null,
    @ColumnInfo(name = "downloaded_size", defaultValue = "0")
    val downloadedSize: Long = 0L,
    @ColumnInfo(name = "total_size", defaultValue = "-1")
    val totalSize: Long = -1L,
    @ColumnInfo(name = "chunks", defaultValue = "1")
    val chunks: Int = 1,
    @ColumnInfo(name = "priority", defaultValue = "0")
    val priority: Int = 0,
    @ColumnInfo(name = "state", defaultValue = "0")
    val state: Int = 0,
    @ColumnInfo(name = "error_message")
    val errorMessage: String? = null,
    @ColumnInfo(name = "flags", defaultValue = "0")
    val flags: Int = 0,
    @ColumnInfo(name = "updated_at", defaultValue = "0")
    val updatedAt: Long = 0L,
    @ColumnInfo(name = "created_at", defaultValue = "0")
    val createdAt: Long = 0L
)

@Entity(
    tableName = "chunks",
    foreignKeys = [
        ForeignKey(
            entity = DownloadTaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["task_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(name = "idx_chunks_task", value = ["task_id"])
    ]
)
data class DownloadChunkEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "task_id")
    val taskId: Long,
    @ColumnInfo(name = "start")
    val start: Long,
    @ColumnInfo(name = "length")
    val length: Long,
    @ColumnInfo(name = "downloaded", defaultValue = "0")
    val downloaded: Long = 0L,
    @ColumnInfo(name = "flags", defaultValue = "0")
    val flags: Int = 0
)
