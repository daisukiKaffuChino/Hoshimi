package io.github.daisukikaffuchino.hoshimi.cache

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pure-Kotlin disk LRU file store for favicons keyed by SHA-256 of normalized host.
 * Enforces a hard byte cap (`maxDiskBytes`) by evicting least-recently-used files.
 */
class FaviconDiskStore(
    private val cacheDir: File,
    private val maxDiskBytes: Long = DEFAULT_MAX_DISK_BYTES
) {
    @Synchronized
    fun fileForHost(host: String): File {
        if (!cacheDir.exists()) {
            cacheDir.mkdirs()
        }
        return File(cacheDir, "${hashHost(host)}.png")
    }

    @Synchronized
    fun readBytes(host: String): ByteArray? {
        val normalized = normalizeHost(host) ?: return null
        val file = fileForHost(normalized)
        if (!file.isFile) return null
        file.setLastModified(System.currentTimeMillis())
        return runCatching { file.readBytes() }.getOrNull()
    }

    @Synchronized
    fun writeBytes(host: String, bytes: ByteArray, timestampMs: Long = System.currentTimeMillis()): File? {
        val normalized = normalizeHost(host) ?: return null
        if (bytes.isEmpty() || bytes.size > maxDiskBytes) return null
        val target = fileForHost(normalized)
        val tmp = File(cacheDir, "${target.name}.tmp")
        return try {
            FileOutputStream(tmp).use { it.write(bytes) }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            target.setLastModified(timestampMs)
            evictIfNeeded(protectedFileName = target.name)
            target
        } catch (_: Throwable) {
            runCatching { tmp.delete() }
            null
        }
    }

    @Synchronized
    fun totalDiskBytes(): Long {
        if (!cacheDir.isDirectory) return 0L
        return cacheDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".png") }
            ?.sumOf { it.length() }
            ?: 0L
    }

    @Synchronized
    fun entryCount(): Int {
        if (!cacheDir.isDirectory) return 0
        return cacheDir.listFiles()?.count { it.isFile && it.name.endsWith(".png") } ?: 0
    }

    @Synchronized
    fun clear() {
        cacheDir.listFiles()?.forEach { it.delete() }
    }

    private fun evictIfNeeded(protectedFileName: String) {
        val files = cacheDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".png") }
            ?: return
        var total = files.sumOf { it.length() }
        if (total <= maxDiskBytes) return

        val oldestFirst = files.sortedBy { it.lastModified() }
        for (file in oldestFirst) {
            if (total <= maxDiskBytes) break
            if (file.name == protectedFileName) continue
            val len = file.length()
            if (file.delete()) {
                total -= len
            }
        }
    }

    companion object {
        const val DEFAULT_MAX_DISK_BYTES = 8L * 1024L * 1024L // 8 MB

        fun normalizeHost(urlOrHost: String?): String? {
            if (urlOrHost.isNullOrBlank()) return null
            val trimmed = urlOrHost.trim()
            val withoutScheme = trimmed.substringAfter("://", trimmed)
            val hostPort = withoutScheme.substringBefore('/').substringBefore('?').substringBefore('#')
            val host = hostPort.substringBefore(':').lowercase().trim()
            return host.takeIf { it.isNotEmpty() && !it.contains(" ") }
        }

        fun hashHost(normalizedHost: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(normalizedHost.toByteArray(Charsets.UTF_8))
            val hex = StringBuilder(digest.size * 2)
            for (b in digest) {
                hex.append("%02x".format(b.toInt() and 0xFF))
            }
            return hex.toString()
        }
    }
}

/**
 * Two-tier Favicon cache (in-memory [LruCache] + `cacheDir/favicons/` disk LRU)
 * populated from `WebChromeClient.onReceivedIcon()` or `/favicon.ico` fallback fetch.
 */
@Singleton
class FaviconCache @Inject constructor(
    @ApplicationContext context: Context,
    private val okHttpClient: OkHttpClient
) {
    private val diskStore = FaviconDiskStore(File(context.cacheDir, "favicons"))
    private val memoryCache = object : LruCache<String, Bitmap>(MEMORY_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun getMemory(urlOrHost: String?): Bitmap? {
        val host = FaviconDiskStore.normalizeHost(urlOrHost) ?: return null
        return memoryCache.get(host)
    }

    suspend fun getOrLoad(urlOrHost: String?): Bitmap? {
        val host = FaviconDiskStore.normalizeHost(urlOrHost) ?: return null
        memoryCache.get(host)?.let { return it }

        return withContext(Dispatchers.IO) {
            val diskBytes = diskStore.readBytes(host)
            if (diskBytes != null) {
                val decoded = BitmapFactory.decodeByteArray(diskBytes, 0, diskBytes.size)
                if (decoded != null) {
                    memoryCache.put(host, decoded)
                    return@withContext decoded
                }
            }
            null
        }
    }

    suspend fun putBitmap(urlOrHost: String?, bitmap: Bitmap) {
        val host = FaviconDiskStore.normalizeHost(urlOrHost) ?: return
        memoryCache.put(host, bitmap)
        withContext(Dispatchers.IO) {
            val out = ByteArrayOutputStream()
            if (bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                diskStore.writeBytes(host, out.toByteArray())
            }
        }
    }

    fun clearAll() {
        memoryCache.evictAll()
        diskStore.clear()
    }

    suspend fun fetchFallbackIfMissing(url: String): Bitmap? {
        val host = FaviconDiskStore.normalizeHost(url) ?: return null
        getOrLoad(host)?.let { return it }
        if (!url.startsWith("http://", ignoreCase = true) &&
            !url.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }

        return withContext(Dispatchers.IO) {
            val scheme = if (url.startsWith("http://", ignoreCase = true)) "http" else "https"
            val faviconUrl = "$scheme://$host/favicon.ico"
            runCatching {
                val request = Request.Builder().url(faviconUrl).build()
                okHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val bytes = readBoundedBytes(response.body.byteStream(), MAX_SINGLE_ICON_BYTES)
                        ?: return@use null
                    if (bytes.isEmpty()) return@use null
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@use null
                    var sample = 1
                    while (bounds.outWidth / sample > 256 || bounds.outHeight / sample > 256) {
                        sample *= 2
                    }
                    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return@use null
                    val pngOut = ByteArrayOutputStream()
                    if (decoded.compress(Bitmap.CompressFormat.PNG, 100, pngOut)) {
                        diskStore.writeBytes(host, pngOut.toByteArray())
                    }
                    memoryCache.put(host, decoded)
                    decoded
                }
            }.getOrNull()
        }
    }

    private fun readBoundedBytes(input: java.io.InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    companion object {
        private const val MEMORY_CACHE_BYTES = 2 * 1024 * 1024 // 2 MB
        private const val MAX_SINGLE_ICON_BYTES = 256 * 1024
    }
}
