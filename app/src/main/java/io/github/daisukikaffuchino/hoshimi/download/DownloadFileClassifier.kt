package io.github.daisukikaffuchino.hoshimi.download

import java.util.Locale

/**
 * Categorizes downloaded items into user-facing filter tabs using file extension and MIME type.
 */
enum class DownloadFileCategory {
    ALL,
    APK,
    ARCHIVE,
    AUDIO,
    DOCUMENT,
    IMAGE,
    VIDEO,
    OTHER
}

object DownloadFileClassifier {

    private val apkExtensions = setOf("apk", "xapk", "apks", "apkm")

    private val archiveExtensions = setOf(
        "zip", "rar", "gz", "7z", "tar", "gtar", "bz", "bz2",
        "xz", "lzma", "z", "arj", "cab", "lzh", "iso", "jar", "ace", "tgz"
    )

    private val archiveMimeTypes = setOf(
        "application/zip",
        "application/x-zip-compressed",
        "application/x-7z-compressed",
        "application/x-rar-compressed",
        "application/vnd.rar",
        "application/x-tar",
        "application/gzip",
        "application/x-gzip",
        "application/x-bzip2",
        "application/x-xz",
        "application/java-archive"
    )

    private val audioExtensions = setOf(
        "mp3", "m4a", "aac", "wav", "flac", "ogg", "opus", "wma", "amr", "midi", "mid"
    )

    private val imageExtensions = setOf(
        "jpg", "jpeg", "png", "gif", "webp", "bmp", "svg", "heic", "heif", "avif", "ico"
    )

    private val videoExtensions = setOf(
        "mp4", "mkv", "webm", "mov", "avi", "flv", "wmv", "m4v", "3gp", "rmvb", "ts"
    )

    private val documentExtensions = setOf(
        "mht", "mhtml", "docx", "doc", "xml", "xul", "xls", "xlsx",
        "json", "jsonld", "epub", "js", "pdf", "ppt", "pptx",
        "azw", "azw3", "rtf", "odp", "ods", "odt", "sh", "php", "py",
        "txt", "md", "csv", "html", "htm"
    )

    private val documentMimeTypes = setOf(
        "application/pdf",
        "application/json",
        "application/ld+json",
        "application/xml",
        "application/epub+zip",
        "application/rtf",
        "application/msword",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/vnd.ms-excel",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "application/vnd.ms-powerpoint",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "application/javascript",
        "application/x-sh",
        "multipart/related"
    )

    fun classify(fileName: String, mimeType: String?): DownloadFileCategory {
        val ext = extractExtension(fileName)
        val mime = mimeType
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase(Locale.ROOT)
            .orEmpty()

        return when {
            ext in apkExtensions ||
                mime == "application/vnd.android.package-archive" ||
                mime == "application/vnd.apkm" -> DownloadFileCategory.APK

            ext in archiveExtensions || mime in archiveMimeTypes -> DownloadFileCategory.ARCHIVE

            mime.startsWith("audio/") || ext in audioExtensions -> DownloadFileCategory.AUDIO

            mime.startsWith("image/") || ext in imageExtensions -> DownloadFileCategory.IMAGE

            mime.startsWith("video/") -> DownloadFileCategory.VIDEO

            mime.startsWith("text/") ||
                ext in documentExtensions ||
                mime in documentMimeTypes -> DownloadFileCategory.DOCUMENT

            ext in videoExtensions -> DownloadFileCategory.VIDEO

            else -> DownloadFileCategory.OTHER
        }
    }

    private fun extractExtension(fileName: String): String {
        val trimmed = fileName.trim().substringBefore('?').substringBefore('#')
        val dot = trimmed.lastIndexOf('.')
        if (dot <= 0 || dot == trimmed.lastIndex) return ""
        return trimmed.substring(dot + 1).lowercase(Locale.ROOT)
    }
}
