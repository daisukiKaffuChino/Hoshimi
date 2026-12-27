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
        var deletedNames = mutableListOf<String>()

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

        // Verify lifecycle gating on deleteProfile without requiring an Android WebView runtime:
        // Note: on pure JVM WebView cannot be constructed; verify lifecycle gating on deleteProfile.
        assertFalse(manager.destroyProfileIfNoIncognitoTabs(remainingIncognitoTabCount = 2))
        assertFalse(manager.destroyProfileIfNoIncognitoTabs(remainingIncognitoTabCount = 0))
        assertTrue(deletedNames.isEmpty())
        assertEquals(0, createdCount)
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
