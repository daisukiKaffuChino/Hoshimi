package io.github.daisukikaffuchino.hoshimi.read

import android.content.Context
import android.webkit.WebView
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.daisukikaffuchino.hoshimi.routing.isHttpOrHttpsUrl
import org.json.JSONObject
import org.json.JSONTokener
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Controls in-page Reading Mode toggle, feasibility detection, next-chapter continuation,
 * and plain-text extraction for TTS.
 */
@Singleton
class ReadModeController @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    data class ExtractionResult(val active: Boolean, val nextUrl: String)

    private val activeReadModeTabIds = HashSet<String>()
    private val nextChapterUrlByTab = HashMap<String, String>()
    private val pendingAutoContinueTabIds = HashSet<String>()

    fun isActive(tabId: String?): Boolean = tabId != null && tabId in activeReadModeTabIds

    fun syncActiveState(tabId: String, webView: WebView, onResult: (Boolean) -> Unit) {
        webView.evaluateJavascript("Boolean(window[Symbol.for('hoshimi.readmode.active')])") { raw ->
            val active = raw?.trim() == "true"
            if (active) {
                activeReadModeTabIds.add(tabId)
            } else {
                activeReadModeTabIds.remove(tabId)
                nextChapterUrlByTab.remove(tabId)
            }
            onResult(active)
        }
    }

    fun toggle(tabId: String, webView: WebView, onStateChanged: ((Boolean) -> Unit)? = null) {
        val script = loadExtractorScript()
        if (script.isEmpty()) {
            onStateChanged?.invoke(isActive(tabId))
            return
        }
        webView.evaluateJavascript(script) { raw ->
            val result = parseExtractionResult(raw)
            applyExtractionResult(tabId, result)
            onStateChanged?.invoke(result.active)
        }
    }

    fun onNavigationStarted(tabId: String, url: String) {
        val wasActive = tabId in activeReadModeTabIds
        val expectedNext = nextChapterUrlByTab[tabId]
        if (wasActive && urlsMatchForContinuation(expectedNext, url)) {
            activeReadModeTabIds.remove(tabId)
            nextChapterUrlByTab.remove(tabId)
            pendingAutoContinueTabIds.add(tabId)
        } else {
            clearTab(tabId)
        }
    }

    fun tryAutoContinueOnPageFinished(
        tabId: String,
        webView: WebView,
        url: String,
        onStateChanged: ((Boolean) -> Unit)? = null
    ) {
        if (!pendingAutoContinueTabIds.remove(tabId)) return
        if (!url.isHttpOrHttpsUrl()) return
        val script = loadExtractorScript()
        if (script.isEmpty()) return
        val wrapped = "window[Symbol.for('hoshimi.readmode.autoOnly')]=true;$script"
        webView.evaluateJavascript(wrapped) { raw ->
            val result = parseExtractionResult(raw)
            applyExtractionResult(tabId, result)
            onStateChanged?.invoke(result.active)
        }
    }

    fun tryExitFromBack(tabId: String?, webView: WebView?, onNotActive: () -> Unit) {
        if (tabId == null || webView == null || tabId !in activeReadModeTabIds) {
            onNotActive()
            return
        }
        clearTab(tabId)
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
        clearTab(tabId)
        webView?.evaluateJavascript(
            "(function(){var r=window[Symbol.for('hoshimi.readmode.active')];if(r&&r.exit)r.exit();})();",
            null
        )
        return true
    }

    fun clearTab(tabId: String) {
        activeReadModeTabIds.remove(tabId)
        nextChapterUrlByTab.remove(tabId)
        pendingAutoContinueTabIds.remove(tabId)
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
                val unquoted = JSONTokener(raw).nextValue().toString()
                val obj = JSONObject(unquoted)
                obj.optString("title", "") to obj.optString("text", "")
            }.getOrNull()
            onExtracted(parsed?.first.orEmpty(), parsed?.second.orEmpty())
        }
    }

    private fun applyExtractionResult(tabId: String, result: ExtractionResult) {
        if (result.active) {
            activeReadModeTabIds.add(tabId)
            pendingAutoContinueTabIds.remove(tabId)
            if (result.nextUrl.isHttpOrHttpsUrl()) {
                nextChapterUrlByTab[tabId] = result.nextUrl
            } else {
                nextChapterUrlByTab.remove(tabId)
            }
        } else {
            clearTab(tabId)
        }
    }

    private fun loadExtractorScript(): String = runCatching {
        context.assets.open(READMODE_ASSET_PATH).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }.getOrDefault("")

    companion object {
        private const val READMODE_ASSET_PATH = "hoshimi/readmode_extract.js"

        fun parseExtractionResult(raw: String?): ExtractionResult {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty() || trimmed == "null") {
                return ExtractionResult(active = false, nextUrl = "")
            }
            if (trimmed == "true") return ExtractionResult(active = true, nextUrl = "")
            if (trimmed == "false") return ExtractionResult(active = false, nextUrl = "")
            val parsed = runCatching {
                val decoded = JSONTokener(trimmed).nextValue()
                val obj = when (decoded) {
                    is JSONObject -> decoded
                    is String -> JSONObject(decoded)
                    else -> null
                } ?: return@runCatching null
                ExtractionResult(
                    active = obj.optBoolean("active", false),
                    nextUrl = obj.optString("nextUrl", "").trim()
                )
            }.getOrNull()
            return parsed ?: ExtractionResult(active = false, nextUrl = "")
        }

        fun urlsMatchForContinuation(expectedNextUrl: String?, actualUrl: String?): Boolean {
            val expected = expectedNextUrl?.trim().orEmpty()
            val actual = actualUrl?.trim().orEmpty()
            if (!expected.isHttpOrHttpsUrl() || !actual.isHttpOrHttpsUrl()) return false
            val normExpected = normalizeContinuationUrl(expected)
            val normActual = normalizeContinuationUrl(actual)
            return normExpected == normActual
        }

        private fun normalizeContinuationUrl(url: String): String {
            val withoutFrag = url.substringBefore('#')
            val schemeSep = withoutFrag.indexOf("://")
            if (schemeSep <= 0) return withoutFrag.trimEnd('/')
            val scheme = withoutFrag.substring(0, schemeSep).lowercase()
            val afterScheme = withoutFrag.substring(schemeSep + 3)
            val pathIdx = afterScheme.indexOfFirst { it == '/' || it == '?' }
            return if (pathIdx < 0) {
                "$scheme://${afterScheme.lowercase()}"
            } else {
                val host = afterScheme.substring(0, pathIdx).lowercase()
                val rest = afterScheme.substring(pathIdx).trimEnd('/')
                "$scheme://$host$rest"
            }
        }
    }
}
