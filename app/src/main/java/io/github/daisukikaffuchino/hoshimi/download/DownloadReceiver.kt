package io.github.daisukikaffuchino.hoshimi.download

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Handles download notification controls (`PAUSE`, `PAUSE_ALL`, `RESUME`, `RESUME_ALL`, `REDOWNLOAD`).
 */
@AndroidEntryPoint
class DownloadReceiver : BroadcastReceiver() {

    @Inject
    lateinit var coordinator: DownloadCoordinator

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val taskId = intent.getLongExtra(DownloadService.EXTRA_TASK_ID, -1L)
        val pendingResult = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                when (action) {
                    ACTION_PAUSE -> if (taskId > 0L) coordinator.pauseTask(taskId)
                    ACTION_PAUSE_ALL -> coordinator.pauseAllActive()
                    ACTION_RESUME -> if (taskId > 0L) coordinator.resumeTask(taskId)
                    ACTION_RESUME_ALL -> coordinator.resumeAllPaused()
                    ACTION_REDOWNLOAD -> if (taskId > 0L) coordinator.redownloadTask(taskId)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_PAUSE = "io.github.daisukikaffuchino.hoshimi.download.PAUSE"
        const val ACTION_PAUSE_ALL = "io.github.daisukikaffuchino.hoshimi.download.PAUSE_ALL"
        const val ACTION_RESUME = "io.github.daisukikaffuchino.hoshimi.download.RESUME"
        const val ACTION_RESUME_ALL = "io.github.daisukikaffuchino.hoshimi.download.RESUME_ALL"
        const val ACTION_REDOWNLOAD = "io.github.daisukikaffuchino.hoshimi.download.REDOWNLOAD"
    }
}
