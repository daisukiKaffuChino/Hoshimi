package io.github.daisukikaffuchino.hoshimi.settings

import android.content.Context
import android.webkit.WebSettings
import androidx.webkit.WebViewCompat
import io.github.daisukikaffuchino.hoshimi.R

/**
 * Resolves the active Android WebView / Chromium provider label and version string.
 */
object WebViewKernelInfo {
    private val CHROME_VERSION_REGEX = Regex("""Chrome/([0-9.]+)""")

    fun resolve(context: Context): String {
        val pkg = runCatching { WebViewCompat.getCurrentWebViewPackage(context) }.getOrNull()
        val label = pkg?.applicationInfo
            ?.let { info -> runCatching { info.loadLabel(context.packageManager)?.toString()?.trim() }.getOrNull() }
        val versionName = pkg?.versionName?.trim()
        val uaFallback = if (versionName.isNullOrBlank()) {
            runCatching { WebSettings.getDefaultUserAgent(context) }.getOrNull()
        } else {
            null
        }
        return format(
            label = label,
            versionName = versionName,
            userAgentFallback = uaFallback,
            unknownFallback = context.getString(R.string.about_webview_kernel_unknown)
        )
    }

    fun format(
        label: String?,
        versionName: String?,
        userAgentFallback: String?,
        unknownFallback: String = "未知"
    ): String {
        val cleanVersion = versionName?.trim().orEmpty()
        if (cleanVersion.isNotEmpty()) {
            val cleanLabel = label?.trim().orEmpty()
            return if (cleanLabel.isNotEmpty()) "$cleanLabel $cleanVersion" else cleanVersion
        }
        val uaVersion = userAgentFallback?.let { CHROME_VERSION_REGEX.find(it)?.groupValues?.getOrNull(1) }
        if (!uaVersion.isNullOrBlank()) {
            return "Chromium $uaVersion"
        }
        return unknownFallback
    }
}
