package io.github.daisukikaffuchino.hoshimi.m4

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import io.github.daisukikaffuchino.hoshimi.pass.PasswordVaultRepository
import io.github.daisukikaffuchino.hoshimi.read.ReadAloudTextSplitter
import io.github.daisukikaffuchino.hoshimi.scanner.QrFrameAnalyzer
import io.github.daisukikaffuchino.hoshimi.tools.ImageSearchEngine
import io.github.daisukikaffuchino.hoshimi.tools.PageToolsController
import io.github.daisukikaffuchino.hoshimi.tools.WebPageTranslator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Milestone4FeaturesTest {

    @Test
    fun readAloudSplitterBreaksLongTextIntoBoundedPunctuationSegments() {
        val article = buildString {
            repeat(12) { i ->
                append("这是第${i + 1}段测试文本，用于验证朗读切分器能够在自然标点处断句。")
                append("Sentence number ${i + 1} ensures bounded chunk size! ")
            }
        }
        val chunks = ReadAloudTextSplitter.split(article, maxChunkChars = 220)
        assertTrue("Expected multiple chunks, got ${chunks.size}", chunks.size >= 3)
        chunks.forEach { chunk ->
            assertTrue("Chunk exceeded max length: ${chunk.length}", chunk.length <= 220)
            assertTrue(chunk.isNotBlank())
        }
    }

    @Test
    fun allSevenImageSearchEnginesBuildEncodedUrls() {
        assertEquals(7, ImageSearchEngine.entries.size)
        val imgUrl = "https://cdn.example.com/pic.jpg?size=large&a=1"
        ImageSearchEngine.entries.forEach { engine ->
            val target = engine.buildSearchUrl(imgUrl)
            assertTrue(target.startsWith("https://"))
            assertTrue(target.contains("https%3A%2F%2Fcdn.example.com%2Fpic.jpg"))
        }
    }

    @Test
    fun googleTranslateResponseParserConcatenatesSegments() {
        val raw = """[[["你好世界","Hello world",null,null,10],["，欢迎使用星见浏览器。"," Welcome to Hoshimi.",null,null,10]],null,"en"]"""
        assertEquals("你好世界，欢迎使用星见浏览器。", PageToolsController.parseGoogleTranslateResponse(raw))
    }

    @Test
    fun edgeTranslateResponseParserAndLanguageLookupWork() {
        val raw = """
            [
              {"detectedLanguage":{"language":"en","score":1.0},"translations":[{"text":"你好，\"世界\"\n欢迎","to":"zh-Hans"}]},
              {"detectedLanguage":{"language":"en","score":1.0},"translations":[{"text":"打开设置","to":"zh-Hans"}]}
            ]
        """.trimIndent()
        val parsed = WebPageTranslator.parseEdgeTranslateResponse(raw)
        assertEquals(listOf("你好，\"世界\"\n欢迎", "打开设置"), parsed)
        assertTrue(WebPageTranslator.parseEdgeTranslateResponse("invalid").isEmpty())
        assertTrue(WebPageTranslator.parseEdgeTranslateResponse("{}").isEmpty())

        val zh = WebPageTranslator.findLanguage("zh-CN")
        assertEquals("zh-Hans", zh.edgeCode)
        assertEquals("zh-CN", zh.googleCode)
    }

    @Test
    fun caiyunTranslateResponseParserAndLangMappingWork() {
        val raw = """{"target":["你好，\"彩云\"\n世界","打开设置"],"rc":0,"confidence":0.9}"""
        assertEquals(listOf("你好，\"彩云\"\n世界", "打开设置"), WebPageTranslator.parseCaiyunTranslateResponse(raw))
        assertTrue(WebPageTranslator.parseCaiyunTranslateResponse("""{"message":"Invalid token"}""").isEmpty())
        assertTrue(WebPageTranslator.parseCaiyunTranslateResponse("invalid").isEmpty())
        assertEquals("auto2zh", WebPageTranslator.caiyunTransType("zh-CN"))
        assertEquals("auto2zh", WebPageTranslator.caiyunTransType("zh-TW"))
        assertEquals("auto2en", WebPageTranslator.caiyunTransType("en"))
        assertEquals("auto2ja", WebPageTranslator.caiyunTransType("ja"))
        assertEquals(null, WebPageTranslator.caiyunTransType("fr"))
    }

    @Test
    fun passwordAutofillScriptSafelyQuotesCredentials() {
        val js = PasswordVaultRepository.buildAutofillScript("alice@example.com", "p@ss\"word\\123")
        assertTrue(js.contains("\"alice@example.com\""))
        assertTrue(js.contains("\"p@ss\\\"word\\\\123\""))
        assertTrue(js.contains("input[type=\"password\"]"))
    }

    @Test
    fun pureJavaZxingQrAnalyzerDecodesBothRgbAndCamera2YPlaneFrames() {
        val expectedUrl = "https://hoshimi.example.com/scan?ok=1"
        val size = 240
        val matrix = QRCodeWriter().encode(expectedUrl, BarcodeFormat.QR_CODE, size, size)

        // 1. RGB gallery image decoding path
        val rgbPixels = IntArray(size * size)
        // 2. Camera2 YUV_420_888 Y-plane luminance decoding path (embedded in 320x320 frame)
        val frameW = 320
        val frameH = 320
        val yPlane = ByteArray(frameW * frameH) { 0xFF.toByte() }
        val offsetX = (frameW - size) / 2
        val offsetY = (frameH - size) / 2

        for (y in 0 until size) {
            for (x in 0 until size) {
                val dark = matrix[x, y]
                rgbPixels[y * size + x] = if (dark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
                yPlane[(offsetY + y) * frameW + (offsetX + x)] = if (dark) 0x00 else 0xFF.toByte()
            }
        }

        val analyzer = QrFrameAnalyzer()
        assertEquals(expectedUrl, analyzer.decodeRgbPixels(rgbPixels, size, size))
        assertEquals(expectedUrl, analyzer.decodeYPlane(yPlane, frameW, frameH, sensorOrientation = 90))
    }
}
