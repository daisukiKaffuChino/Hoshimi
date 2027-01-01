package io.github.daisukikaffuchino.hoshimi.site

import io.github.daisukikaffuchino.hoshimi.routing.isHttpOrHttpsUrl

import io.github.daisukikaffuchino.hoshimi.data.model.CookiePolicy
import io.github.daisukikaffuchino.hoshimi.data.model.SiteConfig
import io.github.daisukikaffuchino.hoshimi.data.model.SitePermissionMode
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot

/**
 * Resolved effective settings for a specific domain combining global defaults and
 * all 14 per-site override dimensions + single-site AdBlock toggle from `conf`.
 */
data class EffectiveSiteConfig(
    val domain: String,
    val javascript: Boolean,
    val cookies: CookiePolicy,
    val images: Boolean,
    val desktopMode: Boolean,
    val userAgent: String?,
    val textSize: Int,
    val popups: Boolean,
    val pageRedirection: SitePermissionMode,
    val openApp: SitePermissionMode,
    val goBackWithoutReloading: Boolean,
    val location: SitePermissionMode,
    val camera: SitePermissionMode,
    val microphone: SitePermissionMode,
    val clipboard: SitePermissionMode,
    val adBlock: Boolean,
    val autoTranslate: Boolean = false,
    val desktopUserAgent: String = SiteSettingsResolver.DESKTOP_USER_AGENT
)

object SiteSettingsResolver {

    const val DESKTOP_USER_AGENT =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/136.0.0.0 Safari/537.36"
    const val WINDOWS_CHROME_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/136.0.0.0 Safari/537.36"
    const val MACOS_SAFARI_USER_AGENT =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.4 Safari/605.1.15"
    const val WINDOWS_IE_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; WOW64; Trident/7.0; rv:11.0) like Gecko"
    const val ANDROID_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/136.0.0.0 Mobile Safari/537.36"
    const val ANDROID_TABLET_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 15; Pixel Tablet) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/136.0.0.0 Safari/537.36"
    const val IPHONE_USER_AGENT =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 18_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.4 Mobile/15E148 Safari/604.1"
    const val IPAD_USER_AGENT =
        "Mozilla/5.0 (iPad; CPU OS 18_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.4 Mobile/15E148 Safari/604.1"

    fun resolveDesktopUserAgent(global: BrowserSettingsSnapshot): String = when (global.desktopUserAgentMode) {
        BrowserSettingsSnapshot.DESKTOP_UA_WINDOWS_CHROME -> WINDOWS_CHROME_USER_AGENT
        BrowserSettingsSnapshot.DESKTOP_UA_MACOS_SAFARI -> MACOS_SAFARI_USER_AGENT
        BrowserSettingsSnapshot.DESKTOP_UA_WINDOWS_IE -> WINDOWS_IE_USER_AGENT
        BrowserSettingsSnapshot.DESKTOP_UA_CUSTOM -> global.customDesktopUserAgent.takeIf { it.isNotBlank() } ?: DESKTOP_USER_AGENT
        else -> DESKTOP_USER_AGENT
    }

    fun extractDomain(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val trimmed = url.trim()
        if (!trimmed.isHttpOrHttpsUrl()) {
            return null
        }
        val hostPort = trimmed.substringAfter("://")
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
        val host = hostPort.substringBefore(':').lowercase().trim()
        return host.takeIf { it.isNotEmpty() }
    }

    fun resolve(
        domain: String,
        global: BrowserSettingsSnapshot,
        override: SiteConfig?,
        isWifiConnected: Boolean = true
    ): EffectiveSiteConfig {
        val active = override?.takeIf { it.enabled }
        val desktopUa = resolveDesktopUserAgent(global)
        val globalUa = when (global.userAgentMode) {
            BrowserSettingsSnapshot.UA_ANDROID -> ANDROID_USER_AGENT
            BrowserSettingsSnapshot.UA_ANDROID_TABLET -> ANDROID_TABLET_USER_AGENT
            BrowserSettingsSnapshot.UA_IPHONE -> IPHONE_USER_AGENT
            BrowserSettingsSnapshot.UA_IPAD -> IPAD_USER_AGENT
            BrowserSettingsSnapshot.UA_DESKTOP -> desktopUa
            BrowserSettingsSnapshot.UA_MACOS -> MACOS_SAFARI_USER_AGENT
            BrowserSettingsSnapshot.UA_WINDOWS_IE -> WINDOWS_IE_USER_AGENT
            BrowserSettingsSnapshot.UA_CUSTOM -> global.customUserAgent.takeIf { it.isNotBlank() }
            else -> null
        }
        val explicitSiteUa = active?.userAgent?.takeIf { it.isNotBlank() }
        val resolvedDesktopMode = when {
            active?.desktopMode != null -> active.desktopMode
            global.userAgentMode == BrowserSettingsSnapshot.UA_DESKTOP -> true
            else -> global.desktopMode
        }
        val resolvedUserAgent = when {
            explicitSiteUa != null -> explicitSiteUa
            active?.desktopMode == true -> null
            active?.desktopMode == false && global.userAgentMode == BrowserSettingsSnapshot.UA_DESKTOP -> null
            else -> globalUa
        }
        val globalImages = when (global.imageLoadMode) {
            BrowserSettingsSnapshot.IMAGE_MODE_NONE -> false
            BrowserSettingsSnapshot.IMAGE_MODE_WIFI_ONLY -> isWifiConnected
            else -> global.loadImages
        }
        val globalCookiePolicy = when (global.cookiePolicy) {
            BrowserSettingsSnapshot.COOKIE_BLOCK_THIRD_PARTY -> CookiePolicy.BLOCK_THIRD_PARTY
            BrowserSettingsSnapshot.COOKIE_BLOCK_ALL -> CookiePolicy.BLOCK
            else -> if (global.acceptCookies) CookiePolicy.ALLOW else CookiePolicy.BLOCK
        }
        return EffectiveSiteConfig(
            domain = domain,
            javascript = active?.javascript ?: global.javascriptEnabled,
            cookies = active?.cookies ?: globalCookiePolicy,
            images = active?.images ?: globalImages,
            desktopMode = resolvedDesktopMode,
            userAgent = resolvedUserAgent,
            textSize = (active?.textSize ?: global.textZoomPercent).coerceIn(50, 250),
            popups = active?.popups ?: false,
            pageRedirection = active?.pageRedirection ?: SitePermissionMode.ALLOW,
            openApp = active?.openApp ?: SitePermissionMode.ASK,
            goBackWithoutReloading = active?.goBackWithoutReloading ?: true,
            location = active?.location ?: SitePermissionMode.ASK,
            camera = active?.camera ?: SitePermissionMode.ASK,
            microphone = active?.microphone ?: SitePermissionMode.ASK,
            clipboard = active?.clipboard ?: SitePermissionMode.ALLOW,
            adBlock = active?.adBlock ?: global.adBlockEnabled,
            autoTranslate = active?.autoTranslate ?: false,
            desktopUserAgent = desktopUa
        )
    }

    fun effectiveUserAgent(config: EffectiveSiteConfig, defaultMobileUa: String): String =
        when {
            !config.userAgent.isNullOrBlank() -> config.userAgent
            config.desktopMode -> config.desktopUserAgent
            else -> defaultMobileUa
        }
}
