package io.github.daisukikaffuchino.hoshimi.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdMarkingRuleSecurityTest {

    @Test
    fun `builds domain-scoped cosmetic rule from authoritative originUrl`() {
        val rule = AdBlockRuleEngine.buildValidatedMarkedCosmeticRule(
            originUrl = "https://News.Example.com:8443/article/123",
            rawSelector = "  div.banner-ad > a[data-slot=\"top\"]  "
        )
        assertEquals("news.example.com##div.banner-ad > a[data-slot=\"top\"]", rule)
    }

    @Test
    fun `rejects missing or non-http origin instead of falling back to global rule`() {
        assertNull(AdBlockRuleEngine.buildValidatedMarkedCosmeticRule(null, ".ad-box"))
        assertNull(AdBlockRuleEngine.buildValidatedMarkedCosmeticRule("", ".ad-box"))
        assertNull(AdBlockRuleEngine.buildValidatedMarkedCosmeticRule("about:blank", ".ad-box"))
        assertNull(AdBlockRuleEngine.buildValidatedMarkedCosmeticRule("file:///sdcard/index.html", ".ad-box"))
    }

    @Test
    fun `rejects newline rule smuggling and css declaration injection`() {
        assertNull(
            AdBlockRuleEngine.buildValidatedMarkedCosmeticRule(
                originUrl = "https://evil.example.com",
                rawSelector = ".ad\n@@||evil.example.com^\$document"
            )
        )
        assertNull(
            AdBlockRuleEngine.buildValidatedMarkedCosmeticRule(
                originUrl = "https://evil.example.com",
                rawSelector = ".ad\r@@||tracker.example.com^"
            )
        )
        assertNull(
            AdBlockRuleEngine.buildValidatedMarkedCosmeticRule(
                originUrl = "https://evil.example.com",
                rawSelector = "body { background: url(https://evil.example.com/p) }"
            )
        )
        assertNull(
            AdBlockRuleEngine.buildValidatedMarkedCosmeticRule(
                originUrl = "https://evil.example.com",
                rawSelector = "div</style><script>alert(1)</script>"
            )
        )
        assertNull(
            AdBlockRuleEngine.buildValidatedMarkedCosmeticRule(
                originUrl = "https://evil.example.com",
                rawSelector = "div#@#.allowlisted"
            )
        )
        assertNull(
            AdBlockRuleEngine.buildValidatedMarkedCosmeticRule(
                originUrl = "https://evil.example.com",
                rawSelector = "div[unclosed=\"1"
            )
        )
    }

    @Test
    fun `validateCustomRulesText rejects css blocks inside cosmetic rules`() {
        val errors = AdBlockRuleEngine.validateCustomRulesText(
            "example.com##.ad { display: block !important }"
        )
        assertTrue(errors.isNotEmpty())

        val valid = AdBlockRuleEngine.validateCustomRulesText(
            "example.com##.ad-slot[data-pos='header']"
        )
        assertNotNull(valid)
        assertTrue(valid.isEmpty())
    }
}
