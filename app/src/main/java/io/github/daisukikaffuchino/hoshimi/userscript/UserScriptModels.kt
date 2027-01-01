package io.github.daisukikaffuchino.hoshimi.userscript

import java.security.MessageDigest

object GmGrantFlags {
    const val GET_VALUE: Long = 1L shl 0
    const val SET_VALUE: Long = 1L shl 1
    const val DELETE_VALUE: Long = 1L shl 2
    const val LIST_VALUES: Long = 1L shl 3
    const val GET_VALUES: Long = 1L shl 4
    const val SET_VALUES: Long = 1L shl 5
    const val DELETE_VALUES: Long = 1L shl 6
    const val ADD_STYLE: Long = 1L shl 7
    const val ADD_ELEMENT: Long = 1L shl 8
    const val XML_HTTP_REQUEST: Long = 1L shl 9
    const val DOWNLOAD: Long = 1L shl 10
    const val OPEN_IN_TAB: Long = 1L shl 11
    const val SET_CLIPBOARD: Long = 1L shl 12
    const val NOTIFICATION: Long = 1L shl 13
    const val REGISTER_MENU_COMMAND: Long = 1L shl 14
    const val UNREGISTER_MENU_COMMAND: Long = 1L shl 15
    const val GET_RESOURCE_TEXT: Long = 1L shl 16
    const val GET_RESOURCE_URL: Long = 1L shl 17
    const val INFO: Long = 1L shl 18
    const val LOG: Long = 1L shl 19
    const val UNSAFE_WINDOW: Long = 1L shl 20

    const val ALL_STANDARD: Long =
        GET_VALUE or SET_VALUE or DELETE_VALUE or LIST_VALUES or
            GET_VALUES or SET_VALUES or DELETE_VALUES or
            ADD_STYLE or ADD_ELEMENT or XML_HTTP_REQUEST or DOWNLOAD or
            OPEN_IN_TAB or SET_CLIPBOARD or NOTIFICATION or
            REGISTER_MENU_COMMAND or UNREGISTER_MENU_COMMAND or
            GET_RESOURCE_TEXT or GET_RESOURCE_URL or INFO or LOG

    private val NAME_TO_FLAG = mapOf(
        "GM_getValue" to GET_VALUE,
        "GM.getValue" to GET_VALUE,
        "GM_setValue" to SET_VALUE,
        "GM.setValue" to SET_VALUE,
        "GM_deleteValue" to DELETE_VALUE,
        "GM.deleteValue" to DELETE_VALUE,
        "GM_listValues" to LIST_VALUES,
        "GM.listValues" to LIST_VALUES,
        "GM_getValues" to GET_VALUES,
        "GM.getValues" to GET_VALUES,
        "GM_setValues" to SET_VALUES,
        "GM.setValues" to SET_VALUES,
        "GM_deleteValues" to DELETE_VALUES,
        "GM.deleteValues" to DELETE_VALUES,
        "GM_addStyle" to ADD_STYLE,
        "GM.addStyle" to ADD_STYLE,
        "GM_addElement" to ADD_ELEMENT,
        "GM.addElement" to ADD_ELEMENT,
        "GM_xmlhttpRequest" to XML_HTTP_REQUEST,
        "GM.xmlHttpRequest" to XML_HTTP_REQUEST,
        "GM_download" to DOWNLOAD,
        "GM.download" to DOWNLOAD,
        "GM_openInTab" to OPEN_IN_TAB,
        "GM.openInTab" to OPEN_IN_TAB,
        "GM_setClipboard" to SET_CLIPBOARD,
        "GM.setClipboard" to SET_CLIPBOARD,
        "GM_notification" to NOTIFICATION,
        "GM.notification" to NOTIFICATION,
        "GM_registerMenuCommand" to REGISTER_MENU_COMMAND,
        "GM.registerMenuCommand" to REGISTER_MENU_COMMAND,
        "GM_unregisterMenuCommand" to UNREGISTER_MENU_COMMAND,
        "GM.unregisterMenuCommand" to UNREGISTER_MENU_COMMAND,
        "GM_getResourceText" to GET_RESOURCE_TEXT,
        "GM.getResourceText" to GET_RESOURCE_TEXT,
        "GM_getResourceURL" to GET_RESOURCE_URL,
        "GM.getResourceUrl" to GET_RESOURCE_URL,
        "GM_info" to INFO,
        "GM.info" to INFO,
        "GM_log" to LOG,
        "unsafeWindow" to UNSAFE_WINDOW
    )

