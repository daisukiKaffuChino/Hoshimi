package io.github.daisukikaffuchino.hoshimi.tabs

import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot
import io.github.daisukikaffuchino.hoshimi.internal.InternalPageRoutes

enum class SystemBackTabAction {
    GO_BACK_IN_WEBVIEW,
    CLOSE_CURRENT_TAB,
    CLOSE_EXTERNAL_TAB_AND_LEAVE,
    PROMPT_EXIT,
    EXIT_APP
}

enum class ToolbarBackAction {
    GO_BACK_IN_WEBVIEW,
    CLOSE_CURRENT_TAB,
    CLOSE_EXTERNAL_TAB_AND_LEAVE,
    NONE
}

/**
 * Pure decision rules for browser tab back navigation, adjacent child-tab insertion,
 * configured homepage recognition, and double-back exit confirmation.
 */
object TabBackNavigationPolicy {
    const val DOUBLE_BACK_EXIT_WINDOW_MS = 1500L

    fun resolveConfiguredHomeUrl(homePageMode: String, customHomePageUrl: String): String =
        when (homePageMode) {
            BrowserSettingsSnapshot.HOME_BLANK -> "about:blank"
            BrowserSettingsSnapshot.HOME_CUSTOM -> {
                val raw = customHomePageUrl.trim()
                if (raw.isEmpty()) {
                    InternalPageRoutes.HOME_ASSET_URL
                } else if (raw.contains("://")) {
                    raw
                } else {
                    "https://$raw"
                }
            }
            else -> InternalPageRoutes.HOME_ASSET_URL
        }

    fun isConfiguredHomePage(
        currentUrl: String?,
        homePageMode: String,
        customHomePageUrl: String
    ): Boolean {
        val trimmed = currentUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        return when (homePageMode) {
            BrowserSettingsSnapshot.HOME_BLANK -> {
                trimmed.equals("about:blank", ignoreCase = true)
            }
            BrowserSettingsSnapshot.HOME_CUSTOM -> {
                if (customHomePageUrl.trim().isEmpty()) {
                    isDefaultHomeUrl(trimmed)
                } else {
                    val resolvedCustom = resolveConfiguredHomeUrl(homePageMode, customHomePageUrl)
                    trimmed.trimEnd('/').equals(resolvedCustom.trimEnd('/'), ignoreCase = true)
                }
            }
            else -> isDefaultHomeUrl(trimmed)
        }
    }

    private fun isDefaultHomeUrl(trimmed: String): Boolean =
        InternalPageRoutes.isHomeUrl(trimmed) ||
            trimmed.equals("about:home", ignoreCase = true) ||
            trimmed.trimEnd('/').equals(InternalPageRoutes.VIRTUAL_HOME, ignoreCase = true)

    fun isToolbarBackEnabled(canWebViewGoBack: Boolean, isHomePage: Boolean): Boolean =
        canWebViewGoBack || !isHomePage

    fun decideToolbarBack(
        canWebViewGoBack: Boolean,
        isHomePage: Boolean,
        isExternalIntentTab: Boolean
    ): ToolbarBackAction = when {
        canWebViewGoBack -> ToolbarBackAction.GO_BACK_IN_WEBVIEW
        !isHomePage && isExternalIntentTab -> ToolbarBackAction.CLOSE_EXTERNAL_TAB_AND_LEAVE
        !isHomePage -> ToolbarBackAction.CLOSE_CURRENT_TAB
        else -> ToolbarBackAction.NONE
    }

    fun decideSystemBack(
        canWebViewGoBack: Boolean,
        isHomePage: Boolean,
        tabCount: Int,
        isExternalIntentTab: Boolean,
        nowElapsedMs: Long,
        lastExitPromptElapsedMs: Long,
        exitWindowMs: Long = DOUBLE_BACK_EXIT_WINDOW_MS
    ): SystemBackTabAction {
        if (!isHomePage) {
            return when {
                canWebViewGoBack -> SystemBackTabAction.GO_BACK_IN_WEBVIEW
                isExternalIntentTab -> SystemBackTabAction.CLOSE_EXTERNAL_TAB_AND_LEAVE
                else -> SystemBackTabAction.CLOSE_CURRENT_TAB
            }
        }
        if (tabCount > 1) {
            return SystemBackTabAction.CLOSE_CURRENT_TAB
        }
        val withinWindow =
            lastExitPromptElapsedMs > 0L && (nowElapsedMs - lastExitPromptElapsedMs) in 0L..exitWindowMs
        return if (withinWindow) SystemBackTabAction.EXIT_APP else SystemBackTabAction.PROMPT_EXIT
    }

    fun computeInsertIndex(
        activeIndex: Int,
        currentSize: Int,
        insertAfterActive: Boolean
    ): Int = if (insertAfterActive && activeIndex >= 0) {
        (activeIndex + 1).coerceAtMost(currentSize)
    } else {
        currentSize
    }
}
