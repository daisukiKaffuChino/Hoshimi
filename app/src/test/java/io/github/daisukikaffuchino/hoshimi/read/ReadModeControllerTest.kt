package io.github.daisukikaffuchino.hoshimi.read

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadModeControllerTest {

    @Test
    fun parsesJsonAndBooleanExtractionResults() {
        val json = "\"{\\\"active\\\":true,\\\"nextUrl\\\":\\\"https://example.com/ch2\\\"}\""
        assertEquals(
            ReadModeController.ExtractionResult(active = true, nextUrl = "https://example.com/ch2"),
            ReadModeController.parseExtractionResult(json)
        )
        assertEquals(
            ReadModeController.ExtractionResult(active = true, nextUrl = ""),
            ReadModeController.parseExtractionResult("true")
        )
        assertEquals(
            ReadModeController.ExtractionResult(active = false, nextUrl = ""),
            ReadModeController.parseExtractionResult("false")
        )
        assertEquals(
            ReadModeController.ExtractionResult(active = false, nextUrl = ""),
            ReadModeController.parseExtractionResult("null")
        )
    }

    @Test
    fun matchesNextChapterUrlsIgnoringFragmentAndTrailingSlash() {
        assertTrue(
            ReadModeController.urlsMatchForContinuation(
                "https://Example.com/book/ch2/#top",
                "https://example.com/book/ch2"
            )
        )
        assertFalse(
            ReadModeController.urlsMatchForContinuation(
                "https://example.com/book/ch2",
                "https://example.com/book/ch3"
            )
        )
        assertFalse(
            ReadModeController.urlsMatchForContinuation(
                "javascript:alert(1)",
                "javascript:alert(1)"
            )
        )
    }

    @Test
    fun buildsConfigPreludeWithClampingAndEscaping() {
        val prefs = ReadModeController.ReadModePreferences(
            theme = "sepia",
            fontSize = 42,
            lineHeight = 0.5f,
            customCss = ".rm-article { font-family: \"Serif\"; }\n.rm-body { color: #222; }"
        )
        val prelude = ReadModeController.buildConfigPrelude(
            prefs = prefs,
            bridgeToken = "tok123",
            nativeInterfaceName = "__hoshimiNative"
        )
        assertTrue(prelude.startsWith("window[Symbol.for('hoshimi.readmode.config')]="))
        assertTrue(prelude.contains("\"theme\":\"sepia\""))
        assertTrue(prelude.contains("\"fontSize\":28"))
        assertTrue(prelude.contains("\"lineHeight\":1.2"))
        assertTrue(prelude.contains("\\\"Serif\\\""))
        assertTrue(prelude.contains("\"token\":\"tok123\""))
        assertTrue(prelude.contains("\"nativeName\":\"__hoshimiNative\""))
        assertTrue(prelude.endsWith(";"))

        val invalidThemePrelude = ReadModeController.buildConfigPrelude(
            ReadModeController.ReadModePreferences(theme = "neon", fontSize = 5, lineHeight = 9.0f)
        )
        assertTrue(invalidThemePrelude.contains("\"theme\":\"auto\""))
        assertTrue(invalidThemePrelude.contains("\"fontSize\":13"))
        assertTrue(invalidThemePrelude.contains("\"lineHeight\":2.6"))
        assertFalse(invalidThemePrelude.contains("\"token\""))
    }
}
