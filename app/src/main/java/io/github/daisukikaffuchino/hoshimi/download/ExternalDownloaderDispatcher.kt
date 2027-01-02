package io.github.daisukikaffuchino.hoshimi.download

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import androidx.core.net.toUri

data class ExternalDownloaderApp(
    val packageName: String,
    val displayName: String
)

/**
 * Discovers installed third-party downloaders declared in `<queries>` (ADM, 1DM/IDM+, FDM,
 * DVGet, Aria2App, LeiFetch, GhostDownloader) and hands off download URL + headers.
 */
@Singleton
class ExternalDownloaderDispatcher @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    fun discoverInstalled(): List<ExternalDownloaderApp> {
        val pm = context.packageManager
        return SUPPORTED_DOWNLOADERS.filter { app ->
            isPackageInstalled(pm, app.packageName)
        }
    }

    fun dispatch(
        activityContext: Context,
        targetPackage: String,
        url: String,
        fileName: String? = null,
        mimeType: String? = null,
        headers: Map<String, String> = emptyMap()
    ): Boolean {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setPackage(targetPackage)
            if (!mimeType.isNullOrBlank()) {
                setDataAndType(url.toUri(), mimeType)
            } else {
                data = url.toUri()
            }
            if (!fileName.isNullOrBlank()) {
                putExtra(Intent.EXTRA_TITLE, fileName)
                putExtra("extra_filename", fileName)
            }
            headers["Referer"]?.let { putExtra("Referer", it) }
            headers["User-Agent"]?.let { putExtra("User-Agent", it) }
            headers["Cookie"]?.let { putExtra("Cookie", it) }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            activityContext.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun isPackageInstalled(pm: PackageManager, pkg: String): Boolean =
        runCatching {
            pm.getPackageInfo(pkg, 0)
            true
        }.getOrDefault(false)

    companion object {
        val SUPPORTED_DOWNLOADERS = listOf(
            ExternalDownloaderApp("com.dv.adm", "ADM"),
            ExternalDownloaderApp("com.dv.adm.pay", "ADM Pro"),
            ExternalDownloaderApp("idm.internet.download.manager", "1DM"),
            ExternalDownloaderApp("idm.internet.download.manager.plus", "1DM+"),
            ExternalDownloaderApp("idm.internet.download.manager.adm.lite", "1DM Lite"),
            ExternalDownloaderApp("org.freedownloadmanager.fdm", "Free Download Manager"),
            ExternalDownloaderApp("com.dv.get", "DVGet"),
            ExternalDownloaderApp("com.gianlu.aria2app", "Aria2App"),
            ExternalDownloaderApp("com.xunlei.downloadprovider", "Thunder / Xunlei"),
            ExternalDownloaderApp("com.ghost.downloader", "GhostDownloader")
        )
    }
}
