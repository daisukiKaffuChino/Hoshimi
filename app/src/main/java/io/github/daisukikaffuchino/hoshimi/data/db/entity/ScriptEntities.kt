package io.github.daisukikaffuchino.hoshimi.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "scripts",
    indices = [
        Index(name = "idx_scripts_script_id", value = ["script_id"], unique = true)
    ]
)
data class UserScriptEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "_id")
    val id: Long = 0L,
    @ColumnInfo(name = "script_id")
    val scriptId: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "version")
    val version: String? = null,
    @ColumnInfo(name = "content_path")
    val contentPath: String,
    @ColumnInfo(name = "matches")
    val matches: String? = null,
    @ColumnInfo(name = "exclude_matches")
    val excludeMatches: String? = null,
    @ColumnInfo(name = "includes")
    val includes: String? = null,
    @ColumnInfo(name = "excludes")
    val excludes: String? = null,
    @ColumnInfo(name = "run_at", defaultValue = "0")
    val runAt: Int = 0,
    @ColumnInfo(name = "requires")
    val requires: String? = null,
    @ColumnInfo(name = "resources")
    val resources: String? = null,
    @ColumnInfo(name = "enabled", defaultValue = "1")
    val enabled: Boolean = true,
    @ColumnInfo(name = "flags", defaultValue = "0")
    val flags: Int = 0,
    @ColumnInfo(name = "grant", defaultValue = "0")
    val grant: Long = 0L,
    @ColumnInfo(name = "icon_url")
    val iconUrl: String? = null,
    @ColumnInfo(name = "homepage_url")
    val homepageUrl: String? = null,
    @ColumnInfo(name = "support_url")
    val supportUrl: String? = null,
    @ColumnInfo(name = "download_url")
    val downloadUrl: String? = null,
    @ColumnInfo(name = "user_overrides")
    val userOverrides: String? = null,
    @ColumnInfo(name = "last_updated_at", defaultValue = "0")
    val lastUpdatedAt: Long = 0L,
    @ColumnInfo(name = "created_at", defaultValue = "0")
    val createdAt: Long = 0L
)

@Entity(
    tableName = "variables",
    foreignKeys = [
        ForeignKey(
            entity = UserScriptEntity::class,
            parentColumns = ["script_id"],
            childColumns = ["script_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(
            name = "idx_variables_script_name",
            value = ["script_id", "name"],
            unique = true
        )
    ]
)
data class ScriptVariableEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "_id")
    val id: Long = 0L,
    @ColumnInfo(name = "script_id")
    val scriptId: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "value")
    val value: String? = null,
    @ColumnInfo(name = "value_file_path")
    val valueFilePath: String? = null
) {
    companion object {
        const val INLINE_VALUE_LIMIT_BYTES = 64 * 1024
    }
}
