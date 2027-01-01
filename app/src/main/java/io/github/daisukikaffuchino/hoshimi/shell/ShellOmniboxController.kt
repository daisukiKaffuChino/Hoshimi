package io.github.daisukikaffuchino.hoshimi.shell

import android.content.ClipData
import android.content.ClipboardManager
import android.content.res.ColorStateList
import android.net.Uri
import android.net.http.SslCertificate
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.webkit.CookieManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.data.db.dao.BookmarkDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.HistoryDao
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot
import io.github.daisukikaffuchino.hoshimi.databinding.ActivityShellBinding
import io.github.daisukikaffuchino.hoshimi.internal.InternalPageRoutes
import io.github.daisukikaffuchino.hoshimi.library.LibraryActivity
import io.github.daisukikaffuchino.hoshimi.read.ReadModeController
import io.github.daisukikaffuchino.hoshimi.routing.NavigationInputResolver
import io.github.daisukikaffuchino.hoshimi.routing.SearchShortcutResolver
import io.github.daisukikaffuchino.hoshimi.routing.UrlHighlightFormatter
import io.github.daisukikaffuchino.hoshimi.scanner.QrCodeGenerator
import io.github.daisukikaffuchino.hoshimi.search.OmniboxSuggestion
import io.github.daisukikaffuchino.hoshimi.search.OmniboxSuggestionAdapter
import io.github.daisukikaffuchino.hoshimi.search.OmniboxSuggestionKind
import io.github.daisukikaffuchino.hoshimi.search.SearchHistoryStore
import io.github.daisukikaffuchino.hoshimi.search.SearchSuggestionService
import io.github.daisukikaffuchino.hoshimi.settings.SettingsActivity
import io.github.daisukikaffuchino.hoshimi.tabs.TabManager
import io.github.daisukikaffuchino.hoshimi.tools.WebImageToolsHelper
import io.github.daisukikaffuchino.hoshimi.ui.MotionTokens
import io.github.daisukikaffuchino.hoshimi.ui.ThemeAttrColors
import io.github.daisukikaffuchino.hoshimi.userscript.UserScriptManager
import io.github.daisukikaffuchino.hoshimi.userscript.UserScriptsActivity
import io.github.daisukikaffuchino.hoshimi.webview.CertificateInfoFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns the address bar display/editing modes, omnibox suggestion dropdown, and page-info panel
 * (history jump, QR code, TLS certificate, cookies, site settings, scripts, read-mode toggle).
 */
