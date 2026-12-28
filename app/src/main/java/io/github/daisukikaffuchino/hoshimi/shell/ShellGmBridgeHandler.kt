package io.github.daisukikaffuchino.hoshimi.shell

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.util.Base64
import android.webkit.CookieManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.daisukikaffuchino.hoshimi.HoshimiApplication
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.bridge.BridgeGrant
import io.github.daisukikaffuchino.hoshimi.userscript.GmXhrRequest
import io.github.daisukikaffuchino.hoshimi.userscript.HoshimiGmBridgeListener
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot
import io.github.daisukikaffuchino.hoshimi.download.ChunkPlanner
import io.github.daisukikaffuchino.hoshimi.download.DownloadCoordinator
import io.github.daisukikaffuchino.hoshimi.routing.NavigationInputResolver
import io.github.daisukikaffuchino.hoshimi.tabs.TabManager
import io.github.daisukikaffuchino.hoshimi.userscript.GmGrantFlags
import io.github.daisukikaffuchino.hoshimi.userscript.ParsedUserScript
import io.github.daisukikaffuchino.hoshimi.userscript.RegisteredMenuCommand
import io.github.daisukikaffuchino.hoshimi.userscript.ScriptRunAt
import io.github.daisukikaffuchino.hoshimi.userscript.UserScriptManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InterruptedIOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Handles UserScript `GM_*` bridge callbacks, menu command dialogs, and `.user.js` install prompts
 * on behalf of [ShellActivity].
 */
