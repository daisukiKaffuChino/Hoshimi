package io.github.daisukikaffuchino.hoshimi.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "bookmark_folders",
    foreignKeys = [
        ForeignKey(
            entity = BookmarkFolderEntity::class,
            parentColumns = ["_id"],
            childColumns = ["parent_folder_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(
            name = "idx_bookmark_folders_parent",
            value = ["parent_folder_id", "ordering"]
        )
    ]
)
data class BookmarkFolderEntity(
    @PrimaryKey
    @ColumnInfo(name = "_id")
    val id: String,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "parent_folder_id")
    val parentFolderId: String? = null,
    @ColumnInfo(name = "ordering", defaultValue = "0")
    val ordering: Int = 0,
    @ColumnInfo(name = "created_at", defaultValue = "0")
    val createdAt: Long = 0L,
    @ColumnInfo(name = "last_updated_at", defaultValue = "0")
    val lastUpdatedAt: Long = 0L
)

@Entity(
    tableName = "bookmark_items",
    foreignKeys = [
        ForeignKey(
            entity = BookmarkFolderEntity::class,
            parentColumns = ["_id"],
            childColumns = ["folder_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(
            name = "idx_bookmark_items_folder",
            value = ["folder_id", "ordering"]
        ),
        Index(
            name = "idx_bookmark_items_url",
            value = ["url"]
        )
    ]
)
data class BookmarkItemEntity(
    @PrimaryKey
    @ColumnInfo(name = "_id")
    val id: String,
    @ColumnInfo(name = "url")
    val url: String,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "folder_id")
    val folderId: String? = null,
    @ColumnInfo(name = "ordering", defaultValue = "0")
    val ordering: Int = 0,
    @ColumnInfo(name = "created_at", defaultValue = "0")
    val createdAt: Long = 0L,
    @ColumnInfo(name = "last_updated_at", defaultValue = "0")
    val lastUpdatedAt: Long = 0L,
    @ColumnInfo(name = "pinned_to_home", defaultValue = "0")
    val pinnedToHome: Boolean = false
)
