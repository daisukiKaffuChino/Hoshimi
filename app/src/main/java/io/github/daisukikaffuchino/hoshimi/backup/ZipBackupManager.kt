package io.github.daisukikaffuchino.hoshimi.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.daisukikaffuchino.hoshimi.BuildConfig
import io.github.daisukikaffuchino.hoshimi.adblock.AdBlockManager
import io.github.daisukikaffuchino.hoshimi.data.db.HoshimiDatabase
import io.github.daisukikaffuchino.hoshimi.data.db.dao.BookmarkDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.SettingRecordDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.SiteConfDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.UserScriptDao
import io.github.daisukikaffuchino.hoshimi.data.db.entity.BookmarkFolderEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.BookmarkItemEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.SiteConfEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.UserScriptEntity
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import io.github.daisukikaffuchino.hoshimi.userscript.UserScriptManager
import io.github.daisukikaffuchino.hoshimi.userscript.UserScriptStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

data class RestoreResult(
    val bookmarksRestored: Int = 0,
    val foldersRestored: Int = 0,
    val siteConfsRestored: Int = 0,
    val scriptsRestored: Int = 0,
    val customAdRulesRestored: Int = 0,
    val prefsRestored: Boolean = false,
    val skipped: Int = 0,
    val conflicts: Int = 0
)

/**
 * Pure local SAF `.zip` full backup and transactional restore manager.
 * Backs up:
 * - Bookmark folders & items tree (`bookmarks.json`)
 * - Per-site `conf` overrides (`site_conf.json`)
 * - DataStore global preferences (`preferences.json`)
 * - UserScripts metadata + script source files + variables (`scripts/`)
 * - Custom / marked ad-block rules (`adblock_custom_rules.json`)
 */
