package io.github.daisukikaffuchino.hoshimi.routing

import android.app.SearchManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity

/**
 * Transparent exported entry handling ACTION_PROCESS_TEXT and ACTION_WEB_SEARCH.
 * Allows only direct http(s) URLs; all other input is treated strictly as a search query,
 * reading the search engine template synchronously from [RoutingFastPrefsCache].
 */
class SearchActivity : ComponentActivity() {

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
            val url = if (rawQuery.isHttpOrHttpsUrl()) {
                rawQuery
            } else {
                val template = RoutingFastPrefsCache.read(this).defaultSearchEngineUrl
                NavigationInputResolver.formatSearchUrl(rawQuery, template)
            }
            ShellIntents.openUrl(
                context = this,
                url = url,
                newTab = true,
                source = incoming?.action ?: "search",
                externalCaller = true
            )
        } else {
            ShellIntents.focusSearch(this, source = "search_empty")
        }
        startActivity(targetIntent)
    }
}
