package io.github.daisukikaffuchino.hoshimi.settings

import android.app.role.RoleManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.WebView
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import io.github.daisukikaffuchino.hoshimi.ui.applySystemBarInsets
import io.github.daisukikaffuchino.hoshimi.ui.enableEdgeToEdgeAndSyncBars
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.BuildConfig
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.adblock.AdBlockActivity
import io.github.daisukikaffuchino.hoshimi.ai.AiAssistantActivity
import io.github.daisukikaffuchino.hoshimi.backup.BackupRestoreActivity
import androidx.webkit.WebViewFeature
import io.github.daisukikaffuchino.hoshimi.cache.FaviconCache
import io.github.daisukikaffuchino.hoshimi.data.db.HoshimiDatabase
import io.github.daisukikaffuchino.hoshimi.data.db.dao.SiteConfDao
import io.github.daisukikaffuchino.hoshimi.data.db.entity.SiteConfEntity
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot
import io.github.daisukikaffuchino.hoshimi.databinding.ActivitySettingsBinding
import io.github.daisukikaffuchino.hoshimi.dev.DebugLabServer
import io.github.daisukikaffuchino.hoshimi.download.DownloadsActivity
import io.github.daisukikaffuchino.hoshimi.events.BrowserEventBus
import io.github.daisukikaffuchino.hoshimi.events.BrowserTransientEvent
import io.github.daisukikaffuchino.hoshimi.internal.InternalPageRoutes
import io.github.daisukikaffuchino.hoshimi.legal.LegalDocuments
import io.github.daisukikaffuchino.hoshimi.network.ProxyConfig
import io.github.daisukikaffuchino.hoshimi.network.ProxyManager
import io.github.daisukikaffuchino.hoshimi.onboarding.OnboardingStore
import io.github.daisukikaffuchino.hoshimi.onboarding.WelcomeActivity
import io.github.daisukikaffuchino.hoshimi.pass.PasswordVaultActivity
import io.github.daisukikaffuchino.hoshimi.pass.PasswordVaultRepository
import io.github.daisukikaffuchino.hoshimi.routing.ShellIntents
import io.github.daisukikaffuchino.hoshimi.search.SearchHistoryStore
import io.github.daisukikaffuchino.hoshimi.tools.WebPageTranslator
import com.google.android.material.checkbox.MaterialCheckBox
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogChoices
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogInputs
import io.github.daisukikaffuchino.hoshimi.ui.MotionTokens
import io.github.daisukikaffuchino.hoshimi.ui.NipponThemeColors
import io.github.daisukikaffuchino.hoshimi.userscript.UserScriptsActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/**
 * Self-built global Settings screen (`FragmentActivity` + `RecyclerView`/`ListAdapter`).
 * Organized as a classic 6-category hub (`通用 / 定制 / 隐私 / 高级 / 脚本 / 关于`)
 * with subpages and global cross-category search.
 */
@AndroidEntryPoint
class SettingsActivity : FragmentActivity() {

    enum class SettingsCategory {
        HOME,
        APPEARANCE,
        GENERAL,
        SEARCH_SETTINGS,
        TRANSLATION_SETTINGS,
        SITE_SETTINGS_LIST,
        PRIVACY,
        ADVANCED,
        DEVELOPER,
        ABOUT,
        OSS_LICENSES
    }

    @Inject
    lateinit var preferences: BrowserPreferences

    @Inject
    lateinit var proxyManager: ProxyManager

    @Inject
    lateinit var siteConfDao: SiteConfDao

    @Inject
    lateinit var database: HoshimiDatabase

    @Inject
    lateinit var faviconCache: FaviconCache

    @Inject
    lateinit var browserDataCleaner: BrowserDataCleaner

    @Inject
    lateinit var eventBus: BrowserEventBus

    @Inject
    lateinit var searchHistoryStore: SearchHistoryStore

    private lateinit var binding: ActivitySettingsBinding
    private val adapter = SettingListAdapter()
    private var searchHistoryCount: Int = 0

    private var currentCategory: SettingsCategory = SettingsCategory.HOME
    private var latestSnapshot: BrowserSettingsSnapshot? = null
    private var latestSiteConfigs: List<SiteConfEntity> = emptyList()
    private var currentCategoryRows: List<SettingRow> = emptyList()
    private var allSearchableRows: List<SettingRow> = emptyList()
    private var categoryByRowId: Map<String, SettingsCategory> = emptyMap()
    private var currentSearchQuery: String = ""
    private var currentGleaning: GleaningEntry? = null
    private var cachedWebViewKernelSummary: String? = null
    private var suppressSearchWatcher: Boolean = false
    private var hasRenderedInitialRows: Boolean = false
    private var activeTransitionBitmap: Bitmap? = null
    private val savedScrollPositions = HashMap<SettingsCategory, Pair<Int, Int>>()

    private val searchEngines = listOf(
        "Bing" to "https://www.bing.com/search?q=%s",
        "Google" to "https://www.google.com/search?q=%s",
        "百度" to "https://www.baidu.com/s?wd=%s",
        "DuckDuckGo" to "https://duckduckgo.com/?q=%s",
        "搜狗" to "https://www.sogou.com/web?query=%s"
    )

