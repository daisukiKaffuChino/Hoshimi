package io.github.daisukikaffuchino.hoshimi.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdBlockPhase3ATest {

    @Test
    fun estimateSavedBytes_returnsExpectedPositiveValues() {
        assertTrue(AdBlockRuleEngine.estimateSavedBytesForResourceType(AdBlockResourceType.MEDIA) >
            AdBlockRuleEngine.estimateSavedBytesForResourceType(AdBlockResourceType.IMAGE))
        assertTrue(AdBlockRuleEngine.estimateSavedBytesForResourceType(AdBlockResourceType.IMAGE) >
            AdBlockRuleEngine.estimateSavedBytesForResourceType(AdBlockResourceType.SCRIPT))
        assertTrue(AdBlockRuleEngine.estimateSavedBytesForResourceType(AdBlockResourceType.SCRIPT) >
            AdBlockRuleEngine.estimateSavedBytesForResourceType(AdBlockResourceType.XMLHTTPREQUEST))
        assertTrue(AdBlockRuleEngine.estimateSavedBytesForResourceType(AdBlockResourceType.OTHER) > 0L)
    }

    @Test
    fun validateCustomRulesText_acceptsValidRulesAndComments() {
        val sample = """
            ! Comment line
            [Adblock Plus 2.0]
            ||ads.example.com^
            @@||good.example.com^
            @@|https://good.example.com/script.js
            example.com##.ad-banner
            example.com##div[data-ad="true"]:has(span)
            example.com#@#.keep-me
            /\/track\/[0-9]+/
        """.trimIndent()
        val errors = AdBlockRuleEngine.validateCustomRulesText(sample)
        assertTrue("Expected no errors, got: $errors", errors.isEmpty())
    }

    @Test
    fun validateCustomRulesText_reportsLineNumbersForInvalidRules() {
        val sample = """
            ||valid.example.com^
            example.com##
            invalid rule with spaces
            bad.com##div[unclosed
            @@
            ab
            /([invalid/
            example.com$
        """.trimIndent()
        val errors = AdBlockRuleEngine.validateCustomRulesText(sample)
        assertEquals(listOf(2, 3, 4, 5, 6, 7, 8), errors.map { it.lineNumber })
    }

    @Test
    fun allowRulesFromNetworkLog_overrideBlockRules() {
        val snapshot = AdBlockRuleEngine.compile(
            listOf(
                "||tracker.example.com^",
                "@@||tracker.example.com^"
            )
        )
        assertEquals(false, snapshot.shouldBlock("https://tracker.example.com/a.js", "https://site.example/"))

        val urlAllow = AdBlockRuleEngine.compile(
            listOf(
                "||tracker.example.com^",
                "@@|https://tracker.example.com/ok.js"
            )
        )
        assertEquals(false, urlAllow.shouldBlock("https://tracker.example.com/ok.js", "https://site.example/"))
        assertEquals(true, urlAllow.shouldBlock("https://tracker.example.com/bad.js", "https://site.example/"))
    }
}
