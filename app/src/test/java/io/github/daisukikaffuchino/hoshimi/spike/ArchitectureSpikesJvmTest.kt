package io.github.daisukikaffuchino.hoshimi.spike

import java.io.RandomAccessFile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Pure-JVM verification of the 4 Milestone 0 Architecture Spikes (zero external runtime downloads).
 * Full WebView / MediaStore / BiometricPrompt / WindowInsets device checks live in `androidTest`.
 */
class ArchitectureSpikesJvmTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun spike1ResolvesMultiProfileAndLegacyFallbackStrategy() {
        val supportedBackend = object : MultiProfileBackend {
            override fun isMultiProfileSupported(): Boolean = true
            override fun getOrCreateProfile(name: String): String = name
            override fun bindProfile(webView: android.webkit.WebView, profileName: String): String = profileName
            override fun verifyCookieStoreIsolated(defaultProfileName: String, incognitoProfileName: String): Boolean = true
            override fun deleteProfile(name: String): Boolean = true
        }
        assertEquals(
            IncognitoModeStrategy.MULTI_PROFILE,
            MultiProfileSpike(supportedBackend).resolveStrategy()
        )

        val unsupportedBackend = object : MultiProfileBackend {
            override fun isMultiProfileSupported(): Boolean = false
            override fun getOrCreateProfile(name: String): String = error("unused")
            override fun bindProfile(webView: android.webkit.WebView, profileName: String): String = error("unused")
            override fun verifyCookieStoreIsolated(defaultProfileName: String, incognitoProfileName: String): Boolean = false
            override fun deleteProfile(name: String): Boolean = false
        }
        val fallbackSpike = MultiProfileSpike(unsupportedBackend)
        assertEquals(IncognitoModeStrategy.FALLBACK_NO_PERSISTENCE, fallbackSpike.resolveStrategy())
        val fallbackResult = fallbackSpike.run { error("WebView should not be created in fallback probe") }
        assertTrue(fallbackResult.passed)
        assertTrue(fallbackResult.degraded)
    }

    @Test
    fun spike2BuildsClosureIsolatedDocumentStartProbeScript() {
        val spike = DocumentStartScriptSpike(
            object : DocumentStartScriptBackend {
                override fun isDocumentStartScriptSupported(): Boolean = true
                override fun addScript(
                    webView: android.webkit.WebView,
                    script: String,
                    allowedOriginRules: Set<String>
                ): AutoCloseable = AutoCloseable {}
            }
        )
        val script = spike.buildProbeScript("tok-128bit-\"quoted\"")
        assertTrue(script.contains("Symbol.for('hoshimi.spike.docStart')"))
        assertTrue(script.contains("document.readyState"))
        assertTrue(script.contains("window.top === window.self"))
        assertTrue(script.contains("\"tok-128bit-\\\"quoted\\\"\""))
        assertFalse("Callback/state must not attach plain named global", script.contains("window.hoshimiCallback"))
    }

    @Test
    fun spike3RandomAccessChunkWriterWritesOutOfOrderAndFlushesCleanly() {
        val target = tempFolder.newFile("chunked_random_write.bin")
        val chunk0 = ByteArray(4096) { (it % 251).toByte() }
        val chunk1 = ByteArray(4096) { ((it * 7 + 3) % 251).toByte() }
        val chunk2 = ByteArray(4096) { ((it * 13 + 11) % 251).toByte() }

        RandomAccessFile(target, "rw").use { raf ->
            raf.channel.use { channel ->
                // Intentionally write out of order: chunk 2 -> chunk 0 -> chunk 1.
                RandomAccessChunkWriter.writeChunkAndFlush(channel, 8192L, chunk2)
                RandomAccessChunkWriter.writeChunkAndFlush(channel, 0L, chunk0)
                RandomAccessChunkWriter.writeChunkAndFlush(channel, 4096L, chunk1)
            }
        }

        val expected = chunk0 + chunk1 + chunk2
        assertArrayEquals(expected, target.readBytes())
    }

    @Test
    fun spike4ForbiddenHeavyDependenciesRemainAbsentFromClasspath() {
        val forbiddenClasses = listOf(
            "androidx.preference.PreferenceFragmentCompat",
            "androidx.camera.core.CameraX",
            "androidx.security.crypto.EncryptedSharedPreferences",
            "net.zetetic.database.sqlcipher.SQLiteDatabase"
        )
        forbiddenClasses.forEach { className ->
            val present = try {
                Class.forName(className)
                true
            } catch (_: ClassNotFoundException) {
                false
            }
            assertFalse("Forbidden class found on classpath: $className", present)
        }
    }
}
