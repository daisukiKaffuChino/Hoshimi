package io.github.daisukikaffuchino.hoshimi.cache

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FaviconDiskStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun normalizesHostsAndCachesBytesDeterministically() {
        assertEquals("example.com", FaviconDiskStore.normalizeHost("https://EXAMPLE.COM:443/path?a=1#h"))
        assertEquals("sub.kotlinlang.org", FaviconDiskStore.normalizeHost("http://sub.kotlinlang.org/docs"))
        assertNull(FaviconDiskStore.normalizeHost("   "))

        val store = FaviconDiskStore(tempFolder.newFolder("favicons"), maxDiskBytes = 1024L)
        val icon = byteArrayOf(1, 2, 3, 4, 5)
        assertNotNull(store.writeBytes("https://Example.com/page", icon, timestampMs = 1_000L))
        assertArrayEquals(icon, store.readBytes("http://example.com/other"))
        assertEquals(1, store.entryCount())
    }

    @Test
    fun evictsOldestFaviconsWhenDiskCapExceeded() {
        val store = FaviconDiskStore(tempFolder.newFolder("favicons_lru"), maxDiskBytes = 250L)
        val b1 = ByteArray(100) { 0x11 }
        val b2 = ByteArray(100) { 0x22 }
        val b3 = ByteArray(100) { 0x33 }

        store.writeBytes("a.example.com", b1, timestampMs = 1_000L)
        store.writeBytes("b.example.com", b2, timestampMs = 2_000L)
        // Adding b3 brings total to 300 > 250, so oldest (a.example.com) must be evicted.
        store.writeBytes("c.example.com", b3, timestampMs = 3_000L)

        assertTrue(store.totalDiskBytes() <= 250L)
        assertNull(store.readBytes("a.example.com"))
        assertArrayEquals(b2, store.readBytes("b.example.com"))
        assertArrayEquals(b3, store.readBytes("c.example.com"))
    }
}
