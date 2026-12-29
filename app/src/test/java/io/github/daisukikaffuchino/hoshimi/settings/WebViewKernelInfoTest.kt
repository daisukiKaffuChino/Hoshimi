package io.github.daisukikaffuchino.hoshimi.settings

import io.github.daisukikaffuchino.hoshimi.legal.LegalDocuments
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebViewKernelInfoTest {

    @Test
    fun formatsLabelAndVersionOrFallsBackCleanly() {
        assertEquals(
            "Android System WebView 133.0.6943.49",
            WebViewKernelInfo.format("Android System WebView", "133.0.6943.49", null)
        )
        assertEquals(
            "131.0.6778.200",
            WebViewKernelInfo.format(null, "131.0.6778.200", null)
        )
        assertEquals(
            "Chromium 130.0.6723.102",
            WebViewKernelInfo.format(
                null,
                "",
                "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/130.0.6723.102 Mobile Safari/537.36"
            )
        )
        assertEquals(
            "未知",
            WebViewKernelInfo.format("", "  ", "Mozilla/5.0 CustomAgent", "未知")
        )
    }

    @Test
    fun legalDocumentsMentionHoshimiAndExcludeForbiddenTerms() {
        val wordPattern = Regex("""\bvia\b""", RegexOption.IGNORE_CASE)
        assertTrue(LegalDocuments.TERMS_OF_USE_BODY.contains("Hoshimi"))
        assertTrue(LegalDocuments.TERMS_OF_USE_BODY.contains("星见"))
        assertTrue(LegalDocuments.PRIVACY_POLICY_BODY.contains("Hoshimi"))
        assertTrue(LegalDocuments.PRIVACY_POLICY_BODY.contains("星见"))
        assertFalse(wordPattern.containsMatchIn(LegalDocuments.TERMS_OF_USE_BODY))
        assertFalse(wordPattern.containsMatchIn(LegalDocuments.PRIVACY_POLICY_BODY))
    }
}
