package io.github.daisukikaffuchino.hoshimi.settings

import android.app.UiModeManager
import android.content.Context
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot

/**
 * Applies app-wide light/dark/system mode without requiring AppCompatActivity inheritance.
 */
object AppNightModeHelper {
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
