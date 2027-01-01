package io.github.daisukikaffuchino.hoshimi.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import io.github.daisukikaffuchino.hoshimi.data.db.entity.HistoryEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.TabEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface HistoryDao {
    @Query(
        "INSERT INTO history(url, title, updated_at) VALUES (:url, :title, :updatedAt) " +
            "ON CONFLICT(url) DO UPDATE SET title = excluded.title, updated_at = excluded.updated_at"
    )
    suspend fun upsertVisit(url: String, title: String, updatedAt: Long)

    @Query("SELECT * FROM history ORDER BY updated_at DESC LIMIT :limit")
    fun observeRecent(limit: Int = 200): Flow<List<HistoryEntity>>

    @Query("SELECT * FROM history WHERE url = :url LIMIT 1")
    suspend fun getByUrl(url: String): HistoryEntity?

    @Query("SELECT COUNT(*) FROM history")
    suspend fun count(): Int

    @Query("DELETE FROM history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM history WHERE updated_at >= :sinceMs")
    suspend fun deleteSince(sinceMs: Long)

    @Query("DELETE FROM history")
    suspend fun clearAll()
}

@Dao
interface TabDao {
    @Upsert
    suspend fun upsert(tab: TabEntity)

    @Query("SELECT * FROM tabs ORDER BY ordering ASC, last_visited_at DESC")
    fun observeAll(): Flow<List<TabEntity>>

    @Query("SELECT * FROM tabs ORDER BY ordering ASC, last_visited_at DESC")
    suspend fun getAll(): List<TabEntity>

    @Query("SELECT * FROM tabs WHERE _id = :id LIMIT 1")
    suspend fun getById(id: String): TabEntity?

    @Query("DELETE FROM tabs WHERE _id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM tabs")
    suspend fun clearAll()
}
