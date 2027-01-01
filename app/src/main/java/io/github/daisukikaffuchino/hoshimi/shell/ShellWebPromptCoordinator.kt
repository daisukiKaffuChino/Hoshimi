package io.github.daisukikaffuchino.hoshimi.shell

import android.Manifest
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.webkit.GeolocationPermissions
import android.webkit.HttpAuthHandler
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.bridge.BridgeGrant
import io.github.daisukikaffuchino.hoshimi.data.model.SiteConfig
import io.github.daisukikaffuchino.hoshimi.data.model.SitePermissionMode
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot
import io.github.daisukikaffuchino.hoshimi.events.BrowserEventBus
import io.github.daisukikaffuchino.hoshimi.events.BrowserTransientEvent
import io.github.daisukikaffuchino.hoshimi.internal.InternalPageRoutes
import io.github.daisukikaffuchino.hoshimi.pass.PasswordVaultRepository
import io.github.daisukikaffuchino.hoshimi.routing.isHttpOrHttpsUrl
import io.github.daisukikaffuchino.hoshimi.site.SiteConfigRepository
import io.github.daisukikaffuchino.hoshimi.site.SiteSettingsResolver
import io.github.daisukikaffuchino.hoshimi.tabs.TabManager
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogInputs
import io.github.daisukikaffuchino.hoshimi.webview.HoshimiWebView
import io.github.daisukikaffuchino.hoshimi.webview.JsDialogDecision
import io.github.daisukikaffuchino.hoshimi.webview.JsDialogGuard
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Coordinates interactive web prompts on behalf of [ShellActivity]:
 * - JavaScript modal dialogs (`alert`, `confirm`, `prompt`, `beforeunload`) with 1-minute mute guard
 * - HTTP Basic/Digest Auth dialogs
 * - Three-state site permission prompts (`location`, `camera`, `microphone`, `openApp`,
 *   `pageRedirection`, `clipboard`) with optional per-site persistence
 */
