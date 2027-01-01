package io.github.daisukikaffuchino.hoshimi.bridge

import android.webkit.JavascriptInterface
import io.github.daisukikaffuchino.hoshimi.ui.NipponThemeColors
import org.json.JSONArray
import org.json.JSONObject

interface HoshimiBridgeListener {
    fun onBridgeNavigate(grant: BridgeGrant, callbackId: String, rawInput: String)
    fun onBridgeNavigateHome(grant: BridgeGrant, callbackId: String)
    fun onBridgeReload(grant: BridgeGrant, callbackId: String)
    fun onBridgeSearchSuggest(grant: BridgeGrant, callbackId: String, query: String)
    fun onBridgeListBookmarks(grant: BridgeGrant, callbackId: String)
    fun onBridgeOpenNativeBookmarks(grant: BridgeGrant, callbackId: String) {}
    fun onBridgeAddHomeBookmark(grant: BridgeGrant, callbackId: String) {}
    fun onBridgeManageHomeBookmark(
        grant: BridgeGrant,
        callbackId: String,
        bookmarkId: String,
        title: String,
        url: String
    ) {}
    fun onBridgeBlobChunk(grant: BridgeGrant, sessionId: String, base64Data: String) {}
    fun onBridgeBlobFinish(grant: BridgeGrant, sessionId: String, mimeType: String) {}
    fun onBridgeBlobError(grant: BridgeGrant, sessionId: String, message: String) {}
    fun onBridgeAdMarkingAddRule(grant: BridgeGrant, domain: String, selector: String) {}
    fun onBridgeAdMarkingState(
        grant: BridgeGrant,
        selector: String,
        matchCount: Int,
        canExpand: Boolean,
        canShrink: Boolean,
        previewing: Boolean
    ) {}
    fun onBridgePrint(grant: BridgeGrant) {}
    fun onBridgeDownloadFilenameHint(grant: BridgeGrant, url: String, fileName: String) {}
    fun onBridgeClipboardWrite(grant: BridgeGrant, text: String) {}
    fun onBridgePasswordSubmit(grant: BridgeGrant, username: String, password: String) {}
    fun onBridgeReadModePrefsChanged(grant: BridgeGrant, theme: String, fontSize: Int, lineHeight: Float) {}
    fun onBridgeReadModeExited(grant: BridgeGrant) {}
}

/**
 * Native JS Bridge exposed to WebView as `window.__hoshimiNative`.
 *
 * Hard architecture invariants:
 * 1. Every `call()` and `send()` validates a native-issued 128-bit random token and grant mask first.
 * 2. Synchronous `call()` ONLY reads lock-free [BridgeMemoryStore] (zero disk, DB, or network IO).
 * 3. Async `send()` dispatches off the WebView JS thread and delivers responses only through the
 *    per-session random Symbol callback channel.
 */
