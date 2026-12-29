package io.github.daisukikaffuchino.hoshimi.routing

import android.content.Context
import android.content.Intent
import io.github.daisukikaffuchino.hoshimi.shell.ShellActivity
import java.security.SecureRandom
import java.util.Base64

/**
 * Explicit Intent factory for all navigation entering [ShellActivity].
 * Attaches a process-scoped 128-bit secret token so [ShellActivity] can distinguish
 * trusted internal callers from untrusted third-party apps.
 */
object ShellIntents {
    const val ACTION_OPEN_URL = "io.github.daisukikaffuchino.hoshimi.action.OPEN_URL"
    const val ACTION_FOCUS_SEARCH = "io.github.daisukikaffuchino.hoshimi.action.FOCUS_SEARCH"
    const val ACTION_SCAN = "io.github.daisukikaffuchino.hoshimi.action.SCAN"
    const val ACTION_OPEN_TABS = "io.github.daisukikaffuchino.hoshimi.action.OPEN_TABS"
    const val ACTION_OPEN_LIBRARY = "io.github.daisukikaffuchino.hoshimi.action.OPEN_LIBRARY"
    const val ACTION_OPEN_SETTINGS = "io.github.daisukikaffuchino.hoshimi.action.OPEN_SETTINGS"
    const val ACTION_OPEN_SITE_SETTINGS = "io.github.daisukikaffuchino.hoshimi.action.OPEN_SITE_SETTINGS"
    const val ACTION_OPEN_DOWNLOADS = "io.github.daisukikaffuchino.hoshimi.action.OPEN_DOWNLOADS"
    const val ACTION_ENQUEUE_DOWNLOAD = "io.github.daisukikaffuchino.hoshimi.action.ENQUEUE_DOWNLOAD"
    const val ACTION_OPEN_ADBLOCK = "io.github.daisukikaffuchino.hoshimi.action.OPEN_ADBLOCK"
    const val ACTION_START_AD_MARKING = "io.github.daisukikaffuchino.hoshimi.action.START_AD_MARKING"
    const val ACTION_OPEN_USERSCRIPTS = "io.github.daisukikaffuchino.hoshimi.action.OPEN_USERSCRIPTS"
    const val ACTION_OPEN_VAULT = "io.github.daisukikaffuchino.hoshimi.action.OPEN_VAULT"
    const val ACTION_TOGGLE_READ_MODE = "io.github.daisukikaffuchino.hoshimi.action.TOGGLE_READ_MODE"
    const val ACTION_OPEN_FIND = "io.github.daisukikaffuchino.hoshimi.action.OPEN_FIND"
    const val ACTION_OPEN_BACKUP = "io.github.daisukikaffuchino.hoshimi.action.OPEN_BACKUP"
    const val ACTION_OPEN_AI = "io.github.daisukikaffuchino.hoshimi.action.OPEN_AI"

    const val EXTRA_URL = "io.github.daisukikaffuchino.hoshimi.extra.URL"
    const val EXTRA_NEW_TAB = "io.github.daisukikaffuchino.hoshimi.extra.NEW_TAB"
    const val EXTRA_INCOGNITO = "io.github.daisukikaffuchino.hoshimi.extra.INCOGNITO"
    const val EXTRA_SOURCE = "io.github.daisukikaffuchino.hoshimi.extra.SOURCE"
    const val EXTRA_EXTERNAL_CALLER = "io.github.daisukikaffuchino.hoshimi.extra.EXTERNAL_CALLER"
    const val EXTRA_LIBRARY_PAGE = "io.github.daisukikaffuchino.hoshimi.extra.LIBRARY_PAGE"
    const val EXTRA_INTERNAL_TOKEN = "io.github.daisukikaffuchino.hoshimi.extra.INTERNAL_TOKEN"

    private val internalToken: String by lazy {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun tagInternal(intent: Intent): Intent = intent.apply {
        putExtra(EXTRA_INTERNAL_TOKEN, internalToken)
    }

    fun isInternalIntent(intent: Intent?): Boolean {
        val provided = intent?.getStringExtra(EXTRA_INTERNAL_TOKEN) ?: return false
        if (provided.length != internalToken.length) return false
        var diff = 0
        for (i in provided.indices) {
            diff = diff or (provided[i].code xor internalToken[i].code)
        }
        return diff == 0
    }

    fun openUrl(
        context: Context,
        url: String,
        newTab: Boolean = false,
        incognito: Boolean = false,
        source: String? = null,
        externalCaller: Boolean = false
    ): Intent = tagInternal(
        Intent(context, ShellActivity::class.java).apply {
            action = ACTION_OPEN_URL
            putExtra(EXTRA_URL, url)
            putExtra(EXTRA_NEW_TAB, newTab)
            putExtra(EXTRA_INCOGNITO, incognito)
            if (externalCaller) {
                putExtra(EXTRA_EXTERNAL_CALLER, true)
            }
            if (!source.isNullOrBlank()) {
                putExtra(EXTRA_SOURCE, source)
            }
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
    )

    fun focusSearch(context: Context, source: String? = null): Intent =
        tagInternal(
            Intent(context, ShellActivity::class.java).apply {
                action = ACTION_FOCUS_SEARCH
                if (!source.isNullOrBlank()) {
                    putExtra(EXTRA_SOURCE, source)
                }
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
        )

    fun openScanner(context: Context, source: String? = null): Intent =
        tagInternal(
            Intent(context, ShellActivity::class.java).apply {
                action = ACTION_SCAN
                if (!source.isNullOrBlank()) {
                    putExtra(EXTRA_SOURCE, source)
                }
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
        )
}
