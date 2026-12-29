package io.github.daisukikaffuchino.hoshimi.shell

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.http.SslError
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.format.Formatter
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.View
import android.webkit.SslErrorHandler
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.adblock.AdBlockManager
import io.github.daisukikaffuchino.hoshimi.data.db.entity.PasswordEntryEntity
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot
import io.github.daisukikaffuchino.hoshimi.databinding.DialogDownloadConfirmBinding
import io.github.daisukikaffuchino.hoshimi.databinding.DialogSslWarningBinding
import io.github.daisukikaffuchino.hoshimi.databinding.DialogTranslatePageBinding
import io.github.daisukikaffuchino.hoshimi.download.ChunkPlanner
import io.github.daisukikaffuchino.hoshimi.download.DownloadCoordinator
import io.github.daisukikaffuchino.hoshimi.download.ExternalDownloaderDispatcher
import io.github.daisukikaffuchino.hoshimi.download.MediaSniffer
import io.github.daisukikaffuchino.hoshimi.events.BrowserEventBus
import io.github.daisukikaffuchino.hoshimi.events.BrowserTransientEvent
import io.github.daisukikaffuchino.hoshimi.internal.InternalPageRoutes
import io.github.daisukikaffuchino.hoshimi.routing.isHttpOrHttpsUrl
import io.github.daisukikaffuchino.hoshimi.pass.DeviceAuthHelper
import io.github.daisukikaffuchino.hoshimi.pass.PasswordVaultRepository
import io.github.daisukikaffuchino.hoshimi.settings.SettingsActivity
import io.github.daisukikaffuchino.hoshimi.data.model.SiteConfig
import io.github.daisukikaffuchino.hoshimi.site.SiteConfigRepository
import io.github.daisukikaffuchino.hoshimi.site.SiteSettingsResolver
import io.github.daisukikaffuchino.hoshimi.tabs.TabManager
import io.github.daisukikaffuchino.hoshimi.tools.ImageSearchEngine
import io.github.daisukikaffuchino.hoshimi.tools.PageToolsController
import io.github.daisukikaffuchino.hoshimi.tools.WebPageTranslator
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogChoices
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogInputs
import io.github.daisukikaffuchino.hoshimi.ui.SafeSystemLaunch
import io.github.daisukikaffuchino.hoshimi.ui.ThemeAttrColors
import io.github.daisukikaffuchino.hoshimi.webview.CertificateInfoFormatter
import io.github.daisukikaffuchino.hoshimi.webview.HoshimiWebView
import io.github.daisukikaffuchino.hoshimi.webview.SslErrorSessionStore
import io.github.daisukikaffuchino.hoshimi.webview.SslErrorSessionStore.SslSessionDecision
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Coordinates secondary browser dialogs and progressive page translation state on behalf of
 * [ShellActivity]: download confirmation, sniffed media picker, translation dialog/jobs,
 * free-select viewer, password autofill/save, image long-press/search, quick UA, and image mode.
 */