class HoshimiJsBridge(
    private val tokenRegistry: BridgeTokenRegistry,
    private val memoryStore: BridgeMemoryStore,
    private val listener: HoshimiBridgeListener,
    private val tabOriginProvider: (tabId: String) -> String? = { null },
    private val isTabIncognitoProvider: (tabId: String) -> Boolean = { false }
) {

    @JavascriptInterface
    fun call(token: String?, payloadJson: String?): String {
        val grant = tokenRegistry.validate(
            token = token,
            requiredPermission = BridgePermissions.SNAPSHOT_READ,
            originForTabProvider = tabOriginProvider
        ) ?: return ""
        val payload = parseJsonObject(payloadJson) ?: return ""
        val action = payload.optString("action", "")
        if (action.isEmpty()) return ""

        // Strictly memory-only reads below — never touch Room, DataStore, files, or network.
        val snapshot = memoryStore.get()
        return when (action) {
            "home.snapshot" -> buildHomeSnapshotJson(snapshot, isTabIncognitoProvider(grant.tabId))
            "env.info" -> JSONObject().apply {
                put("appVersion", snapshot.appVersion)
                put("engineHost", snapshot.engineHost)
                put("origin", grant.origin)
            }.toString()
            else -> ""
        }
    }

    @JavascriptInterface
    fun send(token: String?, payloadJson: String?) {
        val payload = parseJsonObject(payloadJson) ?: return
        val action = payload.optString("action", "")
        val callbackId = payload.optString("id", "")
        val params = payload.optJSONObject("params") ?: JSONObject()

        val requiredPermission = permissionForAction(action) ?: return
        val grant = tokenRegistry.validate(
            token = token,
            requiredPermission = requiredPermission,
            originForTabProvider = tabOriginProvider
        ) ?: return

        when (action) {
            "nav.open" -> {
                val input = params.optString("input", "").trim()
                if (input.isNotEmpty()) {
                    listener.onBridgeNavigate(grant, callbackId, input)
                }
            }
            "nav.home" -> listener.onBridgeNavigateHome(grant, callbackId)
            "nav.reload" -> listener.onBridgeReload(grant, callbackId)
            "search.suggest" -> {
                val query = params.optString("query", "").trim()
                listener.onBridgeSearchSuggest(grant, callbackId, query)
            }
            "bookmarks.list" -> listener.onBridgeListBookmarks(grant, callbackId)
            "bookmarks.openNative" -> listener.onBridgeOpenNativeBookmarks(grant, callbackId)
            "bookmarks.add" -> listener.onBridgeAddHomeBookmark(grant, callbackId)
            "bookmarks.manage" -> {
                val bookmarkId = params.optString("id", "").trim()
                val title = params.optString("title", "").trim()
                val url = params.optString("url", "").trim()
                if (bookmarkId.isNotEmpty() || url.isNotEmpty()) {
                    listener.onBridgeManageHomeBookmark(grant, callbackId, bookmarkId, title, url)
                }
            }
            "blob.chunk" -> {
                val sessionId = params.optString("sessionId", "")
                val data = params.optString("data", "")
                if (sessionId.isNotEmpty() && data.isNotEmpty()) {
                    listener.onBridgeBlobChunk(grant, sessionId, data)
                }
            }
            "blob.finish" -> {
                val sessionId = params.optString("sessionId", "")
                val mime = params.optString("mimeType", "")
                if (sessionId.isNotEmpty()) {
                    listener.onBridgeBlobFinish(grant, sessionId, mime)
                }
            }
            "blob.error" -> {
                val sessionId = params.optString("sessionId", "")
                val msg = params.optString("message", "Blob download failed")
                if (sessionId.isNotEmpty()) {
                    listener.onBridgeBlobError(grant, sessionId, msg)
                }
            }
            "adblock.addCosmetic" -> {
                val domain = params.optString("domain", "").trim()
                val selector = params.optString("selector", "").trim()
                if (selector.isNotEmpty()) {
                    listener.onBridgeAdMarkingAddRule(grant, domain, selector)
                }
            }
            "adblock.markState" -> {
                listener.onBridgeAdMarkingState(
                    grant = grant,
                    selector = params.optString("selector", "").trim(),
                    matchCount = params.optInt("matchCount", 0),
                    canExpand = params.optBoolean("canExpand", false),
                    canShrink = params.optBoolean("canShrink", false),
                    previewing = params.optBoolean("previewing", false)
                )
            }
            "page.print" -> listener.onBridgePrint(grant)
            "page.downloadHint" -> {
                val url = params.optString("url", "").trim()
                val fileName = params.optString("name", "").trim()
                if (url.isNotEmpty() && fileName.isNotEmpty()) {
                    listener.onBridgeDownloadFilenameHint(grant, url, fileName)
                }
            }
            "page.clipboardWrite" -> {
                val text = params.optString("text", "")
                if (text.isNotEmpty()) {
                    listener.onBridgeClipboardWrite(grant, text.take(65_536))
                }
            }
            "page.passwordSubmit" -> {
                if (isTabIncognitoProvider(grant.tabId)) return
                val username = params.optString("user", "").trim().take(256)
                val password = params.optString("pass", "").take(512)
                if (password.isNotEmpty()) {
                    listener.onBridgePasswordSubmit(grant, username, password)
                }
            }
            "readmode.updatePrefs" -> {
                val theme = params.optString("theme", "").trim().lowercase()
                if (theme in VALID_READ_MODE_THEMES) {
                    val fontSize = params.optInt("fontSize", 18).coerceIn(13, 28)
                    val lineHeight = params.optDouble("lineHeight", 1.75).toFloat().coerceIn(1.2f, 2.6f)
                    listener.onBridgeReadModePrefsChanged(grant, theme, fontSize, lineHeight)
                }
            }
            "readmode.exited" -> listener.onBridgeReadModeExited(grant)
        }
    }

    private fun permissionForAction(action: String): Long? = when (action) {
        "nav.open", "nav.home", "nav.reload", "bookmarks.openNative" -> BridgePermissions.INTERNAL_NAVIGATE
        "search.suggest" -> BridgePermissions.SEARCH_SUGGEST
        "bookmarks.list" -> BridgePermissions.BOOKMARKS_READ
        "bookmarks.add", "bookmarks.manage" -> BridgePermissions.BOOKMARKS_WRITE
        "blob.chunk", "blob.finish", "blob.error" -> BridgePermissions.BLOB_DOWNLOAD
        "adblock.addCosmetic", "adblock.markState" -> BridgePermissions.AD_MARKING
        "page.print", "page.downloadHint", "page.clipboardWrite", "page.passwordSubmit",
        "readmode.updatePrefs", "readmode.exited" -> BridgePermissions.PAGE_HELPERS
        else -> null
    }

    private fun buildHomeSnapshotJson(snapshot: BridgeMemorySnapshot, isIncognito: Boolean): String {
        val bookmarksArray = JSONArray()
        snapshot.bookmarks.forEach { item ->
            bookmarksArray.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("url", item.url)
                }
            )
        }
        val color = NipponThemeColors.byId(snapshot.themeColorId)
        val themeObj = JSONObject().apply {
            put("id", color.id)
            put("lightPrimary", color.lightPrimaryCss)
            put("darkPrimary", color.darkPrimaryCss)
            put("lightContainer", color.lightContainerCss)
            put("darkContainer", color.darkContainerCss)
            put("lightOnContainer", color.lightOnContainerCss)
            put("darkOnContainer", color.darkOnContainerCss)
            put("paperLight", color.paperLightCss)
            put("cardLight", color.cardLightCss)
        }
        return JSONObject().apply {
            put("appVersion", snapshot.appVersion)
            put("engineHost", snapshot.engineHost)
            put("isIncognito", isIncognito)
            put("bookmarks", bookmarksArray)
            put("theme", themeObj)
        }.toString()
    }

    private fun parseJsonObject(raw: String?): JSONObject? {
        if (raw.isNullOrBlank()) return null
        return runCatching { JSONObject(raw) }.getOrNull()
    }

    companion object {
        private val VALID_READ_MODE_THEMES = setOf("paper", "sepia", "night")
    }
}
