package io.github.daisukikaffuchino.hoshimi.download

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import io.github.daisukikaffuchino.hoshimi.BuildConfig
import io.github.daisukikaffuchino.hoshimi.pdf.PdfViewerActivity
import java.io.File

/**
 * Opens completed downloaded files (MediaStore `content://`, SAF `content://`, or local `File`
 * wrapped in [FileProvider]) and handles APK installation permissions on Android 10+.
 */
object DownloadFileOpener {

    private const val APK_MIME = "application/vnd.android.package-archive"
    val FILE_PROVIDER_AUTHORITY: String
        get() = "${BuildConfig.APPLICATION_ID}.fileprovider"

    fun openDownloadedFile(
        context: Context,
        fileUriString: String?,
        fileName: String,
        mimeType: String?
    ): Boolean {
        if (fileUriString.isNullOrBlank()) return false
        val uri = resolveShareableUri(context, fileUriString) ?: return false
        val resolvedMime = mimeType?.takeIf { it.isNotBlank() }
            ?: if (fileName.endsWith(".apk", ignoreCase = true)) APK_MIME else "*/*"

        val isPdf = resolvedMime.equals("application/pdf", ignoreCase = true) ||
            fileName.endsWith(".pdf", ignoreCase = true)
        if (isPdf) {
            return runCatching {
                context.startActivity(PdfViewerActivity.createIntent(context, uri, fileName))
                true
            }.getOrDefault(false)
        }

        val isApk = resolvedMime.equals(APK_MIME, ignoreCase = true) ||
            fileName.endsWith(".apk", ignoreCase = true)

        if (isApk && !context.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return runCatching {
                context.startActivity(permIntent)
                true
            }.getOrDefault(false)
        }

        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, resolvedMime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(viewIntent)
            true
        }.getOrDefault(false)
    }

    private fun resolveShareableUri(context: Context, rawUri: String): Uri? {
        val parsed = Uri.parse(rawUri)
        if (parsed.scheme.equals("content", ignoreCase = true)) {
            return parsed
        }
        val path = if (parsed.scheme.equals("file", ignoreCase = true)) parsed.path else rawUri
        val file = path?.let { File(it) } ?: return null
        if (!file.isFile) return null
        return runCatching {
            FileProvider.getUriForFile(context, FILE_PROVIDER_AUTHORITY, file)
        }.getOrNull()
    }
}
