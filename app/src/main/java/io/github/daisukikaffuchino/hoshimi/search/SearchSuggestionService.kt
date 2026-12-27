package io.github.daisukikaffuchino.hoshimi.search

import io.github.daisukikaffuchino.hoshimi.bridge.BookmarkSnapshotItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SearchSuggestionService @Inject constructor(
    private val okHttpClient: OkHttpClient
) {
    suspend fun suggest(
        query: String,
        searchEngineTemplate: String,
        localBookmarks: List<BookmarkSnapshotItem>,
        maxItems: Int = 8
    ): List<SearchSuggestionItem> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        val lower = trimmed.lowercase()
        val combined = LinkedHashMap<String, SearchSuggestionItem>()

        // 1. Instant local bookmark matches
        for (bookmark in localBookmarks) {
            if (combined.size >= 3) break
            if (bookmark.title.lowercase().contains(lower) || bookmark.url.lowercase().contains(lower)) {
                val key = bookmark.url.lowercase()
                combined.putIfAbsent(
                    key,
                    SearchSuggestionItem(
                        text = bookmark.title.ifBlank { bookmark.url },
                        url = bookmark.url,
                        isBookmark = true
                    )
                )
            }
        }

        // 2. Remote OpenSearch suggestions over OkHttp3
        val remoteSuggestions = withContext(Dispatchers.IO) {
            fetchRemote(trimmed, searchEngineTemplate, maxItems)
        }
        for (text in remoteSuggestions) {
            if (combined.size >= maxItems) break
            val key = text.lowercase()
            combined.putIfAbsent(key, SearchSuggestionItem(text = text))
        }

        return combined.values.take(maxItems)
    }

    private fun fetchRemote(
        query: String,
        searchEngineTemplate: String,
        maxItems: Int
    ): List<String> {
        val endpoint = SearchSuggestionParser.buildSuggestEndpoint(query, searchEngineTemplate)
        val request = Request.Builder()
            .url(endpoint)
            .header("Accept", "application/json")
            .build()

        return runCatching {
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                val body = response.body.string()
                SearchSuggestionParser.parseOpenSearchSuggestions(body, maxItems)
            }
        }.getOrDefault(emptyList())
    }
}
