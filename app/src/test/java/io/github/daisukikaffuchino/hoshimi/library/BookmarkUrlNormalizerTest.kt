package io.github.daisukikaffuchino.hoshimi.library

import io.github.daisukikaffuchino.hoshimi.data.db.entity.BookmarkItemEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookmarkUrlNormalizerTest {

    @Test
    fun treatsEquivalentHttpAndHttpsUrlsAsSame() {
        val base = "https://coolapk.com"
        assertTrue(BookmarkUrlNormalizer.areEquivalent(base, "https://coolapk.com/"))
        assertTrue(BookmarkUrlNormalizer.areEquivalent(base, "HTTP://COOLAPK.COM/"))
        assertTrue(BookmarkUrlNormalizer.areEquivalent(base, "https://coolapk.com:443/"))
        assertTrue(BookmarkUrlNormalizer.areEquivalent(base, "http://coolapk.com:80/"))
        assertTrue(BookmarkUrlNormalizer.areEquivalent(base, "https://coolapk.com."))
        assertTrue(BookmarkUrlNormalizer.areEquivalent(base, "  https://coolapk.com/  "))
    }

    @Test
    fun normalizesPathsDotSegmentsAndDoubleSlashes() {
        assertTrue(
            BookmarkUrlNormalizer.areEquivalent(
                "https://example.com/docs/guide",
                "https://example.com/docs/foo/../guide/"
            )
        )
        assertTrue(
            BookmarkUrlNormalizer.areEquivalent(
                "https://example.com/docs/guide",
                "https://example.com//docs///guide"
            )
        )
    }

    @Test
    fun sortsQueryParamsAndStripsTrackingParams() {
        assertTrue(
            BookmarkUrlNormalizer.areEquivalent(
                "https://example.com/search?a=1&b=2",
                "https://example.com/search?b=2&utm_source=test&fbclid=xyz&a=1"
            )
        )
        assertFalse(
            BookmarkUrlNormalizer.areEquivalent(
                "https://example.com/search?a=1",
                "https://example.com/search?a=2"
            )
        )
    }

    @Test
    fun stripsPlainAnchorsButPreservesSpaHashRoutes() {
        assertTrue(
            BookmarkUrlNormalizer.areEquivalent(
                "https://example.com/article",
                "https://example.com/article#section-2"
            )
        )
        assertTrue(
            BookmarkUrlNormalizer.areEquivalent(
                "https://example.com/article",
                "https://example.com/article#"
            )
        )
        assertFalse(
            BookmarkUrlNormalizer.areEquivalent(
                "https://example.com/#/home",
                "https://example.com/#/settings"
            )
        )
        assertTrue(
            BookmarkUrlNormalizer.areEquivalent(
                "https://example.com/#/home",
                "https://example.com/#/home/"
            )
        )
    }

    @Test
    fun keepsNonDefaultPortsDistinct() {
        assertFalse(
            BookmarkUrlNormalizer.areEquivalent(
                "http://example.com:8080/app",
                "https://example.com/app"
            )
        )
        assertFalse(
            BookmarkUrlNormalizer.areEquivalent(
                "http://example.com:8080/app",
                "http://example.com:9090/app"
            )
        )
    }

    @Test
    fun normalizesIdnHostsAndNonHttpSchemes() {
        assertTrue(
            BookmarkUrlNormalizer.areEquivalent(
                "https://bücher.example/path",
                "https://xn--bcher-kva.example/path/"
            )
        )
        assertEquals(
            "hoshimi://home",
            BookmarkUrlNormalizer.canonicalKey("HOSHIMI://home/#")
        )
    }

    @Test
    fun findExistingHonorsExcludeId() {
        val items = listOf(
            BookmarkItemEntity(id = "bm-1", url = "https://coolapk.com", title = "CoolApk"),
            BookmarkItemEntity(id = "bm-2", url = "https://example.com/a", title = "Example")
        )
        val found = BookmarkUrlNormalizer.findExisting(
            items,
            "https://COOLAPK.COM:443/?utm_source=x#top"
        )
        assertNotNull(found)
        assertEquals("bm-1", found?.id)
        assertNull(
            BookmarkUrlNormalizer.findExisting(
                items,
                "https://coolapk.com/",
                excludeId = "bm-1"
            )
        )
    }
}
