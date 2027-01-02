package io.github.daisukikaffuchino.hoshimi.settings

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot

/**
 * Applies app-wide light/dark/system mode using [UiModeManager] on Android 12+ and
 * [AppCompatDelegate.setDefaultNightMode] on Android 10–11. Both paths automatically recreate
 * active [androidx.appcompat.app.AppCompatActivity] instances when the effective mode changes.
 */
object AppNightModeHelper {
    fun isSystemDarkMode(): Boolean =
        (Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    /**
     * Toggles the active night appearance. When the toggled target matches the current system
     * appearance, automatically reverts to [BrowserSettingsSnapshot.NIGHT_FOLLOW_SYSTEM].
     */
    fun computeToggledNightMode(currentlyDark: Boolean, systemDark: Boolean): Int {
        val targetDark = !currentlyDark
        return when {
            targetDark == systemDark -> BrowserSettingsSnapshot.NIGHT_FOLLOW_SYSTEM
            targetDark -> BrowserSettingsSnapshot.NIGHT_DARK
            else -> BrowserSettingsSnapshot.NIGHT_LIGHT
        }
    }

    fun apply(context: Context, mode: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(UiModeManager::class.java) ?: return
            val target = when (mode) {
                BrowserSettingsSnapshot.NIGHT_LIGHT -> UiModeManager.MODE_NIGHT_NO
                BrowserSettingsSnapshot.NIGHT_DARK -> UiModeManager.MODE_NIGHT_YES
                else -> UiModeManager.MODE_NIGHT_AUTO
            }
            runCatching { manager.setApplicationNightMode(target) }
        } else {
            val target = when (mode) {
                BrowserSettingsSnapshot.NIGHT_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
                BrowserSettingsSnapshot.NIGHT_DARK -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
            runCatching { AppCompatDelegate.setDefaultNightMode(target) }
        }
    }
}