@Singleton
class ZipBackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: HoshimiDatabase,
    private val bookmarkDao: BookmarkDao,
    private val siteConfDao: SiteConfDao,
    private val settingRecordDao: SettingRecordDao,
    private val userScriptDao: UserScriptDao,
    private val userScriptStorage: UserScriptStorage,
    private val userScriptManager: UserScriptManager,
    private val adBlockManager: AdBlockManager,
    private val preferences: BrowserPreferences
) {
    suspend fun exportToUri(targetUri: Uri): Boolean = withContext(Dispatchers.IO) {
        context.contentResolver.openOutputStream(targetUri, "w")?.use { os ->
            exportToStream(os)
            true
        } ?: false
    }

    suspend fun exportToStream(outputStream: OutputStream) = withContext(Dispatchers.IO) {
        val folders = bookmarkDao.getAllFolders()
        val items = bookmarkDao.getAllItems()
        val siteConfs = siteConfDao.getAll()
        val prefs = preferences.settingsFlow.first()
        val customRules = settingRecordDao.getByType(AdBlockManager.TYPE_ADBLOCK_CUSTOM_RULE)
        val scripts = userScriptDao.getAllScripts()

        ZipOutputStream(outputStream).use { zip ->
            writeZipText(
                zip,
                ENTRY_MANIFEST,
                JSONObject().apply {
                    put("format", FORMAT_ID)
                    put("appVersion", BuildConfig.VERSION_NAME)
                    put("createdAt", System.currentTimeMillis())
                }.toString(2)
            )

            // 1. Bookmarks tree
            val bookmarksJson = JSONObject().apply {
                put("folders", JSONArray().apply {
                    folders.forEach { f ->
                        put(JSONObject().apply {
                            put("id", f.id)
                            put("title", f.title)
                            put("parentFolderId", f.parentFolderId ?: JSONObject.NULL)
                            put("ordering", f.ordering)
                            put("createdAt", f.createdAt)
                            put("lastUpdatedAt", f.lastUpdatedAt)
                        })
                    }
                })
                put("items", JSONArray().apply {
                    items.forEach { it ->
                        put(JSONObject().apply {
                            put("id", it.id)
                            put("url", it.url)
                            put("title", it.title)
                            put("folderId", it.folderId ?: JSONObject.NULL)
                            put("ordering", it.ordering)
                            put("createdAt", it.createdAt)
                            put("lastUpdatedAt", it.lastUpdatedAt)
                            put("pinnedToHome", it.pinnedToHome)
                        })
                    }
                })
            }
            writeZipText(zip, ENTRY_BOOKMARKS, bookmarksJson.toString(2))

            // 2. Site configs
            val confArr = JSONArray()
            siteConfs.forEach { c ->
                confArr.put(JSONObject().apply {
                    put("domain", c.domain)
                    put("data", c.data)
                })
            }
            writeZipText(zip, ENTRY_SITE_CONF, confArr.toString(2))

            // 3. Global DataStore preferences
            val prefsJson = JSONObject().apply {
                put("adBlockEnabled", prefs.adBlockEnabled)
                put("javascriptEnabled", prefs.javascriptEnabled)
                put("acceptCookies", prefs.acceptCookies)
                put("loadImages", prefs.loadImages)
                put("desktopMode", prefs.desktopMode)
                put("textZoomPercent", prefs.textZoomPercent)
                put("defaultSearchEngineUrl", prefs.defaultSearchEngineUrl)
                put("customProxySpec", prefs.customProxySpec)
                put("readAloudSpeed", prefs.readAloudSpeed.toDouble())
                put("fabAction", prefs.fabAction)
            }
            writeZipText(zip, ENTRY_PREFERENCES, prefsJson.toString(2))

            // 4. Custom & marked ad-block rules
            val rulesArr = JSONArray()
            customRules.forEach { r ->
                rulesArr.put(JSONObject().apply {
                    put("title", r.title)
                    put("content", r.content)
                    put("note", r.note ?: JSONObject.NULL)
                })
            }
            writeZipText(zip, ENTRY_ADBLOCK_RULES, rulesArr.toString(2))

            // 5. UserScripts + source files + variables
            val scriptsArr = JSONArray()
            for (script in scripts) {
                val safeId = sanitizeScriptId(script.scriptId)
                val sourceEntry = "scripts/$safeId.user.js"
                val varsEntry = "scripts/vars_$safeId.json"
                val sourceCode = userScriptStorage.readScriptSource(script.contentPath)
                writeZipText(zip, sourceEntry, sourceCode)

                val vars = userScriptDao.getVariablesForScript(script.scriptId)
                val varsObj = JSONObject()
                for (v in vars) {
                    val value = userScriptStorage.readVariableValue(v)
                    if (value != null) varsObj.put(v.name, value)
                }
                writeZipText(zip, varsEntry, varsObj.toString())

                scriptsArr.put(JSONObject().apply {
                    put("scriptId", script.scriptId)
                    put("name", script.name)
                    put("version", script.version ?: JSONObject.NULL)
                    put("runAt", script.runAt)
                    put("grant", script.grant)
                    put("matches", script.matches ?: JSONObject.NULL)
                    put("excludeMatches", script.excludeMatches ?: JSONObject.NULL)
                    put("includes", script.includes ?: JSONObject.NULL)
                    put("excludes", script.excludes ?: JSONObject.NULL)
                    put("requires", script.requires ?: JSONObject.NULL)
                    put("resources", script.resources ?: JSONObject.NULL)
                    put("enabled", script.enabled)
                    put("flags", script.flags)
                    put("downloadUrl", script.downloadUrl ?: JSONObject.NULL)
                    put("sourceEntry", sourceEntry)
                    put("varsEntry", varsEntry)
                })
            }
            writeZipText(zip, ENTRY_SCRIPTS_INDEX, scriptsArr.toString(2))
        }
    }

    suspend fun restoreFromUri(sourceUri: Uri): RestoreResult = withContext(Dispatchers.IO) {
        context.contentResolver.openInputStream(sourceUri)?.use { input ->
            restoreFromStream(input)
        } ?: RestoreResult()
    }

    suspend fun restoreFromStream(inputStream: InputStream): RestoreResult = withContext(Dispatchers.IO) {
        val entries = LinkedHashMap<String, String>()
        var totalBytes = 0L
        var entryCount = 0
        val buf = ByteArray(16 * 1024)
        ZipInputStream(inputStream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entryCount++
                if (entryCount > MAX_ZIP_ENTRIES) {
                    throw java.io.IOException("Backup archive exceeds max entry count ($MAX_ZIP_ENTRIES)")
                }
                val name = entry.name
                if (!entry.isDirectory && !name.contains("..") && !name.startsWith("/")) {
                    val out = ByteArrayOutputStream()
                    var entryBytes = 0L
                    while (true) {
                        val read = zis.read(buf)
                        if (read <= 0) break
                        entryBytes += read
                        totalBytes += read
                        if (entryBytes > MAX_ZIP_ENTRY_BYTES || totalBytes > MAX_ZIP_TOTAL_BYTES) {
                            throw java.io.IOException("Backup archive exceeds uncompressed size limit")
                        }
                        out.write(buf, 0, read)
                    }
                    entries[name] = out.toString(Charsets.UTF_8.name())
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val manifestRaw = entries[ENTRY_MANIFEST]
        if (manifestRaw == null || !manifestRaw.contains(FORMAT_ID)) {
            return@withContext RestoreResult(skipped = entries.size)
        }

        var foldersRestored = 0
        var bookmarksRestored = 0
        var siteConfsRestored = 0
        var scriptsRestored = 0
        var customAdRulesRestored = 0
        var prefsRestored = false
        var skipped = 0
        var conflicts = 0

        database.withTransaction {
            // 1. Restore bookmarks tree (parents before children using topological order)
            entries[ENTRY_BOOKMARKS]?.let { raw ->
                val obj = JSONObject(raw)
                val foldersArr = obj.optJSONArray("folders") ?: JSONArray()
                val folderList = ArrayList<BookmarkFolderEntity>(foldersArr.length())
                for (i in 0 until foldersArr.length()) {
                    val f = foldersArr.optJSONObject(i) ?: continue
                    folderList += BookmarkFolderEntity(
                        id = f.optString("id"),
                        title = f.optString("title", f.optString("name")),
                        parentFolderId = f.optString("parentFolderId").takeIf { !f.isNull("parentFolderId") && it.isNotBlank() },
                        ordering = f.optInt("ordering", i),
                        createdAt = f.optLong("createdAt", System.currentTimeMillis()),
                        lastUpdatedAt = f.optLong("lastUpdatedAt", System.currentTimeMillis())
                    )
                }
                val insertedIds = HashSet<String>()
                var remaining = folderList.toList()
                var guard = 0
                while (remaining.isNotEmpty() && guard < 16) {
                    val nextRound = ArrayList<BookmarkFolderEntity>()
                    for (folder in remaining) {
                        val pid = folder.parentFolderId
                        if (pid == null || pid in insertedIds || folderList.none { it.id == pid }) {
                            bookmarkDao.upsertFolder(folder.copy(parentFolderId = if (pid in insertedIds) pid else null))
                            insertedIds += folder.id
                            foldersRestored++
                        } else {
                            nextRound += folder
                        }
                    }
                    remaining = nextRound
                    guard++
                }

                val itemsArr = obj.optJSONArray("items") ?: JSONArray()
                for (i in 0 until itemsArr.length()) {
                    val item = itemsArr.optJSONObject(i) ?: continue
                    val url = item.optString("url").trim()
                    if (url.isEmpty()) {
                        skipped++
                        continue
                    }
                    val existing = bookmarkDao.findByUrl(url)
                    if (existing != null && existing.id != item.optString("id")) {
                        conflicts++
                    }
                    val rawFolderId = item.optString("folderId").takeIf { !item.isNull("folderId") && it.isNotBlank() }
                    bookmarkDao.upsertItem(
                        BookmarkItemEntity(
                            id = item.optString("id"),
                            url = url,
                            title = item.optString("title", url),
                            folderId = rawFolderId?.takeIf { it in insertedIds },
                            ordering = item.optInt("ordering", i),
                            createdAt = item.optLong("createdAt", System.currentTimeMillis()),
                            lastUpdatedAt = item.optLong("lastUpdatedAt", System.currentTimeMillis()),
                            pinnedToHome = if (item.has("pinnedToHome")) {
                                item.optBoolean("pinnedToHome", false)
                            } else {
                                rawFolderId == null
                            }
                        )
                    )
                    bookmarksRestored++
                }
            }

            // 2. Restore site configs
            entries[ENTRY_SITE_CONF]?.let { raw ->
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val c = arr.optJSONObject(i) ?: continue
                    val domain = c.optString("domain").trim().lowercase()
                    val dataJson = c.optString("data").ifEmpty { c.optString("configJson") }
                    if (domain.isNotEmpty() && dataJson.isNotEmpty()) {
                        siteConfDao.upsert(SiteConfEntity(domain = domain, data = dataJson))
                        siteConfsRestored++
                    }
                }
            }

            // 3. Restore UserScripts + source files + variables
            entries[ENTRY_SCRIPTS_INDEX]?.let { raw ->
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val s = arr.optJSONObject(i) ?: continue
                    val scriptId = s.optString("scriptId").trim()
                    val sourceEntry = s.optString("sourceEntry")
                    val sourceCode = entries[sourceEntry].orEmpty()
                    if (scriptId.isEmpty() || sourceCode.isEmpty()) {
                        skipped++
                        continue
                    }
                    val contentPath = userScriptStorage.writeScriptSource(scriptId, sourceCode)
                    val existing = userScriptDao.getScriptById(scriptId)
                    if (existing != null) conflicts++
                    val now = System.currentTimeMillis()
                    userScriptDao.upsertScript(
                        UserScriptEntity(
                            id = existing?.id ?: 0L,
                            scriptId = scriptId,
                            name = s.optString("name", scriptId),
                            version = s.optString("version").takeIf { !s.isNull("version") && it.isNotBlank() },
                            contentPath = contentPath,
                            matches = s.optString("matches").takeIf { !s.isNull("matches") && it.isNotBlank() },
                            excludeMatches = s.optString("excludeMatches").takeIf { !s.isNull("excludeMatches") && it.isNotBlank() },
                            includes = s.optString("includes").takeIf { !s.isNull("includes") && it.isNotBlank() },
                            excludes = s.optString("excludes").takeIf { !s.isNull("excludes") && it.isNotBlank() },
                            runAt = s.optInt("runAt", 0),
                            requires = s.optString("requires").takeIf { !s.isNull("requires") && it.isNotBlank() },
                            resources = s.optString("resources").takeIf { !s.isNull("resources") && it.isNotBlank() },
                            enabled = s.optBoolean("enabled", true),
                            flags = s.optInt("flags", 0),
                            grant = s.optLong("grant", 0L),
                            downloadUrl = s.optString("downloadUrl").takeIf { !s.isNull("downloadUrl") && it.isNotBlank() },
                            lastUpdatedAt = now,
                            createdAt = existing?.createdAt ?: now
                        )
                    )
                    val varsEntry = s.optString("varsEntry")
                    entries[varsEntry]?.let { varsRaw ->
                        val varsObj = JSONObject(varsRaw)
                        val keys = varsObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val v = varsObj.optString(k, "")
                            val (inlineVal, filePath) = userScriptStorage.prepareVariableForDb(scriptId, k, v)
                            userScriptDao.upsertVariable(scriptId, k, inlineVal, filePath)
                        }
                    }
                    scriptsRestored++
                }
            }
        }

        // 4. Restore DataStore preferences
        entries[ENTRY_PREFERENCES]?.let { raw ->
            val p = JSONObject(raw)
            preferences.setAdBlockEnabled(p.optBoolean("adBlockEnabled", true))
            preferences.setJavascriptEnabled(p.optBoolean("javascriptEnabled", true))
            preferences.setAcceptCookies(p.optBoolean("acceptCookies", true))
            preferences.setLoadImages(p.optBoolean("loadImages", true))
            preferences.setDesktopMode(p.optBoolean("desktopMode", false))
            preferences.setTextZoomPercent(p.optInt("textZoomPercent", 100))
            p.optString("defaultSearchEngineUrl").takeIf { it.isNotBlank() }?.let {
                preferences.setDefaultSearchEngineUrl(it)
            }
            preferences.setCustomProxySpec(p.optString("customProxySpec", ""))
            preferences.setReadAloudSpeed(p.optDouble("readAloudSpeed", 1.0).toFloat())
            preferences.setFabAction(p.optString("fabAction", "none"))
            prefsRestored = true
        }

        // 5. Restore custom ad-block rules
        entries[ENTRY_ADBLOCK_RULES]?.let { raw ->
            val arr = JSONArray(raw)
            val existingRules = settingRecordDao.getByType(AdBlockManager.TYPE_ADBLOCK_CUSTOM_RULE)
                .mapTo(HashSet()) { it.content.trim() }
            for (i in 0 until arr.length()) {
                val r = arr.optJSONObject(i) ?: continue
                val ruleText = r.optString("content").ifEmpty { r.optString("value") }.trim()
                if (ruleText.isEmpty()) continue
                if (ruleText in existingRules) {
                    conflicts++
                } else {
                    adBlockManager.addCustomRule(ruleText, label = r.optString("title", r.optString("name", "")))
                    existingRules += ruleText
                    customAdRulesRestored++
                }
            }
        }

        if (scriptsRestored > 0) userScriptManager.reloadAllEnabled()
        if (customAdRulesRestored > 0) adBlockManager.reloadRules()

        RestoreResult(
            bookmarksRestored = bookmarksRestored,
            foldersRestored = foldersRestored,
            siteConfsRestored = siteConfsRestored,
            scriptsRestored = scriptsRestored,
            customAdRulesRestored = customAdRulesRestored,
            prefsRestored = prefsRestored,
            skipped = skipped,
            conflicts = conflicts
        )
    }

    private fun writeZipText(zip: ZipOutputStream, entryName: String, content: String) {
        zip.putNextEntry(ZipEntry(entryName))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun sanitizeScriptId(id: String): String =
        id.replace(Regex("[^a-zA-Z0-9_-]"), "_")

    companion object {
        const val FORMAT_ID = "hoshimi-backup-v1"
        private const val MAX_ZIP_ENTRIES = 5_000
        private const val MAX_ZIP_ENTRY_BYTES = 16L * 1024 * 1024
        private const val MAX_ZIP_TOTAL_BYTES = 64L * 1024 * 1024
        private const val ENTRY_MANIFEST = "manifest.json"
        private const val ENTRY_BOOKMARKS = "bookmarks.json"
        private const val ENTRY_SITE_CONF = "site_conf.json"
        private const val ENTRY_PREFERENCES = "preferences.json"
        private const val ENTRY_ADBLOCK_RULES = "adblock_custom_rules.json"
        private const val ENTRY_SCRIPTS_INDEX = "scripts/index.json"
    }
}