class ShellWebPromptCoordinator(
    private val activity: FragmentActivity,
    private val preferences: BrowserPreferences,
    private val passwordVaultRepository: PasswordVaultRepository,
    private val siteConfigRepository: SiteConfigRepository,
    private val globalSettingsProvider: () -> BrowserSettingsSnapshot,
    private val eventBus: BrowserEventBus,
    private val tabManagerProvider: () -> TabManager,
    private val promptBar: ShellWebPromptBar,
    private val requestRuntimePermissions: (
        permissions: Array<String>,
        onResult: (Map<String, Boolean>) -> Unit
    ) -> Unit
) {
    private val jsDialogGuard = JsDialogGuard()
    private val activePromptCleanups = LinkedHashSet<() -> Unit>()
    private val allowedOnceRedirects = HashSet<String>()
    private val recentBannerShownAtMs = HashMap<String, Long>()

    fun handleJsAlert(
        @Suppress("UNUSED_PARAMETER") view: HoshimiWebView,
        url: String,
        message: String,
        result: JsResult
    ): Boolean {
        val settled = AtomicBoolean(false)
        fun cancelOnce() {
            if (settled.compareAndSet(false, true)) runCatching { result.cancel() }
        }
        fun confirmOnce() {
            if (settled.compareAndSet(false, true)) runCatching { result.confirm() }
        }
        if (activity.isFinishing || activity.isDestroyed) {
            cancelOnce()
            return true
        }
        val key = originKey(url)
        val decision = jsDialogGuard.evaluate(key)
        if (decision == JsDialogDecision.AUTO_SUPPRESS) {
            cancelOnce()
            return true
        }
        val host = displayHost(url)
        val (contentView, muteBox) = buildMessageView(
            message = message,
            showMuteOption = decision == JsDialogDecision.SHOW_WITH_MUTE_OPTION
        )
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.js_dialog_title, host))
            .setView(contentView)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                if (muteBox?.isChecked == true) jsDialogGuard.muteOrigin(key)
                confirmOnce()
            }
            .setOnCancelListener { cancelOnce() }
            .create()
        showTrackedDialog(dialog) { cancelOnce() }
        return true
    }

    fun handleJsConfirm(
        @Suppress("UNUSED_PARAMETER") view: HoshimiWebView,
        url: String,
        message: String,
        result: JsResult
    ): Boolean {
        val settled = AtomicBoolean(false)
        fun cancelOnce() {
            if (settled.compareAndSet(false, true)) runCatching { result.cancel() }
        }
        fun confirmOnce() {
            if (settled.compareAndSet(false, true)) runCatching { result.confirm() }
        }
        if (activity.isFinishing || activity.isDestroyed) {
            cancelOnce()
            return true
        }
        val key = originKey(url)
        val decision = jsDialogGuard.evaluate(key)
        if (decision == JsDialogDecision.AUTO_SUPPRESS) {
            cancelOnce()
            return true
        }
        val host = displayHost(url)
        val (contentView, muteBox) = buildMessageView(
            message = message,
            showMuteOption = decision == JsDialogDecision.SHOW_WITH_MUTE_OPTION
        )
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.js_dialog_title, host))
            .setView(contentView)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                if (muteBox?.isChecked == true) jsDialogGuard.muteOrigin(key)
                confirmOnce()
            }
            .setNegativeButton(android.R.string.cancel) { _, _ ->
                if (muteBox?.isChecked == true) jsDialogGuard.muteOrigin(key)
                cancelOnce()
            }
            .setOnCancelListener { cancelOnce() }
            .create()
        showTrackedDialog(dialog) { cancelOnce() }
        return true
    }

    fun handleJsPrompt(
        @Suppress("UNUSED_PARAMETER") view: HoshimiWebView,
        url: String,
        message: String,
        defaultValue: String,
        result: JsPromptResult
    ): Boolean {
        val settled = AtomicBoolean(false)
        fun cancelOnce() {
            if (settled.compareAndSet(false, true)) runCatching { result.cancel() }
        }
        fun confirmOnce(value: String) {
            if (settled.compareAndSet(false, true)) runCatching { result.confirm(value) }
        }
        if (activity.isFinishing || activity.isDestroyed) {
            cancelOnce()
            return true
        }
        val key = originKey(url)
        val decision = jsDialogGuard.evaluate(key)
        if (decision == JsDialogDecision.AUTO_SUPPRESS) {
            cancelOnce()
            return true
        }
        val host = displayHost(url)
        val (inputLayout, inputEdit) = MaterialDialogInputs.createField(
            context = activity,
            hint = "",
            initialValue = defaultValue,
            topMarginDp = 12
        )
        val msgView = buildScrollableBodyView(message)
        val container = if (decision == JsDialogDecision.SHOW_WITH_MUTE_OPTION) {
            val muteBox = buildCheckBox(activity.getString(R.string.js_dialog_mute_one_minute), topMarginDp = 8)
            MaterialDialogInputs.createContainer(activity, msgView, inputLayout, muteBox) to muteBox
        } else {
            MaterialDialogInputs.createContainer(activity, msgView, inputLayout) to null
        }
        val (contentView, muteBox) = container
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.js_dialog_title, host))
            .setView(contentView)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                if (muteBox?.isChecked == true) jsDialogGuard.muteOrigin(key)
                confirmOnce(inputEdit.text?.toString().orEmpty())
            }
            .setNegativeButton(android.R.string.cancel) { _, _ ->
                if (muteBox?.isChecked == true) jsDialogGuard.muteOrigin(key)
                cancelOnce()
            }
            .setOnCancelListener { cancelOnce() }
            .create()
        showTrackedDialog(dialog) { cancelOnce() }
        return true
    }

    fun handleJsBeforeUnload(
        @Suppress("UNUSED_PARAMETER") view: HoshimiWebView,
        url: String,
        message: String,
        result: JsResult
    ): Boolean {
        val settled = AtomicBoolean(false)
        fun cancelOnce() {
            if (settled.compareAndSet(false, true)) runCatching { result.cancel() }
        }
        fun confirmOnce() {
            if (settled.compareAndSet(false, true)) runCatching { result.confirm() }
        }
        if (activity.isFinishing || activity.isDestroyed) {
            cancelOnce()
            return true
        }
        val displayMsg = message.ifBlank { displayHost(url) }
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.js_beforeunload_title)
            .setMessage(displayMsg)
            .setPositiveButton(R.string.js_beforeunload_leave) { _, _ -> confirmOnce() }
            .setNegativeButton(R.string.js_beforeunload_stay) { _, _ -> cancelOnce() }
            .setOnCancelListener { cancelOnce() }
            .create()
        showTrackedDialog(dialog) { cancelOnce() }
        return true
    }

    fun handleHttpAuth(
        @Suppress("UNUSED_PARAMETER") view: HoshimiWebView,
        handler: HttpAuthHandler,
        host: String,
        realm: String
    ): Boolean {
        val settled = AtomicBoolean(false)
        fun cancelOnce() {
            if (settled.compareAndSet(false, true)) runCatching { handler.cancel() }
        }
        fun proceedOnce(user: String, pass: String) {
            if (settled.compareAndSet(false, true)) runCatching { handler.proceed(user, pass) }
        }
        if (activity.isFinishing || activity.isDestroyed) {
            cancelOnce()
            return true
        }
        val safeHost = host.ifBlank { activity.getString(R.string.ssl_warning_unknown_host) }
        val message = if (realm.isNotBlank()) {
            activity.getString(R.string.http_auth_message_realm, safeHost, realm)
        } else {
            activity.getString(R.string.http_auth_message, safeHost)
        }
        val msgView = buildBodyTextView(message)
        val (userLayout, userInput) = MaterialDialogInputs.createField(
            context = activity,
            hint = activity.getString(R.string.http_auth_username_hint),
            topMarginDp = 12
        )
        val (passLayout, passInput) = MaterialDialogInputs.createField(
            context = activity,
            hint = activity.getString(R.string.http_auth_password_hint),
            isPassword = true,
            topMarginDp = 12
        )
        val container = MaterialDialogInputs.createContainer(activity, msgView, userLayout, passLayout)
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.http_auth_title)
            .setView(container)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                proceedOnce(
                    userInput.text?.toString().orEmpty(),
                    passInput.text?.toString().orEmpty()
                )
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> cancelOnce() }
            .setOnCancelListener { cancelOnce() }
            .create()
        showTrackedDialog(dialog) { cancelOnce() }
        return true
    }

    fun handleGeolocationRequest(
        origin: String?,
        callback: GeolocationPermissions.Callback,
        shouldPrompt: Boolean
    ): Boolean {
        val settled = AtomicBoolean(false)
        fun respond(allow: Boolean) {
            if (settled.compareAndSet(false, true)) {
                runCatching { callback.invoke(origin, allow, false) }
            }
        }
        if (activity.isFinishing || activity.isDestroyed) {
            respond(false)
            return true
        }
        val domain = SiteSettingsResolver.extractDomain(origin)
        fun grantWithRuntimeCheck() {
            val hasFine = hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)
            val hasCoarse = hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (hasFine || hasCoarse) {
                respond(true)
            } else {
                requestRuntimePermissions(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    )
                ) { results ->
                    val granted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                        results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
                    respond(granted)
                }
            }
        }
        if (!shouldPrompt) {
            grantWithRuntimeCheck()
            return true
        }
        val host = displayHost(origin.orEmpty())
        val (contentView, rememberBox) = buildMessageView(
            message = activity.getString(R.string.site_perm_request_location, host),
            showMuteOption = false,
            rememberLabel = if (domain != null) activity.getString(R.string.site_perm_remember) else null
        )
        var awaitingRuntimePerm = false
        val dialog = MaterialAlertDialogBuilder(activity)
            .setView(contentView)
            .setPositiveButton(R.string.site_perm_allow_btn) { _, _ ->
                if (rememberBox?.isChecked == true && domain != null) {
                    persistSitePermission(domain) { it.copy(enabled = true, location = SitePermissionMode.ALLOW) }
                }
                awaitingRuntimePerm = true
                grantWithRuntimeCheck()
            }
            .setNegativeButton(R.string.site_perm_deny_btn) { _, _ ->
                if (rememberBox?.isChecked == true && domain != null) {
                    persistSitePermission(domain) { it.copy(enabled = true, location = SitePermissionMode.BLOCK) }
                }
                respond(false)
            }
            .setOnCancelListener { respond(false) }
            .create()
        showTrackedDialog(
            dialog = dialog,
            onDismissCleanup = { if (!awaitingRuntimePerm) respond(false) },
            onForceCleanup = { respond(false) }
        )
        return true
    }

    fun handleMediaPermissionRequest(
        request: PermissionRequest,
        autoAllowResources: List<String>,
        askResources: List<String>
    ): Boolean {
        val settled = AtomicBoolean(false)
        fun grantResources(resources: List<String>) {
            if (!settled.compareAndSet(false, true)) return
            runCatching {
                if (resources.isNotEmpty()) {
                    request.grant(resources.toTypedArray())
                } else {
                    request.deny()
                }
            }
        }
        fun denyOnce() {
            if (!settled.compareAndSet(false, true)) return
            runCatching { request.deny() }
        }
        if (activity.isFinishing || activity.isDestroyed) {
            denyOnce()
            return true
        }
        val originStr = request.origin?.toString().orEmpty()
        val domain = SiteSettingsResolver.extractDomain(originStr)
        fun grantWithRuntimePermissions(requested: List<String>) {
            if (requested.isEmpty()) {
                denyOnce()
                return
            }
            val missing = LinkedHashSet<String>()
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE in requested && !hasPermission(Manifest.permission.CAMERA)) {
                missing.add(Manifest.permission.CAMERA)
            }
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE in requested && !hasPermission(Manifest.permission.RECORD_AUDIO)) {
                missing.add(Manifest.permission.RECORD_AUDIO)
            }
            if (missing.isEmpty()) {
                grantResources(requested)
            } else {
                requestRuntimePermissions(missing.toTypedArray()) { results ->
                    val allowed = requested.filter { res ->
                        when (res) {
                            PermissionRequest.RESOURCE_VIDEO_CAPTURE ->
                                hasPermission(Manifest.permission.CAMERA) || results[Manifest.permission.CAMERA] == true
                            PermissionRequest.RESOURCE_AUDIO_CAPTURE ->
                                hasPermission(Manifest.permission.RECORD_AUDIO) || results[Manifest.permission.RECORD_AUDIO] == true
                            else -> false
                        }
                    }
                    grantResources(allowed)
                }
            }
        }
        if (askResources.isEmpty()) {
            grantWithRuntimePermissions(autoAllowResources)
            return true
        }
        val wantsVideo = PermissionRequest.RESOURCE_VIDEO_CAPTURE in askResources
        val wantsAudio = PermissionRequest.RESOURCE_AUDIO_CAPTURE in askResources
        val host = displayHost(originStr)
        val promptRes = when {
            wantsVideo && wantsAudio -> R.string.site_perm_request_camera_mic
            wantsVideo -> R.string.site_perm_request_camera
            else -> R.string.site_perm_request_microphone
        }
        val (contentView, rememberBox) = buildMessageView(
            message = activity.getString(promptRes, host),
            showMuteOption = false,
            rememberLabel = if (domain != null) activity.getString(R.string.site_perm_remember) else null
        )
        var awaitingRuntimePerm = false
        val dialog = MaterialAlertDialogBuilder(activity)
            .setView(contentView)
            .setPositiveButton(R.string.site_perm_allow_btn) { _, _ ->
                if (rememberBox?.isChecked == true && domain != null) {
                    persistSitePermission(domain) { cfg ->
                        cfg.copy(
                            enabled = true,
                            camera = if (wantsVideo) SitePermissionMode.ALLOW else cfg.camera,
                            microphone = if (wantsAudio) SitePermissionMode.ALLOW else cfg.microphone
                        )
                    }
                }
                awaitingRuntimePerm = true
                grantWithRuntimePermissions(autoAllowResources + askResources)
            }
            .setNegativeButton(R.string.site_perm_deny_btn) { _, _ ->
                if (rememberBox?.isChecked == true && domain != null) {
                    persistSitePermission(domain) { cfg ->
                        cfg.copy(
                            enabled = true,
                            camera = if (wantsVideo) SitePermissionMode.BLOCK else cfg.camera,
                            microphone = if (wantsAudio) SitePermissionMode.BLOCK else cfg.microphone
                        )
                    }
                }
                awaitingRuntimePerm = true
                grantWithRuntimePermissions(autoAllowResources)
            }
            .setOnCancelListener {
                awaitingRuntimePerm = true
                grantWithRuntimePermissions(autoAllowResources)
            }
            .create()
        showTrackedDialog(
            dialog = dialog,
            onDismissCleanup = { if (!awaitingRuntimePerm) denyOnce() },
            onForceCleanup = { denyOnce() }
        )
        return true
    }

    fun handleExternalScheme(
        view: HoshimiWebView?,
        currentPageUrl: String,
        uri: Uri,
        isForMainFrame: Boolean,
        hasGesture: Boolean
    ): Boolean {
        val raw = uri.toString()
        val schemeLower = uri.scheme?.lowercase().orEmpty()
        val isIntentScheme = raw.startsWith("intent://", ignoreCase = true)
        val parsedIntent = if (isIntentScheme) {
            runCatching {
                Intent.parseUri(raw, Intent.URI_INTENT_SCHEME).apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    component = null
                    selector = null
                    removeFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                            Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                    )
                }
            }.getOrNull()?.takeUnless { intent ->
                val dataScheme = intent.data?.scheme?.lowercase()
                dataScheme == "file" || dataScheme == "content"
            }
        } else {
            Intent(Intent.ACTION_VIEW, uri).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
            }
        }
        if (parsedIntent == null) return true

        val fallbackUrl = parsedIntent.getStringExtra("browser_fallback_url")
            ?.trim()
            ?.takeIf { it.isHttpOrHttpsUrl() && !InternalPageRoutes.isInternalUrl(it) }
        val pm = activity.packageManager
        val resolvedInfo = runCatching {
            parsedIntent.resolveActivityInfo(pm, PackageManager.MATCH_DEFAULT_ONLY)
        }.getOrNull()

        fun launchOrFallback() {
            val launched = runCatching {
                activity.startActivity(parsedIntent)
                true
            }.getOrDefault(false)
            if (!launched) {
                if (fallbackUrl != null && view != null && !view.isDestroyedSafely) {
                    view.loadUrl(fallbackUrl)
                } else {
                    Toast.makeText(activity, R.string.site_perm_open_app_no_handler, Toast.LENGTH_SHORT).show()
                }
            }
        }

        val effective = siteConfigRepository.resolveForUrl(currentPageUrl, globalSettingsProvider())
        if (effective.openApp == SitePermissionMode.ALLOW) {
            launchOrFallback()
            return true
        }
        if (effective.openApp == SitePermissionMode.BLOCK) {
            return true
        }
        if (activity.isFinishing || activity.isDestroyed) {
            return true
        }
        // Silently ignore background iframe app-launch attempts without interrupting reading.
        if (!isForMainFrame && !hasGesture) {
            return true
        }
        if (schemeLower in STANDARD_QUERIED_SCHEMES && resolvedInfo == null) {
            if (fallbackUrl != null && view != null && !view.isDestroyedSafely) {
                view.loadUrl(fallbackUrl)
            }
            return true
        }
        val throttleKey = "openApp:${originKey(currentPageUrl)}:$schemeLower:${parsedIntent.`package`.orEmpty()}"
        if (!shouldShowBanner(throttleKey)) {
            return true
        }
        val appLabel = resolvedInfo?.takeUnless { it.packageName == "android" }
            ?.let { runCatching { it.loadLabel(pm)?.toString() }.getOrNull() }
            ?.takeIf { it.isNotBlank() }
        val message = if (appLabel != null) {
            activity.getString(R.string.site_perm_request_open_app, appLabel)
        } else {
            activity.getString(R.string.site_perm_request_open_app_generic)
        }
        promptBar.show(
            iconRes = R.drawable.ic_sym_open_in_new,
            message = message,
            actionLabel = activity.getString(android.R.string.ok),
            onAction = ::launchOrFallback,
            onActionLongClick = { showOpenAppDetailDialog(raw, ::launchOrFallback) }
        )
        return true
    }

    private fun showOpenAppDetailDialog(rawUrl: String, onOpen: () -> Unit) {
        if (activity.isFinishing || activity.isDestroyed) return
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.site_perm_open_app_detail_title)
            .setView(MaterialDialogInputs.createContainer(activity, buildScrollableBodyView(rawUrl)))
            .setPositiveButton(R.string.site_perm_open_app_action_open) { _, _ -> onOpen() }
            .setNeutralButton(R.string.link_action_copy_url) { _, _ -> copyToClipboard(rawUrl) }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        showTrackedDialog(dialog) {}
    }

    fun handleCrossOriginRedirect(
        view: HoshimiWebView,
        targetUri: Uri,
        sourceUrl: String
    ): Boolean {
        val targetUrl = targetUri.toString()
        val tokenKey = "${originKey(sourceUrl)}->$targetUrl"
        if (allowedOnceRedirects.remove(tokenKey)) {
            return false
        }
        if (activity.isFinishing || activity.isDestroyed) {
            return true
        }
        val targetHost = SiteSettingsResolver.extractDomain(targetUrl)
        val throttleKey = "redirect:${originKey(sourceUrl)}->${targetHost ?: targetUrl}"
        if (!shouldShowBanner(throttleKey)) {
            return true
        }
        val message = if (!targetHost.isNullOrBlank()) {
            activity.getString(R.string.site_perm_request_redirect, targetHost)
        } else {
            activity.getString(R.string.site_perm_request_redirect_generic)
        }
        promptBar.show(
            iconRes = R.drawable.ic_sym_open_in_new,
            message = message,
            actionLabel = activity.getString(R.string.site_perm_allow_once),
            onAction = {
                if (allowedOnceRedirects.size >= 32) allowedOnceRedirects.clear()
                allowedOnceRedirects.add(tokenKey)
                if (!view.isDestroyedSafely) {
                    view.loadUrl(targetUrl)
                }
            }
        )
        return true
    }

    fun handleClipboardWrite(grant: BridgeGrant, text: String) {
        if (activity.isFinishing || activity.isDestroyed || text.isEmpty()) return
        val tabManager = tabManagerProvider()
        if (tabManager.activeTab()?.id != grant.tabId) return
        val originUrl = tabManager.originForTab(grant.tabId)
            ?.takeIf { it.isNotBlank() }
            ?: return
        val effective = siteConfigRepository.resolveForUrl(originUrl, globalSettingsProvider())
        when (effective.clipboard) {
            SitePermissionMode.BLOCK -> return
            SitePermissionMode.ALLOW -> {
                copyToClipboard(text)
                return
            }
            SitePermissionMode.ASK -> Unit
        }
        val domain = SiteSettingsResolver.extractDomain(originUrl)
        val host = displayHost(originUrl)
        promptBar.show(
            iconRes = R.drawable.ic_sym_content_copy,
            message = activity.getString(R.string.site_perm_request_clipboard_short, host),
            actionLabel = activity.getString(R.string.site_perm_allow_btn),
            onAction = { copyToClipboard(text) },
            onActionLongClick = { showClipboardDetailDialog(originUrl, domain, host, text) }
        )
    }

    private fun showClipboardDetailDialog(
        originUrl: String,
        domain: String?,
        host: String,
        text: String
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val tabManager = tabManagerProvider()
        val preview = if (text.length > 120) text.take(120) + "…" else text
        val container = MaterialDialogInputs.createContainer(
            activity,
            buildScrollableBodyView(activity.getString(R.string.site_perm_clipboard_preview, preview))
        )
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.site_perm_request_clipboard_short, host))
            .setView(container)
            .setNegativeButton(android.R.string.cancel, null)
            .create()

        fun addActionRow(label: String, onClick: () -> Unit) {
            val density = activity.resources.displayMetrics.density
            val row = TextView(activity).apply {
                this.text = label
                setTextAppearance(R.style.TextAppearance_Hoshimi_BodyLarge)
                gravity = Gravity.CENTER_VERTICAL
                minHeight = (48 * density).toInt()
                setPadding(0, (8 * density).toInt(), 0, (8 * density).toInt())
                val outValue = TypedValue()
                if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true)) {
                    setBackgroundResource(outValue.resourceId)
                }
                setOnClickListener {
                    dialog.dismiss()
                    onClick()
                }
            }
            container.addView(
                row,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
        }

        addActionRow(activity.getString(R.string.site_perm_allow_btn)) {
            copyToClipboard(text)
        }
        if (domain != null) {
            addActionRow(activity.getString(R.string.site_perm_clipboard_always_allow)) {
                copyToClipboard(text)
                persistSitePermission(
                    domain = domain,
                    onPersisted = { tabManager.syncClipboardModeForActiveTab(originUrl) }
                ) { it.copy(enabled = true, clipboard = SitePermissionMode.ALLOW) }
            }
            addActionRow(activity.getString(R.string.site_perm_clipboard_always_block)) {
                persistSitePermission(
                    domain = domain,
                    onPersisted = { tabManager.syncClipboardModeForActiveTab(originUrl) }
                ) { it.copy(enabled = true, clipboard = SitePermissionMode.BLOCK) }
            }
        }
        showTrackedDialog(dialog) {}
    }

    fun handlePasswordSubmit(grant: BridgeGrant, username: String, password: String) {
        if (activity.isFinishing || activity.isDestroyed) return
        val tabManager = tabManagerProvider()
        if (tabManager.isTabIncognito(grant.tabId)) return
        if (tabManager.activeTab()?.id != grant.tabId) return
        val settings = globalSettingsProvider()
        if (!settings.promptSavePassword) return
        val cleanUser = username.trim()
        if (cleanUser.isEmpty() || password.isEmpty()) return
        val originUrl = tabManager.originForTab(grant.tabId)?.takeIf { it.isNotBlank() } ?: return
        val domain = SiteSettingsResolver.extractDomain(originUrl)?.lowercase() ?: return
        if (domain in settings.neverSavePasswordDomains) return

        val throttleKey = "pass:$domain:$cleanUser"
        if (!shouldShowBanner(throttleKey)) return

        activity.lifecycleScope.launch {
            val existing = passwordVaultRepository.findMatching(originUrl, cleanUser)
            if (existing != null) {
                val decrypted = runCatching { passwordVaultRepository.decryptPassword(existing) }.getOrNull()
                if (decrypted == password) return@launch
            }
            if (activity.isFinishing || activity.isDestroyed) return@launch
            if (tabManagerProvider().activeTab()?.id != grant.tabId) return@launch
            val isUpdate = existing != null
            val message = activity.getString(
                if (isUpdate) R.string.pass_prompt_update_message else R.string.pass_prompt_save_message,
                domain
            )
            val actionLabel = activity.getString(
                if (isUpdate) R.string.pass_action_update else R.string.pass_action_save
            )
            promptBar.show(
                iconRes = R.drawable.ic_sym_key,
                message = message,
                actionLabel = actionLabel,
                durationMs = PASSWORD_PROMPT_DURATION_MS,
                stickyAcrossNavigationMs = PASSWORD_PROMPT_STICKY_MS,
                onAction = {
                    persistCredential(originUrl, domain, cleanUser, password)
                },
                onActionLongClick = {
                    showPasswordSaveDetailDialog(originUrl, domain, cleanUser, password, isUpdate)
                }
            )
        }
    }

    private fun persistCredential(
        originUrl: String,
        domain: String,
        username: String,
        password: String
    ) {
        activity.lifecycleScope.launch {
            val updated = runCatching {
                passwordVaultRepository.saveCredential(
                    urlOrDomain = originUrl,
                    username = username,
                    plaintextPassword = password,
                    name = domain
                )
            }.getOrNull() ?: return@launch
            if (!activity.isFinishing && !activity.isDestroyed) {
                Toast.makeText(
                    activity,
                    if (updated) R.string.pass_updated_toast else R.string.pass_saved_toast,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun showPasswordSaveDetailDialog(
        originUrl: String,
        domain: String,
        initialUsername: String,
        password: String,
        isUpdate: Boolean
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val (userLayout, userInput) = MaterialDialogInputs.createField(
            context = activity,
            hint = activity.getString(R.string.http_auth_username_hint),
            initialValue = initialUsername
        )
        val container = MaterialDialogInputs.createContainer(activity, userLayout)
        val title = activity.getString(
            if (isUpdate) R.string.pass_prompt_update_message else R.string.pass_prompt_save_message,
            domain
        )
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setView(container)
            .setPositiveButton(if (isUpdate) R.string.pass_action_update else R.string.pass_action_save) { _, _ ->
                val chosenUser = userInput.text?.toString()?.trim().orEmpty().ifBlank { initialUsername }
                persistCredential(originUrl, domain, chosenUser, password)
            }
            .setNeutralButton(R.string.pass_action_never_site) { _, _ ->
                activity.lifecycleScope.launch {
                    preferences.addNeverSavePasswordDomain(domain)
                    tabManagerProvider().syncClipboardModeForActiveTab(originUrl)
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        Toast.makeText(
                            activity,
                            activity.getString(R.string.pass_never_save_added_toast, domain),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        showTrackedDialog(dialog) {}
    }

    fun dismissFloatingPrompt(force: Boolean = true) {
        if (force) {
            promptBar.dismiss(immediate = true)
        } else {
            promptBar.dismissIfNotSticky(immediate = true)
        }
    }

    fun cancelAllActivePrompts() {
        promptBar.dismiss(immediate = true)
        val cleanups = activePromptCleanups.toList()
        activePromptCleanups.clear()
        cleanups.forEach { it.invoke() }
        allowedOnceRedirects.clear()
        recentBannerShownAtMs.clear()
    }

    private fun shouldShowBanner(key: String): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (recentBannerShownAtMs.size >= 32) {
            recentBannerShownAtMs.entries.removeAll { now - it.value >= THROTTLE_WINDOW_MS }
        }
        val prev = recentBannerShownAtMs[key]
        if (prev != null && now - prev < THROTTLE_WINDOW_MS) {
            return false
        }
        recentBannerShownAtMs[key] = now
        return true
    }

    private fun showTrackedDialog(
        dialog: Dialog,
        onForceCleanup: () -> Unit = {},
        onDismissCleanup: () -> Unit
    ) {
        var cleaned = false
        val forceCleanup = {
            if (!cleaned) {
                cleaned = true
                runCatching { dialog.dismiss() }
                onForceCleanup()
            }
        }
        activePromptCleanups.add(forceCleanup)
        dialog.setOnDismissListener {
            activePromptCleanups.remove(forceCleanup)
            if (!cleaned) {
                cleaned = true
                onDismissCleanup()
            }
        }
        dialog.show()
    }

    private fun showTrackedDialog(
        dialog: Dialog,
        onCleanup: () -> Unit
    ) = showTrackedDialog(dialog = dialog, onForceCleanup = onCleanup, onDismissCleanup = onCleanup)

    private fun buildMessageView(
        message: String,
        showMuteOption: Boolean,
        rememberLabel: String? = null
    ): Pair<LinearLayout, MaterialCheckBox?> {
        val msgView = buildScrollableBodyView(message)
        val extraBox = when {
            showMuteOption -> buildCheckBox(activity.getString(R.string.js_dialog_mute_one_minute), topMarginDp = 12)
            !rememberLabel.isNullOrBlank() -> buildCheckBox(rememberLabel, topMarginDp = 12)
            else -> null
        }
        val container = if (extraBox != null) {
            MaterialDialogInputs.createContainer(activity, msgView, extraBox)
        } else {
            MaterialDialogInputs.createContainer(activity, msgView)
        }
        return container to extraBox
    }

    private fun buildScrollableBodyView(text: String): ScrollView {
        val maxHeight = (activity.resources.displayMetrics.heightPixels * 0.45f).toInt()
        return object : ScrollView(activity) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val capped = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED ||
                    MeasureSpec.getSize(heightMeasureSpec) > maxHeight
                ) {
                    MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST)
                } else {
                    heightMeasureSpec
                }
                super.onMeasure(widthMeasureSpec, capped)
            }
        }.apply {
            addView(buildBodyTextView(text))
        }
    }

    private fun buildBodyTextView(text: String): TextView = TextView(activity).apply {
        this.text = text
        setTextAppearance(R.style.TextAppearance_Hoshimi_BodyMedium)
    }

    private fun buildCheckBox(label: String, topMarginDp: Int): MaterialCheckBox =
        MaterialCheckBox(activity).apply {
            text = label
            val density = activity.resources.displayMetrics.density
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (topMarginDp * density).toInt()
            }
        }

    private fun copyToClipboard(text: String) {
        val cm = activity.getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(ClipData.newPlainText("Web Clipboard", text))
        Toast.makeText(activity, R.string.site_perm_clipboard_copied_toast, Toast.LENGTH_SHORT).show()
    }

    private fun persistSitePermission(
        domain: String,
        onPersisted: () -> Unit = {},
        transform: (SiteConfig) -> SiteConfig
    ) {
        activity.lifecycleScope.launch {
            siteConfigRepository.updateOverride(domain) { existing ->
                transform(existing ?: SiteConfig(enabled = true))
            }
            eventBus.emit(BrowserTransientEvent.SiteConfigUpdated(domain, requiresReload = false))
            onPersisted()
        }
    }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(activity, permission) == PackageManager.PERMISSION_GRANTED

    private fun originKey(rawUrl: String): String =
        SiteSettingsResolver.extractDomain(rawUrl) ?: rawUrl.trim().lowercase().ifEmpty { "unknown" }

    private fun displayHost(rawUrl: String): String =
        SiteSettingsResolver.extractDomain(rawUrl)
            ?: rawUrl.ifBlank { activity.getString(R.string.ssl_warning_unknown_host) }

    companion object {
        private const val THROTTLE_WINDOW_MS = 4_000L
        private const val PASSWORD_PROMPT_DURATION_MS = 8_000L
        private const val PASSWORD_PROMPT_STICKY_MS = 4_500L
        private val STANDARD_QUERIED_SCHEMES = setOf("tel", "mailto", "sms", "smsto", "geo", "market")
    }
}
