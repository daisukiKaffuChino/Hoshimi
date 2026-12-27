package io.github.daisukikaffuchino.hoshimi.webview

enum class RenderRecoveryAction {
    AUTO_RELOAD,
    SHOW_CRASH_PLACEHOLDER
}

data class RenderCrashRecoveryResult(
    val failedUrl: String,
    val didCrash: Boolean,
    val rendererPriorityAtExit: Int,
    val action: RenderRecoveryAction
)

/**
 * Prevents infinite reload loops when a page or test URL (such as `chrome://crash`)
 * repeatedly terminates the WebView renderer process.
 */
class RenderCrashGuard(
    private val loopWindowMs: Long = DEFAULT_LOOP_WINDOW_MS,
    private val clockMs: () -> Long = System::currentTimeMillis
) {
    private var lastCrashUrl: String? = null
    private var lastCrashTimeMs: Long = 0L
    private var consecutiveCrashCount: Int = 0

    @Synchronized
    fun onRendererGone(url: String): RenderRecoveryAction {
        val now = clockMs()
        val normalized = url.trim()
        if (normalized.isEmpty() || normalized.equals("chrome://crash", ignoreCase = true)) {
            lastCrashUrl = normalized
            lastCrashTimeMs = now
            consecutiveCrashCount += 1
            return RenderRecoveryAction.SHOW_CRASH_PLACEHOLDER
        }

        val sameUrlWithinWindow =
            normalized == lastCrashUrl && (now - lastCrashTimeMs) <= loopWindowMs
        consecutiveCrashCount = if (sameUrlWithinWindow) consecutiveCrashCount + 1 else 1
        lastCrashUrl = normalized
        lastCrashTimeMs = now

        return if (consecutiveCrashCount <= 1) {
            RenderRecoveryAction.AUTO_RELOAD
        } else {
            RenderRecoveryAction.SHOW_CRASH_PLACEHOLDER
        }
    }

    @Synchronized
    fun onPageCommitted(url: String) {
        if (url.trim() == lastCrashUrl) {
            consecutiveCrashCount = 0
        }
    }

    @Synchronized
    fun reset() {
        lastCrashUrl = null
        lastCrashTimeMs = 0L
        consecutiveCrashCount = 0
    }

    companion object {
        const val DEFAULT_LOOP_WINDOW_MS = 15_000L
    }
}
