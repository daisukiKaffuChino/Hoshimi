package io.github.daisukikaffuchino.hoshimi.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "pass",
    indices = [
        Index(name = "idx_pass_url", value = ["url"])
    ]
)
data class PasswordEntryEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "name")
    val name: String? = null,
    @ColumnInfo(name = "url")
    val url: String,
    @ColumnInfo(name = "username")
    val username: String,
    @ColumnInfo(name = "password_enc")
    val passwordEnc: String,
    @ColumnInfo(name = "note")
    val note: String? = null,
    @ColumnInfo(name = "updated_at", defaultValue = "0")
    val updatedAt: Long = 0L,
    @ColumnInfo(name = "created_at", defaultValue = "0")
    val createdAt: Long = 0L
)

@Entity(tableName = "backends")
data class AiBackendEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "url")
    val url: String,
    @ColumnInfo(name = "token_enc")
    val tokenEnc: String,
    @ColumnInfo(name = "models")
    val models: String? = null,
    @ColumnInfo(name = "flags", defaultValue = "0")
    val flags: Int = 0,
    @ColumnInfo(name = "updated_at", defaultValue = "0")
    val updatedAt: Long = 0L,
    @ColumnInfo(name = "created_at", defaultValue = "0")
    val createdAt: Long = 0L
)

@Entity(tableName = "threads")
data class AiThreadEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "name")
    val name: String? = null,
    @ColumnInfo(name = "preview")
    val preview: String? = null,
    @ColumnInfo(name = "flags", defaultValue = "0")
    val flags: Int = 0,
    @ColumnInfo(name = "updated_at", defaultValue = "0")
    val updatedAt: Long = 0L,
    @ColumnInfo(name = "created_at", defaultValue = "0")
    val createdAt: Long = 0L
)

@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(
            entity = AiThreadEntity::class,
            parentColumns = ["id"],
            childColumns = ["thread_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(
            name = "idx_messages_thread",
            value = ["thread_id", "updated_at"]
        )
    ]
)
data class AiMessageEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "thread_id")
    val threadId: String,
    @ColumnInfo(name = "content")
    val content: String,
    @ColumnInfo(name = "reasoning")
    val reasoning: String? = null,
    @ColumnInfo(name = "role")
    val role: String,
    @ColumnInfo(name = "flags", defaultValue = "0")
    val flags: Int = 0,
    @ColumnInfo(name = "updated_at", defaultValue = "0")
    val updatedAt: Long = 0L
)

@Entity(tableName = "suggestions")
data class AiSuggestionEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "name")
    val name: String? = null,
    @ColumnInfo(name = "content")
    val content: String? = null,
    @ColumnInfo(name = "vendors")
    val vendors: String? = null,
    @ColumnInfo(name = "required")
    val required: String? = null,
    @ColumnInfo(name = "type", defaultValue = "0")
    val type: Int = 0,
    @ColumnInfo(name = "flags", defaultValue = "0")
    val flags: Int = 0,
    @ColumnInfo(name = "updated_at", defaultValue = "0")
    val updatedAt: Long = 0L,
    @ColumnInfo(name = "created_at", defaultValue = "0")
    val createdAt: Long = 0L
)
