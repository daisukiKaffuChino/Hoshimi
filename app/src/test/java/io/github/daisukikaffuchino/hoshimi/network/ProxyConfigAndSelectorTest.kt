package io.github.daisukikaffuchino.hoshimi.network

import java.net.Proxy
import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProxyConfigAndSelectorTest {

    @Test
    fun parsesHttpHttpsSocksAndDirectProxySpecs() {
        val http = ProxyConfig.parse("http://127.0.0.1:7890")
        assertTrue(http.isEnabled)
        assertEquals(ProxyScheme.HTTP, http.scheme)
        assertEquals("http://127.0.0.1:7890", http.toWebViewProxyUrl())
        assertEquals(Proxy.Type.HTTP, http.toJavaNetProxy().type())

        val socks = ProxyConfig.parse("socks5://10.0.0.2:1080")
        assertTrue(socks.isEnabled)
        assertEquals(ProxyScheme.SOCKS, socks.scheme)
        assertEquals("socks5://10.0.0.2:1080", socks.toWebViewProxyUrl())
        assertEquals(Proxy.Type.SOCKS, socks.toJavaNetProxy().type())

        val bareHostPort = ProxyConfig.parse("192.168.1.5:8080")
        assertTrue(bareHostPort.isEnabled)
        assertEquals(ProxyScheme.HTTP, bareHostPort.scheme)

        val direct = ProxyConfig.parse("")
        assertFalse(direct.isEnabled)
        assertNull(direct.toWebViewProxyUrl())
        assertEquals(Proxy.NO_PROXY, direct.toJavaNetProxy())

        val invalid = ProxyConfig.parse("http://badhost:99999")
        assertFalse(invalid.isEnabled)
    }

    @Test
    fun dynamicProxySelectorRoutesExternalAndBypassesInternalAndLocalhost() {
        val selector = DynamicProxySelector()
        assertEquals(listOf(Proxy.NO_PROXY), selector.select(URI.create("https://example.com")))

        selector.update(ProxyConfig.parse("socks5://127.0.0.1:1080"))
        assertEquals(Proxy.Type.SOCKS, selector.select(URI.create("https://example.com")).single().type())
        assertEquals(
            listOf(Proxy.NO_PROXY),
            selector.select(URI.create("https://appassets.androidplatform.net/hoshimi/home.html"))
        )
        assertEquals(
            listOf(Proxy.NO_PROXY),
            selector.select(URI.create("http://localhost:8080/health"))
        )

        selector.update(ProxyConfig())
        assertEquals(listOf(Proxy.NO_PROXY), selector.select(URI.create("https://example.com")))
    }
}
