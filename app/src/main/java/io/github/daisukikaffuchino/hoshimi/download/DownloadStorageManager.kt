package io.github.daisukikaffuchino.hoshimi.download

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.MediaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import javax.inject.Inject
import javax.inject.Singleton
import androidx.core.net.toUri

/**
 * Abstracts random-offset writing with mandatory `FileChannel.force(false)` flush across:
 * 1. Default public Downloads (MediaStore `IS_PENDING=1` + `openFileDescriptor("rw")` random writes)
 * 2. User-selected SAF tree URI (private cache temp file random writes, then stream copy on finish)
 */
interface DownloadWriteTarget {
    val fileUri: String?
    val tempPath: String?

    fun writeAtOffsetAndFlush(offset: Long, data: ByteArray, length: Int)
    fun truncateToZero()
    fun finalizeTarget(fileName: String, mimeType: String): Uri?
    fun close()
}

@Singleton
class DownloadStorageManager @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    private val resolver: ContentResolver = context.contentResolver
    private val safTempDir: File = File(context.cacheDir, "downloads")

    fun prepareTarget(
        taskId: Long,
        fileName: String,
        mimeType: String,
        existingFileUri: String?,
        existingTempPath: String?,
        safTreeUriString: String?
    ): DownloadWriteTarget {
        val safTreeUri = safTreeUriString?.takeIf { it.isNotBlank() }?.let { it.toUri() }
        return if (safTreeUri != null) {
            if (!safTempDir.exists()) safTempDir.mkdirs()
            val tempFile = if (!existingTempPath.isNullOrBlank()) {
                File(existingTempPath)
            } else {
                File(safTempDir, "task_${taskId}.part")
            }
            if (!tempFile.exists()) tempFile.createNewFile()
            SafTempWriteTarget(
                resolver = resolver,
                safTreeUri = safTreeUri,
                tempFile = tempFile
            )
        } else {
            val targetUri = existingFileUri?.takeIf { it.isNotBlank() }?.let { it.toUri() }
                ?: insertPendingMediaStoreDownload(fileName, mimeType)
            MediaStoreWriteTarget(
                resolver = resolver,
                uri = targetUri
            )
        }
    }

    fun createDirectMediaStoreOrSafUri(
        fileName: String,
        mimeType: String,
        safTreeUriString: String?
    ): Pair<Uri, Boolean> {
        val safTreeUri = safTreeUriString?.takeIf { it.isNotBlank() }?.let { it.toUri() }
        if (safTreeUri != null) {
            val docId = DocumentsContract.getTreeDocumentId(safTreeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(safTreeUri, docId)
            val created = DocumentsContract.createDocument(resolver, parentDocUri, mimeType, fileName)
            if (created != null) {
                return created to false
            }
        }
        return insertPendingMediaStoreDownload(fileName, mimeType) to true
    }

    fun markMediaStoreCompleted(uri: Uri) {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.IS_PENDING, 0)
        }
        runCatching { resolver.update(uri, values, null, null) }
    }

    fun deleteArtifacts(fileUri: String?, tempPath: String?) {
        if (!tempPath.isNullOrBlank()) {
            runCatching { File(tempPath).delete() }
        }
        if (!fileUri.isNullOrBlank()) {
            runCatching {
                val uri = fileUri.toUri()
                if (DocumentsContract.isDocumentUri(context, uri)) {
                    DocumentsContract.deleteDocument(resolver, uri)
                } else {
                    resolver.delete(uri, null, null)
                }
            }
        }
    }

    private fun insertPendingMediaStoreDownload(fileName: String, mimeType: String): Uri {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType.ifBlank { "application/octet-stream" })
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        return requireNotNull(
            resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        ) { "Failed to insert MediaStore.Downloads entry for $fileName" }
    }

    private class MediaStoreWriteTarget(
        private val resolver: ContentResolver,
        private val uri: Uri
    ) : DownloadWriteTarget {
        override val fileUri: String = uri.toString()
        override val tempPath: String? = null

        private val pfd: ParcelFileDescriptor = requireNotNull(
            resolver.openFileDescriptor(uri, "rw")
        ) { "openFileDescriptor(\"rw\") failed for $uri" }
        private val outputStream = FileOutputStream(pfd.fileDescriptor)
        private val channel: FileChannel = outputStream.channel

        @Synchronized
        override fun writeAtOffsetAndFlush(offset: Long, data: ByteArray, length: Int) {
            val buffer = ByteBuffer.wrap(data, 0, length)
            var pos = offset
            while (buffer.hasRemaining()) {
                val written = channel.write(buffer, pos)
                check(written > 0) { "FileChannel.write returned $written at $pos" }
                pos += written
            }
            // Mandatory flush BEFORE caller updates Room chunks.downloaded / tasks.downloaded_size.
            channel.force(false)
        }

        @Synchronized
        override fun truncateToZero() {
            channel.truncate(0L)
            channel.force(false)
        }

        @Synchronized
        override fun finalizeTarget(fileName: String, mimeType: String): Uri {
            runCatching { channel.force(true) }
            close()
            val values = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            resolver.update(uri, values, null, null)
            return uri
        }

        @Synchronized
        override fun close() {
            runCatching { channel.close() }
            runCatching { outputStream.close() }
            runCatching { pfd.close() }
        }
    }

    private class SafTempWriteTarget(
        private val resolver: ContentResolver,
        private val safTreeUri: Uri,
        private val tempFile: File
    ) : DownloadWriteTarget {
        override val fileUri: String? = null
        override val tempPath: String = tempFile.absolutePath

        private val raf = RandomAccessFile(tempFile, "rw")
        private val channel: FileChannel = raf.channel

        @Synchronized
        override fun writeAtOffsetAndFlush(offset: Long, data: ByteArray, length: Int) {
            val buffer = ByteBuffer.wrap(data, 0, length)
            var pos = offset
            while (buffer.hasRemaining()) {
                val written = channel.write(buffer, pos)
                check(written > 0) { "SAF temp FileChannel.write returned $written at $pos" }
                pos += written
            }
            // Mandatory flush BEFORE caller updates Room progress.
            channel.force(false)
        }

        @Synchronized
        override fun truncateToZero() {
            channel.truncate(0L)
            channel.force(false)
        }

        @Synchronized
        override fun finalizeTarget(fileName: String, mimeType: String): Uri? {
            runCatching { channel.force(true) }
            close()
            val docId = DocumentsContract.getTreeDocumentId(safTreeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(safTreeUri, docId)
            val destUri = DocumentsContract.createDocument(
                resolver,
                parentDocUri,
                mimeType.ifBlank { "application/octet-stream" },
                fileName
            ) ?: throw java.io.IOException("Failed to create SAF document for $fileName")

            FileInputStream(tempFile).use { input ->
                val out = resolver.openOutputStream(destUri, "w")
                    ?: throw java.io.IOException("Failed to open SAF output stream for $destUri")
                out.use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                    }
                    output.flush()
                }
            }
            runCatching { tempFile.delete() }
            return destUri
        }

        @Synchronized
        override fun close() {
            runCatching { channel.close() }
            runCatching { raf.close() }
        }
    }
}
