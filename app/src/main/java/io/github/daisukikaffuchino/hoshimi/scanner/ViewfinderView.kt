package io.github.daisukikaffuchino.hoshimi.scanner

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.ui.MotionTokens
import io.github.daisukikaffuchino.hoshimi.ui.NipponThemeColors

/**
 * Lightweight custom viewfinder overlay with semi-transparent mask, corner brackets, and scan line.
 * Uses semantic color tokens and respects system reduced-motion settings.
 */
class ViewfinderView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private val accentColor = NipponThemeColors.byId(NipponThemeColors.getCachedId(context)).darkPrimary
    private val maskPaint = Paint().apply {
        color = ContextCompat.getColor(context, R.color.hoshimi_scanner_scrim)
        style = Paint.Style.FILL
    }
    private val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentColor
        style = Paint.Style.STROKE
        strokeWidth = 4f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentColor
        alpha = 210
        style = Paint.Style.FILL
    }

    private val frameRect = RectF()
    private var scanFraction = 0f

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val size = (minOf(w, h) * 0.66f).coerceIn(180f * density, 320f * density)
        val left = (w - size) / 2f
        val top = (h - size) / 2f
        val right = left + size
        val bottom = top + size
        frameRect.set(left, top, right, bottom)

        // Outer mask
        canvas.drawRect(0f, 0f, w, top, maskPaint)
        canvas.drawRect(0f, top, left, bottom, maskPaint)
        canvas.drawRect(right, top, w, bottom, maskPaint)
        canvas.drawRect(0f, bottom, w, h, maskPaint)

        // Corner brackets
        val cornerLen = 24f * density
        canvas.drawLine(left, top, left + cornerLen, top, cornerPaint)
        canvas.drawLine(left, top, left, top + cornerLen, cornerPaint)

        canvas.drawLine(right, top, right - cornerLen, top, cornerPaint)
        canvas.drawLine(right, top, right, top + cornerLen, cornerPaint)

        canvas.drawLine(left, bottom, left + cornerLen, bottom, cornerPaint)
        canvas.drawLine(left, bottom, left, bottom - cornerLen, cornerPaint)

        canvas.drawLine(right, bottom, right - cornerLen, bottom, cornerPaint)
        canvas.drawLine(right, bottom, right, bottom - cornerLen, cornerPaint)

        val reducedMotion = MotionTokens.isReducedMotionEnabled(context)
        val lineY = if (reducedMotion) top + size * 0.5f else top + size * scanFraction
        canvas.drawRect(left + 8f * density, lineY, right - 8f * density, lineY + 2.5f * density, linePaint)

        if (!reducedMotion) {
            scanFraction += 0.014f
            if (scanFraction >= 1f) scanFraction = 0f
            postInvalidateOnAnimation()
        }
    }
}
