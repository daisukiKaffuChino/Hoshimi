package io.github.daisukikaffuchino.hoshimi.webview

enum class JsDialogDecision {
    AUTO_SUPPRESS,
    SHOW_PLAIN,
    SHOW_WITH_MUTE_OPTION
}

/**
 * Tracks repeated JavaScript modal dialogs per origin and offers a 1-minute mute guard
 * when a site triggers a second dialog within the burst window.
 */
class JsDialogGuard(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val muteDurationMs: Long = DEFAULT_MUTE_DURATION_MS,
    private val burstWindowMs: Long = DEFAULT_BURST_WINDOW_MS
) {
    private data class OriginState(
        var mutedUntilMs: Long = 0L,
        var lastShownMs: Long = 0L,
        var recentCount: Int = 0
    )

    private val states = HashMap<String, OriginState>()

    @Synchronized
    fun evaluate(originKey: String): JsDialogDecision {
        val key = normalizeKey(originKey)
        val now = clockMs()
        val state = states.getOrPut(key) { OriginState() }
        if (state.mutedUntilMs > now) {
            return JsDialogDecision.AUTO_SUPPRESS
        }
        if (state.lastShownMs > 0L && now - state.lastShownMs <= burstWindowMs) {
            state.recentCount += 1
        } else {
            state.recentCount = 1
        }
        state.lastShownMs = now
        return if (state.recentCount >= 2) {
            JsDialogDecision.SHOW_WITH_MUTE_OPTION
        } else {
            JsDialogDecision.SHOW_PLAIN
        }
    }

    @Synchronized
    fun muteOrigin(originKey: String) {
        val key = normalizeKey(originKey)
        val now = clockMs()
        val state = states.getOrPut(key) { OriginState() }
        state.mutedUntilMs = now + muteDurationMs
        state.recentCount = 0
        state.lastShownMs = now
    }

    @Synchronized
    fun clearOrigin(originKey: String) {
        states.remove(normalizeKey(originKey))
    }

    @Synchronized
    fun clearAll() {
        states.clear()
    }

    private fun normalizeKey(raw: String): String =
        raw.trim().lowercase().ifEmpty { "unknown" }

    companion object {
        const val DEFAULT_MUTE_DURATION_MS = 60_000L
        const val DEFAULT_BURST_WINDOW_MS = 60_000L
    }
}
