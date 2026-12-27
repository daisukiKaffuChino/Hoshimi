package io.github.daisukikaffuchino.hoshimi.userscript

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.widget.Toast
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
import io.github.daisukikaffuchino.hoshimi.databinding.ActivitySettingsBinding
import io.github.daisukikaffuchino.hoshimi.settings.SettingListAdapter
import io.github.daisukikaffuchino.hoshimi.settings.SettingRow
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogInputs
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Structured per-script configuration page ("编辑") allowing run-at override, match/exclude
 * rule editing, jumping to source code editor, and resetting overrides back to script header defaults.
 */
@AndroidEntryPoint
class UserScriptDetailActivity : FragmentActivity() {

    @Inject
    lateinit var userScriptManager: UserScriptManager

    private lateinit var binding: ActivitySettingsBinding
    private val adapter = SettingListAdapter()
    private var scriptId: String = ""
    private var currentScript: UserScriptEntity? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        scriptId = intent.getStringExtra(EXTRA_SCRIPT_ID).orEmpty().trim()
        if (scriptId.isEmpty()) {
            finish()
            return
        }

        binding.settingsTitle.text = getString(R.string.script_detail_title)
        binding.settingsBackButton.setOnClickListener { finish() }
        binding.settingsRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.settingsRecyclerView.adapter = adapter

        setupInsets()
        syncSystemBars()
        observeScript()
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

    private fun observeScript() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                userScriptManager.observeAllScripts()
                    .map { list -> list.firstOrNull { it.scriptId == scriptId } }
                    .collect { entity ->
                        if (entity == null) {
                            finish()
                            return@collect
                        }
                        currentScript = entity
                        adapter.submitList(buildRows(entity))
                    }
            }
        }
    }

    private fun buildRows(script: UserScriptEntity): List<SettingRow> {
        val isBuiltIn = BuiltInUserScripts.isBuiltIn(script.scriptId)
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
                    userScriptManager.updateScriptOverrides(
                        scriptId,
                        overrides.copy(runAtOverride = newRunAt)
                    )
                }
            }
        )

        rows += SettingRow.Header("sd_h_match", getString(R.string.script_detail_group_match))
        matches.forEachIndexed { idx, rule ->
            rows += SettingRow.ActionRow(
                id = "sd_match_$idx",
                title = rule,
                onClick = { showEditRuleDialog(isExclude = false, index = idx, currentRule = rule, currentList = matches, overrides = overrides) }
            )
        }
        rows += SettingRow.ActionRow(
            id = "sd_add_match",
            title = getString(R.string.script_detail_add_match),
            iconRes = R.drawable.ic_sym_add,
            onClick = { showAddRuleDialog(isExclude = false, currentList = matches, overrides = overrides) }
        )

        rows += SettingRow.Header("sd_h_exclude", getString(R.string.script_detail_group_exclude))
        excludes.forEachIndexed { idx, rule ->
            rows += SettingRow.ActionRow(
                id = "sd_exclude_$idx",
                title = rule,
                onClick = { showEditRuleDialog(isExclude = true, index = idx, currentRule = rule, currentList = excludes, overrides = overrides) }
            )
        }
        rows += SettingRow.ActionRow(
            id = "sd_add_exclude",
            title = getString(R.string.script_detail_add_exclude),
            iconRes = R.drawable.ic_sym_add,
            onClick = { showAddRuleDialog(isExclude = true, currentList = excludes, overrides = overrides) }
        )

        rows += SettingRow.Header("sd_h_advanced", getString(R.string.script_detail_group_advanced))
        rows += SettingRow.ActionRow(
            id = "sd_edit_source",
            title = getString(if (isBuiltIn) R.string.script_detail_view_source else R.string.script_detail_edit_source),
            onClick = {
                startActivity(UserScriptEditorActivity.createIntent(this, editScriptId = scriptId))
            }
        )
        rows += SettingRow.ActionRow(
            id = "sd_reset",
            title = getString(R.string.script_detail_reset),
            onClick = { showResetConfirmDialog() }
        )
        return rows
    }

    private fun showAddRuleDialog(
        isExclude: Boolean,
        currentList: List<String>,
        overrides: UserScriptOverrides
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
                    val next = currentList + value
                    val updated = if (isExclude) {
                        overrides.copy(excludesOverride = next)
                    } else {
                        overrides.copy(matchesOverride = next)
                    }
                    lifecycleScope.launch {
                        userScriptManager.updateScriptOverrides(scriptId, updated)
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showEditRuleDialog(
        isExclude: Boolean,
        index: Int,
        currentRule: String,
        currentList: List<String>,
        overrides: UserScriptOverrides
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
                val next = currentList.toMutableList()
                if (value.isEmpty()) {
                    if (index in next.indices) next.removeAt(index)
                } else {
                    if (index in next.indices) next[index] = value
                }
                val updated = if (isExclude) {
                    overrides.copy(excludesOverride = next)
                } else {
                    overrides.copy(matchesOverride = next)
                }
                lifecycleScope.launch {
                    userScriptManager.updateScriptOverrides(scriptId, updated)
                }
            }
            .setNeutralButton(R.string.download_action_delete) { _, _ ->
                val next = currentList.toMutableList().apply {
                    if (index in indices) removeAt(index)
                }
                val updated = if (isExclude) {
                    overrides.copy(excludesOverride = next)
                } else {
                    overrides.copy(matchesOverride = next)
                }
                lifecycleScope.launch {
                    userScriptManager.updateScriptOverrides(scriptId, updated)
                }
            }
            .show()
    }

    private fun showResetConfirmDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.script_detail_reset)
            .setMessage(R.string.script_detail_reset_confirm)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                lifecycleScope.launch {
                    userScriptManager.resetScriptOverrides(scriptId)
                    Toast.makeText(
                        this@UserScriptDetailActivity,
                        R.string.script_detail_reset_done,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    companion object {
        private const val EXTRA_SCRIPT_ID = "extra_script_id"

        fun createIntent(context: Context, scriptId: String): Intent =
            Intent(context, UserScriptDetailActivity::class.java).putExtra(EXTRA_SCRIPT_ID, scriptId)
    }
}
