package io.github.daisukikaffuchino.hoshimi.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.annotation.StringRes
import io.github.daisukikaffuchino.hoshimi.R

/**
 * Centralized safe launchers for system Activities, SAF pickers, share sheets, and TTS checks.
 * Prevents `ActivityNotFoundException` crashes on stripped ROMs/emulators missing system apps.
 */
object SafeSystemLaunch {
    fun <I> ActivityResultLauncher<I>.launchSafely(
        context: Context,
        input: I,
        @StringRes unavailableMessageRes: Int = R.string.system_picker_unavailable_toast
    ): Boolean = runCatching {
        launch(input)
        true
    }.onFailure {
        Toast.makeText(context, unavailableMessageRes, Toast.LENGTH_SHORT).show()
    }.getOrDefault(false)

    fun startActivitySafely(
        context: Context,
        intent: Intent,
        @StringRes unavailableMessageRes: Int = R.string.system_action_unavailable_toast
    ): Boolean = runCatching {
        context.startActivity(intent)
        true
    }.onFailure {
        Toast.makeText(context, unavailableMessageRes, Toast.LENGTH_SHORT).show()
    }.getOrDefault(false)

    fun shareTextSafely(
        context: Context,
        text: String,
        chooserTitle: CharSequence
    ): Boolean {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        return startActivitySafely(
            context = context,
            intent = Intent.createChooser(intent, chooserTitle),
            unavailableMessageRes = R.string.system_share_unavailable_toast
        )
    }

    fun hasTtsEngine(context: Context): Boolean = runCatching {
        context.packageManager.queryIntentServices(
            Intent("android.intent.action.TTS_SERVICE"),
            0
        ).isNotEmpty()
    }.getOrDefault(false)
}
