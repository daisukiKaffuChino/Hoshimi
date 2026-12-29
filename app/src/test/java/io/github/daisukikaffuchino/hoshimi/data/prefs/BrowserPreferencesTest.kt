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
        assertFalse(defaults.onboardingCompleted)

        prefs.setAdBlockEnabled(false)
        prefs.setTextZoomPercent(300) // Should clamp to 250
        prefs.setDefaultSearchEngineUrl("https://duckduckgo.com/?q=%s")
        prefs.setCleanExitMarker(false)
        prefs.setStartupRestoreMode(BrowserSettingsSnapshot.RESTORE_ALWAYS)
        prefs.setSearchSuggestionsMask(BrowserSettingsSnapshot.SUGGEST_BOOKMARKS or BrowserSettingsSnapshot.SUGGEST_HISTORY)
        prefs.setUserScriptsEnabled(false)
        prefs.setOnboardingCompleted(true)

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
        assertTrue(updated.onboardingCompleted)
    }
}
