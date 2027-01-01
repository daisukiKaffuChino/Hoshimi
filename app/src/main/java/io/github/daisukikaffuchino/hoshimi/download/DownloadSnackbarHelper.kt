package io.github.daisukikaffuchino.hoshimi.download

import android.app.Activity
import android.view.View
import com.google.android.material.snackbar.Snackbar
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.shell.FloatingPromptHost

/**
 * Displays download-started and download-completed notices with a direct action
 * to open [DownloadsActivity]. Routes through [FloatingPromptHost] when available
 * (unifying all transient notices in the browser shell pill bar) and falls back to Snackbar elsewhere.
 */
object DownloadSnackbarHelper {

    fun showDownloadStarted(activity: Activity, fileName: String? = null) {
        if (activity.isFinishing || activity.isDestroyed) return
        val message = if (!fileName.isNullOrBlank()) {
            activity.getString(R.string.download_started_snackbar, fileName)
        } else {
            activity.getString(R.string.download_started_snackbar_generic)
        }
        show(activity, message)
    }

    fun showDownloadCompleted(activity: Activity, message: String) {
        if (activity.isFinishing || activity.isDestroyed) return
        show(activity, message)
    }

    private fun show(activity: Activity, message: String) {
        val openDownloads = {
            if (!activity.isFinishing && !activity.isDestroyed) {
                activity.startActivity(DownloadsActivity.createIntent(activity))
            }
        }
        if (activity is FloatingPromptHost) {
            activity.showFloatingPrompt(
                iconRes = R.drawable.ic_sym_download,
                message = message,
                actionLabel = activity.getString(R.string.download_snackbar_view),
                onAction = openDownloads
            )
            return
        }
        val rootView = activity.findViewById<View>(android.R.id.content) ?: return
        val snackbar = Snackbar.make(rootView, message, Snackbar.LENGTH_LONG)
            .setAction(R.string.download_snackbar_view) { openDownloads() }
        val bottomBar = activity.findViewById<View>(R.id.bottomBar)
        if (bottomBar != null && bottomBar.visibility == View.VISIBLE) {
            snackbar.setAnchorView(bottomBar)
        }
        snackbar.show()
    }
}
