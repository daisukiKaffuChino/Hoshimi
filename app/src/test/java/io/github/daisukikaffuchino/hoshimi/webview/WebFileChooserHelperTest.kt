package io.github.daisukikaffuchino.hoshimi.webview

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class WebFileChooserHelperTest {

    @Test
    fun resolveMimeTypes_handlesEmptyAndBlankAsWildcard() {
        assertArrayEquals(arrayOf("*/*"), WebFileChooserHelper.resolveMimeTypes(null))
        assertArrayEquals(arrayOf("*/*"), WebFileChooserHelper.resolveMimeTypes(emptyArray()))
        assertArrayEquals(arrayOf("*/*"), WebFileChooserHelper.resolveMimeTypes(arrayOf("", "  ")))
    }

    @Test
    fun resolveMimeTypes_normalizesMimeListsAndExtensions() {
        assertArrayEquals(
            arrayOf("image/png", "image/jpeg", "application/pdf"),
            WebFileChooserHelper.resolveMimeTypes(arrayOf("image/png, .jpg", ".PDF", "image/png"))
        )
        assertArrayEquals(
            arrayOf("image/*"),
            WebFileChooserHelper.resolveMimeTypes(arrayOf("image/*"))
        )
    }

    @Test
    fun resolveMimeTypes_fallsBackToWildcardForUnknownExtensionOrStar() {
        assertArrayEquals(
            arrayOf("*/*"),
            WebFileChooserHelper.resolveMimeTypes(arrayOf(".png", ".unknownext1234"))
        )
        assertArrayEquals(
            arrayOf("*/*"),
            WebFileChooserHelper.resolveMimeTypes(arrayOf("image/png", "*/*"))
        )
    }
}
