package io.github.daisukikaffuchino.hoshimi.webview

import org.junit.Assert.assertEquals
import org.junit.Test

class RenderCrashGuardTest {

    @Test
    fun firstCrashAutoReloadsAndRapidSecondCrashShowsPlaceholder() {
        var now = 1_000L
        val guard = RenderCrashGuard(loopWindowMs = 15_000L, clockMs = { now })

        assertEquals(
            RenderRecoveryAction.AUTO_RELOAD,
            guard.onRendererGone("https://heavy.example.com")
        )

        now += 3_000L
        assertEquals(
            RenderRecoveryAction.SHOW_CRASH_PLACEHOLDER,
            guard.onRendererGone("https://heavy.example.com")
        )
    }

    @Test
    fun crashAfterWindowOrSuccessfulCommitResetsGuard() {
        var now = 1_000L
        val guard = RenderCrashGuard(loopWindowMs = 15_000L, clockMs = { now })

        assertEquals(
            RenderRecoveryAction.AUTO_RELOAD,
            guard.onRendererGone("https://example.com")
        )
        guard.onPageCommitted("https://example.com")

        now += 2_000L
        assertEquals(
            RenderRecoveryAction.AUTO_RELOAD,
            guard.onRendererGone("https://example.com")
        )

        now += 20_000L
        assertEquals(
            RenderRecoveryAction.AUTO_RELOAD,
            guard.onRendererGone("https://example.com")
        )
    }

    @Test
    fun chromeCrashAlwaysShowsPlaceholderInsteadOfLooping() {
        val guard = RenderCrashGuard()
        assertEquals(
            RenderRecoveryAction.SHOW_CRASH_PLACEHOLDER,
            guard.onRendererGone("chrome://crash")
        )
    }
}
