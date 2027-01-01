package io.github.daisukikaffuchino.hoshimi.adblock

import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.text.format.Formatter
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.data.db.entity.SettingRecordEntity
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot
import io.github.daisukikaffuchino.hoshimi.databinding.FragmentSettingsListBinding
import io.github.daisukikaffuchino.hoshimi.events.BrowserEventBus
import io.github.daisukikaffuchino.hoshimi.events.BrowserTransientEvent
import io.github.daisukikaffuchino.hoshimi.routing.isHttpOrHttpsUrl
import io.github.daisukikaffuchino.hoshimi.settings.SettingListAdapter
import io.github.daisukikaffuchino.hoshimi.settings.SettingRow
import io.github.daisukikaffuchino.hoshimi.settings.SettingsHostNavigator
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogInputs
import io.github.daisukikaffuchino.hoshimi.ui.applySystemBarInsets
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

/**
 * AdBlock rules & EasyList subscription manager hosted inside [io.github.daisukikaffuchino.hoshimi.settings.SettingsActivity].
 */
@AndroidEntryPoint
class AdBlockFragment : Fragment() {

    @Inject
    lateinit var adBlockManager: AdBlockManager

    @Inject
    lateinit var preferences: BrowserPreferences

    @Inject
    lateinit var eventBus: BrowserEventBus

