package io.github.daisukikaffuchino.hoshimi.dev

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

class DebugLabServerTest {

    @After
    fun tearDown() {
        DebugLabServer.stop()
    }

    @Test
    fun servesHeadersBasicAuthRedirectUserscriptAndRangeDownloads() {
        val baseUrl = DebugLabServer.ensureStarted(null)
        assertNotNull(baseUrl)
        assertTrue(DebugLabServer.isRunning())
        assertTrue(baseUrl!!.startsWith("http://127.0.0.1:"))

        // /api/headers echoes custom User-Agent and DNT
        val headersConn = (URL("${baseUrl}api/headers").openConnection() as HttpURLConnection).apply {
            setRequestProperty("User-Agent", "HoshimiUnitTest/1.0")
            setRequestProperty("DNT", "1")
        }
        assertEquals(200, headersConn.responseCode)
        val headersBody = headersConn.inputStream.bufferedReader().readText()
        assertTrue(headersBody.contains("HoshimiUnitTest/1.0"))
        assertTrue(headersBody.contains("\"dnt\": \"1\""))
        headersConn.disconnect()

        // /auth returns 401 without creds and 200 with test:1234
        val authFail = URL("${baseUrl}auth").openConnection() as HttpURLConnection
        assertEquals(401, authFail.responseCode)
        assertTrue(authFail.getHeaderField("WWW-Authenticate")?.contains("Basic") == true)
        authFail.disconnect()

        val basic = Base64.getEncoder().encodeToString("test:1234".toByteArray(Charsets.UTF_8))
        val authOk = (URL("${baseUrl}auth").openConnection() as HttpURLConnection).apply {
            setRequestProperty("Authorization", "Basic $basic")
        }
        assertEquals(200, authOk.responseCode)
        authOk.disconnect()

        // /redirect returns 302 to example.com
        val redirectConn = (URL("${baseUrl}redirect").openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
        }
        assertEquals(302, redirectConn.responseCode)
        assertEquals("https://example.com/", redirectConn.getHeaderField("Location"))
        redirectConn.disconnect()

        // /download/range.bin returns 206 Partial Content
        val rangeConn = (URL("${baseUrl}download/range.bin").openConnection() as HttpURLConnection).apply {
            setRequestProperty("Range", "bytes=0-1023")
        }
        assertEquals(206, rangeConn.responseCode)
        assertEquals("bytes 0-1023/2097152", rangeConn.getHeaderField("Content-Range"))
        assertEquals(1024, rangeConn.inputStream.readBytes().size)
        rangeConn.disconnect()

        // /download/no-range.bin ignores Range and returns 200 OK
        val noRangeConn = (URL("${baseUrl}download/no-range.bin").openConnection() as HttpURLConnection).apply {
            setRequestProperty("Range", "bytes=0-1023")
        }
        assertEquals(200, noRangeConn.responseCode)
        assertEquals(524288, noRangeConn.inputStream.readBytes().size)
        noRangeConn.disconnect()

        // /download/demo.user.js contains valid metadata header
        val scriptBody = URL("${baseUrl}download/demo.user.js").readText()
        assertTrue(scriptBody.contains("// ==UserScript=="))
        assertTrue(scriptBody.contains("@name"))

        DebugLabServer.stop()
        assertFalse(DebugLabServer.isRunning())
    }
}
