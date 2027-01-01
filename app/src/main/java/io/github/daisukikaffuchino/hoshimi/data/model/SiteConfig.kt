package io.github.daisukikaffuchino.hoshimi.data.model

import org.json.JSONObject

/**
 * Three-state per-site permission policy persisted as string wire values in `conf.data`.
 * Accepts legacy boolean JSON values (`true` -> ALLOW, `false` -> BLOCK) for backward compatibility.
 */
enum class SitePermissionMode(val wireValue: String) {
    ALLOW("allow"),
    ASK("ask"),
    BLOCK("block");

    companion object {
        fun fromJsonValue(raw: Any?): SitePermissionMode? = when (raw) {
            is Boolean -> if (raw) ALLOW else BLOCK
            is String -> entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) }
                ?: when (raw.lowercase()) {
                    "true" -> ALLOW
                    "false" -> BLOCK
                    else -> null
                }
            else -> null
        }
    }
}

/**
 * Three-state per-site Cookie policy persisted as string wire values in `conf.data`.
 * Accepts legacy boolean JSON values (`true` -> ALLOW, `false` -> BLOCK) for backward compatibility.
 */
enum class CookiePolicy(val wireValue: String) {
    ALLOW("allow"),
    BLOCK_THIRD_PARTY("block_third_party"),
    BLOCK("block");

    companion object {
        fun fromJsonValue(raw: Any?): CookiePolicy? = when (raw) {
            is Boolean -> if (raw) ALLOW else BLOCK
            is String -> entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) }
                ?: when (raw.lowercase()) {
                    "true" -> ALLOW
                    "false" -> BLOCK
                    else -> null
                }
            else -> null
        }
    }
}

/**
 * Per-site configuration persisted as JSON in `conf.data`.
 * Covers all 14 site-level settings plus per-site ad-blocking override.
 */
data class SiteConfig(
    val javascript: Boolean? = null,
    val cookies: CookiePolicy? = null,
    val images: Boolean? = null,
    val desktopMode: Boolean? = null,
    val userAgent: String? = null,
    val textSize: Int? = null,
    val popups: Boolean? = null,
    val pageRedirection: SitePermissionMode? = null,
    val openApp: SitePermissionMode? = null,
    val goBackWithoutReloading: Boolean? = null,
    val location: SitePermissionMode? = null,
    val camera: SitePermissionMode? = null,
    val microphone: SitePermissionMode? = null,
    val clipboard: SitePermissionMode? = null,
    val adBlock: Boolean? = null,
    val autoTranslate: Boolean? = null,
    val enabled: Boolean = true
) {
    fun toJson(): String {
        val obj = JSONObject()
        javascript?.let { obj.put("javascript", it) }
        cookies?.let { obj.put("cookies", it.wireValue) }
        images?.let { obj.put("images", it) }
        desktopMode?.let { obj.put("desktopMode", it) }
        userAgent?.let { obj.put("userAgent", it) }
        textSize?.let { obj.put("textSize", it) }
        popups?.let { obj.put("popups", it) }
        pageRedirection?.let { obj.put("pageRedirection", it.wireValue) }
        openApp?.let { obj.put("openApp", it.wireValue) }
        goBackWithoutReloading?.let { obj.put("goBackWithoutReloading", it) }
        location?.let { obj.put("location", it.wireValue) }
        camera?.let { obj.put("camera", it.wireValue) }
        microphone?.let { obj.put("microphone", it.wireValue) }
        clipboard?.let { obj.put("clipboard", it.wireValue) }
        adBlock?.let { obj.put("adBlock", it) }
        autoTranslate?.let { obj.put("autoTranslate", it) }
        obj.put("enabled", enabled)
        return obj.toString()
    }

    companion object {
        fun fromJson(raw: String): SiteConfig {
            val obj = JSONObject(raw)
            return SiteConfig(
                javascript = obj.optBooleanOrNull("javascript"),
                cookies = obj.optCookiePolicyOrNull("cookies"),
                images = obj.optBooleanOrNull("images"),
                desktopMode = obj.optBooleanOrNull("desktopMode"),
                userAgent = obj.optStringOrNull("userAgent"),
                textSize = obj.optIntOrNull("textSize"),
                popups = obj.optBooleanOrNull("popups"),
                pageRedirection = obj.optPermissionModeOrNull("pageRedirection"),
                openApp = obj.optPermissionModeOrNull("openApp"),
                goBackWithoutReloading = obj.optBooleanOrNull("goBackWithoutReloading"),
                location = obj.optPermissionModeOrNull("location"),
                camera = obj.optPermissionModeOrNull("camera"),
                microphone = obj.optPermissionModeOrNull("microphone"),
                clipboard = obj.optPermissionModeOrNull("clipboard"),
                adBlock = obj.optBooleanOrNull("adBlock"),
                autoTranslate = obj.optBooleanOrNull("autoTranslate"),
                enabled = obj.optBoolean("enabled", true)
            )
        }

        private fun JSONObject.optBooleanOrNull(key: String): Boolean? =
            if (has(key) && !isNull(key)) getBoolean(key) else null

        private fun JSONObject.optCookiePolicyOrNull(key: String): CookiePolicy? =
            if (has(key) && !isNull(key)) CookiePolicy.fromJsonValue(opt(key)) else null

        private fun JSONObject.optPermissionModeOrNull(key: String): SitePermissionMode? =
            if (has(key) && !isNull(key)) SitePermissionMode.fromJsonValue(opt(key)) else null

        private fun JSONObject.optIntOrNull(key: String): Int? =
            if (has(key) && !isNull(key)) getInt(key) else null

        private fun JSONObject.optStringOrNull(key: String): String? =
            if (has(key) && !isNull(key)) getString(key) else null
    }
}
