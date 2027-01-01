package io.github.daisukikaffuchino.hoshimi.dev

import android.content.Context

/**
 * Release stub for the debug-only local loopback test server.
 * Compiles to no-ops so zero test server code or assets ship in release builds.
 */
object DebugLabServer {
    fun ensureStarted(context: Context? = null): String? = null

    fun stop() = Unit

    fun currentUrl(): String? = null

    fun isRunning(): Boolean = false
}
