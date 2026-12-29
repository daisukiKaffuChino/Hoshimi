package io.github.daisukikaffuchino.hoshimi.shortcut

import android.content.Context
import android.graphics.Bitmap
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.routing.ShellIntents
import java.security.MessageDigest

/**
 * Pins web pages to the system launcher using AndroidX [ShortcutManagerCompat.requestPinShortcut],
 * avoiding deprecated `INSTALL_SHORTCUT` broadcasts and OEM-specific permissions.
 */
object WebShortcutHelper {

    fun isPinSupported(context: Context): Boolean =
        ShortcutManagerCompat.isRequestPinShortcutSupported(context)

    fun pinWebPage(
        context: Context,
        url: String,
        title: String,
        favicon: Bitmap? = null
    ): Boolean {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty() || !isPinSupported(context)) return false
        val label = title.trim().ifBlank { cleanUrl }.take(40)
        val icon = if (favicon != null && !favicon.isRecycled) {
            IconCompat.createWithBitmap(favicon)
        } else {
            IconCompat.createWithResource(context, R.mipmap.ic_launcher)
        }
        val launchIntent = ShellIntents.openUrl(
            context = context,
            url = cleanUrl,
            newTab = true,
            source = "pinned_shortcut",
            externalCaller = true
        )
        val shortcutId = "hoshimi_web_${sha16(cleanUrl)}"
        val info = ShortcutInfoCompat.Builder(context, shortcutId)
            .setShortLabel(label)
            .setLongLabel(label)
            .setIcon(icon)
            .setIntent(launchIntent)
            .build()
        return ShortcutManagerCompat.requestPinShortcut(context, info, null)
    }

    private fun sha16(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }
}
