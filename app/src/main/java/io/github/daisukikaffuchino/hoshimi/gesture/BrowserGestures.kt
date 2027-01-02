package io.github.daisukikaffuchino.hoshimi.gesture

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/**
 * Horizontal swipe gesture attached to the bottom navigation bar to switch between adjacent tabs.
 */
class BottomBarSwipeGesture(
    private val swipeThresholdPx: Float,
    private val onSwipeNextTab: () -> Unit,
    private val onSwipePrevTab: () -> Unit
) : View.OnTouchListener {

    private var downX = 0f
    private var downY = 0f

    // Normal taps return false so child buttons receive click/accessibility events unmodified.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(v: View, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                return false
            }

            MotionEvent.ACTION_UP -> {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (abs(dx) > swipeThresholdPx && abs(dx) > abs(dy) * 1.5f) {
                    if (dx < 0) onSwipeNextTab() else onSwipePrevTab()
                    return true
                }
            }
        }
        return false
    }
}
