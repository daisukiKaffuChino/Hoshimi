package io.github.daisukikaffuchino.hoshimi.routing

import android.content.Intent
import android.nfc.NfcAdapter
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.browser.customtabs.CustomTabsIntent
import io.github.daisukikaffuchino.hoshimi.customtabs.CustomTabActivity
import io.github.daisukikaffuchino.hoshimi.internal.InternalPageRoutes
import io.github.daisukikaffuchino.hoshimi.library.LibraryActivity

/**
 * Transparent exported entry trampoline receiving external VIEW / SEND / NDEF intents.
 * Strictly sanitizes external schemes to prevent javascript:/file:/internal-FileProvider abuse,
 * reading routing preferences synchronously from [RoutingFastPrefsCache] with zero main-thread stalls.
 */
class TrampolineActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dispatchToShell(intent)
        finish()
    }

    private fun dispatchToShell(incoming: Intent?) {
        val routingConfig = RoutingFastPrefsCache.read(this)
        if (!routingConfig.disableCustomTabs && CustomTabActivity.isCustomTabIntent(incoming)) {
            val url = incoming?.dataString.orEmpty().trim()
            if (url.isHttpOrHttpsUrl()) {
                val color = if (incoming?.hasExtra(CustomTabsIntent.EXTRA_TOOLBAR_COLOR) == true) {
                    incoming.getIntExtra(CustomTabsIntent.EXTRA_TOOLBAR_COLOR, 0)
                } else {
                    null
                }
                startActivity(CustomTabActivity.createIntent(this, url, color))
                return
            }
        }

        val searchTemplate = routingConfig.defaultSearchEngineUrl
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
                    dataString.isHttpOrHttpsUrl() -> dataString
                    dataString.equals(InternalPageRoutes.VIRTUAL_HOME, ignoreCase = true) ->
                        InternalPageRoutes.resolveVirtualToAssetUrl(dataString)
                    dataString.equals(InternalPageRoutes.VIRTUAL_BOOKMARKS, ignoreCase = true) -> {
                        startActivity(
                            LibraryActivity.createIntent(this, LibraryActivity.PAGE_BOOKMARKS)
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
                if (shared.isNotEmpty()) {
                    NavigationInputResolver.resolveSharedText(shared, searchTemplate)
                } else {
                    ""
                }
            }

            else -> {
                val dataString = incoming?.dataString.orEmpty().trim()
                if (dataString.isHttpOrHttpsUrl()) dataString else ""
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
}