    fun parseGrants(grantTokens: List<String>): Long {
        if (grantTokens.isEmpty()) {
            // Legacy scripts with no @grant receive standard storage/style/log/info permissions.
            return INFO or LOG or ADD_STYLE or ADD_ELEMENT or GET_VALUE or SET_VALUE or
                DELETE_VALUE or LIST_VALUES or REGISTER_MENU_COMMAND or UNREGISTER_MENU_COMMAND
        }
        var mask = INFO or LOG
        for (raw in grantTokens) {
            val token = raw.trim()
            if (token.equals("none", ignoreCase = true)) {
                return INFO or LOG
            }
            NAME_TO_FLAG[token]?.let { mask = mask or it }
        }
        return mask
    }

    fun describeGrants(mask: Long): List<String> {
        val labels = mutableListOf<String>()
        if ((mask and (GET_VALUE or SET_VALUE or DELETE_VALUE or LIST_VALUES or GET_VALUES or SET_VALUES or DELETE_VALUES)) != 0L) {
            labels += "本地存储 (GM_getValue / setValue)"
        }
        if ((mask and (ADD_STYLE or ADD_ELEMENT)) != 0L) {
            labels += "页面样式与 DOM 注入 (GM_addStyle / addElement)"
        }
        if ((mask and XML_HTTP_REQUEST) != 0L) {
            labels += "跨域网络请求 (GM_xmlhttpRequest)"
        }
        if ((mask and DOWNLOAD) != 0L) {
            labels += "触发文件下载 (GM_download)"
        }
        if ((mask and OPEN_IN_TAB) != 0L) {
            labels += "打开新标签页 (GM_openInTab)"
        }
        if ((mask and SET_CLIPBOARD) != 0L) {
            labels += "写入系统剪贴板 (GM_setClipboard)"
        }
        if ((mask and NOTIFICATION) != 0L) {
            labels += "发送通知提示 (GM_notification)"
        }
        if ((mask and (REGISTER_MENU_COMMAND or UNREGISTER_MENU_COMMAND)) != 0L) {
            labels += "注册菜单命令 (GM_registerMenuCommand)"
        }
        if ((mask and (GET_RESOURCE_TEXT or GET_RESOURCE_URL)) != 0L) {
            labels += "读取外部资源 (GM_getResource*)"
        }
        return labels
    }
}

object ScriptRunAt {
    const val DOCUMENT_END = 0
    const val DOCUMENT_START = 1
    const val DOCUMENT_IDLE = 2

    fun fromHeader(raw: String?): Int = when (raw?.trim()?.lowercase()) {
        "document-start" -> DOCUMENT_START
        "document-idle" -> DOCUMENT_IDLE
        else -> DOCUMENT_END
    }

    fun label(value: Int): String = when (value) {
        DOCUMENT_START -> "document-start"
        DOCUMENT_IDLE -> "document-idle"
        else -> "document-end"
    }
}

data class ParsedUserScript(
    val scriptId: String,
    val name: String,
    val namespace: String,
    val version: String,
    val description: String,
    val matches: List<String>,
    val excludeMatches: List<String>,
    val includes: List<String>,
    val excludes: List<String>,
    val runAt: Int,
    val grants: List<String>,
    val grantMask: Long,
    val requires: List<String>,
    val resources: Map<String, String>,
    val iconUrl: String?,
    val homepageUrl: String?,
    val supportUrl: String?,
    val downloadUrl: String?,
    val updateUrl: String? = null,
    val noFrames: Boolean,
    val rawSource: String
)

object UserScriptHeaderParser {

    private val HEADER_START = Regex("""^\s*//\s*==UserScript==\s*$""")
    private val HEADER_END = Regex("""^\s*//\s*==/UserScript==\s*$""")
    private val META_LINE = Regex("""^\s*//\s*@([A-Za-z0-9_-]+)(?:\s+(.*))?$""")

