package io.github.daisukikaffuchino.hoshimi.tabs

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.core.content.edit
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

interface IncognitoProfileBackend {
    fun isMultiProfileSupported(): Boolean
    fun ensureProfileExists(name: String)
    fun bindProfile(webView: WebView, name: String)
    fun deleteProfile(name: String): Boolean
    fun getCookieManager(name: String): CookieManager? = null
}

interface IncognitoDirtyFlagStore {
    fun isDirty(): Boolean
    fun setDirty(dirty: Boolean)
}

class SharedPrefsIncognitoDirtyFlagStore(context: Context) : IncognitoDirtyFlagStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun isDirty(): Boolean = prefs.getBoolean(KEY_DIRTY, true)

    @SuppressLint("ApplySharedPref")
    override fun setDirty(dirty: Boolean) {
        prefs.edit(commit = true) { putBoolean(KEY_DIRTY, dirty) }
    }

    companion object {
        private const val PREFS_NAME = "hoshimi_incognito_state"
        private const val KEY_DIRTY = "incognito_profile_dirty"
    }
}

class AndroidXIncognitoProfileBackend : IncognitoProfileBackend {
    override fun isMultiProfileSupported(): Boolean =
        WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

    @SuppressLint("RequiresFeature")
    override fun ensureProfileExists(name: String) {
        ProfileStore.getInstance().getOrCreateProfile(name)
    }

    @SuppressLint("RequiresFeature")
    override fun bindProfile(webView: WebView, name: String) {
        WebViewCompat.setProfile(webView, name)
    }

    @SuppressLint("RequiresFeature")
    override fun deleteProfile(name: String): Boolean =
        ProfileStore.getInstance().deleteProfile(name)

    @SuppressLint("RequiresFeature")
    override fun getCookieManager(name: String): CookieManager? =
        runCatching { ProfileStore.getInstance().getProfile(name)?.cookieManager }.getOrNull()
}

/**
 * Manages the isolated `"incognito"` WebView Multi-Profile lifecycle.
 *
 * - Supported WebView: attaches every incognito WebView to Profile `"incognito"` before first load
 *   and calls `deleteProfile("incognito")` once the last incognito WebView is destroyed.
 * - Tracks a lightweight dirty flag so cold starts only invoke `ProfileStore` on the main thread
 *   when a previous session actually created an incognito profile (avoiding unnecessary Chromium
 *   engine pre-warm on non-incognito launches).
 * - Legacy WebView without `MULTI_PROFILE`: degrades gracefully to non-persistent mode (no history,
 *   no saved tabs, no form data) and surfaces `isMultiProfileSupported == false` for the UI notice.
 */
class IncognitoProfileManager(
    private val backend: IncognitoProfileBackend = AndroidXIncognitoProfileBackend(),
    private val dirtyFlagStore: IncognitoDirtyFlagStore? = null
) {
    val isMultiProfileSupported: Boolean
        get() = backend.isMultiProfileSupported()

    private var profileActive: Boolean = false

    fun attachIncognitoProfile(webView: WebView): Boolean {
        if (!isMultiProfileSupported) return false
        return runCatching {
            dirtyFlagStore?.setDirty(true)
            backend.ensureProfileExists(INCOGNITO_PROFILE_NAME)
            backend.bindProfile(webView, INCOGNITO_PROFILE_NAME)
            profileActive = true
            true
        }.getOrDefault(false)
    }

    fun markProfileActive() {
        if (isMultiProfileSupported) {
            profileActive = true
        }
    }

    /**
     * Must be invoked AFTER all live WebViews attached to `"incognito"` have been destroyed.
     */
    fun destroyProfileIfNoIncognitoTabs(remainingIncognitoTabCount: Int): Boolean {
        if (remainingIncognitoTabCount > 0) return false
        if (!isMultiProfileSupported || !profileActive) {
            profileActive = false
            return false
        }
        profileActive = false
        val result = runCatching { backend.deleteProfile(INCOGNITO_PROFILE_NAME) }
        if (result.isSuccess) {
            dirtyFlagStore?.setDirty(false)
        }
        return result.getOrDefault(false)
    }

    fun getCookieManager(): CookieManager? {
        if (!isMultiProfileSupported || !profileActive) return null
        return runCatching { backend.getCookieManager(INCOGNITO_PROFILE_NAME) }.getOrNull()
    }

    /**
     * Must be called on the UI thread before any incognito WebView is created.
     * Checks [dirtyFlagStore] BEFORE querying WebView features so clean launches stay zero-cost.
     */
    fun deleteStaleProfileIfNeeded(): Boolean {
        if (dirtyFlagStore != null && !dirtyFlagStore.isDirty()) return false
        return forceDeleteStaleProfile()
    }

    fun forceDeleteStaleProfile(): Boolean {
        if (!isMultiProfileSupported) return false
        profileActive = false
        val result = runCatching { backend.deleteProfile(INCOGNITO_PROFILE_NAME) }
        if (result.isSuccess) {
            dirtyFlagStore?.setDirty(false)
        }
        return result.getOrDefault(false)
    }

    companion object {
        const val INCOGNITO_PROFILE_NAME = "incognito"

        fun createDefault(context: Context): IncognitoProfileManager =
            IncognitoProfileManager(dirtyFlagStore = SharedPrefsIncognitoDirtyFlagStore(context))
    }
}
