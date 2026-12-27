package io.github.daisukikaffuchino.hoshimi.site

import io.github.daisukikaffuchino.hoshimi.data.model.SiteConfig
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteSettingsResolverTest {

    @Test
    fun extractsDomainFromHttpAndHttpsOnly() {
        assertEquals("example.com", SiteSettingsResolver.extractDomain("https://Example.COM:443/path?a=1"))
        assertEquals("sub.site.org", SiteSettingsResolver.extractDomain("http://sub.site.org/index.html"))
        assertNull(SiteSettingsResolver.extractDomain("hoshimi://bookmarks"))
        assertNull(SiteSettingsResolver.extractDomain("file:///sdcard/a.html"))
    }

    @Test
    fun mergesAllFourteenPerSiteDimensionsAndAdBlockOverGlobalDefaults() {
        val global = BrowserSettingsSnapshot(
            adBlockEnabled = true,
            javascriptEnabled = true,
            acceptCookies = true,
            loadImages = true,
            desktopMode = false,
            textZoomPercent = 100
        )
        val override = SiteConfig(
            javascript = false,
            cookies = false,
            images = false,
            desktopMode = true,
            userAgent = "CustomAgent/2.0",
            textSize = 135,
            popups = true,
            pageRedirection = false,
            openApp = false,
            goBackWithoutReloading = false,
            location = true,
            camera = true,
            microphone = true,
            clipboard = false,
            adBlock = false
        )

        val effective = SiteSettingsResolver.resolve("example.com", global, override)
        assertFalse(effective.javascript)
        assertFalse(effective.cookies)
        assertFalse(effective.images)
        assertTrue(effective.desktopMode)
        assertEquals("CustomAgent/2.0", effective.userAgent)
        assertEquals("CustomAgent/2.0", SiteSettingsResolver.effectiveUserAgent(effective, "MobileUA"))
        assertEquals(135, effective.textSize)
        assertTrue(effective.popups)
        assertFalse(effective.pageRedirection)
        assertFalse(effective.openApp)
        assertFalse(effective.goBackWithoutReloading)
        assertTrue(effective.location)
        assertTrue(effective.camera)
        assertTrue(effective.microphone)
        assertFalse(effective.clipboard)
        assertFalse(effective.adBlock)

        // When custom UA is null and desktopMode is true -> uses DESKTOP_USER_AGENT
        val desktopOnly = SiteSettingsResolver.resolve("example.com", global, SiteConfig(desktopMode = true))
        assertEquals(SiteSettingsResolver.DESKTOP_USER_AGENT, SiteSettingsResolver.effectiveUserAgent(desktopOnly, "MobileUA"))

        // When no override -> inherits global defaults
        val inherited = SiteSettingsResolver.resolve("example.com", global, null)
        assertTrue(inherited.javascript)
        assertTrue(inherited.adBlock)
        assertEquals("MobileUA", SiteSettingsResolver.effectiveUserAgent(inherited, "MobileUA"))

        // When master toggle is disabled -> keeps saved values but falls back to global defaults
        val disabled = override.copy(enabled = false)
        assertFalse(disabled.enabled)
        assertFalse(disabled.javascript!!)
        val effectiveDisabled = SiteSettingsResolver.resolve("example.com", global, disabled)
        assertTrue(effectiveDisabled.javascript)
        assertTrue(effectiveDisabled.adBlock)
        assertFalse(effectiveDisabled.desktopMode)
        assertEquals(100, effectiveDisabled.textSize)
        assertNull(effectiveDisabled.userAgent)

        // Global UA presets apply when no per-site UA override is active
        val iphoneGlobal = global.copy(userAgentMode = BrowserSettingsSnapshot.UA_IPHONE)
        assertEquals(
            SiteSettingsResolver.IPHONE_USER_AGENT,
            SiteSettingsResolver.effectiveUserAgent(
                SiteSettingsResolver.resolve("example.com", iphoneGlobal, null),
                "MobileUA"
            )
        )
        val customGlobal = global.copy(
            userAgentMode = BrowserSettingsSnapshot.UA_CUSTOM,
            customUserAgent = "HoshimiCustom/1.0"
        )
        assertEquals(
            "HoshimiCustom/1.0",
            SiteSettingsResolver.effectiveUserAgent(
                SiteSettingsResolver.resolve("example.com", customGlobal, null),
                "MobileUA"
            )
        )

        // Per-site desktopMode overrides global UA presets cleanly
        val iphoneWithSiteDesktop = SiteSettingsResolver.resolve(
            "example.com",
            iphoneGlobal,
            SiteConfig(enabled = true, desktopMode = true)
        )
        assertTrue(iphoneWithSiteDesktop.desktopMode)
        assertEquals(
            SiteSettingsResolver.DESKTOP_USER_AGENT,
            SiteSettingsResolver.effectiveUserAgent(iphoneWithSiteDesktop, "MobileUA")
        )

        val desktopGlobal = global.copy(userAgentMode = BrowserSettingsSnapshot.UA_DESKTOP)
        val desktopWithSiteMobile = SiteSettingsResolver.resolve(
            "example.com",
            desktopGlobal,
            SiteConfig(enabled = true, desktopMode = false)
        )
        assertFalse(desktopWithSiteMobile.desktopMode)
        assertFalse(
            SiteSettingsResolver.effectiveUserAgent(desktopWithSiteMobile, "MobileUA") == SiteSettingsResolver.DESKTOP_USER_AGENT
        )
    }

    @Test
    fun resolvesPerSiteAutoTranslateFlag() {
        val global = BrowserSettingsSnapshot()
        assertFalse(SiteSettingsResolver.resolve("example.com", global, null).autoTranslate)
        assertTrue(SiteSettingsResolver.resolve("example.com", global, SiteConfig(enabled = true, autoTranslate = true)).autoTranslate)
        assertFalse(SiteSettingsResolver.resolve("example.com", global, SiteConfig(enabled = false, autoTranslate = true)).autoTranslate)
    }

    @Test
    fun resolvesThreeWayImageLoadModeAndPerSiteOverride() {
        val all = BrowserSettingsSnapshot(imageLoadMode = BrowserSettingsSnapshot.IMAGE_MODE_ALL, loadImages = true)
        val none = BrowserSettingsSnapshot(imageLoadMode = BrowserSettingsSnapshot.IMAGE_MODE_NONE, loadImages = false)
        val wifiOnly = BrowserSettingsSnapshot(imageLoadMode = BrowserSettingsSnapshot.IMAGE_MODE_WIFI_ONLY, loadImages = true)

        assertTrue(SiteSettingsResolver.resolve("example.com", all, null, isWifiConnected = false).images)
        assertFalse(SiteSettingsResolver.resolve("example.com", none, null, isWifiConnected = true).images)
        assertTrue(SiteSettingsResolver.resolve("example.com", wifiOnly, null, isWifiConnected = true).images)
        assertFalse(SiteSettingsResolver.resolve("example.com", wifiOnly, null, isWifiConnected = false).images)
        assertTrue(
            SiteSettingsResolver.resolve(
                "example.com",
                wifiOnly,
                SiteConfig(enabled = true, images = true),
                isWifiConnected = false
            ).images
        )
    }
}
