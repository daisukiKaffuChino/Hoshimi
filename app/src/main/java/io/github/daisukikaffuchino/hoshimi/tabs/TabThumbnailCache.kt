package io.github.daisukikaffuchino.hoshimi.tabs

import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.LruCache
import android.webkit.WebView
import androidx.core.graphics.createBitmap

/**
 * Memory-only LRU cache for downsampled tab preview thumbnails.
 * Uses `RGB_565` (2 bytes/px) capped at 6 MB and is never written to disk so incognito
 * tabs leave zero artifacts behind.
 */
class TabThumbnailCache(
    private val maxBytes: Int = DEFAULT_MAX_BYTES
) {
    private val cache = object : LruCache<String, Bitmap>(maxBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun get(tabId: String): Bitmap? =
        cache.get(tabId)?.takeIf { !it.isRecycled }

    fun capture(tabId: String, webView: WebView, backgroundColor: Int? = null): Bitmap? {
        val w = webView.width
        val h = webView.height
        if (w <= 0 || h <= 0) return null

        val targetW = TARGET_WIDTH_PX.coerceAtMost(w)
        val scale = targetW.toFloat() / w.toFloat()
        val targetH = (h * scale).toInt().coerceIn(1, MAX_HEIGHT_PX)

        return runCatching {
            val bitmap = createBitmap(targetW, targetH, Bitmap.Config.RGB_565)
            val canvas = Canvas(bitmap)
            if (backgroundColor != null) {
                canvas.drawColor(backgroundColor)
            }
            canvas.scale(scale, scale)
            canvas.translate(-webView.scrollX.toFloat(), -webView.scrollY.toFloat())
            webView.draw(canvas)
            cache.put(tabId, bitmap)
            bitmap
        }.getOrNull()
    }

    fun remove(tabId: String) {
        cache.remove(tabId)
    }

    fun trimToHalf() {
        cache.trimToSize((maxBytes / 2).coerceAtLeast(1))
    }

    fun clear() {
        cache.evictAll()
    }

    companion object {
        const val DEFAULT_MAX_BYTES = 6 * 1024 * 1024 // 6 MB
        private const val TARGET_WIDTH_PX = 360
        private const val MAX_HEIGHT_PX = 480
    }
}
