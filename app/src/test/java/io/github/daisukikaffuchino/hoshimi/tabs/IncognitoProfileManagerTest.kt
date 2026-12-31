package io.github.daisukikaffuchino.hoshimi.tabs

import android.webkit.WebView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IncognitoProfileManagerTest {

    @Test
    fun deletesIncognitoProfileOnlyWhenLastIncognitoTabCloses() {
        var createdCount = 0
        val deletedNames = mutableListOf<String>()

        val backend = object : IncognitoProfileBackend {
            override fun isMultiProfileSupported(): Boolean = true
            override fun ensureProfileExists(name: String) {
                createdCount++
            }

            override fun bindProfile(webView: WebView, name: String) {}
            override fun deleteProfile(name: String): Boolean {
                deletedNames += name
                return true
            }
        }

        val manager = IncognitoProfileManager(backend)
        assertTrue(manager.isMultiProfileSupported)

        // Inactive profile gating: never invokes deleteProfile until profile was marked active
        assertFalse(manager.destroyProfileIfNoIncognitoTabs(remainingIncognitoTabCount = 2))
        assertFalse(manager.destroyProfileIfNoIncognitoTabs(remainingIncognitoTabCount = 0))
        assertTrue(deletedNames.isEmpty())
        assertEquals(0, createdCount)

        // After restoring frozen incognito tabs, markProfileActive enables cleanup on final close
        manager.markProfileActive()
        assertFalse(manager.destroyProfileIfNoIncognitoTabs(remainingIncognitoTabCount = 1))
        assertTrue(deletedNames.isEmpty())
        assertTrue(manager.destroyProfileIfNoIncognitoTabs(remainingIncognitoTabCount = 0))
        assertEquals(listOf(IncognitoProfileManager.INCOGNITO_PROFILE_NAME), deletedNames)
    }

    @Test
    fun deleteStaleProfileIfNeededRespectsDirtyFlagWithoutTouchingBackend() {
        var backendTouched = false
        var isDirtyFlag = false
        val flagStore = object : IncognitoDirtyFlagStore {
            override fun isDirty(): Boolean = isDirtyFlag
            override fun setDirty(dirty: Boolean) {
                isDirtyFlag = dirty
            }
        }
        val backend = object : IncognitoProfileBackend {
            override fun isMultiProfileSupported(): Boolean {
                backendTouched = true
                return true
            }

            override fun ensureProfileExists(name: String) {
                backendTouched = true
            }

            override fun bindProfile(webView: WebView, name: String) {
                backendTouched = true
            }

            override fun deleteProfile(name: String): Boolean {
                backendTouched = true
                return true
            }
        }

        val manager = IncognitoProfileManager(backend, flagStore)
        // Clean flag: must NOT touch WebView backend at all
        assertFalse(manager.deleteStaleProfileIfNeeded())
        assertFalse(backendTouched)

        // Dirty flag: deletes stale profile and clears dirty flag
        isDirtyFlag = true
        assertTrue(manager.deleteStaleProfileIfNeeded())
        assertTrue(backendTouched)
        assertFalse(isDirtyFlag)
    }

    @Test
    fun degradesGracefullyWhenMultiProfileUnsupported() {
        var backendTouched = false
        val backend = object : IncognitoProfileBackend {
            override fun isMultiProfileSupported(): Boolean = false
            override fun ensureProfileExists(name: String) {
                backendTouched = true
            }

            override fun bindProfile(webView: WebView, name: String) {
                backendTouched = true
            }

            override fun deleteProfile(name: String): Boolean {
                backendTouched = true
                return false
            }
        }

        val manager = IncognitoProfileManager(backend)
        assertFalse(manager.isMultiProfileSupported)
        assertFalse(manager.destroyProfileIfNoIncognitoTabs(0))
        assertFalse(backendTouched)
    }
}
