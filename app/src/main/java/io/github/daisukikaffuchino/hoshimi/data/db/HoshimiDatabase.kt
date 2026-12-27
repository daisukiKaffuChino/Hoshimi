package io.github.daisukikaffuchino.hoshimi.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.daisukikaffuchino.hoshimi.data.db.dao.AiDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.BookmarkDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.DownloadDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.HistoryDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.PasswordDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.SettingRecordDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.SiteConfDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.TabDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.UserScriptDao
import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiBackendEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiMessageEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiSuggestionEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiThreadEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.BookmarkFolderEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.BookmarkItemEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.DownloadChunkEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.DownloadTaskEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.HistoryEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.PasswordEntryEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.ScriptVariableEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.SettingRecordEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.SiteConfEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.TabEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.UserScriptEntity

@Database(
    entities = [
        BookmarkFolderEntity::class,
        BookmarkItemEntity::class,
        HistoryEntity::class,
        TabEntity::class,
        SiteConfEntity::class,
        SettingRecordEntity::class,
        UserScriptEntity::class,
        ScriptVariableEntity::class,
        DownloadTaskEntity::class,
        DownloadChunkEntity::class,
        PasswordEntryEntity::class,
        AiBackendEntity::class,
        AiThreadEntity::class,
        AiMessageEntity::class,
        AiSuggestionEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class HoshimiDatabase : RoomDatabase() {
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun historyDao(): HistoryDao
    abstract fun tabDao(): TabDao
    abstract fun siteConfDao(): SiteConfDao
    abstract fun settingRecordDao(): SettingRecordDao
    abstract fun userScriptDao(): UserScriptDao
    abstract fun downloadDao(): DownloadDao
    abstract fun passwordDao(): PasswordDao
    abstract fun aiDao(): AiDao

    companion object {
        const val DATABASE_NAME = "hoshimi.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE bookmark_items ADD COLUMN pinned_to_home INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "UPDATE bookmark_items SET pinned_to_home = 1 WHERE folder_id IS NULL"
                )
            }
        }
    }
}
