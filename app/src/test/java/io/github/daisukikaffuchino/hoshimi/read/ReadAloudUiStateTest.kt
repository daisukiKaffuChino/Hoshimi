package io.github.daisukikaffuchino.hoshimi.read

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ReadAloudUiStateTest {

    @Test
    fun defaultStateIsInactiveAndMatchesRateFormatting() {
        val state = ReadAloudUiState()
        assertFalse(state.active)
        assertFalse(state.isPlaying)
        assertEquals(0, state.currentIndex)
        assertEquals(0, state.totalSegments)
        assertEquals(1.0f, state.speechRate, 0.001f)

        assertEquals("0.75x", ReadAloudService.formatSpeedBadge(0.75f))
        assertEquals("1.0x", ReadAloudService.formatSpeedBadge(1.0f))
        assertEquals("1.25x", ReadAloudService.formatSpeedBadge(1.25f))
        assertEquals("1.5x", ReadAloudService.formatSpeedBadge(1.5f))
        assertEquals("2.0x", ReadAloudService.formatSpeedBadge(2.0f))
        assertEquals("0.5x", ReadAloudService.formatSpeedBadge(0.1f))
        assertEquals("2.5x", ReadAloudService.formatSpeedBadge(5.0f))
    }
}
