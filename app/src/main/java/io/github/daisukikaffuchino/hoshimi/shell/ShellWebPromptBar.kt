package io.github.daisukikaffuchino.hoshimi.shell

import android.content.res.ColorStateList
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.ui.MotionTokens
import io.github.daisukikaffuchino.hoshimi.ui.ThemeAttrColors

/**
 * Host contract allowing helpers outside `shell` (such as [io.github.daisukikaffuchino.hoshimi.download.DownloadSnackbarHelper])
 * to display transient notices inside the unified floating bottom pill.
 */
interface FloatingPromptHost {
    fun showFloatingPrompt(
        @DrawableRes iconRes: Int,
        message: CharSequence,
        actionLabel: CharSequence,
        durationMs: Long = ShellWebPromptBar.DEFAULT_DURATION_MS,
        onAction: () -> Unit,
        onActionLongClick: (() -> Unit)? = null
    )
}

/**
 * Lightweight, non-blocking floating pill bar anchored above the bottom toolbar for transient
 * web prompts (external app launch, cross-origin redirect, clipboard confirmation, and downloads).
 * Automatically dismisses after [DEFAULT_DURATION_MS] without interrupting page scrolling.
 */
class ShellWebPromptBar(
    private val activity: FragmentActivity,
    private val banner: MaterialCardView,
    private val iconView: ImageView,
    private val messageView: TextView,
    private val actionButton: MaterialButton
) {
    private val handler = Handler(Looper.getMainLooper())
    private val interpolator = FastOutSlowInInterpolator()
    private var autoDismissRunnable: Runnable? = null
    private var isIncognito: Boolean = false
    private var generation: Int = 0
    private var stickyUntilElapsedMs: Long = 0L

    fun show(
        @DrawableRes iconRes: Int,
        message: CharSequence,
        actionLabel: CharSequence,
        durationMs: Long = DEFAULT_DURATION_MS,
        stickyAcrossNavigationMs: Long = 0L,
        onAction: () -> Unit,
        onActionLongClick: (() -> Unit)? = null
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        cancelPending()
        val showGen = ++generation
        stickyUntilElapsedMs = if (stickyAcrossNavigationMs > 0L) {
            SystemClock.elapsedRealtime() + stickyAcrossNavigationMs
        } else {
            0L
        }

        iconView.setImageResource(iconRes)
        messageView.text = message
        actionButton.text = actionLabel
        actionButton.setOnClickListener {
            dismiss(immediate = true)
            onAction()
        }
        actionButton.setOnLongClickListener(
            if (onActionLongClick != null) {
                View.OnLongClickListener {
                    dismiss(immediate = true)
                    onActionLongClick()
                    true
                }
            } else {
                null
            }
        )
        applyThemeColors()

        banner.animate().cancel()
        if (MotionTokens.isReducedMotionEnabled(activity)) {
            banner.alpha = 1f
            banner.translationY = 0f
            banner.visibility = View.VISIBLE
        } else {
            val offsetPx = 24f * activity.resources.displayMetrics.density
            if (banner.visibility != View.VISIBLE) {
                banner.alpha = 0f
                banner.translationY = offsetPx
                banner.visibility = View.VISIBLE
            }
            banner.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(ENTER_DURATION_MS)
                .setInterpolator(interpolator)
                .start()
        }

        val runnable = Runnable {
            if (generation == showGen) {
                dismiss(immediate = false)
            }
        }
        autoDismissRunnable = runnable
        handler.postDelayed(runnable, durationMs.coerceAtLeast(1_500L))
    }

    fun dismissIfNotSticky(immediate: Boolean = true) {
        if (stickyUntilElapsedMs > 0L && SystemClock.elapsedRealtime() < stickyUntilElapsedMs) {
            return
        }
        dismiss(immediate = immediate)
    }

    fun dismiss(immediate: Boolean = false) {
        cancelPending()
        stickyUntilElapsedMs = 0L
        val dismissGen = ++generation
        banner.animate().cancel()
        if (banner.visibility != View.VISIBLE) return
        if (immediate || MotionTokens.isReducedMotionEnabled(activity)) {
            banner.visibility = View.GONE
            banner.alpha = 1f
            banner.translationY = 0f
        } else {
            val offsetPx = 24f * activity.resources.displayMetrics.density
            banner.animate()
                .alpha(0f)
                .translationY(offsetPx)
                .setDuration(EXIT_DURATION_MS)
                .setInterpolator(interpolator)
                .withEndAction {
                    if (generation == dismissGen) {
                        banner.visibility = View.GONE
                        banner.alpha = 1f
                        banner.translationY = 0f
                    }
                }
                .start()
        }
    }

    fun setIncognitoStyle(incognito: Boolean) {
        isIncognito = incognito
        applyThemeColors()
    }

    private fun applyThemeColors() {
        val bgColor = ContextCompat.getColor(
            activity,
            if (isIncognito) R.color.hoshimi_incognito_surface_container else R.color.md_theme_surfaceContainerHigh
        )
        val strokeColor = ContextCompat.getColor(
            activity,
            if (isIncognito) R.color.hoshimi_incognito_outline else R.color.md_theme_outlineVariant
        )
        val fgColor = ContextCompat.getColor(
            activity,
            if (isIncognito) R.color.hoshimi_incognito_fg else R.color.md_theme_onSurface
        )
        val iconColor = ContextCompat.getColor(
            activity,
            if (isIncognito) R.color.hoshimi_incognito_accent else R.color.md_theme_onSurfaceVariant
        )
        val actionColor = if (isIncognito) {
            ContextCompat.getColor(activity, R.color.hoshimi_incognito_link)
        } else {
            ThemeAttrColors.toggleAccent(activity)
        }
        banner.setCardBackgroundColor(bgColor)
        banner.strokeColor = strokeColor
        messageView.setTextColor(fgColor)
        iconView.imageTintList = ColorStateList.valueOf(iconColor)
        actionButton.setTextColor(actionColor)
    }

    private fun cancelPending() {
        autoDismissRunnable?.let { handler.removeCallbacks(it) }
        autoDismissRunnable = null
    }

    companion object {
        const val DEFAULT_DURATION_MS = 3_500L
        private const val ENTER_DURATION_MS = 180L
        private const val EXIT_DURATION_MS = 150L
    }
}
