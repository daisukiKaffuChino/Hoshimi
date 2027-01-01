package io.github.daisukikaffuchino.hoshimi.tools

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import io.github.daisukikaffuchino.hoshimi.routing.isHttpOrHttpsUrl
import io.github.daisukikaffuchino.hoshimi.scanner.QrFrameAnalyzer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Shared image utility for long-press actions, gallery mode, and QR saving.
 * Uses the app's existing [OkHttpClient] and [FileProvider] with bounded cache cleanup.
 */
@Singleton
class WebImageToolsHelper @Inject constructor(
    private val okHttpClient: OkHttpClient
) {
    suspend fun fetchImageToCache(
        context: Context,
        imageUrl: String,
        refererUrl: String? = null,
        cookieHeader: String? = null
    ): Pair<File, String>? = withContext(Dispatchers.IO) {
        if (!imageUrl.isHttpOrHttpsUrl()) return@withContext null
        val reqBuilder = Request.Builder().url(imageUrl)
        if (!refererUrl.isNullOrBlank() && refererUrl.isHttpOrHttpsUrl()) {
            reqBuilder.header("Referer", refererUrl)
        }
        if (!cookieHeader.isNullOrBlank()) {
            reqBuilder.header("Cookie", cookieHeader)
        }
        runCatching {
            okHttpClient.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = response.body ?: return@withContext null
                val rawMime = body.contentType()?.let { "${it.type}/${it.subtype}" }
                    ?.lowercase()
                    ?.takeIf { it.startsWith("image/") }
                    ?: guessImageMime(imageUrl)
                val ext = mimeToExtension(rawMime)
                val cacheDir = File(context.cacheDir, SHARED_IMAGES_DIR).apply { mkdirs() }
                pruneCacheDir(cacheDir)
                val targetFile = File(cacheDir, "img_${System.currentTimeMillis()}_${imageUrl.hashCode() and 0x7fffffff}.$ext")
                body.byteStream().use { input ->
                    FileOutputStream(targetFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var total = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            total += read
                            if (total > MAX_IMAGE_BYTES) {
                                targetFile.delete()
                                return@withContext null
                            }
                            output.write(buffer, 0, read)
                        }
                    }
                }
                if (targetFile.length() <= 0L) {
                    targetFile.delete()
                    return@withContext null
                }
                targetFile to rawMime
            }
        }.getOrNull()
    }

    fun copyImageToClipboard(context: Context, file: File, mimeType: String): Boolean {
        return runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val cm = context.getSystemService(ClipboardManager::class.java) ?: return false
            val clip = ClipData.newUri(context.contentResolver, "Image", uri)
            cm.setPrimaryClip(clip)
            true
        }.getOrDefault(false)
    }

    fun shareImageFile(
        context: Context,
        file: File,
        mimeType: String,
        chooserTitle: String
    ): Boolean {
        return runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType.ifBlank { "image/*" }
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri("Image", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(sendIntent, chooserTitle).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    fun decodeSampledBitmap(file: File, maxDimensionPx: Int = 1600): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val origW = bounds.outWidth
            val origH = bounds.outHeight
            if (origW <= 0 || origH <= 0) return null
            var sample = 1
            while (origW / sample > maxDimensionPx || origH / sample > maxDimensionPx) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        }.getOrNull()
    }

    fun decodeQrCodeFromFile(file: File): String? {
        val bitmap = decodeSampledBitmap(file, maxDimensionPx = 1600) ?: return null
        return try {
            val w = bitmap.width
            val h = bitmap.height
            val pixels = IntArray(w * h)
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            QrFrameAnalyzer().decodeRgbPixels(pixels, w, h)
        } finally {
            bitmap.recycle()
        }
    }

    fun saveFileToGallery(context: Context, file: File, mimeType: String, displayName: String): Boolean {
        return runCatching {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, mimeType.ifBlank { "image/png" })
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Hoshimi")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return false
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    file.inputStream().use { input -> input.copyTo(out) }
                } ?: throw IllegalStateException("Cannot open MediaStore stream")
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                true
            } catch (err: Throwable) {
                resolver.delete(uri, null, null)
                throw err
            }
        }.getOrDefault(false)
    }

    fun saveBitmapToGallery(context: Context, bitmap: Bitmap, displayName: String): Boolean {
        return runCatching {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Hoshimi")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return false
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
                } ?: throw IllegalStateException("Cannot open MediaStore stream")
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                true
            } catch (err: Throwable) {
                resolver.delete(uri, null, null)
                throw err
            }
        }.getOrDefault(false)
    }

    private fun pruneCacheDir(dir: File) {
        val files = dir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        if (files.size > MAX_CACHED_FILES) {
            files.drop(MAX_CACHED_FILES).forEach { runCatching { it.delete() } }
        }
    }

    private fun guessImageMime(url: String): String {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return when {
            path.endsWith(".png") -> "image/png"
            path.endsWith(".webp") -> "image/webp"
            path.endsWith(".gif") -> "image/gif"
            path.endsWith(".bmp") -> "image/bmp"
            else -> "image/jpeg"
        }
    }

    private fun mimeToExtension(mime: String): String = when (mime) {
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        "image/bmp" -> "bmp"
        else -> "jpg"
    }

    companion object {
        private const val SHARED_IMAGES_DIR = "shared_images"
        private const val MAX_IMAGE_BYTES = 15L * 1024L * 1024L
        private const val MAX_CACHED_FILES = 12

        const val EXTRACT_PAGE_IMAGES_JS =
            "(function(){'use strict';var out=[],seen={};var imgs=document.querySelectorAll('img');" +
                "for(var i=0;i<imgs.length&&out.length<60;i++){var el=imgs[i];" +
                "var src=el.currentSrc||el.src||'';if(!/^https?:\\/\\//i.test(src))continue;" +
                "if(seen[src])continue;var w=el.naturalWidth||0,h=el.naturalHeight||0;" +
                "if(w>=120&&h>=120){seen[src]=1;out.push(src);}}return JSON.stringify(out);})();"
    }
}
