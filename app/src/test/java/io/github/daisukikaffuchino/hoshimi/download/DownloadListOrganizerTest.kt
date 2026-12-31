package io.github.daisukikaffuchino.hoshimi.download

import io.github.daisukikaffuchino.hoshimi.data.db.entity.DownloadTaskEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class DownloadListOrganizerTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val today: LocalDate = LocalDate.of(2026, 12, 31)
    private val nowMs: Long = today.atTime(15, 0).atZone(zone).toInstant().toEpochMilli()

    private fun msOn(date: LocalDate, hour: Int = 12): Long =
        date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    private fun task(
        id: Long,
        name: String,
        url: String = "https://example.com/$name",
        mime: String? = null,
        totalSize: Long = 100L,
        downloadedSize: Long = 100L,
        createdAt: Long = nowMs
    ) = DownloadTaskEntity(
        id = id,
        name = name,
        url = url,
        mimetype = mime,
        totalSize = totalSize,
        downloadedSize = downloadedSize,
        createdAt = createdAt,
        updatedAt = createdAt
    )

    @Test
    fun `groups tasks by today yesterday and formatted date in time desc mode`() {
        val tasks = listOf(
            task(1, "older.zip", createdAt = msOn(today.minusDays(5), 10)),
            task(2, "yesterday.apk", createdAt = msOn(today.minusDays(1), 18)),
            task(3, "today_early.png", createdAt = msOn(today, 9)),
            task(4, "today_late.pdf", createdAt = msOn(today, 14))
        )

        val result = DownloadListOrganizer.buildList(
            tasks = tasks,
            category = DownloadFileCategory.ALL,
            query = "",
            sortMode = DownloadSortMode.TIME_DESC,
            nowMs = nowMs,
            zoneId = zone
        )

        assertEquals(7, result.size)
        assertEquals("今天", (result[0] as DownloadListItem.DateHeader).label)
        assertEquals(4L, (result[1] as DownloadListItem.TaskItem).task.id)
        assertEquals(3L, (result[2] as DownloadListItem.TaskItem).task.id)
        assertEquals("昨天", (result[3] as DownloadListItem.DateHeader).label)
        assertEquals(2L, (result[4] as DownloadListItem.TaskItem).task.id)
        assertEquals("2026年12月26日", (result[5] as DownloadListItem.DateHeader).label)
        assertEquals(1L, (result[6] as DownloadListItem.TaskItem).task.id)
    }

    @Test
    fun `filters by category and case insensitive query across name and url`() {
        val tasks = listOf(
            task(1, "CoolApk.apk", url = "https://dl.coolapk.com/app.apk"),
            task(2, "archive.zip", url = "https://example.com/cool.zip"),
            task(3, "photo.jpg", url = "https://example.com/photo.jpg")
        )

        val apkFiltered = DownloadListOrganizer.buildList(
            tasks = tasks,
            category = DownloadFileCategory.APK,
            query = "",
            sortMode = DownloadSortMode.TIME_DESC,
            nowMs = nowMs,
            zoneId = zone
        ).filterIsInstance<DownloadListItem.TaskItem>()
        assertEquals(listOf(1L), apkFiltered.map { it.task.id })

        val queryFiltered = DownloadListOrganizer.buildList(
            tasks = tasks,
            category = DownloadFileCategory.ALL,
            query = "cool",
            sortMode = DownloadSortMode.NAME_ASC,
            nowMs = nowMs,
            zoneId = zone
        ).filterIsInstance<DownloadListItem.TaskItem>()
        assertEquals(listOf(2L, 1L), queryFiltered.map { it.task.id })
    }

    @Test
    fun `sorts by size desc and name asc without date headers`() {
        val tasks = listOf(
            task(1, "zeta.bin", totalSize = 500L, downloadedSize = 500L),
            task(2, "alpha.bin", totalSize = -1L, downloadedSize = 2000L),
            task(3, "beta.bin", totalSize = 1000L, downloadedSize = 300L)
        )

        val bySize = DownloadListOrganizer.buildList(
            tasks = tasks,
            category = DownloadFileCategory.ALL,
            query = "",
            sortMode = DownloadSortMode.SIZE_DESC,
            nowMs = nowMs,
            zoneId = zone
        )
        assertTrue(bySize.none { it is DownloadListItem.DateHeader })
        assertEquals(listOf(2L, 3L, 1L), bySize.map { (it as DownloadListItem.TaskItem).task.id })

        val byName = DownloadListOrganizer.buildList(
            tasks = tasks,
            category = DownloadFileCategory.ALL,
            query = "",
            sortMode = DownloadSortMode.NAME_ASC,
            nowMs = nowMs,
            zoneId = zone
        )
        assertTrue(byName.none { it is DownloadListItem.DateHeader })
        assertEquals(listOf(2L, 3L, 1L), byName.map { (it as DownloadListItem.TaskItem).task.id })
    }
}
