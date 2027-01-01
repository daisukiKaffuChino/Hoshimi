package io.github.daisukikaffuchino.hoshimi.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ClearTimeRangeTest {

    @Test
    fun computesExpectedEpochBoundaries() {
        val zone = ZoneId.of("Asia/Shanghai")
        val now = ZonedDateTime.of(2027, 1, 10, 14, 30, 0, 0, zone).toInstant().toEpochMilli()

        assertEquals(now - 3_600_000L, ClearTimeRange.LAST_HOUR.computeSinceEpochMs(now, zone))
        assertEquals(
            ZonedDateTime.of(2027, 1, 10, 0, 0, 0, 0, zone).toInstant().toEpochMilli(),
            ClearTimeRange.TODAY.computeSinceEpochMs(now, zone)
        )
        assertEquals(
            ZonedDateTime.of(2027, 1, 9, 0, 0, 0, 0, zone).toInstant().toEpochMilli(),
            ClearTimeRange.TODAY_AND_YESTERDAY.computeSinceEpochMs(now, zone)
        )
        assertEquals(now - 7L * 86_400_000L, ClearTimeRange.LAST_7_DAYS.computeSinceEpochMs(now, zone))
        assertNull(ClearTimeRange.ALL_TIME.computeSinceEpochMs(now, zone))
    }
}
