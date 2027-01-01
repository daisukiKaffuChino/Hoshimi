package io.github.daisukikaffuchino.hoshimi.userscript

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptVersionAndHeaderTest {

    @Test
    fun parse_separatesUpdateUrlAndDownloadUrlWithFallbacks() {
        val srcBoth = """
            // ==UserScript==
            // @name         Test Script
            // @namespace    https://example.com
            // @version      1.2.0
            // @match        *://*/*
            // @updateURL    https://example.com/test.meta.js
            // @downloadURL  https://example.com/test.user.js
            // ==/UserScript==
            console.log('hi');
        """.trimIndent()
        val parsed = UserScriptHeaderParser.parse(srcBoth)
        assertNotNull(parsed)
        assertEquals("https://example.com/test.meta.js", parsed!!.updateUrl)
        assertEquals("https://example.com/test.user.js", parsed.downloadUrl)

        val srcUpdateOnly = """
            // ==UserScript==
            // @name         Test Script
            // @version      1.2.0
            // @match        *://*/*
            // @updateURL    https://example.com/only-update.user.js
            // ==/UserScript==
        """.trimIndent()
        val parsed2 = UserScriptHeaderParser.parse(srcUpdateOnly)
        assertNotNull(parsed2)
        assertEquals("https://example.com/only-update.user.js", parsed2!!.updateUrl)
        assertEquals("https://example.com/only-update.user.js", parsed2.downloadUrl)
    }

    @Test
    fun versionComparator_handlesNumericSegmentsAndPreReleases() {
        assertTrue(ScriptVersionComparator.isNewer("1.10.0", "1.2.0"))
        assertTrue(ScriptVersionComparator.isNewer("2.0", "1.9.9"))
        assertTrue(ScriptVersionComparator.isNewer("v1.0.1", "1.0.0"))
        assertTrue(ScriptVersionComparator.isNewer("1.0.1", "1.0.1-beta.1"))
        assertFalse(ScriptVersionComparator.isNewer("1.0.0", "1.0"))
        assertFalse(ScriptVersionComparator.isNewer("1.2.0", "1.10.0"))
        assertFalse(ScriptVersionComparator.isNewer("1.0.0-alpha", "1.0.0"))
        assertEquals(0, ScriptVersionComparator.compare("v2.3.0", "2.3"))
    }
}
