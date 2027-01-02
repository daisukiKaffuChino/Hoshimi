package io.github.daisukikaffuchino.hoshimi.pdf

import android.annotation.SuppressLint
import java.io.File

/**
 * Pure path validation rules guarding exported [PdfViewerActivity] against external `file://`,
 * `..` traversal, `/data/data/<pkg>` mount aliases, and symlink TOCTOU attacks targeting
 * the app's private data directories.
 */
object PdfUriSecurityPolicy {

    /**
     * Resolves [rawFilePath] using [File.getCanonicalPath] and checks whether it points inside
     * any private app directory, multi-user Android data alias, or virtual kernel filesystem.
     * Fails closed (`true` = blocked) on blank or non-canonicalizable paths.
     */
    fun isBlockedExternalRawPath(
        rawFilePath: String?,
        protectedDirPaths: Collection<String>,
        packageName: String
    ): Boolean {
        val path = rawFilePath?.takeIf { it.isNotBlank() } ?: return true
        val canonical = runCatching { File(path).canonicalPath }.getOrNull() ?: return true
        return isBlockedCanonicalPath(canonical, protectedDirPaths, packageName)
    }

    /**
     * Evaluates an already-canonicalized path (or kernel `readlink("/proc/self/fd/N")` target).
     */
    // Denylist intentionally matches literal Android private-storage mount prefixes.
    @SuppressLint("SdCardPath")
    fun isBlockedCanonicalPath(
        canonicalTargetPath: String,
        protectedDirPaths: Collection<String>,
        packageName: String
    ): Boolean {
        val normalizedTarget = canonicalTargetPath.trim()
        if (normalizedTarget.isEmpty() || !normalizedTarget.startsWith('/')) return true

        // Block virtual kernel filesystems (/proc, /sys)
        if (isSameOrUnderDirectory(normalizedTarget, "/proc") ||
            isSameOrUnderDirectory(normalizedTarget, "/sys")
        ) {
            return true
        }

        // Block explicit protected directories (both raw and canonical forms)
        for (dir in protectedDirPaths) {
            val trimmed = dir.trim().trimEnd('/')
            if (trimmed.isEmpty()) continue
            if (isSameOrUnderDirectory(normalizedTarget, trimmed)) return true
            val canonicalDir = runCatching { File(trimmed).canonicalPath.trimEnd('/') }.getOrNull()
            if (!canonicalDir.isNullOrEmpty() && isSameOrUnderDirectory(normalizedTarget, canonicalDir)) {
                return true
            }
        }

        // Block standard Android package data aliases across all user profiles:
        // /data/data/<pkg>, /data/user/<id>/<pkg>, /data/user_de/<id>/<pkg>,
        // and external private sandbox /Android/data/<pkg>
        val cleanPkg = packageName.trim()
        if (cleanPkg.isNotEmpty()) {
            if (isSameOrUnderDirectory(normalizedTarget, "/data/data/$cleanPkg")) return true
            val pkgSegmentRegex = Regex(
                """^/(?:data/(?:user|user_de)/\d+|.*(?:/|^)Android/data)/${Regex.escape(cleanPkg)}(?:/.*)?$"""
            )
            if (pkgSegmentRegex.matches(normalizedTarget)) return true
        }

        return false
    }

    private fun isSameOrUnderDirectory(targetPath: String, dirPathNoTrailingSlash: String): Boolean {
        if (dirPathNoTrailingSlash.isEmpty()) return false
        return targetPath == dirPathNoTrailingSlash ||
            targetPath.startsWith("$dirPathNoTrailingSlash/")
    }
}
