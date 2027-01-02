package io.github.daisukikaffuchino.hoshimi.onboarding

import android.content.Context
import androidx.core.content.edit

/**
 * Synchronous SharedPreferences gate checked before ShellActivity inflates its layout,
 * avoiding a flash of browser chrome on first launch.
 */
object OnboardingStore {
    private const val PREFS_NAME = "hoshimi_onboarding"
    private const val KEY_COMPLETED = "onboarding_completed"

    fun isCompleted(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_COMPLETED, false)

    fun markCompleted(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putBoolean(KEY_COMPLETED, true)
            }
    }

    fun reset(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putBoolean(KEY_COMPLETED, false)
            }
    }
}
