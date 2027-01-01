package io.github.daisukikaffuchino.hoshimi.settings

/**
 * Host contract implemented by [SettingsActivity] for child Fragments hosted inside
 * `settingsFragmentContainer`.
 */
interface SettingsHostNavigator {
    /** Triggers host back navigation (pops Fragment back stack or finishes standalone host). */
    fun navigateBackFromFragment()

    /** Navigates to [io.github.daisukikaffuchino.hoshimi.adblock.AdBlockFragment] on top of the current Fragment. */
    fun openAdBlockFragment()

    /** Called after [ThemeColorPickerFragment] persists a newly chosen theme color. */
    fun onThemeColorApplied()
}
