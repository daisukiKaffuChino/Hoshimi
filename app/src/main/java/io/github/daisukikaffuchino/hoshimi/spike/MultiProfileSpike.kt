package io.github.daisukikaffuchino.hoshimi.spike

import android.annotation.SuppressLint
import android.webkit.WebView
import androidx.webkit.Profile
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

enum class IncognitoModeStrategy {
    MULTI_PROFILE,
    FALLBACK_NO_PERSISTENCE
}

interface MultiProfileBackend {
    fun isMultiProfileSupported(): Boolean
    fun getOrCreateProfile(name: String): String
    fun bindProfile(webView: WebView, profileName: String): String
    fun verifyCookieStoreIsolated(defaultProfileName: String, incognitoProfileName: String): Boolean
    fun deleteProfile(name: String): Boolean
}

class AndroidXMultiProfileBackend : MultiProfileBackend {
    override fun isMultiProfileSupported(): Boolean =
        WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

    @SuppressLint("RequiresFeature")
    override fun getOrCreateProfile(name: String): String =
        ProfileStore.getInstance().getOrCreateProfile(name).name

    @SuppressLint("RequiresFeature")
    override fun bindProfile(webView: WebView, profileName: String): String {
        WebViewCompat.setProfile(webView, profileName)
        return WebViewCompat.getProfile(webView).name
    }

    @SuppressLint("RequiresFeature")
    override fun verifyCookieStoreIsolated(
        defaultProfileName: String,
        incognitoProfileName: String
    ): Boolean {
        val store = ProfileStore.getInstance()
        val defaultProfile = store.getProfile(defaultProfileName)
        val incognitoProfile = store.getProfile(incognitoProfileName) ?: return false
        return defaultProfile == null ||
            defaultProfile.cookieManager !== incognitoProfile.cookieManager
    }

    @SuppressLint("RequiresFeature")
    override fun deleteProfile(name: String): Boolean =
        ProfileStore.getInstance().deleteProfile(name)
}

/**
 * Spike 1: Verifies `WebViewFeature.MULTI_PROFILE` incognito profile creation,
 * WebView binding, cookie-store isolation, deletion, and fallback when unsupported.
 */
class MultiProfileSpike(
    private val backend: MultiProfileBackend = AndroidXMultiProfileBackend()
) {
    fun resolveStrategy(): IncognitoModeStrategy =
        if (backend.isMultiProfileSupported()) {
            IncognitoModeStrategy.MULTI_PROFILE
        } else {
            IncognitoModeStrategy.FALLBACK_NO_PERSISTENCE
        }

    fun run(webViewFactory: () -> WebView): SpikeResult {
        val strategy = resolveStrategy()
        if (strategy == IncognitoModeStrategy.FALLBACK_NO_PERSISTENCE) {
            return SpikeResult(
                name = "Spike 1: Multi-Profile Incognito",
                passed = true,
                degraded = true,
                detail = "WebView does not support MULTI_PROFILE; fallback to no-history/no-tab-persistence mode."
            )
        }

        val webView = webViewFactory()
        return try {
            val createdName = backend.getOrCreateProfile(INCOGNITO_PROFILE_NAME)
            val boundName = backend.bindProfile(webView, INCOGNITO_PROFILE_NAME)
            val isolated = backend.verifyCookieStoreIsolated(
                Profile.DEFAULT_PROFILE_NAME,
                INCOGNITO_PROFILE_NAME
            )
            webView.destroy()
            val deleted = backend.deleteProfile(INCOGNITO_PROFILE_NAME)
            val ok = createdName == INCOGNITO_PROFILE_NAME &&
                boundName == INCOGNITO_PROFILE_NAME &&
                isolated
            SpikeResult(
                name = "Spike 1: Multi-Profile Incognito",
                passed = ok,
                detail = "created=$createdName, bound=$boundName, cookieIsolated=$isolated, deleted=$deleted"
            )
        } catch (t: Throwable) {
            runCatching { webView.destroy() }
            SpikeResult(
                name = "Spike 1: Multi-Profile Incognito",
                passed = false,
                detail = "Failed: ${t.javaClass.simpleName}: ${t.message}"
            )
        }
    }

    companion object {
        const val INCOGNITO_PROFILE_NAME = "incognito"
    }
}
