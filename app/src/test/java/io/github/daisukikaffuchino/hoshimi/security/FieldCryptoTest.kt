package io.github.daisukikaffuchino.hoshimi.security

import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class FieldCryptoTest {

    private class InMemoryAesKeyProvider : SecretKeyProvider {
        private val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        override fun getOrCreateKey(): SecretKey = key
    }

    @Test
    fun encryptDecryptRoundTripSupportsUnicodeAndEmptyStrings() {
        val crypto = FieldCrypto(InMemoryAesKeyProvider())
        val samples = listOf(
            "",
            "s3cr3t-p@ssword!",
            "sk-proj-1234567890abcdef-very-long-api-token-value",
            "密码测试 🔐 日本語テスト"
        )

        samples.forEach { plain ->
            val enc = crypto.encrypt(plain)
            val decoded = Base64.getDecoder().decode(enc)
            assertTrue(decoded.size >= FieldCrypto.IV_LENGTH_BYTES + FieldCrypto.TAG_LENGTH_BYTES)
            assertEquals(plain, crypto.decrypt(enc))
        }
    }

    @Test
    fun encryptingSamePlaintextProducesDistinctRandomizedIvsAndCiphertexts() {
        val crypto = FieldCrypto(InMemoryAesKeyProvider())
        val first = crypto.encrypt("same-secret")
        val second = crypto.encrypt("same-secret")

        assertNotEquals(first, second)
        val firstIv = Base64.getDecoder().decode(first).copyOfRange(0, FieldCrypto.IV_LENGTH_BYTES)
        val secondIv = Base64.getDecoder().decode(second).copyOfRange(0, FieldCrypto.IV_LENGTH_BYTES)
        assertTrue(!firstIv.contentEquals(secondIv))
        assertEquals("same-secret", crypto.decrypt(first))
        assertEquals("same-secret", crypto.decrypt(second))
    }

    @Test
    fun tamperedCiphertextFailsGcmAuthentication() {
        val crypto = FieldCrypto(InMemoryAesKeyProvider())
        val raw = Base64.getDecoder().decode(crypto.encrypt("sensitive-token"))
        raw[raw.lastIndex] = (raw[raw.lastIndex].toInt() xor 0x01).toByte()
        val tampered = Base64.getEncoder().encodeToString(raw)

        try {
            crypto.decrypt(tampered)
            fail("Expected AEADBadTagException on tampered ciphertext")
        } catch (_: AEADBadTagException) {
            // Expected
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun truncatedPayloadIsRejected() {
        val crypto = FieldCrypto(InMemoryAesKeyProvider())
        val tooShort = Base64.getEncoder().encodeToString(ByteArray(10))
        crypto.decrypt(tooShort)
    }
}
