package io.github.daisukikaffuchino.hoshimi.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.ImageView
import androidx.annotation.ColorRes
import androidx.core.content.ContextCompat
import io.github.daisukikaffuchino.hoshimi.R
import androidx.core.graphics.createBitmap

/**
 * Reusable flicker-free Shared-Axis X page transition controller for single-Activity
 * multi-page screens (such as Settings and UserScripts).
 *
 * Captures the outgoing page into an opaque overlay [ImageView] snapshot, runs [applyIncomingState]
 * synchronously underneath, and animates the outgoing snapshot away while sliding the incoming page
 * in at full opacity. Always call [cancel] in `onDestroy()`.
 */
class InPlacePageTransitionController(
    private val contentPage: View,
    private val outgoingSnapshotView: ImageView,
    private val titleView: View,
    @param:ColorRes private val surfaceColorRes: Int = R.color.md_theme_surface
) {
    private var activeBitmap: Bitmap? = null

    fun transition(forward: Boolean, applyIncomingState: () -> Unit) {
        cancel()
        val outgoingSnapshot = if (!MotionTokens.isReducedMotionEnabled(contentPage.context)) {
            captureContentSnapshot()
        } else {
            null
        }
        applyIncomingState()
        if (outgoingSnapshot != null) {
            activeBitmap = outgoingSnapshot
            MotionTokens.animateInPlacePageTransition(
                incomingPage = contentPage,
                outgoingSnapshotView = outgoingSnapshotView,
                snapshotBitmap = outgoingSnapshot,
                titleView = titleView,
                forward = forward,
                onFinished = {
                    if (activeBitmap === outgoingSnapshot) {
                        activeBitmap = null
                    }
                    if (!outgoingSnapshot.isRecycled) {
                        outgoingSnapshot.recycle()
                    }
                }
            )
        }
    }

    fun cancel() {
        MotionTokens.cancelInPlacePageTransition(
            incomingPage = contentPage,
            outgoingSnapshotView = outgoingSnapshotView,
            titleView = titleView
        )
        val old = activeBitmap
        activeBitmap = null
        if (old != null && !old.isRecycled) {
            old.recycle()
        }
    }

    private fun captureContentSnapshot(): Bitmap? {
        val width = contentPage.width
        val height = contentPage.height
        if (width <= 0 || height <= 0) return null
        return runCatching {
            val bitmap = createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(ContextCompat.getColor(contentPage.context, surfaceColorRes))
            contentPage.draw(canvas)
            bitmap
        }.getOrNull()
    }
}
