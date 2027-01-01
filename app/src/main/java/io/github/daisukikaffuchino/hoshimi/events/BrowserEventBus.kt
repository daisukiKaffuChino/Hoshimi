package io.github.daisukikaffuchino.hoshimi.events

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

sealed interface BrowserTransientEvent {
    data class SiteConfigUpdated(
        val domain: String,
        val requiresReload: Boolean = true
    ) : BrowserTransientEvent
    data object GlobalSettingsUpdated : BrowserTransientEvent
    data object AdBlockRulesUpdated : BrowserTransientEvent
}

/**
 * Strictly for transient UI hints (such as re-applying site config to the active page).
 * External navigation MUST use explicit Intents (`ShellIntents`), never this bus.
 */
@Singleton
class BrowserEventBus @Inject constructor() {
    private val _events = MutableSharedFlow<BrowserTransientEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<BrowserTransientEvent> = _events.asSharedFlow()

    fun emit(event: BrowserTransientEvent) {
        _events.tryEmit(event)
    }
}
