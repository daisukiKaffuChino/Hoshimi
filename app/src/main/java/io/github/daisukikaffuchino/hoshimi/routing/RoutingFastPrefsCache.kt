package io.github.daisukikaffuchino.hoshimi.routing

import android.content.Context
import androidx.core.content.edit
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot

/**
 * Lightweight synchronous cache of the two routing fields required by exported
 * entry trampolines ([TrampolineActivity] and [SearchActivity]), eliminating
 * cold-start `runBlocking` DataStore stalls and timeout fallbacks on the UI thread.
 */
data class FastRoutingConfig(
    val disableCustomTabs: Boolean,
    val defaultSearchEngineUrl: String
)

object RoutingFastPrefsCache {
    private const val PREFS_NAME = "hoshimi_routing_fast"
    private const val KEY_DISABLE_CUSTOM_TABS = "disable_custom_tabs"
    private const val KEY_SEARCH_ENGINE_URL = "search_engine_url"

    @Volatile
    private var memorySnapshot: FastRoutingConfig? = null

    fun read(context: Context): FastRoutingConfig {
        memorySnapshot?.let { return it }
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val loaded = FastRoutingConfig(
            disableCustomTabs = sp.getBoolean(KEY_DISABLE_CUSTOM_TABS, false),
            defaultSearchEngineUrl = sp.getString(
                KEY_SEARCH_ENGINE_URL,
                BrowserSettingsSnapshot.DEFAULT_SEARCH_ENGINE_URL
            )?.takeIf { it.isNotBlank() } ?: BrowserSettingsSnapshot.DEFAULT_SEARCH_ENGINE_URL
        )
        memorySnapshot = loaded
        return loaded
    }

    fun save(
        context: Context,
        disableCustomTabs: Boolean,
        defaultSearchEngineUrl: String
    ) {
        val cleanSearch = defaultSearchEngineUrl.ifBlank {
            BrowserSettingsSnapshot.DEFAULT_SEARCH_ENGINE_URL
        }
        val next = FastRoutingConfig(
            disableCustomTabs = disableCustomTabs,
            defaultSearchEngineUrl = cleanSearch
        )
        if (memorySnapshot == next) return
        memorySnapshot = next
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putBoolean(KEY_DISABLE_CUSTOM_TABS, disableCustomTabs)
                putString(KEY_SEARCH_ENGINE_URL, cleanSearch)
            }
    }
}