class ShellGmBridgeHandler(
    private val activity: FragmentActivity,
    private val okHttpClient: OkHttpClient,
    private val userScriptManager: UserScriptManager,
    private val downloadCoordinator: DownloadCoordinator,
    private val tabManagerProvider: () -> TabManager,
    private val globalSettingsProvider: () -> BrowserSettingsSnapshot,
    private val onSyncActiveTabChrome: () -> Unit
) : HoshimiGmBridgeListener {

    private val activeGmXhrCalls = ConcurrentHashMap<String, Call>()

    @SuppressLint("RequiresFeature")
    override fun onGmXmlHttpRequest(grant: BridgeGrant, request: GmXhrRequest) {
        val tabManager = tabManagerProvider()
        val needsCookie = !request.anonymous &&
            request.headers.keys.none { it.equals("Cookie", ignoreCase = true) } &&
            (request.url.startsWith("http://", ignoreCase = true) || request.url.startsWith("https://", ignoreCase = true))

        activity.lifecycleScope.launch(Dispatchers.IO) {
            val isIncognito = tabManager.isTabIncognito(grant.tabId)
            val cachedUa = tabManager.userAgentForTab(grant.tabId)
            val (cookieManager, defaultUa) = if (needsCookie || cachedUa.isNullOrBlank()) {
                withContext(Dispatchers.Main) {
                    val targetView = tabManager.findWebViewByTabId(grant.tabId)
                    val resolvedUa = cachedUa?.takeIf { it.isNotBlank() }
                        ?: targetView?.settings?.userAgentString?.takeIf { it.isNotBlank() }
                    val cm = if (!needsCookie) {
                        null
                    } else {
                        runCatching {
                            if (targetView != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                                WebViewCompat.getProfile(targetView).cookieManager
                            } else if (isIncognito) {
                                tabManager.getIncognitoCookieManager()
                            } else {
                                CookieManager.getInstance()
                            }
                        }.getOrNull()
                    }
                    cm to resolvedUa
                }
            } else {
                null to cachedUa
            }
            val cookieHeader: String? = if (needsCookie && cookieManager != null) {
                runCatching { cookieManager.getCookie(request.url)?.takeIf { it.isNotBlank() } }.getOrNull()
            } else {
                null
            }

            val timeoutMs = request.timeoutMs.coerceIn(1_000L, 120_000L)
            val client = okHttpClient.newBuilder()
                .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .build()

            val callKey = "${grant.token}:${request.requestId}"
            var call: Call? = null
            try {
                if (!request.url.startsWith("http://", ignoreCase = true) &&
                    !request.url.startsWith("https://", ignoreCase = true)
                ) {
                    throw IllegalArgumentException("Unsupported GM_xmlhttpRequest URL scheme")
                }
                val reqBuilder = Request.Builder().url(request.url)
                var hasUa = false
                request.headers.forEach { (k, v) ->
                    if (k.isNotBlank() && v.isNotBlank()) {
                        if (k.equals("User-Agent", ignoreCase = true)) hasUa = true
                        reqBuilder.header(k, v)
                    }
                }
                if (!cookieHeader.isNullOrBlank()) {
                    reqBuilder.header("Cookie", cookieHeader)
                }
                if (!hasUa && !defaultUa.isNullOrBlank()) {
                    reqBuilder.header("User-Agent", defaultUa)
                }
                val method = request.method.uppercase()
                val body = if (method in setOf("POST", "PUT", "PATCH", "DELETE") && request.data != null) {
                    val contentType = request.headers.entries
                        .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
                        ?.value?.toMediaTypeOrNull()
                    request.data.toRequestBody(contentType)
                } else if (method in setOf("POST", "PUT", "PATCH")) {
                    ByteArray(0).toRequestBody(null)
                } else {
                    null
                }
                reqBuilder.method(method, body)
                call = client.newCall(reqBuilder.build())
                activeGmXhrCalls[callKey] = call

                call.execute().use { response ->
                    val rawOut = ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    var total = 0
                    val stream = response.body.byteStream()
                    while (true) {
                        val n = stream.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_GM_XHR_BYTES) {
                            throw IllegalStateException("Response exceeds 16 MB limit")
                        }
                        rawOut.write(buf, 0, n)
                    }
                    val rawBytes = rawOut.toByteArray()
                    val detectedMime = request.overrideMimeType
                        ?: response.header("Content-Type")?.substringBefore(';')?.trim()
                        ?: "text/plain"
                    val headersStr = buildString {
                        for (i in 0 until response.headers.size) {
                            append(response.headers.name(i)).append(": ").append(response.headers.value(i)).append("\r\n")
                        }
                    }
                    val isBinary = request.responseType == "arraybuffer" || request.responseType == "blob"
                    val respObj = JSONObject().apply {
                        put("status", response.code)
                        put("statusText", response.message)
                        put("finalUrl", response.request.url.toString())
                        put("readyState", 4)
                        put("responseHeaders", headersStr)
                        put("responseMimeType", detectedMime)
                        if (isBinary) {
                            put("responseBase64", Base64.encodeToString(rawBytes, Base64.NO_WRAP))
                            put("responseText", "")
                        } else {
                            val charset = runCatching {
                                response.body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
                            }.getOrDefault(Charsets.UTF_8)
                            val responseText = String(rawBytes, charset)
                            put("responseText", responseText)
                            put("response", responseText)
                        }
                    }
                    val envelope = JSONObject().apply {
                        put("event", "load")
                        put("response", respObj)
                    }.toString()
                    activity.runOnUiThread {
                        tabManagerProvider().deliverGmCallback(grant, "xhr", request.requestId, envelope)
                    }
                }
            } catch (t: Throwable) {
                val eventName = if (t is InterruptedIOException) "timeout" else "error"
                val envelope = JSONObject().apply {
                    put("event", eventName)
                    put(
                        "response",
                        JSONObject().apply {
                            put("status", 0)
                            put("statusText", t.message ?: t.javaClass.simpleName)
                            put("readyState", 4)
                        }
                    )
                }.toString()
                activity.runOnUiThread {
                    tabManagerProvider().deliverGmCallback(grant, "xhr", request.requestId, envelope)
                }
            } finally {
                activeGmXhrCalls.remove(callKey)
            }
        }
    }

    override fun onGmXmlHttpRequestAbort(grant: BridgeGrant, requestId: String) {
        activeGmXhrCalls.remove("${grant.token}:$requestId")?.cancel()
    }

    override fun onGmDownload(
        grant: BridgeGrant,
        url: String,
        fileName: String,
        headers: Map<String, String>
    ) {
        activity.lifecycleScope.launch {
            val resolvedName = fileName.ifBlank { ChunkPlanner.resolveFileName(url, null, null) }
            downloadCoordinator.enqueue(url = url, suggestedName = resolvedName, headers = headers)
            Toast.makeText(
                activity,
                activity.getString(R.string.download_enqueued_toast, resolvedName),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    override fun onGmOpenInTab(grant: BridgeGrant, url: String, active: Boolean) {
        activity.runOnUiThread {
            val resolved = NavigationInputResolver.resolveUserInput(
                url,
                globalSettingsProvider().defaultSearchEngineUrl
            )
            if (resolved.isNotEmpty()) {
                val tabManager = tabManagerProvider()
                val isIncognito = tabManager.activeTab()?.isIncognito == true
                tabManager.openNewTab(initialUrl = resolved, isIncognito = isIncognito, activate = active)
                if (active) onSyncActiveTabChrome()
            }
        }
    }

    override fun onGmSetClipboard(grant: BridgeGrant, text: String) {
        activity.runOnUiThread {
            val clipboard = activity.getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(ClipData.newPlainText("Hoshimi UserScript", text))
            Toast.makeText(activity, R.string.userscripts_clipboard_toast, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onGmNotification(grant: BridgeGrant, title: String, text: String) {
        activity.runOnUiThread {
            val notification = NotificationCompat.Builder(activity, HoshimiApplication.CHANNEL_ALERTS)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .build()
            runCatching {
                activity.getSystemService(NotificationManager::class.java)
                    ?.notify(title.hashCode() xor text.hashCode(), notification)
            }
        }
    }

    override fun onGmRegisterMenuCommand(grant: BridgeGrant, commandId: String, caption: String) {
        val scriptId = grant.scriptId ?: return
        val scriptName = userScriptManager.findLoadedScript(scriptId)?.entity?.name ?: "UserScript"
        userScriptManager.registerMenuCommand(
            tabId = grant.tabId,
            command = RegisteredMenuCommand(
                commandId = commandId,
                scriptId = scriptId,
                scriptName = scriptName,
                caption = caption,
                dispatchKey = grant.dispatchKey,
                token = grant.token
            )
        )
    }

    override fun onGmUnregisterMenuCommand(grant: BridgeGrant, commandId: String) {
        userScriptManager.unregisterMenuCommand(grant.tabId, commandId)
    }

    fun showScriptMenuCommandsDialog() {
        val tabManager = tabManagerProvider()
        val tabId = tabManager.activeTab()?.id ?: return
        val commands = userScriptManager.getMenuCommandsForTab(tabId)
        if (commands.isEmpty()) return
        val labels = commands.map { "${it.caption} (${it.scriptName})" }.toTypedArray()
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.userscripts_commands_dialog_title)
            .setItems(labels) { _, which ->
                tabManager.invokeGmMenuCommand(tabId, commands[which])
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    fun promptInstallUserScriptFromUrl(
        url: String,
        fallbackDownload: (() -> Unit)? = null
    ) {
        Toast.makeText(activity, R.string.userscripts_fetching_toast, Toast.LENGTH_SHORT).show()
        activity.lifecycleScope.launch {
            val parsed = userScriptManager.fetchAndParseFromUrl(url)
            if (parsed == null) {
                if (fallbackDownload != null) {
                    fallbackDownload()
                } else {
                    Toast.makeText(activity, R.string.userscripts_fetch_failed_toast, Toast.LENGTH_SHORT).show()
                }
                return@launch
            }
            showUserScriptInstallDialog(parsed, fallbackDownload)
        }
    }

    private fun showUserScriptInstallDialog(
        parsed: ParsedUserScript,
        fallbackDownload: (() -> Unit)?
    ) {
        val permissionsText = GmGrantFlags.describeGrants(parsed.grantMask)
            .takeIf { it.isNotEmpty() }
            ?.joinToString("\n• ", prefix = "• ")
            ?: activity.getString(R.string.userscripts_no_special_grants)
        val matchPreview = (parsed.matches + parsed.includes).take(5).joinToString("\n• ", prefix = "• ")

        val message = buildString {
            append("名称：").append(parsed.name).append(" (v").append(parsed.version).append(")\n")
            append("注入时机：").append(ScriptRunAt.label(parsed.runAt)).append("\n")
            if (parsed.description.isNotBlank()) {
                append("简介：").append(parsed.description).append("\n")
            }
            append("\n匹配站点：\n").append(matchPreview).append("\n")
            append("\n申请权限：\n").append(permissionsText)
        }

        val builder = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.userscripts_install_confirm_title)
            .setMessage(message)
            .setPositiveButton(R.string.userscripts_install_button) { _, _ ->
                activity.lifecycleScope.launch {
                    userScriptManager.installScript(parsed)
                    Toast.makeText(
                        activity,
                        activity.getString(R.string.userscripts_installed_toast, parsed.name),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)

        if (fallbackDownload != null) {
            builder.setNeutralButton(R.string.userscripts_download_only_button) { _, _ ->
                fallbackDownload()
            }
        }
        builder.show()
    }

    fun destroy() {
        activeGmXhrCalls.values.forEach { runCatching { it.cancel() } }
        activeGmXhrCalls.clear()
    }

    companion object {
        private const val MAX_GM_XHR_BYTES = 16 * 1024 * 1024
    }
}
