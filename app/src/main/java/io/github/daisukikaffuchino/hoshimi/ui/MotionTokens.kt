package io.github.daisukikaffuchino.hoshimi.ui

import android.content.Context
import android.provider.Settings
import android.view.View
import android.view.animation.AccelerateInterpolator
import androidx.interpolator.view.animation.FastOutSlowInInterpolator

/**
 * Unified Material 3 motion timing & reduced-motion helpers.
 * Automatically degrades to instant state transitions when the system "Remove animations"
 * setting (`ANIMATOR_DURATION_SCALE == 0`) is enabled.
 */
object MotionTokens {
    const val DURATION_ENTER = 220L
    const val DURATION_EXIT = 160L
    const val DURATION_MICRO = 120L

    private val enterInterpolator = FastOutSlowInInterpolator()
    private val exitInterpolator = AccelerateInterpolator()

    fun isReducedMotionEnabled(context: Context): Boolean {
        val scale = runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
        }.getOrDefault(1f)
        return scale == 0f
    }

    fun showSheet(overlay: View, sheet: View) {
        if (overlay.visibility == View.VISIBLE && overlay.alpha == 1f) return
        overlay.animate().withEndAction(null).cancel()
        sheet.animate().withEndAction(null).cancel()

        if (isReducedMotionEnabled(overlay.context)) {
            overlay.alpha = 1f
            overlay.visibility = View.VISIBLE
            sheet.translationY = 0f
            return
        }

        overlay.alpha = 0f
        overlay.visibility = View.VISIBLE
        overlay.animate()
            .alpha(1f)
            .setDuration(DURATION_ENTER)
            .setInterpolator(enterInterpolator)
            .start()

        val initialOffset = if (sheet.height > 0) sheet.height.toFloat() * 0.28f else 72f * overlay.resources.displayMetrics.density
        sheet.translationY = initialOffset
        sheet.animate()
            .translationY(0f)
            .setDuration(DURATION_ENTER)
            .setInterpolator(enterInterpolator)
            .start()
    }

    fun hideSheet(overlay: View, sheet: View) {
        if (overlay.visibility != View.VISIBLE) return
        overlay.animate().withEndAction(null).cancel()
        sheet.animate().withEndAction(null).cancel()

        if (isReducedMotionEnabled(overlay.context)) {
            overlay.visibility = View.GONE
            overlay.alpha = 1f
            sheet.translationY = 0f
            return
        }

        val exitOffset = if (sheet.height > 0) sheet.height.toFloat() * 0.22f else 56f * overlay.resources.displayMetrics.density
        sheet.animate()
            .translationY(exitOffset)
            .setDuration(DURATION_EXIT)
            .setInterpolator(exitInterpolator)
            .start()

        overlay.animate()
            .alpha(0f)
            .setDuration(DURATION_EXIT)
            .setInterpolator(exitInterpolator)
            .withEndAction {
                overlay.visibility = View.GONE
                overlay.alpha = 1f
                sheet.translationY = 0f
            }
            .start()
    }

    fun showTopSheet(overlay: View, sheet: View) {
        if (overlay.visibility == View.VISIBLE && overlay.alpha == 1f) return
        overlay.animate().withEndAction(null).cancel()
        sheet.animate().withEndAction(null).cancel()

        if (isReducedMotionEnabled(overlay.context)) {
            overlay.alpha = 1f
            overlay.visibility = View.VISIBLE
            sheet.translationY = 0f
            return
        }

        overlay.alpha = 0f
        overlay.visibility = View.VISIBLE
        overlay.animate()
            .alpha(1f)
            .setDuration(DURATION_ENTER)
            .setInterpolator(enterInterpolator)
            .start()

        val initialOffset = -(if (sheet.height > 0) sheet.height.toFloat() * 0.28f else 72f * overlay.resources.displayMetrics.density)
        sheet.translationY = initialOffset
        sheet.animate()
            .translationY(0f)
            .setDuration(DURATION_ENTER)
            .setInterpolator(enterInterpolator)
            .start()
    }

    fun hideTopSheet(overlay: View, sheet: View) {
        if (overlay.visibility != View.VISIBLE) return
        overlay.animate().withEndAction(null).cancel()
        sheet.animate().withEndAction(null).cancel()

        if (isReducedMotionEnabled(overlay.context)) {
            overlay.visibility = View.GONE
            overlay.alpha = 1f
            sheet.translationY = 0f
            return
        }

        val exitOffset = -(if (sheet.height > 0) sheet.height.toFloat() * 0.22f else 56f * overlay.resources.displayMetrics.density)
        sheet.animate()
            .translationY(exitOffset)
            .setDuration(DURATION_EXIT)
            .setInterpolator(exitInterpolator)
            .start()

        overlay.animate()
            .alpha(0f)
            .setDuration(DURATION_EXIT)
            .setInterpolator(exitInterpolator)
            .withEndAction {
                overlay.visibility = View.GONE
                overlay.alpha = 1f
                sheet.translationY = 0f
            }
            .start()
    }

    fun showBar(bar: View) {
        if (bar.visibility == View.VISIBLE && bar.alpha == 1f) return
        bar.animate().withEndAction(null).cancel()
        if (isReducedMotionEnabled(bar.context)) {
            bar.alpha = 1f
            bar.visibility = View.VISIBLE
            return
        }
        bar.alpha = 0f
        bar.visibility = View.VISIBLE
        bar.animate()
            .alpha(1f)
            .setDuration(DURATION_MICRO)
            .setInterpolator(enterInterpolator)
            .start()
    }

    fun hideBar(bar: View) {
        if (bar.visibility != View.VISIBLE) return
        bar.animate().withEndAction(null).cancel()
        if (isReducedMotionEnabled(bar.context)) {
            bar.visibility = View.GONE
            bar.alpha = 1f
            return
        }
        bar.animate()
            .alpha(0f)
            .setDuration(DURATION_MICRO)
            .setInterpolator(exitInterpolator)
            .withEndAction {
                bar.visibility = View.GONE
                bar.alpha = 1f
            }
            .start()
    }
}
