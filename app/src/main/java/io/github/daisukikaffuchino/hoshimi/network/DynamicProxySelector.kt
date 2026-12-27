package io.github.daisukikaffuchino.hoshimi.network

import java.io.IOException
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Thread-safe dynamic [ProxySelector] attached to the singleton OkHttpClient.
 * Kept strictly synchronized with AndroidX `ProxyController` so WebView, downloads,
 * search suggestions, adblock subscriptions, and GM_xmlhttpRequest share one proxy setting.
 */
@Singleton
class DynamicProxySelector @Inject constructor() : ProxySelector() {

    private val currentConfig = AtomicReference(ProxyConfig())

    fun update(config: ProxyConfig) {
        currentConfig.set(config)
    }

    fun current(): ProxyConfig = currentConfig.get()

    override fun select(uri: URI?): List<Proxy> {
        val config = currentConfig.get()
        if (!config.isEnabled) return listOf(Proxy.NO_PROXY)
        if (config.shouldBypassHost(uri?.host)) return listOf(Proxy.NO_PROXY)
        return listOf(config.toJavaNetProxy())
    }

    override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
        // No-op: connection failures surface directly to the OkHttp call site.
    }
}
