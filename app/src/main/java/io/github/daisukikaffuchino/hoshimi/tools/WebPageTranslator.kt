package io.github.daisukikaffuchino.hoshimi.tools

import android.webkit.WebView
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONTokener
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class TranslateLanguage(
    val id: String,
    val label: String,
    val edgeCode: String,
    val googleCode: String
)

/**
 * Dual-provider web page translator (Microsoft Edge & Google Translate) with:
 * - Provider connectivity probing
 * - Viewport-prioritized text node collection
 * - Progressive batch translation supporting "translation only" and "bilingual" modes
 * - Clean restore back to original text without duplicating injected spans
 */
@Singleton
class WebPageTranslator @Inject constructor(
    private val okHttpClient: OkHttpClient
) {
    private val probeClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .writeTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private val translateClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    suspend fun testProviderConnectivity(
        provider: String,
        caiyunToken: String = ""
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            when (provider) {
                BrowserSettingsSnapshot.TRANSLATE_PROVIDER_CAIYUN -> {
                    val token = caiyunToken.trim()
                    if (token.isEmpty()) return@runCatching false
                    val body = """{"source":["Hello"],"trans_type":"auto2zh","request_id":"hoshimi","detect":true}"""
                        .toRequestBody(JSON_MEDIA_TYPE)
                    val req = Request.Builder()
                        .url(CAIYUN_ENDPOINT)
                        .addHeader("x-authorization", "token $token")
                        .post(body)
                        .build()
                    probeClient.newCall(req).execute().use { resp ->
                        resp.isSuccessful &&
                            parseCaiyunTranslateResponse(resp.body.string()).firstOrNull()
                                ?.isNotBlank() == true
                    }
                }
                BrowserSettingsSnapshot.TRANSLATE_PROVIDER_GOOGLE -> {
                    val req = Request.Builder()
                        .url("https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=es&dt=t&q=Hello")
                        .get()
                        .build()
                    probeClient.newCall(req).execute().use { resp ->
                        resp.isSuccessful &&
                            PageToolsController.parseGoogleTranslateResponse(resp.body.string())
                                ?.isNotBlank() == true
                    }
                }
                else -> {
                    val body = """["Hello"]""".toRequestBody(JSON_MEDIA_TYPE)
                    val req = Request.Builder()
                        .url("https://edge.microsoft.com/translate/translatetext?from=en&to=es&isEnterpriseClient=false")
                        .post(body)
                        .build()
                    probeClient.newCall(req).execute().use { resp ->
                        resp.isSuccessful &&
                            parseEdgeTranslateResponse(resp.body.string()).firstOrNull()
                                ?.isNotBlank() == true
                    }
                }
            }
        }.getOrDefault(false)
    }

    suspend fun translateChunk(
        texts: List<String>,
        targetLangId: String,
        provider: String,
        caiyunToken: String = ""
    ): List<String>? = withContext(Dispatchers.IO) {
        if (texts.isEmpty()) return@withContext emptyList()
        val lang = findLanguage(targetLangId)
        runCatching {
            when (provider) {
                BrowserSettingsSnapshot.TRANSLATE_PROVIDER_CAIYUN -> {
                    val token = caiyunToken.trim()
                    val transType = caiyunTransType(targetLangId) ?: return@runCatching null
                    if (token.isEmpty()) return@runCatching null
                    val sourceArr = JSONArray().apply { texts.forEach { put(it) } }
                    val payload = org.json.JSONObject().apply {
                        put("source", sourceArr)
                        put("trans_type", transType)
                        put("request_id", "hoshimi")
                        put("detect", true)
                    }.toString()
                    val req = Request.Builder()
                        .url(CAIYUN_ENDPOINT)
                        .addHeader("x-authorization", "token $token")
                        .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                        .build()
                    translateClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val parts = parseCaiyunTranslateResponse(resp.body.string())
                        if (parts.size == texts.size) parts else null
                    }
                }
                BrowserSettingsSnapshot.TRANSLATE_PROVIDER_GOOGLE -> {
                    val joined = texts.joinToString("\n$GOOGLE_SEP\n")
                    val encoded = URLEncoder.encode(joined, Charsets.UTF_8.name())
                    val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=${lang.googleCode}&dt=t&q=$encoded"
                    val req = Request.Builder().url(url).get().build()
                    translateClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val parsed = PageToolsController.parseGoogleTranslateResponse(resp.body.string())
                            ?: return@use null
                        val parts = parsed.split(GOOGLE_SEP_REGEX)
                        if (parts.size == texts.size) parts else null
                    }
                }
                else -> {
                    val payload = JSONArray().apply { texts.forEach { put(it) } }.toString()
                    val url = "https://edge.microsoft.com/translate/translatetext?from=&to=${lang.edgeCode}&isEnterpriseClient=false"
                    val req = Request.Builder()
                        .url(url)
                        .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                        .build()
                    translateClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val parts = parseEdgeTranslateResponse(resp.body.string())
                        if (parts.size == texts.size) parts else null
                    }
                }
            }
        }.getOrNull()
    }

    fun collectNodesForTranslation(webView: WebView, onReady: (List<String>) -> Unit) {
        val js = """
            (function() {
              var nodesKey = Symbol.for('hoshimi.translate.nodes');
              var activeKey = Symbol.for('hoshimi.translate.active');
              var prev = window[nodesKey];
              if (Array.isArray(prev)) {
                for (var k = 0; k < prev.length; k++) {
                  if (prev[k] && prev[k].__hoshimiOrig !== undefined) {
                    prev[k].nodeValue = prev[k].__hoshimiOrig;
                  }
                }
              }
              var oldSpans = document.querySelectorAll('.hoshimi-bilingual-tr');
              for (var s = 0; s < oldSpans.length; s++) {
                if (oldSpans[s].parentNode) oldSpans[s].parentNode.removeChild(oldSpans[s]);
              }
              window[activeKey] = false;

              var skipTags = {
                SCRIPT: 1, STYLE: 1, NOSCRIPT: 1, CODE: 1, PRE: 1,
                TEXTAREA: 1, INPUT: 1, SELECT: 1, OPTION: 1, SVG: 1,
                MATH: 1, CANVAS: 1, IFRAME: 1
              };
              var vh = window.innerHeight || 800;
              var visible = [];
              var offscreen = [];
              var root = document.body || document.documentElement;
              if (!root) return '[]';

              var walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
              var node;
              while ((node = walker.nextNode()) && (visible.length + offscreen.length) < 400) {
                var p = node.parentElement;
                if (!p || skipTags[p.tagName]) continue;
                if (p.classList && p.classList.contains('hoshimi-bilingual-tr')) continue;
                if (p.isContentEditable) continue;
                var raw = node.nodeValue || '';
                var trimmed = raw.trim();
                if (trimmed.length < 2 || trimmed.length > 800) continue;
                if (/^[\d\s.,:;!?+\-*\/=()\[\]{}<>@#$%^&|~`'"\\]+$/.test(trimmed)) continue;

                var cs;
                try { cs = window.getComputedStyle(p); } catch (_) { cs = null; }
                if (cs && (cs.display === 'none' || cs.visibility === 'hidden' || cs.opacity === '0')) continue;

                var rect;
                try { rect = p.getBoundingClientRect(); } catch (_) { rect = null; }
                var inView = rect && rect.bottom >= -120 && rect.top <= vh + 240;
                node.__hoshimiOrig = raw;
                if (inView) {
                  visible.push({ node: node, text: trimmed });
                } else {
                  offscreen.push({ node: node, text: trimmed });
                }
              }
              var picked = visible.concat(offscreen).slice(0, 240);
              var nodes = [];
              var texts = [];
              for (var i = 0; i < picked.length; i++) {
                nodes.push(picked[i].node);
                texts.push(picked[i].text);
              }
              window[nodesKey] = nodes;
              return JSON.stringify(texts);
            })();
        """.trimIndent()
        webView.evaluateJavascript(js) { raw ->
            val decoded = decodeJsString(raw)
            val list = runCatching {
                val arr = JSONArray(decoded)
                List(arr.length()) { arr.optString(it, "") }
            }.getOrDefault(emptyList())
            onReady(list)
        }
    }

    fun applyBatch(webView: WebView, startIndex: Int, translated: List<String>, bilingual: Boolean) {
        val jsonArray = JSONArray(translated).toString()
        val js = """
            (function(startIdx, arr, isBilingual) {
              var nodes = window[Symbol.for('hoshimi.translate.nodes')];
              if (!Array.isArray(nodes)) return;
              window[Symbol.for('hoshimi.translate.active')] = true;
              for (var i = 0; i < arr.length; i++) {
                var idx = startIdx + i;
                var node = nodes[idx];
                var tr = arr[i];
                if (!node || !node.parentNode || typeof tr !== 'string') continue;
                var orig = node.__hoshimiOrig !== undefined ? node.__hoshimiOrig : (node.nodeValue || '');
                if (!tr.trim()) continue;
                if (!isBilingual) {
                  node.nodeValue = tr;
                } else {
                  node.nodeValue = orig;
                  if (tr.trim() === orig.trim()) continue;
                  var next = node.nextSibling;
                  if (next && next.nodeType === 1 && next.classList && next.classList.contains('hoshimi-bilingual-tr')) {
                    next.textContent = tr;
                  } else {
                    var span = document.createElement('span');
                    span.className = 'hoshimi-bilingual-tr';
                    span.setAttribute('data-hoshimi-tr', '1');
                    span.style.cssText = 'display:block;font-size:0.92em;opacity:0.86;margin-top:2px;line-height:1.35;';
                    span.textContent = tr;
                    node.parentNode.insertBefore(span, node.nextSibling);
                  }
                }
              }
            })($startIndex, $jsonArray, $bilingual);
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    fun restoreOriginal(webView: WebView) {
        val js = """
            (function() {
              var nodes = window[Symbol.for('hoshimi.translate.nodes')];
              if (Array.isArray(nodes)) {
                for (var i = 0; i < nodes.length; i++) {
                  if (nodes[i] && nodes[i].__hoshimiOrig !== undefined) {
                    nodes[i].nodeValue = nodes[i].__hoshimiOrig;
                  }
                }
              }
              var spans = document.querySelectorAll('.hoshimi-bilingual-tr');
              for (var s = 0; s < spans.length; s++) {
                if (spans[s].parentNode) spans[s].parentNode.removeChild(spans[s]);
              }
              window[Symbol.for('hoshimi.translate.active')] = false;
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    private fun decodeJsString(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        return runCatching { JSONTokener(raw).nextValue().toString() }.getOrDefault("")
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val CAIYUN_ENDPOINT = "https://api.interpreter.caiyunai.com/v1/translator"
        private const val GOOGLE_SEP = "[[HOSHIMI_SEP]]"
        private val GOOGLE_SEP_REGEX = Regex("""\s*\[\[HOSHIMI_SEP\]\]\s*""")
        const val BATCH_SIZE = 15
        const val MAX_CONSECUTIVE_FAILURES = 5

        fun caiyunTransType(targetLangId: String): String? = when (targetLangId.lowercase()) {
            "zh-cn", "zh-tw" -> "auto2zh"
            "en" -> "auto2en"
            "ja" -> "auto2ja"
            else -> null
        }

        /**
         * Pure-Kotlin parser for Caiyun LingoCloud response:
         * `{"target":["你好","设置"],"rc":0,...}`
         */
        fun parseCaiyunTranslateResponse(rawJson: String): List<String> {
            val s = rawJson.trim()
            if (!s.startsWith("{")) return emptyList()
            var i = 0
            fun skipWs() {
                while (i < s.length && s[i].isWhitespace()) i++
            }
            fun readJsonString(): String? {
                skipWs()
                if (i >= s.length || s[i] != '"') return null
                i++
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
            fun skipValue() {
                skipWs()
                if (i >= s.length) return
                when (s[i]) {
                    '"' -> readJsonString()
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
                    else -> while (i < s.length && s[i] !in ",}]") i++
                }
            }

            i++ // skip '{'
            while (i < s.length) {
                skipWs()
                if (i >= s.length) break
                if (s[i] == '}') break
                if (s[i] == ',') { i++; continue }
                val key = readJsonString() ?: return emptyList()
                skipWs()
                if (i >= s.length || s[i] != ':') return emptyList()
                i++
                skipWs()
                if (key == "target" && i < s.length && s[i] == '[') {
                    i++
                    val out = mutableListOf<String>()
                    while (i < s.length) {
                        skipWs()
                        if (i >= s.length) break
                        if (s[i] == ']') return out
                        if (s[i] == ',') { i++; continue }
                        val item = readJsonString() ?: return emptyList()
                        out += item
                    }
                    return emptyList()
                } else {
                    skipValue()
                }
            }
            return emptyList()
        }

        val SUPPORTED_LANGUAGES: List<TranslateLanguage> = listOf(
            TranslateLanguage("zh-CN", "简体中文", "zh-Hans", "zh-CN"),
            TranslateLanguage("zh-TW", "繁體中文", "zh-Hant", "zh-TW"),
            TranslateLanguage("en", "English", "en", "en"),
            TranslateLanguage("ja", "日本語", "ja", "ja"),
            TranslateLanguage("ko", "한국어", "ko", "ko"),
            TranslateLanguage("fr", "Français", "fr", "fr"),
            TranslateLanguage("de", "Deutsch", "de", "de"),
            TranslateLanguage("es", "Español", "es", "es"),
            TranslateLanguage("ru", "Русский", "ru", "ru"),
            TranslateLanguage("pt", "Português", "pt", "pt"),
            TranslateLanguage("it", "Italiano", "it", "it"),
            TranslateLanguage("ar", "العربية", "ar", "ar")
        )

        fun findLanguage(id: String): TranslateLanguage =
            SUPPORTED_LANGUAGES.firstOrNull { it.id.equals(id, ignoreCase = true) }
                ?: SUPPORTED_LANGUAGES.first()

        /**
         * Pure-Kotlin parser for Microsoft Edge translate JSON response:
         * `[{"detectedLanguage":{...},"translations":[{"text":"你好","to":"zh-Hans",...}]}, ...]`
         * Avoids Android `org.json` runtime stubs in pure-JVM unit tests.
         */
        fun parseEdgeTranslateResponse(rawJson: String): List<String> {
            val s = rawJson.trim()
            if (!s.startsWith("[")) return emptyList()
            var i = 0
            fun skipWs() {
                while (i < s.length && s[i].isWhitespace()) i++
            }
            fun readJsonString(): String? {
                skipWs()
                if (i >= s.length || s[i] != '"') return null
                i++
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
            fun skipValue() {
                skipWs()
                if (i >= s.length) return
                when (s[i]) {
                    '"' -> readJsonString()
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
                    else -> {
                        while (i < s.length && s[i] !in ",}]") i++
                    }
                }
            }
            fun readFirstTranslationTextFromObject(): String? {
                skipWs()
                if (i >= s.length || s[i] != '{') return null
                i++
                var found: String? = null
                while (i < s.length) {
                    skipWs()
                    if (i >= s.length) break
                    if (s[i] == '}') { i++; break }
                    if (s[i] == ',') { i++; continue }
                    val key = readJsonString() ?: break
                    skipWs()
                    if (i >= s.length || s[i] != ':') break
                    i++
                    skipWs()
                    if (key == "translations" && i < s.length && s[i] == '[') {
                        i++
                        while (i < s.length) {
                            skipWs()
                            if (i >= s.length) break
                            if (s[i] == ']') { i++; break }
                            if (s[i] == ',') { i++; continue }
                            if (s[i] == '{' && found == null) {
                                i++
                                while (i < s.length) {
                                    skipWs()
                                    if (i >= s.length) break
                                    if (s[i] == '}') { i++; break }
                                    if (s[i] == ',') { i++; continue }
                                    val tk = readJsonString() ?: break
                                    skipWs()
                                    if (i >= s.length || s[i] != ':') break
                                    i++
                                    skipWs()
                                    if (tk == "text" && i < s.length && s[i] == '"') {
                                        found = readJsonString()
                                    } else {
                                        skipValue()
                                    }
                                }
                            } else {
                                skipValue()
                            }
                        }
                    } else {
                        skipValue()
                    }
                }
                return found
            }

            skipWs()
            if (i >= s.length || s[i] != '[') return emptyList()
            i++
            val results = mutableListOf<String>()
            while (i < s.length) {
                skipWs()
                if (i >= s.length) break
                if (s[i] == ']') break
                if (s[i] == ',') { i++; continue }
                if (s[i] == '{') {
                    val text = readFirstTranslationTextFromObject() ?: return emptyList()
                    results += text
                } else {
                    return emptyList()
                }
            }
            return results
        }
    }
}
