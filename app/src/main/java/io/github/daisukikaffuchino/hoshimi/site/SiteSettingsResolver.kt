package io.github.daisukikaffuchino.hoshimi.site

import io.github.daisukikaffuchino.hoshimi.data.model.SiteConfig
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot

/**
 * Resolved effective settings for a specific domain combining global defaults and
 * all 14 per-site override dimensions + single-site AdBlock toggle from `conf`.
 */
data class EffectiveSiteConfig(
    val domain: String,
    val javascript: Boolean,
    val cookies: Boolean,
    val images: Boolean,
    val desktopMode: Boolean,
    val userAgent: String?,
    val textSize: Int,
    val popups: Boolean,
    val pageRedirection: Boolean,
    val openApp: Boolean,
    val goBackWithoutReloading: Boolean,
    val location: Boolean,
    val camera: Boolean,
    val microphone: Boolean,
    val clipboard: Boolean,
    val adBlock: Boolean,
    val autoTranslate: Boolean = false
)

object SiteSettingsResolver {

    const val DESKTOP_USER_AGENT =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/136.0.0.0 Safari/537.36"
    const val ANDROID_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/136.0.0.0 Mobile Safari/537.36"
    const val IPHONE_USER_AGENT =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 18_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.4 Mobile/15E148 Safari/604.1"

    fun extractDomain(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val trimmed = url.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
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
        val globalUa = when (global.userAgentMode) {
            BrowserSettingsSnapshot.UA_ANDROID -> ANDROID_USER_AGENT
            BrowserSettingsSnapshot.UA_IPHONE -> IPHONE_USER_AGENT
            BrowserSettingsSnapshot.UA_DESKTOP -> DESKTOP_USER_AGENT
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
        return EffectiveSiteConfig(
            domain = domain,
            javascript = active?.javascript ?: global.javascriptEnabled,
            cookies = active?.cookies ?: global.acceptCookies,
            images = active?.images ?: globalImages,
            desktopMode = resolvedDesktopMode,
            userAgent = resolvedUserAgent,
            textSize = (active?.textSize ?: global.textZoomPercent).coerceIn(50, 250),
            popups = active?.popups ?: false,
            pageRedirection = active?.pageRedirection ?: true,
            openApp = active?.openApp ?: true,
            goBackWithoutReloading = active?.goBackWithoutReloading ?: true,
            location = active?.location ?: false,
            camera = active?.camera ?: false,
            microphone = active?.microphone ?: false,
            clipboard = active?.clipboard ?: true,
            adBlock = active?.adBlock ?: global.adBlockEnabled,
            autoTranslate = active?.autoTranslate ?: false
        )
    }

    fun effectiveUserAgent(config: EffectiveSiteConfig, defaultMobileUa: String): String =
        when {
            !config.userAgent.isNullOrBlank() -> config.userAgent
            config.desktopMode -> DESKTOP_USER_AGENT
            else -> defaultMobileUa
        }
}
