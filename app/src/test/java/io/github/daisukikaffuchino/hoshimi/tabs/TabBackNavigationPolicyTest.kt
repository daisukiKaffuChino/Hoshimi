package io.github.daisukikaffuchino.hoshimi.tabs

import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot
import io.github.daisukikaffuchino.hoshimi.internal.InternalPageRoutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TabBackNavigationPolicyTest {

    @Test
    fun resolvesAndMatchesConfiguredHomePages() {
        assertEquals(
            InternalPageRoutes.HOME_ASSET_URL,
            TabBackNavigationPolicy.resolveConfiguredHomeUrl(BrowserSettingsSnapshot.HOME_DEFAULT, "")
        )
        assertEquals(
            "about:blank",
            TabBackNavigationPolicy.resolveConfiguredHomeUrl(BrowserSettingsSnapshot.HOME_BLANK, "")
        )
        assertEquals(
            "https://example.org",
            TabBackNavigationPolicy.resolveConfiguredHomeUrl(BrowserSettingsSnapshot.HOME_CUSTOM, "example.org")
        )
        assertEquals(
            InternalPageRoutes.HOME_ASSET_URL,
            TabBackNavigationPolicy.resolveConfiguredHomeUrl(BrowserSettingsSnapshot.HOME_CUSTOM, "   ")
        )

        assertTrue(
            TabBackNavigationPolicy.isConfiguredHomePage(
                InternalPageRoutes.HOME_ASSET_URL,
                BrowserSettingsSnapshot.HOME_DEFAULT,
                ""
            )
        )
        assertTrue(
            TabBackNavigationPolicy.isConfiguredHomePage(
                "about:home",
                BrowserSettingsSnapshot.HOME_DEFAULT,
                ""
            )
        )
        assertTrue(
            TabBackNavigationPolicy.isConfiguredHomePage(
                "hoshimi://home/",
                BrowserSettingsSnapshot.HOME_DEFAULT,
                ""
            )
        )
        assertTrue(
            TabBackNavigationPolicy.isConfiguredHomePage(
                "ABOUT:BLANK",
                BrowserSettingsSnapshot.HOME_BLANK,
                ""
            )
        )
        assertTrue(
            TabBackNavigationPolicy.isConfiguredHomePage(
                "https://Example.org/",
                BrowserSettingsSnapshot.HOME_CUSTOM,
                "example.org"
            )
        )
        assertTrue(
            TabBackNavigationPolicy.isConfiguredHomePage(
                InternalPageRoutes.HOME_ASSET_URL,
                BrowserSettingsSnapshot.HOME_CUSTOM,
                ""
            )
        )
        assertFalse(
            TabBackNavigationPolicy.isConfiguredHomePage(
                "https://example.com",
                BrowserSettingsSnapshot.HOME_DEFAULT,
                ""
            )
        )
        assertFalse(
            TabBackNavigationPolicy.isConfiguredHomePage(
                null,
                BrowserSettingsSnapshot.HOME_DEFAULT,
                ""
            )
        )
    }

    @Test
    fun computesAdjacentOrAppendInsertIndex() {
        assertEquals(1, TabBackNavigationPolicy.computeInsertIndex(activeIndex = 0, currentSize = 3, insertAfterActive = true))
        assertEquals(2, TabBackNavigationPolicy.computeInsertIndex(activeIndex = 1, currentSize = 3, insertAfterActive = true))
        assertEquals(3, TabBackNavigationPolicy.computeInsertIndex(activeIndex = 2, currentSize = 3, insertAfterActive = true))
        assertEquals(3, TabBackNavigationPolicy.computeInsertIndex(activeIndex = -1, currentSize = 3, insertAfterActive = true))
        assertEquals(3, TabBackNavigationPolicy.computeInsertIndex(activeIndex = 0, currentSize = 3, insertAfterActive = false))
    }

    @Test
    fun evaluatesToolbarBackEnablementAndActions() {
        assertTrue(TabBackNavigationPolicy.isToolbarBackEnabled(canWebViewGoBack = true, isHomePage = true))
        assertTrue(TabBackNavigationPolicy.isToolbarBackEnabled(canWebViewGoBack = true, isHomePage = false))
        assertTrue(TabBackNavigationPolicy.isToolbarBackEnabled(canWebViewGoBack = false, isHomePage = false))
        assertFalse(TabBackNavigationPolicy.isToolbarBackEnabled(canWebViewGoBack = false, isHomePage = true))

        assertEquals(
            ToolbarBackAction.GO_BACK_IN_WEBVIEW,
            TabBackNavigationPolicy.decideToolbarBack(canWebViewGoBack = true, isHomePage = false, isExternalIntentTab = true)
        )
        assertEquals(
            ToolbarBackAction.CLOSE_EXTERNAL_TAB_AND_LEAVE,
            TabBackNavigationPolicy.decideToolbarBack(canWebViewGoBack = false, isHomePage = false, isExternalIntentTab = true)
        )
        assertEquals(
            ToolbarBackAction.CLOSE_CURRENT_TAB,
            TabBackNavigationPolicy.decideToolbarBack(canWebViewGoBack = false, isHomePage = false, isExternalIntentTab = false)
        )
        assertEquals(
            ToolbarBackAction.NONE,
            TabBackNavigationPolicy.decideToolbarBack(canWebViewGoBack = false, isHomePage = true, isExternalIntentTab = false)
        )
    }

    @Test
    fun evaluatesSystemBackForAllStatesIncludingDoubleBackWindow() {
        assertEquals(
            SystemBackTabAction.GO_BACK_IN_WEBVIEW,
            TabBackNavigationPolicy.decideSystemBack(
                canWebViewGoBack = true,
                isHomePage = false,
                tabCount = 1,
                isExternalIntentTab = true,
                nowElapsedMs = 5000L,
                lastExitPromptElapsedMs = 0L
            )
        )
        assertEquals(
            SystemBackTabAction.CLOSE_EXTERNAL_TAB_AND_LEAVE,
            TabBackNavigationPolicy.decideSystemBack(
                canWebViewGoBack = false,
                isHomePage = false,
                tabCount = 1,
                isExternalIntentTab = true,
                nowElapsedMs = 5000L,
                lastExitPromptElapsedMs = 0L
            )
        )
        // Option 1A: final normal non-home tab closes back to home first.
        assertEquals(
            SystemBackTabAction.CLOSE_CURRENT_TAB,
            TabBackNavigationPolicy.decideSystemBack(
                canWebViewGoBack = false,
                isHomePage = false,
                tabCount = 1,
                isExternalIntentTab = false,
                nowElapsedMs = 5000L,
                lastExitPromptElapsedMs = 4900L
            )
        )
        // Multi-tab home closes the extra home tab instead of exiting.
        assertEquals(
            SystemBackTabAction.CLOSE_CURRENT_TAB,
            TabBackNavigationPolicy.decideSystemBack(
                canWebViewGoBack = false,
                isHomePage = true,
                tabCount = 2,
                isExternalIntentTab = false,
                nowElapsedMs = 5000L,
                lastExitPromptElapsedMs = 0L
            )
        )
        // Final home tab: first press prompts.
        assertEquals(
            SystemBackTabAction.PROMPT_EXIT,
            TabBackNavigationPolicy.decideSystemBack(
                canWebViewGoBack = false,
                isHomePage = true,
                tabCount = 1,
                isExternalIntentTab = false,
                nowElapsedMs = 5000L,
                lastExitPromptElapsedMs = 0L
            )
        )
        // Final home tab: second press within 1500ms exits.
        assertEquals(
            SystemBackTabAction.EXIT_APP,
            TabBackNavigationPolicy.decideSystemBack(
                canWebViewGoBack = false,
                isHomePage = true,
                tabCount = 1,
                isExternalIntentTab = false,
                nowElapsedMs = 6500L,
                lastExitPromptElapsedMs = 5000L
            )
        )
        // Final home tab: second press after 1500ms re-prompts.
        assertEquals(
            SystemBackTabAction.PROMPT_EXIT,
            TabBackNavigationPolicy.decideSystemBack(
                canWebViewGoBack = false,
                isHomePage = true,
                tabCount = 1,
                isExternalIntentTab = false,
                nowElapsedMs = 6501L,
                lastExitPromptElapsedMs = 5000L
            )
        )
    }
}
