package io.github.daisukikaffuchino.hoshimi.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "history",
    indices = [
        Index(name = "idx_history_url", value = ["url"], unique = true),
        Index(
            name = "idx_history_updated",
            value = ["updated_at"],
            orders = [Index.Order.DESC]
        )
    ]
)
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "url")
    val url: String,
    @ColumnInfo(name = "title", defaultValue = "")
    val title: String = "",
    @ColumnInfo(name = "updated_at", defaultValue = "0")
    val updatedAt: Long = 0L
)

@Entity(tableName = "tabs")
data class TabEntity(
    @PrimaryKey
    @ColumnInfo(name = "_id")
    val id: String,
    @ColumnInfo(name = "url", defaultValue = "")
    val url: String = "",
    @ColumnInfo(name = "title", defaultValue = "")
    val title: String = "",
    @ColumnInfo(name = "state_file_path")
    val stateFilePath: String? = null,
    @ColumnInfo(name = "flags", defaultValue = "0")
    val flags: Int = 0,
    @ColumnInfo(name = "ordering", defaultValue = "0")
    val ordering: Int = 0,
    @ColumnInfo(name = "last_visited_at", defaultValue = "0")
    val lastVisitedAt: Long = 0L
)
