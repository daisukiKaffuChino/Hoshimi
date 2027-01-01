package io.github.daisukikaffuchino.hoshimi.userscript

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.text.HtmlCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.data.db.entity.UserScriptEntity
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import io.github.daisukikaffuchino.hoshimi.databinding.ActivityUserScriptsBinding
import io.github.daisukikaffuchino.hoshimi.events.BrowserEventBus
import io.github.daisukikaffuchino.hoshimi.events.BrowserTransientEvent
import io.github.daisukikaffuchino.hoshimi.routing.isHttpOrHttpsUrl
import io.github.daisukikaffuchino.hoshimi.settings.SettingListAdapter
import io.github.daisukikaffuchino.hoshimi.settings.SettingRow
import io.github.daisukikaffuchino.hoshimi.ui.InPlacePageTransitionController
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogInputs
import io.github.daisukikaffuchino.hoshimi.ui.SafeSystemLaunch.launchSafely
import io.github.daisukikaffuchino.hoshimi.ui.ThemeAttrColors
import io.github.daisukikaffuchino.hoshimi.ui.enableEdgeToEdgeAndSyncBars
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject

/**
 * Single-Activity UserScripts workspace hosting three views:
 * - [Page.LIST]: master toggle, built-in/user scripts list, and add/download/import menu.
 * - [Page.DETAIL]: per-script run-at override, match/exclude rules, reset, and jump to source.
 * - [Page.EDITOR]: local script creator/editor (or read-only viewer for built-in scripts).
 */
@AndroidEntryPoint
class UserScriptsActivity : FragmentActivity() {

    enum class Page {
        LIST,
        DETAIL,
        EDITOR
    }

    @Inject
    lateinit var userScriptManager: UserScriptManager

    @Inject
    lateinit var preferences: BrowserPreferences

    @Inject
    lateinit var eventBus: BrowserEventBus

    private lateinit var binding: ActivityUserScriptsBinding
    private lateinit var pageTransition: InPlacePageTransitionController
    private val adapter = SettingListAdapter()

    private var currentPage: Page = Page.LIST
    private var selectedScriptId: String? = null
    private var editingScriptId: String? = null
    private var editorDefaultDomain: String? = null
    private var editorFromDetail: Boolean = false
    private var directEntry: Boolean = false
    private var initialEditorContent: String = ""
    private var isEditorReadOnly: Boolean = false
    private var editorLoadJob: Job? = null
    private val savedScrollPositions = HashMap<Page, Pair<Int, Int>>()

    private var latestScripts: List<UserScriptEntity> = emptyList()
    private var latestMasterEnabled: Boolean = true

    private val importScriptLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            importScriptFromUri(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityUserScriptsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        enableEdgeToEdgeAndSyncBars()

        binding.scriptsRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.scriptsRecyclerView.adapter = adapter
        pageTransition = InPlacePageTransitionController(
            contentPage = binding.scriptsContentPage,
            outgoingSnapshotView = binding.scriptsTransitionSnapshot,
            titleView = binding.scriptsTitleContainer
        )
        binding.scriptsBackButton.setOnClickListener { handleBackNavigation() }
        binding.scriptsAddButton.setOnClickListener { anchor -> showAddScriptMenu(anchor) }
        binding.scriptsHelpButton.setOnClickListener { showHelpDialog() }
        binding.scriptsSaveButton.setOnClickListener { attemptSave() }

        setupInsets()
        setupBackDispatcher()
        observeScripts()

        if (savedInstanceState != null) {
            currentPage = savedInstanceState.getString(STATE_PAGE)
                ?.let { runCatching { Page.valueOf(it) }.getOrNull() }
                ?: Page.LIST
            selectedScriptId = savedInstanceState.getString(STATE_SELECTED_SCRIPT_ID)
            editingScriptId = savedInstanceState.getString(STATE_EDITING_SCRIPT_ID)
            editorDefaultDomain = savedInstanceState.getString(STATE_EDITOR_DEFAULT_DOMAIN)
            editorFromDetail = savedInstanceState.getBoolean(STATE_EDITOR_FROM_DETAIL, false)
            directEntry = savedInstanceState.getBoolean(STATE_DIRECT_ENTRY, false)
            initialEditorContent = savedInstanceState.getString(STATE_INITIAL_EDITOR_CONTENT).orEmpty()
            isEditorReadOnly = editingScriptId != null && BuiltInUserScripts.isBuiltIn(editingScriptId!!)
            applyPageChrome()
            if (currentPage == Page.EDITOR) {
                configureEditorReadOnlyUi()
            }
        } else {
            val startPageName = intent.getStringExtra(EXTRA_START_PAGE)
            when (startPageName) {
                Page.DETAIL.name -> {
                    val sid = intent.getStringExtra(EXTRA_SCRIPT_ID)?.trim().orEmpty()
                    if (sid.isEmpty()) {
                        finish()
                        return
                    }
                    directEntry = true
                    openDetailPage(sid, animate = false)
                }
                Page.EDITOR.name -> {
                    directEntry = true
                    val editId = intent.getStringExtra(EXTRA_EDIT_SCRIPT_ID)?.trim()?.takeIf { it.isNotEmpty() }
                    val domain = intent.getStringExtra(EXTRA_DEFAULT_DOMAIN)?.trim()?.takeIf { it.isNotEmpty() }
                    openEditorPage(editId = editId, defaultDomain = domain, fromDetail = false, animate = false)
                }
                else -> {
                    currentPage = Page.LIST
                    applyPageChrome()
                }
            }
        }
    }

