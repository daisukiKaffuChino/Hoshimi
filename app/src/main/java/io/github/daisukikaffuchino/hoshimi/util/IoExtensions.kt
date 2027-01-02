package io.github.daisukikaffuchino.hoshimi.util

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

private const val DEFAULT_IO_BUFFER_BYTES = 16 * 1024

/**
 * Reads all bytes from this [InputStream] up to [maxBytes], throwing [IOException]
 * as soon as more than [maxBytes] bytes are encountered.
 */
fun InputStream.readBoundedBytesOrThrow(
    maxBytes: Int,
    limitMessage: String = "Stream exceeds max size ($maxBytes bytes)"
): ByteArray {
    require(maxBytes >= 0) { "maxBytes must be non-negative" }
    val out = ByteArrayOutputStream()
    val buf = ByteArray(DEFAULT_IO_BUFFER_BYTES)
    var total = 0
    while (true) {
        val n = read(buf)
        if (n <= 0) break
        total += n
        if (total > maxBytes) {
            throw IOException(limitMessage)
        }
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}

/**
 * Reads all bytes from this [InputStream] up to [maxBytes], returning `null`
 * if the stream exceeds [maxBytes].
 */
fun InputStream.readBoundedBytesOrNull(maxBytes: Int): ByteArray? {
    if (maxBytes < 0) return null
    val out = ByteArrayOutputStream()
    val buf = ByteArray(DEFAULT_IO_BUFFER_BYTES)
    var total = 0
    while (true) {
        val n = read(buf)
        if (n <= 0) break
        total += n
        if (total > maxBytes) return null
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}

/**
 * Reads a UTF-8 string from this [InputStream] up to [maxBytes] raw bytes,
 * throwing [IOException] if the byte limit is exceeded.
 */
fun InputStream.readBoundedUtf8OrThrow(
    maxBytes: Int,
    limitMessage: String = "Stream exceeds max size ($maxBytes bytes)"
): String = String(readBoundedBytesOrThrow(maxBytes, limitMessage), Charsets.UTF_8)

/**
 * Atomically writes [bytes] to this [File] through a sibling `<name>.tmp` file
 * (`renameTo` with `copyTo(overwrite = true) + delete()` fallback), cleaning up
 * the temporary file if an exception occurs.
 */
fun File.writeAtomicBytes(bytes: ByteArray) {
    val dir = parentFile
    if (dir != null && !dir.exists() && !dir.mkdirs() && !dir.isDirectory) {
        throw IOException("Unable to create parent directory: ${dir.absolutePath}")
    }
    val tmp = if (dir != null) File(dir, "$name.tmp") else File("$path.tmp")
    try {
        FileOutputStream(tmp).use { it.write(bytes) }
        if (!tmp.renameTo(this)) {
            tmp.copyTo(this, overwrite = true)
            tmp.delete()
        }
    } catch (t: Throwable) {
        runCatching { tmp.delete() }
        throw t
    }
}

/**
 * Atomically writes UTF-8 [text] to this [File] using [writeAtomicBytes].
 */
fun File.writeAtomicUtf8(text: String) {
    writeAtomicBytes(text.toByteArray(Charsets.UTF_8))
}

/**
 * Computes lowercase hexadecimal SHA-256 digest (64 hex chars) of this [ByteArray].
 */
fun ByteArray.sha256Hex(): String =
    MessageDigest.getInstance("SHA-256").digest(this).toHexString()

/**
 * Computes lowercase hexadecimal SHA-256 digest (64 hex chars) of UTF-8 encoded [String].
 */
fun String.sha256Hex(): String =
    toByteArray(Charsets.UTF_8).sha256Hex()
