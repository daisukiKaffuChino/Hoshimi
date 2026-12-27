package io.github.daisukikaffuchino.hoshimi.tools

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.print.PrintAttributes
import android.print.PrintManager
import android.provider.MediaStore
import android.webkit.WebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONTokener
import java.io.File
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Page tools suite:
 * - MHT offline archive saving (`WebView.saveWebArchive` -> MediaStore Downloads)
 * - System Print / Save as PDF (`PrintManager`)
 * - Free text selection unlocking (`FreeSelectController`)
 * - In-place batch web page translation & restore (`PageTranslator`)
 */
@Singleton
class PageToolsController @Inject constructor(
    private val okHttpClient: OkHttpClient
) {
    fun printOrSavePdf(context: Context, webView: WebView, title: String) {
        val printManager = context.getSystemService(PrintManager::class.java) ?: return
        val jobName = title.ifBlank { "Hoshimi Page" }.take(60)
        val adapter = webView.createPrintDocumentAdapter(jobName)
        printManager.print(jobName, adapter, PrintAttributes.Builder().build())
    }

    fun saveOfflineMht(
        context: Context,
        webView: WebView,
        title: String,
        onComplete: (Boolean, String) -> Unit
    ) {
        val safeBase = title.ifBlank { "page_${System.currentTimeMillis()}" }
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .take(48)
        val fileName = "$safeBase.mht"
        val cacheDir = File(context.cacheDir, "archives").apply { mkdirs() }
        val tempFile = File(cacheDir, fileName)

        webView.saveWebArchive(tempFile.absolutePath, false) { savedPath ->
            if (savedPath.isNullOrBlank() || !File(savedPath).isFile) {
                onComplete(false, "")
                return@saveWebArchive
            }
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "multipart/related")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (uri == null) {
                onComplete(false, "")
                return@saveWebArchive
            }
            Thread {
                val ok = runCatching {
                    File(savedPath).inputStream().use { input ->
                        resolver.openOutputStream(uri, "w")?.use { output ->
                            input.copyTo(output)
                        } ?: error("null outputStream")
                    }
                    val pub = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                    resolver.update(uri, pub, null, null)
                    true
                }.onFailure {
                    runCatching { resolver.delete(uri, null, null) }
                }.getOrDefault(false).also {
                    runCatching { File(savedPath).delete() }
                }
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    onComplete(ok, fileName)
                }
            }.start()
        }
    }

    fun enableFreeSelect(webView: WebView, onViewportTextReady: (String) -> Unit) {
        val js = """
            (function() {
              var id = 'hoshimi-free-select-style';
              if (!document.getElementById(id)) {
                var s = document.createElement('style');
                s.id = id;
                s.textContent = '*{-webkit-user-select:text!important;user-select:text!important;-webkit-touch-callout:default!important;}';
                (document.head || document.documentElement).appendChild(s);
              }
              ['copy','selectstart','contextmenu'].forEach(function(ev){
                document.addEventListener(ev, function(e){ e.stopPropagation(); }, true);
              });
              var sel = (window.getSelection && window.getSelection().toString()) || '';
              if (sel.trim()) return sel.trim();
              return (document.body && document.body.innerText || '').trim().slice(0, 4000);
            })();
        """.trimIndent()
        webView.evaluateJavascript(js) { raw ->
            val text = decodeJsString(raw).trim()
            onViewportTextReady(text)
        }
    }

    fun collectVisibleTextNodes(webView: WebView, onNodesCollected: (List<String>) -> Unit) {
        val js = """
            (function() {
              var key = Symbol.for('hoshimi.translate.nodes');
              var nodes = [];
              var texts = [];
              var walker = document.createTreeWalker(document.body || document.documentElement, NodeFilter.SHOW_TEXT);
              var node;
              while ((node = walker.nextNode()) && nodes.length < 120) {
                var p = node.parentElement;
                if (!p) continue;
                var tag = p.tagName;
                if (tag === 'SCRIPT' || tag === 'STYLE' || tag === 'NOSCRIPT' || tag === 'CODE' || tag === 'PRE') continue;
                var t = (node.nodeValue || '').trim();
                if (t.length < 3 || t.length > 600) continue;
                if (!node.__hoshimiOrig) node.__hoshimiOrig = node.nodeValue;
                nodes.push(node);
                texts.push(t);
              }
              window[key] = nodes;
              return JSON.stringify(texts);
            })();
        """.trimIndent()
        webView.evaluateJavascript(js) { raw ->
            val decoded = decodeJsString(raw)
            val list = runCatching {
                val arr = JSONArray(decoded)
                List(arr.length()) { arr.optString(it, "") }
            }.getOrDefault(emptyList())
            onNodesCollected(list)
        }
    }

    suspend fun translateBatch(
        texts: List<String>,
        targetLang: String = "zh-CN"
    ): List<String> = withContext(Dispatchers.IO) {
        if (texts.isEmpty()) return@withContext emptyList()
        val result = ArrayList<String>(texts.size)
        val batchSize = 15
        var idx = 0
        while (idx < texts.size) {
            val end = minOf(idx + batchSize, texts.size)
            val slice = texts.subList(idx, end)
            val joined = slice.joinToString("\n[[HOSHIMI_SEP]]\n")
            val translated = translateChunk(joined, targetLang)
            val parts = translated?.split(Regex("""\s*\[\[HOSHIMI_SEP\]\]\s*"""))
            if (parts != null && parts.size == slice.size) {
                result.addAll(parts)
            } else {
                result.addAll(slice)
            }
            idx = end
        }
        result
    }

    fun applyTranslatedTexts(webView: WebView, translated: List<String>) {
        val jsonArray = JSONArray(translated).toString()
        val js = """
            (function(arr) {
              var nodes = window[Symbol.for('hoshimi.translate.nodes')];
              if (!Array.isArray(nodes)) return;
              for (var i = 0; i < Math.min(nodes.length, arr.length); i++) {
                if (arr[i]) nodes[i].nodeValue = arr[i];
              }
            })($jsonArray);
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    fun restoreOriginalTexts(webView: WebView) {
        val js = """
            (function() {
              var nodes = window[Symbol.for('hoshimi.translate.nodes')];
              if (!Array.isArray(nodes)) return;
              for (var i = 0; i < nodes.length; i++) {
                if (nodes[i].__hoshimiOrig !== undefined) {
                  nodes[i].nodeValue = nodes[i].__hoshimiOrig;
                }
              }
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    private fun translateChunk(text: String, targetLang: String): String? {
        val encoded = URLEncoder.encode(text, Charsets.UTF_8.name())
        val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$targetLang&dt=t&q=$encoded"
        val req = Request.Builder().url(url).get().build()
        return runCatching {
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                parseGoogleTranslateResponse(resp.body.string())
            }
        }.getOrNull()
    }

    private fun decodeJsString(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        return runCatching { JSONTokener(raw).nextValue().toString() }.getOrDefault("")
    }

    companion object {
        /**
         * Pure-Kotlin parser for Google Translate `single` JSON response:
         * `[[["translated segment","original",null,null,10], ...], null, "en"]`.
         * Avoids Android `org.json` runtime stubs in pure-JVM unit tests while handling all JSON escapes.
         */
        fun parseGoogleTranslateResponse(rawJson: String): String? {
            val s = rawJson.trim()
            if (!s.startsWith("[[")) return null
            var i = 0
            fun skipWs() {
                while (i < s.length && s[i].isWhitespace()) i++
            }
            fun readJsonString(): String? {
                skipWs()
                if (i >= s.length || s[i] != '"') return null
                i++ // opening quote
                val sb = StringBuilder()
                while (i < s.length) {
                    val ch = s[i++]
                    when (ch) {
                        '"' -> return sb.toString()
                        '\\' -> {
                            if (i >= s.length) return null
                            when (val esc = s[i++]) {
                                '"', '\\', '/' -> sb.append(esc)
                                'b' -> sb.append('\b')
                                'f' -> sb.append('\u000C')
                                'n' -> sb.append('\n')
                                'r' -> sb.append('\r')
                                't' -> sb.append('\t')
                                'u' -> {
                                    if (i + 4 > s.length) return null
                                    val code = s.substring(i, i + 4).toIntOrNull(16) ?: return null
                                    sb.append(code.toChar())
                                    i += 4
                                }
                                else -> sb.append(esc)
                            }
                        }
                        else -> sb.append(ch)
                    }
                }
                return null
            }
            fun skipJsonValue() {
                skipWs()
                if (i >= s.length) return
                when (s[i]) {
                    '"' -> readJsonString()
                    '[' -> {
                        var depth = 0
                        while (i < s.length) {
                            when (s[i]) {
                                '"' -> readJsonString()
                                '[' -> { depth++; i++ }
                                ']' -> { depth--; i++; if (depth == 0) return }
                                else -> i++
                            }
                        }
                    }
                    '{' -> {
                        var depth = 0
                        while (i < s.length) {
                            when (s[i]) {
                                '"' -> readJsonString()
                                '{' -> { depth++; i++ }
                                '}' -> { depth--; i++; if (depth == 0) return }
                                else -> i++
                            }
                        }
                    }
                    else -> {
                        while (i < s.length && s[i] !in ",]}") i++
                    }
                }
            }

            // Outer array `[`
            skipWs()
            if (i >= s.length || s[i] != '[') return null
            i++
            // First element: sentences array `[`
            skipWs()
            if (i >= s.length || s[i] != '[') return null
            i++

            val out = StringBuilder()
            while (i < s.length) {
                skipWs()
                if (i >= s.length) break
                if (s[i] == ']') break
                if (s[i] == ',') {
                    i++
                    continue
                }
                if (s[i] != '[') {
                    skipJsonValue()
                    continue
                }
                // Enter sentence tuple `[`
                i++
                val seg = readJsonString()
                if (seg != null) out.append(seg)
                // Skip remaining fields of this sentence tuple until its matching `]`
                var depth = 1
                while (i < s.length && depth > 0) {
                    when (s[i]) {
                        '"' -> readJsonString()
                        '[' -> { depth++; i++ }
                        ']' -> { depth--; i++ }
                        else -> i++
                    }
                }
            }
            return out.toString().takeIf { it.isNotEmpty() }
        }
    }
}
