package io.github.daisukikaffuchino.hoshimi.data.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

data class BrowserSettingsSnapshot(
    val adBlockEnabled: Boolean = true,
    val javascriptEnabled: Boolean = true,
    val cookiePolicy: Int = COOKIE_ALLOW_ALL,
    val imageLoadMode: Int = IMAGE_MODE_ALL,
    val desktopMode: Boolean = false,
    val textZoomPercent: Int = 100,
    val defaultSearchEngineUrl: String = DEFAULT_SEARCH_ENGINE_URL,
    val customProxySpec: String = "",
    val downloadTreeUri: String = "",
    val readAloudSpeed: Float = 1.0f,
    val cleanExitMarker: Boolean = true,
    val userAgentMode: String = UA_DEFAULT,
    val customUserAgent: String = "",
    val desktopUserAgentMode: String = DESKTOP_UA_LINUX_CHROME,
    val customDesktopUserAgent: String = "",
    val nightMode: Int = NIGHT_FOLLOW_SYSTEM,
    val forceWebDark: Boolean = false,
    val webOverlayAlpha: Int = 0,
    val homePageMode: String = HOME_DEFAULT,
    val customHomePageUrl: String = "",
    val searchSuggestionsMask: Int = SUGGEST_ALL,
    val screenOrientationMode: Int = ORIENTATION_AUTO,
    val clearOnExitMask: Int = 0,
    val startupRestoreMode: Int = RESTORE_ASK,
    val showUndoCloseTabToast: Boolean = false,
    val doNotTrack: Boolean = true,
    val disableWebRtc: Boolean = false,
    val globalPrivacyControl: Boolean = false,
    val forceZoom: Boolean = false,
    val autoShowSniffButton: Boolean = false,
    val webDebuggingEnabled: Boolean = false,
    val disableCustomTabs: Boolean = false,
    val ignoreSslErrors: Boolean = false,
    val userScriptsEnabled: Boolean = true,
    val themeColorId: String = "seitai",
    val videoGestureMask: Int = VIDEO_GESTURE_ALL,
    val videoFullscreenOrientation: Int = VIDEO_ORIENT_AUTO,
    val translateTargetLang: String = TRANSLATE_LANG_ZH_CN,
    val translateProvider: String = TRANSLATE_PROVIDER_MICROSOFT,
    val translateDisplayMode: Int = TRANSLATE_MODE_ONLY,
    val caiyunTranslateToken: String = "",
    val promptSavePassword: Boolean = true,
    val neverSavePasswordDomains: Set<String> = emptySet(),
    val adBlockBuiltInEnabled: Boolean = true,
    val adBlockAutoUpdateDays: Int = 3,
    val adBlockLastAutoSyncMs: Long = 0L,
    val adBlockTotalBlockedCount: Long = 0L,
    val adBlockTotalSavedBytes: Long = 0L,
    val readModeTheme: String = READ_MODE_THEME_AUTO,
    val readModeFontSize: Int = 18,
    val readModeLineHeight: Float = 1.75f,
    val readModeCustomCss: String = "",
    val volumeKeyPageScroll: Boolean = false,
    val aiSystemPrompt: String = ""
) {
    companion object {
        const val DEFAULT_SEARCH_ENGINE_URL = "https://www.bing.com/search?q=%s"

        const val COOKIE_ALLOW_ALL = 0
        const val COOKIE_BLOCK_THIRD_PARTY = 1
        const val COOKIE_BLOCK_ALL = 2

        const val UA_DEFAULT = "default"
        const val UA_ANDROID = "android"
        const val UA_ANDROID_TABLET = "android_tablet"
        const val UA_IPHONE = "iphone"
        const val UA_IPAD = "ipad"
        const val UA_DESKTOP = "desktop"
        const val UA_MACOS = "macos"
        const val UA_WINDOWS_IE = "windows_ie"
        const val UA_CUSTOM = "custom"

        const val DESKTOP_UA_LINUX_CHROME = "linux_chrome"
        const val DESKTOP_UA_WINDOWS_CHROME = "windows_chrome"
        const val DESKTOP_UA_MACOS_SAFARI = "macos_safari"
        const val DESKTOP_UA_WINDOWS_IE = "windows_ie"
        const val DESKTOP_UA_CUSTOM = "custom"

        const val NIGHT_FOLLOW_SYSTEM = 0
        const val NIGHT_LIGHT = 1
        const val NIGHT_DARK = 2

        const val IMAGE_MODE_ALL = 0
        const val IMAGE_MODE_NONE = 1
        const val IMAGE_MODE_WIFI_ONLY = 2

        const val HOME_DEFAULT = "default"
        const val HOME_BLANK = "blank"
        const val HOME_CUSTOM = "custom"

        const val SUGGEST_TABS = 1 shl 0
        const val SUGGEST_BOOKMARKS = 1 shl 1
        const val SUGGEST_HISTORY = 1 shl 2
        const val SUGGEST_ENGINE = 1 shl 3
        const val SUGGEST_ALL = SUGGEST_TABS or SUGGEST_BOOKMARKS or SUGGEST_HISTORY or SUGGEST_ENGINE

        const val ORIENTATION_AUTO = 0
        const val ORIENTATION_PORTRAIT = 1
        const val ORIENTATION_LANDSCAPE = 2

        const val CLEAR_CACHE = 1 shl 0
        const val CLEAR_COOKIES = 1 shl 1
        const val CLEAR_STORAGE = 1 shl 2
        const val CLEAR_HISTORY = 1 shl 3
        const val CLEAR_PASSWORDS = 1 shl 4
        const val CLEAR_FAVICONS = 1 shl 5
        const val CLEAR_SEARCH_HISTORY = 1 shl 6

        const val RESTORE_DISABLED = 0
        const val RESTORE_ALWAYS = 1
        const val RESTORE_ASK = 2

        const val VIDEO_GESTURE_SEEK = 1 shl 0
        const val VIDEO_GESTURE_BRIGHTNESS = 1 shl 1
        const val VIDEO_GESTURE_VOLUME = 1 shl 2
        const val VIDEO_GESTURE_HOLD_SPEED = 1 shl 3
        const val VIDEO_GESTURE_ALL =
            VIDEO_GESTURE_SEEK or VIDEO_GESTURE_BRIGHTNESS or VIDEO_GESTURE_VOLUME or VIDEO_GESTURE_HOLD_SPEED

        const val VIDEO_ORIENT_AUTO = 0
        const val VIDEO_ORIENT_LANDSCAPE = 1
        const val VIDEO_ORIENT_PORTRAIT = 2

        const val TRANSLATE_LANG_ZH_CN = "zh-CN"
        const val TRANSLATE_PROVIDER_MICROSOFT = "edge"
        const val TRANSLATE_PROVIDER_CAIYUN = "caiyun"
        const val TRANSLATE_PROVIDER_GOOGLE = "google"
        const val TRANSLATE_MODE_ONLY = 0
        const val TRANSLATE_MODE_BILINGUAL = 1

        const val READ_MODE_THEME_AUTO = "auto"
        const val READ_MODE_THEME_PAPER = "paper"
        const val READ_MODE_THEME_SEPIA = "sepia"
        const val READ_MODE_THEME_NIGHT = "night"
    }
}

