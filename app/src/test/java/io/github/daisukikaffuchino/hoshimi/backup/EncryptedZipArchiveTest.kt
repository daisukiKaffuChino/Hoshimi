package io.github.daisukikaffuchino.hoshimi.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EncryptedZipArchiveTest {

    @Test
    fun encryptedZipRoundTripsAsciiAndUnicodeEntriesAndPasswords() {
        val entries = linkedMapOf(
            "manifest.json" to """{"format":"hoshimi-backup-v1"}""".toByteArray(Charsets.UTF_8),
            "bookmarks.json" to """{"items":[{"title":"星见浏览器"}]}""".repeat(200).toByteArray(Charsets.UTF_8),
            "scripts/空文件.user.js" to ByteArray(0),
            "scripts/中文脚本.user.js" to "// ==UserScript==\n// @name 测试\n// ==/UserScript==\n".toByteArray(Charsets.UTF_8)
        )
        val password = "星见-Backup!2027".toCharArray()
        val out = ByteArrayOutputStream()
        EncryptedZipArchive.writeEncryptedZip(out, entries, password)
        val archiveBytes = out.toByteArray()

        EncryptedZipArchive.validateEncryptedArchive(archiveBytes)
        // Ensure plaintext payload does not appear unencrypted inside the ZIP bytes.
        val rawLatin = String(archiveBytes, Charsets.ISO_8859_1)
        assertFalse(rawLatin.contains("hoshimi-backup-v1"))

        val unpacked = EncryptedZipArchive.readEntries(archiveBytes, "星见-Backup!2027".toCharArray())
        assertEquals(entries.size, unpacked.size)
        entries.forEach { (name, expected) ->
            assertArrayEquals("Mismatch for $name", expected, unpacked[name])
        }
    }

    @Test
    fun encryptedZipRejectsEmptyAndWrongPassword() {
        val out = ByteArrayOutputStream()
        EncryptedZipArchive.writeEncryptedZip(
            output = out,
            entries = mapOf("manifest.json" to "secret-data".toByteArray(Charsets.UTF_8)),
            password = "correct-password".toCharArray()
        )
        val archiveBytes = out.toByteArray()

        try {
            EncryptedZipArchive.readEntries(archiveBytes, password = CharArray(0))
            fail("Expected ZipWrongPasswordException")
        } catch (_: ZipWrongPasswordException) {
            // expected
        }

        try {
            EncryptedZipArchive.readEntries(archiveBytes, password = "wrong-password".toCharArray())
            fail("Expected ZipWrongPasswordException")
        } catch (_: ZipWrongPasswordException) {
            // expected
        }
    }

    @Test
    fun readerDetectsTamperedCiphertextWithHmac() {
        val out = ByteArrayOutputStream()
        EncryptedZipArchive.writeEncryptedZip(
            output = out,
            entries = mapOf("a.txt" to "0123456789abcdefghijklmnopqrstuvwxyz".repeat(10).toByteArray(Charsets.UTF_8)),
            password = "pass".toCharArray()
        )
        val tampered = out.toByteArray()
        val flipPos = 30 + "a.txt".length + 11 + 16 + 2 + 4
        tampered[flipPos] = (tampered[flipPos].toInt() xor 0xFF).toByte()

        try {
            EncryptedZipArchive.readEntries(tampered, password = "pass".toCharArray())
            fail("Expected ZipWrongPasswordException on tampered ciphertext")
        } catch (_: ZipWrongPasswordException) {
            // expected
        }
    }

    @Test
    fun rejectsUnencryptedStandardZipArchive() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write("""{"format":"hoshimi-backup-v1"}""".toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
        val plainBytes = out.toByteArray()

        try {
            EncryptedZipArchive.validateEncryptedArchive(plainBytes)
            fail("Expected InvalidZipArchiveException for unencrypted ZIP")
        } catch (_: InvalidZipArchiveException) {
            // expected
        }

        try {
            EncryptedZipArchive.readEntries(plainBytes, password = "pass".toCharArray())
            fail("Expected InvalidZipArchiveException for unencrypted ZIP")
        } catch (_: InvalidZipArchiveException) {
            // expected
        }
    }

    @Test
    fun readerRejectsInvalidArchiveBytes() {
        try {
            EncryptedZipArchive.validateEncryptedArchive("not a zip file".toByteArray(Charsets.UTF_8))
            fail("Expected InvalidZipArchiveException")
        } catch (_: InvalidZipArchiveException) {
            // expected
        }
    }
}
