package io.github.daisukikaffuchino.hoshimi.read

import android.media.AudioManager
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

    @Test
    fun transientAudioFocusLossKeepsFocusAndAutoResumesOnGain() {
        // Active reading interrupted by transient prompt -> suspend without abandoning focus
        assertEquals(
            ReadAloudService.AudioFocusDirective.SUSPEND_KEEP_FOCUS,
            ReadAloudService.evaluateAudioFocusChange(
                change = AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                isPlaying = true,
                pausedByTransientLoss = false,
                hasSegments = true
            )
        )
        // Transient interruption ends -> resume automatically
        assertEquals(
            ReadAloudService.AudioFocusDirective.RESUME_PLAYBACK,
            ReadAloudService.evaluateAudioFocusChange(
                change = AudioManager.AUDIOFOCUS_GAIN,
                isPlaying = false,
                pausedByTransientLoss = true,
                hasSegments = true
            )
        )
        // User-paused session must NOT auto-resume on AUDIOFOCUS_GAIN
        assertEquals(
            ReadAloudService.AudioFocusDirective.IGNORE,
            ReadAloudService.evaluateAudioFocusChange(
                change = AudioManager.AUDIOFOCUS_GAIN,
                isPlaying = false,
                pausedByTransientLoss = false,
                hasSegments = true
            )
        )
        // Permanent loss while transiently suspended -> abandon focus cleanly
        assertEquals(
            ReadAloudService.AudioFocusDirective.PAUSE_ABANDON_FOCUS,
            ReadAloudService.evaluateAudioFocusChange(
                change = AudioManager.AUDIOFOCUS_LOSS,
                isPlaying = false,
                pausedByTransientLoss = true,
                hasSegments = true
            )
        )
    }
}
