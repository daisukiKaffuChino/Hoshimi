package io.github.daisukikaffuchino.hoshimi.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.provider.Settings
import android.transition.ChangeBounds
import android.transition.Fade
import android.transition.TransitionManager
import android.transition.TransitionSet
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.widget.ImageView
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import io.github.daisukikaffuchino.hoshimi.R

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

    /**
     * Material 3 Shared-Axis X slide+fade with synchronized container height animation
     * for switching between bottom-sheet menu pages (main <-> toolbox).
     */
    fun switchMenuPage(
        container: ViewGroup,
        fromPage: View,
        toPage: View,
        forward: Boolean
    ) {
        (container.getTag(R.id.menuPageContainer) as? Animator)?.cancel()
        fromPage.animate().withEndAction(null).cancel()
        toPage.animate().withEndAction(null).cancel()

        if (isReducedMotionEnabled(container.context) || container.width <= 0) {
            fromPage.visibility = View.GONE
            fromPage.alpha = 1f
            fromPage.translationX = 0f
            toPage.visibility = View.VISIBLE
            toPage.alpha = 1f
            toPage.translationX = 0f
            container.layoutParams = container.layoutParams.apply {
                height = ViewGroup.LayoutParams.WRAP_CONTENT
            }
            return
        }

        val widthSpec = View.MeasureSpec.makeMeasureSpec(container.width, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        toPage.measure(widthSpec, heightSpec)
        val fromHeight = fromPage.height.takeIf { it > 0 } ?: container.height
        val toHeight = toPage.measuredHeight.takeIf { it > 0 } ?: fromHeight

        val heightAnimator = ValueAnimator.ofInt(fromHeight, toHeight).apply {
            duration = DURATION_ENTER
            interpolator = enterInterpolator
            addUpdateListener { anim ->
                val lp = container.layoutParams
                lp.height = anim.animatedValue as Int
                container.layoutParams = lp
            }
            addListener(object : AnimatorListenerAdapter() {
                private var canceled = false
                override fun onAnimationCancel(animation: Animator) {
                    canceled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!canceled) {
                        val lp = container.layoutParams
                        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
                        container.layoutParams = lp
                    }
                    if (container.getTag(R.id.menuPageContainer) === animation) {
                        container.setTag(R.id.menuPageContainer, null)
                    }
                }
            })
        }
        container.setTag(R.id.menuPageContainer, heightAnimator)
        heightAnimator.start()

        val shift = 28f * container.resources.displayMetrics.density
        val outShift = if (forward) -shift else shift
        val inShift = if (forward) shift else -shift

        fromPage.animate()
            .alpha(0f)
            .translationX(outShift)
            .setDuration(130L)
            .setInterpolator(exitInterpolator)
            .withEndAction {
                fromPage.visibility = View.GONE
                fromPage.alpha = 1f
                fromPage.translationX = 0f
            }
            .start()

        toPage.alpha = 0f
        toPage.translationX = inShift
        toPage.visibility = View.VISIBLE
        toPage.animate()
            .alpha(1f)
            .translationX(0f)
            .setDuration(DURATION_ENTER)
            .setInterpolator(enterInterpolator)
            .start()
    }

    fun resetMenuPageContainer(
        container: ViewGroup,
        mainPage: View,
        toolboxPage: View
    ) {
        (container.getTag(R.id.menuPageContainer) as? Animator)?.cancel()
        container.setTag(R.id.menuPageContainer, null)
        mainPage.animate().withEndAction(null).cancel()
        toolboxPage.animate().withEndAction(null).cancel()
        mainPage.alpha = 1f
        mainPage.translationX = 0f
        toolboxPage.alpha = 1f
        toolboxPage.translationX = 0f
        val lp = container.layoutParams
        if (lp != null && lp.height != ViewGroup.LayoutParams.WRAP_CONTENT) {
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
            container.layoutParams = lp
        }
    }

    /**
     * Smoothly animates the top address bar between idle title/home mode and URL edit mode.
     */
    fun animateTopBarTransition(topBar: ViewGroup, enteringEdit: Boolean) {
        TransitionManager.endTransitions(topBar)
        if (isReducedMotionEnabled(topBar.context)) return
        val transition = TransitionSet().apply {
            ordering = TransitionSet.ORDERING_TOGETHER
            duration = if (enteringEdit) 200L else 150L
            interpolator = if (enteringEdit) enterInterpolator else exitInterpolator
            addTransition(Fade(Fade.OUT or Fade.IN))
            addTransition(ChangeBounds())
        }
        TransitionManager.beginDelayedTransition(topBar, transition)
    }

    /**
     * Flicker-free Shared-Axis X transition for in-place single-Activity page navigation
     * (Settings categories, UserScripts list/detail/editor).
     * The incoming page stays fully opaque (`alpha = 1f`) beneath an opaque outgoing snapshot
     * that slides and fades away, eliminating mid-transition blank frames and brightness dips.
     */
    fun animateInPlacePageTransition(
        incomingPage: View,
        outgoingSnapshotView: ImageView,
        snapshotBitmap: Bitmap,
        titleView: View,
        forward: Boolean,
        onFinished: () -> Unit
    ) {
        incomingPage.animate().withEndAction(null).cancel()
        outgoingSnapshotView.animate().withEndAction(null).cancel()
        titleView.animate().withEndAction(null).cancel()

        if (isReducedMotionEnabled(incomingPage.context)) {
            cancelInPlacePageTransition(incomingPage, outgoingSnapshotView, titleView)
            onFinished()
            return
        }

        val density = incomingPage.resources.displayMetrics.density
        val shift = 28f * density
        val outShift = if (forward) -shift else shift
        val inShift = if (forward) shift else -shift

        outgoingSnapshotView.setImageBitmap(snapshotBitmap)
        outgoingSnapshotView.alpha = 1f
        outgoingSnapshotView.translationX = 0f
        outgoingSnapshotView.visibility = View.VISIBLE
        outgoingSnapshotView.animate()
            .alpha(0f)
            .translationX(outShift)
            .setDuration(150L)
            .setInterpolator(enterInterpolator)
            .withEndAction {
                outgoingSnapshotView.visibility = View.GONE
                outgoingSnapshotView.setImageDrawable(null)
                outgoingSnapshotView.alpha = 1f
                outgoingSnapshotView.translationX = 0f
                onFinished()
            }
            .start()

        incomingPage.alpha = 1f
        incomingPage.translationX = inShift
        incomingPage.animate()
            .translationX(0f)
            .setDuration(DURATION_ENTER)
            .setInterpolator(enterInterpolator)
            .start()

        titleView.alpha = 0.25f
        titleView.translationX = if (forward) 14f * density else -14f * density
        titleView.animate()
            .alpha(1f)
            .translationX(0f)
            .setDuration(200L)
            .setInterpolator(enterInterpolator)
            .start()
    }

    fun cancelInPlacePageTransition(
        incomingPage: View,
        outgoingSnapshotView: ImageView,
        titleView: View
    ) {
        incomingPage.animate().withEndAction(null).cancel()
        outgoingSnapshotView.animate().withEndAction(null).cancel()
        titleView.animate().withEndAction(null).cancel()
        incomingPage.alpha = 1f
        incomingPage.translationX = 0f
        titleView.alpha = 1f
        titleView.translationX = 0f
        outgoingSnapshotView.visibility = View.GONE
        outgoingSnapshotView.setImageDrawable(null)
        outgoingSnapshotView.alpha = 1f
        outgoingSnapshotView.translationX = 0f
    }
}
