package io.github.daisukikaffuchino.hoshimi.util

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files

class IoExtensionsTest {

    @Test
    fun readBoundedBytesEnforcesExactCap() {
        val payload = ByteArray(1024) { (it and 0xFF).toByte() }
        assertArrayEquals(payload, ByteArrayInputStream(payload).readBoundedBytesOrThrow(1024))
        assertArrayEquals(payload, ByteArrayInputStream(payload).readBoundedBytesOrNull(1024))

        val ex = assertThrows(IOException::class.java) {
            ByteArrayInputStream(payload).readBoundedBytesOrThrow(1023, "over cap")
        }
        assertEquals("over cap", ex.message)
        assertNull(ByteArrayInputStream(payload).readBoundedBytesOrNull(1023))
    }

    @Test
    fun readBoundedUtf8DecodesAndRejectsOverflow() {
        val text = "星見 Hoshimi 浏览器"
        val rawLen = text.toByteArray(Charsets.UTF_8).size
        assertEquals(text, ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)).readBoundedUtf8OrThrow(rawLen))
        assertThrows(IOException::class.java) {
            ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)).readBoundedUtf8OrThrow(rawLen - 1)
        }
    }

    @Test
    fun writeAtomicBytesCreatesParentOverwritesAndLeavesNoTmpFile() {
        val root = Files.createTempDirectory("hoshimi_io_test").toFile()
        try {
            val target = File(root, "nested/config.txt")
            target.writeAtomicUtf8("first")
            assertEquals("first", target.readText(Charsets.UTF_8))
            assertFalse(File(target.parentFile, "config.txt.tmp").exists())

            target.writeAtomicUtf8("second-payload")
            assertEquals("second-payload", target.readText(Charsets.UTF_8))
            assertFalse(File(target.parentFile, "config.txt.tmp").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun sha256HexMatchesStandardVectors() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            "".sha256Hex()
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            "abc".sha256Hex()
        )
    }
}
