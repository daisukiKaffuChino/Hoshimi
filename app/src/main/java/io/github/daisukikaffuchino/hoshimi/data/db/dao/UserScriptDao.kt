package io.github.daisukikaffuchino.hoshimi.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import io.github.daisukikaffuchino.hoshimi.data.db.entity.ScriptVariableEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.UserScriptEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface UserScriptDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertScript(script: UserScriptEntity): Long

    @Upsert
    suspend fun upsertScript(script: UserScriptEntity): Long

    @Query("SELECT * FROM scripts WHERE enabled = 1 ORDER BY _id ASC")
    fun observeEnabledScripts(): Flow<List<UserScriptEntity>>

    @Query("SELECT * FROM scripts ORDER BY _id ASC")
    fun observeAllScripts(): Flow<List<UserScriptEntity>>

    @Query("SELECT * FROM scripts ORDER BY _id ASC")
    suspend fun getAllScripts(): List<UserScriptEntity>

    @Query("SELECT * FROM scripts WHERE script_id = :scriptId LIMIT 1")
    suspend fun getScriptById(scriptId: String): UserScriptEntity?

    @Query("DELETE FROM scripts WHERE script_id = :scriptId")
    suspend fun deleteScriptById(scriptId: String)

    @Query(
        "INSERT INTO variables(script_id, name, value, value_file_path) " +
            "VALUES (:scriptId, :name, :value, :valueFilePath) " +
            "ON CONFLICT(script_id, name) DO UPDATE SET " +
            "value = excluded.value, value_file_path = excluded.value_file_path"
    )
    suspend fun upsertVariable(
        scriptId: String,
        name: String,
        value: String?,
        valueFilePath: String?
    )

    @Query("SELECT * FROM variables WHERE script_id = :scriptId ORDER BY name ASC")
    suspend fun getVariablesForScript(scriptId: String): List<ScriptVariableEntity>

    @Query("SELECT * FROM variables WHERE script_id = :scriptId AND name = :name LIMIT 1")
    suspend fun getVariable(scriptId: String, name: String): ScriptVariableEntity?

    @Query("DELETE FROM variables WHERE script_id = :scriptId AND name = :name")
    suspend fun deleteVariable(scriptId: String, name: String)
}
