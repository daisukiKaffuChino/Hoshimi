package io.github.daisukikaffuchino.hoshimi.routing

import android.content.Intent
import android.nfc.NfcAdapter
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.browser.customtabs.CustomTabsIntent
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.customtabs.CustomTabActivity
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot
import io.github.daisukikaffuchino.hoshimi.internal.InternalPageRoutes
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/**
 * Transparent exported entry trampoline receiving external VIEW / SEND / NDEF intents.
 * Strictly sanitizes external schemes to prevent javascript:/file:/internal-FileProvider abuse.
 */
@AndroidEntryPoint
class TrampolineActivity : ComponentActivity() {

    @Inject
    lateinit var preferences: BrowserPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dispatchToShell(intent)
        finish()
    }

    private fun dispatchToShell(incoming: Intent?) {
        val snapshot = readSettingsSnapshotSafely()
        if (!snapshot.disableCustomTabs && CustomTabActivity.isCustomTabIntent(incoming)) {
            val url = incoming?.dataString.orEmpty().trim()
            if (isHttpOrHttps(url)) {
                val color = if (incoming?.hasExtra(CustomTabsIntent.EXTRA_TOOLBAR_COLOR) == true) {
                    incoming.getIntExtra(CustomTabsIntent.EXTRA_TOOLBAR_COLOR, 0)
                } else {
                    null
                }
                startActivity(CustomTabActivity.createIntent(this, url, color))
                return
            }
        }

        val searchTemplate = snapshot.defaultSearchEngineUrl
        val ownAuthority = "${packageName}.fileprovider"
        val incomingData = incoming?.data
        val isAllowedExternalContent =
            incoming?.action == Intent.ACTION_VIEW &&
                incomingData?.scheme.equals("content", ignoreCase = true) &&
                !incomingData?.authority.equals(ownAuthority, ignoreCase = true)

        val resolvedUrl = when (incoming?.action) {
            Intent.ACTION_VIEW,
            NfcAdapter.ACTION_NDEF_DISCOVERED -> {
                val dataString = incoming.dataString.orEmpty().trim()
                when {
                    isHttpOrHttps(dataString) -> dataString
                    dataString.equals(InternalPageRoutes.VIRTUAL_HOME, ignoreCase = true) ->
                        InternalPageRoutes.resolveVirtualToAssetUrl(dataString)
                    dataString.equals(InternalPageRoutes.VIRTUAL_BOOKMARKS, ignoreCase = true) -> {
                        startActivity(
                            io.github.daisukikaffuchino.hoshimi.library.LibraryActivity.createIntent(
                                this,
                                io.github.daisukikaffuchino.hoshimi.library.LibraryActivity.PAGE_BOOKMARKS
                            )
                        )
                        finish()
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
                        } else {
                            @Suppress("DEPRECATION")
                            overridePendingTransition(0, 0)
                        }
                        return
                    }
                    isAllowedExternalContent -> dataString
                    else -> ""
                }
            }

            Intent.ACTION_SEND -> {
                val shared = incoming.getStringExtra(Intent.EXTRA_TEXT).orEmpty().trim()
                val extracted = extractHttpUrl(shared)
                if (extracted != null) {
                    extracted
                } else if (shared.isNotEmpty()) {
                    NavigationInputResolver.formatSearchUrl(shared, searchTemplate)
                } else {
                    ""
                }
            }

            else -> {
                val dataString = incoming?.dataString.orEmpty().trim()
                if (isHttpOrHttps(dataString)) dataString else ""
            }
        }

        val targetIntent = if (resolvedUrl.isNotBlank()) {
            ShellIntents.openUrl(
                context = this,
                url = resolvedUrl,
                newTab = true,
                source = incoming?.action ?: "trampoline",
                externalCaller = true
            ).apply {
                if (isAllowedExternalContent && incomingData != null) {
                    data = incomingData
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
        } else {
            ShellIntents.focusSearch(this, source = "trampoline_empty")
        }
        startActivity(targetIntent)
    }

    private fun isHttpOrHttps(url: String): Boolean = url.isHttpOrHttpsUrl()

    private fun extractHttpUrl(text: String): String? {
        val match = HTTP_URL_REGEX.find(text) ?: return null
        return match.value.takeIf { isHttpOrHttps(it) }
    }

    private fun readSettingsSnapshotSafely(): BrowserSettingsSnapshot = runBlocking {
        withTimeoutOrNull(250L) {
            preferences.settingsFlow.first()
        } ?: BrowserSettingsSnapshot()
    }

    companion object {
        private val HTTP_URL_REGEX = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
    }
}