    override fun onDestroy() {
        editorLoadJob?.cancel()
        if (::pageTransition.isInitialized) {
            pageTransition.cancel()
        }
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_PAGE, currentPage.name)
        outState.putString(STATE_SELECTED_SCRIPT_ID, selectedScriptId)
        outState.putString(STATE_EDITING_SCRIPT_ID, editingScriptId)
        outState.putString(STATE_EDITOR_DEFAULT_DOMAIN, editorDefaultDomain)
        outState.putBoolean(STATE_EDITOR_FROM_DETAIL, editorFromDetail)
        outState.putBoolean(STATE_DIRECT_ENTRY, directEntry)
        outState.putString(STATE_INITIAL_EDITOR_CONTENT, initialEditorContent)
    }

    private fun setupInsets() {
        val baseHeaderTop = binding.scriptsHeader.paddingTop
        val baseListBottom = binding.scriptsRecyclerView.paddingBottom
        val baseEditorBottom = binding.editorScrollView.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.scriptsRoot) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            binding.scriptsHeader.setPadding(
                binding.scriptsHeader.paddingLeft,
                baseHeaderTop + bars.top,
                binding.scriptsHeader.paddingRight,
                binding.scriptsHeader.paddingBottom
            )
            binding.scriptsRecyclerView.setPadding(
                bars.left,
                0,
                bars.right,
                baseListBottom + bars.bottom
            )
            binding.editorScrollView.setPadding(
                bars.left,
                0,
                bars.right,
                baseEditorBottom + bars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(binding.scriptsRoot)
    }

    private fun setupBackDispatcher() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    handleBackNavigation()
                }
            }
        )
    }

    private fun handleBackNavigation() {
        when (currentPage) {
            Page.EDITOR -> handleEditorExitAttempt()
            Page.DETAIL -> {
                if (directEntry) {
                    finish()
                } else {
                    openListPage()
                }
            }
            Page.LIST -> finish()
        }
    }

    private fun hideIme() {
        WindowCompat.getInsetsController(window, binding.editorCodeInput)
            .hide(WindowInsetsCompat.Type.ime())
    }

    private fun saveCurrentListScrollPosition(page: Page) {
        if (page == Page.EDITOR) return
        val lm = binding.scriptsRecyclerView.layoutManager as? LinearLayoutManager ?: return
        val firstVisible = lm.findFirstVisibleItemPosition()
        if (firstVisible == RecyclerView.NO_POSITION) return
        val firstView = lm.findViewByPosition(firstVisible)
        val offset = firstView?.top?.minus(binding.scriptsRecyclerView.paddingTop) ?: 0
        savedScrollPositions[page] = firstVisible to offset
    }

    private fun restoreListScrollPosition(page: Page, restoreSaved: Boolean) {
        binding.scriptsRecyclerView.stopScroll()
        val lm = binding.scriptsRecyclerView.layoutManager as? LinearLayoutManager ?: return
        val target = if (restoreSaved) savedScrollPositions[page] ?: (0 to 0) else (0 to 0)
        lm.scrollToPositionWithOffset(target.first, target.second)
    }

    private fun openListPage(animate: Boolean = true) {
        editorLoadJob?.cancel()
        hideIme()
        val apply = {
            currentPage = Page.LIST
            selectedScriptId = null
            editingScriptId = null
            editorFromDetail = false
            applyPageChrome()
            adapter.replaceAllImmediately(buildListRows(latestScripts, latestMasterEnabled))
            restoreListScrollPosition(Page.LIST, restoreSaved = true)
        }
        if (animate && currentPage != Page.LIST) {
            pageTransition.transition(forward = false, applyIncomingState = apply)
        } else {
            apply()
        }
    }

    private fun openDetailPage(scriptId: String, animate: Boolean = true) {
        editorLoadJob?.cancel()
        hideIme()
        val previousPage = currentPage
        val forward = previousPage == Page.LIST
        if (previousPage == Page.LIST) {
            saveCurrentListScrollPosition(Page.LIST)
        }
        val apply = {
            currentPage = Page.DETAIL
            selectedScriptId = scriptId
            editingScriptId = null
            editorFromDetail = false
            applyPageChrome()
            val entity = latestScripts.firstOrNull { it.scriptId == scriptId }
            if (entity != null) {
                adapter.replaceAllImmediately(buildDetailRows(entity))
            } else {
                adapter.replaceAllImmediately(emptyList())
            }
            restoreListScrollPosition(Page.DETAIL, restoreSaved = !forward)
        }
        if (animate && previousPage != Page.DETAIL) {
            pageTransition.transition(forward = forward, applyIncomingState = apply)
        } else {
            apply()
        }
    }

    private fun openEditorPage(
        editId: String?,
        defaultDomain: String?,
        fromDetail: Boolean,
        animate: Boolean = true
    ) {
        editorLoadJob?.cancel()
        val previousPage = currentPage
        if (previousPage != Page.EDITOR) {
            saveCurrentListScrollPosition(previousPage)
        }

        val showEditor: (String, Int?) -> Unit = { content, cursorPos ->
            val apply = {
                currentPage = Page.EDITOR
                editingScriptId = editId
                editorDefaultDomain = defaultDomain
                editorFromDetail = fromDetail
                isEditorReadOnly = editId != null && BuiltInUserScripts.isBuiltIn(editId)
                initialEditorContent = content
                applyPageChrome()
                configureEditorReadOnlyUi()
                binding.editorCodeInput.setText(content)
                if (cursorPos != null && !isEditorReadOnly) {
                    binding.editorCodeInput.setSelection(cursorPos.coerceIn(0, content.length))
                }
                binding.editorScrollView.scrollTo(0, 0)
            }
            if (animate && previousPage != Page.EDITOR) {
                pageTransition.transition(forward = true, applyIncomingState = apply)
            } else {
                apply()
            }
        }

        if (editId != null) {
            editorLoadJob = lifecycleScope.launch {
                val loaded = userScriptManager.readScriptSourceById(editId)
                if (isFinishing || isDestroyed) return@launch
                if (loaded == null) {
                    Toast.makeText(
                        this@UserScriptsActivity,
                        R.string.userscripts_fetch_failed_toast,
                        Toast.LENGTH_SHORT
                    ).show()
                    if (directEntry) {
                        finish()
                    }
                    return@launch
                }
                showEditor(loaded.second, null)
            }
        } else {
            val template = buildDefaultTemplate(defaultDomain)
            val cursorAnchor = template.indexOf("'use strict';")
            val cursorPos = if (cursorAnchor >= 0) {
                (cursorAnchor + "'use strict';\n    ".length).coerceAtMost(template.length)
            } else {
                null
            }
            showEditor(template, cursorPos)
        }
    }

    private fun exitEditorImmediately() {
        hideIme()
        binding.editorCodeInput.clearFocus()
        when {
            editorFromDetail && !selectedScriptId.isNullOrBlank() -> openDetailPage(selectedScriptId!!)
            directEntry -> finish()
            else -> openListPage()
        }
    }

    private fun applyPageChrome() {
        when (currentPage) {
            Page.LIST -> {
                binding.scriptsTitle.setText(R.string.userscripts_title)
                binding.scriptsSubtitle.visibility = View.GONE
                binding.scriptsAddButton.visibility = View.VISIBLE
                binding.scriptsHelpButton.visibility = View.GONE
                binding.scriptsSaveButton.visibility = View.GONE
                binding.scriptsRecyclerView.visibility = View.VISIBLE
                binding.editorScrollView.visibility = View.GONE
            }
            Page.DETAIL -> {
                binding.scriptsTitle.setText(R.string.script_detail_title)
                binding.scriptsSubtitle.visibility = View.GONE
                binding.scriptsAddButton.visibility = View.GONE
                binding.scriptsHelpButton.visibility = View.GONE
                binding.scriptsSaveButton.visibility = View.GONE
                binding.scriptsRecyclerView.visibility = View.VISIBLE
                binding.editorScrollView.visibility = View.GONE
            }
            Page.EDITOR -> {
                binding.scriptsTitle.setText(
                    when {
                        isEditorReadOnly -> R.string.script_editor_view_title
                        editingScriptId != null -> R.string.script_editor_edit_title
                        else -> R.string.script_editor_title
                    }
                )
                if (isEditorReadOnly) {
                    binding.scriptsSubtitle.setText(R.string.script_editor_builtin_readonly)
                    binding.scriptsSubtitle.visibility = View.VISIBLE
                } else {
                    binding.scriptsSubtitle.visibility = View.GONE
                }
                binding.scriptsAddButton.visibility = View.GONE
                binding.scriptsHelpButton.visibility = View.VISIBLE
                binding.scriptsSaveButton.visibility = View.VISIBLE
                binding.scriptsRecyclerView.visibility = View.GONE
                binding.editorScrollView.visibility = View.VISIBLE
            }
        }
    }

    private fun configureEditorReadOnlyUi() {
        if (isEditorReadOnly) {
            binding.scriptsSaveButton.apply {
                isEnabled = false
                isClickable = false
                isFocusable = false
                alpha = 0.38f
                background = null
                imageTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(this@UserScriptsActivity, R.color.md_theme_onSurfaceVariant)
                )
            }
            binding.editorCodeInput.apply {
                setTextIsSelectable(true)
                keyListener = null
                isCursorVisible = false
                showSoftInputOnFocus = false
            }
        } else {
            val outValue = android.util.TypedValue()
            if (theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, outValue, true)) {
                binding.scriptsSaveButton.setBackgroundResource(outValue.resourceId)
            }
            binding.scriptsSaveButton.apply {
                isEnabled = true
                isClickable = true
                isFocusable = true
                alpha = 1.0f
                imageTintList = ColorStateList.valueOf(ThemeAttrColors.primary(this@UserScriptsActivity))
            }
            binding.editorCodeInput.apply {
                keyListener = android.text.method.TextKeyListener.getInstance()
                isCursorVisible = true
                showSoftInputOnFocus = true
            }
        }
    }

    private fun observeScripts() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    userScriptManager.observeAllScripts(),
                    preferences.settingsFlow
                ) { scripts, snapshot ->
                    scripts to snapshot.userScriptsEnabled
                }.collect { (scripts, masterEnabled) ->
                    latestScripts = scripts
                    latestMasterEnabled = masterEnabled
                    renderCurrentListOrDetail()
                }
            }
        }
    }

    private fun renderCurrentListOrDetail() {
        when (currentPage) {
            Page.LIST -> adapter.submitList(buildListRows(latestScripts, latestMasterEnabled))
            Page.DETAIL -> {
                val sid = selectedScriptId
                val entity = sid?.let { id -> latestScripts.firstOrNull { it.scriptId == id } }
                if (entity == null) {
                    if (latestScripts.isNotEmpty() || sid.isNullOrBlank()) {
                        if (directEntry) finish() else openListPage()
                    }
                    return
                }
                adapter.submitList(buildDetailRows(entity))
            }
            Page.EDITOR -> Unit
        }
    }

    // region List Page
    private fun showAddScriptMenu(anchor: View) {
        PopupMenu(this, anchor).apply {
            menu.add(0, MENU_NEW_SCRIPT, 0, R.string.userscripts_add_new)
            menu.add(0, MENU_DOWNLOAD_SCRIPT, 1, R.string.userscripts_add_download)
            menu.add(0, MENU_IMPORT_SCRIPT, 2, R.string.userscripts_add_import)
            menu.add(0, MENU_CHECK_UPDATES, 3, R.string.userscripts_check_updates)
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    MENU_NEW_SCRIPT -> {
                        openEditorPage(editId = null, defaultDomain = null, fromDetail = false)
                        true
                    }
                    MENU_DOWNLOAD_SCRIPT -> {
                        showInstallFromUrlDialog()
                        true
                    }
                    MENU_IMPORT_SCRIPT -> {
                        importScriptLauncher.launchSafely(
                            this@UserScriptsActivity,
                            arrayOf("text/*", "application/javascript", "application/x-javascript", "*/*")
                        )
                        true
                    }
                    MENU_CHECK_UPDATES -> {
                        checkAllScriptUpdates()
                        true
                    }
                    else -> false
                }
            }
            show()
        }
    }

    private fun checkAllScriptUpdates() {
        Toast.makeText(this, R.string.userscripts_updating_toast, Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val summary = userScriptManager.checkAndUpdateAllScripts()
            if (!isFinishing && !isDestroyed) {
                Toast.makeText(
                    this@UserScriptsActivity,
                    getString(
                        R.string.userscripts_batch_update_done,
                        summary.updatedCount,
                        summary.latestCount,
                        summary.failedCount
                    ),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun buildListRows(scripts: List<UserScriptEntity>, masterEnabled: Boolean): List<SettingRow> {
        val rows = ArrayList<SettingRow>()
        rows += SettingRow.SwitchRow(
            id = "us_master_enabled",
            title = getString(R.string.userscripts_master_toggle),
            checked = masterEnabled,
            onToggle = { checked ->
                lifecycleScope.launch(Dispatchers.IO) {
                    preferences.setUserScriptsEnabled(checked)
                    eventBus.emit(BrowserTransientEvent.GlobalSettingsUpdated)
                }
            }
        )

        val (builtInScripts, userScripts) = scripts.partition { BuiltInUserScripts.isBuiltIn(it.scriptId) }

        if (builtInScripts.isNotEmpty()) {
            rows += SettingRow.Header("us_h_builtin", getString(R.string.userscripts_group_builtin))
            builtInScripts.forEach { script ->
                val summaryText = if (script.scriptId == BuiltInUserScripts.DEVTOOLS_SCRIPT_ID) {
                    getString(R.string.userscripts_builtin_devtools_desc)
                } else {
                    script.version?.takeIf { it.isNotBlank() } ?: "1.0"
                }
                rows += SettingRow.SwitchRow(
                    id = "us_builtin_${script.scriptId}",
                    title = script.name,
                    summary = summaryText,
                    checked = script.enabled,
                    enabled = masterEnabled,
                    onToggle = { checked ->
                        lifecycleScope.launch {
                            userScriptManager.setScriptEnabled(script.scriptId, checked)
                        }
                    },
                    onRowClick = { openDetailPage(script.scriptId) }
                )
            }
        }

        rows += SettingRow.Header("us_h_user", getString(R.string.userscripts_group_user))
        if (userScripts.isEmpty()) {
            rows += SettingRow.ActionRow(
                id = "us_user_empty",
                title = getString(R.string.userscripts_user_empty),
                summary = getString(R.string.userscripts_empty_desc),
                onClick = {},
                clickable = false
            )
        } else {
            userScripts.forEach { script ->
                val version = script.version?.takeIf { it.isNotBlank() } ?: "1.0"
                rows += SettingRow.SwitchRow(
                    id = "us_script_${script.scriptId}",
                    title = script.name,
                    summary = version,
                    checked = script.enabled,
                    enabled = masterEnabled,
                    onToggle = { checked ->
                        lifecycleScope.launch {
                            userScriptManager.setScriptEnabled(script.scriptId, checked)
                        }
                    },
                    onRowClick = { openDetailPage(script.scriptId) },
                    onLongClick = { showDeleteScriptDialog(script) }
                )
            }
        }
        return rows
    }

    private fun showInstallFromUrlDialog() {
        val (field, input) = MaterialDialogInputs.createField(
            context = this,
            hint = "https://example.com/example.user.js",
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.userscripts_add_download)
            .setView(MaterialDialogInputs.createContainer(this, field))
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val url = input.text?.toString()?.trim().orEmpty()
                if (url.isHttpOrHttpsUrl()) {
                    fetchAndConfirmInstall(url)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun importScriptFromUri(uri: Uri) {
        lifecycleScope.launch {
            val source = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openInputStream(uri)?.use { input ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(16 * 1024)
                        var total = 0
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            total += n
                            if (total > MAX_IMPORT_BYTES) return@use null
                            out.write(buf, 0, n)
                        }
                        String(out.toByteArray(), Charsets.UTF_8)
                    }
                }.getOrNull()
            }
            val parsed = source?.let { UserScriptHeaderParser.parse(it) }
            if (parsed == null) {
                Toast.makeText(this@UserScriptsActivity, R.string.userscripts_import_failed, Toast.LENGTH_SHORT).show()
            } else {
                showPermissionPreviewDialog(parsed)
            }
        }
    }

    private fun fetchAndConfirmInstall(url: String) {
        Toast.makeText(this, R.string.userscripts_fetching_toast, Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val parsed = userScriptManager.fetchAndParseFromUrl(url)
            if (parsed == null) {
                Toast.makeText(this@UserScriptsActivity, R.string.userscripts_fetch_failed_toast, Toast.LENGTH_SHORT).show()
            } else {
                showPermissionPreviewDialog(parsed)
            }
        }
    }

    private fun showPermissionPreviewDialog(parsed: ParsedUserScript) {
        val permissionsText = GmGrantFlags.describeGrants(parsed.grantMask)
            .takeIf { it.isNotEmpty() }
            ?.joinToString("\n• ", prefix = "• ")
            ?: getString(R.string.userscripts_no_special_grants)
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

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.userscripts_install_confirm_title)
            .setMessage(message)
            .setPositiveButton(R.string.userscripts_install_button) { _, _ ->
                lifecycleScope.launch {
                    userScriptManager.installScript(parsed)
                    Toast.makeText(
                        this@UserScriptsActivity,
                        getString(R.string.userscripts_installed_toast, parsed.name),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showDeleteScriptDialog(script: UserScriptEntity) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.download_action_delete)
            .setMessage(getString(R.string.userscripts_delete_confirm, script.name))
            .setPositiveButton(R.string.download_action_delete) { _, _ ->
                lifecycleScope.launch {
                    userScriptManager.deleteScript(script.scriptId)
                    Toast.makeText(this@UserScriptsActivity, R.string.userscripts_deleted_toast, Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
    // endregion

    // region Detail Page
    private fun buildDetailRows(script: UserScriptEntity): List<SettingRow> {
        val scriptId = script.scriptId
        val isBuiltIn = BuiltInUserScripts.isBuiltIn(scriptId)
        val overrides = UserScriptOverrides.fromJson(script.userOverrides)
        val versionLabel = script.version?.takeIf { it.isNotBlank() } ?: "1.0"
        val defaultRunAtLabel = getString(
            R.string.script_detail_run_at_default,
            ScriptRunAt.label(script.runAt)
        )
        val runAtOptions = listOf(
            defaultRunAtLabel,
            getString(R.string.script_detail_run_at_start),
            getString(R.string.script_detail_run_at_end),
            getString(R.string.script_detail_run_at_idle)
        )
        val runAtIndex = when (overrides.runAtOverride) {
            null -> 0
            ScriptRunAt.DOCUMENT_START -> 1
            ScriptRunAt.DOCUMENT_END -> 2
            else -> 3
        }

        val matches = overrides.matchesOverride ?: userScriptManager.decodeMatches(script)
        val excludes = overrides.excludesOverride ?: userScriptManager.decodeExcludes(script)

        val rows = ArrayList<SettingRow>()
        rows += SettingRow.ActionRow(
            id = "sd_info",
            title = script.name,
            summary = versionLabel,
            onClick = {},
            clickable = false
        )
        rows += SettingRow.SingleChoiceRow(
            id = "sd_run_at",
            title = getString(R.string.script_detail_run_at),
            currentLabel = runAtOptions[runAtIndex],
            options = runAtOptions,
            selectedIndex = runAtIndex,
            onSelected = { idx ->
                val newRunAt = when (idx) {
                    0 -> null
                    1 -> ScriptRunAt.DOCUMENT_START
                    2 -> ScriptRunAt.DOCUMENT_END
                    else -> ScriptRunAt.DOCUMENT_IDLE
                }
                lifecycleScope.launch {
                    userScriptManager.transformScriptOverrides(scriptId) { _, ov ->
                        ov.copy(runAtOverride = newRunAt)
                    }
                }
            }
        )

        rows += SettingRow.Header("sd_h_match", getString(R.string.script_detail_group_match))
        matches.forEachIndexed { idx, rule ->
            rows += SettingRow.ActionRow(
                id = "sd_match_$idx",
                title = rule,
                onClick = { showEditRuleDialog(scriptId, false, idx, rule) }
            )
        }
        rows += SettingRow.ActionRow(
            id = "sd_add_match",
            title = getString(R.string.script_detail_add_match),
            iconRes = R.drawable.ic_sym_add,
            onClick = { showAddRuleDialog(scriptId, false) }
        )

        rows += SettingRow.Header("sd_h_exclude", getString(R.string.script_detail_group_exclude))
        excludes.forEachIndexed { idx, rule ->
            rows += SettingRow.ActionRow(
                id = "sd_exclude_$idx",
                title = rule,
                onClick = { showEditRuleDialog(scriptId, true, idx, rule) }
            )
        }
        rows += SettingRow.ActionRow(
            id = "sd_add_exclude",
            title = getString(R.string.script_detail_add_exclude),
            iconRes = R.drawable.ic_sym_add,
            onClick = { showAddRuleDialog(scriptId, true) }
        )

        if (!isBuiltIn) {
            val deps = userScriptManager.inspectDependencies(script)
            if (deps.isNotEmpty()) {
                rows += SettingRow.Header("sd_h_deps", getString(R.string.script_detail_group_deps))
                deps.forEachIndexed { idx, dep ->
                    val statusLabel = when {
                        dep.isBuiltIn -> getString(R.string.script_dep_builtin)
                        dep.isCached -> getString(R.string.script_dep_cached)
                        else -> getString(R.string.script_dep_missing)
                    }
                    val prefix = if (dep.isResource) "@resource" else "@require"
                    rows += SettingRow.ActionRow(
                        id = "sd_dep_$idx",
                        title = "${dep.label} ($prefix)",
                        summary = statusLabel,
                        onClick = {
                            if (!dep.isBuiltIn) {
                                showDependencyActionDialog(dep)
                            }
                        },
                        clickable = !dep.isBuiltIn
                    )
                }
            }
        }

        rows += SettingRow.Header("sd_h_advanced", getString(R.string.script_detail_group_advanced))
        if (!isBuiltIn && !script.downloadUrl.isNullOrBlank()) {
            rows += SettingRow.ActionRow(
                id = "sd_check_update",
                title = getString(R.string.userscripts_check_updates),
                summary = script.downloadUrl,
                onClick = { checkSingleScriptUpdate(script) }
            )
        }
        rows += SettingRow.ActionRow(
            id = "sd_edit_source",
            title = getString(if (isBuiltIn) R.string.script_detail_view_source else R.string.script_detail_edit_source),
            onClick = { openEditorPage(editId = scriptId, defaultDomain = null, fromDetail = true) }
        )
        rows += SettingRow.ActionRow(
            id = "sd_reset",
            title = getString(R.string.script_detail_reset),
            onClick = { showResetConfirmDialog(scriptId) }
        )
        return rows
    }

    private fun checkSingleScriptUpdate(script: UserScriptEntity) {
        Toast.makeText(this, R.string.userscripts_updating_toast, Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            when (val res = userScriptManager.checkScriptUpdate(script)) {
                is ScriptUpdateCheckResult.UpdateAvailable -> {
                    if (isFinishing || isDestroyed) return@launch
                    MaterialAlertDialogBuilder(this@UserScriptsActivity)
                        .setTitle(R.string.userscripts_update_confirm_title)
                        .setMessage(
                            getString(
                                R.string.userscripts_update_confirm_msg,
                                script.name,
                                res.currentVersion,
                                res.remoteVersion
                            )
                        )
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            lifecycleScope.launch {
                                userScriptManager.applyScriptUpdate(res.script, res.parsed)
                                if (!isFinishing && !isDestroyed) {
                                    Toast.makeText(
                                        this@UserScriptsActivity,
                                        getString(R.string.userscripts_updated_toast, script.name),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
                is ScriptUpdateCheckResult.AlreadyLatest -> {
                    if (!isFinishing && !isDestroyed) {
                        Toast.makeText(
                            this@UserScriptsActivity,
                            R.string.userscripts_already_latest_toast,
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
                is ScriptUpdateCheckResult.Failed -> {
                    if (!isFinishing && !isDestroyed) {
                        Toast.makeText(
                            this@UserScriptsActivity,
                            R.string.userscripts_update_failed_toast,
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        }
    }

    private fun showDependencyActionDialog(dep: ScriptDependencyStatus) {
        val messageRes = if (dep.isCached) {
            R.string.script_dep_redownload_confirm
        } else {
            R.string.script_dep_download_confirm
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(dep.label)
            .setMessage(getString(messageRes) + "\n\n" + dep.url)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                lifecycleScope.launch {
                    val ok = userScriptManager.redownloadDependency(dep.url)
                    if (!isFinishing && !isDestroyed) {
                        Toast.makeText(
                            this@UserScriptsActivity,
                            if (ok) R.string.script_dep_downloaded_toast else R.string.script_dep_download_failed_toast,
                            Toast.LENGTH_SHORT
                        ).show()
                        if (ok) {
                            renderCurrentListOrDetail()
                        }
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showAddRuleDialog(
        scriptId: String,
        isExclude: Boolean
    ) {
        val (field, input) = MaterialDialogInputs.createField(
            context = this,
            hint = getString(R.string.script_detail_rule_hint)
        )
        val titleRes = if (isExclude) R.string.script_detail_add_exclude else R.string.script_detail_add_match
        MaterialAlertDialogBuilder(this)
            .setTitle(titleRes)
            .setView(MaterialDialogInputs.createContainer(this, field))
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val value = input.text?.toString()?.trim().orEmpty()
                if (value.isNotEmpty()) {
                    lifecycleScope.launch {
                        userScriptManager.transformScriptOverrides(scriptId) { entity, ov ->
                            if (isExclude) {
                                val base = ov.excludesOverride ?: userScriptManager.decodeExcludes(entity)
                                ov.copy(excludesOverride = base + value)
                            } else {
                                val base = ov.matchesOverride ?: userScriptManager.decodeMatches(entity)
                                ov.copy(matchesOverride = base + value)
                            }
                        }
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showEditRuleDialog(
        scriptId: String,
        isExclude: Boolean,
        index: Int,
        currentRule: String
    ) {
        val (field, input) = MaterialDialogInputs.createField(
            context = this,
            hint = getString(R.string.script_detail_rule_hint),
            initialValue = currentRule
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.script_detail_rule_edit_title)
            .setView(MaterialDialogInputs.createContainer(this, field))
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val value = input.text?.toString()?.trim().orEmpty()
                lifecycleScope.launch {
                    userScriptManager.transformScriptOverrides(scriptId) { entity, ov ->
                        val base = if (isExclude) {
                            ov.excludesOverride ?: userScriptManager.decodeExcludes(entity)
                        } else {
                            ov.matchesOverride ?: userScriptManager.decodeMatches(entity)
                        }
                        val next = base.toMutableList()
                        val targetIdx = if (index in next.indices && next[index] == currentRule) {
                            index
                        } else {
                            next.indexOf(currentRule)
                        }
                        if (targetIdx in next.indices) {
                            if (value.isEmpty()) next.removeAt(targetIdx) else next[targetIdx] = value
                        }
                        if (isExclude) ov.copy(excludesOverride = next) else ov.copy(matchesOverride = next)
                    }
                }
            }
            .setNeutralButton(R.string.download_action_delete) { _, _ ->
                lifecycleScope.launch {
                    userScriptManager.transformScriptOverrides(scriptId) { entity, ov ->
                        val base = if (isExclude) {
                            ov.excludesOverride ?: userScriptManager.decodeExcludes(entity)
                        } else {
                            ov.matchesOverride ?: userScriptManager.decodeMatches(entity)
                        }
                        val next = base.toMutableList()
                        val targetIdx = if (index in next.indices && next[index] == currentRule) {
                            index
                        } else {
                            next.indexOf(currentRule)
                        }
                        if (targetIdx in next.indices) next.removeAt(targetIdx)
                        if (isExclude) ov.copy(excludesOverride = next) else ov.copy(matchesOverride = next)
                    }
                }
            }
            .show()
    }

    private fun showResetConfirmDialog(scriptId: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.script_detail_reset)
            .setMessage(R.string.script_detail_reset_confirm)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                lifecycleScope.launch {
                    userScriptManager.resetScriptOverrides(scriptId)
                    Toast.makeText(
                        this@UserScriptsActivity,
                        R.string.script_detail_reset_done,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
    // endregion

    // region Editor Page
    private fun handleEditorExitAttempt() {
        if (isEditorReadOnly) {
            exitEditorImmediately()
            return
        }
        val current = binding.editorCodeInput.text?.toString().orEmpty()
        if (current == initialEditorContent || current.isBlank()) {
            exitEditorImmediately()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setMessage(R.string.script_editor_unsaved_message)
            .setPositiveButton(R.string.script_editor_save) { _, _ -> attemptSave() }
            .setNegativeButton(R.string.script_editor_discard) { _, _ -> exitEditorImmediately() }
            .setNeutralButton(android.R.string.cancel, null)
            .show()
    }

    private fun attemptSave() {
        if (isEditorReadOnly) return
        val source = binding.editorCodeInput.text?.toString().orEmpty()
        if (source.isBlank()) {
            Toast.makeText(this, R.string.script_editor_empty_toast, Toast.LENGTH_SHORT).show()
            return
        }
        val parsed = UserScriptHeaderParser.parse(source)
        if (parsed == null) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.script_editor_no_meta_title)
                .setMessage(R.string.script_editor_no_meta_message)
                .setPositiveButton(R.string.script_editor_no_meta_add) { _, _ ->
                    val merged = buildMetadataBlock(editorDefaultDomain) + "\n\n" + source
                    binding.editorCodeInput.setText(merged)
                    binding.editorCodeInput.setSelection(merged.length)
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
            return
        }
        val targetId = editingScriptId
        lifecycleScope.launch {
            val saved = userScriptManager.saveEditedScript(parsed, targetId)
            Toast.makeText(
                this@UserScriptsActivity,
                getString(
                    if (targetId != null) R.string.script_editor_saved_toast
                    else R.string.userscripts_installed_toast,
                    saved.name
                ),
                Toast.LENGTH_SHORT
            ).show()
            exitEditorImmediately()
        }
    }

    private fun showHelpDialog() {
        val padH = (24 * resources.displayMetrics.density).toInt()
        val padV = (12 * resources.displayMetrics.density).toInt()
        val content = HtmlCompat.fromHtml(
            getString(R.string.script_editor_help_html),
            HtmlCompat.FROM_HTML_MODE_LEGACY
        )
        val scroll = ScrollView(this).apply {
            addView(
                TextView(this@UserScriptsActivity).apply {
                    text = content
                    setTextIsSelectable(true)
                    setTextAppearance(R.style.TextAppearance_Hoshimi_BodyMedium)
                    setLineSpacing(0f, 1.3f)
                    setPadding(padH, padV, padH, padV)
                }
            )
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.script_editor_help)
            .setView(scroll)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun buildMetadataBlock(domain: String?): String {
        val matchPattern = if (!domain.isNullOrBlank()) "*://$domain/*" else "*://*/*"
        return buildString {
            append("// ==UserScript==\n")
            append("// @name         ").append(getString(R.string.script_editor_title)).append('\n')
            append("// @namespace    https://hoshimi.local/\n")
            append("// @version      0.1\n")
            append("// @description  \n")
            append("// @author       \n")
            append("// @match        ").append(matchPattern).append('\n')
            append("// @run-at       document-end\n")
            append("// @grant        none\n")
            append("// ==/UserScript==")
        }
    }

    private fun buildDefaultTemplate(domain: String?): String {
        return buildMetadataBlock(domain) + "\n\n(function() {\n    'use strict';\n    \n})();"
    }
    // endregion

    companion object {
        private const val MENU_NEW_SCRIPT = 1
        private const val MENU_DOWNLOAD_SCRIPT = 2
        private const val MENU_IMPORT_SCRIPT = 3
        private const val MENU_CHECK_UPDATES = 4
        private const val MAX_IMPORT_BYTES = 4 * 1024 * 1024

        private const val EXTRA_START_PAGE = "extra_start_page"
        private const val EXTRA_SCRIPT_ID = "extra_script_id"
        private const val EXTRA_DEFAULT_DOMAIN = "extra_default_domain"
        private const val EXTRA_EDIT_SCRIPT_ID = "extra_edit_script_id"

        private const val STATE_PAGE = "state_page"
        private const val STATE_SELECTED_SCRIPT_ID = "state_selected_script_id"
        private const val STATE_EDITING_SCRIPT_ID = "state_editing_script_id"
        private const val STATE_EDITOR_DEFAULT_DOMAIN = "state_editor_default_domain"
        private const val STATE_EDITOR_FROM_DETAIL = "state_editor_from_detail"
        private const val STATE_DIRECT_ENTRY = "state_direct_entry"
        private const val STATE_INITIAL_EDITOR_CONTENT = "state_initial_editor_content"

        fun createIntent(context: Context): Intent =
            Intent(context, UserScriptsActivity::class.java)

        fun createDetailIntent(context: Context, scriptId: String): Intent =
            Intent(context, UserScriptsActivity::class.java).apply {
                putExtra(EXTRA_START_PAGE, Page.DETAIL.name)
                putExtra(EXTRA_SCRIPT_ID, scriptId)
            }

        fun createEditorIntent(
            context: Context,
            defaultDomain: String? = null,
            editScriptId: String? = null
        ): Intent = Intent(context, UserScriptsActivity::class.java).apply {
            putExtra(EXTRA_START_PAGE, Page.EDITOR.name)
            if (!defaultDomain.isNullOrBlank()) {
                putExtra(EXTRA_DEFAULT_DOMAIN, defaultDomain)
            }
            if (!editScriptId.isNullOrBlank()) {
                putExtra(EXTRA_EDIT_SCRIPT_ID, editScriptId)
            }
        }
    }
}
