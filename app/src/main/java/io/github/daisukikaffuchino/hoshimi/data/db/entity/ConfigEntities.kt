package io.github.daisukikaffuchino.hoshimi.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "conf")
data class SiteConfEntity(
    @PrimaryKey
    @ColumnInfo(name = "domain")
    val domain: String,
    @ColumnInfo(name = "data")
    val data: String
)

@Entity(
    tableName = "settings",
    indices = [
        Index(name = "idx_settings_type", value = ["type"])
    ]
)
data class SettingRecordEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "content")
    val content: String,
    @ColumnInfo(name = "note")
    val note: String? = null,
    @ColumnInfo(name = "flag", defaultValue = "0")
    val flag: Int = 0,
    @ColumnInfo(name = "type", defaultValue = "0")
    val type: Int = 0,
    @ColumnInfo(name = "updated_at", defaultValue = "0")
    val updatedAt: Long = 0L,
    @ColumnInfo(name = "created_at", defaultValue = "0")
    val createdAt: Long = 0L
)
