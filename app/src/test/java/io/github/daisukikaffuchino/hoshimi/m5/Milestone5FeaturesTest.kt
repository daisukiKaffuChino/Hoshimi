package io.github.daisukikaffuchino.hoshimi.m5

import io.github.daisukikaffuchino.hoshimi.ai.AiRepository
import io.github.daisukikaffuchino.hoshimi.ai.AiSseParser
import io.github.daisukikaffuchino.hoshimi.backup.BookmarkHtmlConverter
import io.github.daisukikaffuchino.hoshimi.backup.PasswordCsvConverter
import io.github.daisukikaffuchino.hoshimi.backup.PlainPasswordRecord
import io.github.daisukikaffuchino.hoshimi.data.db.entity.BookmarkFolderEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.BookmarkItemEntity
import io.github.daisukikaffuchino.hoshimi.settings.SettingRow
import io.github.daisukikaffuchino.hoshimi.settings.SettingsSearchLocator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Milestone5FeaturesTest {

    @Test
    fun bookmarkHtmlConverterRoundTripsNestedFoldersAndHtmlEntities() {
        val folders = listOf(
            BookmarkFolderEntity(id = "f1", title = "Dev & Docs", parentFolderId = null, ordering = 0, createdAt = 1_700_000_000_000L),
            BookmarkFolderEntity(id = "f2", title = "Android <SDK>", parentFolderId = "f1", ordering = 1, createdAt = 1_700_000_001_000L)
        )
        val items = listOf(
            BookmarkItemEntity(id = "b1", url = "https://example.com/?a=1&b=2", title = "Example \"Home\"", folderId = null, ordering = 0),
            BookmarkItemEntity(id = "b2", url = "https://developer.android.com", title = "Android Developers", folderId = "f2", ordering = 1)
        )

        val html = BookmarkHtmlConverter.exportToHtml(folders, items)
        assertTrue(html.contains("<!DOCTYPE NETSCAPE-Bookmark-file-1>"))
        assertTrue(html.contains("Dev &amp; Docs"))

        val parsed = BookmarkHtmlConverter.parseFromHtml(html)
        assertEquals(2, parsed.folders.size)
        assertEquals(2, parsed.items.size)
        assertEquals("Dev & Docs", parsed.folders[0].title)
        assertEquals("Android <SDK>", parsed.folders[1].title)
        assertEquals(parsed.folders[0].id, parsed.folders[1].parentFolderId)

        val rootItem = parsed.items.first { it.url == "https://example.com/?a=1&b=2" }
        assertEquals("Example \"Home\"", rootItem.title)
        assertEquals(null, rootItem.folderId)

        val nestedItem = parsed.items.first { it.url == "https://developer.android.com" }
        assertEquals(parsed.folders[1].id, nestedItem.folderId)
    }

    @Test
    fun passwordCsvConverterHandlesCommasQuotesAndMultilineNotes() {
        val records = listOf(
            PlainPasswordRecord(
                name = "Example, Inc.",
                url = "https://example.com/login",
                username = "alice@example.com",
                password = "p@ss,\"word\"",
                note = "line1\nline2"
            ),
            PlainPasswordRecord(
                name = "GitHub",
                url = "https://github.com",
                username = "octocat",
                password = "secret-password",
                note = ""
            )
        )

        val csv = PasswordCsvConverter.exportToCsv(records)
        val parsed = PasswordCsvConverter.parseFromCsv("\uFEFF$csv")
        assertEquals(2, parsed.size)
        assertEquals(records[0], parsed[0])
        assertEquals(records[1], parsed[1])
    }

    @Test
    fun settingsSearchLocatorFindsMultiKeywordRowsAndPositions() {
        val rows = listOf(
            SettingRow.Header("h1", "常规"),
            SettingRow.ActionRow("custom_proxy", "自定义代理", "WebView + OkHttp 同步", {}),
            SettingRow.ActionRow("backup_manage", "本地备份与格式互导", "SAF 全量 .zip 备份、书签 HTML", {}),
            SettingRow.SwitchRow("adblock", "广告拦截", "EasyList 规则拦截", true, {})
        )

        val hits = SettingsSearchLocator.search(rows, "saf zip")
        assertEquals(1, hits.size)
        assertEquals("backup_manage", hits[0].rowId)
        assertEquals(2, hits[0].positionInFullList)

        val filtered = SettingsSearchLocator.filterRowsForQuery(rows, "代理")
        assertEquals(listOf("custom_proxy"), filtered.map { it.id })
        assertEquals(3, SettingsSearchLocator.findPositionById(rows, "adblock"))
    }

    @Test
    fun settingsSearchExcludesThirdPartyOssNoticesWhileKeepingEntryRow() {
        val rows = listOf(
            SettingRow.ActionRow("about_oss_licenses", "开源许可", "", {}),
            SettingRow.ActionRow("custom_proxy", "网络代理", "配置代理", {})
        )
        assertEquals(listOf("about_oss_licenses"), SettingsSearchLocator.search(rows, "开源许可").map { it.rowId })
        assertTrue(SettingsSearchLocator.search(rows, "Apache").isEmpty())
        assertTrue(SettingsSearchLocator.search(rows, "Kotlin").isEmpty())
        assertTrue(SettingsSearchLocator.search(rows, "OkHttp").isEmpty())
    }

    @Test
    fun aiSseParserExtractsReasoningAndContentDeltasAndDoneSignal() {
        val reasoningLine = """data: {"id":"1","choices":[{"delta":{"reasoning_content":"Step 1: analyze\n"}}]}"""
        val contentLine = """data: {"id":"1","choices":[{"delta":{"content":"Hello \"Hoshimi\"!"}}]}"""
        val doneLine = "data: [DONE]"

        val rDelta = AiSseParser.parseLine(reasoningLine)
        assertNotNull(rDelta)
        assertEquals("Step 1: analyze\n", rDelta!!.reasoning)
        assertEquals("", rDelta.content)
        assertFalse(rDelta.isDone)

        val cDelta = AiSseParser.parseLine(contentLine)
        assertNotNull(cDelta)
        assertEquals("Hello \"Hoshimi\"!", cDelta!!.content)
        assertEquals("", cDelta.reasoning)

        val doneDelta = AiSseParser.parseLine(doneLine)
        assertNotNull(doneDelta)
        assertTrue(doneDelta!!.isDone)

        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            AiRepository.normalizeChatEndpoint("https://api.deepseek.com")
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            AiRepository.normalizeChatEndpoint("https://api.openai.com/v1/")
        )
    }

    @Test
    fun aiSseParserHandlesNullContentAndEmbeddedJsonKeys() {
        val nullContentLine = """data: {"id":"1","choices":[{"delta":{"content":null}}]}"""
        assertEquals(null, AiSseParser.parseLine(nullContentLine))

        val nestedKeyLine =
            """data: {"id":"2","choices":[{"delta":{"content":"example \"reasoning\":\"fake\",\"content\":\"nested\""}}]}"""
        val nestedDelta = AiSseParser.parseLine(nestedKeyLine)
        assertNotNull(nestedDelta)
        assertEquals("""example "reasoning":"fake","content":"nested"""", nestedDelta!!.content)
        assertEquals("", nestedDelta.reasoning)
    }
}
