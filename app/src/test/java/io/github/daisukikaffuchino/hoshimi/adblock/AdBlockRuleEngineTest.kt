package io.github.daisukikaffuchino.hoshimi.adblock

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdBlockRuleEngineTest {

    @Test
    fun blocksDomainRulesAndRespectsWhitelistExceptions() {
        val rules = """
            ! Comment line
            ||doubleclick.net^
            @@||safe.doubleclick.net^
            /ads/banner/
            @@||example.com/ads/banner/allowed.png
        """.trimIndent()

        val snapshot = AdBlockRuleEngine.compile(listOf(rules))

        assertTrue(snapshot.shouldBlock("https://ad.doubleclick.net/imp?id=1", "https://news.com/"))
        assertTrue(snapshot.shouldBlock("https://doubleclick.net/x.js", "https://news.com/"))
        assertFalse(snapshot.shouldBlock("https://notdoubleclick.net/x.js", "https://news.com/"))
        assertFalse(snapshot.shouldBlock("https://safe.doubleclick.net/ok.js", "https://news.com/"))

        assertTrue(snapshot.shouldBlock("https://cdn.site.org/ads/banner/top.png", "https://site.org/"))
        assertFalse(snapshot.shouldBlock("https://example.com/ads/banner/allowed.png", "https://example.com/"))
        assertFalse(snapshot.shouldBlock("https://appassets.androidplatform.net/hoshimi/home.html", null))
    }

    @Test
    fun supportsThirdPartyAndDomainScopeOptions() {
        val rules = """
            ||tracker.example.net^${'$'}third-party
            /promo-widget.js${'$'}domain=news.com|~vip.news.com
        """.trimIndent()

        val snapshot = AdBlockRuleEngine.compile(listOf(rules))

        // Third-party blocked; first-party allowed
        assertTrue(snapshot.shouldBlock("https://tracker.example.net/t.js", "https://blog.org/post"))
        assertFalse(snapshot.shouldBlock("https://tracker.example.net/t.js", "https://www.example.net/home"))

        // Domain-scoped rule
        assertTrue(snapshot.shouldBlock("https://cdn.other.com/promo-widget.js", "https://news.com/article"))
        assertFalse(snapshot.shouldBlock("https://cdn.other.com/promo-widget.js", "https://vip.news.com/article"))
        assertFalse(snapshot.shouldBlock("https://cdn.other.com/promo-widget.js", "https://unrelated.org/"))
    }

    @Test
    fun aggregatesGlobalDomainCosmeticSelectorsAndExceptions() {
        val rules = """
            ##.global-ad
            ##.shared-banner
            example.com##.example-popup
            example.com#@#.shared-banner
            other.org##.other-ad
        """.trimIndent()

        val snapshot = AdBlockRuleEngine.compile(listOf(rules))
        val exampleCss = snapshot.cosmeticCssForDomain("sub.example.com")
        val otherCss = snapshot.cosmeticCssForDomain("other.org")

        assertTrue(exampleCss.contains(".global-ad"))
        assertTrue(exampleCss.contains(".example-popup"))
        assertFalse("Exception #@#.shared-banner must suppress hiding", exampleCss.contains(".shared-banner"))
        assertFalse(exampleCss.contains(".other-ad"))

        assertTrue(otherCss.contains(".shared-banner"))
        assertTrue(otherCss.contains(".other-ad"))
    }

    @Test
    fun baselineAssetCompilesAndMatchesUnderHalfMillisecondPerRequest() {
        val candidates = listOf(
            File("src/main/assets/hoshimi/adblock_baseline.txt"),
            File("app/src/main/assets/hoshimi/adblock_baseline.txt")
        )
        val baselineFile = candidates.firstOrNull { it.isFile }
            ?: error("adblock_baseline.txt not found")
        val baselineText = baselineFile.readText(Charsets.UTF_8)

        // Amplify with 5,000 synthetic domain/path rules to benchmark real EasyList-scale lookups.
        val synthetic = buildString {
            appendLine(baselineText)
            for (i in 1..4000) {
                appendLine("||adnet$i.example.invalid^")
            }
            for (i in 1..1000) {
                appendLine("/sponsored_unit_$i/banner.js")
            }
        }
        val snapshot = AdBlockRuleEngine.compile(listOf(synthetic))
        assertTrue(snapshot.stats.networkBlockCount >= 5000)
        assertTrue(snapshot.stats.cosmeticRuleCount >= 20)

        // Warm up JIT
        repeat(200) {
            snapshot.shouldBlock("https://cdn.kotlinlang.org/assets/main.js", "https://kotlinlang.org/")
            snapshot.shouldBlock("https://ad.doubleclick.net/pagead/ads", "https://news.example.com/")
        }

        val iterations = 2000
        val startNs = System.nanoTime()
        repeat(iterations) { idx ->
            val url = if (idx % 2 == 0) {
                "https://cdn.kotlinlang.org/assets/bundle_$idx.js"
            } else {
                "https://ad.doubleclick.net/pagead/view_$idx"
            }
            snapshot.shouldBlock(url, "https://kotlinlang.org/")
        }
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
        val avgMs = elapsedMs / iterations
        assertTrue("Average lookup $avgMs ms exceeded 0.5 ms budget", avgMs < 0.5)
    }

    @Test
    fun filtersByResourceTypeAndInfersFromHeadersAndExtensions() {
        assertEquals(
            AdBlockResourceType.IMAGE,
            AdBlockRuleEngine.inferResourceType("https://cdn.example.com/a", "image/webp,*/*", null, "image")
        )
        assertEquals(
            AdBlockResourceType.XMLHTTPREQUEST,
            AdBlockRuleEngine.inferResourceType("https://api.example.com/data", "*/*", "XMLHttpRequest", null)
        )
        assertEquals(
            AdBlockResourceType.SCRIPT,
            AdBlockRuleEngine.inferResourceType("https://cdn.example.com/bundle.js?v=1", "*/*", null, null)
        )
        assertEquals(
            AdBlockResourceType.STYLESHEET,
            AdBlockRuleEngine.inferResourceType("https://cdn.example.com/app.css", "*/*", null, null)
        )

        val rules = """
            ||cdn.example.net^${'$'}script
            /banner-asset/${'$'}image
            /shared-path/${'$'}~image
        """.trimIndent()
        val snapshot = AdBlockRuleEngine.compile(listOf(rules))

        assertTrue(snapshot.shouldBlock("https://cdn.example.net/ad.js", "https://news.com/", AdBlockResourceType.SCRIPT))
        assertFalse(snapshot.shouldBlock("https://cdn.example.net/logo.png", "https://news.com/", AdBlockResourceType.IMAGE))

        assertTrue(snapshot.shouldBlock("https://site.org/banner-asset/1", "https://site.org/", AdBlockResourceType.IMAGE))
        assertFalse(snapshot.shouldBlock("https://site.org/banner-asset/1", "https://site.org/", AdBlockResourceType.STYLESHEET))

        assertTrue(snapshot.shouldBlock("https://site.org/shared-path/a.js", "https://site.org/", AdBlockResourceType.SCRIPT))
        assertFalse(snapshot.shouldBlock("https://site.org/shared-path/a.png", "https://site.org/", AdBlockResourceType.IMAGE))
    }

    @Test
    fun supportsDocumentElemHideGenericHideAndHasCosmeticSelectors() {
        val rules = """
            ||ads.example.com^
            ##.generic-ad
            ##div.card:has(.sponsored-badge)
            trusted.org##.site-specific-ad
            @@||trusted.org^${'$'}document
            no-cosmetic.org##.site-ad
            @@||no-cosmetic.org^${'$'}elemhide
            no-generic.org##.site-only-ad
            @@||no-generic.org^${'$'}generichide
        """.trimIndent()
        val snapshot = AdBlockRuleEngine.compile(listOf(rules))

        // $document disables network blocking + cosmetic hiding for trusted.org
        assertTrue(snapshot.shouldBlock("https://ads.example.com/x.js", "https://other.org/"))
        assertFalse(snapshot.shouldBlock("https://ads.example.com/x.js", "https://trusted.org/article"))
        assertEquals("", snapshot.cosmeticCssForDomain("trusted.org", "https://trusted.org/article"))

        // $elemhide disables cosmetic hiding only
        assertTrue(snapshot.shouldBlock("https://ads.example.com/x.js", "https://no-cosmetic.org/"))
        assertEquals("", snapshot.cosmeticCssForDomain("no-cosmetic.org", "https://no-cosmetic.org/"))

        // $generichide skips global selectors but keeps site-specific selectors
        val noGenericCss = snapshot.cosmeticCssForDomain("no-generic.org", "https://no-generic.org/")
        assertFalse(noGenericCss.contains(".generic-ad"))
        assertTrue(noGenericCss.contains(".site-only-ad"))

        // Normal domain keeps :has() cosmetic rule with display:none!important (no visibility:hidden)
        val normalCss = snapshot.cosmeticCssForDomain("blog.example.org", "https://blog.example.org/")
        assertTrue(normalCss.contains("div.card:has(.sponsored-badge)"))
        assertTrue(normalCss.contains("{display:none!important;}"))
        assertFalse(normalCss.contains("visibility:hidden"))
    }

    @Test
    fun supportsNegationOnlyAndMixedCosmeticDomainRules() {
        val rules = """
            ~example.com,~foo.org##.neg-ad
            news.com,~vip.news.com##.mixed-ad
        """.trimIndent()
        val snapshot = AdBlockRuleEngine.compile(listOf(rules))

        // Pure negation applies globally except on excluded domains (and their subdomains)
        val otherCss = snapshot.cosmeticCssForDomain("other.net")
        assertTrue(otherCss.contains(".neg-ad"))
        assertFalse(otherCss.contains(".mixed-ad"))

        val exampleCss = snapshot.cosmeticCssForDomain("sub.example.com")
        assertFalse(exampleCss.contains(".neg-ad"))
        assertFalse(exampleCss.contains(".mixed-ad"))

        val fooCss = snapshot.cosmeticCssForDomain("foo.org")
        assertFalse(fooCss.contains(".neg-ad"))

        // Mixed rule applies only on positive domain and excludes negated subdomain
        val newsCss = snapshot.cosmeticCssForDomain("news.com")
        assertTrue(newsCss.contains(".neg-ad"))
        assertTrue(newsCss.contains(".mixed-ad"))

        val vipNewsCss = snapshot.cosmeticCssForDomain("vip.news.com")
        assertTrue(vipNewsCss.contains(".neg-ad"))
        assertFalse(vipNewsCss.contains(".mixed-ad"))
    }
}
