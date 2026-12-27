package io.github.daisukikaffuchino.hoshimi.library

import io.github.daisukikaffuchino.hoshimi.data.db.entity.HistoryEntity

enum class HistoryTimeBucket {
    WITHIN_1_DAY,
    WITHIN_7_DAYS,
    WITHIN_30_DAYS,
    OLDER
}

sealed interface HistoryListItem {
    data class SectionHeader(val bucket: HistoryTimeBucket) : HistoryListItem
    data class Entry(val entity: HistoryEntity) : HistoryListItem
}

/**
 * Pure helper that groups history records into chronological recency buckets
 * (`1天内` / `7天内` / `30天内` / `更早之前`), omitting empty sections.
 */
object HistoryTimeBucketer {
    const val ONE_DAY_MS = 24L * 60L * 60L * 1000L
    const val SEVEN_DAYS_MS = 7L * ONE_DAY_MS
    const val THIRTY_DAYS_MS = 30L * ONE_DAY_MS

    fun classify(timestampMs: Long, nowMs: Long): HistoryTimeBucket {
        val ageMs = (nowMs - timestampMs).coerceAtLeast(0L)
        return when {
            ageMs < ONE_DAY_MS -> HistoryTimeBucket.WITHIN_1_DAY
            ageMs < SEVEN_DAYS_MS -> HistoryTimeBucket.WITHIN_7_DAYS
            ageMs < THIRTY_DAYS_MS -> HistoryTimeBucket.WITHIN_30_DAYS
            else -> HistoryTimeBucket.OLDER
        }
    }

    fun group(
        entries: List<HistoryEntity>,
        nowMs: Long = System.currentTimeMillis()
    ): List<HistoryListItem> {
        if (entries.isEmpty()) return emptyList()
        val buckets = LinkedHashMap<HistoryTimeBucket, MutableList<HistoryEntity>>()
        HistoryTimeBucket.entries.forEach { buckets[it] = ArrayList() }

        for (entry in entries) {
            buckets.getValue(classify(entry.updatedAt, nowMs)).add(entry)
        }

        val result = ArrayList<HistoryListItem>(entries.size + buckets.size)
        for ((bucket, items) in buckets) {
            if (items.isEmpty()) continue
            result.add(HistoryListItem.SectionHeader(bucket))
            for (item in items) {
                result.add(HistoryListItem.Entry(item))
            }
        }
        return result
    }
}
