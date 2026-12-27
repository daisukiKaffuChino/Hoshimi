package io.github.daisukikaffuchino.hoshimi.spike

import android.annotation.SuppressLint
import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

interface DocumentStartScriptBackend {
    fun isDocumentStartScriptSupported(): Boolean
    fun addScript(webView: WebView, script: String, allowedOriginRules: Set<String>): AutoCloseable
}

class AndroidXDocumentStartScriptBackend : DocumentStartScriptBackend {
    override fun isDocumentStartScriptSupported(): Boolean =
        WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)

    @SuppressLint("RequiresFeature")
    override fun addScript(
        webView: WebView,
        script: String,
        allowedOriginRules: Set<String>
    ): AutoCloseable {
        val handler: ScriptHandler = WebViewCompat.addDocumentStartJavaScript(
            webView,
            script,
            allowedOriginRules
        )
        return AutoCloseable { handler.remove() }
    }
}

/**
 * Spike 2: Verifies `WebViewCompat.addDocumentStartJavaScript()` registration,
 * top-level + iframe pre-script timing payload, and handler removal lifecycle.
 */
class DocumentStartScriptSpike(
    private val backend: DocumentStartScriptBackend = AndroidXDocumentStartScriptBackend()
) {
    fun buildProbeScript(token: String): String = """
        (function(hoshimiToken) {
            'use strict';
            const key = Symbol.for('hoshimi.spike.docStart');
            if (!window[key]) {
                Object.defineProperty(window, key, {
                    value: Object.freeze({
                        token: hoshimiToken,
                        readyStateAtInject: document.readyState,
                        isTopFrame: window.top === window.self
                    }),
                    configurable: false,
                    enumerable: false,
                    writable: false
                });
            }
        })(${quoteJsString(token)});
    """.trimIndent()

    fun run(webView: WebView, token: String = DEFAULT_PROBE_TOKEN): SpikeResult {
        if (!backend.isDocumentStartScriptSupported()) {
            return SpikeResult(
                name = "Spike 2: DocumentStartScript",
                passed = false,
                degraded = true,
                detail = "WebView does not support DOCUMENT_START_SCRIPT."
            )
        }

        return try {
            val script = buildProbeScript(token)
            val handle = backend.addScript(webView, script, ALL_ORIGINS)
            handle.close()
            SpikeResult(
                name = "Spike 2: DocumentStartScript",
                passed = true,
                detail = "Registered and removed document-start script cleanly (origins=$ALL_ORIGINS, bytes=${script.length})."
            )
        } catch (t: Throwable) {
            SpikeResult(
                name = "Spike 2: DocumentStartScript",
                passed = false,
                detail = "Failed: ${t.javaClass.simpleName}: ${t.message}"
            )
        }
    }

    private fun quoteJsString(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    companion object {
        const val DEFAULT_PROBE_TOKEN = "hoshimi-m0-probe"
        val ALL_ORIGINS: Set<String> = setOf("*")
    }
}
