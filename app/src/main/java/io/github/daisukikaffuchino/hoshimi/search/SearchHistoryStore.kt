package io.github.daisukikaffuchino.hoshimi.search

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

data class SearchHistoryEntry(
    val query: String,
    val updatedAtMs: Long
)

/**
 * Independent search-query history persisted in Preferences DataStore (zero Room schema changes).
 * Keeps up to [MAX_ENTRIES] deduplicated queries ordered by most recent use.
 */
@Singleton
class SearchHistoryStore @Inject constructor(
    private val dataStore: DataStore<Preferences>
) {
    private val writeMutex = Mutex()

    suspend fun record(rawQuery: String, nowMs: Long = System.currentTimeMillis()) {
        val query = rawQuery.trim()
        if (query.isEmpty() || query.length > MAX_QUERY_LEN) return
        writeMutex.withLock {
            val current = readEntriesLocked().toMutableList()
            current.removeAll { it.query.equals(query, ignoreCase = true) }
            current.add(0, SearchHistoryEntry(query = query, updatedAtMs = nowMs))
            val trimmed = if (current.size > MAX_ENTRIES) current.subList(0, MAX_ENTRIES) else current
            writeEntriesLocked(trimmed)
        }
    }

    suspend fun getRecent(limit: Int = 50): List<SearchHistoryEntry> =
        readEntriesLocked().take(limit.coerceAtLeast(0))

    suspend fun search(prefix: String, limit: Int = 5): List<SearchHistoryEntry> {
        val needle = prefix.trim().lowercase()
        val all = readEntriesLocked()
        if (needle.isEmpty()) return all.take(limit.coerceAtLeast(0))
        return all
            .filter { it.query.lowercase().contains(needle) }
            .take(limit.coerceAtLeast(0))
    }

    suspend fun remove(rawQuery: String) {
        val target = rawQuery.trim()
        if (target.isEmpty()) return
        writeMutex.withLock {
            val filtered = readEntriesLocked().filterNot { it.query.equals(target, ignoreCase = true) }
            writeEntriesLocked(filtered)
        }
    }

    suspend fun clearSince(sinceMs: Long) {
        writeMutex.withLock {
            val kept = readEntriesLocked().filter { it.updatedAtMs < sinceMs }
            writeEntriesLocked(kept)
        }
    }

    suspend fun clearAll() {
        writeMutex.withLock {
            writeEntriesLocked(emptyList())
        }
    }

    suspend fun count(): Int = readEntriesLocked().size

    private suspend fun readEntriesLocked(): List<SearchHistoryEntry> {
        val raw = dataStore.data.first()[KEY_SEARCH_HISTORY_JSON].orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val result = ArrayList<SearchHistoryEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val q = obj.optString("q", "").trim()
                val ts = obj.optLong("t", 0L)
                if (q.isNotEmpty()) {
                    result.add(SearchHistoryEntry(query = q, updatedAtMs = ts))
                }
            }
            result
        }.getOrDefault(emptyList())
    }

    private suspend fun writeEntriesLocked(entries: List<SearchHistoryEntry>) {
        val arr = JSONArray()
        for (entry in entries) {
            arr.put(
                JSONObject()
                    .put("q", entry.query)
                    .put("t", entry.updatedAtMs)
            )
        }
        dataStore.edit { it[KEY_SEARCH_HISTORY_JSON] = arr.toString() }
    }

    companion object {
        private val KEY_SEARCH_HISTORY_JSON = stringPreferencesKey("search_history_json")
        private const val MAX_ENTRIES = 100
        private const val MAX_QUERY_LEN = 200
    }
}
