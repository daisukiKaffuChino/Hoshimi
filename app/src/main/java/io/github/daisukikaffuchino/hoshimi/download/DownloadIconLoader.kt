package io.github.daisukikaffuchino.hoshimi.download

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.util.LruCache
import androidx.annotation.DrawableRes
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.data.db.entity.DownloadTaskEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import androidx.core.net.toUri

/**
 * Provides file-type fallback icons and real APK archive icons backed by a bounded [LruCache].
 * Returns fresh mutated drawable instances so recycled rows never share drawable callbacks.
 */
object DownloadIconLoader {

    private const val CACHE_SIZE = 48

    private val cache = LruCache<String, Drawable>(CACHE_SIZE)

    @DrawableRes
    fun iconResFor(category: DownloadFileCategory): Int = when (category) {
        DownloadFileCategory.APK -> R.drawable.ic_sym_android
        DownloadFileCategory.ARCHIVE -> R.drawable.ic_sym_folder_zip
        DownloadFileCategory.AUDIO -> R.drawable.ic_sym_audio_file
        DownloadFileCategory.DOCUMENT -> R.drawable.ic_sym_description
        DownloadFileCategory.IMAGE -> R.drawable.ic_sym_image
        DownloadFileCategory.VIDEO -> R.drawable.ic_sym_movie
        DownloadFileCategory.OTHER, DownloadFileCategory.ALL -> R.drawable.ic_sym_draft
    }

    fun cacheKeyFor(task: DownloadTaskEntity): String? {
        if (task.state != DownloadState.COMPLETED || task.fileUri.isNullOrBlank()) return null
        return "${task.id}|${task.fileUri}|${task.updatedAt}"
    }

    fun getCached(context: Context, task: DownloadTaskEntity): Drawable? {
        val key = cacheKeyFor(task) ?: return null
        val cached = cache.get(key) ?: return null
        return cloneDrawable(context, cached)
    }

    suspend fun loadIcon(context: Context, task: DownloadTaskEntity): Drawable? {
        val key = cacheKeyFor(task) ?: return null
        cache.get(key)?.let { return cloneDrawable(context, it) }
        val fileUriString = task.fileUri ?: return null
        if (DownloadFileClassifier.classify(task.name, task.mimetype) != DownloadFileCategory.APK) {
            return null
        }

        val appContext = context.applicationContext
        val loaded = withContext(Dispatchers.IO) {
            loadApkIcon(appContext, fileUriString.toUri(), fileUriString)
        }
        if (loaded != null) {
            cache.put(key, loaded)
            return cloneDrawable(context, loaded)
        }
        return null
    }

    private fun cloneDrawable(context: Context, source: Drawable): Drawable =
        source.constantState?.newDrawable(context.resources)?.mutate() ?: source

    private fun loadApkIcon(context: Context, uri: Uri, rawUri: String): Drawable? {
        val pm = context.packageManager
        return if (uri.scheme.equals("content", ignoreCase = true)) {
            runCatching {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    val fdPath = "/proc/self/fd/${pfd.fd}"
                    val packageInfo = getArchiveInfoCompat(pm, fdPath) ?: return@use null
                    val appInfo = packageInfo.applicationInfo ?: return@use null
                    appInfo.sourceDir = fdPath
                    appInfo.publicSourceDir = fdPath
                    appInfo.loadIcon(pm)
                }
            }.getOrNull()
        } else {
            val filePath = if (uri.scheme.equals("file", ignoreCase = true)) uri.path else rawUri
            if (filePath.isNullOrBlank()) return null
            val file = File(filePath)
            if (!file.isFile) return null
            runCatching {
                val packageInfo = getArchiveInfoCompat(pm, file.absolutePath) ?: return@runCatching null
                val appInfo = packageInfo.applicationInfo ?: return@runCatching null
                appInfo.sourceDir = file.absolutePath
                appInfo.publicSourceDir = file.absolutePath
                appInfo.loadIcon(pm)
            }.getOrNull()
        }
    }

    private fun getArchiveInfoCompat(pm: PackageManager, archivePath: String): PackageInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(archivePath, PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(archivePath, 0)
        }
}
