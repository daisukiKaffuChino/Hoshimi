package io.github.daisukikaffuchino.hoshimi.data.model

import org.json.JSONObject

/**
 * Per-site configuration persisted as JSON in `conf.data`.
 * Covers all 14 site-level settings plus per-site ad-blocking override.
 */
data class SiteConfig(
    val javascript: Boolean? = null,
    val cookies: Boolean? = null,
    val images: Boolean? = null,
    val desktopMode: Boolean? = null,
    val userAgent: String? = null,
    val textSize: Int? = null,
    val popups: Boolean? = null,
    val pageRedirection: Boolean? = null,
    val openApp: Boolean? = null,
    val goBackWithoutReloading: Boolean? = null,
    val location: Boolean? = null,
    val camera: Boolean? = null,
    val microphone: Boolean? = null,
    val clipboard: Boolean? = null,
    val adBlock: Boolean? = null,
    val autoTranslate: Boolean? = null,
    val enabled: Boolean = true
) {
    fun toJson(): String {
        val obj = JSONObject()
        javascript?.let { obj.put("javascript", it) }
        cookies?.let { obj.put("cookies", it) }
        images?.let { obj.put("images", it) }
        desktopMode?.let { obj.put("desktopMode", it) }
        userAgent?.let { obj.put("userAgent", it) }
        textSize?.let { obj.put("textSize", it) }
        popups?.let { obj.put("popups", it) }
        pageRedirection?.let { obj.put("pageRedirection", it) }
        openApp?.let { obj.put("openApp", it) }
        goBackWithoutReloading?.let { obj.put("goBackWithoutReloading", it) }
        location?.let { obj.put("location", it) }
        camera?.let { obj.put("camera", it) }
        microphone?.let { obj.put("microphone", it) }
        clipboard?.let { obj.put("clipboard", it) }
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
                cookies = obj.optBooleanOrNull("cookies"),
                images = obj.optBooleanOrNull("images"),
                desktopMode = obj.optBooleanOrNull("desktopMode"),
                userAgent = obj.optStringOrNull("userAgent"),
                textSize = obj.optIntOrNull("textSize"),
                popups = obj.optBooleanOrNull("popups"),
                pageRedirection = obj.optBooleanOrNull("pageRedirection"),
                openApp = obj.optBooleanOrNull("openApp"),
                goBackWithoutReloading = obj.optBooleanOrNull("goBackWithoutReloading"),
                location = obj.optBooleanOrNull("location"),
                camera = obj.optBooleanOrNull("camera"),
                microphone = obj.optBooleanOrNull("microphone"),
                clipboard = obj.optBooleanOrNull("clipboard"),
                adBlock = obj.optBooleanOrNull("adBlock"),
                autoTranslate = obj.optBooleanOrNull("autoTranslate"),
                enabled = obj.optBoolean("enabled", true)
            )
        }

        private fun JSONObject.optBooleanOrNull(key: String): Boolean? =
            if (has(key) && !isNull(key)) getBoolean(key) else null

        private fun JSONObject.optIntOrNull(key: String): Int? =
            if (has(key) && !isNull(key)) getInt(key) else null

        private fun JSONObject.optStringOrNull(key: String): String? =
            if (has(key) && !isNull(key)) getString(key) else null
    }
}
