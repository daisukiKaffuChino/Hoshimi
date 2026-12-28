package io.github.daisukikaffuchino.hoshimi.adblock

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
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
import io.github.daisukikaffuchino.hoshimi.data.db.entity.SettingRecordEntity
import io.github.daisukikaffuchino.hoshimi.databinding.ActivitySettingsBinding
import io.github.daisukikaffuchino.hoshimi.events.BrowserEventBus
import io.github.daisukikaffuchino.hoshimi.events.BrowserTransientEvent
import io.github.daisukikaffuchino.hoshimi.settings.SettingListAdapter
import io.github.daisukikaffuchino.hoshimi.settings.SettingRow
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogInputs
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * AdBlock rules & EasyList subscription manager built on [SettingListAdapter].
 */
@AndroidEntryPoint
class AdBlockActivity : FragmentActivity() {

    @Inject
    lateinit var adBlockManager: AdBlockManager

    @Inject
    lateinit var eventBus: BrowserEventBus

    private lateinit var binding: ActivitySettingsBinding
    private val adapter = SettingListAdapter()
    private var latestSubscriptions: List<SettingRecordEntity> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.settingsTitle.text = getString(R.string.adblock_title)
        binding.settingsBackButton.setOnClickListener { finish() }
        binding.settingsRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.settingsRecyclerView.adapter = adapter

        setupInsets()
        syncSystemBars()
        observeAdBlockState()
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

