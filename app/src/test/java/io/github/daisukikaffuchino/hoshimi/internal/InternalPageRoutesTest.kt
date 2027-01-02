package io.github.daisukikaffuchino.hoshimi.internal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InternalPageRoutesTest {

    @Test
    fun resolvesVirtualAliasesToAssetLoaderUrls() {
        assertEquals(
            InternalPageRoutes.HOME_ASSET_URL,
            InternalPageRoutes.resolveVirtualToAssetUrl("hoshimi://home")
        )
        assertEquals(
            InternalPageRoutes.HOME_ASSET_URL,
            InternalPageRoutes.resolveVirtualToAssetUrl("about:home")
        )
        assertEquals(
            "https://example.com",
            InternalPageRoutes.resolveVirtualToAssetUrl("https://example.com")
        )
    }

    @Test
    fun mapsInternalUrlsToFriendlyAddressBarDisplayStrings() {
        assertEquals("", InternalPageRoutes.toDisplayUrl(InternalPageRoutes.HOME_ASSET_URL))

        val errUrl = InternalPageRoutes.buildErrorPageUrl(
            failedUrl = "https://offline.example.com/path?a=1&b=2",
            errorCode = -2,
            description = "net::ERR_NAME_NOT_RESOLVED"
        )
        assertTrue(InternalPageRoutes.isInternalUrl(errUrl))
        assertEquals(
            "https://offline.example.com/path?a=1&b=2",
            InternalPageRoutes.toDisplayUrl(errUrl)
        )
        assertEquals(
            InternalPageRoutes.VIRTUAL_ERROR,
            InternalPageRoutes.toDisplayUrl(InternalPageRoutes.ERROR_ASSET_URL)
        )
        val otherAsset = "https://appassets.androidplatform.net/hoshimi/home_icon.svg"
        assertEquals(otherAsset, InternalPageRoutes.toDisplayUrl(otherAsset))
        assertEquals("https://kotlinlang.org", InternalPageRoutes.toDisplayUrl("https://kotlinlang.org"))
    }

    @Test
    fun rejectsSpoofedInternalOrigin() {
        assertTrue(InternalPageRoutes.isInternalUrl("https://appassets.androidplatform.net/hoshimi/home.html"))
        assertFalse(InternalPageRoutes.isInternalUrl("https://appassets.androidplatform.net.evil.com/hoshimi/home.html"))
        assertFalse(InternalPageRoutes.isInternalUrl("http://appassets.androidplatform.net/hoshimi/home.html"))
        assertFalse(InternalPageRoutes.isInternalUrl("https://appassets.androidplatform.net/other/page.html"))
    }
}
