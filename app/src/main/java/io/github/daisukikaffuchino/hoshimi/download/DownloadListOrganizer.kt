package io.github.daisukikaffuchino.hoshimi.download

import io.github.daisukikaffuchino.hoshimi.data.db.entity.DownloadTaskEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class DownloadSortMode {
    TIME_DESC,
    SIZE_DESC,
    NAME_ASC
}

sealed class DownloadListItem {
    data class DateHeader(val key: String, val label: String) : DownloadListItem()
    data class TaskItem(val task: DownloadTaskEntity) : DownloadListItem()
}

/**
 * Pure filter/sort/group pipeline turning Room download task rows into sectioned adapter items.
 */
object DownloadListOrganizer {

    private val dateFormatter = DateTimeFormatter.ofPattern("yyyy年M月d日", Locale.SIMPLIFIED_CHINESE)

    fun buildList(
        tasks: List<DownloadTaskEntity>,
        category: DownloadFileCategory,
        query: String,
        sortMode: DownloadSortMode,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<DownloadListItem> {
        val trimmedQuery = query.trim()
        val filtered = tasks.filter { task ->
            val categoryMatch = category == DownloadFileCategory.ALL ||
                DownloadFileClassifier.classify(task.name, task.mimetype) == category
            val queryMatch = trimmedQuery.isEmpty() ||
                task.name.contains(trimmedQuery, ignoreCase = true) ||
                task.url.contains(trimmedQuery, ignoreCase = true)
            categoryMatch && queryMatch
        }
        if (filtered.isEmpty()) return emptyList()

        val sorted = when (sortMode) {
            DownloadSortMode.TIME_DESC -> filtered.sortedWith(
                compareByDescending<DownloadTaskEntity> { effectiveTimestamp(it) }
                    .thenByDescending { it.id }
            )

            DownloadSortMode.SIZE_DESC -> filtered.sortedWith(
                compareByDescending<DownloadTaskEntity> { maxOf(it.totalSize, it.downloadedSize).coerceAtLeast(0L) }
                    .thenByDescending { effectiveTimestamp(it) }
                    .thenByDescending { it.id }
            )

            DownloadSortMode.NAME_ASC -> filtered.sortedWith(
                compareBy<DownloadTaskEntity> { it.name.lowercase(Locale.ROOT) }
                    .thenByDescending { effectiveTimestamp(it) }
                    .thenByDescending { it.id }
            )
        }

        if (sortMode != DownloadSortMode.TIME_DESC) {
            return sorted.map { DownloadListItem.TaskItem(it) }
        }

        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val yesterday = today.minusDays(1)
        val result = ArrayList<DownloadListItem>(sorted.size + 4)
        var lastDateKey: String? = null
        for (task in sorted) {
            val taskDate = Instant.ofEpochMilli(effectiveTimestamp(task)).atZone(zoneId).toLocalDate()
            val key = taskDate.toString()
            if (key != lastDateKey) {
                lastDateKey = key
                result += DownloadListItem.DateHeader(
                    key = key,
                    label = formatDateHeader(taskDate, today, yesterday)
                )
            }
            result += DownloadListItem.TaskItem(task)
        }
        return result
    }

    private fun effectiveTimestamp(task: DownloadTaskEntity): Long =
        task.createdAt.takeIf { it > 0L } ?: task.updatedAt.coerceAtLeast(0L)

    private fun formatDateHeader(
        date: LocalDate,
        today: LocalDate,
        yesterday: LocalDate
    ): String = when (date) {
        today -> "今天"
        yesterday -> "昨天"
        else -> date.format(dateFormatter)
    }
}
