package io.github.daisukikaffuchino.hoshimi.site

import io.github.daisukikaffuchino.hoshimi.data.model.CookiePolicy
import io.github.daisukikaffuchino.hoshimi.data.model.SiteConfig
import io.github.daisukikaffuchino.hoshimi.data.model.SitePermissionMode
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
            cookies = CookiePolicy.BLOCK,
            images = false,
            desktopMode = true,
            userAgent = "CustomAgent/2.0",
            textSize = 135,
            popups = true,
            pageRedirection = SitePermissionMode.BLOCK,
            openApp = SitePermissionMode.BLOCK,
            goBackWithoutReloading = false,
            location = SitePermissionMode.ALLOW,
            camera = SitePermissionMode.ALLOW,
            microphone = SitePermissionMode.ALLOW,
            clipboard = SitePermissionMode.BLOCK,
            adBlock = false
        )

        val effective = SiteSettingsResolver.resolve("example.com", global, override)
        assertFalse(effective.javascript)
        assertEquals(CookiePolicy.BLOCK, effective.cookies)
        assertFalse(effective.images)
        assertTrue(effective.desktopMode)
        assertEquals("CustomAgent/2.0", effective.userAgent)
        assertEquals("CustomAgent/2.0", SiteSettingsResolver.effectiveUserAgent(effective, "MobileUA"))
        assertEquals(135, effective.textSize)
        assertTrue(effective.popups)
        assertEquals(SitePermissionMode.BLOCK, effective.pageRedirection)
        assertEquals(SitePermissionMode.BLOCK, effective.openApp)
        assertFalse(effective.goBackWithoutReloading)
        assertEquals(SitePermissionMode.ALLOW, effective.location)
        assertEquals(SitePermissionMode.ALLOW, effective.camera)
        assertEquals(SitePermissionMode.ALLOW, effective.microphone)
        assertEquals(SitePermissionMode.BLOCK, effective.clipboard)
        assertFalse(effective.adBlock)

        // When custom UA is null and desktopMode is true -> uses DESKTOP_USER_AGENT
        val desktopOnly = SiteSettingsResolver.resolve("example.com", global, SiteConfig(desktopMode = true))
        assertEquals(SiteSettingsResolver.DESKTOP_USER_AGENT, SiteSettingsResolver.effectiveUserAgent(desktopOnly, "MobileUA"))

        // When no override -> inherits global defaults (three-state permissions default cleanly)
        val inherited = SiteSettingsResolver.resolve("example.com", global, null)
        assertTrue(inherited.javascript)
        assertTrue(inherited.adBlock)
        assertEquals(SitePermissionMode.ALLOW, inherited.pageRedirection)
        assertEquals(SitePermissionMode.ASK, inherited.openApp)
        assertEquals(SitePermissionMode.ASK, inherited.location)
        assertEquals(SitePermissionMode.ASK, inherited.camera)
        assertEquals(SitePermissionMode.ASK, inherited.microphone)
        assertEquals(SitePermissionMode.ALLOW, inherited.clipboard)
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

        // Additional global UA presets and independent desktop UA
        val tabletUa = SiteSettingsResolver.effectiveUserAgent(
            SiteSettingsResolver.resolve("example.com", global.copy(userAgentMode = BrowserSettingsSnapshot.UA_ANDROID_TABLET), null),
            "MobileUA"
        )
        assertEquals(SiteSettingsResolver.ANDROID_TABLET_USER_AGENT, tabletUa)
        val ipadUa = SiteSettingsResolver.effectiveUserAgent(
            SiteSettingsResolver.resolve("example.com", global.copy(userAgentMode = BrowserSettingsSnapshot.UA_IPAD), null),
            "MobileUA"
        )
        assertEquals(SiteSettingsResolver.IPAD_USER_AGENT, ipadUa)
        val macUa = SiteSettingsResolver.effectiveUserAgent(
            SiteSettingsResolver.resolve("example.com", global.copy(userAgentMode = BrowserSettingsSnapshot.UA_MACOS), null),
            "MobileUA"
        )
        assertEquals(SiteSettingsResolver.MACOS_SAFARI_USER_AGENT, macUa)
        val ieUa = SiteSettingsResolver.effectiveUserAgent(
            SiteSettingsResolver.resolve("example.com", global.copy(userAgentMode = BrowserSettingsSnapshot.UA_WINDOWS_IE), null),
            "MobileUA"
        )
        assertEquals(SiteSettingsResolver.WINDOWS_IE_USER_AGENT, ieUa)

        val customDesktopGlobal = global.copy(
            desktopUserAgentMode = BrowserSettingsSnapshot.DESKTOP_UA_WINDOWS_CHROME
        )
        assertEquals(
            SiteSettingsResolver.WINDOWS_CHROME_USER_AGENT,
            SiteSettingsResolver.effectiveUserAgent(
                SiteSettingsResolver.resolve("example.com", customDesktopGlobal, SiteConfig(enabled = true, desktopMode = true)),
                "MobileUA"
            )
        )
        val userCustomDesktopGlobal = global.copy(
            desktopUserAgentMode = BrowserSettingsSnapshot.DESKTOP_UA_CUSTOM,
            customDesktopUserAgent = "HoshimiDesktop/2.0"
        )
        assertEquals(
            "HoshimiDesktop/2.0",
            SiteSettingsResolver.effectiveUserAgent(
                SiteSettingsResolver.resolve("example.com", userCustomDesktopGlobal, SiteConfig(enabled = true, desktopMode = true)),
                "MobileUA"
            )
        )
    }

    @Test
    fun resolvesThreeStateCookiePolicyAndLegacyBooleanJson() {
        val blockThirdParty = BrowserSettingsSnapshot(
            cookiePolicy = BrowserSettingsSnapshot.COOKIE_BLOCK_THIRD_PARTY
        )
        assertEquals(
            CookiePolicy.BLOCK_THIRD_PARTY,
            SiteSettingsResolver.resolve("example.com", blockThirdParty, null).cookies
        )
        val blockAll = BrowserSettingsSnapshot(
            cookiePolicy = BrowserSettingsSnapshot.COOKIE_BLOCK_ALL
        )
        assertEquals(
            CookiePolicy.BLOCK,
            SiteSettingsResolver.resolve("example.com", blockAll, null).cookies
        )
        assertEquals(
            CookiePolicy.ALLOW,
            SiteSettingsResolver.resolve("example.com", blockAll, SiteConfig(enabled = true, cookies = CookiePolicy.ALLOW)).cookies
        )

        val legacyFalse = SiteConfig.fromJson("""{"enabled":true,"cookies":false}""")
        assertEquals(CookiePolicy.BLOCK, legacyFalse.cookies)
        val legacyTrue = SiteConfig.fromJson("""{"enabled":true,"cookies":true}""")
        assertEquals(CookiePolicy.ALLOW, legacyTrue.cookies)
        val thirdParty = SiteConfig.fromJson("""{"enabled":true,"cookies":"block_third_party"}""")
        assertEquals(CookiePolicy.BLOCK_THIRD_PARTY, thirdParty.cookies)
        assertEquals(thirdParty, SiteConfig.fromJson(thirdParty.toJson()))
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

    @Test
    fun deserializesLegacyBooleanAndStringPermissionModes() {
        val legacyJson = """
            {
              "enabled": true,
              "pageRedirection": false,
              "openApp": true,
              "location": false,
              "camera": true,
              "microphone": "ask",
              "clipboard": "block"
            }
        """.trimIndent()
        val parsed = SiteConfig.fromJson(legacyJson)
        assertEquals(SitePermissionMode.BLOCK, parsed.pageRedirection)
        assertEquals(SitePermissionMode.ALLOW, parsed.openApp)
        assertEquals(SitePermissionMode.BLOCK, parsed.location)
        assertEquals(SitePermissionMode.ALLOW, parsed.camera)
        assertEquals(SitePermissionMode.ASK, parsed.microphone)
        assertEquals(SitePermissionMode.BLOCK, parsed.clipboard)

        val roundTrip = SiteConfig.fromJson(parsed.toJson())
        assertEquals(parsed, roundTrip)
    }
}
