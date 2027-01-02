package io.github.daisukikaffuchino.hoshimi.pdf

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class PdfUriSecurityPolicyTest {

    private val pkg = "io.github.daisukikaffuchino.hoshimi"
    private val protectedDirs = listOf(
        "/data/user/0/$pkg",
        "/data/user_de/0/$pkg"
    )

    @Test
    fun `allows normal public storage pdf paths`() {
        assertFalse(
            PdfUriSecurityPolicy.isBlockedCanonicalPath(
                canonicalTargetPath = "/storage/emulated/0/Download/manual.pdf",
                protectedDirPaths = protectedDirs,
                packageName = pkg
            )
        )
        assertFalse(
            PdfUriSecurityPolicy.isBlockedCanonicalPath(
                canonicalTargetPath = "/sdcard/Documents/report.pdf",
                protectedDirPaths = protectedDirs,
                packageName = pkg
            )
        )
    }

    @Test
    fun `does not falsely block sibling package with shared prefix`() {
        assertFalse(
            PdfUriSecurityPolicy.isBlockedCanonicalPath(
                canonicalTargetPath = "/data/data/${pkg}.reader/files/public.pdf",
                protectedDirPaths = protectedDirs,
                packageName = pkg
            )
        )
        assertFalse(
            PdfUriSecurityPolicy.isBlockedCanonicalPath(
                canonicalTargetPath = "/data/user/0/${pkg}_beta/files/public.pdf",
                protectedDirPaths = protectedDirs,
                packageName = pkg
            )
        )
    }

    @Test
    fun `blocks dot-dot traversal and legacy data-data mount alias`() {
        assertTrue(
            PdfUriSecurityPolicy.isBlockedExternalRawPath(
                rawFilePath = "/storage/emulated/0/Download/../../../../data/user/0/$pkg/databases/hoshimi.db",
                protectedDirPaths = protectedDirs,
                packageName = pkg
            )
        )
        assertTrue(
            PdfUriSecurityPolicy.isBlockedCanonicalPath(
                canonicalTargetPath = "/data/data/$pkg/shared_prefs/prefs.xml",
                protectedDirPaths = protectedDirs,
                packageName = pkg
            )
        )
        assertTrue(
            PdfUriSecurityPolicy.isBlockedCanonicalPath(
                canonicalTargetPath = "/data/user/10/$pkg/files/secret.pdf",
                protectedDirPaths = protectedDirs,
                packageName = pkg
            )
        )
        assertTrue(
            PdfUriSecurityPolicy.isBlockedCanonicalPath(
                canonicalTargetPath = "/storage/emulated/0/Android/data/$pkg/cache/temp.pdf",
                protectedDirPaths = protectedDirs,
                packageName = pkg
            )
        )
    }

    @Test
    fun `blocks proc and sys virtual filesystems and blank paths`() {
        assertTrue(PdfUriSecurityPolicy.isBlockedCanonicalPath("/proc/self/maps", protectedDirs, pkg))
        assertTrue(PdfUriSecurityPolicy.isBlockedCanonicalPath("/proc/self/fd/12", protectedDirs, pkg))
        assertTrue(PdfUriSecurityPolicy.isBlockedCanonicalPath("/sys/kernel/notes", protectedDirs, pkg))
        assertTrue(PdfUriSecurityPolicy.isBlockedExternalRawPath(null, protectedDirs, pkg))
        assertTrue(PdfUriSecurityPolicy.isBlockedExternalRawPath("   ", protectedDirs, pkg))
    }

    @Test
    fun `blocks filesystem symlink pointing into protected directory`() {
        val root = Files.createTempDirectory("hoshimi_pdf_sec_test")
        try {
            val privateDir = Files.createDirectories(root.resolve("private_data"))
            val secretFile = Files.writeString(privateDir.resolve("secret.pdf"), "%PDF-1.4")
            val publicDir = Files.createDirectories(root.resolve("public_dir"))
            val symlink = publicDir.resolve("innocent.pdf")
            Files.createSymbolicLink(symlink, secretFile)

            assertTrue(
                PdfUriSecurityPolicy.isBlockedExternalRawPath(
                    rawFilePath = symlink.toFile().absolutePath,
                    protectedDirPaths = listOf(privateDir.toFile().absolutePath),
                    packageName = pkg
                )
            )
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}