    private var _binding: FragmentSettingsListBinding? = null
    private val binding: FragmentSettingsListBinding get() = _binding!!
    private val adapter = SettingListAdapter()
    private var latestSubscriptions: List<SettingRecordEntity> = emptyList()
    private var latestCustomRules: List<SettingRecordEntity> = emptyList()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingsListBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.settingsListTitle.text = getString(R.string.adblock_title)
        binding.settingsListBackButton.setOnClickListener {
            (activity as? SettingsHostNavigator)?.navigateBackFromFragment()
                ?: activity?.onBackPressedDispatcher?.onBackPressed()
        }
        binding.settingsListRecyclerView.layoutManager = LinearLayoutManager(requireContext())
        binding.settingsListRecyclerView.adapter = adapter
        binding.settingsListRoot.applySystemBarInsets(
            headerView = binding.settingsListHeader,
            contentView = binding.settingsListRecyclerView,
            includeIme = true
        )
        observeAdBlockState()
    }

    override fun onStart() {
        super.onStart()
        adBlockManager.flushPendingStats()
    }

    override fun onDestroyView() {
        _binding?.settingsListRecyclerView?.adapter = null
        _binding = null
        super.onDestroyView()
    }

    private fun observeAdBlockState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    adBlockManager.stats,
                    adBlockManager.totalBlockedSession,
                    adBlockManager.observeSubscriptions(),
                    adBlockManager.observeCustomRules(),
                    preferences.settingsFlow
                ) { stats, blockedCount, subs, customRules, settings ->
                    latestSubscriptions = subs
                    latestCustomRules = customRules
                    buildRows(stats, blockedCount, subs, customRules, settings)
                }.collect { rows ->
                    adapter.submitList(rows)
                }
            }
        }
    }

    private fun buildRows(
        stats: AdBlockStats,
        blockedCount: Int,
        subscriptions: List<SettingRecordEntity>,
        customRules: List<SettingRecordEntity>,
        settings: BrowserSettingsSnapshot
    ): List<SettingRow> {
        val ctx = requireContext()
        val rows = ArrayList<SettingRow>()

        val displayTotalBlocked = maxOf(settings.adBlockTotalBlockedCount, blockedCount.toLong())
        val savedFormatted = Formatter.formatShortFileSize(ctx, settings.adBlockTotalSavedBytes)
        val autoUpdateDaysList = AUTO_UPDATE_DAYS
        val autoUpdateLabels = listOf(
            getString(R.string.adblock_auto_update_off),
            getString(R.string.adblock_auto_update_1d),
            getString(R.string.adblock_auto_update_3d),
            getString(R.string.adblock_auto_update_7d),
            getString(R.string.adblock_auto_update_15d)
        )
        val selectedIntervalIdx = autoUpdateDaysList.indexOf(settings.adBlockAutoUpdateDays).takeIf { it >= 0 } ?: 2
        val lastSyncText = if (settings.adBlockLastAutoSyncMs > 0L) {
            getString(
                R.string.adblock_last_sync_format,
                SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(settings.adBlockLastAutoSyncMs))
            )
        } else {
            getString(R.string.adblock_never_updated)
        }

        rows += SettingRow.AdBlockStatsRow(
            id = "ab_summary",
            totalBlocked = displayTotalBlocked,
            savedBytesLabel = savedFormatted,
            networkRuleCount = stats.networkBlockCount,
            cosmeticRuleCount = stats.cosmeticRuleCount,
            exceptionRuleCount = stats.networkExceptionCount,
            sessionBlockedCount = blockedCount
        )
        rows += SettingRow.Header("ab_h_stats", getString(R.string.adblock_group_status))
        rows += SettingRow.SwitchRow(
            id = "ab_master_enabled",
            title = getString(R.string.adblock_master_enabled),
            summary = getString(R.string.settings_adblock_desc),
            checked = settings.adBlockEnabled,
            onToggle = { isChecked ->
                lifecycleScope.launch {
                    preferences.setAdBlockEnabled(isChecked)
                    eventBus.emit(BrowserTransientEvent.GlobalSettingsUpdated)
                    eventBus.emit(BrowserTransientEvent.AdBlockRulesUpdated)
                }
            }
        )
        rows += SettingRow.SwitchRow(
            id = "ab_builtin_enabled",
            title = getString(R.string.adblock_builtin_title),
            summary = getString(R.string.adblock_builtin_desc),
            checked = settings.adBlockBuiltInEnabled,
            enabled = settings.adBlockEnabled,
            onToggle = { isChecked ->
                lifecycleScope.launch {
                    preferences.setAdBlockBuiltInEnabled(isChecked)
                    adBlockManager.reloadRules()
                    eventBus.emit(BrowserTransientEvent.AdBlockRulesUpdated)
                }
            }
        )
        rows += SettingRow.SingleChoiceRow(
            id = "ab_auto_update",
            title = getString(R.string.adblock_auto_update_title),
            currentLabel = autoUpdateLabels[selectedIntervalIdx],
            options = autoUpdateLabels,
            selectedIndex = selectedIntervalIdx,
            enabled = settings.adBlockEnabled,
            onSelected = { idx ->
                val chosenDays = autoUpdateDaysList.getOrElse(idx) { 3 }
                lifecycleScope.launch {
                    preferences.setAdBlockAutoUpdateDays(chosenDays)
                }
            }
        )
        rows += SettingRow.ActionRow(
            id = "ab_sync_all",
            title = getString(R.string.adblock_sync_all),
            summary = lastSyncText,
            enabled = settings.adBlockEnabled,
            onClick = { syncAllNow() }
        )

        rows += SettingRow.Header(
            "ab_h_custom",
            getString(R.string.adblock_group_custom_rules, customRules.size)
        )
        rows += SettingRow.ActionRow(
            id = "ab_bulk_edit_custom",
            title = getString(R.string.adblock_bulk_edit_title),
            summary = getString(R.string.adblock_bulk_edit_desc),
            onClick = { showBulkEditCustomRulesDialog() }
        )
        customRules.forEach { rule ->
            rows += SettingRow.ActionRow(
                id = "rule_${rule.id}",
                title = rule.content,
                summary = getString(R.string.adblock_tap_to_restore),
                onClick = {
                    val dialogCtx = context ?: return@ActionRow
                    MaterialAlertDialogBuilder(dialogCtx)
                        .setTitle(R.string.adblock_delete_rule_title)
                        .setMessage(rule.content)
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            lifecycleScope.launch {
                                adBlockManager.deleteRuleOrSubscription(rule.id, isSubscription = false)
                                eventBus.emit(BrowserTransientEvent.AdBlockRulesUpdated)
                                context?.let {
                                    Toast.makeText(it, R.string.adblock_rule_restored_toast, Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
            )
        }
        if (customRules.isNotEmpty()) {
            rows += SettingRow.ActionRow(
                id = "ab_clear_all_custom",
                title = getString(R.string.adblock_clear_all_custom),
                summary = getString(R.string.adblock_clear_all_custom_desc),
                onClick = {
                    val dialogCtx = context ?: return@ActionRow
                    MaterialAlertDialogBuilder(dialogCtx)
                        .setTitle(R.string.adblock_clear_all_custom)
                        .setMessage(R.string.adblock_clear_all_custom_confirm)
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            lifecycleScope.launch {
                                adBlockManager.clearAllCustomRules()
                                eventBus.emit(BrowserTransientEvent.AdBlockRulesUpdated)
                                context?.let {
                                    Toast.makeText(it, R.string.adblock_rule_restored_toast, Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
            )
        }
        rows += SettingRow.ActionRow(
            id = "ab_add_rule",
            title = getString(R.string.adblock_add_custom_rule),
            summary = getString(R.string.adblock_add_custom_rule_desc),
            iconRes = R.drawable.ic_sym_add,
            onClick = { showAddCustomRuleDialog() }
        )

        rows += SettingRow.Header("ab_h_subs", getString(R.string.adblock_group_subscriptions))
        rows += SettingRow.ActionRow(
            id = "ab_add_preset",
            title = getString(R.string.adblock_add_preset),
            summary = "EasyList / EasyList China / EasyPrivacy",
            iconRes = R.drawable.ic_sym_add,
            onClick = { showPresetSubscriptionDialog() }
        )
        rows += SettingRow.ActionRow(
            id = "ab_add_sub",
            title = getString(R.string.adblock_add_custom_sub),
            summary = getString(R.string.adblock_add_custom_sub_desc),
            iconRes = R.drawable.ic_sym_add,
            onClick = { showCustomSubscriptionDialog() }
        )
        subscriptions.forEach { sub ->
            val enabled = (sub.flag and AdBlockManager.FLAG_DISABLED) == 0
            rows += SettingRow.SwitchRow(
                id = "sub_${sub.id}",
                title = sub.title,
                summary = sub.content,
                checked = enabled,
                onToggle = { isChecked ->
                    lifecycleScope.launch {
                        adBlockManager.setSubscriptionEnabled(sub.id, isChecked)
                        eventBus.emit(BrowserTransientEvent.AdBlockRulesUpdated)
                    }
                },
                onRowClick = { showSubscriptionActions(sub, enabled) },
                onLongClick = { showSubscriptionActions(sub, enabled) }
            )
        }

        return rows
    }

    private fun syncAllNow() {
        val ctx = context ?: return
        Toast.makeText(ctx, R.string.adblock_syncing_toast, Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val summary = adBlockManager.syncAllSubscriptions()
            context?.let {
                Toast.makeText(
                    it,
                    it.getString(
                        R.string.adblock_sync_done_toast,
                        summary.updatedCount,
                        summary.notModifiedCount,
                        summary.failedCount
                    ),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun showPresetSubscriptionDialog() {
        val ctx = context ?: return
        val presets = AdBlockManager.PRESET_SUBSCRIPTIONS
        val existingUrls = latestSubscriptions.mapTo(HashSet()) {
            AdBlockManager.normalizeSubscriptionUrl(it.content)
        }
        val labels = presets.map { (name, url) ->
            val isAdded = AdBlockManager.normalizeSubscriptionUrl(url) in existingUrls
            val displayName = if (isAdded) "$name ${getString(R.string.adblock_sub_added_badge)}" else name
            "$displayName\n$url"
        }.toTypedArray()
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.adblock_add_preset)
            .setItems(labels) { _, which ->
                val (name, url) = presets[which]
                if (AdBlockManager.normalizeSubscriptionUrl(url) in existingUrls) {
                    context?.let { Toast.makeText(it, R.string.adblock_sub_duplicate_toast, Toast.LENGTH_SHORT).show() }
                    return@setItems
                }
                lifecycleScope.launch {
                    val id = adBlockManager.addSubscription(name, url)
                    if (id == AdBlockManager.RESULT_DUPLICATE) {
                        context?.let { Toast.makeText(it, R.string.adblock_sub_duplicate_toast, Toast.LENGTH_SHORT).show() }
                    } else if (id > 0L) {
                        context?.let {
                            Toast.makeText(it, it.getString(R.string.adblock_sub_added_toast, name), Toast.LENGTH_SHORT).show()
                        }
                        eventBus.emit(BrowserTransientEvent.AdBlockRulesUpdated)
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showCustomSubscriptionDialog() {
        val ctx = context ?: return
        val (nameField, nameInput) = MaterialDialogInputs.createField(
            context = ctx,
            hint = getString(R.string.adblock_sub_name_hint)
        )
        val (urlField, urlInput) = MaterialDialogInputs.createField(
            context = ctx,
            hint = "https://example.com/easylist.txt",
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
            topMarginDp = 12
        )
        val box = MaterialDialogInputs.createContainer(ctx, nameField, urlField)
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.adblock_add_custom_sub)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val url = urlInput.text?.toString()?.trim().orEmpty()
                val title = nameInput.text?.toString()?.trim().orEmpty().ifBlank { url }
                if (url.isHttpOrHttpsUrl()) {
                    lifecycleScope.launch {
                        val id = adBlockManager.addSubscription(title, url)
                        if (id == AdBlockManager.RESULT_DUPLICATE) {
                            context?.let { Toast.makeText(it, R.string.adblock_sub_duplicate_toast, Toast.LENGTH_SHORT).show() }
                        } else if (id > 0L) {
                            context?.let {
                                Toast.makeText(it, it.getString(R.string.adblock_sub_added_toast, title), Toast.LENGTH_SHORT).show()
                            }
                            eventBus.emit(BrowserTransientEvent.AdBlockRulesUpdated)
                        }
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showSubscriptionActions(sub: SettingRecordEntity, enabled: Boolean) {
        val ctx = context ?: return
        val toggleLabel = if (enabled) getString(R.string.adblock_disable) else getString(R.string.adblock_enable)
        MaterialAlertDialogBuilder(ctx)
            .setTitle(sub.title)
            .setItems(
                arrayOf(
                    getString(R.string.adblock_sync_now),
                    toggleLabel,
                    getString(R.string.download_action_delete)
                )
            ) { _, which ->
                lifecycleScope.launch {
                    when (which) {
                        0 -> {
                            context?.let { Toast.makeText(it, R.string.adblock_syncing_toast, Toast.LENGTH_SHORT).show() }
                            adBlockManager.syncSubscriptionNow(sub)
                            eventBus.emit(BrowserTransientEvent.AdBlockRulesUpdated)
                        }
                        1 -> {
                            adBlockManager.setSubscriptionEnabled(sub.id, !enabled)
                            eventBus.emit(BrowserTransientEvent.AdBlockRulesUpdated)
                        }
                        else -> {
                            adBlockManager.deleteRuleOrSubscription(sub.id, isSubscription = true)
                            eventBus.emit(BrowserTransientEvent.AdBlockRulesUpdated)
                        }
                    }
                }
            }
            .show()
    }

    private fun showAddCustomRuleDialog() {
        val ctx = context ?: return
        val (field, input) = MaterialDialogInputs.createField(
            context = ctx,
            hint = "||ads.example.com^ 或 example.com##.ad-box"
        )
        val box = MaterialDialogInputs.createContainer(ctx, field)
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.adblock_add_custom_rule)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val rule = input.text?.toString()?.trim().orEmpty()
                if (rule.isNotEmpty()) {
                    lifecycleScope.launch {
                        adBlockManager.addCustomRule(rule)
                        eventBus.emit(BrowserTransientEvent.AdBlockRulesUpdated)
                        context?.let { Toast.makeText(it, R.string.adblock_rule_saved_toast, Toast.LENGTH_SHORT).show() }
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showBulkEditCustomRulesDialog(initialTextOverride: String? = null) {
        val ctx = context ?: return
        val initialText = initialTextOverride ?: latestCustomRules.joinToString("\n") { it.content }
        val (field, input) = MaterialDialogInputs.createField(
            context = ctx,
            hint = getString(R.string.adblock_bulk_edit_hint),
            initialValue = initialText,
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        )
        input.typeface = Typeface.MONOSPACE
        input.minLines = 8
        input.maxLines = 14
        input.gravity = Gravity.TOP or Gravity.START
        input.isSingleLine = false
        input.setHorizontallyScrolling(false)
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.adblock_bulk_edit_title)
            .setView(MaterialDialogInputs.createContainer(ctx, field))
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val raw = input.text?.toString().orEmpty()
                val errors = AdBlockRuleEngine.validateCustomRulesText(raw)
                if (errors.isNotEmpty()) {
                    val dialogCtx = context ?: return@setPositiveButton
                    val msg = buildString {
                        append(dialogCtx.getString(R.string.adblock_syntax_error_header)).append("\n\n")
                        errors.take(20).forEach { err ->
                            append('#').append(err.lineNumber).append(": ").append(err.line).append('\n')
                        }
                    }.trimEnd()
                    MaterialAlertDialogBuilder(dialogCtx)
                        .setTitle(R.string.adblock_syntax_error_title)
                        .setMessage(msg)
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            showBulkEditCustomRulesDialog(initialTextOverride = raw)
                        }
                        .show()
                    return@setPositiveButton
                }
                val lines = raw.lineSequence()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .toList()
                lifecycleScope.launch {
                    adBlockManager.replaceAllCustomRules(lines)
                    eventBus.emit(BrowserTransientEvent.AdBlockRulesUpdated)
                    context?.let {
                        Toast.makeText(it, R.string.adblock_rule_saved_toast, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    companion object {
        private val AUTO_UPDATE_DAYS = listOf(0, 1, 3, 7, 15)

        fun newInstance(): AdBlockFragment = AdBlockFragment()
    }
}
