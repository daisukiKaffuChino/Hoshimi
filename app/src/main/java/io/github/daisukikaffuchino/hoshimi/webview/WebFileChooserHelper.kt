package io.github.daisukikaffuchino.hoshimi.webview

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap

/**
 * Pure helpers for normalizing WebView `<input type="file">` accept filters,
 * building a system document/content picker intent, and parsing multi/single results.
 */
object WebFileChooserHelper {

    private const val WILDCARD_MIME = "*/*"

    fun resolveMimeTypes(acceptTypes: Array<String>?): Array<String> {
        if (acceptTypes.isNullOrEmpty()) return arrayOf(WILDCARD_MIME)
        val resolved = LinkedHashSet<String>()
        for (rawEntry in acceptTypes) {
            for (part in rawEntry.split(',')) {
                val token = part.trim().lowercase()
                if (token.isEmpty()) continue
                if (token == WILDCARD_MIME) {
                    return arrayOf(WILDCARD_MIME)
                }
                if (token.contains('/')) {
                    resolved.add(token)
                } else {
                    val ext = token.removePrefix(".")
                    if (ext.isNotEmpty()) {
                        val mapped = lookupMimeTypeForExtension(ext)
                        if (!mapped.isNullOrBlank()) {
                            resolved.add(mapped)
                        } else {
                            return arrayOf(WILDCARD_MIME)
                        }
                    }
                }
            }
        }
        return if (resolved.isEmpty()) arrayOf(WILDCARD_MIME) else resolved.toTypedArray()
    }

    fun buildChooserIntent(acceptTypes: Array<String>?, allowMultiple: Boolean): Intent {
        val mimes = resolveMimeTypes(acceptTypes)
        val primaryType = if (mimes.size == 1) mimes[0] else WILDCARD_MIME
        return Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = primaryType
            if (mimes.size > 1) {
                putExtra(Intent.EXTRA_MIME_TYPES, mimes)
            }
            if (allowMultiple) {
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
        }
    }

    fun extractResultUris(resultCode: Int, data: Intent?): Array<Uri>? {
        if (resultCode != Activity.RESULT_OK || data == null) return null
        val clip = data.clipData
        if (clip != null && clip.itemCount > 0) {
            val uris = ArrayList<Uri>(clip.itemCount)
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { uris.add(it) }
            }
            return if (uris.isEmpty()) null else uris.toTypedArray()
        }
        val single = data.data
        return if (single != null) arrayOf(single) else null
    }

    private fun lookupMimeTypeForExtension(ext: String): String? {
        val androidMapped = runCatching {
            MimeTypeMap.getSingleton()?.getMimeTypeFromExtension(ext)
        }.getOrNull()
        if (!androidMapped.isNullOrBlank()) return androidMapped
        return FALLBACK_EXT_MIME_MAP[ext]
    }

    private val FALLBACK_EXT_MIME_MAP = mapOf(
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "png" to "image/png",
        "gif" to "image/gif",
        "webp" to "image/webp",
        "svg" to "image/svg+xml",
        "pdf" to "application/pdf",
        "txt" to "text/plain",
        "csv" to "text/csv",
        "json" to "application/json",
        "zip" to "application/zip",
        "mp3" to "audio/mpeg",
        "wav" to "audio/wav",
        "mp4" to "video/mp4",
        "webm" to "video/webm",
        "apk" to "application/vnd.android.package-archive"
    )
}
