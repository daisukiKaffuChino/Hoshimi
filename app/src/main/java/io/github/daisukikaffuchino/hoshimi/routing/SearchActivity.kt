package io.github.daisukikaffuchino.hoshimi.routing

import android.app.SearchManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/**
 * Transparent exported entry handling ACTION_PROCESS_TEXT and ACTION_WEB_SEARCH.
 * Allows only direct http(s) URLs; all other input is treated strictly as a search query.
 */
@AndroidEntryPoint
class SearchActivity : ComponentActivity() {

    @Inject
    lateinit var preferences: BrowserPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dispatchSearch(intent)
        finish()
    }

    private fun dispatchSearch(incoming: Intent?) {
        val rawQuery = when (incoming?.action) {
            Intent.ACTION_PROCESS_TEXT -> {
                incoming.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString().orEmpty()
            }

            Intent.ACTION_WEB_SEARCH -> {
                incoming.getStringExtra(SearchManager.QUERY).orEmpty()
            }

            else -> {
                incoming?.getStringExtra(SearchManager.QUERY)
                    ?: incoming?.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
                    ?: ""
            }
        }.trim()

        val targetIntent = if (rawQuery.isNotEmpty()) {
            val url = if (
                rawQuery.startsWith("http://", ignoreCase = true) ||
                rawQuery.startsWith("https://", ignoreCase = true)
            ) {
                rawQuery
            } else {
                val template = readSearchTemplateSafely()
                NavigationInputResolver.formatSearchUrl(rawQuery, template)
            }
            ShellIntents.openUrl(
                context = this,
                url = url,
                newTab = true,
                source = incoming?.action ?: "search"
            )
        } else {
            ShellIntents.focusSearch(this, source = "search_empty")
        }
        startActivity(targetIntent)
    }

    private fun readSearchTemplateSafely(): String = runBlocking {
        withTimeoutOrNull(250L) {
            preferences.settingsFlow.first().defaultSearchEngineUrl
        } ?: NavigationInputResolver.DEFAULT_SEARCH_TEMPLATE
    }
}
