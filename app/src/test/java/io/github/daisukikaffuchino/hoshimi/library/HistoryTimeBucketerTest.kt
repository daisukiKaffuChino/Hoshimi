package io.github.daisukikaffuchino.hoshimi.library

import io.github.daisukikaffuchino.hoshimi.data.db.entity.HistoryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryTimeBucketerTest {

    private val now = 1_800_000_000_000L
    private val oneDay = HistoryTimeBucketer.ONE_DAY_MS
    private val sevenDays = HistoryTimeBucketer.SEVEN_DAYS_MS
    private val thirtyDays = HistoryTimeBucketer.THIRTY_DAYS_MS

    private fun entry(id: Long, updatedAt: Long) = HistoryEntity(
        id = id,
        url = "https://example.com/$id",
        title = "Title $id",
        updatedAt = updatedAt
    )

    @Test
    fun groupReturnsEmptyListWhenNoEntries() {
        assertTrue(HistoryTimeBucketer.group(emptyList(), now).isEmpty())
    }

    @Test
    fun classifyHandlesExactBoundariesAndFutureTimestamps() {
        assertEquals(HistoryTimeBucket.WITHIN_1_DAY, HistoryTimeBucketer.classify(now + 60_000L, now))
        assertEquals(HistoryTimeBucket.WITHIN_1_DAY, HistoryTimeBucketer.classify(now, now))
        assertEquals(HistoryTimeBucket.WITHIN_1_DAY, HistoryTimeBucketer.classify(now - oneDay + 1L, now))
        assertEquals(HistoryTimeBucket.WITHIN_7_DAYS, HistoryTimeBucketer.classify(now - oneDay, now))
        assertEquals(HistoryTimeBucket.WITHIN_7_DAYS, HistoryTimeBucketer.classify(now - sevenDays + 1L, now))
        assertEquals(HistoryTimeBucket.WITHIN_30_DAYS, HistoryTimeBucketer.classify(now - sevenDays, now))
        assertEquals(HistoryTimeBucket.WITHIN_30_DAYS, HistoryTimeBucketer.classify(now - thirtyDays + 1L, now))
        assertEquals(HistoryTimeBucket.OLDER, HistoryTimeBucketer.classify(now - thirtyDays, now))
    }

    @Test
    fun groupOmitsEmptyBucketsAndPreservesOrderWithinEachBucket() {
        val entries = listOf(
            entry(1, now - 1_000L),
            entry(2, now - 2_000L),
            entry(3, now - 10L * oneDay),
            entry(4, now - 12L * oneDay),
            entry(5, now - 40L * oneDay)
        )

        val grouped = HistoryTimeBucketer.group(entries, now)

        assertEquals(
            listOf(
                HistoryListItem.SectionHeader(HistoryTimeBucket.WITHIN_1_DAY),
                HistoryListItem.Entry(entries[0]),
                HistoryListItem.Entry(entries[1]),
                HistoryListItem.SectionHeader(HistoryTimeBucket.WITHIN_30_DAYS),
                HistoryListItem.Entry(entries[2]),
                HistoryListItem.Entry(entries[3]),
                HistoryListItem.SectionHeader(HistoryTimeBucket.OLDER),
                HistoryListItem.Entry(entries[4])
            ),
            grouped
        )
    }
}
