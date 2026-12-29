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
}
