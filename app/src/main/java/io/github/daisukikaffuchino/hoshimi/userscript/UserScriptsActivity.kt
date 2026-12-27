package io.github.daisukikaffuchino.hoshimi.userscript

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.data.db.entity.UserScriptEntity
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import io.github.daisukikaffuchino.hoshimi.databinding.ActivitySettingsBinding
import io.github.daisukikaffuchino.hoshimi.events.BrowserEventBus
import io.github.daisukikaffuchino.hoshimi.events.BrowserTransientEvent
import io.github.daisukikaffuchino.hoshimi.settings.SettingListAdapter
import io.github.daisukikaffuchino.hoshimi.settings.SettingRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * UserScripts manager screen built with [SettingListAdapter].
 * Supports global enable toggle, top `+` button to author new scripts, installing `.user.js`
 * from URL, toggling per-script state, inspecting/editing源码, and deleting scripts.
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.settingsTitle.text = getString(R.string.userscripts_title)
        binding.settingsBackButton.setOnClickListener { finish() }
        binding.settingsAddButton.visibility = View.VISIBLE
        binding.settingsAddButton.setOnClickListener {
            startActivity(UserScriptEditorActivity.createIntent(this))
        }
        binding.settingsRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.settingsRecyclerView.adapter = adapter

        setupInsets()
        syncSystemBars()
        observeScripts()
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
        rows += SettingRow.Header("us_h_actions", getString(R.string.userscripts_group_install))
        rows += SettingRow.ActionRow(
            id = "us_install_url",
            title = getString(R.string.userscripts_install_from_url),
            summary = getString(R.string.userscripts_install_from_url_desc),
            onClick = { showInstallFromUrlDialog() }
        )
        rows += SettingRow.ActionRow(
            id = "us_install_paste",
            title = getString(R.string.userscripts_install_from_code),
            summary = getString(R.string.userscripts_install_from_code_desc),
            onClick = { startActivity(UserScriptEditorActivity.createIntent(this)) }
        )

        rows += SettingRow.Header(
            "us_h_installed",
            getString(R.string.userscripts_group_installed, scripts.size)
        )
        if (scripts.isEmpty()) {
            rows += SettingRow.ActionRow(
                id = "us_empty",
                title = getString(R.string.userscripts_empty_title),
                summary = getString(R.string.userscripts_empty_desc),
                onClick = { showInstallFromUrlDialog() }
            )
        } else {
            scripts.forEach { script ->
                val runAtLabel = ScriptRunAt.label(script.runAt)
                val summary = "v${script.version ?: "1.0"} · $runAtLabel · ${script.scriptId}"
                rows += SettingRow.SwitchRow(
                    id = "us_toggle_${script.scriptId}",
                    title = script.name,
                    summary = summary,
                    checked = script.enabled,
                    onToggle = { checked ->
                        lifecycleScope.launch {
                            userScriptManager.setScriptEnabled(script.scriptId, checked)
                        }
                    }
                )
                rows += SettingRow.ActionRow(
                    id = "us_manage_${script.scriptId}",
                    title = getString(R.string.userscripts_manage_script, script.name),
                    summary = GmGrantFlags.describeGrants(script.grant)
                        .takeIf { it.isNotEmpty() }
                        ?.joinToString(" / ")
                        ?: getString(R.string.userscripts_no_special_grants),
                    onClick = { showScriptDetailsDialog(script) }
                )
            }
        }
        return rows
    }

    private fun showInstallFromUrlDialog() {
        val input = EditText(this).apply {
            hint = "https://example.com/example.user.js"
            setSingleLine(true)
        }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(this).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.userscripts_install_from_url)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val url = input.text?.toString()?.trim().orEmpty()
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    fetchAndConfirmInstall(url)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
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

    private fun showScriptDetailsDialog(script: UserScriptEntity) {
        val grants = GmGrantFlags.describeGrants(script.grant)
            .takeIf { it.isNotEmpty() }
            ?.joinToString("\n• ", prefix = "• ")
            ?: getString(R.string.userscripts_no_special_grants)
        val msg = "ID: ${script.scriptId}\n版本: ${script.version ?: "1.0"}\n注入时机: ${ScriptRunAt.label(script.runAt)}\n源码路径: ${script.contentPath}\n\n权限：\n$grants"
        MaterialAlertDialogBuilder(this)
            .setTitle(script.name)
            .setMessage(msg)
            .setPositiveButton(android.R.string.ok, null)
            .setNeutralButton(R.string.script_editor_edit_action) { _, _ ->
                startActivity(UserScriptEditorActivity.createIntent(this, editScriptId = script.scriptId))
            }
            .setNegativeButton(R.string.download_action_delete) { _, _ ->
                lifecycleScope.launch {
                    userScriptManager.deleteScript(script.scriptId)
                    Toast.makeText(this@UserScriptsActivity, R.string.userscripts_deleted_toast, Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    companion object {
        fun createIntent(context: Context): Intent = Intent(context, UserScriptsActivity::class.java)
    }
}
