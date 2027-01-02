package io.github.daisukikaffuchino.hoshimi.data.prefs

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BrowserPreferencesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun readsDefaultsAndPersistsUpdates() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { tempFolder.newFile("hoshimi_test.preferences_pb") }
        )
        val prefs = BrowserPreferences(dataStore)

        val defaults = prefs.settingsFlow.first()
        assertTrue(defaults.adBlockEnabled)
        assertEquals(100, defaults.textZoomPercent)
        assertTrue(defaults.cleanExitMarker)
        assertEquals(BrowserSettingsSnapshot.RESTORE_ASK, defaults.startupRestoreMode)
        assertEquals(BrowserSettingsSnapshot.SUGGEST_ALL, defaults.searchSuggestionsMask)
        assertFalse(defaults.showUndoCloseTabToast)
        assertTrue(defaults.userScriptsEnabled)
        assertTrue(defaults.doNotTrack)
        assertFalse(defaults.ignoreSslErrors)

        prefs.setAdBlockEnabled(false)
        prefs.setTextZoomPercent(300) // Should clamp to 250
        prefs.setDefaultSearchEngineUrl("https://duckduckgo.com/?q=%s")
        prefs.setCleanExitMarker(false)
        prefs.setStartupRestoreMode(BrowserSettingsSnapshot.RESTORE_ALWAYS)
        prefs.setSearchSuggestionsMask(BrowserSettingsSnapshot.SUGGEST_BOOKMARKS or BrowserSettingsSnapshot.SUGGEST_HISTORY)
        prefs.setUserScriptsEnabled(false)

        val updated = prefs.settingsFlow.first()
        assertFalse(updated.adBlockEnabled)
        assertEquals(250, updated.textZoomPercent)
        assertEquals("https://duckduckgo.com/?q=%s", updated.defaultSearchEngineUrl)
        assertFalse(updated.cleanExitMarker)
        assertEquals(BrowserSettingsSnapshot.RESTORE_ALWAYS, updated.startupRestoreMode)
        assertEquals(
            BrowserSettingsSnapshot.SUGGEST_BOOKMARKS or BrowserSettingsSnapshot.SUGGEST_HISTORY,
            updated.searchSuggestionsMask
        )
        assertFalse(updated.userScriptsEnabled)
    }

    @Test
    fun exportAndRestoreBackupJsonRoundTripsFullSettingsAndExcludesTransientKeys() = runTest {
        val sourceStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { tempFolder.newFile("source.preferences_pb") }
        )
        val sourcePrefs = BrowserPreferences(sourceStore)
        sourcePrefs.setThemeColorId("ruri")
        sourcePrefs.setNightMode(BrowserSettingsSnapshot.NIGHT_DARK)
        sourcePrefs.setUserAgentMode(BrowserSettingsSnapshot.UA_CUSTOM)
        sourcePrefs.setCustomUserAgent("Mozilla/5.0 HoshimiCustom")
        sourcePrefs.setDisableCustomTabs(true)
        sourcePrefs.setForceZoom(true)
        sourcePrefs.setGlobalPrivacyControl(true)
        sourcePrefs.setReadModeCustomCss("body { max-width: 42em; }")
        sourcePrefs.setReadModeLineHeight(2.1f)
        sourcePrefs.setTranslateProvider(BrowserSettingsSnapshot.TRANSLATE_PROVIDER_CAIYUN)
        sourcePrefs.setCaiyunTranslateToken("tok-abc")
        sourcePrefs.addNeverSavePasswordDomain("Example.com")
        sourcePrefs.addNeverSavePasswordDomain("bank.test")
        // Transient device-local keys that must NOT carry over into backup JSON:
        sourcePrefs.setCleanExitMarker(false)
        sourcePrefs.setDownloadTreeUri("content://com.android.externalstorage.documents/tree/primary%3ADownload")

        val exportedJson = sourcePrefs.exportBackupJson()
        assertFalse(exportedJson.has("clean_exit_marker"))
        assertFalse(exportedJson.has("download_tree_uri"))
        assertTrue(exportedJson.has("theme_color_id"))

        val targetStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { tempFolder.newFile("target.preferences_pb") }
        )
        val targetPrefs = BrowserPreferences(targetStore)
        val restored = targetPrefs.restoreBackupJson(exportedJson)

        assertEquals("ruri", restored.themeColorId)
        assertEquals(BrowserSettingsSnapshot.NIGHT_DARK, restored.nightMode)
        assertEquals(BrowserSettingsSnapshot.UA_CUSTOM, restored.userAgentMode)
        assertEquals("Mozilla/5.0 HoshimiCustom", restored.customUserAgent)
        assertTrue(restored.disableCustomTabs)
        assertTrue(restored.forceZoom)
        assertTrue(restored.globalPrivacyControl)
        assertEquals("body { max-width: 42em; }", restored.readModeCustomCss)
        assertEquals(2.1f, restored.readModeLineHeight, 0.001f)
        assertEquals(BrowserSettingsSnapshot.TRANSLATE_PROVIDER_CAIYUN, restored.translateProvider)
        assertEquals("tok-abc", restored.caiyunTranslateToken)
        assertEquals(setOf("example.com", "bank.test"), restored.neverSavePasswordDomains)
        // Target retains clean default for excluded transient markers:
        assertTrue(restored.cleanExitMarker)
        assertEquals("", restored.downloadTreeUri)
    }
}
