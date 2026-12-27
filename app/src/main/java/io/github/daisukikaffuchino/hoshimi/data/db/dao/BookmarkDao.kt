package io.github.daisukikaffuchino.hoshimi.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import io.github.daisukikaffuchino.hoshimi.data.db.entity.BookmarkFolderEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.BookmarkItemEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BookmarkDao {
    @Upsert
    suspend fun upsertFolder(folder: BookmarkFolderEntity)

    @Upsert
    suspend fun upsertItem(item: BookmarkItemEntity)

    @Query(
        "SELECT * FROM bookmark_folders " +
            "WHERE (:parentId IS NULL AND parent_folder_id IS NULL) OR parent_folder_id = :parentId " +
            "ORDER BY ordering ASC, created_at ASC"
    )
    fun observeFolders(parentId: String?): Flow<List<BookmarkFolderEntity>>

    @Query(
        "SELECT * FROM bookmark_items " +
            "WHERE (:folderId IS NULL AND folder_id IS NULL) OR folder_id = :folderId " +
            "ORDER BY ordering ASC, created_at ASC"
    )
    fun observeItems(folderId: String?): Flow<List<BookmarkItemEntity>>

    @Query("SELECT * FROM bookmark_items WHERE _id = :itemId LIMIT 1")
    suspend fun findById(itemId: String): BookmarkItemEntity?

    @Query("SELECT * FROM bookmark_items WHERE url = :url LIMIT 1")
    suspend fun findByUrl(url: String): BookmarkItemEntity?

    @Query("DELETE FROM bookmark_folders WHERE _id = :folderId")
    suspend fun deleteFolder(folderId: String)

    @Query("DELETE FROM bookmark_items WHERE _id = :itemId")
    suspend fun deleteItem(itemId: String)

    @Query("SELECT * FROM bookmark_items WHERE pinned_to_home = 1 ORDER BY ordering ASC, created_at ASC")
    fun observeHomePinnedItems(): Flow<List<BookmarkItemEntity>>

    @Query("SELECT * FROM bookmark_folders ORDER BY ordering ASC, created_at ASC")
    fun observeAllFolders(): Flow<List<BookmarkFolderEntity>>

    @Query("SELECT * FROM bookmark_items ORDER BY ordering ASC, created_at ASC")
    fun observeAllItems(): Flow<List<BookmarkItemEntity>>

    @Query("SELECT * FROM bookmark_folders ORDER BY ordering ASC, created_at ASC")
    suspend fun getAllFolders(): List<BookmarkFolderEntity>

    @Query("SELECT * FROM bookmark_items ORDER BY ordering ASC, created_at ASC")
    suspend fun getAllItems(): List<BookmarkItemEntity>

    @Query("SELECT COUNT(*) FROM bookmark_folders")
    suspend fun countFolders(): Int

    @Query("SELECT COUNT(*) FROM bookmark_items")
    suspend fun countItems(): Int
}