    private fun observeAdBlockState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    adBlockManager.stats,
                    adBlockManager.totalBlockedSession,
                    adBlockManager.observeSubscriptions(),
                    adBlockManager.observeCustomRules()
                ) { stats, blockedCount, subs, customRules ->
                    latestSubscriptions = subs
                    buildRows(stats, blockedCount, subs, customRules)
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
        customRules: List<SettingRecordEntity>
    ): List<SettingRow> {
        val rows = ArrayList<SettingRow>()

        rows += SettingRow.Header("ab_h_stats", getString(R.string.adblock_group_status))
        rows += SettingRow.ActionRow(
            id = "ab_summary",
            title = getString(
                R.string.adblock_stats_title,
                stats.networkBlockCount,
                stats.cosmeticRuleCount
            ),
            summary = getString(
                R.string.adblock_stats_summary,
                stats.networkExceptionCount,
                blockedCount
            ),
            onClick = { syncAllNow() }
        )
        rows += SettingRow.ActionRow(
            id = "ab_sync_all",
            title = getString(R.string.adblock_sync_all),
            summary = getString(R.string.adblock_sync_all_desc),
            onClick = { syncAllNow() }
        )

        rows += SettingRow.Header(
            "ab_h_custom",
            getString(R.string.adblock_group_custom_rules, customRules.size)
        )
        customRules.forEach { rule ->
            rows += SettingRow.ActionRow(
                id = "rule_${rule.id}",
                title = rule.content,
                summary = getString(R.string.adblock_tap_to_restore),
                onClick = {
                    MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.adblock_delete_rule_title)
                        .setMessage(rule.content)
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            lifecycleScope.launch {
                                adBlockManager.deleteRuleOrSubscription(rule.id, isSubscription = false)
                                eventBus.emit(BrowserTransientEvent.AdBlockRulesUpdated)
                                Toast.makeText(this@AdBlockActivity, R.string.adblock_rule_restored_toast, Toast.LENGTH_SHORT).show()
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
                    MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.adblock_clear_all_custom)
                        .setMessage(R.string.adblock_clear_all_custom_confirm)
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            lifecycleScope.launch {
                                adBlockManager.clearAllCustomRules()
                                eventBus.emit(BrowserTransientEvent.AdBlockRulesUpdated)
                                Toast.makeText(this@AdBlockActivity, R.string.adblock_rule_restored_toast, Toast.LENGTH_SHORT).show()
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
            onClick = { showAddCustomRuleDialog() }
        )

        rows += SettingRow.Header("ab_h_subs", getString(R.string.adblock_group_subscriptions))
        rows += SettingRow.ActionRow(
            id = "ab_add_preset",
            title = getString(R.string.adblock_add_preset),
            summary = "EasyList / EasyList China / EasyPrivacy",
            onClick = { showPresetSubscriptionDialog() }
        )
        rows += SettingRow.ActionRow(
            id = "ab_add_sub",
            title = getString(R.string.adblock_add_custom_sub),
            summary = getString(R.string.adblock_add_custom_sub_desc),
            onClick = { showCustomSubscriptionDialog() }
        )
        subscriptions.forEach { sub ->
            val enabled = (sub.flag and AdBlockManager.FLAG_DISABLED) == 0
            val stateLabel = getString(
                if (enabled) R.string.adblock_status_enabled else R.string.adblock_status_disabled
            )
            rows += SettingRow.SwitchRow(
                id = "sub_${sub.id}",
                title = sub.title,
                summary = "$stateLabel · ${sub.content}",
                checked = enabled,
                onToggle = { isChecked ->
                    if (isChecked != enabled) {
                        lifecycleScope.launch {
                            adBlockManager.toggleSubscriptionEnabled(sub)
                            eventBus.emit(BrowserTransientEvent.AdBlockRulesUpdated)
                        }
                    }
                },
                onRowClick = { showSubscriptionActions(sub, enabled) },
                onLongClick = { showSubscriptionActions(sub, enabled) }
            )
        }

        return rows
    }

    private fun syncAllNow() {
        Toast.makeText(this, R.string.adblock_syncing_toast, Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val summary = adBlockManager.syncAllSubscriptions()
            Toast.makeText(
                this@AdBlockActivity,
                getString(
                    R.string.adblock_sync_done_toast,
                    summary.updatedCount,
                    summary.notModifiedCount,
                    summary.failedCount
                ),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun showPresetSubscriptionDialog() {
        val presets = AdBlockManager.PRESET_SUBSCRIPTIONS
        val existingUrls = latestSubscriptions.mapTo(HashSet()) {
            AdBlockManager.normalizeSubscriptionUrl(it.content)
        }
        val labels = presets.map { (name, url) ->
            val isAdded = AdBlockManager.normalizeSubscriptionUrl(url) in existingUrls
            val displayName = if (isAdded) "$name ${getString(R.string.adblock_sub_added_badge)}" else name
            "$displayName\n$url"
        }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.adblock_add_preset)
            .setItems(labels) { _, which ->
                val (name, url) = presets[which]
                if (AdBlockManager.normalizeSubscriptionUrl(url) in existingUrls) {
                    Toast.makeText(this@AdBlockActivity, R.string.adblock_sub_duplicate_toast, Toast.LENGTH_SHORT).show()
                    return@setItems
                }
                lifecycleScope.launch {
                    val id = adBlockManager.addSubscription(name, url)
                    if (id == AdBlockManager.RESULT_DUPLICATE) {
                        Toast.makeText(this@AdBlockActivity, R.string.adblock_sub_duplicate_toast, Toast.LENGTH_SHORT).show()
                    } else if (id > 0L) {
                        Toast.makeText(this@AdBlockActivity, getString(R.string.adblock_sub_added_toast, name), Toast.LENGTH_SHORT).show()
                        eventBus.emit(BrowserTransientEvent.AdBlockRulesUpdated)
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showCustomSubscriptionDialog() {
        val (nameField, nameInput) = MaterialDialogInputs.createField(
            context = this,
            hint = getString(R.string.adblock_sub_name_hint)
        )
        val (urlField, urlInput) = MaterialDialogInputs.createField(
            context = this,
            hint = "https://example.com/easylist.txt",
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI,
            topMarginDp = 12
        )
        val box = MaterialDialogInputs.createContainer(this, nameField, urlField)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.adblock_add_custom_sub)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val url = urlInput.text?.toString()?.trim().orEmpty()
                val title = nameInput.text?.toString()?.trim().orEmpty().ifBlank { url }
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    lifecycleScope.launch {
                        val id = adBlockManager.addSubscription(title, url)
                        if (id == AdBlockManager.RESULT_DUPLICATE) {
                            Toast.makeText(this@AdBlockActivity, R.string.adblock_sub_duplicate_toast, Toast.LENGTH_SHORT).show()
                        } else if (id > 0L) {
                            Toast.makeText(this@AdBlockActivity, getString(R.string.adblock_sub_added_toast, title), Toast.LENGTH_SHORT).show()
                            eventBus.emit(BrowserTransientEvent.AdBlockRulesUpdated)
                        }
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showSubscriptionActions(sub: SettingRecordEntity, enabled: Boolean) {
        val toggleLabel = if (enabled) getString(R.string.adblock_disable) else getString(R.string.adblock_enable)
        MaterialAlertDialogBuilder(this)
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
                            Toast.makeText(this@AdBlockActivity, R.string.adblock_syncing_toast, Toast.LENGTH_SHORT).show()
                            adBlockManager.syncSubscriptionNow(sub)
                            eventBus.emit(BrowserTransientEvent.AdBlockRulesUpdated)
                        }
                        1 -> {
                            adBlockManager.toggleSubscriptionEnabled(sub)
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
        val (field, input) = MaterialDialogInputs.createField(
            context = this,
            hint = "||ads.example.com^ 或 example.com##.ad-box"
        )
        val box = MaterialDialogInputs.createContainer(this, field)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.adblock_add_custom_rule)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val rule = input.text?.toString()?.trim().orEmpty()
                if (rule.isNotEmpty()) {
                    lifecycleScope.launch {
                        adBlockManager.addCustomRule(rule)
                        eventBus.emit(BrowserTransientEvent.AdBlockRulesUpdated)
                        Toast.makeText(this@AdBlockActivity, R.string.adblock_rule_saved_toast, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    companion object {
        fun createIntent(context: Context): Intent = Intent(context, AdBlockActivity::class.java)
    }
}