    fun isUserScriptUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return path.endsWith(".user.js")
    }

    fun hasUserScriptHeader(source: String): Boolean =
        source.lineSequence().take(60).any { HEADER_START.matches(it) }

    fun parse(source: String, fallbackUrl: String? = null): ParsedUserScript? {
        var inHeader = false
        var foundHeader = false

        var name = ""
        var namespace = ""
        var version = "1.0.0"
        var description = ""
        var runAtRaw: String? = null
        var iconUrl: String? = null
        var homepageUrl: String? = null
        var supportUrl: String? = null
        var downloadUrl: String? = null
        var updateUrl: String? = null
        var noFrames = false

        val matches = mutableListOf<String>()
        val excludeMatches = mutableListOf<String>()
        val includes = mutableListOf<String>()
        val excludes = mutableListOf<String>()
        val grants = mutableListOf<String>()
        val requires = mutableListOf<String>()
        val resources = LinkedHashMap<String, String>()

        for (line in source.lineSequence()) {
            if (!inHeader) {
                if (HEADER_START.matches(line)) {
                    inHeader = true
                    foundHeader = true
                }
                continue
            }
            if (HEADER_END.matches(line)) {
                break
            }
            val m = META_LINE.matchEntire(line) ?: continue
            val key = m.groupValues[1].lowercase()
            val value = m.groupValues[2].trim()

            when (key) {
                "name" -> if (name.isEmpty() && value.isNotEmpty()) name = value
                "namespace" -> if (namespace.isEmpty() && value.isNotEmpty()) namespace = value
                "version" -> if (value.isNotEmpty()) version = value
                "description" -> if (description.isEmpty() && value.isNotEmpty()) description = value
                "match" -> if (value.isNotEmpty()) matches += value
                "exclude-match" -> if (value.isNotEmpty()) excludeMatches += value
                "include" -> if (value.isNotEmpty()) includes += value
                "exclude" -> if (value.isNotEmpty()) excludes += value
                "run-at" -> if (value.isNotEmpty()) runAtRaw = value
                "grant" -> if (value.isNotEmpty()) grants += value
                "require" -> if (value.isNotEmpty()) requires += value
                "resource" -> {
                    val splitIdx = value.indexOfAny(charArrayOf(' ', '\t'))
                    if (splitIdx > 0) {
                        val resName = value.substring(0, splitIdx).trim()
                        val resUrl = value.substring(splitIdx + 1).trim()
                        if (resName.isNotEmpty() && resUrl.isNotEmpty()) {
                            resources[resName] = resUrl
                        }
                    }
                }
                "icon", "iconurl", "defaulticon" -> if (iconUrl == null && value.isNotEmpty()) iconUrl = value
                "homepage", "homepageurl", "website" -> if (homepageUrl == null && value.isNotEmpty()) homepageUrl = value
                "supporturl" -> if (supportUrl == null && value.isNotEmpty()) supportUrl = value
                "downloadurl" -> if (downloadUrl == null && value.isNotEmpty()) downloadUrl = value
                "updateurl" -> if (updateUrl == null && value.isNotEmpty()) updateUrl = value
                "noframes" -> noFrames = true
            }
        }

        if (!foundHeader) return null
        val finalName = name.ifBlank {
            fallbackUrl?.substringBefore('?')?.substringAfterLast('/')?.removeSuffix(".user.js")
                ?.takeIf { it.isNotBlank() } ?: "Unnamed Script"
        }
        val finalNamespace = namespace.ifBlank { fallbackUrl ?: "hoshimi.local" }
        val effectiveMatches = if (matches.isEmpty() && includes.isEmpty()) listOf("*://*/*") else matches

        return ParsedUserScript(
            scriptId = computeScriptId(finalNamespace, finalName),
            name = finalName,
            namespace = finalNamespace,
            version = version,
            description = description,
            matches = effectiveMatches,
            excludeMatches = excludeMatches,
            includes = includes,
            excludes = excludes,
            runAt = ScriptRunAt.fromHeader(runAtRaw),
            grants = grants,
            grantMask = GmGrantFlags.parseGrants(grants),
            requires = requires,
            resources = resources,
            iconUrl = iconUrl,
            homepageUrl = homepageUrl,
            supportUrl = supportUrl,
            downloadUrl = downloadUrl ?: updateUrl ?: fallbackUrl,
            updateUrl = updateUrl ?: downloadUrl ?: fallbackUrl,
            noFrames = noFrames,
            rawSource = source
        )
    }

    fun computeScriptId(namespace: String, name: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$namespace\n$name".toByteArray(Charsets.UTF_8))
        val hex = StringBuilder(24)
        for (i in 0 until 12) {
            hex.append("%02x".format(digest[i].toInt() and 0xFF))
        }
        return "us_$hex"
    }
}

