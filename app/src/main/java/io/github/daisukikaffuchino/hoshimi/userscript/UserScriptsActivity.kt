package io.github.daisukikaffuchino.hoshimi.userscript

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.data.db.entity.UserScriptEntity
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import io.github.daisukikaffuchino.hoshimi.databinding.ActivitySettingsBinding
import io.github.daisukikaffuchino.hoshimi.events.BrowserEventBus
import io.github.daisukikaffuchino.hoshimi.events.BrowserTransientEvent
import io.github.daisukikaffuchino.hoshimi.settings.SettingListAdapter
import io.github.daisukikaffuchino.hoshimi.settings.SettingRow
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogInputs
import io.github.daisukikaffuchino.hoshimi.ui.SafeSystemLaunch.launchSafely
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject

/**
 * Clean UserScripts manager screen aligned with compact single-row layout:
 * - Master toggle (`启用脚本`)
 * - Top `+` popup menu (`新建脚本` / `下载脚本` / `导入脚本`)
 * - Single row per script: tap row opens [UserScriptDetailActivity], toggle switch enables/disables,
 *   long-press offers delete confirmation.
 */
@AndroidEntryPoint
class UserScriptsActivity : FragmentActivity() {

    @Inject
    lateinit var userScriptManager: UserScriptManager

    @Inject
    lateinit var preferences: BrowserPreferences

    @Inject
    lateinit var eventBus: BrowserEventBus

    private lateinit var binding: ActivitySettingsBinding
    private val adapter = SettingListAdapter()

    private val importScriptLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            importScriptFromUri(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.settingsTitle.text = getString(R.string.userscripts_title)
        binding.settingsBackButton.setOnClickListener { finish() }
        binding.settingsAddButton.visibility = View.VISIBLE
        binding.settingsAddButton.setOnClickListener { anchor ->
            showAddScriptMenu(anchor)
        }
        binding.settingsRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.settingsRecyclerView.adapter = adapter

        setupInsets()
        syncSystemBars()
        observeScripts()
    }

    private fun showAddScriptMenu(anchor: View) {
        PopupMenu(this, anchor).apply {
            menu.add(0, MENU_NEW_SCRIPT, 0, R.string.userscripts_add_new)
            menu.add(0, MENU_DOWNLOAD_SCRIPT, 1, R.string.userscripts_add_download)
            menu.add(0, MENU_IMPORT_SCRIPT, 2, R.string.userscripts_add_import)
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    MENU_NEW_SCRIPT -> {
                        startActivity(UserScriptEditorActivity.createIntent(this@UserScriptsActivity))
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
                    else -> false
                }
            }
            show()
        }
    }

    private fun syncSystemBars() {
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !isDark
        controller.isAppearanceLightNavigationBars = !isDark
    }

    private fun setupInsets() {
        val baseHeaderTop = binding.settingsHeader.paddingTop
        val baseListBottom = binding.settingsRecyclerView.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.settingsRoot) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            binding.settingsHeader.setPadding(
                binding.settingsHeader.paddingLeft,
                baseHeaderTop + bars.top,
                binding.settingsHeader.paddingRight,
                binding.settingsHeader.paddingBottom
            )
            binding.settingsRecyclerView.setPadding(
                bars.left,
                0,
                bars.right,
                baseListBottom + bars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(binding.settingsRoot)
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
                    adapter.submitList(buildRows(scripts, masterEnabled))
                }
            }
        }
    }

    private fun buildRows(scripts: List<UserScriptEntity>, masterEnabled: Boolean): List<SettingRow> {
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
                    onRowClick = {
                        startActivity(UserScriptDetailActivity.createIntent(this, script.scriptId))
                    }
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
                    onRowClick = {
                        startActivity(UserScriptDetailActivity.createIntent(this, script.scriptId))
                    },
                    onLongClick = {
                        showDeleteScriptDialog(script)
                    }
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
                if (url.startsWith("http://") || url.startsWith("https://")) {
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

    companion object {
        private const val MENU_NEW_SCRIPT = 1
        private const val MENU_DOWNLOAD_SCRIPT = 2
        private const val MENU_IMPORT_SCRIPT = 3
        private const val MAX_IMPORT_BYTES = 4 * 1024 * 1024

        fun createIntent(context: Context): Intent = Intent(context, UserScriptsActivity::class.java)
    }
}
