package io.github.daisukikaffuchino.hoshimi.video

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogChoices
import io.github.daisukikaffuchino.hoshimi.ui.MotionTokens
import kotlin.math.abs

/**
 * Fullscreen HTML5 video overlay hosting:
 * - Translucent auto-hiding top control bar (Exit, Title, Speed selector, Orientation switcher, PiP, Gestures)
 * - Gestures: horizontal seek, left-half brightness, right-half volume, long-press speed boost, double-tap play/pause
 * - Center HUD pill and top-center hold-speed indicator
 * - Safe orientation handling respecting Android 16+ large-screen restrictions
 */
class FullscreenVideoOverlayView(
    private val activity: Activity,
    private val webViewProvider: () -> WebView?,
    private val supportsPip: Boolean,
    initialTitle: String,
    initialGestureMask: Int,
    initialOrientationMode: Int,
    private val onExitRequested: () -> Unit,
    private val onExternalPlayerRequested: () -> Unit,
    private val onPipRequested: () -> Unit,
    private val onGestureMaskChanged: (Int) -> Unit,
    private val onOrientationModeChanged: (Int) -> Unit
) : FrameLayout(activity) {

    private val handler = Handler(Looper.getMainLooper())
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val canChangeOrientation: Boolean =
        !(Build.VERSION.SDK_INT >= 36 && resources.configuration.smallestScreenWidthDp >= 600)

    private var gestureMask: Int = initialGestureMask
    private var orientationMode: Int = initialOrientationMode
    private var currentPlaybackRate: Float = 1.0f
    private var videoWidth: Int = 0
    private var videoHeight: Int = 0
    private var videoDurationSec: Double = -1.0
    private var isInPipMode: Boolean = false
    private var isReleased: Boolean = false

    private val topBar: LinearLayout
    private val titleView: TextView
    private val speedButton: TextView
    private val orientationButton: ImageButton
    private val externalPlayerButton: ImageButton
    private val pipButton: ImageButton
    private val gesturesButton: ImageButton

    private val hudPill: LinearLayout
    private val hudIcon: ImageView
    private val hudText: TextView
    private val hudProgress: ProgressBar

    private val holdSpeedPill: LinearLayout
    private val holdSpeedText: TextView

    private val autoHideBarRunnable = Runnable { setTopBarVisible(false) }
    private val hideHudRunnable = Runnable { hideHud() }
    private val holdTriggerRunnable = Runnable { beginHoldSpeed() }

    private var dragMode = DragMode.NONE
    private var downX = 0f
    private var downY = 0f
    private var lastTapUpTime = 0L
    private var lastTapX = 0f
    private var lastTapY = 0f
    private var isHoldingSpeed = false
    private var isTouchOnTopBar = false
    private var pendingSeekDeltaSec = 0
    private var startBrightness = 0.5f
    private var startVolume = 0
    private var maxVolume = 15

    private val pendingSingleTapRunnable = Runnable {
        if (!isReleased && !isInPipMode && !isHoldingSpeed) {
            setTopBarVisible(topBar.alpha < 0.5f || topBar.visibility != View.VISIBLE)
        }
    }

    private enum class DragMode { NONE, SEEK, BRIGHTNESS, VOLUME }

    init {
        setBackgroundColor(Color.BLACK)
        isClickable = true
        isFocusable = true

        // Top translucent gradient bar
        val density = resources.displayMetrics.density
        topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x99000000.toInt(), 0x00000000)
            )
            val padH = (8 * density).toInt()
            val padV = (8 * density).toInt()
            setPadding(padH, padV, padH, (18 * density).toInt())
        }

        val exitButton = makeToolbarIconButton(
            R.drawable.ic_sym_arrow_back,
            context.getString(R.string.video_exit_fullscreen)
        ) {
            onExitRequested()
        }
        topBar.addView(exitButton, iconButtonLp(density))

        titleView = TextView(context).apply {
            text = initialTitle
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            setPadding((4 * density).toInt(), 0, (8 * density).toInt(), 0)
        }
        topBar.addView(titleView, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        speedButton = TextView(context).apply {
            text = VideoPlaybackBridge.formatSpeedLabel(currentPlaybackRate)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
            minWidth = (48 * density).toInt()
            minHeight = (40 * density).toInt()
            setPadding((10 * density).toInt(), 0, (10 * density).toInt(), 0)
            background = GradientDrawable().apply {
                setColor(0x55000000)
                cornerRadius = 18 * density
                setStroke((1 * density).toInt(), 0x66FFFFFF)
            }
            contentDescription = context.getString(R.string.video_speed_desc, text)
            setOnClickListener {
                resetAutoHideTimer()
                showSpeedDialog()
            }
        }
        topBar.addView(
            speedButton,
            LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, (36 * density).toInt()).apply {
                marginEnd = (6 * density).toInt()
            }
        )

        orientationButton = makeToolbarIconButton(
            R.drawable.ic_sym_screen_rotation,
            context.getString(R.string.video_orientation_title)
        ) {
            resetAutoHideTimer()
            showOrientationDialog()
        }
        orientationButton.visibility = if (canChangeOrientation) View.VISIBLE else View.GONE
        topBar.addView(orientationButton, iconButtonLp(density))

        externalPlayerButton = makeToolbarIconButton(
            R.drawable.ic_sym_open_in_new,
            context.getString(R.string.video_external_player_desc)
        ) {
            resetAutoHideTimer()
            onExternalPlayerRequested()
        }
        topBar.addView(externalPlayerButton, iconButtonLp(density))

        pipButton = makeToolbarIconButton(
            R.drawable.ic_sym_picture_in_picture,
            context.getString(R.string.video_pip_desc)
        ) {
            resetAutoHideTimer()
            onPipRequested()
        }
        pipButton.visibility = if (supportsPip) View.VISIBLE else View.GONE
        topBar.addView(pipButton, iconButtonLp(density))

        gesturesButton = makeToolbarIconButton(
            R.drawable.ic_sym_tune,
            context.getString(R.string.video_gestures_title)
        ) {
            resetAutoHideTimer()
            showGesturesDialog()
        }
        topBar.addView(gesturesButton, iconButtonLp(density))

        addView(
            topBar,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP)
        )

        // Center feedback HUD pill (seek, brightness, volume, play/pause)
        hudPill = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
            background = GradientDrawable().apply {
                setColor(0xCC111827.toInt())
                cornerRadius = 12 * density
            }
            val padH = (20 * density).toInt()
            val padV = (14 * density).toInt()
            setPadding(padH, padV, padH, padV)
        }
        hudIcon = ImageView(context).apply {
            setColorFilter(Color.WHITE)
        }
        hudPill.addView(hudIcon, LinearLayout.LayoutParams((28 * density).toInt(), (28 * density).toInt()))
        hudText = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, (6 * density).toInt(), 0, (4 * density).toInt())
        }
        hudPill.addView(hudText)
        hudProgress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 50
            progressTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0x44FFFFFF)
        }
        hudPill.addView(
            hudProgress,
            LinearLayout.LayoutParams((112 * density).toInt(), (4 * density).toInt())
        )
        addView(
            hudPill,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        )

        // Top-center hold-speed badge
        holdSpeedPill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            background = GradientDrawable().apply {
                setColor(0xCC111827.toInt())
                cornerRadius = 20 * density
            }
            setPadding((14 * density).toInt(), (8 * density).toInt(), (16 * density).toInt(), (8 * density).toInt())
        }
        holdSpeedPill.addView(
            ImageView(context).apply {
                setImageResource(R.drawable.ic_sym_fast_forward)
                setColorFilter(Color.WHITE)
            },
            LinearLayout.LayoutParams((18 * density).toInt(), (18 * density).toInt()).apply {
                marginEnd = (6 * density).toInt()
            }
        )
        holdSpeedText = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        }
        holdSpeedPill.addView(holdSpeedText)
        addView(
            holdSpeedPill,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = (56 * density).toInt()
            }
        )

        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val padH = (8 * density).toInt()
            val padTop = (8 * density).toInt()
            topBar.setPadding(padH + bars.left, padTop + bars.top, padH + bars.right, (18 * density).toInt())
            val lp = holdSpeedPill.layoutParams as LayoutParams
            lp.topMargin = bars.top + (56 * density).toInt()
            holdSpeedPill.layoutParams = lp
            insets
        }
    }

    fun attachCustomView(customView: View) {
        addView(
            customView,
            0,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        )
        applyOrientationForMode()
        refreshVideoInfoAndOrientation()
        resetAutoHideTimer()
    }

    fun refreshVideoInfoAndOrientation() {
        if (isReleased) return
        VideoPlaybackBridge.queryVideoInfo(webViewProvider()) { info ->
            if (isReleased || info == null) return@queryVideoInfo
            currentPlaybackRate = info.playbackRate
            videoWidth = info.videoWidth
            videoHeight = info.videoHeight
            videoDurationSec = info.duration
            updateSpeedButtonLabel()
            if (orientationMode == BrowserSettingsSnapshot.VIDEO_ORIENT_AUTO) {
                applyOrientationForMode()
            }
        }
    }

    fun setInPipMode(inPip: Boolean) {
        isInPipMode = inPip
        if (inPip) {
            handler.removeCallbacks(autoHideBarRunnable)
            handler.removeCallbacks(holdTriggerRunnable)
            handler.removeCallbacks(pendingSingleTapRunnable)
            topBar.visibility = View.GONE
            hudPill.visibility = View.GONE
            holdSpeedPill.visibility = View.GONE
        } else {
            topBar.visibility = View.VISIBLE
            topBar.alpha = 1f
            resetAutoHideTimer()
        }
    }

    fun release() {
        isReleased = true
        handler.removeCallbacksAndMessages(null)
        if (isHoldingSpeed) {
            isHoldingSpeed = false
            VideoPlaybackBridge.endHoldSpeed(webViewProvider())
        }
        val lp = activity.window.attributes
        if (lp.screenBrightness != WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) {
            lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            activity.window.attributes = lp
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (isInPipMode) return super.dispatchTouchEvent(ev)

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX
                downY = ev.rawY
                dragMode = DragMode.NONE
                pendingSeekDeltaSec = 0
                isTouchOnTopBar = isPointInsideTopBar(ev.rawX, ev.rawY)
                if (isTouchOnTopBar) {
                    resetAutoHideTimer()
                    return super.dispatchTouchEvent(ev)
                }

                val lp = activity.window.attributes
                startBrightness = if (lp.screenBrightness in 0f..1f) lp.screenBrightness else 0.5f
                if (audioManager != null) {
                    maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                    startVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                }
                if ((gestureMask and BrowserSettingsSnapshot.VIDEO_GESTURE_HOLD_SPEED) != 0) {
                    handler.postDelayed(holdTriggerRunnable, 400L)
                }
                super.dispatchTouchEvent(ev)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (isTouchOnTopBar) return super.dispatchTouchEvent(ev)
                if (isHoldingSpeed) return true

                val dx = ev.rawX - downX
                val dy = downY - ev.rawY
                if (dragMode == DragMode.NONE && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                    handler.removeCallbacks(holdTriggerRunnable)
                    val wantSeek = (gestureMask and BrowserSettingsSnapshot.VIDEO_GESTURE_SEEK) != 0
                    val wantBrightness = (gestureMask and BrowserSettingsSnapshot.VIDEO_GESTURE_BRIGHTNESS) != 0
                    val wantVolume = (gestureMask and BrowserSettingsSnapshot.VIDEO_GESTURE_VOLUME) != 0
                    if (abs(dx) > abs(dy) * 1.4f && wantSeek) {
                        dragMode = DragMode.SEEK
                    } else if (abs(dy) > abs(dx) * 1.4f) {
                        val onLeftHalf = downX < width / 2f
                        dragMode = when {
                            onLeftHalf && wantBrightness -> DragMode.BRIGHTNESS
                            !onLeftHalf && wantVolume -> DragMode.VOLUME
                            else -> DragMode.NONE
                        }
                    }
                    if (dragMode != DragMode.NONE) {
                        val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                        super.dispatchTouchEvent(cancel)
                        cancel.recycle()
                    }
                }

                when (dragMode) {
                    DragMode.SEEK -> {
                        val w = width.coerceAtLeast(1).toFloat()
                        val rawDelta = ((dx / w) * 90f).toInt()
                        pendingSeekDeltaSec = rawDelta.coerceIn(-600, 600)
                        val maxRange = if (videoDurationSec > 0) videoDurationSec.coerceAtMost(600.0) else 90.0
                        val progress = (50 + ((pendingSeekDeltaSec / maxRange) * 50.0).toInt()).coerceIn(0, 100)
                        showHud(
                            iconRes = R.drawable.ic_sym_fast_forward,
                            label = VideoPlaybackBridge.formatSeekDelta(pendingSeekDeltaSec),
                            progress = progress,
                            showBar = true,
                            autoHide = false
                        )
                        return true
                    }

                    DragMode.BRIGHTNESS -> {
                        val h = height.coerceAtLeast(1).toFloat()
                        val next = (startBrightness + (dy / (h * 0.7f))).coerceIn(0.02f, 1.0f)
                        val lp = activity.window.attributes
                        lp.screenBrightness = next
                        activity.window.attributes = lp
                        val pct = (next * 100).toInt().coerceIn(0, 100)
                        showHud(
                            iconRes = R.drawable.ic_sym_brightness_medium,
                            label = context.getString(R.string.video_hud_brightness, pct),
                            progress = pct,
                            showBar = true,
                            autoHide = false
                        )
                        return true
                    }

                    DragMode.VOLUME -> {
                        if (audioManager != null) {
                            val h = height.coerceAtLeast(1).toFloat()
                            val deltaSteps = ((dy / (h * 0.65f)) * maxVolume).toInt()
                            val next = (startVolume + deltaSteps).coerceIn(0, maxVolume)
                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                            val pct = ((next.toFloat() / maxVolume) * 100).toInt().coerceIn(0, 100)
                            showHud(
                                iconRes = R.drawable.ic_sym_volume_up,
                                label = context.getString(R.string.video_hud_volume, pct),
                                progress = pct,
                                showBar = true,
                                autoHide = false
                            )
                        }
                        return true
                    }

                    DragMode.NONE -> return super.dispatchTouchEvent(ev)
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(holdTriggerRunnable)
                if (isTouchOnTopBar) {
                    isTouchOnTopBar = false
                    return super.dispatchTouchEvent(ev)
                }
                if (isHoldingSpeed) {
                    endHoldSpeed()
                    return true
                }
                if (dragMode != DragMode.NONE) {
                    if (dragMode == DragMode.SEEK && pendingSeekDeltaSec != 0 && ev.actionMasked == MotionEvent.ACTION_UP) {
                        VideoPlaybackBridge.seekBy(webViewProvider(), pendingSeekDeltaSec.toFloat())
                    }
                    dragMode = DragMode.NONE
                    scheduleHideHud(600L)
                    return true
                }
                if (ev.actionMasked == MotionEvent.ACTION_UP) {
                    val now = ev.eventTime
                    val isDoubleTap = (now - lastTapUpTime) < 260L &&
                        abs(ev.rawX - lastTapX) < touchSlop * 3f &&
                        abs(ev.rawY - lastTapY) < touchSlop * 3f
                    if (isDoubleTap) {
                        handler.removeCallbacks(pendingSingleTapRunnable)
                        lastTapUpTime = 0L
                        VideoPlaybackBridge.togglePlayPause(webViewProvider()) { paused ->
                            if (paused != null && !isReleased) {
                                showHud(
                                    iconRes = if (paused) R.drawable.ic_sym_pause else R.drawable.ic_sym_play_arrow,
                                    label = context.getString(if (paused) R.string.video_hud_paused else R.string.video_hud_playing),
                                    progress = 0,
                                    showBar = false,
                                    autoHide = true
                                )
                            }
                        }
                    } else {
                        lastTapUpTime = now
                        lastTapX = ev.rawX
                        lastTapY = ev.rawY
                        handler.removeCallbacks(pendingSingleTapRunnable)
                        handler.postDelayed(pendingSingleTapRunnable, 240L)
                    }
                }
                return super.dispatchTouchEvent(ev)
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun beginHoldSpeed() {
        if (isReleased || isInPipMode || dragMode != DragMode.NONE) return
        isHoldingSpeed = true
        val holdRate = VideoPlaybackBridge.resolveHoldSpeed(currentPlaybackRate)
        VideoPlaybackBridge.startHoldSpeed(webViewProvider(), holdRate)
        holdSpeedText.text = context.getString(
            R.string.video_hold_speed_playing,
            VideoPlaybackBridge.formatSpeedLabel(holdRate)
        )
        holdSpeedPill.visibility = View.VISIBLE
    }

    private fun endHoldSpeed() {
        isHoldingSpeed = false
        holdSpeedPill.visibility = View.GONE
        VideoPlaybackBridge.endHoldSpeed(webViewProvider())
    }

    private fun isPointInsideTopBar(rawX: Float, rawY: Float): Boolean {
        if (topBar.visibility != View.VISIBLE || topBar.alpha < 0.2f) return false
        val loc = IntArray(2)
        topBar.getLocationOnScreen(loc)
        return rawX >= loc[0] && rawX <= loc[0] + topBar.width &&
            rawY >= loc[1] && rawY <= loc[1] + topBar.height
    }

    private fun setTopBarVisible(visible: Boolean) {
        handler.removeCallbacks(autoHideBarRunnable)
        topBar.animate().cancel()
        if (MotionTokens.isReducedMotionEnabled(context)) {
            topBar.visibility = if (visible) View.VISIBLE else View.GONE
            topBar.alpha = if (visible) 1f else 0f
            if (visible) resetAutoHideTimer()
            return
        }
        if (visible) {
            topBar.alpha = 0f
            topBar.visibility = View.VISIBLE
            topBar.animate().alpha(1f).setDuration(MotionTokens.DURATION_MICRO).start()
            resetAutoHideTimer()
        } else {
            topBar.animate().alpha(0f).setDuration(MotionTokens.DURATION_MICRO).withEndAction {
                topBar.visibility = View.GONE
            }.start()
        }
    }

    private fun resetAutoHideTimer() {
        handler.removeCallbacks(autoHideBarRunnable)
        handler.postDelayed(autoHideBarRunnable, 3000L)
    }

    private fun showHud(
        iconRes: Int,
        label: String,
        progress: Int,
        showBar: Boolean,
        autoHide: Boolean
    ) {
        handler.removeCallbacks(hideHudRunnable)
        hudIcon.setImageResource(iconRes)
        hudText.text = label
        hudProgress.visibility = if (showBar) View.VISIBLE else View.GONE
        hudProgress.progress = progress
        hudPill.visibility = View.VISIBLE
        if (autoHide) scheduleHideHud(850L)
    }

    private fun scheduleHideHud(delayMs: Long) {
        handler.removeCallbacks(hideHudRunnable)
        handler.postDelayed(hideHudRunnable, delayMs)
    }

    private fun hideHud() {
        hudPill.visibility = View.GONE
    }

    private fun updateSpeedButtonLabel() {
        val label = VideoPlaybackBridge.formatSpeedLabel(currentPlaybackRate)
        speedButton.text = label
        speedButton.contentDescription = context.getString(R.string.video_speed_desc, label)
    }

    private fun showSpeedDialog() {
        val presets = VideoPlaybackBridge.SPEED_PRESETS
        val labels = presets.map { VideoPlaybackBridge.formatSpeedLabel(it) }
        val selected = presets.indexOfFirst { abs(it - currentPlaybackRate) < 0.05f }.coerceAtLeast(0)
        MaterialDialogChoices.showSingleChoice(
            context = activity,
            titleRes = R.string.video_speed_title,
            options = labels,
            selectedIndex = selected
        ) { which ->
            currentPlaybackRate = presets[which]
            updateSpeedButtonLabel()
            VideoPlaybackBridge.setPlaybackRate(webViewProvider(), currentPlaybackRate)
            resetAutoHideTimer()
        }
    }

    private fun showOrientationDialog() {
        val options = listOf(
            context.getString(R.string.video_orientation_auto),
            context.getString(R.string.video_orientation_landscape),
            context.getString(R.string.video_orientation_portrait)
        )
        MaterialDialogChoices.showSingleChoice(
            context = activity,
            titleRes = R.string.video_orientation_title,
            options = options,
            selectedIndex = orientationMode.coerceIn(0, 2)
        ) { which ->
            orientationMode = which
            applyOrientationForMode()
            onOrientationModeChanged(which)
            resetAutoHideTimer()
        }
    }

    private fun showGesturesDialog() {
        val labels = listOf(
            context.getString(R.string.video_gesture_seek),
            context.getString(R.string.video_gesture_brightness),
            context.getString(R.string.video_gesture_volume),
            context.getString(R.string.video_gesture_hold_speed)
        )
        val flags = intArrayOf(
            BrowserSettingsSnapshot.VIDEO_GESTURE_SEEK,
            BrowserSettingsSnapshot.VIDEO_GESTURE_BRIGHTNESS,
            BrowserSettingsSnapshot.VIDEO_GESTURE_VOLUME,
            BrowserSettingsSnapshot.VIDEO_GESTURE_HOLD_SPEED
        )
        val checked = BooleanArray(flags.size) { idx -> (gestureMask and flags[idx]) != 0 }
        MaterialDialogChoices.showMultiChoice(
            context = activity,
            titleRes = R.string.video_gestures_title,
            options = labels,
            checked = checked
        ) { result ->
            var next = 0
            flags.forEachIndexed { idx, flag -> if (result[idx]) next = next or flag }
            gestureMask = next
            onGestureMaskChanged(next)
            resetAutoHideTimer()
        }
    }

    private fun applyOrientationForMode() {
        if (!canChangeOrientation) return
        val target = when (orientationMode) {
            BrowserSettingsSnapshot.VIDEO_ORIENT_LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            BrowserSettingsSnapshot.VIDEO_ORIENT_PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            else -> VideoPlaybackBridge.resolveAutoOrientation(videoWidth, videoHeight)
        }
        if (activity.requestedOrientation != target) {
            activity.requestedOrientation = target
        }
    }

    private fun makeToolbarIconButton(
        iconRes: Int,
        desc: String,
        onClick: () -> Unit
    ): ImageButton = ImageButton(context).apply {
        setImageResource(iconRes)
        contentDescription = desc
        setColorFilter(Color.WHITE)
        val out = TypedValue()
        if (context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, out, true)) {
            setBackgroundResource(out.resourceId)
        } else {
            background = null
        }
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val pad = (10 * resources.displayMetrics.density).toInt()
        setPadding(pad, pad, pad, pad)
        setOnClickListener { onClick() }
    }

    private fun iconButtonLp(density: Float): LinearLayout.LayoutParams {
        val size = (44 * density).toInt()
        return LinearLayout.LayoutParams(size, size)
    }
}
