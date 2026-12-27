package io.github.daisukikaffuchino.hoshimi.settings

import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot
import org.junit.Assert.assertEquals
import org.junit.Test

class AppNightModeHelperTest {

    @Test
    fun toggledModeReturnsFollowSystemWhenMatchingSystemAppearance() {
        // Light app on dark system -> toggling to dark matches system -> follow system
        assertEquals(
            BrowserSettingsSnapshot.NIGHT_FOLLOW_SYSTEM,
            AppNightModeHelper.computeToggledNightMode(currentlyDark = false, systemDark = true)
        )
        // Dark app on light system -> toggling to light matches system -> follow system
        assertEquals(
            BrowserSettingsSnapshot.NIGHT_FOLLOW_SYSTEM,
            AppNightModeHelper.computeToggledNightMode(currentlyDark = true, systemDark = false)
        )
    }

    @Test
    fun toggledModeOverridesWhenDifferingFromSystemAppearance() {
        // Light app on light system -> force dark
        assertEquals(
            BrowserSettingsSnapshot.NIGHT_DARK,
            AppNightModeHelper.computeToggledNightMode(currentlyDark = false, systemDark = false)
        )
        // Dark app on dark system -> force light
        assertEquals(
            BrowserSettingsSnapshot.NIGHT_LIGHT,
            AppNightModeHelper.computeToggledNightMode(currentlyDark = true, systemDark = true)
        )
    }
}
