package io.github.daisukikaffuchino.hoshimi.customtabs

import android.net.Uri
import android.os.Bundle
import androidx.browser.customtabs.CustomTabsService
import androidx.browser.customtabs.CustomTabsSessionToken
import java.util.concurrent.ConcurrentHashMap

/**
 * Lightweight AndroidX Custom Tabs connection service allowing third-party apps to
 * warm up Hoshimi and hint likely URLs before launching [CustomTabActivity].
 */
class CustomTabsConnectionService : CustomTabsService() {

    private val activeSessions = ConcurrentHashMap<CustomTabsSessionToken, Uri?>()

    override fun warmup(flags: Long): Boolean = true

    override fun newSession(sessionToken: CustomTabsSessionToken): Boolean {
        activeSessions[sessionToken] = null
        return true
    }

    override fun mayLaunchUrl(
        sessionToken: CustomTabsSessionToken,
        url: Uri?,
        extras: Bundle?,
        otherLikelyBundles: MutableList<Bundle>?
    ): Boolean {
        if (!activeSessions.containsKey(sessionToken)) return false
        activeSessions[sessionToken] = url
        return true
    }

    override fun extraCommand(commandName: String, args: Bundle?): Bundle? = null

    override fun updateVisuals(sessionToken: CustomTabsSessionToken, bundle: Bundle?): Boolean = true

    override fun requestPostMessageChannel(
        sessionToken: CustomTabsSessionToken,
        postMessageOrigin: Uri
    ): Boolean = false

    override fun postMessage(
        sessionToken: CustomTabsSessionToken,
        message: String,
        extras: Bundle?
    ): Int = RESULT_FAILURE_DISALLOWED

    override fun validateRelationship(
        sessionToken: CustomTabsSessionToken,
        relation: Int,
        origin: Uri,
        extras: Bundle?
    ): Boolean = false

    override fun receiveFile(
        sessionToken: CustomTabsSessionToken,
        uri: Uri,
        purpose: Int,
        extras: Bundle?
    ): Boolean = false

    override fun cleanUpSession(sessionToken: CustomTabsSessionToken): Boolean {
        activeSessions.remove(sessionToken)
        return super.cleanUpSession(sessionToken)
    }
}
