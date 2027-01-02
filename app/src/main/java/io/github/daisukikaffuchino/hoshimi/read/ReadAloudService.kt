package io.github.daisukikaffuchino.hoshimi.read

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.HoshimiApplication
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import io.github.daisukikaffuchino.hoshimi.ui.SafeSystemLaunch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

data class ReadAloudUiState(
    val active: Boolean = false,
    val isPlaying: Boolean = false,
    val title: String = "",
    val currentIndex: Int = 0,
    val totalSegments: Int = 0,
    val speechRate: Float = 1.0f
)

/**
 * Foreground TTS playback service (`foregroundServiceType="mediaPlayback"`).
 * Uses Android's native `TextToSpeech` + `MediaSession` + `AudioFocusRequest`,
 * persists speech rate (`readaloudspeed`), and discovers third-party TTS engines through
 * `<queries><intent><action android:name="android.intent.action.TTS_SERVICE"/></intent></queries>`.
 */
@AndroidEntryPoint
class ReadAloudService : Service(), TextToSpeech.OnInitListener {

    @Inject
    lateinit var preferences: BrowserPreferences

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var mediaSession: MediaSession? = null
    private var audioManager: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    private var title: String = "Hoshimi Read Aloud"
    private var segments: List<String> = emptyList()
    private var currentIndex: Int = 0
    private var isPlaying: Boolean = false
    private var pausedByTransientFocusLoss: Boolean = false
    private var speechRate: Float = 1.0f
    private var isForegroundPromoted: Boolean = false
    private var startCommandReceived: Boolean = false
    private var pendingStopAfterInit: Boolean = false
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureForeground()
        audioManager = getSystemService(AudioManager::class.java)
        setupMediaSession()
        tts = runCatching { TextToSpeech(this, this) }.getOrNull()
        if (tts == null) {
            pendingStopAfterInit = true
            mainHandler.post {
                Toast.makeText(this, R.string.readaloud_init_failed_toast, Toast.LENGTH_SHORT).show()
            }
        }
        scope.launch {
            speechRate = preferences.settingsFlow.first().readAloudSpeed
            if (ttsReady) tts?.setSpeechRate(speechRate)
            if (_uiState.value.active) publishUiState(active = true)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startCommandReceived = true
        if (intent?.action != ACTION_STOP) {
            ensureForeground()
        }
        if (pendingStopAfterInit) {
            stopPlaybackAndSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_START -> {
                title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { getString(R.string.app_name) }
                val rawText = pendingTextRef.getAndSet(null)
                    ?: intent.getStringExtra(EXTRA_TEXT).orEmpty()
                segments = ReadAloudTextSplitter.split(rawText)
                currentIndex = 0
                if (segments.isEmpty()) {
                    stopPlaybackAndSelf()
                    return START_NOT_STICKY
                }
                pausedByTransientFocusLoss = false
                isPlaying = true
                publishUiState(active = true)
                if (ttsReady) {
                    speakCurrentSegment()
                } else {
                    updateNotificationAndSession()
                }
            }

            ACTION_PLAY -> {
                if (segments.isNotEmpty()) {
                    pausedByTransientFocusLoss = false
                    isPlaying = true
                    if (ttsReady) speakCurrentSegment()
                }
            }

            ACTION_PAUSE -> pausePlayback()
            ACTION_REWIND -> stepSegment(-1)
            ACTION_FAST_FORWARD -> stepSegment(+1)
            ACTION_CYCLE_SPEED -> cycleSpeed()
            ACTION_STOP -> stopPlaybackAndSelf()
        }
        return START_NOT_STICKY
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            mainHandler.post {
                Toast.makeText(this, R.string.readaloud_init_failed_toast, Toast.LENGTH_SHORT).show()
                if (startCommandReceived) {
                    stopPlaybackAndSelf()
                } else {
                    pendingStopAfterInit = true
                }
            }
            return
        }
        ttsReady = true
        tts?.setSpeechRate(speechRate)
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                scope.launch {
                    if (!isPlaying) return@launch
                    if (currentIndex + 1 < segments.size) {
                        currentIndex += 1
                        speakCurrentSegment()
                    } else {
                        stopPlaybackAndSelf()
                    }
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                scope.launch { pausePlayback() }
            }
        })
        if (isPlaying && segments.isNotEmpty()) {
            speakCurrentSegment()
        }
    }

    override fun onDestroy() {
        _uiState.value = ReadAloudUiState()
        abandonAudioFocus()
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        runCatching {
            mediaSession?.isActive = false
            mediaSession?.release()
        }
        scope.cancel()
        super.onDestroy()
    }

    private fun setupMediaSession() {
        val session = MediaSession(this, "HoshimiReadAloud")
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() {
                if (segments.isNotEmpty()) {
                    pausedByTransientFocusLoss = false
                    isPlaying = true
                    if (ttsReady) speakCurrentSegment()
                }
            }

            override fun onPause() = pausePlayback()
            override fun onRewind() = stepSegment(-1)
            override fun onFastForward() = stepSegment(+1)
            override fun onStop() = stopPlaybackAndSelf()
        })
        session.isActive = true
        mediaSession = session
    }

    private fun speakCurrentSegment() {
        val text = segments.getOrNull(currentIndex) ?: run {
            stopPlaybackAndSelf()
            return
        }
        ensureAudioFocus()
        tts?.setSpeechRate(speechRate)
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "hoshimi_seg_$currentIndex")
        updateNotificationAndSession()
    }

    private fun pausePlayback() {
        pausedByTransientFocusLoss = false
        isPlaying = false
        tts?.stop()
        abandonAudioFocus()
        updateNotificationAndSession()
    }

    private fun suspendForTransientAudioFocusLoss() {
        pausedByTransientFocusLoss = true
        isPlaying = false
        tts?.stop()
        updateNotificationAndSession()
    }

    private fun stepSegment(delta: Int) {
        if (segments.isEmpty()) return
        currentIndex = (currentIndex + delta).coerceIn(0, segments.lastIndex)
        if (isPlaying && ttsReady) {
            speakCurrentSegment()
        } else {
            updateNotificationAndSession()
        }
    }

    private fun cycleSpeed() {
        val next = when {
            speechRate < 0.9f -> 1.0f
            speechRate < 1.15f -> 1.25f
            speechRate < 1.4f -> 1.5f
            speechRate < 1.85f -> 2.0f
            else -> 0.75f
        }
        speechRate = next
        scope.launch(Dispatchers.IO) {
            preferences.setReadAloudSpeed(next)
        }
        if (ttsReady) {
            tts?.setSpeechRate(speechRate)
            if (isPlaying) speakCurrentSegment() else updateNotificationAndSession()
        } else {
            publishUiState(active = segments.isNotEmpty())
        }
    }

    private fun stopPlaybackAndSelf() {
        pausedByTransientFocusLoss = false
        isPlaying = false
        tts?.stop()
        abandonAudioFocus()
        _uiState.value = ReadAloudUiState()
        isForegroundPromoted = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun ensureAudioFocus() {
        if (audioFocusRequest != null) return
        val am = audioManager ?: return
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setOnAudioFocusChangeListener { change ->
                mainHandler.post { handleAudioFocusChange(change) }
            }
            .build()
        audioFocusRequest = req
        am.requestAudioFocus(req)
    }

    private fun handleAudioFocusChange(change: Int) {
        when (
            evaluateAudioFocusChange(
                change = change,
                isPlaying = isPlaying,
                pausedByTransientLoss = pausedByTransientFocusLoss,
                hasSegments = segments.isNotEmpty()
            )
        ) {
            AudioFocusDirective.SUSPEND_KEEP_FOCUS -> suspendForTransientAudioFocusLoss()
            AudioFocusDirective.PAUSE_ABANDON_FOCUS -> pausePlayback()
            AudioFocusDirective.RESUME_PLAYBACK -> {
                pausedByTransientFocusLoss = false
                isPlaying = true
                if (ttsReady) {
                    speakCurrentSegment()
                } else {
                    updateNotificationAndSession()
                }
            }
            AudioFocusDirective.IGNORE -> Unit
        }
    }

    private fun abandonAudioFocus() {
        val req = audioFocusRequest ?: return
        audioManager?.abandonAudioFocusRequest(req)
        audioFocusRequest = null
    }

    private fun publishUiState(active: Boolean) {
        _uiState.value = if (!active) {
            ReadAloudUiState()
        } else {
            ReadAloudUiState(
                active = true,
                isPlaying = isPlaying,
                title = title,
                currentIndex = currentIndex,
                totalSegments = segments.size,
                speechRate = speechRate
            )
        }
    }

    private fun updateNotificationAndSession() {
        publishUiState(active = segments.isNotEmpty())
        val stateCode = if (isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        val pbState = PlaybackState.Builder()
            .setActions(
                PlaybackState.ACTION_PLAY or
                    PlaybackState.ACTION_PAUSE or
                    PlaybackState.ACTION_REWIND or
                    PlaybackState.ACTION_FAST_FORWARD or
                    PlaybackState.ACTION_STOP
            )
            .setState(stateCode, currentIndex.toLong(), speechRate)
            .build()
        mediaSession?.setPlaybackState(pbState)
        getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun ensureForeground() {
        if (isForegroundPromoted) return
        val ok = startForegroundSafe(buildNotification())
        if (!ok) stopSelf()
    }

    private fun startForegroundSafe(notification: Notification): Boolean {
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }
        return runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
            isForegroundPromoted = true
            true
        }.getOrDefault(false)
    }

    private fun buildNotification(): Notification {
        val progressText = if (segments.isNotEmpty()) {
            "${currentIndex + 1}/${segments.size}  ${speechRate}x"
        } else {
            getString(R.string.readaloud_preparing)
        }
        val playPauseAction = if (isPlaying) ACTION_PAUSE else ACTION_PLAY
        val playPauseLabel = getString(if (isPlaying) R.string.readaloud_pause else R.string.readaloud_play)

        return NotificationCompat.Builder(this, HoshimiApplication.CHANNEL_READ_ALOUD)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(title)
            .setContentText(progressText)
            .setOngoing(isPlaying || pausedByTransientFocusLoss)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_media_rew, getString(R.string.readaloud_prev), broadcastAction(ACTION_REWIND, 1))
            .addAction(
                if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                playPauseLabel,
                broadcastAction(playPauseAction, 2)
            )
            .addAction(android.R.drawable.ic_media_ff, getString(R.string.readaloud_next), broadcastAction(ACTION_FAST_FORWARD, 3))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, getString(R.string.readaloud_stop), broadcastAction(ACTION_STOP, 4))
            .build()
    }

    private fun broadcastAction(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getBroadcast(
            this,
            requestCode,
            Intent(this, ReadAloudReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    enum class AudioFocusDirective {
        IGNORE,
        SUSPEND_KEEP_FOCUS,
        PAUSE_ABANDON_FOCUS,
        RESUME_PLAYBACK
    }

    companion object {
        const val ACTION_START = "io.github.daisukikaffuchino.hoshimi.readaloud.START"
        const val ACTION_PLAY = "io.github.daisukikaffuchino.hoshimi.readaloud.PLAY"
        const val ACTION_PAUSE = "io.github.daisukikaffuchino.hoshimi.readaloud.PAUSE"
        const val ACTION_REWIND = "io.github.daisukikaffuchino.hoshimi.readaloud.REWIND"
        const val ACTION_FAST_FORWARD = "io.github.daisukikaffuchino.hoshimi.readaloud.FAST_FORWARD"
        const val ACTION_CYCLE_SPEED = "io.github.daisukikaffuchino.hoshimi.readaloud.CYCLE_SPEED"
        const val ACTION_STOP = "io.github.daisukikaffuchino.hoshimi.readaloud.STOP"

        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_TEXT = "extra_text"
        private const val NOTIFICATION_ID = 2101
        private val pendingTextRef = java.util.concurrent.atomic.AtomicReference<String?>(null)
        private val _uiState = MutableStateFlow(ReadAloudUiState())
        val uiState: StateFlow<ReadAloudUiState> = _uiState.asStateFlow()

        fun evaluateAudioFocusChange(
            change: Int,
            isPlaying: Boolean,
            pausedByTransientLoss: Boolean,
            hasSegments: Boolean
        ): AudioFocusDirective = when (change) {
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (isPlaying) AudioFocusDirective.SUSPEND_KEEP_FOCUS else AudioFocusDirective.IGNORE
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                if (isPlaying || pausedByTransientLoss) {
                    AudioFocusDirective.PAUSE_ABANDON_FOCUS
                } else {
                    AudioFocusDirective.IGNORE
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (pausedByTransientLoss && hasSegments) {
                    AudioFocusDirective.RESUME_PLAYBACK
                } else {
                    AudioFocusDirective.IGNORE
                }
            }
            else -> AudioFocusDirective.IGNORE
        }

        fun formatSpeedBadge(rate: Float): String {
            val safe = rate.coerceIn(0.5f, 2.5f)
            return String.format(Locale.US, "%.2f", safe).trimEnd('0').let {
                if (it.endsWith('.')) "${it}0x" else "${it}x"
            }
        }

        fun sendControlAction(context: Context, action: String) {
            if (!_uiState.value.active) return
            val intent = Intent(context, ReadAloudService::class.java).setAction(action)
            runCatching { context.startService(intent) }
        }

        fun startReading(context: Context, title: String, text: String): Boolean {
            if (!SafeSystemLaunch.hasTtsEngine(context)) {
                return false
            }
            pendingTextRef.set(text)
            val intent = Intent(context, ReadAloudService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TITLE, title)
            }
            return runCatching {
                androidx.core.content.ContextCompat.startForegroundService(context, intent)
                true
            }.onFailure {
                pendingTextRef.set(null)
            }.getOrDefault(false)
        }
    }
}
