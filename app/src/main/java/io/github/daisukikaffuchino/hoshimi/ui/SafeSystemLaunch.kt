package io.github.daisukikaffuchino.hoshimi.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Parcelable
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.annotation.StringRes
import io.github.daisukikaffuchino.hoshimi.R
import androidx.core.net.toUri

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

    fun openUrlInOtherApp(
        context: Context,
        url: String,
        chooserTitle: CharSequence
    ): Boolean {
        val uri = runCatching { url.toUri() }.getOrNull() ?: return false
        val baseIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
        }
        val matches = runCatching {
            context.packageManager.queryIntentActivities(baseIntent, PackageManager.MATCH_DEFAULT_ONLY)
        }.getOrDefault(emptyList())
        val seen = HashSet<String>()
        val targets = ArrayList<Intent>()
        for (info in matches) {
            val ai = info.activityInfo ?: continue
            if (ai.packageName == context.packageName) continue
            val key = "${ai.packageName}/${ai.name}"
            if (!seen.add(key)) continue
            targets += Intent(Intent.ACTION_VIEW, uri).apply {
                setClassName(ai.packageName, ai.name)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        if (targets.isEmpty()) {
            Toast.makeText(context, R.string.open_in_other_app_none_toast, Toast.LENGTH_SHORT).show()
            return false
        }
        return if (targets.size == 1) {
            startActivitySafely(context, targets.first(), R.string.open_in_other_app_none_toast)
        } else {
            val chooser = Intent.createChooser(targets.first(), chooserTitle).apply {
                putExtra(
                    Intent.EXTRA_INITIAL_INTENTS,
                    targets.drop(1).toTypedArray<Parcelable>()
                )
            }
            startActivitySafely(context, chooser, R.string.open_in_other_app_none_toast)
        }
    }

    fun hasTtsEngine(context: Context): Boolean = runCatching {
        context.packageManager.queryIntentServices(
            Intent("android.intent.action.TTS_SERVICE"),
            0
        ).isNotEmpty()
    }.getOrDefault(false)
}
