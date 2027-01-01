package io.github.daisukikaffuchino.hoshimi.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiBackendEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiMessageEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiSuggestionEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiThreadEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.PasswordEntryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PasswordDao {
    @Upsert
    suspend fun upsert(entry: PasswordEntryEntity)

    @Query("SELECT * FROM pass WHERE url = :url ORDER BY updated_at DESC")
    suspend fun getByUrl(url: String): List<PasswordEntryEntity>

    @Query("SELECT * FROM pass ORDER BY updated_at DESC")
    fun observeAll(): Flow<List<PasswordEntryEntity>>

    @Query("SELECT * FROM pass ORDER BY updated_at DESC")
    suspend fun getAll(): List<PasswordEntryEntity>

    @Query("DELETE FROM pass WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM pass")
    suspend fun clearAll()
}

@Dao
interface AiDao {
    @Upsert
    suspend fun upsertBackend(backend: AiBackendEntity)

    @Query("SELECT * FROM backends ORDER BY updated_at DESC")
    fun observeBackends(): Flow<List<AiBackendEntity>>

    @Query("SELECT * FROM backends ORDER BY updated_at DESC")
    suspend fun getAllBackends(): List<AiBackendEntity>

    @Query("DELETE FROM backends WHERE id = :id")
    suspend fun deleteBackend(id: String)

    @Upsert
    suspend fun upsertThread(thread: AiThreadEntity)

    @Query("SELECT * FROM threads WHERE id = :id LIMIT 1")
    suspend fun getThread(id: String): AiThreadEntity?

    @Query("SELECT * FROM threads ORDER BY updated_at DESC")
    fun observeThreads(): Flow<List<AiThreadEntity>>

    @Query("DELETE FROM threads WHERE id = :id")
    suspend fun deleteThread(id: String)

    @Query("DELETE FROM threads WHERE id NOT IN (SELECT DISTINCT thread_id FROM messages)")
    suspend fun deleteEmptyThreads()

    @Upsert
    suspend fun upsertMessage(message: AiMessageEntity)

    @Query("SELECT * FROM messages WHERE thread_id = :threadId ORDER BY updated_at ASC")
    fun observeMessages(threadId: String): Flow<List<AiMessageEntity>>

    @Query("SELECT * FROM messages WHERE thread_id = :threadId ORDER BY updated_at ASC")
    suspend fun getMessages(threadId: String): List<AiMessageEntity>

    @Upsert
    suspend fun upsertSuggestion(suggestion: AiSuggestionEntity)

    @Query("SELECT * FROM suggestions ORDER BY updated_at DESC")
    fun observeSuggestions(): Flow<List<AiSuggestionEntity>>

    @Query("DELETE FROM suggestions WHERE id = :id")
    suspend fun deleteSuggestion(id: String)
}
