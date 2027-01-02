package io.github.daisukikaffuchino.hoshimi.download

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.HoshimiApplication
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.data.db.dao.DownloadDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject

/**
 * Foreground download service (`foregroundServiceType="dataSync"`).
 *
 * Implements mandatory Android 15+ [onTimeout] handler: upon approaching the 6-hour `dataSync`
 * quota, safely pauses all active chunk workers, flushes Room state, posts a tap-to-resume
 * notification, and invokes [stopSelf] immediately to prevent `RemoteServiceException`.
 */
@AndroidEntryPoint
class DownloadService : Service() {

    @Inject
    lateinit var coordinator: DownloadCoordinator

    @Inject
    lateinit var downloadDao: DownloadDao

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var notificationObserverJob: Job? = null
    private var isForegroundPromoted: Boolean = false
    private val pendingStartCommands = AtomicInteger(0)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureForeground()
        observeTasksForNotification()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureForeground()
        when (intent?.action) {
            ACTION_START_TASK -> {
                val taskId = intent.getLongExtra(EXTRA_TASK_ID, -1L)
                if (taskId > 0L) {
                    coordinator.startTaskInService(taskId) {
                        serviceScope.launch { stopIfIdle() }
                    }
                }
            }

            ACTION_PAUSE_ALL -> {
                serviceScope.launch {
                    coordinator.pauseAllActive()
                    stopSelf()
                }
            }

            ACTION_RESUME_ALL -> {
                pendingStartCommands.incrementAndGet()
                serviceScope.launch {
                    try {
                        coordinator.resumeAllPaused()
                    } finally {
                        pendingStartCommands.decrementAndGet()
                        stopIfIdle()
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    /**
     * Mandatory Android 15+ `dataSync` 6-hour FGS quota timeout handler.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        coordinator.pauseAllActiveAsync()
        postTimeoutResumeNotification()
        isForegroundPromoted = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    override fun onDestroy() {
        isForegroundPromoted = false
        notificationObserverJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun observeTasksForNotification() {
        notificationObserverJob = serviceScope.launch {
            downloadDao.observeTasks().collect { tasks ->
                val running = tasks.filter {
                    it.state == DownloadState.RUNNING || it.state == DownloadState.QUEUED
                }
                if (running.isEmpty() && coordinator.activeTaskCount() == 0) {
                    stopIfIdle()
                    return@collect
                }
                val primary = running.firstOrNull()
                val title = if (running.size <= 1) {
                    primary?.name ?: getString(R.string.download_notif_preparing)
                } else {
                    getString(R.string.download_notif_multi_title, running.size)
                }
                val progress = if (primary != null && primary.totalSize > 0L) {
                    ((primary.downloadedSize * 100L) / primary.totalSize).toInt().coerceIn(0, 100)
                } else {
                    -1
                }
                val nm = getSystemService(NotificationManager::class.java)
                nm?.notify(NOTIFICATION_ID, buildProgressNotification(running.size, title, progress))
            }
        }
    }

    private fun stopIfIdle() {
        if (pendingStartCommands.get() == 0 && coordinator.activeTaskCount() == 0) {
            isForegroundPromoted = false
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun ensureForeground() {
        if (isForegroundPromoted) return
        val ok = startForegroundSafe(
            buildProgressNotification(
                activeCount = maxOf(1, coordinator.activeTaskCount()),
                title = getString(R.string.download_notif_preparing),
                progress = -1
            )
        )
        if (!ok) stopSelf()
    }

    private fun startForegroundSafe(notification: Notification): Boolean {
        return runCatching {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
            isForegroundPromoted = true
            true
        }.getOrDefault(false)
    }

    private fun buildProgressNotification(
        activeCount: Int,
        title: String,
        progress: Int
    ): Notification {
        val openDownloadsIntent = PendingIntent.getActivity(
            this,
            0,
            DownloadsActivity.createIntent(this),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pauseAllIntent = PendingIntent.getBroadcast(
            this,
            1,
            Intent(this, DownloadReceiver::class.java).apply {
                action = DownloadReceiver.ACTION_PAUSE_ALL
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, HoshimiApplication.CHANNEL_DOWNLOADS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(
                when {
                    progress < 0 -> getString(R.string.download_notif_running)
                    activeCount <= 1 -> "$progress%"
                    else -> getString(R.string.download_notif_progress_multi, progress, activeCount)
                }
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openDownloadsIntent)
            .addAction(
                android.R.drawable.ic_media_pause,
                getString(R.string.download_action_pause_all),
                pauseAllIntent
            )

        if (progress >= 0) {
            builder.setProgress(100, progress, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    private fun postTimeoutResumeNotification() {
        val openDownloadsIntent = PendingIntent.getActivity(
            this,
            3,
            DownloadsActivity.createIntent(this),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val resumeIntent = PendingIntent.getBroadcast(
            this,
            2,
            Intent(this, DownloadReceiver::class.java).apply {
                action = DownloadReceiver.ACTION_RESUME_ALL
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, HoshimiApplication.CHANNEL_ALERTS)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(getString(R.string.download_timeout_title))
            .setContentText(getString(R.string.download_timeout_text))
            .setAutoCancel(true)
            .setContentIntent(openDownloadsIntent)
            .addAction(
                android.R.drawable.ic_media_play,
                getString(R.string.download_action_resume),
                resumeIntent
            )
            .build()
        getSystemService(NotificationManager::class.java)?.notify(TIMEOUT_NOTIFICATION_ID, notification)
    }

    companion object {
        const val ACTION_START_TASK = "io.github.daisukikaffuchino.hoshimi.download.START_TASK"
        const val ACTION_PAUSE_ALL = "io.github.daisukikaffuchino.hoshimi.download.PAUSE_ALL"
        const val ACTION_RESUME_ALL = "io.github.daisukikaffuchino.hoshimi.download.RESUME_ALL"
        const val EXTRA_TASK_ID = "extra_task_id"

        private const val NOTIFICATION_ID = 2001
        private const val TIMEOUT_NOTIFICATION_ID = 2002
    }
}