/**
 * Per-script user configuration overrides persisted in `scripts.user_overrides` without mutating
 * the original source header so "Reset" always restores original defaults cleanly.
 */
data class UserScriptOverrides(
    val runAtOverride: Int? = null,
    val matchesOverride: List<String>? = null,
    val excludesOverride: List<String>? = null
) {
    fun isEmpty(): Boolean =
        runAtOverride == null && matchesOverride == null && excludesOverride == null

    fun toJson(): String? {
        if (isEmpty()) return null
        val obj = org.json.JSONObject()
        runAtOverride?.let { obj.put("runAt", it) }
        matchesOverride?.let { list -> obj.put("matches", org.json.JSONArray(list)) }
        excludesOverride?.let { list -> obj.put("excludes", org.json.JSONArray(list)) }
        return obj.toString()
    }

    companion object {
        fun fromJson(raw: String?): UserScriptOverrides {
            if (raw.isNullOrBlank()) return UserScriptOverrides()
            return runCatching {
                val obj = org.json.JSONObject(raw)
                val runAt = if (obj.has("runAt") && !obj.isNull("runAt")) obj.optInt("runAt") else null
                val matches = if (obj.has("matches") && !obj.isNull("matches")) {
                    val arr = obj.optJSONArray("matches")
                    if (arr != null) List(arr.length()) { arr.optString(it, "").trim() }.filter { it.isNotEmpty() }
                    else null
                } else null
                val excludes = if (obj.has("excludes") && !obj.isNull("excludes")) {
                    val arr = obj.optJSONArray("excludes")
                    if (arr != null) List(arr.length()) { arr.optString(it, "").trim() }.filter { it.isNotEmpty() }
                    else null
                } else null
                UserScriptOverrides(runAtOverride = runAt, matchesOverride = matches, excludesOverride = excludes)
            }.getOrDefault(UserScriptOverrides())
        }
    }
}

/**
 * Compares UserScript version strings numerically segment-by-segment (e.g. `1.10.0 > 1.2`).
 */
object ScriptVersionComparator {

    fun compare(remoteRaw: String?, currentRaw: String?): Int {
        val remote = normalize(remoteRaw)
        val current = normalize(currentRaw)
        if (remote == current) return 0
        val (rCore, rPre) = splitPreRelease(remote)
        val (cCore, cPre) = splitPreRelease(current)
        val rParts = rCore.split('.').map { it.toLongOrNull() ?: -1L }
        val cParts = cCore.split('.').map { it.toLongOrNull() ?: -1L }
        if (rParts.none { it < 0L } && cParts.none { it < 0L }) {
            val maxLen = maxOf(rParts.size, cParts.size)
            for (i in 0 until maxLen) {
                val rv = rParts.getOrElse(i) { 0L }
                val cv = cParts.getOrElse(i) { 0L }
                if (rv != cv) return rv.compareTo(cv)
            }
            return when {
                rPre == null && cPre != null -> 1
                rPre != null && cPre == null -> -1
                rPre != null && cPre != null -> rPre.compareTo(cPre, ignoreCase = true)
                else -> 0
            }
        }
        return remote.compareTo(current, ignoreCase = true)
    }

    fun isNewer(remoteVersion: String?, currentVersion: String?): Boolean =
        compare(remoteVersion, currentVersion) > 0

    private fun normalize(raw: String?): String =
        raw?.trim()?.removePrefix("v")?.removePrefix("V")?.trim().orEmpty()

    private fun splitPreRelease(version: String): Pair<String, String?> {
        val noBuild = version.substringBefore('+')
        val dashIdx = noBuild.indexOf('-')
        return if (dashIdx >= 0) {
            noBuild.substring(0, dashIdx) to noBuild.substring(dashIdx + 1)
        } else {
            noBuild to null
        }
    }
}
