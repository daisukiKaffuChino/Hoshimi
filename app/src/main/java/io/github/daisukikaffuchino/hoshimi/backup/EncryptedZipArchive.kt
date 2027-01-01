package io.github.daisukikaffuchino.hoshimi.backup

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Calendar
import java.util.zip.Deflater
import java.util.zip.Inflater
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class InvalidZipArchiveException(message: String) : IOException(message)

class ZipWrongPasswordException(
    message: String = "Incorrect ZIP archive password"
) : IOException(message)

class UnsupportedZipEncryptionException(message: String) : IOException(message)

/**
 * Pure-JDK standard WinZip AE-2 (AES-256) password-protected ZIP writer and reader.
 * Archives follow the WinZip AE-2 specification (method 99, extra field 0x9901,
 * PBKDF2-HMAC-SHA1 1000 iterations, 1-based little-endian AES-256-CTR counter,
 * 10-byte HMAC-SHA1 authentication code) so they can be unpacked by standard tools
 * (7-Zip, WinRAR, ZArchiver, etc.) using the archive password.
 */
object EncryptedZipArchive {

    const val MAX_ARCHIVE_BYTES = 64 * 1024 * 1024
    const val MAX_ENTRIES = 5_000
    const val MAX_ENTRY_BYTES = 16 * 1024 * 1024
    const val MAX_TOTAL_BYTES = 64 * 1024 * 1024

    private const val SIG_LFH = 0x04034b50
    private const val SIG_CDH = 0x02014b50
    private const val SIG_EOCD = 0x06054b50

    private const val METHOD_STORE = 0
    private const val METHOD_DEFLATE = 8
    private const val METHOD_WINZIP_AES = 99

    private const val FLAG_ENCRYPTED = 0x0001
    private const val FLAG_UTF8 = 0x0800

    private const val EXTRA_ID_WINZIP_AES = 0x9901
    private const val AE_VERSION_2 = 2
    private const val AES_STRENGTH_256 = 3

    private const val PBKDF2_ITERATIONS = 1000
    private const val AES_KEY_BYTES = 32
    private const val SALT_BYTES = 16
    private const val PVV_LENGTH = 2
    private const val AUTH_CODE_LENGTH = 10
    private const val VERSION_WINZIP_AES = 51

    private val secureRandom = SecureRandom()

    private data class CentralEntry(
        val name: String,
        val flags: Int,
        val method: Int,
        val compressedSize: Long,
        val localHeaderOffset: Long,
        val extra: ByteArray
    )

    private data class AesExtra(
        val actualMethod: Int
    )

    private data class WrittenEntryMeta(
        val nameBytes: ByteArray,
        val extraBytes: ByteArray,
        val dosTime: Int,
        val dosDate: Int,
        val compressedSize: Long,
        val uncompressedSize: Long,
        val localHeaderOffset: Long
    )

