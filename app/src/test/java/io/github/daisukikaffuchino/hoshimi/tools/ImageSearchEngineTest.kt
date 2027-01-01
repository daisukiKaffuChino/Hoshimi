package io.github.daisukikaffuchino.hoshimi.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageSearchEngineTest {

    @Test
    fun includesAllElevenEnginesAndEncodesUrls() {
        assertEquals(11, ImageSearchEngine.entries.size)
        val imageUrl = "https://example.com/path/img.png?a=1&b=2"
        val encoded = "https%3A%2F%2Fexample.com%2Fpath%2Fimg.png%3Fa%3D1%26b%3D2"

        ImageSearchEngine.entries.forEach { engine ->
            val built = engine.buildSearchUrl(imageUrl)
            assertTrue("${engine.name} should start with https://", built.startsWith("https://"))
            assertTrue("${engine.name} should encode image URL", built.contains(encoded))
        }

        assertTrue(ImageSearchEngine.BING.buildSearchUrl(imageUrl).contains("bing.com/images/search"))
        assertTrue(ImageSearchEngine.SO_360.buildSearchUrl(imageUrl).contains("st.so.com"))
        assertTrue(ImageSearchEngine.ASCII2D.buildSearchUrl(imageUrl).contains("ascii2d.net"))
        assertTrue(ImageSearchEngine.WHATANIME.buildSearchUrl(imageUrl).contains("trace.moe"))
    }
}
