package io.github.daisukikaffuchino.hoshimi.tabs

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebView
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
 * - Legacy WebView without `MULTI_PROFILE`: degrades gracefully to non-persistent mode (no history,
 *   no saved tabs, no form data) and surfaces `isMultiProfileSupported == false` for the UI notice.
 */
class IncognitoProfileManager(
    private val backend: IncognitoProfileBackend = AndroidXIncognitoProfileBackend()
) {
    val isMultiProfileSupported: Boolean
        get() = backend.isMultiProfileSupported()

    private var profileActive: Boolean = false

    fun attachIncognitoProfile(webView: WebView): Boolean {
        if (!isMultiProfileSupported) return false
        return runCatching {
            backend.ensureProfileExists(INCOGNITO_PROFILE_NAME)
            backend.bindProfile(webView, INCOGNITO_PROFILE_NAME)
            profileActive = true
            true
        }.getOrDefault(false)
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
        return runCatching {
            backend.deleteProfile(INCOGNITO_PROFILE_NAME)
        }.getOrDefault(false)
    }

    fun getCookieManager(): CookieManager? {
        if (!isMultiProfileSupported || !profileActive) return null
        return runCatching { backend.getCookieManager(INCOGNITO_PROFILE_NAME) }.getOrNull()
    }

    fun forceDeleteStaleProfile(): Boolean {
        if (!isMultiProfileSupported) return false
        profileActive = false
        return runCatching {
            backend.deleteProfile(INCOGNITO_PROFILE_NAME)
        }.getOrDefault(false)
    }

    companion object {
        const val INCOGNITO_PROFILE_NAME = "incognito"
    }
}
