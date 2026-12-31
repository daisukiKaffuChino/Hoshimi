package io.github.daisukikaffuchino.hoshimi.download

import android.app.Activity
import android.view.View
import com.google.android.material.snackbar.Snackbar
import io.github.daisukikaffuchino.hoshimi.R

/**
 * Displays download-started and download-completed Snackbars with a direct action
 * to open [DownloadsActivity], anchored above the browser bottom bar when present.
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
        val rootView = activity.findViewById<View>(android.R.id.content) ?: return
        val snackbar = Snackbar.make(rootView, message, Snackbar.LENGTH_LONG)
            .setAction(R.string.download_snackbar_view) {
                if (!activity.isFinishing && !activity.isDestroyed) {
                    activity.startActivity(DownloadsActivity.createIntent(activity))
                }
            }
        val bottomBar = activity.findViewById<View>(R.id.bottomBar)
        if (bottomBar != null && bottomBar.visibility == View.VISIBLE) {
            snackbar.setAnchorView(bottomBar)
        }
        snackbar.show()
    }
}
