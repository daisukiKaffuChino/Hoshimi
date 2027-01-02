package io.github.daisukikaffuchino.hoshimi.userscript

import android.webkit.JavascriptInterface
import io.github.daisukikaffuchino.hoshimi.bridge.BridgeTokenRegistry
import io.github.daisukikaffuchino.hoshimi.shell.ShellGmBridgeHandler
import org.json.JSONArray
import org.json.JSONObject

data class GmXhrRequest(
    val requestId: String,
    val method: String,
    val url: String,
    val headers: Map<String, String>,
    val data: String?,
    val timeoutMs: Long,
    val responseType: String,
    val anonymous: Boolean = false,
    val overrideMimeType: String? = null
)

/**
 * Native GM_* JS Bridge exposed as `window.__hoshimiGmNative`.
 *
 * Security & threading invariants:
 * - Every `call()` and `send()` validates 128-bit random Token + `GmGrantFlags` + current tab Origin.
 * - Synchronous `call()` ONLY reads lock-free in-memory mirrors in [UserScriptManager] (zero IO).
 * - Cross-origin `GM_xmlhttpRequest`, `GM_download`, clipboard, and tabs run off the JS thread.
 */
class HoshimiGmBridge(
    private val tokenRegistry: BridgeTokenRegistry,
    private val userScriptManager: UserScriptManager,
    private val handler: ShellGmBridgeHandler,
    private val tabOriginProvider: (tabId: String) -> String?
) {
    @JavascriptInterface
    fun call(token: String?, payloadJson: String?): String {
        val payload = parseJson(payloadJson) ?: return ""
        val action = payload.optString("action", "")
        val params = payload.optJSONObject("params") ?: JSONObject()
        val requiredPerm = syncPermissionFor(action) ?: return ""

        val grant = tokenRegistry.validate(
            token = token,
            requiredPermission = requiredPerm,
            originForTabProvider = tabOriginProvider
        ) ?: return ""
        val scriptId = grant.scriptId ?: return ""

        // Strictly lock-free memory mirror reads below — ZERO disk, DB, or network IO.
        return when (action) {
            "getValue" -> {
                val key = params.optString("key", "")
                val value = if (key.isNotEmpty()) userScriptManager.getValueSync(scriptId, key) else null
                JSONObject().apply {
                    put("found", value != null)
                    if (value != null) put("value", value)
                }.toString()
            }

            "listValues" -> {
                val keys = userScriptManager.listValuesSync(scriptId)
                JSONObject().put("keys", JSONArray(keys)).toString()
            }

            "getValues" -> {
                val reqKeys = params.optJSONArray("keys")?.let { arr ->
                    List(arr.length()) { arr.optString(it, "") }.filter { it.isNotEmpty() }
                }
                val map = userScriptManager.getValuesSync(scriptId, reqKeys)
                val obj = JSONObject()
                map.forEach { (k, v) -> obj.put(k, v) }
                JSONObject().put("values", obj).toString()
            }

            "getResourceText" -> {
                val name = params.optString("name", "")
                val text = userScriptManager.findLoadedScript(scriptId)?.resourceTexts?.get(name).orEmpty()
                JSONObject().put("text", text).toString()
            }

            "getResourceURL" -> {
                val name = params.optString("name", "")
                val loaded = userScriptManager.findLoadedScript(scriptId)
                val url = loaded?.resourceDataUrls?.get(name) ?: loaded?.resources?.get(name).orEmpty()
                JSONObject().put("url", url).toString()
            }

            else -> ""
        }
    }

    @JavascriptInterface
    fun send(token: String?, payloadJson: String?) {
        val payload = parseJson(payloadJson) ?: return
        val action = payload.optString("action", "")
        val params = payload.optJSONObject("params") ?: JSONObject()
        val requiredPerm = asyncPermissionFor(action) ?: return

        val grant = tokenRegistry.validate(
            token = token,
            requiredPermission = requiredPerm,
            originForTabProvider = tabOriginProvider
        ) ?: return
        val scriptId = grant.scriptId ?: return

        when (action) {
            "setValue" -> {
                val key = params.optString("key", "")
                if (key.isNotEmpty()) {
                    userScriptManager.setValue(scriptId, key, params.optString("value", "null"))
                }
            }

            "deleteValue" -> {
                val key = params.optString("key", "")
                if (key.isNotEmpty()) {
                    userScriptManager.deleteValue(scriptId, key)
                }
            }

            "setValues" -> {
                val valuesObj = params.optJSONObject("values") ?: return
                val keys = valuesObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    userScriptManager.setValue(scriptId, key, valuesObj.optString(key, "null"))
                }
            }

            "deleteValues" -> {
                val keysArr = params.optJSONArray("keys") ?: return
                for (i in 0 until keysArr.length()) {
                    val key = keysArr.optString(i, "")
                    if (key.isNotEmpty()) userScriptManager.deleteValue(scriptId, key)
                }
            }

            "xmlhttpRequest" -> {
                val reqId = params.optString("requestId", "")
                val url = params.optString("url", "")
                if (reqId.isEmpty() || url.isEmpty()) return
                val headersMap = LinkedHashMap<String, String>()
                params.optJSONObject("headers")?.let { hObj ->
                    val it = hObj.keys()
                    while (it.hasNext()) {
                        val k = it.next()
                        headersMap[k] = hObj.optString(k, "")
                    }
                }
                val data = if (params.isNull("data")) null else params.optString("data")
                val overrideMime = if (params.isNull("overrideMimeType")) {
                    null
                } else {
                    params.optString("overrideMimeType").takeIf { it.isNotBlank() }
                }
                handler.onGmXmlHttpRequest(
                    grant,
                    GmXhrRequest(
                        requestId = reqId,
                        method = params.optString("method", "GET"),
                        url = url,
                        headers = headersMap,
                        data = data,
                        timeoutMs = params.optLong("timeout", 15_000L).coerceIn(1_000L, 60_000L),
                        responseType = params.optString("responseType", "text").lowercase(),
                        anonymous = params.optBoolean("anonymous", false),
                        overrideMimeType = overrideMime
                    )
                )
            }

            "xmlhttpRequestAbort" -> {
                val reqId = params.optString("requestId", "")
                if (reqId.isNotEmpty()) handler.onGmXmlHttpRequestAbort(grant, reqId)
            }

            "download" -> {
                val url = params.optString("url", "")
                val name = params.optString("name", "")
                val headersMap = LinkedHashMap<String, String>()
                params.optJSONObject("headers")?.let { hObj ->
                    val it = hObj.keys()
                    while (it.hasNext()) {
                        val k = it.next()
                        headersMap[k] = hObj.optString(k, "")
                    }
                }
                if (url.isNotEmpty()) {
                    handler.onGmDownload(grant, url, name, headersMap)
                }
            }

            "openInTab" -> {
                val url = params.optString("url", "")
                val active = params.optBoolean("active", true)
                if (url.isNotEmpty()) handler.onGmOpenInTab(grant, url, active)
            }

            "setClipboard" -> {
                handler.onGmSetClipboard(grant, params.optString("text", ""))
            }

            "notification" -> {
                handler.onGmNotification(
                    grant,
                    params.optString("title", "Hoshimi"),
                    params.optString("text", "")
                )
            }

            "registerMenuCommand" -> {
                val cmdId = params.optString("commandId", "")
                val caption = params.optString("caption", "")
                if (cmdId.isNotEmpty() && caption.isNotEmpty()) {
                    handler.onGmRegisterMenuCommand(grant, cmdId, caption)
                }
            }

            "unregisterMenuCommand" -> {
                val cmdId = params.optString("commandId", "")
                if (cmdId.isNotEmpty()) {
                    handler.onGmUnregisterMenuCommand(grant, cmdId)
                }
            }
        }
    }

    private fun syncPermissionFor(action: String): Long? = when (action) {
        "getValue" -> GmGrantFlags.GET_VALUE
        "listValues" -> GmGrantFlags.LIST_VALUES
        "getValues" -> GmGrantFlags.GET_VALUES
        "getResourceText" -> GmGrantFlags.GET_RESOURCE_TEXT
        "getResourceURL" -> GmGrantFlags.GET_RESOURCE_URL
        else -> null
    }

    private fun asyncPermissionFor(action: String): Long? = when (action) {
        "setValue" -> GmGrantFlags.SET_VALUE
        "deleteValue" -> GmGrantFlags.DELETE_VALUE
        "setValues" -> GmGrantFlags.SET_VALUES
        "deleteValues" -> GmGrantFlags.DELETE_VALUES
        "xmlhttpRequest", "xmlhttpRequestAbort" -> GmGrantFlags.XML_HTTP_REQUEST
        "download" -> GmGrantFlags.DOWNLOAD
        "openInTab" -> GmGrantFlags.OPEN_IN_TAB
        "setClipboard" -> GmGrantFlags.SET_CLIPBOARD
        "notification" -> GmGrantFlags.NOTIFICATION
        "registerMenuCommand" -> GmGrantFlags.REGISTER_MENU_COMMAND
        "unregisterMenuCommand" -> GmGrantFlags.UNREGISTER_MENU_COMMAND
        else -> null
    }

    private fun parseJson(raw: String?): JSONObject? {
        if (raw.isNullOrBlank()) return null
        return runCatching { JSONObject(raw) }.getOrNull()
    }
}
