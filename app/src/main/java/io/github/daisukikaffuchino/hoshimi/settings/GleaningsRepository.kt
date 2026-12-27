package io.github.daisukikaffuchino.hoshimi.settings

import android.content.Context
import org.json.JSONArray
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random

data class GleaningEntry(
    val content: String,
    val source: String
)

/**
 * Loads curated classical Chinese poetry verses from `assets/hoshimi/gleanings.json`
 * for the About screen's "拾穗" section.
 */
object GleaningsRepository {
    private const val ASSET_PATH = "hoshimi/gleanings.json"
    private val cachedEntries = AtomicReference<List<GleaningEntry>?>(null)

    fun loadAll(context: Context): List<GleaningEntry> {
        cachedEntries.get()?.let { return it }
        val parsed = runCatching {
            val raw = context.assets.open(ASSET_PATH).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val content = obj.optString("content").trim()
                    val source = obj.optString("source").trim()
                    if (content.isNotEmpty() && source.isNotEmpty()) {
                        add(GleaningEntry(content = content, source = source))
                    }
                }
            }
        }.getOrDefault(emptyList())
        if (parsed.isNotEmpty()) {
            cachedEntries.compareAndSet(null, parsed)
        }
        return parsed
    }

    fun randomEntry(context: Context, excludeContent: String? = null): GleaningEntry? {
        val list = loadAll(context)
        if (list.isEmpty()) return null
        if (list.size == 1 || excludeContent.isNullOrBlank()) {
            return list[Random.nextInt(list.size)]
        }
        val candidates = list.filter { it.content != excludeContent }
        return if (candidates.isEmpty()) list.first() else candidates[Random.nextInt(candidates.size)]
    }
}
