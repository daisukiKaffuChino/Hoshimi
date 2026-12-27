package io.github.daisukikaffuchino.hoshimi.data.db

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiBackendEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiMessageEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiSuggestionEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiThreadEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.BookmarkFolderEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.BookmarkItemEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.DownloadChunkEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.DownloadTaskEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.PasswordEntryEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.SettingRecordEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.SiteConfEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.TabEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.UserScriptEntity
import io.github.daisukikaffuchino.hoshimi.data.model.SiteConfig
import io.github.daisukikaffuchino.hoshimi.security.AndroidKeyStoreKeyProvider
import io.github.daisukikaffuchino.hoshimi.security.FieldCrypto
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HoshimiDatabaseInstrumentedTest {

    private lateinit var db: HoshimiDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, HoshimiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun bookmarkTreeHistoryScriptsDownloadsAndAiCascadeOnDevice() = runTest {
        db.bookmarkDao().upsertFolder(BookmarkFolderEntity(id = "f-root", title = "Root"))
        db.bookmarkDao().upsertFolder(BookmarkFolderEntity(id = "f-sub", title = "Sub", parentFolderId = "f-root"))
        db.bookmarkDao().upsertItem(BookmarkItemEntity(id = "b-1", url = "https://example.com", title = "Ex", folderId = "f-sub"))
        db.bookmarkDao().deleteFolder("f-root")
        assertEquals(0, db.bookmarkDao().countFolders())
        assertEquals(0, db.bookmarkDao().countItems())

        db.historyDao().upsertVisit("https://example.com", "v1", 100L)
        db.historyDao().upsertVisit("https://example.com", "v2", 200L)
        assertEquals(1, db.historyDao().count())
        assertEquals("v2", db.historyDao().getByUrl("https://example.com")?.title)

        val script = UserScriptEntity(
            scriptId = "s-1",
            name = "Test",
            contentPath = "files/scripts/s-1.user.js"
        )
        db.userScriptDao().insertScript(script)
        try {
            db.userScriptDao().insertScript(script)
            fail("Duplicate script_id must fail")
        } catch (_: SQLiteConstraintException) {
            // expected
        }
        db.userScriptDao().upsertVariable("s-1", "k", "v1", null)
        db.userScriptDao().upsertVariable("s-1", "k", "v2", null)
        assertEquals("v2", db.userScriptDao().getVariable("s-1", "k")?.value)
        db.userScriptDao().deleteScriptById("s-1")
        assertTrue(db.userScriptDao().getVariablesForScript("s-1").isEmpty())

        val taskId = db.downloadDao().insertTask(
            DownloadTaskEntity(name = "f.bin", url = "https://example.com/f.bin", totalSize = 100L)
        )
        db.downloadDao().insertChunks(listOf(DownloadChunkEntity(taskId = taskId, start = 0L, length = 100L)))
        db.downloadDao().deleteTask(taskId)
        assertTrue(db.downloadDao().getChunksForTask(taskId).isEmpty())

        val conf = SiteConfig(javascript = true, adBlock = false, textSize = 110)
        db.siteConfDao().upsert(SiteConfEntity("example.com", conf.toJson()))
        assertEquals(conf, SiteConfig.fromJson(db.siteConfDao().getByDomain("example.com")!!.data))

        val crypto = FieldCrypto(AndroidKeyStoreKeyProvider("hoshimi_test_key"))
        val encrypted = crypto.encrypt("device-keystore-secret")
        db.passwordDao().upsert(
            PasswordEntryEntity(id = "p-1", url = "https://example.com", username = "u", passwordEnc = encrypted)
        )
        assertEquals("device-keystore-secret", crypto.decrypt(db.passwordDao().getByUrl("https://example.com").single().passwordEnc))

        db.tabDao().upsert(TabEntity(id = "t-1", url = "https://example.com"))
        db.settingRecordDao().upsert(SettingRecordEntity(title = "SE", content = "https://example.com/?q=%s"))
        db.aiDao().upsertBackend(AiBackendEntity(id = "b-1", name = "AI", url = "https://api.example.com", tokenEnc = encrypted))
        db.aiDao().upsertThread(AiThreadEntity(id = "th-1", name = "Chat"))
        db.aiDao().upsertMessage(AiMessageEntity(id = "m-1", threadId = "th-1", content = "Hi", role = "user"))
        db.aiDao().upsertSuggestion(AiSuggestionEntity(id = "sg-1", name = "Sum"))
        assertEquals(1, db.aiDao().observeMessages("th-1").first().size)
        db.aiDao().deleteThread("th-1")
        assertTrue(db.aiDao().getMessages("th-1").isEmpty())
    }
}
