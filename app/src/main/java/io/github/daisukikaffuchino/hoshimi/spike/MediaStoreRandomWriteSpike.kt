package io.github.daisukikaffuchino.hoshimi.spike

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * Random-offset FileChannel writer enforcing `FileChannel.force(false)` before progress updates.
 * Reused by both MediaStore (`openFileDescriptor("rw")`) and SAF temp-file chunk downloaders.
 */
object RandomAccessChunkWriter {
    fun writeChunkAndFlush(channel: FileChannel, offset: Long, data: ByteArray) {
        val buffer = ByteBuffer.wrap(data)
        var position = offset
        while (buffer.hasRemaining()) {
            val written = channel.write(buffer, position)
            check(written > 0) { "FileChannel.write returned $written at offset $position" }
            position += written
        }
        channel.force(false)
    }

    fun readAllBytes(fd: FileDescriptor): ByteArray =
        FileInputStream(fd).use { input ->
            input.channel.position(0L)
            input.readBytes()
        }
}

/**
 * Spike 3: Verifies `MediaStore.Downloads` + `IS_PENDING` + `openFileDescriptor("rw")` +
 * out-of-order `FileChannel` random-offset writes with `force(false)` and exact byte verification.
 */
class MediaStoreRandomWriteSpike(
    private val contentResolver: ContentResolver
) {
    fun run(): SpikeResult {
        val fileName = "hoshimi_spike_${System.currentTimeMillis()}.bin"
        val insertValues = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }

        var insertedUri: Uri? = null
        return try {
            insertedUri = contentResolver.insert(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                insertValues
            ) ?: return SpikeResult(
                name = "Spike 3: MediaStore Random Write",
                passed = false,
                detail = "ContentResolver.insert returned null."
            )

            val chunk0 = ByteArray(4096) { (it % 251).toByte() }
            val chunk1 = ByteArray(4096) { ((it * 7 + 3) % 251).toByte() }
            val chunk2 = ByteArray(4096) { ((it * 13 + 11) % 251).toByte() }
            val expected = chunk0 + chunk1 + chunk2

            contentResolver.openFileDescriptor(insertedUri, "rw")?.use { pfd ->
                FileOutputStream(pfd.fileDescriptor).channel.use { channel ->
                    // Intentionally write out of order: chunk 2 -> chunk 0 -> chunk 1.
                    RandomAccessChunkWriter.writeChunkAndFlush(channel, 8192L, chunk2)
                    RandomAccessChunkWriter.writeChunkAndFlush(channel, 0L, chunk0)
                    RandomAccessChunkWriter.writeChunkAndFlush(channel, 4096L, chunk1)
                }
            } ?: return SpikeResult(
                name = "Spike 3: MediaStore Random Write",
                passed = false,
                detail = "openFileDescriptor(\"rw\") returned null."
            )

            val publishValues = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            contentResolver.update(insertedUri, publishValues, null, null)

            val actual = contentResolver.openFileDescriptor(insertedUri, "r")?.use { pfd ->
                RandomAccessChunkWriter.readAllBytes(pfd.fileDescriptor)
            } ?: ByteArray(0)

            val matched = actual.contentEquals(expected)
            SpikeResult(
                name = "Spike 3: MediaStore Random Write",
                passed = matched,
                detail = "uri=$insertedUri, expectedBytes=${expected.size}, actualBytes=${actual.size}, exactMatch=$matched"
            )
        } catch (t: Throwable) {
            SpikeResult(
                name = "Spike 3: MediaStore Random Write",
                passed = false,
                detail = "Failed: ${t.javaClass.simpleName}: ${t.message}"
            )
        } finally {
            insertedUri?.let { uri ->
                runCatching { contentResolver.delete(uri, null, null) }
            }
        }
    }
}
