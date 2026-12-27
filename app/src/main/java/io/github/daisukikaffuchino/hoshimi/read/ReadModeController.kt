package io.github.daisukikaffuchino.hoshimi.read

import android.content.Context
import android.webkit.WebView
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Controls in-page Reading Mode toggle, feasibility detection, and plain-text extraction for TTS.
 */
@Singleton
class ReadModeController @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val activeReadModeTabIds = HashSet<String>()

    fun isActive(tabId: String?): Boolean = tabId != null && tabId in activeReadModeTabIds

    fun syncActiveState(tabId: String, webView: WebView, onResult: (Boolean) -> Unit) {
        webView.evaluateJavascript("Boolean(window[Symbol.for('hoshimi.readmode.active')])") { raw ->
            val active = raw?.trim() == "true"
            if (active) {
                activeReadModeTabIds.add(tabId)
            } else {
                activeReadModeTabIds.remove(tabId)
            }
            onResult(active)
        }
    }

    fun toggle(tabId: String, webView: WebView, onStateChanged: ((Boolean) -> Unit)? = null) {
        val script = runCatching {
            context.assets.open(READMODE_ASSET_PATH).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrDefault("")
        if (script.isEmpty()) {
            onStateChanged?.invoke(isActive(tabId))
            return
        }
        webView.evaluateJavascript(script) { raw ->
            val active = raw?.trim() == "true"
            if (active) {
                activeReadModeTabIds.add(tabId)
            } else {
                activeReadModeTabIds.remove(tabId)
            }
            onStateChanged?.invoke(active)
        }
    }

    fun tryExitFromBack(tabId: String?, webView: WebView?, onNotActive: () -> Unit) {
        if (tabId == null || webView == null || tabId !in activeReadModeTabIds) {
            onNotActive()
            return
        }
        activeReadModeTabIds.remove(tabId)
        webView.evaluateJavascript(
            "(function(){var r=window[Symbol.for('hoshimi.readmode.active')];if(r&&r.exit){r.exit();return true;}return false;})();"
        ) { raw ->
            if (raw?.trim() != "true") {
                onNotActive()
            }
        }
    }

    fun exitIfActive(tabId: String?, webView: WebView?): Boolean {
        if (tabId == null || tabId !in activeReadModeTabIds) return false
        activeReadModeTabIds.remove(tabId)
        webView?.evaluateJavascript(
            "(function(){var r=window[Symbol.for('hoshimi.readmode.active')];if(r&&r.exit)r.exit();})();",
            null
        )
        return true
    }

    fun clearTab(tabId: String) {
        activeReadModeTabIds.remove(tabId)
    }

    fun extractReadableText(webView: WebView, onExtracted: (title: String, plainText: String) -> Unit) {
        val js = """
            (function(){
              var root = document.querySelector('article, main, [role="main"]') || document.body;
              var txt = (root ? root.innerText : '') || '';
              return JSON.stringify({ title: document.title || location.hostname, text: txt.trim() });
            })();
        """.trimIndent()
        webView.evaluateJavascript(js) { raw ->
            if (raw.isNullOrBlank() || raw == "null") {
                onExtracted("", "")
                return@evaluateJavascript
            }
            val parsed = runCatching {
                val unquoted = org.json.JSONTokener(raw).nextValue().toString()
                val obj = org.json.JSONObject(unquoted)
                obj.optString("title", "") to obj.optString("text", "")
            }.getOrNull()
            onExtracted(parsed?.first.orEmpty(), parsed?.second.orEmpty())
        }
    }

    companion object {
        private const val READMODE_ASSET_PATH = "hoshimi/readmode_extract.js"
    }
}
