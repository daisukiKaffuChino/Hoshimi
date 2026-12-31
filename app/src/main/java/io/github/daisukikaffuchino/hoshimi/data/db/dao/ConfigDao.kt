package io.github.daisukikaffuchino.hoshimi.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import io.github.daisukikaffuchino.hoshimi.data.db.entity.SettingRecordEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.SiteConfEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SiteConfDao {
    @Upsert
    suspend fun upsert(conf: SiteConfEntity)

    @Query("SELECT * FROM conf WHERE domain = :domain LIMIT 1")
    suspend fun getByDomain(domain: String): SiteConfEntity?

    @Query("SELECT * FROM conf ORDER BY domain ASC")
    fun observeAll(): Flow<List<SiteConfEntity>>

    @Query("SELECT * FROM conf ORDER BY domain ASC")
    suspend fun getAll(): List<SiteConfEntity>

    @Query("DELETE FROM conf WHERE domain = :domain")
    suspend fun deleteByDomain(domain: String)
}

@Dao
interface SettingRecordDao {
    @Upsert
    suspend fun upsert(record: SettingRecordEntity): Long

    @Query("SELECT * FROM settings WHERE type = :type ORDER BY id ASC")
    fun observeByType(type: Int): Flow<List<SettingRecordEntity>>

    @Query("SELECT * FROM settings WHERE type = :type ORDER BY id ASC")
    suspend fun getByType(type: Int): List<SettingRecordEntity>

    @Query("SELECT * FROM settings WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): SettingRecordEntity?

    @Query("DELETE FROM settings WHERE id = :id")
    suspend fun deleteById(id: Long)
}