@Singleton
class BrowserPreferences @Inject constructor(
    private val dataStore: DataStore<Preferences>
) {
    val settingsFlow: Flow<BrowserSettingsSnapshot> = dataStore.data.map { prefs ->
        val resolvedImageMode = prefs[KEY_IMAGE_LOAD_MODE] ?: BrowserSettingsSnapshot.IMAGE_MODE_ALL
        val resolvedCookiePolicy = prefs[KEY_COOKIE_POLICY] ?: BrowserSettingsSnapshot.COOKIE_ALLOW_ALL
        BrowserSettingsSnapshot(
            adBlockEnabled = prefs[KEY_ADBLOCK_ENABLED] ?: true,
            javascriptEnabled = prefs[KEY_JAVASCRIPT_ENABLED] ?: true,
            cookiePolicy = resolvedCookiePolicy.coerceIn(
                BrowserSettingsSnapshot.COOKIE_ALLOW_ALL,
                BrowserSettingsSnapshot.COOKIE_BLOCK_ALL
            ),
            imageLoadMode = resolvedImageMode.coerceIn(
                BrowserSettingsSnapshot.IMAGE_MODE_ALL,
                BrowserSettingsSnapshot.IMAGE_MODE_WIFI_ONLY
            ),
            desktopMode = prefs[KEY_DESKTOP_MODE] ?: false,
            textZoomPercent = prefs[KEY_TEXT_ZOOM_PERCENT] ?: 100,
            defaultSearchEngineUrl = prefs[KEY_SEARCH_ENGINE_URL]
                ?: BrowserSettingsSnapshot.DEFAULT_SEARCH_ENGINE_URL,
            customProxySpec = prefs[KEY_CUSTOM_PROXY_SPEC] ?: "",
            downloadTreeUri = prefs[KEY_DOWNLOAD_TREE_URI] ?: "",
            readAloudSpeed = prefs[KEY_READ_ALOUD_SPEED] ?: 1.0f,
            cleanExitMarker = prefs[KEY_CLEAN_EXIT_MARKER] ?: true,
            userAgentMode = prefs[KEY_UA_MODE] ?: BrowserSettingsSnapshot.UA_DEFAULT,
            customUserAgent = prefs[KEY_CUSTOM_UA] ?: "",
            desktopUserAgentMode = prefs[KEY_DESKTOP_UA_MODE]
                ?: BrowserSettingsSnapshot.DESKTOP_UA_LINUX_CHROME,
            customDesktopUserAgent = prefs[KEY_CUSTOM_DESKTOP_UA] ?: "",
            nightMode = prefs[KEY_NIGHT_MODE] ?: BrowserSettingsSnapshot.NIGHT_FOLLOW_SYSTEM,
            forceWebDark = prefs[KEY_FORCE_WEB_DARK] ?: false,
            webOverlayAlpha = (prefs[KEY_WEB_OVERLAY_ALPHA] ?: 0).coerceIn(0, 70),
            homePageMode = prefs[KEY_HOME_MODE] ?: BrowserSettingsSnapshot.HOME_DEFAULT,
            customHomePageUrl = prefs[KEY_CUSTOM_HOME_URL] ?: "",
            searchSuggestionsMask = prefs[KEY_SEARCH_SUGGEST_MASK] ?: BrowserSettingsSnapshot.SUGGEST_ALL,
            screenOrientationMode = prefs[KEY_SCREEN_ORIENTATION] ?: BrowserSettingsSnapshot.ORIENTATION_AUTO,
            clearOnExitMask = prefs[KEY_CLEAR_ON_EXIT_MASK] ?: 0,
            startupRestoreMode = prefs[KEY_STARTUP_RESTORE_MODE] ?: BrowserSettingsSnapshot.RESTORE_ASK,
            showUndoCloseTabToast = prefs[KEY_UNDO_CLOSE_TAB_TOAST] ?: false,
            doNotTrack = prefs[KEY_DNT] ?: true,
            disableWebRtc = prefs[KEY_DISABLE_WEBRTC] ?: false,
            globalPrivacyControl = prefs[KEY_GPC] ?: false,
            forceZoom = prefs[KEY_FORCE_ZOOM] ?: false,
            autoShowSniffButton = prefs[KEY_AUTO_SHOW_SNIFF] ?: false,
            webDebuggingEnabled = prefs[KEY_WEB_DEBUGGING] ?: false,
            disableCustomTabs = prefs[KEY_DISABLE_CUSTOM_TABS] ?: false,
            ignoreSslErrors = prefs[KEY_IGNORE_SSL_ERRORS] ?: false,
            userScriptsEnabled = prefs[KEY_USERSCRIPTS_ENABLED] ?: true,
            themeColorId = prefs[KEY_THEME_COLOR_ID] ?: "seitai",
            videoGestureMask = prefs[KEY_VIDEO_GESTURE_MASK] ?: BrowserSettingsSnapshot.VIDEO_GESTURE_ALL,
            videoFullscreenOrientation = prefs[KEY_VIDEO_FULLSCREEN_ORIENTATION]
                ?: BrowserSettingsSnapshot.VIDEO_ORIENT_AUTO,
            translateTargetLang = prefs[KEY_TRANSLATE_TARGET_LANG]
                ?: BrowserSettingsSnapshot.TRANSLATE_LANG_ZH_CN,
            translateProvider = prefs[KEY_TRANSLATE_PROVIDER]
                ?: BrowserSettingsSnapshot.TRANSLATE_PROVIDER_MICROSOFT,
            translateDisplayMode = prefs[KEY_TRANSLATE_DISPLAY_MODE]
                ?: BrowserSettingsSnapshot.TRANSLATE_MODE_ONLY,
            caiyunTranslateToken = prefs[KEY_CAIYUN_TRANSLATE_TOKEN] ?: "",
            promptSavePassword = prefs[KEY_PROMPT_SAVE_PASSWORD] ?: true,
            neverSavePasswordDomains = prefs[KEY_NEVER_SAVE_PASS_DOMAINS] ?: emptySet(),
            adBlockBuiltInEnabled = prefs[KEY_ADBLOCK_BUILTIN_ENABLED] ?: true,
            adBlockAutoUpdateDays = (prefs[KEY_ADBLOCK_AUTO_UPDATE_DAYS] ?: 3).coerceIn(0, 30),
            adBlockLastAutoSyncMs = prefs[KEY_ADBLOCK_LAST_AUTO_SYNC_MS] ?: 0L,
            adBlockTotalBlockedCount = prefs[KEY_ADBLOCK_TOTAL_BLOCKED] ?: 0L,
            adBlockTotalSavedBytes = prefs[KEY_ADBLOCK_TOTAL_SAVED_BYTES] ?: 0L,
            readModeTheme = prefs[KEY_READ_MODE_THEME] ?: BrowserSettingsSnapshot.READ_MODE_THEME_AUTO,
            readModeFontSize = (prefs[KEY_READ_MODE_FONT_SIZE] ?: 18).coerceIn(13, 28),
            readModeLineHeight = (prefs[KEY_READ_MODE_LINE_HEIGHT] ?: 1.75f).coerceIn(1.2f, 2.6f),
            readModeCustomCss = prefs[KEY_READ_MODE_CUSTOM_CSS] ?: "",
            volumeKeyPageScroll = prefs[KEY_VOLUME_KEY_PAGE_SCROLL] ?: false,
            aiSystemPrompt = prefs[KEY_AI_SYSTEM_PROMPT] ?: ""
        )
    }

    private suspend fun <T> setPref(key: androidx.datastore.preferences.core.Preferences.Key<T>, value: T) {
        dataStore.edit { it[key] = value }
    }

    suspend fun setAdBlockEnabled(enabled: Boolean) = setPref(KEY_ADBLOCK_ENABLED, enabled)

    suspend fun setJavascriptEnabled(enabled: Boolean) = setPref(KEY_JAVASCRIPT_ENABLED, enabled)

    suspend fun setCookiePolicy(policy: Int) = setPref(
        KEY_COOKIE_POLICY,
        policy.coerceIn(BrowserSettingsSnapshot.COOKIE_ALLOW_ALL, BrowserSettingsSnapshot.COOKIE_BLOCK_ALL)
    )

    suspend fun setImageLoadMode(mode: Int) = setPref(
        KEY_IMAGE_LOAD_MODE,
        mode.coerceIn(BrowserSettingsSnapshot.IMAGE_MODE_ALL, BrowserSettingsSnapshot.IMAGE_MODE_WIFI_ONLY)
    )

    suspend fun setDesktopMode(enabled: Boolean) = setPref(KEY_DESKTOP_MODE, enabled)

    suspend fun setTextZoomPercent(percent: Int) = setPref(KEY_TEXT_ZOOM_PERCENT, percent.coerceIn(50, 250))

    suspend fun setDefaultSearchEngineUrl(urlTemplate: String) = setPref(KEY_SEARCH_ENGINE_URL, urlTemplate)

    suspend fun setCustomProxySpec(proxySpec: String) = setPref(KEY_CUSTOM_PROXY_SPEC, proxySpec.trim())

    suspend fun setDownloadTreeUri(treeUri: String) = setPref(KEY_DOWNLOAD_TREE_URI, treeUri.trim())

    suspend fun setReadAloudSpeed(speed: Float) = setPref(KEY_READ_ALOUD_SPEED, speed.coerceIn(0.5f, 2.5f))

    suspend fun setCleanExitMarker(clean: Boolean) = setPref(KEY_CLEAN_EXIT_MARKER, clean)

    suspend fun setUserAgentMode(mode: String) = setPref(KEY_UA_MODE, mode)

    suspend fun setCustomUserAgent(ua: String) = setPref(KEY_CUSTOM_UA, ua.trim())

    suspend fun setDesktopUserAgentMode(mode: String) = setPref(KEY_DESKTOP_UA_MODE, mode)

    suspend fun setCustomDesktopUserAgent(ua: String) = setPref(KEY_CUSTOM_DESKTOP_UA, ua.trim())

    suspend fun setNightMode(mode: Int) = setPref(KEY_NIGHT_MODE, mode)

    suspend fun setForceWebDark(enabled: Boolean) = setPref(KEY_FORCE_WEB_DARK, enabled)

    suspend fun setWebOverlayAlpha(percent: Int) = setPref(KEY_WEB_OVERLAY_ALPHA, percent.coerceIn(0, 70))

    suspend fun setHomePageMode(mode: String) = setPref(KEY_HOME_MODE, mode)

    suspend fun setCustomHomePageUrl(url: String) = setPref(KEY_CUSTOM_HOME_URL, url.trim())

    suspend fun setSearchSuggestionsMask(mask: Int) = setPref(KEY_SEARCH_SUGGEST_MASK, mask)

    suspend fun setScreenOrientationMode(mode: Int) = setPref(KEY_SCREEN_ORIENTATION, mode)

    suspend fun setClearOnExitMask(mask: Int) = setPref(KEY_CLEAR_ON_EXIT_MASK, mask)

    suspend fun setStartupRestoreMode(mode: Int) = setPref(KEY_STARTUP_RESTORE_MODE, mode)

    suspend fun setShowUndoCloseTabToast(enabled: Boolean) = setPref(KEY_UNDO_CLOSE_TAB_TOAST, enabled)

    suspend fun setDoNotTrack(enabled: Boolean) = setPref(KEY_DNT, enabled)

    suspend fun setDisableWebRtc(enabled: Boolean) = setPref(KEY_DISABLE_WEBRTC, enabled)

    suspend fun setGlobalPrivacyControl(enabled: Boolean) = setPref(KEY_GPC, enabled)

    suspend fun setForceZoom(enabled: Boolean) = setPref(KEY_FORCE_ZOOM, enabled)

    suspend fun setAutoShowSniffButton(enabled: Boolean) = setPref(KEY_AUTO_SHOW_SNIFF, enabled)

    suspend fun setWebDebuggingEnabled(enabled: Boolean) = setPref(KEY_WEB_DEBUGGING, enabled)

    suspend fun setDisableCustomTabs(disabled: Boolean) = setPref(KEY_DISABLE_CUSTOM_TABS, disabled)

    suspend fun setIgnoreSslErrors(enabled: Boolean) = setPref(KEY_IGNORE_SSL_ERRORS, enabled)

    suspend fun setUserScriptsEnabled(enabled: Boolean) = setPref(KEY_USERSCRIPTS_ENABLED, enabled)

    suspend fun setThemeColorId(id: String) = setPref(KEY_THEME_COLOR_ID, id)

    suspend fun setVideoGestureMask(mask: Int) = setPref(KEY_VIDEO_GESTURE_MASK, mask)

    suspend fun setVideoFullscreenOrientation(mode: Int) = setPref(KEY_VIDEO_FULLSCREEN_ORIENTATION, mode)

    suspend fun setTranslateTargetLang(langId: String) = setPref(KEY_TRANSLATE_TARGET_LANG, langId)

    suspend fun setTranslateProvider(provider: String) = setPref(KEY_TRANSLATE_PROVIDER, provider)

    suspend fun setTranslateDisplayMode(mode: Int) = setPref(KEY_TRANSLATE_DISPLAY_MODE, mode)

    suspend fun setCaiyunTranslateToken(token: String) = setPref(KEY_CAIYUN_TRANSLATE_TOKEN, token.trim())

    suspend fun setPromptSavePassword(enabled: Boolean) = setPref(KEY_PROMPT_SAVE_PASSWORD, enabled)

    suspend fun addNeverSavePasswordDomain(rawDomain: String) {
        val domain = rawDomain.trim().lowercase()
        if (domain.isEmpty()) return
        dataStore.edit { prefs ->
            val next = HashSet(prefs[KEY_NEVER_SAVE_PASS_DOMAINS].orEmpty())
            next.add(domain)
            prefs[KEY_NEVER_SAVE_PASS_DOMAINS] = next
        }
    }

    suspend fun removeNeverSavePasswordDomain(rawDomain: String) {
        val domain = rawDomain.trim().lowercase()
        if (domain.isEmpty()) return
        dataStore.edit { prefs ->
            val next = HashSet(prefs[KEY_NEVER_SAVE_PASS_DOMAINS].orEmpty())
            next.remove(domain)
            prefs[KEY_NEVER_SAVE_PASS_DOMAINS] = next
        }
    }

    suspend fun setAdBlockBuiltInEnabled(enabled: Boolean) = setPref(KEY_ADBLOCK_BUILTIN_ENABLED, enabled)

    suspend fun setAdBlockAutoUpdateDays(days: Int) = setPref(KEY_ADBLOCK_AUTO_UPDATE_DAYS, days.coerceIn(0, 30))

    suspend fun setAdBlockLastAutoSyncMs(ts: Long) = setPref(KEY_ADBLOCK_LAST_AUTO_SYNC_MS, ts)

    suspend fun setReadModeTheme(theme: String) {
        val normalized = when (theme.lowercase()) {
            BrowserSettingsSnapshot.READ_MODE_THEME_PAPER,
            BrowserSettingsSnapshot.READ_MODE_THEME_SEPIA,
            BrowserSettingsSnapshot.READ_MODE_THEME_NIGHT,
            BrowserSettingsSnapshot.READ_MODE_THEME_AUTO -> theme.lowercase()
            else -> BrowserSettingsSnapshot.READ_MODE_THEME_AUTO
        }
        setPref(KEY_READ_MODE_THEME, normalized)
    }

    suspend fun setReadModeFontSize(size: Int) = setPref(KEY_READ_MODE_FONT_SIZE, size.coerceIn(13, 28))

    suspend fun setReadModeLineHeight(lineHeight: Float) =
        setPref(KEY_READ_MODE_LINE_HEIGHT, lineHeight.coerceIn(1.2f, 2.6f))

    suspend fun setReadModeCustomCss(css: String) = setPref(KEY_READ_MODE_CUSTOM_CSS, css.take(16_384))

    suspend fun setVolumeKeyPageScroll(enabled: Boolean) = setPref(KEY_VOLUME_KEY_PAGE_SCROLL, enabled)

    suspend fun setAiSystemPrompt(prompt: String) = setPref(KEY_AI_SYSTEM_PROMPT, prompt.trim().take(8_000))

    suspend fun incrementAdBlockStats(blockedDelta: Long, savedBytesDelta: Long) {
        if (blockedDelta <= 0L && savedBytesDelta <= 0L) return
        dataStore.edit { prefs ->
            if (blockedDelta > 0L) {
                prefs[KEY_ADBLOCK_TOTAL_BLOCKED] = (prefs[KEY_ADBLOCK_TOTAL_BLOCKED] ?: 0L) + blockedDelta
            }
            if (savedBytesDelta > 0L) {
                prefs[KEY_ADBLOCK_TOTAL_SAVED_BYTES] = (prefs[KEY_ADBLOCK_TOTAL_SAVED_BYTES] ?: 0L) + savedBytesDelta
            }
        }
    }

    suspend fun isBuiltInDevToolsSeeded(): Boolean =
        dataStore.data.first()[KEY_BUILTIN_DEVTOOLS_SEEDED] ?: false

    suspend fun markBuiltInDevToolsSeeded() = setPref(KEY_BUILTIN_DEVTOOLS_SEEDED, true)

    suspend fun isIncognitoCloseHintShown(): Boolean =
        dataStore.data.first()[KEY_INCOGNITO_CLOSE_HINT_SHOWN] ?: false

    suspend fun markIncognitoCloseHintShown() = setPref(KEY_INCOGNITO_CLOSE_HINT_SHOWN, true)

    suspend fun resetOneTimeHints() = setPref(KEY_INCOGNITO_CLOSE_HINT_SHOWN, false)

    /**
     * Serializes all user-facing DataStore entries into a typed JSON map so every current and
     * future preference key is preserved across encrypted ZIP backups without manual key lists.
     * Device-local session/URI/telemetry keys are excluded.
     */
    suspend fun exportBackupJson(): JSONObject {
        val prefs = dataStore.data.first()
        val root = JSONObject()
        prefs.asMap().entries
            .sortedBy { it.key.name }
            .forEach { (key, value) ->
                val name = key.name
                if (name in NON_BACKUP_KEY_NAMES) return@forEach
                val entry = when (value) {
                    is Boolean -> JSONObject().put("type", "bool").put("value", value)
                    is Int -> JSONObject().put("type", "int").put("value", value)
                    is Long -> JSONObject().put("type", "long").put("value", value)
                    is Float -> JSONObject().put("type", "float").put("value", value.toDouble())
                    is Double -> JSONObject().put("type", "double").put("value", value)
                    is String -> JSONObject().put("type", "string").put("value", value)
                    is Set<*> -> {
                        val strings = value.filterIsInstance<String>().sorted()
                        JSONObject().put("type", "string_set").put("value", JSONArray(strings))
                    }
                    else -> null
                }
                if (entry != null) {
                    root.put(name, entry)
                }
            }
        return root
    }

    /**
     * Restores all typed preference entries exported by [exportBackupJson] in a single atomic
     * DataStore transaction and returns the normalized [BrowserSettingsSnapshot].
     */
    suspend fun restoreBackupJson(json: JSONObject): BrowserSettingsSnapshot {
        dataStore.edit { mutablePrefs ->
            val keys = json.keys()
            while (keys.hasNext()) {
                val name = keys.next()
                if (name in NON_BACKUP_KEY_NAMES) continue
                val entry = json.optJSONObject(name) ?: continue
                when (entry.optString("type")) {
                    "bool" -> if (entry.has("value")) {
                        mutablePrefs[booleanPreferencesKey(name)] = entry.getBoolean("value")
                    }
                    "int" -> if (entry.has("value")) {
                        mutablePrefs[intPreferencesKey(name)] = entry.getInt("value")
                    }
                    "long" -> if (entry.has("value")) {
                        mutablePrefs[longPreferencesKey(name)] = entry.getLong("value")
                    }
                    "float" -> if (entry.has("value")) {
                        mutablePrefs[floatPreferencesKey(name)] = entry.getDouble("value").toFloat()
                    }
                    "double" -> if (entry.has("value")) {
                        mutablePrefs[doublePreferencesKey(name)] = entry.getDouble("value")
                    }
                    "string" -> if (entry.has("value")) {
                        mutablePrefs[stringPreferencesKey(name)] = entry.getString("value")
                    }
                    "string_set" -> {
                        val arr = entry.optJSONArray("value") ?: JSONArray()
                        val restoredSet = LinkedHashSet<String>(arr.length())
                        for (i in 0 until arr.length()) {
                            val item = arr.optString(i).trim()
                            if (item.isNotEmpty()) restoredSet += item
                        }
                        mutablePrefs[stringSetPreferencesKey(name)] = restoredSet
                    }
                }
            }
        }
        return settingsFlow.first()
    }

    companion object {
        const val DATASTORE_NAME = "hoshimi_prefs"
        private val NON_BACKUP_KEY_NAMES = setOf(
            "clean_exit_marker",
            "download_tree_uri",
            "builtin_devtools_seeded",
            "adblock_last_auto_sync_ms",
            "adblock_total_blocked",
            "adblock_total_saved_bytes"
        )
        private val KEY_ADBLOCK_ENABLED = booleanPreferencesKey("adblock_enabled")
        private val KEY_JAVASCRIPT_ENABLED = booleanPreferencesKey("javascript_enabled")
        private val KEY_COOKIE_POLICY = intPreferencesKey("cookie_policy")
        private val KEY_IMAGE_LOAD_MODE = intPreferencesKey("image_load_mode")
        private val KEY_DESKTOP_MODE = booleanPreferencesKey("desktop_mode")
        private val KEY_TEXT_ZOOM_PERCENT = intPreferencesKey("text_zoom_percent")
        private val KEY_SEARCH_ENGINE_URL = stringPreferencesKey("search_engine_url")
        private val KEY_CUSTOM_PROXY_SPEC = stringPreferencesKey("custom_proxy_spec")
        private val KEY_DOWNLOAD_TREE_URI = stringPreferencesKey("download_tree_uri")
        private val KEY_READ_ALOUD_SPEED = floatPreferencesKey("readaloudspeed")
        private val KEY_CLEAN_EXIT_MARKER = booleanPreferencesKey("clean_exit_marker")
        private val KEY_UA_MODE = stringPreferencesKey("ua_mode")
        private val KEY_CUSTOM_UA = stringPreferencesKey("custom_ua")
        private val KEY_DESKTOP_UA_MODE = stringPreferencesKey("desktop_ua_mode")
        private val KEY_CUSTOM_DESKTOP_UA = stringPreferencesKey("custom_desktop_ua")
        private val KEY_NIGHT_MODE = intPreferencesKey("night_mode")
        private val KEY_FORCE_WEB_DARK = booleanPreferencesKey("force_web_dark")
        private val KEY_WEB_OVERLAY_ALPHA = intPreferencesKey("web_overlay_alpha")
        private val KEY_HOME_MODE = stringPreferencesKey("home_mode")
        private val KEY_CUSTOM_HOME_URL = stringPreferencesKey("custom_home_url")
        private val KEY_SEARCH_SUGGEST_MASK = intPreferencesKey("search_suggest_mask")
        private val KEY_SCREEN_ORIENTATION = intPreferencesKey("screen_orientation")
        private val KEY_CLEAR_ON_EXIT_MASK = intPreferencesKey("clear_on_exit_mask")
        private val KEY_STARTUP_RESTORE_MODE = intPreferencesKey("startup_restore_mode")
        private val KEY_UNDO_CLOSE_TAB_TOAST = booleanPreferencesKey("undo_close_tab_toast")
        private val KEY_DNT = booleanPreferencesKey("dnt")
        private val KEY_DISABLE_WEBRTC = booleanPreferencesKey("disable_webrtc")
        private val KEY_GPC = booleanPreferencesKey("gpc")
        private val KEY_FORCE_ZOOM = booleanPreferencesKey("force_zoom")
        private val KEY_AUTO_SHOW_SNIFF = booleanPreferencesKey("auto_show_sniff")
        private val KEY_WEB_DEBUGGING = booleanPreferencesKey("web_debugging")
        private val KEY_DISABLE_CUSTOM_TABS = booleanPreferencesKey("disable_custom_tabs")
        private val KEY_IGNORE_SSL_ERRORS = booleanPreferencesKey("ignore_ssl_errors")
        private val KEY_USERSCRIPTS_ENABLED = booleanPreferencesKey("userscripts_enabled")
        private val KEY_THEME_COLOR_ID = stringPreferencesKey("theme_color_id")
        private val KEY_VIDEO_GESTURE_MASK = intPreferencesKey("video_gesture_mask")
        private val KEY_VIDEO_FULLSCREEN_ORIENTATION = intPreferencesKey("video_fullscreen_orientation")
        private val KEY_TRANSLATE_TARGET_LANG = stringPreferencesKey("translate_target_lang")
        private val KEY_TRANSLATE_PROVIDER = stringPreferencesKey("translate_provider")
        private val KEY_TRANSLATE_DISPLAY_MODE = intPreferencesKey("translate_display_mode")
        private val KEY_CAIYUN_TRANSLATE_TOKEN = stringPreferencesKey("caiyun_translate_token")
        private val KEY_BUILTIN_DEVTOOLS_SEEDED = booleanPreferencesKey("builtin_devtools_seeded")
        private val KEY_INCOGNITO_CLOSE_HINT_SHOWN = booleanPreferencesKey("incognito_close_hint_shown")
        private val KEY_PROMPT_SAVE_PASSWORD = booleanPreferencesKey("prompt_save_password")
        private val KEY_NEVER_SAVE_PASS_DOMAINS = stringSetPreferencesKey("never_save_pass_domains")
        private val KEY_ADBLOCK_BUILTIN_ENABLED = booleanPreferencesKey("adblock_builtin_enabled")
        private val KEY_ADBLOCK_AUTO_UPDATE_DAYS = intPreferencesKey("adblock_auto_update_days")
        private val KEY_ADBLOCK_LAST_AUTO_SYNC_MS = longPreferencesKey("adblock_last_auto_sync_ms")
        private val KEY_ADBLOCK_TOTAL_BLOCKED = longPreferencesKey("adblock_total_blocked")
        private val KEY_ADBLOCK_TOTAL_SAVED_BYTES = longPreferencesKey("adblock_total_saved_bytes")
        private val KEY_READ_MODE_THEME = stringPreferencesKey("read_mode_theme")
        private val KEY_READ_MODE_FONT_SIZE = intPreferencesKey("read_mode_font_size")
        private val KEY_READ_MODE_LINE_HEIGHT = floatPreferencesKey("read_mode_line_height")
        private val KEY_READ_MODE_CUSTOM_CSS = stringPreferencesKey("read_mode_custom_css")
        private val KEY_VOLUME_KEY_PAGE_SCROLL = booleanPreferencesKey("volume_key_page_scroll")
        private val KEY_AI_SYSTEM_PROMPT = stringPreferencesKey("ai_system_prompt")
    }
}
