package io.github.daisukikaffuchino.hoshimi.network

import android.annotation.SuppressLint
import androidx.webkit.ProxyConfig as WebKitProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import java.util.concurrent.Executor
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Synchronizes custom HTTP/HTTPS/SOCKS proxy settings between `androidx.webkit.ProxyController`
 * and the application's global OkHttp [DynamicProxySelector].
 */
@Singleton
class ProxyManager @Inject constructor(
    private val okHttpProxySelector: DynamicProxySelector
) {
    val isWebViewProxyOverrideSupported: Boolean
        get() = WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)

    @SuppressLint("RequiresFeature")
    fun apply(config: ProxyConfig, onApplied: (() -> Unit)? = null) {
        // Always update OkHttp immediately so background requests pick up the change synchronously.
        okHttpProxySelector.update(config)

        if (!isWebViewProxyOverrideSupported) {
            onApplied?.invoke()
            return
        }

        val controller = ProxyController.getInstance()
        val directExecutor = Executor { runnable -> runnable.run() }

        runCatching {
            val proxyUrl = config.toWebViewProxyUrl()
            if (proxyUrl == null) {
                controller.clearProxyOverride(directExecutor) {
                    onApplied?.invoke()
                }
            } else {
                val builder = WebKitProxyConfig.Builder().addProxyRule(proxyUrl)
                config.bypassRules.forEach { rule ->
                    if (rule.isNotBlank()) builder.addBypassRule(rule.trim())
                }
                controller.setProxyOverride(builder.build(), directExecutor) {
                    onApplied?.invoke()
                }
            }
        }.onFailure {
            onApplied?.invoke()
        }
    }
}
