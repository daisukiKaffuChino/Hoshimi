package io.github.daisukikaffuchino.hoshimi.webview

import org.junit.Assert.assertEquals
import org.junit.Test

class JsDialogGuardTest {

    @Test
    fun offersMuteOnSecondDialogAndSuppressesDuringMuteWindow() {
        var now = 1_000L
        val guard = JsDialogGuard(clockMs = { now }, muteDurationMs = 60_000L, burstWindowMs = 60_000L)

        assertEquals(JsDialogDecision.SHOW_PLAIN, guard.evaluate("example.com"))
        now += 500L
        assertEquals(JsDialogDecision.SHOW_WITH_MUTE_OPTION, guard.evaluate("EXAMPLE.COM"))

        // Other origins stay isolated
        assertEquals(JsDialogDecision.SHOW_PLAIN, guard.evaluate("other.org"))

        // Mute example.com for 1 minute
        guard.muteOrigin("example.com")
        now += 10_000L
        assertEquals(JsDialogDecision.AUTO_SUPPRESS, guard.evaluate("example.com"))
        assertEquals(JsDialogDecision.SHOW_WITH_MUTE_OPTION, guard.evaluate("other.org"))

        // After mute expires, starts fresh as SHOW_PLAIN
        now += 51_000L
        assertEquals(JsDialogDecision.SHOW_PLAIN, guard.evaluate("example.com"))
    }

    @Test
    fun resetsBurstCountAfterWindowExpires() {
        var now = 10_000L
        val guard = JsDialogGuard(clockMs = { now }, muteDurationMs = 60_000L, burstWindowMs = 60_000L)

        assertEquals(JsDialogDecision.SHOW_PLAIN, guard.evaluate("site.test"))
        now += 61_000L
        assertEquals(JsDialogDecision.SHOW_PLAIN, guard.evaluate("site.test"))
    }
}