    fun readBoundedBytes(input: InputStream, maxBytes: Int = MAX_ARCHIVE_BYTES): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) {
                throw IOException("Backup archive exceeds max size ($maxBytes bytes)")
            }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    fun writeEncryptedZip(
        output: OutputStream,
        entries: Map<String, ByteArray>,
        password: CharArray,
        timestampMs: Long = System.currentTimeMillis()
    ) {
        require(password.isNotEmpty()) { "Backup ZIP password must not be empty" }
        val passwordBytes = encodeUtf8(password)
        try {
            val (dosTime, dosDate) = toDosDateTime(timestampMs)
            val metas = ArrayList<WrittenEntryMeta>(entries.size)
            var currentOffset = 0L

            for ((rawName, plainData) in entries) {
                val name = rawName.trimStart('/')
                require(name.isNotEmpty() && !name.contains("..") && !name.contains('\\')) {
                    "Invalid ZIP entry name: $rawName"
                }
                val nameBytes = name.toByteArray(Charsets.UTF_8)

                val actualMethod: Int
                val compressedPlain: ByteArray
                if (plainData.isEmpty()) {
                    actualMethod = METHOD_STORE
                    compressedPlain = ByteArray(0)
                } else {
                    actualMethod = METHOD_DEFLATE
                    compressedPlain = rawDeflate(plainData)
                }

                val salt = ByteArray(16)
                secureRandom.nextBytes(salt)
                val derived = pbkdf2HmacSha1(passwordBytes, salt, PBKDF2_ITERATIONS, 32 + 32 + PVV_LENGTH)
                val aesKey = derived.copyOfRange(0, 32)
                val hmacKey = derived.copyOfRange(32, 64)
                val pvv = derived.copyOfRange(64, 66)

                val ciphertext: ByteArray
                val authCode: ByteArray
                try {
                    ciphertext = winZipAesCtrTransform(aesKey, compressedPlain)
                    authCode = computeTruncatedHmacSha1(hmacKey, ciphertext)
                } finally {
                    derived.fill(0)
                    aesKey.fill(0)
                    hmacKey.fill(0)
                }

                val extraBytes = buildAesExtraField(
                    aeVersion = AE_VERSION_2,
                    strength = AES_STRENGTH_256,
                    actualMethod = actualMethod
                )
                val totalCompressedSize = (salt.size + pvv.size + ciphertext.size + authCode.size).toLong()
                val lfh = buildLocalFileHeader(
                    flags = FLAG_ENCRYPTED or FLAG_UTF8,
                    method = METHOD_WINZIP_AES,
                    dosTime = dosTime,
                    dosDate = dosDate,
                    crc32 = 0L,
                    compressedSize = totalCompressedSize,
                    uncompressedSize = plainData.size.toLong(),
                    nameBytes = nameBytes,
                    extraBytes = extraBytes
                )

                val entryOffset = currentOffset
                output.write(lfh)
                output.write(salt)
                output.write(pvv)
                output.write(ciphertext)
                output.write(authCode)
                currentOffset += lfh.size.toLong() + totalCompressedSize

                metas += WrittenEntryMeta(
                    nameBytes = nameBytes,
                    extraBytes = extraBytes,
                    dosTime = dosTime,
                    dosDate = dosDate,
                    compressedSize = totalCompressedSize,
                    uncompressedSize = plainData.size.toLong(),
                    localHeaderOffset = entryOffset
                )
            }

            val centralDirOffset = currentOffset
            val centralDirBuf = ByteArrayOutputStream()
            for (meta in metas) {
                val cdh = buildCentralDirectoryHeader(
                    flags = FLAG_ENCRYPTED or FLAG_UTF8,
                    method = METHOD_WINZIP_AES,
                    dosTime = meta.dosTime,
                    dosDate = meta.dosDate,
                    crc32 = 0L,
                    compressedSize = meta.compressedSize,
                    uncompressedSize = meta.uncompressedSize,
                    localHeaderOffset = meta.localHeaderOffset,
                    nameBytes = meta.nameBytes,
                    extraBytes = meta.extraBytes
                )
                centralDirBuf.write(cdh)
            }
            val centralDirBytes = centralDirBuf.toByteArray()
            output.write(centralDirBytes)

            val eocd = buildEocd(
                entryCount = metas.size,
                centralDirSize = centralDirBytes.size.toLong(),
                centralDirOffset = centralDirOffset
            )
            output.write(eocd)
            output.flush()
        } finally {
            passwordBytes.fill(0)
        }
    }

    fun validateEncryptedArchive(zipBytes: ByteArray) {
        val entries = parseCentralDirectory(zipBytes).filterNot { it.name.endsWith("/") }
        if (entries.isEmpty()) {
            throw InvalidZipArchiveException("Archive contains no files")
        }
        for (entry in entries) {
            if ((entry.flags and FLAG_ENCRYPTED) == 0) {
                throw InvalidZipArchiveException("Unencrypted backup archive is not supported")
            }
            if (entry.method != METHOD_WINZIP_AES) {
                throw UnsupportedZipEncryptionException("Unsupported ZIP encryption method (${entry.method})")
            }
        }
    }

    fun readEntries(
        zipBytes: ByteArray,
        password: CharArray
    ): Map<String, ByteArray> {
        if (password.isEmpty()) {
            throw ZipWrongPasswordException()
        }
        val centralEntries = parseCentralDirectory(zipBytes)
        val passwordBytes = encodeUtf8(password)
        try {
            val result = LinkedHashMap<String, ByteArray>(centralEntries.size)
            var totalUncompressed = 0L

            for (entry in centralEntries) {
                val name = entry.name
                if (name.endsWith("/")) continue
                if (name.contains("..") || name.startsWith("/") || name.contains('\\')) {
                    continue
                }
                if ((entry.flags and FLAG_ENCRYPTED) == 0) {
                    throw InvalidZipArchiveException("Unencrypted ZIP entry is not supported: $name")
                }
                if (entry.method != METHOD_WINZIP_AES) {
                    throw UnsupportedZipEncryptionException("Unsupported ZIP encryption method (${entry.method})")
                }

                if (entry.localHeaderOffset < 0L || entry.localHeaderOffset > zipBytes.size.toLong() - 30L) {
                    throw InvalidZipArchiveException("Corrupted local header offset for $name")
                }
                val lfhOffset = entry.localHeaderOffset.toInt()
                if (readIntLe(zipBytes, lfhOffset) != SIG_LFH) {
                    throw InvalidZipArchiveException("Invalid local file header signature for $name")
                }
                val lfhNameLen = readUShortLe(zipBytes, lfhOffset + 26)
                val lfhExtraLen = readUShortLe(zipBytes, lfhOffset + 28)
                val lfhExtraStartLong = lfhOffset.toLong() + 30L + lfhNameLen.toLong()
                val dataStartLong = lfhExtraStartLong + lfhExtraLen.toLong()
                if (entry.compressedSize < 0L ||
                    dataStartLong < 0L ||
                    dataStartLong + entry.compressedSize > zipBytes.size.toLong()
                ) {
                    throw InvalidZipArchiveException("Corrupted entry bounds for $name")
                }
                val lfhExtraStart = lfhExtraStartLong.toInt()
                val dataStart = dataStartLong.toInt()
                val compressedLen = entry.compressedSize.toInt()
                val payload = zipBytes.copyOfRange(dataStart, dataStart + compressedLen)

                val lfhExtra = if (lfhExtraLen > 0 && lfhExtraStart + lfhExtraLen <= zipBytes.size) {
                    zipBytes.copyOfRange(lfhExtraStart, lfhExtraStart + lfhExtraLen)
                } else {
                    ByteArray(0)
                }
                val aesExtra = parseAesExtraField(entry.extra)
                    ?: parseAesExtraField(lfhExtra)
                    ?: throw UnsupportedZipEncryptionException("Missing WinZip AE-2 AES-256 extra field for $name")
                val remainingTotal = (MAX_TOTAL_BYTES - totalUncompressed).coerceAtLeast(0L).toInt()
                val plainBytes = decryptAndDecompressWinZipAes(
                    payload = payload,
                    aesExtra = aesExtra,
                    passwordBytes = passwordBytes,
                    maxAllowedBytes = minOf(MAX_ENTRY_BYTES, remainingTotal)
                )

                totalUncompressed += plainBytes.size
                if (totalUncompressed > MAX_TOTAL_BYTES) {
                    throw IOException("Backup archive exceeds uncompressed size limit")
                }
                result[name] = plainBytes
            }
            return result
        } finally {
            passwordBytes.fill(0)
        }
    }

    private fun decryptAndDecompressWinZipAes(
        payload: ByteArray,
        aesExtra: AesExtra,
        passwordBytes: ByteArray,
        maxAllowedBytes: Int
    ): ByteArray {
        val minPayloadLen = SALT_BYTES + PVV_LENGTH + AUTH_CODE_LENGTH
        if (payload.size < minPayloadLen) {
            throw InvalidZipArchiveException("Truncated WinZip AES payload")
        }

        val salt = payload.copyOfRange(0, SALT_BYTES)
        val storedPvv = payload.copyOfRange(SALT_BYTES, SALT_BYTES + PVV_LENGTH)
        val cipherStart = SALT_BYTES + PVV_LENGTH
        val cipherEnd = payload.size - AUTH_CODE_LENGTH
        val ciphertext = payload.copyOfRange(cipherStart, cipherEnd)
        val storedAuth = payload.copyOfRange(cipherEnd, payload.size)

        val derived = pbkdf2HmacSha1(passwordBytes, salt, PBKDF2_ITERATIONS, AES_KEY_BYTES * 2 + PVV_LENGTH)
        val aesKey = derived.copyOfRange(0, AES_KEY_BYTES)
        val hmacKey = derived.copyOfRange(AES_KEY_BYTES, AES_KEY_BYTES * 2)
        val expectedPvv = derived.copyOfRange(AES_KEY_BYTES * 2, AES_KEY_BYTES * 2 + PVV_LENGTH)

        try {
            if (!MessageDigest.isEqual(storedPvv, expectedPvv)) {
                throw ZipWrongPasswordException()
            }
            val computedAuth = computeTruncatedHmacSha1(hmacKey, ciphertext)
            if (!MessageDigest.isEqual(storedAuth, computedAuth)) {
                throw ZipWrongPasswordException()
            }
            val decryptedCompressed = winZipAesCtrTransform(aesKey, ciphertext)
            return decompressByMethod(decryptedCompressed, aesExtra.actualMethod, maxAllowedBytes)
        } finally {
            derived.fill(0)
            aesKey.fill(0)
            hmacKey.fill(0)
        }
    }

    private fun parseCentralDirectory(zipBytes: ByteArray): List<CentralEntry> {
        if (zipBytes.size < 22) {
            throw InvalidZipArchiveException("File is too small to be a ZIP archive")
        }
        val minEocdPos = maxOf(0, zipBytes.size - 22 - 65_535)
        var eocdPos = -1
        for (pos in (zipBytes.size - 22) downTo minEocdPos) {
            if (readIntLe(zipBytes, pos) == SIG_EOCD) {
                val commentLen = readUShortLe(zipBytes, pos + 20)
                if (pos + 22 + commentLen == zipBytes.size) {
                    eocdPos = pos
                    break
                }
            }
        }
        if (eocdPos < 0) {
            throw InvalidZipArchiveException("End of Central Directory record not found")
        }

        val entryCount = readUShortLe(zipBytes, eocdPos + 10)
        if (entryCount > MAX_ENTRIES) {
            throw IOException("Backup archive exceeds max entry count ($MAX_ENTRIES)")
        }
        val cdSize = readUIntLe(zipBytes, eocdPos + 12)
        val cdOffset = readUIntLe(zipBytes, eocdPos + 16)
        if (cdOffset < 0L || cdSize < 0L || cdOffset + cdSize > eocdPos.toLong()) {
            throw InvalidZipArchiveException("Invalid Central Directory bounds")
        }

        val entries = ArrayList<CentralEntry>(entryCount)
        var cursor = cdOffset.toInt()
        val cdEnd = (cdOffset + cdSize).toInt()
        for (i in 0 until entryCount) {
            if (cursor + 46 > cdEnd) {
                throw InvalidZipArchiveException("Truncated Central Directory header at index $i")
            }
            if (readIntLe(zipBytes, cursor) != SIG_CDH) {
                throw InvalidZipArchiveException("Invalid Central Directory signature at index $i")
            }
            val flags = readUShortLe(zipBytes, cursor + 8)
            val method = readUShortLe(zipBytes, cursor + 10)
            val compressedSize = readUIntLe(zipBytes, cursor + 20)
            val nameLen = readUShortLe(zipBytes, cursor + 28)
            val extraLen = readUShortLe(zipBytes, cursor + 30)
            val commentLen = readUShortLe(zipBytes, cursor + 32)
            val localHeaderOffset = readUIntLe(zipBytes, cursor + 42)

            val nextCursor = cursor + 46 + nameLen + extraLen + commentLen
            if (nextCursor > cdEnd) {
                throw InvalidZipArchiveException("Truncated Central Directory variable fields")
            }
            val name = String(zipBytes, cursor + 46, nameLen, Charsets.UTF_8)
            val extra = zipBytes.copyOfRange(cursor + 46 + nameLen, cursor + 46 + nameLen + extraLen)
            entries += CentralEntry(
                name = name,
                flags = flags,
                method = method,
                compressedSize = compressedSize,
                localHeaderOffset = localHeaderOffset,
                extra = extra
            )
            cursor = nextCursor
        }
        return entries
    }

    private fun parseAesExtraField(extra: ByteArray): AesExtra? {
        var pos = 0
        while (pos + 4 <= extra.size) {
            val headerId = readUShortLe(extra, pos)
            val dataSize = readUShortLe(extra, pos + 2)
            val dataStart = pos + 4
            if (dataStart + dataSize > extra.size) break
            if (headerId == EXTRA_ID_WINZIP_AES && dataSize >= 7) {
                val aeVersion = readUShortLe(extra, dataStart)
                val v0 = extra[dataStart + 2].toInt() and 0xFF
                val v1 = extra[dataStart + 3].toInt() and 0xFF
                val strength = extra[dataStart + 4].toInt() and 0xFF
                if (v0 == 'A'.code &&
                    v1 == 'E'.code &&
                    aeVersion == AE_VERSION_2 &&
                    strength == AES_STRENGTH_256
                ) {
                    val actualMethod = readUShortLe(extra, dataStart + 5)
                    return AesExtra(actualMethod = actualMethod)
                }
            }
            pos = dataStart + dataSize
        }
        return null
    }

    private fun buildAesExtraField(aeVersion: Int, strength: Int, actualMethod: Int): ByteArray {
        return ByteBuffer.allocate(11).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(EXTRA_ID_WINZIP_AES.toShort())
            putShort(7.toShort())
            putShort(aeVersion.toShort())
            put('A'.code.toByte())
            put('E'.code.toByte())
            put(strength.toByte())
            putShort(actualMethod.toShort())
        }.array()
    }

    private fun buildLocalFileHeader(
        flags: Int,
        method: Int,
        dosTime: Int,
        dosDate: Int,
        crc32: Long,
        compressedSize: Long,
        uncompressedSize: Long,
        nameBytes: ByteArray,
        extraBytes: ByteArray
    ): ByteArray {
        return ByteBuffer.allocate(30 + nameBytes.size + extraBytes.size)
            .order(ByteOrder.LITTLE_ENDIAN)
            .apply {
                putInt(SIG_LFH)
                putShort(VERSION_WINZIP_AES.toShort())
                putShort(flags.toShort())
                putShort(method.toShort())
                putShort(dosTime.toShort())
                putShort(dosDate.toShort())
                putInt(crc32.toInt())
                putInt(compressedSize.toInt())
                putInt(uncompressedSize.toInt())
                putShort(nameBytes.size.toShort())
                putShort(extraBytes.size.toShort())
                put(nameBytes)
                put(extraBytes)
            }.array()
    }

    private fun buildCentralDirectoryHeader(
        flags: Int,
        method: Int,
        dosTime: Int,
        dosDate: Int,
        crc32: Long,
        compressedSize: Long,
        uncompressedSize: Long,
        localHeaderOffset: Long,
        nameBytes: ByteArray,
        extraBytes: ByteArray
    ): ByteArray {
        return ByteBuffer.allocate(46 + nameBytes.size + extraBytes.size)
            .order(ByteOrder.LITTLE_ENDIAN)
            .apply {
                putInt(SIG_CDH)
                putShort(VERSION_WINZIP_AES.toShort())
                putShort(VERSION_WINZIP_AES.toShort())
                putShort(flags.toShort())
                putShort(method.toShort())
                putShort(dosTime.toShort())
                putShort(dosDate.toShort())
                putInt(crc32.toInt())
                putInt(compressedSize.toInt())
                putInt(uncompressedSize.toInt())
                putShort(nameBytes.size.toShort())
                putShort(extraBytes.size.toShort())
                putShort(0) // comment length
                putShort(0) // disk number
                putShort(0) // internal attrs
                putInt(0) // external attrs
                putInt(localHeaderOffset.toInt())
                put(nameBytes)
                put(extraBytes)
            }.array()
    }

    private fun buildEocd(
        entryCount: Int,
        centralDirSize: Long,
        centralDirOffset: Long
    ): ByteArray {
        return ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(SIG_EOCD)
            putShort(0)
            putShort(0)
            putShort(entryCount.toShort())
            putShort(entryCount.toShort())
            putInt(centralDirSize.toInt())
            putInt(centralDirOffset.toInt())
            putShort(0)
        }.array()
    }

    private fun rawDeflate(data: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        return try {
            deflater.setInput(data)
            deflater.finish()
            val out = ByteArrayOutputStream(data.size)
            val buf = ByteArray(8 * 1024)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
            }
            out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    private fun decompressByMethod(compressed: ByteArray, method: Int, maxBytes: Int): ByteArray {
        return when (method) {
            METHOD_STORE -> {
                if (compressed.size > maxBytes) {
                    throw IOException("Backup entry exceeds uncompressed size limit")
                }
                compressed
            }

            METHOD_DEFLATE -> rawInflate(compressed, maxBytes)
            else -> throw InvalidZipArchiveException("Unsupported ZIP compression method: $method")
        }
    }

    private fun rawInflate(compressed: ByteArray, maxBytes: Int): ByteArray {
        if (compressed.isEmpty()) return ByteArray(0)
        val inflater = Inflater(true)
        return try {
            inflater.setInput(compressed)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8 * 1024)
            var total = 0
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n > 0) {
                    total += n
                    if (total > maxBytes) {
                        throw IOException("Backup entry exceeds uncompressed size limit")
                    }
                    out.write(buf, 0, n)
                } else if (inflater.needsInput() || inflater.needsDictionary()) {
                    throw InvalidZipArchiveException("Truncated or unsupported deflate stream")
                }
            }
            out.toByteArray()
        } catch (e: java.util.zip.DataFormatException) {
            throw InvalidZipArchiveException("Corrupted compressed data: ${e.message}")
        } finally {
            inflater.end()
        }
    }

    /**
     * WinZip AES-CTR uses a 16-byte little-endian block counter starting at 1.
     */
    private fun winZipAesCtrTransform(aesKey: ByteArray, input: ByteArray): ByteArray {
        if (input.isEmpty()) return ByteArray(0)
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, "AES"))
        val output = ByteArray(input.size)
        val counterBlock = ByteArray(16)
        val keystream = ByteArray(16)
        var counter = 0L
        var offset = 0
        while (offset < input.size) {
            counter++
            counterBlock[0] = (counter and 0xFF).toByte()
            counterBlock[1] = ((counter ushr 8) and 0xFF).toByte()
            counterBlock[2] = ((counter ushr 16) and 0xFF).toByte()
            counterBlock[3] = ((counter ushr 24) and 0xFF).toByte()
            counterBlock[4] = ((counter ushr 32) and 0xFF).toByte()
            counterBlock[5] = ((counter ushr 40) and 0xFF).toByte()
            counterBlock[6] = ((counter ushr 48) and 0xFF).toByte()
            counterBlock[7] = ((counter ushr 56) and 0xFF).toByte()
            cipher.update(counterBlock, 0, 16, keystream, 0)
            val blockLen = minOf(16, input.size - offset)
            for (i in 0 until blockLen) {
                output[offset + i] = (input[offset + i].toInt() xor keystream[i].toInt()).toByte()
            }
            offset += blockLen
        }
        keystream.fill(0)
        return output
    }

    private fun computeTruncatedHmacSha1(hmacKey: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(hmacKey, "HmacSHA1"))
        val full = mac.doFinal(data)
        return full.copyOfRange(0, AUTH_CODE_LENGTH)
    }

    /**
     * Deterministic RFC 2898 PBKDF2-HMAC-SHA1 over raw UTF-8 password bytes so non-ASCII passwords
     * derive identically across all JDK/Android JCE providers.
     */
    private fun pbkdf2HmacSha1(
        passwordBytes: ByteArray,
        salt: ByteArray,
        iterations: Int,
        dkLen: Int
    ): ByteArray {
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(passwordBytes, "HmacSHA1"))
        val hashLen = mac.macLength
        val blocks = (dkLen + hashLen - 1) / hashLen
        val out = ByteArray(blocks * hashLen)
        val saltPlusIndex = ByteArray(salt.size + 4)
        System.arraycopy(salt, 0, saltPlusIndex, 0, salt.size)

        for (block in 1..blocks) {
            saltPlusIndex[salt.size] = ((block ushr 24) and 0xFF).toByte()
            saltPlusIndex[salt.size + 1] = ((block ushr 16) and 0xFF).toByte()
            saltPlusIndex[salt.size + 2] = ((block ushr 8) and 0xFF).toByte()
            saltPlusIndex[salt.size + 3] = (block and 0xFF).toByte()

            var u = mac.doFinal(saltPlusIndex)
            val t = u.copyOf()
            for (i in 1 until iterations) {
                u = mac.doFinal(u)
                for (j in t.indices) {
                    t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
                }
            }
            System.arraycopy(t, 0, out, (block - 1) * hashLen, hashLen)
        }
        return out.copyOfRange(0, dkLen)
    }

    private fun encodeUtf8(chars: CharArray): ByteArray {
        val charBuf = java.nio.CharBuffer.wrap(chars)
        val byteBuf = Charsets.UTF_8.encode(charBuf)
        val bytes = ByteArray(byteBuf.remaining())
        byteBuf.get(bytes)
        if (byteBuf.hasArray()) {
            byteBuf.array().fill(0)
        }
        return bytes
    }

    private fun toDosDateTime(timestampMs: Long): Pair<Int, Int> {
        val cal = Calendar.getInstance().apply { timeInMillis = timestampMs }
        val year = (cal.get(Calendar.YEAR) - 1980).coerceAtLeast(0)
        val month = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        val second = cal.get(Calendar.SECOND) / 2
        val dosTime = (hour shl 11) or (minute shl 5) or second
        val dosDate = (year shl 9) or (month shl 5) or day
        return dosTime to dosDate
    }

    private fun readUShortLe(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8)

    private fun readIntLe(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            ((data[offset + 2].toInt() and 0xFF) shl 16) or
            ((data[offset + 3].toInt() and 0xFF) shl 24)

    private fun readUIntLe(data: ByteArray, offset: Int): Long =
        readIntLe(data, offset).toLong() and 0xFFFFFFFFL
}