    private val defaultBrowserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val roleManager = getSystemService(RoleManager::class.java)
        if (roleManager?.isRoleHeld(RoleManager.ROLE_BROWSER) == true) {
            Toast.makeText(this, R.string.settings_default_browser_already, Toast.LENGTH_SHORT).show()
        }
    }

    private val themeColorPickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            recreate()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        enableEdgeToEdgeAndSyncBars()

        currentCategory = savedInstanceState
            ?.getString(STATE_CATEGORY)
            ?.let { runCatching { SettingsCategory.valueOf(it) }.getOrNull() }
            ?: intent?.getStringExtra(EXTRA_CATEGORY)
                ?.let { runCatching { SettingsCategory.valueOf(it) }.getOrNull() }
            ?: SettingsCategory.HOME
        if (!BuildConfig.DEBUG && currentCategory == SettingsCategory.DEVELOPER) {
            currentCategory = SettingsCategory.HOME
        }

        binding.settingsRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.settingsRecyclerView.adapter = adapter
        binding.settingsBackButton.setOnClickListener { onBackPressedDispatcher.onBackPressed() }

        updateHeaderTitle()
        updateSearchBarVisibility()
        setupBackDispatcher()
        setupSearchLocator()
        binding.settingsRoot.applySystemBarInsets(
            headerView = binding.settingsHeader,
            contentView = binding.settingsRecyclerView,
            includeIme = true
        )
        observeSettings()

        intent?.getStringExtra(EXTRA_HIGHLIGHT_ROW_ID)?.takeIf { it.isNotBlank() }?.let { rowId ->
            binding.settingsRecyclerView.postDelayed({ jumpAndHighlightRow(rowId) }, 160L)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_CATEGORY, currentCategory.name)
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            val latestCount = searchHistoryStore.count()
            if (latestCount != searchHistoryCount) {
                searchHistoryCount = latestCount
                latestSnapshot?.let {
                    rebuildModels(it)
                    renderVisibleRows()
                }
            }
        }
    }

    override fun onDestroy() {
        cancelPageTransition()
        super.onDestroy()
    }

    private fun setupBackDispatcher() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (currentCategory == SettingsCategory.HOME && currentSearchQuery.isNotEmpty()) {
                        clearSearchState(hideKeyboard = true)
                        renderVisibleRows()
                        return
                    }
                    when (currentCategory) {
                        SettingsCategory.OSS_LICENSES -> openCategory(SettingsCategory.ABOUT)
                        SettingsCategory.SEARCH_SETTINGS,
                        SettingsCategory.TRANSLATION_SETTINGS,
                        SettingsCategory.SITE_SETTINGS_LIST -> openCategory(SettingsCategory.GENERAL)
                        SettingsCategory.HOME -> finish()
                        else -> openCategory(SettingsCategory.HOME)
                    }
                }
            }
        )
    }

    private fun setupSearchLocator() {
        binding.settingsSearchClearButton.setOnClickListener {
            clearSearchState(hideKeyboard = false)
            renderVisibleRows()
        }
        binding.settingsSearchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (suppressSearchWatcher) return
                currentSearchQuery = s?.toString().orEmpty()
                binding.settingsSearchClearButton.visibility =
                    if (currentSearchQuery.isNotEmpty()) View.VISIBLE else View.GONE
                renderVisibleRows()
            }
        })
        binding.settingsSearchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                val firstHit = SettingsSearchLocator.search(allSearchableRows, currentSearchQuery).firstOrNull()
                if (firstHit != null) {
                    clearSearchState(hideKeyboard = true)
                    jumpAndHighlightRow(firstHit.rowId)
                }
                true
            } else {
                false
            }
        }
    }

    private fun updateSearchBarVisibility() {
        val showSearch = currentCategory == SettingsCategory.HOME
        binding.settingsSearchContainer.visibility = if (showSearch) View.VISIBLE else View.GONE
        if (!showSearch) {
            clearSearchState(hideKeyboard = true)
        }
    }

    private fun clearSearchState(hideKeyboard: Boolean) {
        currentSearchQuery = ""
        if (binding.settingsSearchInput.text?.isNotEmpty() == true) {
            suppressSearchWatcher = true
            try {
                binding.settingsSearchInput.setText("")
            } finally {
                suppressSearchWatcher = false
            }
        }
        binding.settingsSearchClearButton.visibility = View.GONE
        if (hideKeyboard) {
            val imm = getSystemService(InputMethodManager::class.java)
            imm?.hideSoftInputFromWindow(binding.settingsSearchInput.windowToken, 0)
            binding.settingsSearchInput.clearFocus()
            binding.settingsRoot.requestFocus()
        }
    }

    private fun categoryDepth(category: SettingsCategory): Int = when (category) {
        SettingsCategory.HOME -> 0
        SettingsCategory.APPEARANCE,
        SettingsCategory.GENERAL,
        SettingsCategory.PRIVACY,
        SettingsCategory.ADVANCED,
        SettingsCategory.DEVELOPER,
        SettingsCategory.ABOUT -> 1
        SettingsCategory.SEARCH_SETTINGS,
        SettingsCategory.TRANSLATION_SETTINGS,
        SettingsCategory.SITE_SETTINGS_LIST,
        SettingsCategory.OSS_LICENSES -> 2
    }

    private fun captureContentSnapshot(): Bitmap? {
        val page = binding.settingsContentPage
        if (page.width <= 0 || page.height <= 0) return null
        return runCatching {
            val bitmap = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(ContextCompat.getColor(this, R.color.md_theme_surface))
            page.draw(canvas)
            bitmap
        }.getOrNull()
    }

    private fun cancelPageTransition() {
        if (::binding.isInitialized) {
            MotionTokens.cancelSettingsPageTransition(
                incomingPage = binding.settingsContentPage,
                outgoingSnapshotView = binding.settingsTransitionSnapshot,
                titleView = binding.settingsTitle
            )
        }
        val old = activeTransitionBitmap
        activeTransitionBitmap = null
        if (old != null && !old.isRecycled) {
            old.recycle()
        }
    }

    private fun saveCurrentScrollPosition(category: SettingsCategory) {
        val lm = binding.settingsRecyclerView.layoutManager as? LinearLayoutManager ?: return
        val firstVisible = lm.findFirstVisibleItemPosition()
        if (firstVisible == RecyclerView.NO_POSITION) return
        val firstView = lm.findViewByPosition(firstVisible)
        val offset = firstView?.top?.minus(binding.settingsRecyclerView.paddingTop) ?: 0
        savedScrollPositions[category] = firstVisible to offset
    }

    private fun openCategory(category: SettingsCategory) {
        if (category == currentCategory) return
        val snapshot = latestSnapshot ?: run {
            currentCategory = category
            updateHeaderTitle()
            updateSearchBarVisibility()
            return
        }
        switchToCategory(category, snapshot, restoreScroll = categoryDepth(category) < categoryDepth(currentCategory))
    }

    private fun switchToCategory(
        targetCategory: SettingsCategory,
        snapshot: BrowserSettingsSnapshot,
        restoreScroll: Boolean
    ) {
        val previousCategory = currentCategory
        val forward = categoryDepth(targetCategory) >= categoryDepth(previousCategory)

        cancelPageTransition()

        val outgoingSnapshot = if (!MotionTokens.isReducedMotionEnabled(this)) {
            captureContentSnapshot()
        } else {
            null
        }

        if (forward) {
            saveCurrentScrollPosition(previousCategory)
        }

        currentCategory = targetCategory
        updateHeaderTitle()
        updateSearchBarVisibility()
        rebuildModels(snapshot)
        hasRenderedInitialRows = true
        adapter.replaceAllImmediately(currentCategoryRows)

        binding.settingsRecyclerView.stopScroll()
        val lm = binding.settingsRecyclerView.layoutManager as? LinearLayoutManager
        val scrollTarget = if (targetCategory == SettingsCategory.HOME) {
            0 to 0
        } else if (restoreScroll) {
            savedScrollPositions[targetCategory] ?: (0 to 0)
        } else {
            0 to 0
        }
        lm?.scrollToPositionWithOffset(scrollTarget.first, scrollTarget.second)

        if (outgoingSnapshot != null) {
            activeTransitionBitmap = outgoingSnapshot
            MotionTokens.animateSettingsPageTransition(
                incomingPage = binding.settingsContentPage,
                outgoingSnapshotView = binding.settingsTransitionSnapshot,
                snapshotBitmap = outgoingSnapshot,
                titleView = binding.settingsTitle,
                forward = forward,
                onFinished = {
                    if (activeTransitionBitmap === outgoingSnapshot) {
                        activeTransitionBitmap = null
                    }
                    if (!outgoingSnapshot.isRecycled) {
                        outgoingSnapshot.recycle()
                    }
                }
            )
        }
    }

    private fun updateHeaderTitle() {
        binding.settingsTitle.text = when (currentCategory) {
            SettingsCategory.HOME -> getString(R.string.settings_title)
            SettingsCategory.APPEARANCE -> getString(R.string.settings_cat_appearance)
            SettingsCategory.GENERAL -> getString(R.string.settings_cat_general)
            SettingsCategory.SEARCH_SETTINGS -> getString(R.string.settings_search_subpage)
            SettingsCategory.TRANSLATION_SETTINGS -> getString(R.string.settings_translation_subpage)
            SettingsCategory.SITE_SETTINGS_LIST -> getString(R.string.settings_site_settings_list)
            SettingsCategory.PRIVACY -> getString(R.string.settings_cat_privacy)
            SettingsCategory.ADVANCED -> getString(R.string.settings_cat_advanced)
            SettingsCategory.DEVELOPER -> getString(R.string.settings_cat_developer)
            SettingsCategory.ABOUT -> getString(R.string.settings_cat_about)
            SettingsCategory.OSS_LICENSES -> getString(R.string.about_oss_licenses_title)
        }
    }

    private fun jumpAndHighlightRow(rowId: String) {
        val targetCategory = categoryByRowId[rowId] ?: SettingsCategory.HOME
        val categoryChanged = currentCategory != targetCategory
        val snapshot = latestSnapshot
        if (categoryChanged && snapshot != null) {
            switchToCategory(targetCategory, snapshot, restoreScroll = false)
            binding.settingsRecyclerView.postDelayed({
                if (isDestroyed || isFinishing || currentCategory != targetCategory) return@postDelayed
                val pos = SettingsSearchLocator.findPositionById(currentCategoryRows, rowId)
                if (pos >= 0) {
                    binding.settingsRecyclerView.smoothScrollToPosition(pos)
                    adapter.highlightRow(rowId)
                }
            }, 240L)
            return
        }
        renderVisibleRows {
            val pos = SettingsSearchLocator.findPositionById(currentCategoryRows, rowId)
            if (pos >= 0) {
                binding.settingsRecyclerView.smoothScrollToPosition(pos)
                binding.settingsRecyclerView.postDelayed({
                    if (isDestroyed || isFinishing) return@postDelayed
                    adapter.highlightRow(rowId)
                }, 180L)
            }
        }
    }

    private fun renderVisibleRows(onCommitted: (() -> Unit)? = null) {
        val visible = if (currentCategory == SettingsCategory.HOME && currentSearchQuery.trim().isNotEmpty()) {
            SettingsSearchLocator.filterRowsForQuery(allSearchableRows, currentSearchQuery)
        } else {
            currentCategoryRows
        }
        if (!hasRenderedInitialRows) {
            hasRenderedInitialRows = true
            adapter.replaceAllImmediately(visible, onCommitted)
        } else if (onCommitted != null) {
            adapter.submitList(visible, onCommitted)
        } else {
            adapter.submitList(visible)
        }
    }

    private fun observeSettings() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    preferences.settingsFlow,
                    siteConfDao.observeAll()
                ) { snapshot, siteConfigs ->
                    snapshot to siteConfigs
                }.collect { (snapshot, siteConfigs) ->
                    latestSnapshot = snapshot
                    latestSiteConfigs = siteConfigs
                    rebuildModels(snapshot)
                    renderVisibleRows()
                }
            }
        }
    }

    private fun rebuildModels(snapshot: BrowserSettingsSnapshot) {
        val homeRows = buildHomeRows()
        val appearanceRows = buildAppearanceRows(snapshot)
        val generalRows = buildGeneralRows(snapshot)
        val searchRows = buildSearchRows(snapshot)
        val translationRows = buildTranslationRows(snapshot)
        val siteListRows = buildSiteSettingsListRows()
        val privacyRows = buildPrivacyRows(snapshot)
        val advancedRows = buildAdvancedRows(snapshot)
        val developerRows = if (BuildConfig.DEBUG) buildDeveloperRows(snapshot) else emptyList()
        val aboutRows = buildAboutRows()
        val ossRows = buildOssLicensesRows()

        currentCategoryRows = when (currentCategory) {
            SettingsCategory.HOME -> homeRows
            SettingsCategory.APPEARANCE -> appearanceRows
            SettingsCategory.GENERAL -> generalRows
            SettingsCategory.SEARCH_SETTINGS -> searchRows
            SettingsCategory.TRANSLATION_SETTINGS -> translationRows
            SettingsCategory.SITE_SETTINGS_LIST -> siteListRows
            SettingsCategory.PRIVACY -> privacyRows
            SettingsCategory.ADVANCED -> advancedRows
            SettingsCategory.DEVELOPER -> if (BuildConfig.DEBUG) developerRows else homeRows
            SettingsCategory.ABOUT -> aboutRows
            SettingsCategory.OSS_LICENSES -> ossRows
        }

        val indexMap = LinkedHashMap<String, SettingsCategory>()
        val searchable = ArrayList<SettingRow>()
        fun register(category: SettingsCategory, rows: List<SettingRow>) {
            for (row in rows) {
                if (row is SettingRow.Header) continue
                indexMap[row.id] = category
                searchable += row
            }
        }
        register(SettingsCategory.APPEARANCE, appearanceRows)
        register(SettingsCategory.GENERAL, generalRows)
        register(SettingsCategory.SEARCH_SETTINGS, searchRows)
        register(SettingsCategory.TRANSLATION_SETTINGS, translationRows)
        register(SettingsCategory.PRIVACY, privacyRows)
        register(SettingsCategory.ADVANCED, advancedRows)
        if (BuildConfig.DEBUG) {
            register(SettingsCategory.DEVELOPER, developerRows)
        }
        register(
            SettingsCategory.ABOUT,
            aboutRows.filterNot { it is SettingRow.BrandHeroRow || it is SettingRow.GleaningRow }
        )

        // Include top-level entry to UserScripts so global search matches "脚本".
        homeRows.firstOrNull { it.id == "cat_scripts" }?.let { scriptsRow ->
            searchable += scriptsRow
        }

        categoryByRowId = indexMap
        allSearchableRows = searchable
    }

    private fun buildHomeRows(): List<SettingRow> {
        val rows = mutableListOf<SettingRow>(
            SettingRow.ActionRow(
                id = "cat_appearance",
                title = getString(R.string.settings_cat_appearance),
                onClick = { openCategory(SettingsCategory.APPEARANCE) },
                iconRes = R.drawable.ic_sym_palette,
                showChevron = true
            ),
            SettingRow.ActionRow(
                id = "cat_general",
                title = getString(R.string.settings_cat_general),
                onClick = { openCategory(SettingsCategory.GENERAL) },
                iconRes = R.drawable.ic_sym_tune,
                showChevron = true
            ),
            SettingRow.ActionRow(
                id = "cat_privacy",
                title = getString(R.string.settings_cat_privacy),
                onClick = { openCategory(SettingsCategory.PRIVACY) },
                iconRes = R.drawable.ic_sym_shield,
                showChevron = true
            ),
            SettingRow.ActionRow(
                id = "cat_advanced",
                title = getString(R.string.settings_cat_advanced),
                onClick = { openCategory(SettingsCategory.ADVANCED) },
                iconRes = R.drawable.ic_sym_build,
                showChevron = true
            ),
            SettingRow.ActionRow(
                id = "cat_scripts",
                title = getString(R.string.settings_cat_scripts),
                onClick = { startActivity(UserScriptsActivity.createIntent(this)) },
                iconRes = R.drawable.ic_sym_code,
                showChevron = true
            ),
            SettingRow.ActionRow(
                id = "cat_about",
                title = getString(R.string.settings_cat_about),
                onClick = { openCategory(SettingsCategory.ABOUT) },
                iconRes = R.drawable.ic_sym_info,
                showChevron = true
            )
        )
        if (BuildConfig.DEBUG) {
            rows += SettingRow.ActionRow(
                id = "cat_developer",
                title = getString(R.string.settings_cat_developer),
                onClick = { openCategory(SettingsCategory.DEVELOPER) },
                iconRes = R.drawable.ic_sym_terminal,
                showChevron = true
            )
        }
        return rows
    }

    private fun buildAppearanceRows(snapshot: BrowserSettingsSnapshot): List<SettingRow> {
        val isNight = NipponThemeColors.isNightMode(this)
        val currentColor = NipponThemeColors.byId(snapshot.themeColorId)

        val nightOptions = listOf(
            BrowserSettingsSnapshot.NIGHT_FOLLOW_SYSTEM to getString(R.string.settings_night_follow),
            BrowserSettingsSnapshot.NIGHT_LIGHT to getString(R.string.settings_night_light),
            BrowserSettingsSnapshot.NIGHT_DARK to getString(R.string.settings_night_dark)
        )
        val nightLabel = nightOptions.firstOrNull { it.first == snapshot.nightMode }?.second
            ?: getString(R.string.settings_night_follow)

        val homeOptions = listOf(
            BrowserSettingsSnapshot.HOME_DEFAULT to getString(R.string.settings_home_default),
            BrowserSettingsSnapshot.HOME_BLANK to getString(R.string.settings_home_blank),
            BrowserSettingsSnapshot.HOME_CUSTOM to getString(R.string.settings_home_custom)
        )
        val homeLabel = if (snapshot.homePageMode == BrowserSettingsSnapshot.HOME_CUSTOM &&
            snapshot.customHomePageUrl.isNotBlank()
        ) {
            snapshot.customHomePageUrl
        } else {
            homeOptions.firstOrNull { it.first == snapshot.homePageMode }?.second
                ?: getString(R.string.settings_home_default)
        }

        val orientOptions = listOf(
            BrowserSettingsSnapshot.ORIENTATION_AUTO to getString(R.string.settings_orientation_auto),
            BrowserSettingsSnapshot.ORIENTATION_PORTRAIT to getString(R.string.settings_orientation_portrait),
            BrowserSettingsSnapshot.ORIENTATION_LANDSCAPE to getString(R.string.settings_orientation_landscape)
        )
        val orientLabel = orientOptions.firstOrNull { it.first == snapshot.screenOrientationMode }?.second
            ?: getString(R.string.settings_orientation_auto)

        return listOf(
            SettingRow.Header("h_appear_color", getString(R.string.settings_appearance_group_color)),
            SettingRow.ActionRow(
                id = "theme_color",
                title = getString(R.string.settings_theme_color),
                summary = currentColor.kanji,
                onClick = { themeColorPickerLauncher.launch(ThemeColorPickerActivity.createIntent(this)) },
                trailingSwatchColor = currentColor.previewDotForNightMode(isNight),
                showChevron = true
            ),
            SettingRow.SingleChoiceRow(
                id = "night_mode",
                title = getString(R.string.settings_night_mode),
                currentLabel = nightLabel,
                options = nightOptions.map { it.second },
                selectedIndex = nightOptions.indexOfFirst { it.first == snapshot.nightMode }.coerceAtLeast(0),
                onSelected = { idx ->
                    val mode = nightOptions[idx].first
                    lifecycleScope.launch {
                        kotlinx.coroutines.withContext(Dispatchers.IO) {
                            preferences.setNightMode(mode)
                        }
                        AppNightModeHelper.applyAndRecreateIfNeeded(this@SettingsActivity, mode)
                    }
                }
            ),
            SettingRow.SwitchRow(
                id = "force_web_dark",
                title = getString(R.string.settings_force_web_dark),
                summary = getString(R.string.settings_force_web_dark_desc),
                checked = snapshot.forceWebDark,
                onToggle = { checked -> updatePref { preferences.setForceWebDark(checked) } }
            ),
            SettingRow.SliderRow(
                id = "web_overlay_alpha",
                title = getString(R.string.settings_web_overlay_alpha),
                value = snapshot.webOverlayAlpha,
                min = 0,
                max = 70,
                step = 5,
                unitSuffix = "%",
                onCommitted = { alpha -> updatePref { preferences.setWebOverlayAlpha(alpha) } }
            ),
            SettingRow.Header("h_appear_layout", getString(R.string.settings_appearance_group_layout)),
            SettingRow.ActionRow(
                id = "home_page",
                title = getString(R.string.settings_home_page),
                summary = homeLabel,
                onClick = { showHomePageDialog(snapshot, homeOptions) }
            ),
            SettingRow.SliderRow(
                id = "text_zoom",
                title = getString(R.string.settings_text_zoom),
                value = snapshot.textZoomPercent,
                min = 50,
                max = 250,
                step = 5,
                unitSuffix = "%",
                onCommitted = { zoom -> updatePref { preferences.setTextZoomPercent(zoom) } }
            ),
            SettingRow.SingleChoiceRow(
                id = "screen_orientation",
                title = getString(R.string.settings_orientation),
                currentLabel = orientLabel,
                options = orientOptions.map { it.second },
                selectedIndex = orientOptions.indexOfFirst { it.first == snapshot.screenOrientationMode }.coerceAtLeast(0),
                onSelected = { idx ->
                    val mode = orientOptions[idx].first
                    updatePref { preferences.setScreenOrientationMode(mode) }
                }
            ),
            SettingRow.ActionRow(
                id = "read_mode_custom_css",
                title = getString(R.string.settings_read_mode_custom_css),
                summary = if (snapshot.readModeCustomCss.isBlank()) {
                    getString(R.string.settings_read_mode_custom_css_desc)
                } else {
                    getString(R.string.settings_read_mode_custom_css_set, snapshot.readModeCustomCss.length)
                },
                onClick = { showReadModeCustomCssDialog(snapshot.readModeCustomCss) }
            )
        )
    }

    private fun buildGeneralRows(snapshot: BrowserSettingsSnapshot): List<SettingRow> {
        val uaOptions = listOf(
            BrowserSettingsSnapshot.UA_DEFAULT to getString(R.string.settings_ua_default),
            BrowserSettingsSnapshot.UA_ANDROID to getString(R.string.settings_ua_android),
            BrowserSettingsSnapshot.UA_ANDROID_TABLET to getString(R.string.settings_ua_android_tablet),
            BrowserSettingsSnapshot.UA_IPHONE to getString(R.string.settings_ua_iphone),
            BrowserSettingsSnapshot.UA_IPAD to getString(R.string.settings_ua_ipad),
            BrowserSettingsSnapshot.UA_DESKTOP to getString(R.string.settings_ua_desktop),
            BrowserSettingsSnapshot.UA_MACOS to getString(R.string.settings_ua_macos),
            BrowserSettingsSnapshot.UA_WINDOWS_IE to getString(R.string.settings_ua_windows_ie),
            BrowserSettingsSnapshot.UA_CUSTOM to getString(R.string.settings_ua_custom)
        )
        val uaLabel = uaOptions.firstOrNull { it.first == snapshot.userAgentMode }?.second
            ?: getString(R.string.settings_ua_default)

        val desktopUaOptions = listOf(
            BrowserSettingsSnapshot.DESKTOP_UA_LINUX_CHROME to getString(R.string.settings_desktop_ua_linux_chrome),
            BrowserSettingsSnapshot.DESKTOP_UA_WINDOWS_CHROME to getString(R.string.settings_desktop_ua_windows_chrome),
            BrowserSettingsSnapshot.DESKTOP_UA_MACOS_SAFARI to getString(R.string.settings_desktop_ua_macos_safari),
            BrowserSettingsSnapshot.DESKTOP_UA_WINDOWS_IE to getString(R.string.settings_desktop_ua_windows_ie),
            BrowserSettingsSnapshot.DESKTOP_UA_CUSTOM to getString(R.string.settings_ua_custom)
        )
        val desktopUaLabel = desktopUaOptions.firstOrNull { it.first == snapshot.desktopUserAgentMode }?.second
            ?: getString(R.string.settings_desktop_ua_linux_chrome)

        val restoreOptions = listOf(
            BrowserSettingsSnapshot.RESTORE_DISABLED to getString(R.string.settings_restore_disabled),
            BrowserSettingsSnapshot.RESTORE_ALWAYS to getString(R.string.settings_restore_always),
            BrowserSettingsSnapshot.RESTORE_ASK to getString(R.string.settings_restore_ask)
        )
        val restoreLabel = restoreOptions.firstOrNull { it.first == snapshot.startupRestoreMode }?.second
            ?: getString(R.string.settings_restore_ask)

        return listOf(
            SettingRow.Header("h_gen_browsing", getString(R.string.settings_general_group_browsing)),
            SettingRow.ActionRow(
                id = "search_settings",
                title = getString(R.string.settings_search_subpage),
                summary = currentSearchEngineLabel(snapshot.defaultSearchEngineUrl),
                onClick = { openCategory(SettingsCategory.SEARCH_SETTINGS) },
                showChevron = true
            ),
            SettingRow.ActionRow(
                id = "user_agent",
                title = getString(R.string.settings_ua_title),
                summary = uaLabel,
                onClick = { showUserAgentDialog(snapshot, uaOptions) }
            ),
            SettingRow.ActionRow(
                id = "desktop_user_agent",
                title = getString(R.string.settings_desktop_ua_title),
                summary = desktopUaLabel,
                onClick = { showDesktopUserAgentDialog(snapshot, desktopUaOptions) }
            ),
            SettingRow.ActionRow(
                id = "site_settings_list",
                title = getString(R.string.settings_site_settings_list),
                summary = getString(R.string.settings_site_settings_list_desc, latestSiteConfigs.size),
                onClick = { openCategory(SettingsCategory.SITE_SETTINGS_LIST) },
                showChevron = true
            ),
            SettingRow.ActionRow(
                id = "ai_manage",
                title = getString(R.string.settings_ai_manage),
                summary = getString(R.string.settings_ai_manage_desc),
                onClick = { startActivity(AiAssistantActivity.createIntent(this)) },
                showChevron = true
            ),
            SettingRow.ActionRow(
                id = "translation_settings",
                title = getString(R.string.settings_translation_subpage),
                summary = "${translateProviderLabel(snapshot.translateProvider)} · ${WebPageTranslator.findLanguage(snapshot.translateTargetLang).label}",
                onClick = { openCategory(SettingsCategory.TRANSLATION_SETTINGS) },
                showChevron = true
            ),
            SettingRow.Header("h_gen_data", getString(R.string.settings_general_group_data)),
            SettingRow.SwitchRow(
                id = "adblock",
                title = getString(R.string.settings_adblock),
                summary = getString(R.string.settings_adblock_desc),
                checked = snapshot.adBlockEnabled,
                onToggle = { checked -> updatePref { preferences.setAdBlockEnabled(checked) } }
            ),
            SettingRow.ActionRow(
                id = "adblock_manage",
                title = getString(R.string.settings_adblock_manage),
                summary = getString(R.string.settings_adblock_manage_desc),
                onClick = { startActivity(AdBlockActivity.createIntent(this)) },
                showChevron = true
            ),
            SettingRow.ActionRow(
                id = "vault_manage",
                title = getString(R.string.settings_vault_manage),
                summary = getString(R.string.settings_vault_manage_desc),
                onClick = { startActivity(PasswordVaultActivity.createIntent(this)) },
                showChevron = true
            ),
            SettingRow.ActionRow(
                id = "download_dir",
                title = getString(R.string.settings_download_dir),
                summary = snapshot.downloadTreeUri.ifBlank { getString(R.string.settings_download_dir_desc) },
                onClick = { startActivity(DownloadsActivity.createIntent(this)) },
                showChevron = true
            ),
            SettingRow.ActionRow(
                id = "backup_manage",
                title = getString(R.string.settings_backup_manage),
                summary = getString(R.string.settings_backup_manage_desc),
                onClick = { startActivity(BackupRestoreActivity.createIntent(this)) },
                showChevron = true
            ),
            SettingRow.ActionRow(
                id = "clear_data",
                title = getString(R.string.settings_clear_data),
                summary = getString(R.string.settings_clear_data_desc),
                onClick = { showClearDataDialog() }
            ),
            SettingRow.ActionRow(
                id = "clear_on_exit",
                title = getString(R.string.settings_clear_on_exit),
                summary = describeClearMask(snapshot.clearOnExitMask),
                onClick = { showClearOnExitDialog(snapshot.clearOnExitMask) }
            ),
            SettingRow.Header("h_gen_startup", getString(R.string.settings_general_group_startup)),
            SettingRow.SingleChoiceRow(
                id = "startup_restore",
                title = getString(R.string.settings_startup_restore),
                currentLabel = restoreLabel,
                options = restoreOptions.map { it.second },
                selectedIndex = restoreOptions.indexOfFirst { it.first == snapshot.startupRestoreMode }.coerceAtLeast(0),
                onSelected = { idx ->
                    val mode = restoreOptions[idx].first
                    updatePref { preferences.setStartupRestoreMode(mode) }
                }
            ),
            SettingRow.SwitchRow(
                id = "undo_close_tab",
                title = getString(R.string.settings_undo_close_tab),
                summary = getString(R.string.settings_undo_close_tab_desc),
                checked = snapshot.showUndoCloseTabToast,
                onToggle = { checked -> updatePref { preferences.setShowUndoCloseTabToast(checked) } }
            ),
            SettingRow.ActionRow(
                id = "default_browser",
                title = getString(R.string.settings_default_browser),
                onClick = { requestDefaultBrowserRole() }
            )
        )
    }

    private fun buildSearchRows(snapshot: BrowserSettingsSnapshot): List<SettingRow> = listOf(
        SettingRow.ActionRow(
            id = "search_engine",
            title = getString(R.string.settings_search_engine),
            summary = currentSearchEngineLabel(snapshot.defaultSearchEngineUrl),
            onClick = { showSearchEngineDialog(snapshot.defaultSearchEngineUrl) }
        ),
        SettingRow.ActionRow(
            id = "search_suggestions",
            title = getString(R.string.settings_search_suggestions),
            summary = describeSuggestionsMask(snapshot.searchSuggestionsMask),
            onClick = { showSearchSuggestionsDialog(snapshot.searchSuggestionsMask) }
        ),
        SettingRow.ActionRow(
            id = "clear_search_history",
            title = getString(R.string.settings_clear_search_history),
            summary = getString(R.string.settings_clear_search_history_desc, searchHistoryCount),
            onClick = {
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.settings_clear_search_history)
                    .setMessage(getString(R.string.settings_clear_search_history_desc, searchHistoryCount))
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        lifecycleScope.launch {
                            searchHistoryStore.clearAll()
                            searchHistoryCount = 0
                            latestSnapshot?.let { rebuildModels(it); renderVisibleRows() }
                            Toast.makeText(this@SettingsActivity, R.string.settings_clear_done_toast, Toast.LENGTH_SHORT).show()
                        }
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
        )
    )

    private fun buildSiteSettingsListRows(): List<SettingRow> {
        if (latestSiteConfigs.isEmpty()) {
            return listOf(
                SettingRow.ActionRow(
                    id = "site_list_empty",
                    title = getString(R.string.settings_site_settings_empty),
                    summary = getString(R.string.settings_site_settings_empty_desc),
                    onClick = {},
                    clickable = false
                )
            )
        }
        return latestSiteConfigs.map { entity ->
            SettingRow.ActionRow(
                id = "site_cfg_${entity.domain}",
                title = entity.domain,
                onClick = { startActivity(SiteSettingsActivity.createIntent(this, entity.domain)) },
                iconRes = R.drawable.ic_sym_public,
                showChevron = true
            )
        }
    }

    private fun buildPrivacyRows(snapshot: BrowserSettingsSnapshot): List<SettingRow> = listOf(
        SettingRow.Header("h_privacy_protect", getString(R.string.settings_privacy_group_protect)),
        SettingRow.SwitchRow(
            id = "dnt",
            title = getString(R.string.settings_dnt),
            checked = snapshot.doNotTrack,
            onToggle = { checked -> updatePref { preferences.setDoNotTrack(checked) } }
        ),
        SettingRow.SwitchRow(
            id = "disable_webrtc",
            title = getString(R.string.settings_disable_webrtc),
            summary = getString(R.string.settings_disable_webrtc_desc),
            checked = snapshot.disableWebRtc,
            onToggle = { checked -> updatePref { preferences.setDisableWebRtc(checked) } }
        ),
        SettingRow.SwitchRow(
            id = "gpc",
            title = getString(R.string.settings_gpc),
            summary = getString(R.string.settings_gpc_desc),
            checked = snapshot.globalPrivacyControl,
            onToggle = { checked -> updatePref { preferences.setGlobalPrivacyControl(checked) } }
        ),
        SettingRow.Header("h_privacy_content", getString(R.string.settings_group_web)),
        SettingRow.SwitchRow(
            id = "javascript",
            title = getString(R.string.settings_javascript),
            checked = snapshot.javascriptEnabled,
            onToggle = { checked -> updatePref { preferences.setJavascriptEnabled(checked) } }
        ),
        SettingRow.SingleChoiceRow(
            id = "cookies",
            title = getString(R.string.settings_cookies),
            currentLabel = when (snapshot.cookiePolicy) {
                BrowserSettingsSnapshot.COOKIE_BLOCK_THIRD_PARTY -> getString(R.string.cookie_policy_block_third_party)
                BrowserSettingsSnapshot.COOKIE_BLOCK_ALL -> getString(R.string.cookie_policy_block)
                else -> getString(R.string.cookie_policy_allow)
            },
            options = listOf(
                getString(R.string.cookie_policy_allow),
                getString(R.string.cookie_policy_block_third_party),
                getString(R.string.cookie_policy_block)
            ),
            selectedIndex = snapshot.cookiePolicy.coerceIn(0, 2),
            onSelected = { idx -> updatePref { preferences.setCookiePolicy(idx) } }
        ),
        SettingRow.SingleChoiceRow(
            id = "images",
            title = getString(R.string.image_mode_dialog_title),
            currentLabel = when (snapshot.imageLoadMode) {
                BrowserSettingsSnapshot.IMAGE_MODE_NONE -> getString(R.string.image_mode_none)
                BrowserSettingsSnapshot.IMAGE_MODE_WIFI_ONLY -> getString(R.string.image_mode_wifi_only)
                else -> getString(R.string.image_mode_all)
            },
            options = listOf(
                getString(R.string.image_mode_all),
                getString(R.string.image_mode_none),
                getString(R.string.image_mode_wifi_only)
            ),
            selectedIndex = snapshot.imageLoadMode.coerceIn(0, 2),
            onSelected = { idx -> updatePref { preferences.setImageLoadMode(idx) } }
        )
    )

    private fun buildAdvancedRows(snapshot: BrowserSettingsSnapshot): List<SettingRow> {
        val currentProxyLabel = snapshot.customProxySpec.ifBlank { getString(R.string.settings_proxy_direct) }
        return listOf(
            SettingRow.Header("h_advanced", getString(R.string.settings_advanced_group)),
            SettingRow.SwitchRow(
                id = "force_zoom",
                title = getString(R.string.settings_force_zoom),
                checked = snapshot.forceZoom,
                onToggle = { checked -> updatePref { preferences.setForceZoom(checked) } }
            ),
            SettingRow.SwitchRow(
                id = "volume_key_scroll",
                title = getString(R.string.settings_volume_key_scroll),
                summary = getString(R.string.settings_volume_key_scroll_desc),
                checked = snapshot.volumeKeyPageScroll,
                onToggle = { checked -> updatePref { preferences.setVolumeKeyPageScroll(checked) } }
            ),
            SettingRow.SwitchRow(
                id = "auto_show_sniff",
                title = getString(R.string.settings_auto_show_sniff),
                summary = getString(R.string.settings_auto_show_sniff_desc),
                checked = snapshot.autoShowSniffButton,
                onToggle = { checked -> updatePref { preferences.setAutoShowSniffButton(checked) } }
            ),
            SettingRow.SwitchRow(
                id = "web_debug",
                title = getString(R.string.settings_web_debug),
                checked = snapshot.webDebuggingEnabled,
                onToggle = { checked ->
                    WebView.setWebContentsDebuggingEnabled(checked)
                    updatePref { preferences.setWebDebuggingEnabled(checked) }
                    if (checked) {
                        MaterialAlertDialogBuilder(this)
                            .setTitle(R.string.settings_web_debug)
                            .setMessage(R.string.settings_web_debug_dialog_msg)
                            .setPositiveButton(android.R.string.ok, null)
                            .show()
                    }
                }
            ),
            SettingRow.SwitchRow(
                id = "disable_custom_tabs",
                title = getString(R.string.settings_disable_custom_tabs),
                summary = getString(R.string.settings_disable_custom_tabs_desc),
                checked = snapshot.disableCustomTabs,
                onToggle = { checked -> updatePref { preferences.setDisableCustomTabs(checked) } }
            ),
            SettingRow.SwitchRow(
                id = "ignore_ssl",
                title = getString(R.string.settings_ignore_ssl),
                summary = getString(R.string.settings_ignore_ssl_desc),
                checked = snapshot.ignoreSslErrors,
                onToggle = { checked ->
                    if (checked) {
                        MaterialAlertDialogBuilder(this)
                            .setTitle(R.string.settings_ignore_ssl_confirm_title)
                            .setMessage(R.string.settings_ignore_ssl_confirm_msg)
                            .setPositiveButton(android.R.string.ok) { _, _ ->
                                updatePref { preferences.setIgnoreSslErrors(true) }
                            }
                            .setNegativeButton(android.R.string.cancel) { _, _ ->
                                latestSnapshot?.let { rebuildModels(it); renderVisibleRows() }
                                adapter.notifyDataSetChanged()
                            }
                            .setOnCancelListener {
                                latestSnapshot?.let { rebuildModels(it); renderVisibleRows() }
                                adapter.notifyDataSetChanged()
                            }
                            .show()
                    } else {
                        updatePref { preferences.setIgnoreSslErrors(false) }
                    }
                }
            ),
            SettingRow.Header("h_network", getString(R.string.settings_group_network)),
            SettingRow.ActionRow(
                id = "custom_proxy",
                title = getString(R.string.settings_proxy),
                summary = currentProxyLabel,
                onClick = { showProxyDialog(snapshot.customProxySpec) }
            )
        )
    }

    private fun buildDeveloperRows(snapshot: BrowserSettingsSnapshot): List<SettingRow> {
        val serverUrl = DebugLabServer.currentUrl()
        val rows = mutableListOf<SettingRow>(
            SettingRow.Header("h_dev_playground", getString(R.string.dev_group_playground)),
            SettingRow.ActionRow(
                id = "dev_open_test_page",
                title = getString(R.string.dev_open_test_page),
                summary = if (serverUrl != null) {
                    getString(R.string.dev_test_page_running_desc, serverUrl)
                } else {
                    getString(R.string.dev_test_page_idle_desc)
                },
                onClick = {
                    val appContext = applicationContext
                    lifecycleScope.launch {
                        val url = withContext(Dispatchers.IO) {
                            DebugLabServer.ensureStarted(appContext)
                        }
                        if (isFinishing || isDestroyed) return@launch
                        if (url.isNullOrBlank()) {
                            Toast.makeText(
                                this@SettingsActivity,
                                R.string.dev_server_start_failed_toast,
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            startActivity(ShellIntents.openUrl(this@SettingsActivity, url, newTab = true, source = "dev_lab"))
                            finish()
                        }
                    }
                },
                showChevron = true
            )
        )
        if (serverUrl != null) {
            rows += SettingRow.ActionRow(
                id = "dev_stop_test_server",
                title = getString(R.string.dev_stop_test_server),
                summary = getString(R.string.dev_stop_test_server_desc),
                onClick = {
                    DebugLabServer.stop()
                    latestSnapshot?.let {
                        rebuildModels(it)
                        renderVisibleRows()
                    }
                    Toast.makeText(this, R.string.dev_server_stopped_toast, Toast.LENGTH_SHORT).show()
                }
            )
        }
        rows += listOf(
            SettingRow.ActionRow(
                id = "dev_open_error_page",
                title = getString(R.string.dev_open_error_page),
                summary = getString(R.string.dev_open_error_page_desc),
                onClick = {
                    val errorUrl = InternalPageRoutes.buildErrorPageUrl(
                        "https://unreachable.hoshimi.test/",
                        -2,
                        "ERR_NAME_NOT_RESOLVED"
                    )
                    startActivity(ShellIntents.openUrl(this, errorUrl, newTab = true, source = "dev_lab"))
                    finish()
                },
                showChevron = true
            ),
            SettingRow.Header("h_dev_state", getString(R.string.dev_group_state)),
            SettingRow.ActionRow(
                id = "dev_replay_welcome",
                title = getString(R.string.dev_replay_welcome),
                summary = getString(R.string.dev_replay_welcome_desc),
                onClick = {
                    OnboardingStore.reset(this)
                    startActivity(WelcomeActivity.createIntent(this))
                    finish()
                },
                showChevron = true
            ),
            SettingRow.ActionRow(
                id = "dev_reset_hints",
                title = getString(R.string.dev_reset_hints),
                summary = getString(R.string.dev_reset_hints_desc),
                onClick = {
                    lifecycleScope.launch {
                        withContext(Dispatchers.IO) {
                            preferences.resetOneTimeHints()
                        }
                        if (!isFinishing && !isDestroyed) {
                            Toast.makeText(this@SettingsActivity, R.string.dev_reset_hints_toast, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            ),
            SettingRow.ActionRow(
                id = "dev_clear_caches",
                title = getString(R.string.dev_clear_caches),
                summary = getString(R.string.dev_clear_caches_desc),
                onClick = {
                    val appCacheDir = cacheDir
                    lifecycleScope.launch {
                        val deletedFiles = withContext(Dispatchers.IO) {
                            runCatching { faviconCache.clearAll() }
                            val sharedDir = File(appCacheDir, "shared_images")
                            val files = sharedDir.listFiles().orEmpty()
                            var count = 0
                            files.forEach { if (it.delete()) count++ }
                            count
                        }
                        if (!isFinishing && !isDestroyed) {
                            Toast.makeText(
                                this@SettingsActivity,
                                getString(R.string.dev_clear_caches_toast, deletedFiles),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            ),
            SettingRow.Header("h_dev_diag", getString(R.string.dev_group_diagnostics)),
            SettingRow.SwitchRow(
                id = "dev_web_debug",
                title = getString(R.string.settings_web_debug),
                checked = snapshot.webDebuggingEnabled,
                onToggle = { checked ->
                    WebView.setWebContentsDebuggingEnabled(checked)
                    updatePref { preferences.setWebDebuggingEnabled(checked) }
                }
            ),
            SettingRow.ActionRow(
                id = "dev_runtime_info",
                title = getString(R.string.dev_runtime_info),
                summary = getString(R.string.dev_runtime_info_desc),
                onClick = { showRuntimeDiagnosticsDialog(snapshot) },
                showChevron = true
            )
        )
        return rows
    }

    private fun showRuntimeDiagnosticsDialog(snapshot: BrowserSettingsSnapshot) {
        lifecycleScope.launch {
            val report = withContext(Dispatchers.IO) {
                val bookmarkCount = runCatching { database.bookmarkDao().getAllItems().size }.getOrDefault(-1)
                val historyCount = runCatching { database.historyDao().count() }.getOrDefault(-1)
                val tabCount = runCatching { database.tabDao().getAll().size }.getOrDefault(-1)
                val siteConfCount = runCatching { siteConfDao.getAll().size }.getOrDefault(-1)
                val scriptCount = runCatching { database.userScriptDao().getAllScripts().size }.getOrDefault(-1)
                val passCount = runCatching { database.passwordDao().getAll().size }.getOrDefault(-1)
                val downloadCount = runCatching { database.downloadDao().observeTasks().first().size }.getOrDefault(-1)
                val searchHistorySize = runCatching { searchHistoryStore.count() }.getOrDefault(-1)

                val runtime = Runtime.getRuntime()
                val usedMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)
                val maxMb = runtime.maxMemory() / (1024 * 1024)
                val features = listOf(
                    WebViewFeature.DOCUMENT_START_SCRIPT,
                    WebViewFeature.MULTI_PROFILE,
                    WebViewFeature.ALGORITHMIC_DARKENING,
                    WebViewFeature.FORCE_DARK,
                    WebViewFeature.FORCE_DARK_STRATEGY,
                    WebViewFeature.VISUAL_STATE_CALLBACK,
                    WebViewFeature.PROXY_OVERRIDE
                )

                val kernelSummary = cachedWebViewKernelSummary
                    ?: WebViewKernelInfo.resolve(this@SettingsActivity).also {
                        cachedWebViewKernelSummary = it
                    }
                buildString {
                    appendLine("=== 构建与设备 ===")
                    appendLine("版本: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) / ${if (BuildConfig.DEBUG) "Debug" else "Release"}")
                    appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
                    appendLine("ABI: ${Build.SUPPORTED_ABIS.joinToString(", ")}")
                    appendLine("堆内存: ${usedMb} MB / ${maxMb} MB")
                    appendLine()
                    appendLine("=== WebView ===")
                    appendLine("内核: $kernelSummary")
                    features.forEach { flag ->
                        val supported = runCatching { WebViewFeature.isFeatureSupported(flag) }.getOrDefault(false)
                        appendLine("  $flag: $supported")
                    }
                    appendLine()
                    appendLine("=== 数据库计数 ===")
                    appendLine("书签: $bookmarkCount")
                    appendLine("历史: $historyCount")
                    appendLine("标签页(持久): $tabCount")
                    appendLine("网站设定: $siteConfCount")
                    appendLine("用户脚本: $scriptCount")
                    appendLine("保存密码: $passCount")
                    appendLine("下载任务: $downloadCount")
                    appendLine("搜索历史: $searchHistorySize")
                    appendLine()
                    appendLine("=== 当前状态 ===")
                    appendLine("主题色: ${snapshot.themeColorId}")
                    appendLine("深色模式: ${snapshot.nightMode} (强制网页暗色: ${snapshot.forceWebDark})")
                    appendLine("UA 模式: ${snapshot.userAgentMode} (桌面 UA: ${snapshot.desktopUserAgentMode})")
                    appendLine("代理: ${snapshot.customProxySpec.ifBlank { "直连" }}")
                    appendLine("测试服务: ${DebugLabServer.currentUrl() ?: "未启动"}")
                }
            }
            if (isFinishing || isDestroyed) return@launch
            val pad = (20 * resources.displayMetrics.density).toInt()
            val textView = TextView(this@SettingsActivity).apply {
                text = report
                textSize = 12f
                typeface = android.graphics.Typeface.MONOSPACE
                setTextIsSelectable(true)
                setPadding(pad, pad / 2, pad, pad / 2)
            }
            val scroll = ScrollView(this@SettingsActivity).apply { addView(textView) }
            MaterialAlertDialogBuilder(this@SettingsActivity)
                .setTitle(R.string.dev_runtime_info_title)
                .setView(scroll)
                .setNeutralButton(R.string.dev_copy_all) { _, _ ->
                    val cm = getSystemService(ClipboardManager::class.java)
                    cm?.setPrimaryClip(ClipData.newPlainText("Hoshimi Diagnostics", report))
                    Toast.makeText(this@SettingsActivity, R.string.pass_copied_toast, Toast.LENGTH_SHORT).show()
                }
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }
    }

    private fun buildAboutRows(): List<SettingRow> {
        val versionSummary = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
        val developerHandle = getString(R.string.about_developer_handle)
        val repoUrl = getString(R.string.about_repo_url)

        val rows = mutableListOf<SettingRow>(
            SettingRow.BrandHeroRow(
                id = "about_brand_hero",
                title = "星見",
                subtitle = "HOSHIMI",
                versionText = versionSummary
            )
        )
        val gleaning = currentGleaning ?: GleaningsRepository.randomEntry(this)?.also {
            currentGleaning = it
        }
        if (gleaning != null) {
            rows += SettingRow.Header("h_about_gleanings", getString(R.string.about_group_gleanings))
            rows += SettingRow.GleaningRow(
                id = "about_gleaning_verse",
                content = gleaning.content,
                source = gleaning.source,
                onClick = {
                    currentGleaning = GleaningsRepository.randomEntry(this, excludeContent = gleaning.content)
                    latestSnapshot?.let {
                        rebuildModels(it)
                        renderVisibleRows()
                    }
                }
            )
        }
        rows += listOf(
            SettingRow.Header("h_about_app", getString(R.string.about_group_app)),
            SettingRow.ActionRow(
                id = "about_developer",
                title = getString(R.string.about_developer_title),
                summary = developerHandle,
                onClick = {
                    startActivity(ShellIntents.openUrl(this, DEVELOPER_GITHUB_URL, newTab = true, source = "about"))
                    finish()
                },
                iconRes = R.drawable.avatar_developer,
                showChevron = true,
                tintIcon = false,
                isAvatarIcon = true
            ),
            SettingRow.ActionRow(
                id = "about_build_type",
                title = getString(R.string.about_build_type_title),
                summary = if (BuildConfig.DEBUG) "Debug" else "Release",
                onClick = {},
                iconRes = R.drawable.ic_sym_build,
                clickable = false
            ),
            SettingRow.ActionRow(
                id = "about_webview_kernel",
                title = getString(R.string.about_webview_kernel_title),
                summary = cachedWebViewKernelSummary ?: WebViewKernelInfo.resolve(this).also {
                    cachedWebViewKernelSummary = it
                },
                onClick = {},
                iconRes = R.drawable.ic_sym_chrome,
                clickable = false
            ),
            SettingRow.Header("h_about_oss", getString(R.string.about_group_oss)),
            SettingRow.ActionRow(
                id = "about_repo",
                title = getString(R.string.about_repo_title),
                summary = repoUrl,
                onClick = {
                    startActivity(ShellIntents.openUrl(this, repoUrl, newTab = true, source = "about"))
                    finish()
                },
                iconRes = R.drawable.ic_sym_github,
                showChevron = true
            ),
            SettingRow.ActionRow(
                id = "about_license",
                title = getString(R.string.about_license_title),
                summary = getString(R.string.about_license_summary),
                onClick = {
                    startActivity(ShellIntents.openUrl(this, LICENSE_URL, newTab = true, source = "about"))
                    finish()
                },
                iconRes = R.drawable.ic_sym_license,
                showChevron = true
            ),
            SettingRow.ActionRow(
                id = "about_terms",
                title = getString(R.string.about_terms_title),
                onClick = { LegalDocuments.showTermsDialog(this) },
                iconRes = R.drawable.ic_sym_description,
                showChevron = true
            ),
            SettingRow.ActionRow(
                id = "about_privacy",
                title = getString(R.string.about_privacy_title),
                onClick = { LegalDocuments.showPrivacyDialog(this) },
                iconRes = R.drawable.ic_sym_policy,
                showChevron = true
            ),
            SettingRow.ActionRow(
                id = "about_oss_licenses",
                title = getString(R.string.about_oss_licenses_title),
                onClick = { openCategory(SettingsCategory.OSS_LICENSES) },
                iconRes = R.drawable.ic_sym_gavel,
                showChevron = true
            )
        )
        return rows
    }

    private fun buildOssLicensesRows(): List<SettingRow> {
        return OssLicensesCatalog.thirdPartyNotices.map { notice ->
            SettingRow.ActionRow(
                id = notice.id,
                title = notice.name,
                summary = "${notice.author}\n${notice.licenseName}",
                onClick = { showOssLicenseDetailDialog(notice) },
                iconRes = if (notice.id == "oss_wenkai_font") {
                    R.drawable.ic_sym_font_download
                } else {
                    R.drawable.ic_sym_code
                },
                showChevron = true
            )
        }
    }

    private fun currentSearchEngineLabel(template: String): String =
        searchEngines.firstOrNull { it.second == template }?.first
            ?: getString(R.string.settings_engine_custom)

    private fun showUserAgentDialog(
        snapshot: BrowserSettingsSnapshot,
        uaOptions: List<Pair<String, String>>
    ) {
        val currentIdx = uaOptions.indexOfFirst { it.first == snapshot.userAgentMode }.coerceAtLeast(0)
        MaterialDialogChoices.showSingleChoice(
            context = this,
            titleRes = R.string.settings_ua_title,
            options = uaOptions.map { it.second },
            selectedIndex = currentIdx
        ) { which ->
            val chosen = uaOptions[which].first
            if (chosen == BrowserSettingsSnapshot.UA_CUSTOM) {
                showTextInputDialog(
                    titleRes = R.string.settings_ua_title,
                    hint = getString(R.string.settings_ua_custom_hint),
                    initialValue = snapshot.customUserAgent
                ) { value ->
                    updatePref {
                        preferences.setCustomUserAgent(value)
                        preferences.setUserAgentMode(
                            if (value.isBlank()) BrowserSettingsSnapshot.UA_DEFAULT
                            else BrowserSettingsSnapshot.UA_CUSTOM
                        )
                    }
                }
            } else {
                updatePref { preferences.setUserAgentMode(chosen) }
            }
        }
    }

    private fun showDesktopUserAgentDialog(
        snapshot: BrowserSettingsSnapshot,
        desktopUaOptions: List<Pair<String, String>>
    ) {
        val currentIdx = desktopUaOptions.indexOfFirst { it.first == snapshot.desktopUserAgentMode }.coerceAtLeast(0)
        MaterialDialogChoices.showSingleChoice(
            context = this,
            titleRes = R.string.settings_desktop_ua_title,
            options = desktopUaOptions.map { it.second },
            selectedIndex = currentIdx
        ) { which ->
            val chosen = desktopUaOptions[which].first
            if (chosen == BrowserSettingsSnapshot.DESKTOP_UA_CUSTOM) {
                showTextInputDialog(
                    titleRes = R.string.settings_desktop_ua_title,
                    hint = getString(R.string.settings_ua_custom_hint),
                    initialValue = snapshot.customDesktopUserAgent
                ) { value ->
                    updatePref {
                        preferences.setCustomDesktopUserAgent(value)
                        preferences.setDesktopUserAgentMode(
                            if (value.isBlank()) BrowserSettingsSnapshot.DESKTOP_UA_LINUX_CHROME
                            else BrowserSettingsSnapshot.DESKTOP_UA_CUSTOM
                        )
                    }
                }
            } else {
                updatePref { preferences.setDesktopUserAgentMode(chosen) }
            }
        }
    }

    private fun showHomePageDialog(
        snapshot: BrowserSettingsSnapshot,
        homeOptions: List<Pair<String, String>>
    ) {
        val currentIdx = homeOptions.indexOfFirst { it.first == snapshot.homePageMode }.coerceAtLeast(0)
        MaterialDialogChoices.showSingleChoice(
            context = this,
            titleRes = R.string.settings_home_page,
            options = homeOptions.map { it.second },
            selectedIndex = currentIdx
        ) { which ->
            val chosen = homeOptions[which].first
            if (chosen == BrowserSettingsSnapshot.HOME_CUSTOM) {
                showTextInputDialog(
                    titleRes = R.string.settings_home_page,
                    hint = getString(R.string.settings_home_custom_hint),
                    initialValue = snapshot.customHomePageUrl
                ) { value ->
                    updatePref {
                        preferences.setCustomHomePageUrl(value)
                        preferences.setHomePageMode(
                            if (value.isBlank()) BrowserSettingsSnapshot.HOME_DEFAULT
                            else BrowserSettingsSnapshot.HOME_CUSTOM
                        )
                    }
                }
            } else {
                updatePref { preferences.setHomePageMode(chosen) }
            }
        }
    }

    private fun showSearchEngineDialog(currentTemplate: String) {
        val labels = searchEngines.map { it.first } + getString(R.string.settings_engine_custom)
        val currentIdx = searchEngines.indexOfFirst { it.second == currentTemplate }
            .takeIf { it >= 0 } ?: searchEngines.size
        MaterialDialogChoices.showSingleChoice(
            context = this,
            titleRes = R.string.settings_search_engine,
            options = labels,
            selectedIndex = currentIdx
        ) { which ->
            if (which == searchEngines.size) {
                showTextInputDialog(
                    titleRes = R.string.settings_search_engine,
                    hint = getString(R.string.settings_engine_custom_hint),
                    initialValue = if (searchEngines.none { it.second == currentTemplate }) currentTemplate else ""
                ) { value ->
                    if (value.isNotBlank()) {
                        updatePref { preferences.setDefaultSearchEngineUrl(value) }
                    }
                }
            } else {
                val template = searchEngines[which].second
                updatePref { preferences.setDefaultSearchEngineUrl(template) }
            }
        }
    }

    private fun showSearchSuggestionsDialog(currentMask: Int) {
        val items = listOf(
            BrowserSettingsSnapshot.SUGGEST_TABS to getString(R.string.settings_suggest_tabs),
            BrowserSettingsSnapshot.SUGGEST_BOOKMARKS to getString(R.string.settings_suggest_bookmarks),
            BrowserSettingsSnapshot.SUGGEST_HISTORY to getString(R.string.settings_suggest_history),
            BrowserSettingsSnapshot.SUGGEST_ENGINE to getString(R.string.settings_suggest_engine)
        )
        val checked = BooleanArray(items.size) { i -> (currentMask and items[i].first) != 0 }
        MaterialDialogChoices.showMultiChoice(
            context = this,
            titleRes = R.string.settings_search_suggestions,
            options = items.map { it.second },
            checked = checked
        ) { result ->
            var newMask = 0
            items.forEachIndexed { idx, pair ->
                if (result[idx]) newMask = newMask or pair.first
            }
            updatePref { preferences.setSearchSuggestionsMask(newMask) }
        }
    }

    private fun describeSuggestionsMask(mask: Int): String {
        val labels = mutableListOf<String>()
        if ((mask and BrowserSettingsSnapshot.SUGGEST_TABS) != 0) labels += getString(R.string.settings_suggest_tabs)
        if ((mask and BrowserSettingsSnapshot.SUGGEST_BOOKMARKS) != 0) labels += getString(R.string.settings_suggest_bookmarks)
        if ((mask and BrowserSettingsSnapshot.SUGGEST_HISTORY) != 0) labels += getString(R.string.settings_suggest_history)
        if ((mask and BrowserSettingsSnapshot.SUGGEST_ENGINE) != 0) labels += getString(R.string.settings_suggest_engine)
        return if (labels.isEmpty()) getString(R.string.settings_suggest_none) else labels.joinToString("/")
    }

    private fun clearItems(): List<Pair<Int, String>> = listOf(
        BrowserSettingsSnapshot.CLEAR_CACHE to getString(R.string.settings_clear_opt_cache),
        BrowserSettingsSnapshot.CLEAR_COOKIES to getString(R.string.settings_clear_opt_cookies),
        BrowserSettingsSnapshot.CLEAR_STORAGE to getString(R.string.settings_clear_opt_storage),
        BrowserSettingsSnapshot.CLEAR_HISTORY to getString(R.string.settings_clear_opt_history),
        BrowserSettingsSnapshot.CLEAR_SEARCH_HISTORY to getString(R.string.settings_clear_opt_search_history),
        BrowserSettingsSnapshot.CLEAR_FAVICONS to getString(R.string.settings_clear_opt_favicons),
        BrowserSettingsSnapshot.CLEAR_PASSWORDS to getString(R.string.settings_clear_opt_passwords)
    )

    private fun describeClearMask(mask: Int): String {
        val labels = clearItems().filter { (mask and it.first) != 0 }.map { it.second }
        return if (labels.isEmpty()) getString(R.string.settings_clear_on_exit_none) else labels.joinToString("、")
    }

    private fun showClearDataDialog() {
        val items = clearItems()
        val ranges = listOf(
            ClearTimeRange.LAST_HOUR to getString(R.string.clear_range_last_hour),
            ClearTimeRange.TODAY to getString(R.string.clear_range_today),
            ClearTimeRange.TODAY_AND_YESTERDAY to getString(R.string.clear_range_today_and_yesterday),
            ClearTimeRange.LAST_7_DAYS to getString(R.string.clear_range_last_7_days),
            ClearTimeRange.ALL_TIME to getString(R.string.clear_range_all_time)
        )
        var selectedRangeIdx = ranges.lastIndex
        val defaultMask = BrowserSettingsSnapshot.CLEAR_CACHE or BrowserSettingsSnapshot.CLEAR_HISTORY
        val state = BooleanArray(items.size) { i -> (defaultMask and items[i].first) != 0 }

        val density = resources.displayMetrics.density
        val padH = (24 * density).toInt()
        val padV = (8 * density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, padV, 0, padV / 2)
        }
        val rangeValue = TextView(this).apply {
            text = ranges[selectedRangeIdx].second
            setTextAppearance(R.style.TextAppearance_Hoshimi_BodyMedium)
            setTextColor(io.github.daisukikaffuchino.hoshimi.ui.ThemeAttrColors.primary(this@SettingsActivity))
        }
        val rangeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            minimumHeight = (52 * density).toInt()
            setPadding(padH, 0, padH, 0)
            val tv = android.util.TypedValue()
            if (theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) {
                setBackgroundResource(tv.resourceId)
            }
            addView(
                TextView(this@SettingsActivity).apply {
                    text = getString(R.string.settings_clear_time_range)
                    setTextAppearance(R.style.TextAppearance_Hoshimi_BodyLarge)
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
            addView(rangeValue)
            setOnClickListener {
                MaterialDialogChoices.showSingleChoice(
                    context = this@SettingsActivity,
                    titleRes = R.string.settings_clear_time_range,
                    options = ranges.map { it.second },
                    selectedIndex = selectedRangeIdx
                ) { which ->
                    selectedRangeIdx = which
                    rangeValue.text = ranges[which].second
                }
            }
        }
        root.addView(rangeRow)
        val divider = View(this).apply {
            setBackgroundColor(ContextCompat.getColor(this@SettingsActivity, R.color.md_theme_outlineVariant))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (1 * density).toInt().coerceAtLeast(1)
            ).apply {
                setMargins(padH, (4 * density).toInt(), padH, (4 * density).toInt())
            }
        }
        root.addView(divider)

        items.forEachIndexed { idx, (_, label) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                minimumHeight = (48 * density).toInt()
                setPadding(padH, 0, padH, 0)
                val tv = android.util.TypedValue()
                if (theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) {
                    setBackgroundResource(tv.resourceId)
                }
            }
            val cb = MaterialCheckBox(this).apply {
                isChecked = state[idx]
                isClickable = false
                isFocusable = false
                minWidth = 0
                minHeight = 0
                minimumWidth = 0
                minimumHeight = 0
            }
            val labelTv = TextView(this).apply {
                text = label
                setTextAppearance(R.style.TextAppearance_Hoshimi_BodyLarge)
                setPadding((12 * density).toInt(), 0, 0, 0)
            }
            row.addView(cb)
            row.addView(labelTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.setOnClickListener {
                state[idx] = !state[idx]
                cb.isChecked = state[idx]
            }
            root.addView(row)
        }

        val scroll = ScrollView(this).apply { addView(root) }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_clear_data)
            .setView(scroll)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                var mask = 0
                items.forEachIndexed { idx, pair -> if (state[idx]) mask = mask or pair.first }
                if (mask != 0) {
                    val chosenRange = ranges[selectedRangeIdx].first
                    lifecycleScope.launch {
                        browserDataCleaner.clear(mask, timeRange = chosenRange) {
                            WebView(this@SettingsActivity).apply {
                                clearCache(true)
                                destroy()
                            }
                        }
                        if ((mask and BrowserSettingsSnapshot.CLEAR_SEARCH_HISTORY) != 0) {
                            searchHistoryCount = searchHistoryStore.count()
                            latestSnapshot?.let { rebuildModels(it); renderVisibleRows() }
                        }
                        Toast.makeText(this@SettingsActivity, R.string.settings_clear_done_toast, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showClearOnExitDialog(currentMask: Int) {
        val items = clearItems()
        val checked = BooleanArray(items.size) { i -> (currentMask and items[i].first) != 0 }
        MaterialDialogChoices.showMultiChoice(
            context = this,
            titleRes = R.string.settings_clear_on_exit,
            options = items.map { it.second },
            checked = checked
        ) { result ->
            var mask = 0
            items.forEachIndexed { idx, pair -> if (result[idx]) mask = mask or pair.first }
            updatePref { preferences.setClearOnExitMask(mask) }
        }
    }

    private fun requestDefaultBrowserRole() {
        val roleManager = getSystemService(RoleManager::class.java)
        if (roleManager == null || !roleManager.isRoleAvailable(RoleManager.ROLE_BROWSER)) {
            Toast.makeText(this, R.string.settings_default_browser_unsupported, Toast.LENGTH_SHORT).show()
            return
        }
        if (roleManager.isRoleHeld(RoleManager.ROLE_BROWSER)) {
            Toast.makeText(this, R.string.settings_default_browser_already, Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            defaultBrowserLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_BROWSER))
        }.onFailure {
            Toast.makeText(this, R.string.settings_default_browser_unsupported, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showTextInputDialog(
        titleRes: Int,
        hint: String,
        initialValue: String,
        onConfirm: (String) -> Unit
    ) {
        val (field, input) = MaterialDialogInputs.createField(
            context = this,
            hint = hint,
            initialValue = initialValue
        )
        val wrapper = MaterialDialogInputs.createContainer(this, field)
        MaterialAlertDialogBuilder(this)
            .setTitle(titleRes)
            .setView(wrapper)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                onConfirm(input.text?.toString()?.trim().orEmpty())
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showOssLicenseDetailDialog(notice: OssLibraryNotice) {
        val padH = (20f * resources.displayMetrics.density).toInt()
        val padV = (12f * resources.displayMetrics.density).toInt()
        val content = TextView(this).apply {
            setPadding(padH, padV, padH, padV)
            setTextIsSelectable(true)
            setTextAppearance(R.style.TextAppearance_Hoshimi_BodySmall)
            setLineSpacing(0f, 1.25f)
            text = buildString {
                append(notice.author).append('\n')
                append(notice.licenseName).append('\n')
                append(notice.projectUrl).append("\n\n")
                append(notice.licenseBody)
            }
        }
        val scroll = ScrollView(this).apply { addView(content) }
        MaterialAlertDialogBuilder(this)
            .setTitle(notice.name)
            .setView(scroll)
            .setPositiveButton(android.R.string.ok, null)
            .setNeutralButton(R.string.about_oss_visit_homepage) { _, _ ->
                startActivity(ShellIntents.openUrl(this, notice.projectUrl, newTab = true, source = "oss"))
                finish()
            }
            .show()
    }

    private fun showProxyDialog(currentSpec: String) {
        val (field, input) = MaterialDialogInputs.createField(
            context = this,
            hint = "http://127.0.0.1:7890 / socks5://127.0.0.1:1080",
            initialValue = currentSpec
        )
        val wrapper = MaterialDialogInputs.createContainer(this, field)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_proxy)
            .setMessage(R.string.settings_proxy_dialog_hint)
            .setView(wrapper)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val raw = input.text?.toString()?.trim().orEmpty()
                val parsed = ProxyConfig.parse(raw)
                val normalizedSpec = parsed.toWebViewProxyUrl().orEmpty()
                if (raw.isNotEmpty() && !parsed.isEnabled) {
                    Toast.makeText(this, R.string.settings_proxy_invalid, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                proxyManager.apply(parsed)
                updatePref { preferences.setCustomProxySpec(normalizedSpec) }
                Toast.makeText(this, R.string.settings_proxy_applied, Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton(R.string.settings_proxy_direct) { _, _ ->
                proxyManager.apply(ProxyConfig())
                updatePref { preferences.setCustomProxySpec("") }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun describeVideoGesturesMask(mask: Int): String {
        val parts = ArrayList<String>(4)
        if ((mask and BrowserSettingsSnapshot.VIDEO_GESTURE_SEEK) != 0) parts += getString(R.string.video_gesture_seek)
        if ((mask and BrowserSettingsSnapshot.VIDEO_GESTURE_BRIGHTNESS) != 0) parts += getString(R.string.video_gesture_brightness)
        if ((mask and BrowserSettingsSnapshot.VIDEO_GESTURE_VOLUME) != 0) parts += getString(R.string.video_gesture_volume)
        if ((mask and BrowserSettingsSnapshot.VIDEO_GESTURE_HOLD_SPEED) != 0) parts += getString(R.string.video_gesture_hold_speed)
        return if (parts.isEmpty()) getString(R.string.video_gestures_none) else parts.joinToString(" · ")
    }

    private fun showVideoGesturesDialog(currentMask: Int) {
        val labels = arrayOf(
            getString(R.string.video_gesture_seek),
            getString(R.string.video_gesture_brightness),
            getString(R.string.video_gesture_volume),
            getString(R.string.video_gesture_hold_speed)
        )
        val flags = intArrayOf(
            BrowserSettingsSnapshot.VIDEO_GESTURE_SEEK,
            BrowserSettingsSnapshot.VIDEO_GESTURE_BRIGHTNESS,
            BrowserSettingsSnapshot.VIDEO_GESTURE_VOLUME,
            BrowserSettingsSnapshot.VIDEO_GESTURE_HOLD_SPEED
        )
        val checked = BooleanArray(flags.size) { idx -> (currentMask and flags[idx]) != 0 }
        MaterialDialogChoices.showMultiChoice(
            context = this,
            titleRes = R.string.settings_video_gestures,
            options = labels.toList(),
            checked = checked
        ) { result ->
            var next = 0
            flags.forEachIndexed { idx, flag -> if (result[idx]) next = next or flag }
            updatePref { preferences.setVideoGestureMask(next) }
        }
    }

    private fun translateProviderLabel(provider: String): String = when (provider) {
        BrowserSettingsSnapshot.TRANSLATE_PROVIDER_CAIYUN -> getString(R.string.translate_provider_caiyun)
        BrowserSettingsSnapshot.TRANSLATE_PROVIDER_GOOGLE -> getString(R.string.translate_provider_google)
        else -> getString(R.string.translate_provider_microsoft)
    }

    private fun buildTranslationRows(snapshot: BrowserSettingsSnapshot): List<SettingRow> {
        val providers = listOf(
            BrowserSettingsSnapshot.TRANSLATE_PROVIDER_MICROSOFT to getString(R.string.translate_provider_microsoft),
            BrowserSettingsSnapshot.TRANSLATE_PROVIDER_CAIYUN to getString(R.string.translate_provider_caiyun),
            BrowserSettingsSnapshot.TRANSLATE_PROVIDER_GOOGLE to getString(R.string.translate_provider_google)
        )
        val providerIdx = providers.indexOfFirst { it.first == snapshot.translateProvider }.coerceAtLeast(0)

        val languages = WebPageTranslator.SUPPORTED_LANGUAGES
        val langIdx = languages.indexOfFirst {
            it.id.equals(snapshot.translateTargetLang, ignoreCase = true)
        }.coerceAtLeast(0)

        val displayModes = listOf(
            BrowserSettingsSnapshot.TRANSLATE_MODE_ONLY to getString(R.string.translate_mode_only),
            BrowserSettingsSnapshot.TRANSLATE_MODE_BILINGUAL to getString(R.string.translate_mode_bilingual)
        )
        val modeIdx = displayModes.indexOfFirst { it.first == snapshot.translateDisplayMode }.coerceAtLeast(0)

        return listOf(
            SettingRow.Header("h_tr_defaults", getString(R.string.settings_translation_group_defaults)),
            SettingRow.SingleChoiceRow(
                id = "translate_provider",
                title = getString(R.string.settings_translate_provider),
                currentLabel = providers[providerIdx].second,
                options = providers.map { it.second },
                selectedIndex = providerIdx,
                onSelected = { idx ->
                    val chosen = providers[idx].first
                    updatePref { preferences.setTranslateProvider(chosen) }
                }
            ),
            SettingRow.SingleChoiceRow(
                id = "translate_target_lang",
                title = getString(R.string.settings_translate_target_lang),
                currentLabel = languages[langIdx].label,
                options = languages.map { it.label },
                selectedIndex = langIdx,
                onSelected = { idx ->
                    val chosen = languages[idx].id
                    updatePref { preferences.setTranslateTargetLang(chosen) }
                }
            ),
            SettingRow.SingleChoiceRow(
                id = "translate_display_mode",
                title = getString(R.string.settings_translate_display_mode),
                currentLabel = displayModes[modeIdx].second,
                options = displayModes.map { it.second },
                selectedIndex = modeIdx,
                onSelected = { idx ->
                    val chosen = displayModes[idx].first
                    updatePref { preferences.setTranslateDisplayMode(chosen) }
                }
            ),
            SettingRow.Header("h_tr_providers", getString(R.string.settings_translation_group_providers)),
            SettingRow.ActionRow(
                id = "caiyun_translate_token",
                title = getString(R.string.settings_caiyun_token_title),
                summary = maskTokenSummary(snapshot.caiyunTranslateToken),
                onClick = {
                    showTextInputDialog(
                        titleRes = R.string.settings_caiyun_token_title,
                        hint = getString(R.string.settings_caiyun_token_hint),
                        initialValue = snapshot.caiyunTranslateToken
                    ) { value ->
                        updatePref { preferences.setCaiyunTranslateToken(value.trim()) }
                    }
                }
            )
        )
    }

    private fun showReadModeCustomCssDialog(currentCss: String) {
        val (field, input) = MaterialDialogInputs.createField(
            context = this,
            hint = getString(R.string.settings_read_mode_custom_css_hint),
            initialValue = currentCss,
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        )
        input.typeface = android.graphics.Typeface.MONOSPACE
        input.minLines = 6
        input.maxLines = 12
        input.gravity = android.view.Gravity.TOP or android.view.Gravity.START
        input.isSingleLine = false
        input.setHorizontallyScrolling(false)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_read_mode_custom_css)
            .setView(MaterialDialogInputs.createContainer(this, field))
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val value = input.text?.toString().orEmpty().trim()
                lifecycleScope.launch(Dispatchers.IO) {
                    preferences.setReadModeCustomCss(value)
                }
                Toast.makeText(this, R.string.settings_read_mode_custom_css_saved, Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton(R.string.action_clear) { _, _ ->
                lifecycleScope.launch(Dispatchers.IO) {
                    preferences.setReadModeCustomCss("")
                }
                Toast.makeText(this, R.string.settings_read_mode_custom_css_cleared, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun maskTokenSummary(token: String): String {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) return getString(R.string.settings_caiyun_token_unset)
        val masked = if (trimmed.length > 4) "••••${trimmed.takeLast(4)}" else "••••"
        return getString(R.string.settings_caiyun_token_set, masked)
    }

    private fun updatePref(block: suspend () -> Unit) {
        lifecycleScope.launch(Dispatchers.IO) {
            block()
            eventBus.emit(BrowserTransientEvent.GlobalSettingsUpdated)
        }
    }

    companion object {
        const val EXTRA_HIGHLIGHT_ROW_ID = "extra_highlight_row_id"
        const val EXTRA_CATEGORY = "extra_category"
        private const val STATE_CATEGORY = "state_category"
        private const val LICENSE_URL = "https://github.com/daisukiKaffuChino/Hoshimi/blob/main/LICENSE"
        private const val DEVELOPER_GITHUB_URL = "https://github.com/daisukiKaffuChino"

        fun createIntent(
            context: Context,
            highlightRowId: String? = null,
            category: SettingsCategory? = null
        ): Intent = Intent(context, SettingsActivity::class.java).apply {
            if (!highlightRowId.isNullOrBlank()) {
                putExtra(EXTRA_HIGHLIGHT_ROW_ID, highlightRowId)
            }
            if (category != null) {
                putExtra(EXTRA_CATEGORY, category.name)
            }
        }
    }
}
