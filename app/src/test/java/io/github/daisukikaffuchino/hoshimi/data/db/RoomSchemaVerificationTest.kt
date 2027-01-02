package io.github.daisukikaffuchino.hoshimi.data.db

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM verification of the Room KSP exported schema (`schemas/.../1.json`).
 * Requires zero Android runtime downloads while checking every table, unique constraint,
 * foreign-key CASCADE, index, and large-field / encrypted column mandated by Spec 01.
 */
class RoomSchemaVerificationTest {

    private fun readSchemaJson(): String {
        val candidates = listOf(
            File("schemas/io.github.daisukikaffuchino.hoshimi.data.db.HoshimiDatabase/1.json"),
            File("app/schemas/io.github.daisukikaffuchino.hoshimi.data.db.HoshimiDatabase/1.json")
        )
        val schemaFile = candidates.firstOrNull { it.isFile }
            ?: error("Room schema 1.json not found in ${candidates.map { it.absolutePath }}")
        return schemaFile.readText(Charsets.UTF_8)
    }

    @Test
    fun exportsExactFifteenCleanTablesWithNoLegacyTables() {
        val json = readSchemaJson()
        val tableNames = Regex(""""tableName"\s*:\s*"([^"]+)"""")
            .findAll(json)
            .map { it.groupValues[1] }
            .toSet()

        val expectedTables = setOf(
            "bookmark_folders",
            "bookmark_items",
            "history",
            "tabs",
            "conf",
            "settings",
            "scripts",
            "variables",
            "tasks",
            "chunks",
            "pass",
            "backends",
            "threads",
            "messages",
            "suggestions"
        )
        assertEquals(expectedTables, tableNames)
        assertFalse("Legacy bookmarks table must not exist", "bookmarks" in tableNames)
        assertFalse("Legacy addons table must not exist", "addons" in tableNames)
    }

    @Test
    fun schemaContainsRequiredUniqueConstraintsIndexesAndCascadeForeignKeys() {
        val json = readSchemaJson()

        // Required indexes & unique constraints from Spec 01
        val expectedIndexes = listOf(
            "idx_bookmark_folders_parent",
            "idx_bookmark_items_folder",
            "idx_bookmark_items_url",
            "idx_history_url",
            "idx_history_updated",
            "idx_settings_type",
            "idx_scripts_script_id",
            "idx_variables_script_name",
            "idx_chunks_task",
            "idx_pass_url",
            "idx_messages_thread"
        )
        expectedIndexes.forEach { indexName ->
            assertTrue("Missing expected index $indexName", json.contains("\"$indexName\""))
        }

        // Required UNIQUE constraints
        assertTrue(json.contains("CREATE UNIQUE INDEX IF NOT EXISTS `idx_history_url` ON `\${TABLE_NAME}` (`url`)"))
        assertTrue(json.contains("CREATE UNIQUE INDEX IF NOT EXISTS `idx_scripts_script_id` ON `\${TABLE_NAME}` (`script_id`)"))
        assertTrue(json.contains("CREATE UNIQUE INDEX IF NOT EXISTS `idx_variables_script_name` ON `\${TABLE_NAME}` (`script_id`, `name`)"))

        // Required ON DELETE CASCADE foreign keys (5 total)
        val cascadeCount = Regex(""""onDelete"\s*:\s*"CASCADE"""").findAll(json).count()
        assertEquals("Expected 5 CASCADE foreign keys", 5, cascadeCount)

        // Required large-field path columns & encrypted columns
        val requiredColumns = listOf(
            "state_file_path",
            "content_path",
            "value_file_path",
            "temp_path",
            "file_uri",
            "password_enc",
            "token_enc",
            "pinned_to_home"
        )
        requiredColumns.forEach { col ->
            assertTrue("Missing required column $col", json.contains("\"columnName\": \"$col\""))
        }
    }
}