class ShellOmniboxController(
    private val activity: FragmentActivity,
    private val binding: ActivityShellBinding,
    private val bookmarkDao: BookmarkDao,
    private val historyDao: HistoryDao,
    private val searchSuggestionService: SearchSuggestionService,
    private val searchHistoryStore: SearchHistoryStore,
    private val webImageToolsHelper: WebImageToolsHelper,
    private val readModeController: ReadModeController,
    private val userScriptManager: UserScriptManager,
    private val tabManagerProvider: () -> TabManager,
    private val globalSettingsProvider: () -> BrowserSettingsSnapshot,
    private val currentPageUrlProvider: () -> String,
    private val currentExternalDomainProvider: () -> String?,
    private val isPageLoadingProvider: () -> Boolean,
    private val isIncognitoChromeActiveProvider: () -> Boolean,
    private val isFindBarOpenProvider: () -> Boolean,
    private val isFullscreenOrPipProvider: () -> Boolean,
    private val onNavigateTo: (String) -> Unit,
    private val onSyncActiveTabChrome: () -> Unit,
    private val onToggleReadMode: () -> Unit
) {
    private lateinit var omniboxAdapter: OmniboxSuggestionAdapter
    private var omniboxSuggestJob: Job? = null

    var isUpdatingAddressTextProgrammatically: Boolean = false
        private set

    var isPageInfoOpen: Boolean = false
        private set

    fun setup() {
        omniboxAdapter = OmniboxSuggestionAdapter(
            onSelect = { item ->
                clearAddressBarFocus()
                val tabManager = tabManagerProvider()
                val isIncognito = tabManager.activeTab()?.isIncognito == true
                when {
                    item.kind == OmniboxSuggestionKind.OPEN_TAB && item.tabId != null -> {
                        tabManager.activateTab(item.tabId)
                        onSyncActiveTabChrome()
                    }
                    item.kind == OmniboxSuggestionKind.SEARCH_HISTORY -> {
                        val resolved = NavigationInputResolver.formatSearchUrl(
                            item.title,
                            globalSettingsProvider().defaultSearchEngineUrl
                        )
                        if (!isIncognito) {
                            activity.lifecycleScope.launch { searchHistoryStore.record(item.title) }
                        }
                        if (resolved.isNotEmpty()) onNavigateTo(resolved)
                    }
                    else -> {
                        if (item.kind == OmniboxSuggestionKind.SEARCH && !isIncognito) {
                            val queryToSave = SearchShortcutResolver.parse(item.fillText)?.query ?: item.title
                            if (queryToSave.isNotBlank()) {
                                activity.lifecycleScope.launch { searchHistoryStore.record(queryToSave) }
                            }
                        }
                        val resolved = NavigationInputResolver.resolveUserInput(
                            item.targetUrl,
                            globalSettingsProvider().defaultSearchEngineUrl
                        )
                        if (resolved.isNotEmpty()) onNavigateTo(resolved)
                    }
                }
            },
            onFill = { item ->
                binding.addressInput.setText(item.fillText)
                binding.addressInput.setSelection(item.fillText.length)
                updateAddressBarIcons(currentPageUrlProvider())
                refreshOmniboxSuggestions(item.fillText)
            },
            onLongPress = { item ->
                if (item.kind == OmniboxSuggestionKind.SEARCH_HISTORY) {
                    MaterialAlertDialogBuilder(activity)
                        .setTitle(R.string.omnibox_remove_search_history_title)
                        .setMessage(activity.getString(R.string.omnibox_remove_search_history_msg, item.title))
                        .setPositiveButton(R.string.cd_delete_item) { _, _ ->
                            activity.lifecycleScope.launch {
                                searchHistoryStore.remove(item.title)
                                refreshOmniboxSuggestions(binding.addressInput.text?.toString().orEmpty())
                            }
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
            }
        )
        binding.omniboxRecyclerView.layoutManager = LinearLayoutManager(activity)
        binding.omniboxRecyclerView.adapter = omniboxAdapter
        binding.omniboxOverlay.setOnClickListener { clearAddressBarFocus() }

        binding.pageInfoOverlay.setOnClickListener { hidePageInfoPanel() }
        binding.pageInfoHistoryButton.setOnClickListener {
            val domain = currentExternalDomainProvider()
            hidePageInfoPanel()
            activity.startActivity(
                LibraryActivity.createIntent(
                    context = activity,
                    initialPage = LibraryActivity.PAGE_HISTORY,
                    initialHistoryQuery = domain
                )
            )
        }
        binding.pageInfoQrButton.setOnClickListener {
            val url = currentPageUrlProvider()
            val title = tabManagerProvider().activeWebView()?.title?.ifBlank { url } ?: url
            hidePageInfoPanel()
            showPageQrDialog(title, url)
        }
        binding.pageInfoCertAction.setOnClickListener {
            val cert = tabManagerProvider().activeWebView()?.certificate
            hidePageInfoPanel()
            showCertificateInfoDialog(cert)
        }
        binding.pageInfoCookiesAction.setOnClickListener {
            val url = currentPageUrlProvider()
            hidePageInfoPanel()
            showSiteCookiesDialog(url)
        }
        binding.pageInfoSiteSettingsAction.setOnClickListener {
            val domain = currentExternalDomainProvider() ?: return@setOnClickListener
            hidePageInfoPanel()
            activity.startActivity(SettingsActivity.createSiteSettingsIntent(activity, domain))
        }
        binding.pageInfoScriptsAction.setOnClickListener {
            val domain = currentExternalDomainProvider() ?: return@setOnClickListener
            val url = currentPageUrlProvider()
            hidePageInfoPanel()
            showSiteScriptsDialog(domain, url)
        }
        binding.pageInfoReadModeAction.setOnClickListener {
            hidePageInfoPanel()
            onToggleReadMode()
        }
        binding.addressReadModeButton.setOnClickListener {
            onToggleReadMode()
        }
    }

    fun setIncognitoStyle(isIncognito: Boolean) {
        if (::omniboxAdapter.isInitialized) {
            omniboxAdapter.setIncognitoStyle(isIncognito)
        }
    }

    fun focusAddressBarAndShowIme() {
        val isIncognito = isIncognitoChromeActiveProvider()
        binding.topBar.visibility = View.VISIBLE
        binding.topBar.setBackgroundColor(
            ContextCompat.getColor(
                activity,
                if (isIncognito) R.color.hoshimi_incognito_bg else R.color.md_theme_surfaceContainerLow
            )
        )
        binding.addressPill.visibility = View.VISIBLE
        binding.homeTopBar.visibility = View.GONE
        binding.topBarDivider.visibility = View.VISIBLE
        binding.addressInput.requestFocus()
        binding.addressInput.selectAll()
        binding.addressInput.post {
            WindowCompat.getInsetsController(activity.window, binding.addressInput)
                .show(WindowInsetsCompat.Type.ime())
        }
    }

    fun updateTopBarMode(url: String) {
        if (isFullscreenOrPipProvider()) {
            binding.topBar.visibility = View.GONE
            binding.topBarDivider.visibility = View.GONE
            return
        }
        val isIncognito = isIncognitoChromeActiveProvider()
        val isHomeIdle = InternalPageRoutes.isHomeUrl(url) &&
            !binding.addressInput.hasFocus() &&
            !isFindBarOpenProvider()
        binding.topBar.visibility = View.VISIBLE
        if (isHomeIdle) {
            binding.topBar.setBackgroundColor(
                ContextCompat.getColor(
                    activity,
                    if (isIncognito) R.color.hoshimi_incognito_bg else R.color.md_theme_surface
                )
            )
            binding.addressPill.visibility = View.GONE
            binding.homeTopBar.visibility = if (isIncognito) View.VISIBLE else View.GONE
            binding.homeIncognitoButton.visibility = if (isIncognito) View.VISIBLE else View.GONE
            binding.homeIncognitoButton.imageTintList = ColorStateList.valueOf(
                ContextCompat.getColor(activity, R.color.hoshimi_incognito_fg)
            )
            binding.topBarDivider.visibility = View.GONE
            binding.loadProgressBar.visibility = View.GONE
        } else {
            binding.topBar.setBackgroundColor(
                ContextCompat.getColor(
                    activity,
                    if (isIncognito) R.color.hoshimi_incognito_bg else R.color.md_theme_surfaceContainerLow
                )
            )
            binding.addressPill.visibility = View.VISIBLE
            binding.homeTopBar.visibility = View.GONE
            binding.homeIncognitoButton.visibility = View.GONE
            binding.topBarDivider.visibility = View.VISIBLE
        }
    }

    fun clearAddressBarFocus() {
        binding.addressInput.clearFocus()
        WindowCompat.getInsetsController(activity.window, binding.addressInput)
            .hide(WindowInsetsCompat.Type.ime())
    }

    fun setAddressInputTextProgrammatically(value: String) {
        if (binding.addressInput.text?.toString() == value) return
        isUpdatingAddressTextProgrammatically = true
        binding.addressInput.setText(value)
        isUpdatingAddressTextProgrammatically = false
    }

    fun updateAddressText(url: String) {
        if (!binding.addressInput.hasFocus()) {
            setAddressInputTextProgrammatically(computeIdleAddressDisplay(url))
        }
        updateAddressBarIcons(url)
        updateTopBarMode(url)
    }

    fun updateAddressBarIcons(url: String) {
        val isIncognito = isIncognitoChromeActiveProvider()
        val isEditing = binding.addressInput.hasFocus()
        val isInternal = InternalPageRoutes.isInternalUrl(url) || url.isBlank()
        val isHttps = !isEditing && !isInternal && url.startsWith("https://", ignoreCase = true)
        val isHttp = !isEditing && !isInternal && url.startsWith("http://", ignoreCase = true)

        binding.addressIncognitoIndicator.visibility =
            if (isIncognito && !isEditing) View.VISIBLE else View.GONE
        binding.addressIncognitoIndicator.imageTintList = ColorStateList.valueOf(
            ContextCompat.getColor(activity, R.color.hoshimi_incognito_accent)
        )

        when {
            isHttps -> {
                binding.securityButton.setImageResource(R.drawable.ic_sym_lock)
                binding.securityButton.imageTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(
                        activity,
                        if (isIncognito) R.color.hoshimi_incognito_https else R.color.md_theme_tertiary
                    )
                )
                binding.securityButton.contentDescription = activity.getString(R.string.security_https_desc)
                binding.securityButton.isClickable = true
                binding.securityButton.isFocusable = true
            }
            isHttp -> {
                binding.securityButton.setImageResource(R.drawable.ic_sym_shield_question)
                binding.securityButton.imageTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(
                        activity,
                        if (isIncognito) R.color.hoshimi_incognito_fg else R.color.md_theme_onSurface
                    )
                )
                binding.securityButton.contentDescription = activity.getString(R.string.security_http_desc)
                binding.securityButton.isClickable = true
                binding.securityButton.isFocusable = true
            }
            else -> {
                binding.securityButton.setImageResource(R.drawable.ic_sym_search)
                val tintColor = if (isIncognito) {
                    R.color.hoshimi_incognito_accent
                } else {
                    R.color.md_theme_onSurfaceVariant
                }
                binding.securityButton.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(activity, tintColor))
                binding.securityButton.contentDescription = activity.getString(R.string.address_bar_hint)
                binding.securityButton.isClickable = false
                binding.securityButton.isFocusable = false
            }
        }

        if (isEditing) {
            val hasText = !binding.addressInput.text.isNullOrEmpty()
            binding.addressReadModeButton.visibility = View.GONE
            binding.addressClearButton.visibility = if (hasText) View.VISIBLE else View.GONE
            binding.addressGoButton.visibility = View.VISIBLE
            binding.addressActionButton.visibility = View.GONE
        } else {
            val activeTabId = tabManagerProvider().activeTab()?.id
            val readActive = readModeController.isActive(activeTabId)
            val showReadMode = !isInternal && (readActive || readModeController.isReadable(activeTabId, url))
            binding.addressReadModeButton.visibility = if (showReadMode) View.VISIBLE else View.GONE
            if (showReadMode) {
                val readTint = when {
                    readActive && isIncognito -> ContextCompat.getColor(activity, R.color.hoshimi_incognito_link)
                    readActive -> ThemeAttrColors.toggleAccent(activity)
                    isIncognito -> ContextCompat.getColor(activity, R.color.hoshimi_incognito_accent)
                    else -> ContextCompat.getColor(activity, R.color.md_theme_onSurfaceVariant)
                }
                binding.addressReadModeButton.imageTintList = ColorStateList.valueOf(readTint)
                binding.addressReadModeButton.contentDescription = activity.getString(
                    if (readActive) R.string.page_info_exit_read_mode else R.string.cd_address_read_mode
                )
            }
            binding.addressClearButton.visibility = View.GONE
            binding.addressGoButton.visibility = View.GONE
            binding.addressActionButton.visibility = View.VISIBLE
            if (isPageLoadingProvider()) {
                binding.addressActionButton.setImageResource(R.drawable.ic_sym_close)
                binding.addressActionButton.contentDescription = activity.getString(R.string.cd_nav_stop)
            } else {
                binding.addressActionButton.setImageResource(R.drawable.ic_sym_refresh)
                binding.addressActionButton.contentDescription = activity.getString(R.string.cd_nav_reload)
            }
        }
    }

    fun showOmniboxOverlay() {
        MotionTokens.showTopSheet(binding.omniboxOverlay, binding.omniboxCard)
    }

    fun hideOmniboxOverlay() {
        omniboxSuggestJob?.cancel()
        omniboxSuggestJob = null
        MotionTokens.hideTopSheet(binding.omniboxOverlay, binding.omniboxCard)
    }

    fun showPageInfoPanel() {
        val url = currentPageUrlProvider()
        if (InternalPageRoutes.isInternalUrl(url)) return
        val tabManager = tabManagerProvider()
        val isIncognito = isIncognitoChromeActiveProvider()
        val title = tabManager.activeWebView()?.title?.trim()
            ?.takeIf { it.isNotEmpty() } ?: url
        binding.pageInfoTitle.text = title
        val mutedColor = ContextCompat.getColor(
            activity,
            if (isIncognito) R.color.hoshimi_incognito_accent else R.color.md_theme_onSurfaceVariant
        )
        binding.pageInfoUrl.setTextColor(mutedColor)
        val segments = UrlHighlightFormatter.parse(url)
        if (segments != null) {
            val schemeColor = ContextCompat.getColor(
                activity,
                if (segments.isHttps) {
                    if (isIncognito) R.color.hoshimi_incognito_https else R.color.md_theme_tertiary
                } else {
                    if (isIncognito) R.color.hoshimi_incognito_error else R.color.md_theme_error
                }
            )
            val hostColor = ContextCompat.getColor(
                activity,
                if (isIncognito) R.color.hoshimi_incognito_fg else R.color.md_theme_onSurface
            )
            val spannable = SpannableString(url).apply {
                setSpan(
                    ForegroundColorSpan(schemeColor),
                    segments.schemeRange.first,
                    segments.schemeRange.last + 1,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                setSpan(
                    ForegroundColorSpan(hostColor),
                    segments.hostRange.first,
                    segments.hostRange.last + 1,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                segments.tailRange?.let { tail ->
                    setSpan(
                        ForegroundColorSpan(mutedColor),
                        tail.first,
                        tail.last + 1,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
            }
            binding.pageInfoUrl.text = spannable
        } else {
            binding.pageInfoUrl.text = url
        }
        val tabId = tabManager.activeTab()?.id
        val webView = tabManager.activeWebView()
        binding.pageInfoReadModeAction.setText(
            if (readModeController.isActive(tabId)) {
                R.string.page_info_exit_read_mode
            } else {
                R.string.page_info_read_mode
            }
        )
        isPageInfoOpen = true
        MotionTokens.showTopSheet(binding.pageInfoOverlay, binding.pageInfoCard)
        if (tabId != null && webView != null) {
            readModeController.syncActiveState(tabId, webView) { active ->
                if (tabManagerProvider().activeTab()?.id == tabId && isPageInfoOpen) {
                    binding.pageInfoReadModeAction.setText(
                        if (active) {
                            R.string.page_info_exit_read_mode
                        } else {
                            R.string.page_info_read_mode
                        }
                    )
                }
            }
        }
    }

    fun hidePageInfoPanel() {
        if (!isPageInfoOpen && binding.pageInfoOverlay.visibility != View.VISIBLE) return
        isPageInfoOpen = false
        MotionTokens.hideTopSheet(binding.pageInfoOverlay, binding.pageInfoCard)
    }

    fun refreshOmniboxSuggestions(rawQuery: String) {
        omniboxSuggestJob?.cancel()
        val query = rawQuery.trim()
        val lower = query.lowercase()
        val tabManager = tabManagerProvider()
        val openTabsSnapshot = tabManager.uiState.value.tabs
        val settings = globalSettingsProvider()
        val searchTemplate = settings.defaultSearchEngineUrl

        val appContext = activity.applicationContext
        omniboxSuggestJob = activity.lifecycleScope.launch {
            if (query.isNotEmpty()) delay(120L)
            val result = withContext(Dispatchers.IO) {
                val list = ArrayList<OmniboxSuggestion>()
                val seenKeys = HashSet<String>()

                if (query.isNotEmpty()) {
                    SearchShortcutResolver.parse(query)?.let { match ->
                        list += OmniboxSuggestion(
                            id = "shortcut_${match.shortcut.keyword}_${match.query}",
                            kind = OmniboxSuggestionKind.SEARCH,
                            title = appContext.getString(
                                R.string.omnibox_shortcut_search_format,
                                match.shortcut.engineName,
                                match.query
                            ),
                            subtitle = "",
                            targetUrl = match.resolvedUrl,
                            fillText = query
                        )
                    }
                }

                val activeIsIncognito = tabManager.activeTab()?.isIncognito == true
                if ((settings.searchSuggestionsMask and BrowserSettingsSnapshot.SUGGEST_HISTORY) != 0) {
                    val searchEntries = searchHistoryStore.search(query, limit = 4)
                    searchEntries.forEach { sh ->
                        if (seenKeys.add("sh:${sh.query.lowercase()}")) {
                            list += OmniboxSuggestion(
                                id = "sh_${sh.query}",
                                kind = OmniboxSuggestionKind.SEARCH_HISTORY,
                                title = sh.query,
                                subtitle = "",
                                targetUrl = sh.query,
                                fillText = sh.query
                            )
                        }
                    }
                }
                if ((settings.searchSuggestionsMask and BrowserSettingsSnapshot.SUGGEST_TABS) != 0) {
                    openTabsSnapshot
                        .filter { tab ->
                            (!tab.isIncognito || activeIsIncognito) &&
                                !InternalPageRoutes.isInternalUrl(tab.url) &&
                                (query.isEmpty() ||
                                    tab.title.lowercase().contains(lower) ||
                                    tab.url.lowercase().contains(lower))
                        }
                        .take(2)
                        .forEach { tab ->
                            val key = tab.url.lowercase()
                            if (seenKeys.add("tab:$key")) {
                                list += OmniboxSuggestion(
                                    id = "tab_${tab.id}",
                                    kind = OmniboxSuggestionKind.OPEN_TAB,
                                    title = tab.title.ifBlank { tab.url },
                                    subtitle = tab.url,
                                    targetUrl = tab.url,
                                    fillText = tab.url,
                                    tabId = tab.id
                                )
                            }
                        }
                }

                if ((settings.searchSuggestionsMask and BrowserSettingsSnapshot.SUGGEST_BOOKMARKS) != 0) {
                    val bookmarks = bookmarkDao.getAllItems()
                    bookmarks
                        .filter { bm ->
                            query.isEmpty() ||
                                bm.title.lowercase().contains(lower) ||
                                bm.url.lowercase().contains(lower)
                        }
                        .take(3)
                        .forEach { bm ->
                            val key = bm.url.lowercase()
                            if (seenKeys.add("bm:$key")) {
                                list += OmniboxSuggestion(
                                    id = "bm_${bm.id}",
                                    kind = OmniboxSuggestionKind.BOOKMARK,
                                    title = bm.title.ifBlank { bm.url },
                                    subtitle = bm.url,
                                    targetUrl = bm.url,
                                    fillText = bm.url
                                )
                            }
                        }
                }

                if ((settings.searchSuggestionsMask and BrowserSettingsSnapshot.SUGGEST_HISTORY) != 0) {
                    val history = historyDao.observeRecent(100).first()
                    history
                        .filter { h ->
                            query.isEmpty() ||
                                h.title.lowercase().contains(lower) ||
                                h.url.lowercase().contains(lower)
                        }
                        .take(4)
                        .forEach { h ->
                            val key = h.url.lowercase()
                            if (seenKeys.add("his:$key")) {
                                list += OmniboxSuggestion(
                                    id = "his_${h.id}",
                                    kind = OmniboxSuggestionKind.HISTORY,
                                    title = h.title.ifBlank { h.url },
                                    subtitle = h.url,
                                    targetUrl = h.url,
                                    fillText = h.url
                                )
                            }
                        }
                }

                if (query.isNotEmpty() &&
                    !activeIsIncognito &&
                    (settings.searchSuggestionsMask and BrowserSettingsSnapshot.SUGGEST_ENGINE) != 0
                ) {
                    val remote = runCatching {
                        searchSuggestionService.suggest(
                            query = query,
                            searchEngineTemplate = searchTemplate,
                            localBookmarks = emptyList(),
                            maxItems = 4
                        )
                    }.getOrDefault(emptyList())
                    remote.forEachIndexed { idx, s ->
                        if (seenKeys.add("q:${s.text.lowercase()}")) {
                            list += OmniboxSuggestion(
                                id = "srch_${idx}_${s.text}",
                                kind = OmniboxSuggestionKind.SEARCH,
                                title = s.text,
                                subtitle = "",
                                targetUrl = s.url ?: s.text,
                                fillText = s.text
                            )
                        }
                    }
                }
                list
            }
            if (binding.addressInput.hasFocus()) {
                omniboxAdapter.submitList(result)
            }
        }
    }

    fun destroy() {
        omniboxSuggestJob?.cancel()
        omniboxSuggestJob = null
    }

    private fun computeIdleAddressDisplay(url: String): String {
        if (InternalPageRoutes.isInternalUrl(url) || url.isBlank()) {
            return InternalPageRoutes.toDisplayUrl(url)
        }
        val tabManager = tabManagerProvider()
        val title = tabManager.activeWebView()?.title?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals("about:blank", ignoreCase = true) }
            ?: tabManager.activeTab()?.title?.trim()
                ?.takeIf { it.isNotEmpty() && !it.equals("about:blank", ignoreCase = true) }
        return title ?: InternalPageRoutes.toDisplayUrl(url)
    }

    private fun showPageQrDialog(title: String, url: String) {
        val bmp = QrCodeGenerator.generate(url, sizePx = 560) ?: return
        val pad = (20 * activity.resources.displayMetrics.density).toInt()
        val qrSize = (220 * activity.resources.displayMetrics.density).toInt()
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(pad, pad, pad, pad / 2)
            addView(
                ImageView(activity).apply {
                    setImageBitmap(bmp)
                    contentDescription = activity.getString(R.string.page_qr_dialog_title)
                },
                LinearLayout.LayoutParams(qrSize, qrSize)
            )
            addView(
                TextView(activity).apply {
                    text = title
                    setTextAppearance(R.style.TextAppearance_Hoshimi_BodyMedium)
                    gravity = Gravity.CENTER
                    setPadding(0, pad / 2, 0, 2)
                    maxLines = 2
                }
            )
            addView(
                TextView(activity).apply {
                    text = url
                    setTextAppearance(R.style.TextAppearance_Hoshimi_BodySmall)
                    gravity = Gravity.CENTER
                    maxLines = 2
                }
            )
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.page_qr_dialog_title)
            .setView(container)
            .setNegativeButton(R.string.qr_save_action) { _, _ ->
                val appContext = activity.applicationContext
                activity.lifecycleScope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        webImageToolsHelper.saveBitmapToGallery(
                            appContext,
                            bmp,
                            "hoshimi_qr_${System.currentTimeMillis()}.png"
                        )
                    }
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        Toast.makeText(
                            activity,
                            if (ok) R.string.qr_saved_toast else R.string.qr_save_failed_toast,
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
            .setNeutralButton(R.string.page_qr_copy_link) { _, _ ->
                val cm = activity.getSystemService(ClipboardManager::class.java)
                cm?.setPrimaryClip(ClipData.newPlainText("Hoshimi URL", url))
                Toast.makeText(activity, R.string.pass_copied_toast, Toast.LENGTH_SHORT).show()
            }
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun showCertificateInfoDialog(cert: SslCertificate?) {
        if (cert == null) {
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.cert_dialog_title)
                .setMessage(R.string.cert_unavailable)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        val message = CertificateInfoFormatter.format(activity, cert)

        val padH = (24 * activity.resources.displayMetrics.density).toInt()
        val padV = (12 * activity.resources.displayMetrics.density).toInt()
        val scroll = ScrollView(activity).apply {
            addView(
                TextView(activity).apply {
                    text = message
                    setTextIsSelectable(true)
                    setTextAppearance(R.style.TextAppearance_Hoshimi_BodyMedium)
                    setLineSpacing(0f, 1.25f)
                    setPadding(padH, padV, padH, padV)
                }
            )
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.cert_dialog_title)
            .setView(scroll)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun showSiteCookiesDialog(url: String) {
        if (activity.isFinishing || activity.isDestroyed) return
        val tabManager = tabManagerProvider()
        val isIncognito = tabManager.activeTab()?.isIncognito == true
        val cm = if (isIncognito) {
            tabManager.getIncognitoCookieManager()
        } else {
            CookieManager.getInstance()
        }
        if (cm == null) {
            Toast.makeText(activity, R.string.incognito_banner_degraded, Toast.LENGTH_SHORT).show()
            return
        }
        val rawCookies = cm.getCookie(url).orEmpty().trim()
        val formatted = if (rawCookies.isEmpty()) {
            activity.getString(R.string.cookies_empty)
        } else {
            rawCookies.split(";").joinToString("\n\n") { it.trim() }
        }
        val padH = (24 * activity.resources.displayMetrics.density).toInt()
        val padV = (12 * activity.resources.displayMetrics.density).toInt()
        val scroll = ScrollView(activity).apply {
            addView(
                TextView(activity).apply {
                    text = formatted
                    setTextIsSelectable(true)
                    setTextAppearance(R.style.TextAppearance_Hoshimi_BodySmall)
                    setLineSpacing(0f, 1.25f)
                    setPadding(padH, padV, padH, padV)
                }
            )
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.cookies_dialog_title)
            .setView(scroll)
            .setNeutralButton(R.string.cookies_clear) { _, _ ->
                if (rawCookies.isNotEmpty()) {
                    val host = Uri.parse(url).host.orEmpty()
                    rawCookies.split(";").forEach { pair ->
                        val name = pair.substringBefore('=').trim()
                        if (name.isNotEmpty()) {
                            cm.setCookie(url, "$name=; Max-Age=0; path=/")
                            if (host.isNotEmpty()) {
                                cm.setCookie(url, "$name=; Max-Age=0; domain=$host; path=/")
                            }
                        }
                    }
                    cm.flush()
                }
                Toast.makeText(activity, R.string.cookies_cleared_toast, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.scanner_action_copy) { _, _ ->
                val clip = activity.getSystemService(ClipboardManager::class.java)
                clip?.setPrimaryClip(ClipData.newPlainText("Cookies", rawCookies))
                Toast.makeText(activity, R.string.pass_copied_toast, Toast.LENGTH_SHORT).show()
            }
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun showSiteScriptsDialog(domain: String, url: String) {
        activity.lifecycleScope.launch {
            val matched = userScriptManager.getAllScriptsMatchingUrl(url)
            val padH = (20 * activity.resources.displayMetrics.density).toInt()
            val padV = (12 * activity.resources.displayMetrics.density).toInt()
            val root = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(padH, padV, padH, padV)
            }
            val header = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(
                    TextView(activity).apply {
                        text = activity.getString(R.string.site_scripts_dialog_title, domain)
                        setTextAppearance(R.style.TextAppearance_Hoshimi_TitleMedium)
                    },
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                )
            }
            var dialogRef: AlertDialog? = null
            header.addView(
                ImageButton(activity).apply {
                    setImageResource(R.drawable.ic_sym_add)
                    contentDescription = activity.getString(R.string.cd_site_scripts_add)
                    background = null
                    imageTintList = ColorStateList.valueOf(
                        ContextCompat.getColor(activity, R.color.md_theme_onSurface)
                    )
                    setOnClickListener {
                        dialogRef?.dismiss()
                        activity.startActivity(UserScriptsActivity.createEditorIntent(activity, defaultDomain = domain))
                    }
                },
                LinearLayout.LayoutParams(
                    activity.resources.getDimensionPixelSize(R.dimen.touch_target_min),
                    activity.resources.getDimensionPixelSize(R.dimen.touch_target_min)
                )
            )
            root.addView(header)

            if (matched.isEmpty()) {
                root.addView(
                    TextView(activity).apply {
                        text = activity.getString(R.string.site_scripts_empty)
                        setTextAppearance(R.style.TextAppearance_Hoshimi_BodyMedium)
                        setTextColor(ContextCompat.getColor(activity, R.color.md_theme_onSurfaceVariant))
                        setPadding(0, padV, 0, padV)
                    }
                )
            } else {
                matched.forEach { script ->
                    val row = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        minimumHeight = activity.resources.getDimensionPixelSize(R.dimen.touch_target_min)
                    }
                    val label = TextView(activity).apply {
                        text = script.name
                        setTextAppearance(R.style.TextAppearance_Hoshimi_BodyLarge)
                        setPadding(
                            0,
                            (10 * activity.resources.displayMetrics.density).toInt(),
                            0,
                            (10 * activity.resources.displayMetrics.density).toInt()
                        )
                        setOnClickListener {
                            dialogRef?.dismiss()
                            activity.startActivity(UserScriptsActivity.createDetailIntent(activity, script.scriptId))
                        }
                    }
                    val excludeBtn = ImageButton(activity).apply {
                        setImageResource(R.drawable.ic_sym_block)
                        contentDescription = activity.getString(R.string.site_scripts_exclude_action)
                        background = null
                        imageTintList = ColorStateList.valueOf(
                            ContextCompat.getColor(activity, R.color.md_theme_onSurfaceVariant)
                        )
                        setOnClickListener {
                            dialogRef?.dismiss()
                            MaterialAlertDialogBuilder(activity)
                                .setTitle(activity.getString(R.string.site_scripts_exclude_title, domain))
                                .setMessage(
                                    activity.getString(R.string.site_scripts_exclude_msg, script.name, domain)
                                )
                                .setPositiveButton(android.R.string.ok) { _, _ ->
                                    activity.lifecycleScope.launch {
                                        val added = userScriptManager.excludeDomainForScript(script.scriptId, domain)
                                        withContext(Dispatchers.Main) {
                                            tabManagerProvider().syncUserScriptsForLiveTabs()
                                            if (added && !activity.isFinishing && !activity.isDestroyed) {
                                                Toast.makeText(
                                                    activity,
                                                    activity.getString(R.string.site_scripts_excluded_toast, domain),
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        }
                                    }
                                }
                                .setNegativeButton(android.R.string.cancel, null)
                                .show()
                        }
                    }
                    val toggle = MaterialSwitch(activity).apply {
                        isChecked = script.enabled
                        setOnCheckedChangeListener { _, checked ->
                            activity.lifecycleScope.launch {
                                userScriptManager.setScriptEnabled(script.scriptId, checked)
                                withContext(Dispatchers.Main) {
                                    tabManagerProvider().syncUserScriptsForLiveTabs()
                                }
                            }
                        }
                    }
                    val btnSize = activity.resources.getDimensionPixelSize(R.dimen.touch_target_min)
                    row.addView(label, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    row.addView(excludeBtn, LinearLayout.LayoutParams(btnSize, btnSize))
                    row.addView(toggle)
                    root.addView(row)
                }
            }

            dialogRef = MaterialAlertDialogBuilder(activity)
                .setView(root)
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }
    }
}