class ShellDialogsCoordinator(
    private val activity: FragmentActivity,
    private val preferences: BrowserPreferences,
    private val eventBus: BrowserEventBus,
    private val siteConfigRepository: SiteConfigRepository,
    private val adBlockManager: AdBlockManager,
    private val downloadCoordinator: DownloadCoordinator,
    private val externalDownloaderDispatcher: ExternalDownloaderDispatcher,
    private val mediaSniffer: MediaSniffer,
    private val pageToolsController: PageToolsController,
    private val webPageTranslator: WebPageTranslator,
    private val passwordVaultRepository: PasswordVaultRepository,
    private val sslErrorSessionStore: SslErrorSessionStore,
    private val tabManagerProvider: () -> TabManager,
    private val globalSettingsProvider: () -> BrowserSettingsSnapshot,
    private val onUpdateGlobalSettings: (BrowserSettingsSnapshot) -> Unit,
    private val currentPageUrlProvider: () -> String,
    private val currentExternalDomainProvider: () -> String?,
    private val onSyncActiveTabChrome: () -> Unit
) {
    private val translatedTabUrls = HashMap<String, String>()
    private var activeTranslationJob: Job? = null
    private val activeSslDialogs = mutableSetOf<Dialog>()

    fun isUrlTranslated(tabId: String?, url: String): Boolean =
        tabId != null && translatedTabUrls[tabId] == url

    fun clearTranslatedTab(tabId: String) {
        translatedTabUrls.remove(tabId)
    }

    fun showImageLoadModeDialog() {
        val settings = globalSettingsProvider()
        val options = listOf(
            activity.getString(R.string.image_mode_all),
            activity.getString(R.string.image_mode_none),
            activity.getString(R.string.image_mode_wifi_only)
        )
        val currentIdx = settings.imageLoadMode.coerceIn(0, 2)
        MaterialDialogChoices.showSingleChoice(
            context = activity,
            title = activity.getString(R.string.image_mode_dialog_title),
            options = options,
            selectedIndex = currentIdx,
            onSelected = { idx ->
                activity.lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        preferences.setImageLoadMode(idx)
                    }
                    onUpdateGlobalSettings(
                        globalSettingsProvider().copy(
                            imageLoadMode = idx,
                            loadImages = idx != BrowserSettingsSnapshot.IMAGE_MODE_NONE
                        )
                    )
                    tabManagerProvider().reapplySiteConfigToActiveTab(targetDomain = null, reload = true)
                    Toast.makeText(activity, options[idx], Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    fun showQuickUserAgentDialog() {
        val settings = globalSettingsProvider()
        val uaOptions = listOf(
            BrowserSettingsSnapshot.UA_DEFAULT to activity.getString(R.string.settings_ua_default),
            BrowserSettingsSnapshot.UA_ANDROID to activity.getString(R.string.settings_ua_android),
            BrowserSettingsSnapshot.UA_IPHONE to activity.getString(R.string.settings_ua_iphone),
            BrowserSettingsSnapshot.UA_DESKTOP to activity.getString(R.string.settings_ua_desktop),
            BrowserSettingsSnapshot.UA_CUSTOM to activity.getString(R.string.settings_ua_custom)
        )
        val currentIdx = uaOptions.indexOfFirst { it.first == settings.userAgentMode }.coerceAtLeast(0)
        MaterialDialogChoices.showSingleChoice(
            context = activity,
            titleRes = R.string.settings_ua_title,
            options = uaOptions.map { it.second },
            selectedIndex = currentIdx
        ) { which ->
            val chosen = uaOptions[which].first
            if (chosen == BrowserSettingsSnapshot.UA_CUSTOM) {
                val (field, input) = MaterialDialogInputs.createField(
                    context = activity,
                    hint = activity.getString(R.string.settings_ua_custom_hint),
                    initialValue = settings.customUserAgent
                )
                MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.settings_ua_title)
                    .setView(MaterialDialogInputs.createContainer(activity, field))
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        val value = input.text?.toString()?.trim().orEmpty()
                        applyQuickUserAgentChoice(
                            mode = if (value.isBlank()) BrowserSettingsSnapshot.UA_DEFAULT else BrowserSettingsSnapshot.UA_CUSTOM,
                            customUa = value
                        )
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            } else {
                applyQuickUserAgentChoice(mode = chosen, customUa = null)
            }
        }
    }

    private fun applyQuickUserAgentChoice(mode: String, customUa: String?) {
        val domain = currentExternalDomainProvider()
        activity.lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                if (customUa != null) {
                    preferences.setCustomUserAgent(customUa)
                }
                preferences.setUserAgentMode(mode)
            }
            if (domain != null) {
                val existing = siteConfigRepository.getOverrideSync(domain)
                if (existing != null && (existing.desktopMode != null || !existing.userAgent.isNullOrBlank())) {
                    siteConfigRepository.saveOverride(
                        domain,
                        existing.copy(desktopMode = null, userAgent = null)
                    )
                }
            }
            eventBus.emit(BrowserTransientEvent.GlobalSettingsUpdated)
            tabManagerProvider().reapplySiteConfigToActiveTab(reload = true)
        }
    }

    fun showTranslatePageDialog(wv: HoshimiWebView) {
        val tabId = tabManagerProvider().activeTab()?.id ?: return
        val url = currentPageUrlProvider()
        if (url.isBlank() || InternalPageRoutes.isInternalUrl(url)) {
            Toast.makeText(activity, R.string.page_tool_internal_unavailable_toast, Toast.LENGTH_SHORT).show()
            return
        }
        val settings = globalSettingsProvider()
        val domain = SiteSettingsResolver.extractDomain(url)
        val dialogBinding = DialogTranslatePageBinding.inflate(activity.layoutInflater)

        var selectedLangId = settings.translateTargetLang
        var selectedProvider = settings.translateProvider
        var selectedMode = settings.translateDisplayMode
        var autoSiteEnabled = domain?.let {
            siteConfigRepository.resolveForUrl(url, settings).autoTranslate
        } ?: false
        val caiyunToken = settings.caiyunTranslateToken

        fun providerLabel(provider: String): String = when (provider) {
            BrowserSettingsSnapshot.TRANSLATE_PROVIDER_CAIYUN ->
                activity.getString(R.string.translate_provider_caiyun)
            BrowserSettingsSnapshot.TRANSLATE_PROVIDER_GOOGLE ->
                activity.getString(R.string.translate_provider_google)
            else ->
                activity.getString(R.string.translate_provider_microsoft)
        }

        fun modeLabel(mode: Int): String =
            if (mode == BrowserSettingsSnapshot.TRANSLATE_MODE_BILINGUAL) {
                activity.getString(R.string.translate_mode_bilingual)
            } else {
                activity.getString(R.string.translate_mode_only)
            }

        fun syncLabels() {
            dialogBinding.translateLangValue.text = WebPageTranslator.findLanguage(selectedLangId).label
            dialogBinding.translateModeValue.text = modeLabel(selectedMode)
            dialogBinding.translateProviderValue.text = providerLabel(selectedProvider)
            dialogBinding.translateAutoSiteCheckbox.isChecked = autoSiteEnabled
            dialogBinding.translateAutoSiteRow.isEnabled = domain != null
            dialogBinding.translateAutoSiteRow.alpha = if (domain != null) 1.0f else 0.42f
        }
        syncLabels()

        var probeJob: Job? = null
        var dismissed = false
        fun runConnectivityProbe() {
            probeJob?.cancel()
            val targetProvider = selectedProvider
            if (targetProvider == BrowserSettingsSnapshot.TRANSLATE_PROVIDER_CAIYUN && caiyunToken.isBlank()) {
                dialogBinding.translateProviderLoading.visibility = View.GONE
                dialogBinding.translateProviderStatusButton.visibility = View.VISIBLE
                dialogBinding.translateProviderStatusButton.setImageResource(R.drawable.ic_sym_warning)
                dialogBinding.translateProviderStatusButton.imageTintList =
                    ColorStateList.valueOf(ContextCompat.getColor(activity, R.color.md_theme_error))
                dialogBinding.translateProviderStatusButton.contentDescription =
                    activity.getString(R.string.translate_caiyun_token_missing)
                return
            }
            dialogBinding.translateProviderLoading.visibility = View.VISIBLE
            dialogBinding.translateProviderStatusButton.visibility = View.GONE
            dialogBinding.translateProviderStatusButton.contentDescription =
                activity.getString(R.string.translate_provider_testing)
            probeJob = activity.lifecycleScope.launch {
                val ok = webPageTranslator.testProviderConnectivity(targetProvider, caiyunToken)
                if (dismissed || targetProvider != selectedProvider) return@launch
                dialogBinding.translateProviderLoading.visibility = View.GONE
                dialogBinding.translateProviderStatusButton.visibility = View.VISIBLE
                if (ok) {
                    dialogBinding.translateProviderStatusButton.setImageResource(R.drawable.ic_sym_check_circle)
                    dialogBinding.translateProviderStatusButton.imageTintList =
                        ColorStateList.valueOf(ThemeAttrColors.primary(activity))
                    dialogBinding.translateProviderStatusButton.contentDescription =
                        activity.getString(R.string.translate_provider_ok)
                } else {
                    dialogBinding.translateProviderStatusButton.setImageResource(R.drawable.ic_sym_warning)
                    dialogBinding.translateProviderStatusButton.imageTintList =
                        ColorStateList.valueOf(ContextCompat.getColor(activity, R.color.md_theme_error))
                    dialogBinding.translateProviderStatusButton.contentDescription =
                        activity.getString(R.string.translate_provider_fail)
                }
            }
        }

        dialogBinding.translateLangRow.setOnClickListener {
            val langs = WebPageTranslator.SUPPORTED_LANGUAGES
            val idx = langs.indexOfFirst { it.id.equals(selectedLangId, ignoreCase = true) }.coerceAtLeast(0)
            MaterialDialogChoices.showSingleChoice(
                context = activity,
                titleRes = R.string.translate_target_language,
                options = langs.map { it.label },
                selectedIndex = idx
            ) { which ->
                selectedLangId = langs[which].id
                syncLabels()
            }
        }

        dialogBinding.translateModeRow.setOnClickListener {
            val options = listOf(
                activity.getString(R.string.translate_mode_only),
                activity.getString(R.string.translate_mode_bilingual)
            )
            MaterialDialogChoices.showSingleChoice(
                context = activity,
                titleRes = R.string.translate_display_mode,
                options = options,
                selectedIndex = selectedMode.coerceIn(0, 1)
            ) { which ->
                selectedMode = which
                syncLabels()
            }
        }

        dialogBinding.translateProviderRow.setOnClickListener {
            val providers = listOf(
                BrowserSettingsSnapshot.TRANSLATE_PROVIDER_MICROSOFT to activity.getString(R.string.translate_provider_microsoft),
                BrowserSettingsSnapshot.TRANSLATE_PROVIDER_CAIYUN to activity.getString(R.string.translate_provider_caiyun),
                BrowserSettingsSnapshot.TRANSLATE_PROVIDER_GOOGLE to activity.getString(R.string.translate_provider_google)
            )
            val idx = providers.indexOfFirst { it.first == selectedProvider }.coerceAtLeast(0)
            MaterialDialogChoices.showSingleChoice(
                context = activity,
                titleRes = R.string.translate_provider,
                options = providers.map { it.second },
                selectedIndex = idx
            ) { which ->
                val next = providers[which].first
                if (next != selectedProvider) {
                    selectedProvider = next
                    syncLabels()
                    runConnectivityProbe()
                }
            }
        }

        dialogBinding.translateProviderStatusButton.setOnClickListener {
            runConnectivityProbe()
        }

        dialogBinding.translateAutoSiteRow.setOnClickListener {
            if (domain == null) return@setOnClickListener
            autoSiteEnabled = !autoSiteEnabled
            dialogBinding.translateAutoSiteCheckbox.isChecked = autoSiteEnabled
        }

        val builder = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.translate_dialog_title)
            .setView(dialogBinding.root)
            .setPositiveButton(R.string.translate_action_translate) { _, _ ->
                if (selectedProvider == BrowserSettingsSnapshot.TRANSLATE_PROVIDER_CAIYUN && caiyunToken.isBlank()) {
                    MaterialAlertDialogBuilder(activity)
                        .setMessage(R.string.translate_caiyun_token_missing)
                        .setPositiveButton(R.string.translate_caiyun_go_settings) { _, _ ->
                            activity.startActivity(
                                SettingsActivity.createIntent(
                                    context = activity,
                                    highlightRowId = "caiyun_translate_token",
                                    category = SettingsActivity.SettingsCategory.TRANSLATION_SETTINGS
                                )
                            )
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                    return@setPositiveButton
                }
                if (selectedProvider == BrowserSettingsSnapshot.TRANSLATE_PROVIDER_CAIYUN &&
                    WebPageTranslator.caiyunTransType(selectedLangId) == null
                ) {
                    Toast.makeText(activity, R.string.translate_caiyun_lang_unsupported, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                activity.lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        preferences.setTranslateTargetLang(selectedLangId)
                        preferences.setTranslateProvider(selectedProvider)
                        preferences.setTranslateDisplayMode(selectedMode)
                    }
                    if (domain != null) {
                        val existing = siteConfigRepository.getOverrideSync(domain) ?: SiteConfig()
                        siteConfigRepository.saveOverride(
                            domain,
                            existing.copy(enabled = true, autoTranslate = autoSiteEnabled)
                        )
                    }
                    runProgressiveTranslation(
                        wv = wv,
                        tabId = tabId,
                        url = url,
                        targetLangId = selectedLangId,
                        provider = selectedProvider,
                        displayMode = selectedMode
                    )
                }
            }
            .setNegativeButton(android.R.string.cancel, null)

        if (translatedTabUrls[tabId] == url) {
            builder.setNeutralButton(R.string.translate_action_restore) { _, _ ->
                activeTranslationJob?.cancel()
                webPageTranslator.restoreOriginal(wv)
                translatedTabUrls.remove(tabId)
                Toast.makeText(activity, R.string.translate_restored_toast, Toast.LENGTH_SHORT).show()
            }
        }

        val dialog = builder.create()
        dialog.setOnDismissListener {
            dismissed = true
            probeJob?.cancel()
        }
        dialog.show()
        runConnectivityProbe()
    }

    fun runProgressiveTranslation(
        wv: HoshimiWebView,
        tabId: String,
        url: String,
        targetLangId: String,
        provider: String,
        displayMode: Int,
        silent: Boolean = false
    ) {
        activeTranslationJob?.cancel()
        val token = globalSettingsProvider().caiyunTranslateToken
        if (provider == BrowserSettingsSnapshot.TRANSLATE_PROVIDER_CAIYUN &&
            (token.isBlank() || WebPageTranslator.caiyunTransType(targetLangId) == null)
        ) {
            if (!silent) {
                Toast.makeText(
                    activity,
                    if (token.isBlank()) R.string.translate_caiyun_token_missing else R.string.translate_caiyun_lang_unsupported,
                    Toast.LENGTH_SHORT
                ).show()
            }
            return
        }
        val bilingual = displayMode == BrowserSettingsSnapshot.TRANSLATE_MODE_BILINGUAL
        if (!silent) {
            Toast.makeText(activity, R.string.translate_working_toast, Toast.LENGTH_SHORT).show()
        }
        webPageTranslator.collectNodesForTranslation(wv) { texts ->
            if (texts.isEmpty()) {
                if (!silent) {
                    Toast.makeText(activity, R.string.translate_nothing_toast, Toast.LENGTH_SHORT).show()
                }
                return@collectNodesForTranslation
            }
            activeTranslationJob = activity.lifecycleScope.launch {
                var idx = 0
                var consecutiveFailures = 0
                var succeededBatches = 0
                while (idx < texts.size) {
                    val end = minOf(idx + WebPageTranslator.BATCH_SIZE, texts.size)
                    val slice = texts.subList(idx, end)
                    val translated = webPageTranslator.translateChunk(slice, targetLangId, provider, token)
                    if (translated != null && translated.size == slice.size) {
                        webPageTranslator.applyBatch(wv, idx, translated, bilingual)
                        consecutiveFailures = 0
                        succeededBatches++
                    } else {
                        consecutiveFailures++
                        if (consecutiveFailures >= WebPageTranslator.MAX_CONSECUTIVE_FAILURES) {
                            Toast.makeText(activity, R.string.translate_paused_toast, Toast.LENGTH_SHORT).show()
                            return@launch
                        }
                    }
                    idx = end
                }
                if (succeededBatches > 0) {
                    translatedTabUrls[tabId] = url
                    if (!silent) {
                        Toast.makeText(activity, R.string.translate_done_toast, Toast.LENGTH_SHORT).show()
                    }
                } else if (!silent) {
                    Toast.makeText(activity, R.string.translate_failed_toast, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun showFreeSelectDialog(wv: HoshimiWebView) {
        pageToolsController.enableFreeSelect(wv) { extractedText ->
            val pad = (16 * activity.resources.displayMetrics.density).toInt()
            val textView = TextView(activity).apply {
                text = extractedText.ifBlank { activity.getString(R.string.readaloud_empty_toast) }
                setTextIsSelectable(true)
                textSize = 14f
                setPadding(pad, pad, pad, pad)
            }
            val scroll = ScrollView(activity).apply { addView(textView) }
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.free_select_title)
                .setView(scroll)
                .setPositiveButton(R.string.free_select_copy_all) { _, _ ->
                    val cm = activity.getSystemService(ClipboardManager::class.java)
                    cm?.setPrimaryClip(ClipData.newPlainText("Hoshimi Text", extractedText))
                    Toast.makeText(activity, R.string.pass_copied_toast, Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    fun triggerAutofillForCurrentSite() {
        val url = currentPageUrlProvider()
        val wv = tabManagerProvider().activeWebView() ?: return
        activity.lifecycleScope.launch {
            val entries = passwordVaultRepository.findForUrl(url)
            if (entries.isEmpty()) {
                Toast.makeText(activity, R.string.pass_no_saved_for_site, Toast.LENGTH_SHORT).show()
                return@launch
            }
            if (entries.size == 1) {
                authenticateAndAutofill(wv, entries.first())
            } else {
                val labels = entries.map { "${it.username} (${it.url})" }.toTypedArray()
                MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.tool_autofill_password)
                    .setItems(labels) { _, which ->
                        authenticateAndAutofill(wv, entries[which])
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
        }
    }

    private fun authenticateAndAutofill(wv: HoshimiWebView, entry: PasswordEntryEntity) {
        val expectedDomain = entry.url.trim().lowercase()
        DeviceAuthHelper.authenticate(
            activity = activity,
            title = activity.getString(R.string.pass_biometric_title),
            subtitle = "${entry.url} · ${entry.username}",
            onSuccess = {
                if (activity.isFinishing || activity.isDestroyed || wv.isDestroyedSafely) return@authenticate
                val liveDomain = SiteSettingsResolver.extractDomain(wv.url).orEmpty().lowercase()
                if (expectedDomain.isNotEmpty() && liveDomain != expectedDomain) {
                    Toast.makeText(activity, R.string.pass_decrypt_failed, Toast.LENGTH_SHORT).show()
                    return@authenticate
                }
                runCatching {
                    val plain = passwordVaultRepository.decryptPassword(entry)
                    val script = PasswordVaultRepository.buildAutofillScript(entry.username, plain)
                    wv.evaluateJavascript(script, null)
                    Toast.makeText(activity, R.string.pass_autofilled_toast, Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(activity, R.string.pass_decrypt_failed, Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    fun showSavePasswordForSiteDialog() {
        val host = currentExternalDomainProvider().orEmpty()
        val (hostField, hostInput) = MaterialDialogInputs.createField(
            context = activity,
            hint = "域名，例如 example.com",
            initialValue = host
        )
        val (userField, userInput) = MaterialDialogInputs.createField(
            context = activity,
            hint = "用户名 / 邮箱",
            topMarginDp = 12
        )
        val (passField, passInput) = MaterialDialogInputs.createField(
            context = activity,
            hint = "密码",
            isPassword = true,
            topMarginDp = 12
        )
        val box = MaterialDialogInputs.createContainer(activity, hostField, userField, passField)
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.tool_save_password)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val h = hostInput.text?.toString()?.trim().orEmpty()
                val u = userInput.text?.toString()?.trim().orEmpty()
                val p = passInput.text?.toString().orEmpty()
                if (h.isNotEmpty() && u.isNotEmpty() && p.isNotEmpty()) {
                    activity.lifecycleScope.launch {
                        passwordVaultRepository.saveCredential(h, u, p)
                        Toast.makeText(activity, R.string.pass_saved_toast, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    fun showImageLongPressDialog(imageUrl: String) {
        val options = arrayOf(
            activity.getString(R.string.img_action_save),
            activity.getString(R.string.img_action_view),
            activity.getString(R.string.img_action_copy_url),
            activity.getString(R.string.img_action_share),
            activity.getString(R.string.img_action_block),
            activity.getString(R.string.img_action_search)
        )
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.img_menu_title)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        val fileName = ChunkPlanner.resolveFileName(imageUrl, null, "image/*")
                        activity.lifecycleScope.launch {
                            downloadCoordinator.enqueue(
                                url = imageUrl,
                                suggestedName = fileName,
                                mimeType = "image/*",
                                headers = mapOf("Referer" to currentPageUrlProvider()).filterValues { it.isHttpOrHttpsUrl() }
                            )
                            Toast.makeText(
                                activity,
                                activity.getString(R.string.download_enqueued_toast, fileName),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                    1 -> {
                        val tabManager = tabManagerProvider()
                        val isIncognito = tabManager.activeTab()?.isIncognito == true
                        tabManager.openNewTab(
                            imageUrl,
                            isIncognito = isIncognito,
                            activate = true,
                            insertAfterActive = true
                        )
                        onSyncActiveTabChrome()
                    }
                    2 -> {
                        val cm = activity.getSystemService(ClipboardManager::class.java)
                        cm?.setPrimaryClip(ClipData.newPlainText("Image URL", imageUrl))
                        Toast.makeText(activity, R.string.pass_copied_toast, Toast.LENGTH_SHORT).show()
                    }
                    3 -> {
                        SafeSystemLaunch.shareTextSafely(activity, imageUrl, activity.getString(R.string.img_action_share))
                    }
                    4 -> {
                        activity.lifecycleScope.launch {
                            adBlockManager.addCustomRule(imageUrl, label = "Image block")
                            tabManagerProvider().activeWebView()?.reload()
                            Toast.makeText(activity, R.string.adblock_rule_saved_toast, Toast.LENGTH_SHORT).show()
                        }
                    }
                    5 -> showImageSearchEngineDialog(imageUrl)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showImageSearchEngineDialog(imageUrl: String) {
        val engines = ImageSearchEngine.entries
        val names = engines.map { it.displayName }.toTypedArray()
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.img_search_dialog_title)
            .setItems(names) { _, which ->
                val searchUrl = engines[which].buildSearchUrl(imageUrl)
                val tabManager = tabManagerProvider()
                val isIncognito = tabManager.activeTab()?.isIncognito == true
                tabManager.openNewTab(
                    searchUrl,
                    isIncognito = isIncognito,
                    activate = true,
                    insertAfterActive = true
                )
                onSyncActiveTabChrome()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    fun showDownloadChoiceDialog(
        url: String,
        fileName: String,
        mimeType: String,
        contentLength: Long,
        headers: Map<String, String>
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val externalApps = externalDownloaderDispatcher.discoverInstalled()
        val downloaderLabels = mutableListOf(activity.getString(R.string.download_dialog_builtin))
        externalApps.forEach { app ->
            downloaderLabels += app.displayName
        }
        var selectedDownloaderIdx = 0

        val dialogBinding = DialogDownloadConfirmBinding.inflate(activity.layoutInflater)
        dialogBinding.downloadFileNameInput.setText(fileName)
        val dotIdx = fileName.lastIndexOf('.')
        if (dotIdx > 0) {
            dialogBinding.downloadFileNameInput.setSelection(0, dotIdx)
        } else {
            dialogBinding.downloadFileNameInput.setSelection(fileName.length)
        }

        val sizeLabel = if (contentLength > 0L) {
            Formatter.formatShortFileSize(activity, contentLength)
        } else {
            activity.getString(R.string.download_field_size_unknown)
        }
        dialogBinding.downloadFileSizeText.text = activity.getString(R.string.download_field_size, sizeLabel)
        dialogBinding.downloadUrlText.text = url
        dialogBinding.downloadCopyUrlButton.setOnClickListener {
            val cm = activity.getSystemService(ClipboardManager::class.java)
            cm?.setPrimaryClip(ClipData.newPlainText("Download URL", url))
            Toast.makeText(activity, R.string.download_link_copied_toast, Toast.LENGTH_SHORT).show()
        }

        dialogBinding.downloadDownloaderValue.text = downloaderLabels[0]
        val hasExternal = externalApps.isNotEmpty()
        dialogBinding.downloadDownloaderRow.isClickable = hasExternal
        dialogBinding.downloadDownloaderRow.isFocusable = hasExternal
        dialogBinding.downloadDownloaderChevron.visibility = if (hasExternal) View.VISIBLE else View.GONE
        if (hasExternal) {
            dialogBinding.downloadDownloaderRow.setOnClickListener {
                MaterialDialogChoices.showSingleChoice(
                    context = activity,
                    title = activity.getString(R.string.download_field_downloader),
                    options = downloaderLabels,
                    selectedIndex = selectedDownloaderIdx,
                    onSelected = { idx ->
                        selectedDownloaderIdx = idx
                        dialogBinding.downloadDownloaderValue.text = downloaderLabels[idx]
                    }
                )
            }
        }

        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.download_dialog_title)
            .setView(dialogBinding.root)
            .setPositiveButton(R.string.download_action_start) { _, _ ->
                val chosenName = dialogBinding.downloadFileNameInput.text
                    ?.toString()
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: fileName
                if (selectedDownloaderIdx == 0) {
                    activity.lifecycleScope.launch {
                        downloadCoordinator.enqueue(
                            url = url,
                            suggestedName = chosenName,
                            mimeType = mimeType.ifBlank { null },
                            headers = headers
                        )
                        Toast.makeText(
                            activity,
                            activity.getString(R.string.download_enqueued_toast, chosenName),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                } else {
                    val chosenApp = externalApps[selectedDownloaderIdx - 1]
                    externalDownloaderDispatcher.dispatch(
                        activityContext = activity,
                        targetPackage = chosenApp.packageName,
                        url = url,
                        fileName = chosenName,
                        mimeType = mimeType.ifBlank { null },
                        headers = headers
                    )
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    fun showSniffedMediaDialog() {
        val tabId = tabManagerProvider().activeTab()?.id ?: return
        val items = mediaSniffer.getForTab(tabId)
        if (items.isEmpty()) return

        val labels = items.map { "[${it.extension.uppercase()}] ${it.url}" }.toTypedArray()
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.download_sniffed_dialog_title)
            .setItems(labels) { _, which ->
                val selected = items[which]
                val fileName = ChunkPlanner.resolveFileName(selected.url, null, selected.mediaType)
                showDownloadChoiceDialog(
                    url = selected.url,
                    fileName = fileName,
                    mimeType = selected.mediaType,
                    contentLength = -1L,
                    headers = mapOf("Referer" to currentPageUrlProvider()).filterValues { it.isHttpOrHttpsUrl() }
                )
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    fun handleSslError(
        view: HoshimiWebView,
        handler: SslErrorHandler,
        error: SslError
    ): Boolean {
        if (activity.isFinishing || activity.isDestroyed) {
            handler.cancel()
            return true
        }
        val errorHost = SslErrorSessionStore.extractHost(error.url)
        val pageHost = SslErrorSessionStore.extractHost(view.url)
        val host = errorHost.ifEmpty { pageHost }

        when (sslErrorSessionStore.getDecision(host)) {
            SslSessionDecision.PROCEED -> {
                handler.proceed()
                return true
            }
            SslSessionDecision.CANCEL -> {
                handler.cancel()
                return true
            }
            SslSessionDecision.NONE -> Unit
        }

        if (SslErrorSessionStore.shouldSilentlyCancelSubresource(errorHost, pageHost, error.primaryError)) {
            handler.cancel()
            return true
        }

        val errorMask = SslErrorSessionStore.computeErrorMask(error)
        if (sslErrorSessionStore.enqueuePending(host, errorMask, handler)) {
            return true
        }

        val dialogBinding = DialogSslWarningBinding.inflate(activity.layoutInflater)
        val reasonsText = SslErrorSessionStore.errorReasonResIds(error)
            .joinToString("\n") { "- ${activity.getString(it)}" }
        val displayHost = host.ifEmpty { activity.getString(R.string.ssl_warning_unknown_host) }
        val fullMessage = activity.getString(R.string.ssl_warning_message, displayHost, reasonsText)
        val cert = error.certificate

        if (cert != null) {
            val start = fullMessage.indexOf(reasonsText)
            val spannable = SpannableString(fullMessage)
            if (start >= 0) {
                val end = start + reasonsText.length
                val linkColor = ThemeAttrColors.toggleAccent(activity)
                val clickableSpan = object : ClickableSpan() {
                    override fun onClick(widget: View) {
                        val certDetails = CertificateInfoFormatter.format(activity, cert)
                        dialogBinding.sslWarningMessage.apply {
                            movementMethod = null
                            text = certDetails
                            setTextIsSelectable(true)
                            post {
                                val maxHeight = (activity.resources.displayMetrics.heightPixels * 0.45f).toInt()
                                if (height > maxHeight) {
                                    dialogBinding.sslWarningMessageScroll.layoutParams =
                                        dialogBinding.sslWarningMessageScroll.layoutParams.apply {
                                            this.height = maxHeight
                                        }
                                    dialogBinding.sslWarningMessageScroll.requestLayout()
                                }
                            }
                        }
                    }

                    override fun updateDrawState(ds: TextPaint) {
                        ds.color = linkColor
                        ds.isUnderlineText = true
                    }
                }
                spannable.setSpan(clickableSpan, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            dialogBinding.sslWarningMessage.text = spannable
            dialogBinding.sslWarningMessage.movementMethod = LinkMovementMethod.getInstance()
            dialogBinding.sslWarningMessage.highlightColor = Color.TRANSPARENT
        } else {
            dialogBinding.sslWarningMessage.text = fullMessage
        }

        dialogBinding.sslWarningRememberRow.setOnClickListener {
            dialogBinding.sslWarningRememberCheckbox.toggle()
        }

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.ssl_warning_title)
            .setView(dialogBinding.root)
            .setCancelable(false)
            .setNegativeButton(android.R.string.cancel) { _, _ ->
                if (dialogBinding.sslWarningRememberCheckbox.isChecked) {
                    sslErrorSessionStore.recordDecision(host, SslSessionDecision.CANCEL)
                }
                val handlers = sslErrorSessionStore.drainPending<SslErrorHandler>(host, errorMask)
                    .ifEmpty { listOf(handler) }
                handlers.forEach { runCatching { it.cancel() } }
            }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                if (dialogBinding.sslWarningRememberCheckbox.isChecked) {
                    sslErrorSessionStore.recordDecision(host, SslSessionDecision.PROCEED)
                }
                val handlers = sslErrorSessionStore.drainPending<SslErrorHandler>(host, errorMask)
                    .ifEmpty { listOf(handler) }
                handlers.forEach { runCatching { it.proceed() } }
            }
            .create()

        dialog.setCanceledOnTouchOutside(false)
        activeSslDialogs.add(dialog)
        dialog.setOnDismissListener { activeSslDialogs.remove(dialog) }
        dialog.show()
        return true
    }

    fun destroy() {
        activeTranslationJob?.cancel()
        activeTranslationJob = null
        val dialogsToDismiss = activeSslDialogs.toList()
        activeSslDialogs.clear()
        dialogsToDismiss.forEach { runCatching { it.dismiss() } }
        sslErrorSessionStore.drainAllPending<SslErrorHandler>()
            .forEach { runCatching { it.cancel() } }
    }
}
