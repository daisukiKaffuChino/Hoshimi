package io.github.daisukikaffuchino.hoshimi.settings

import android.os.Bundle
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
import io.github.daisukikaffuchino.hoshimi.adblock.AdBlockManager
import io.github.daisukikaffuchino.hoshimi.data.model.CookiePolicy
import io.github.daisukikaffuchino.hoshimi.data.model.SiteConfig
import io.github.daisukikaffuchino.hoshimi.data.model.SitePermissionMode
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot
import io.github.daisukikaffuchino.hoshimi.databinding.FragmentSettingsListBinding
import io.github.daisukikaffuchino.hoshimi.events.BrowserEventBus
import io.github.daisukikaffuchino.hoshimi.events.BrowserTransientEvent
import io.github.daisukikaffuchino.hoshimi.site.SiteConfigRepository
import io.github.daisukikaffuchino.hoshimi.site.SiteSettingsResolver
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogChoices
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogInputs
import io.github.daisukikaffuchino.hoshimi.ui.applySystemBarInsets
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject
import androidx.core.view.isVisible

/**
 * Per-site 14-item configuration + master toggle + single-site AdBlock toggle backed by Room `conf`.
 * Emits [BrowserTransientEvent.SiteConfigUpdated] so [io.github.daisukikaffuchino.hoshimi.shell.ShellActivity] applies changes live.
 */
@AndroidEntryPoint
class SiteSettingsFragment : Fragment() {

    @Inject
    lateinit var preferences: BrowserPreferences

    @Inject
    lateinit var siteConfigRepository: SiteConfigRepository

    @Inject
    lateinit var eventBus: BrowserEventBus

    @Inject
    lateinit var adBlockManager: AdBlockManager

    private var _binding: FragmentSettingsListBinding? = null
    private val binding: FragmentSettingsListBinding get() = _binding!!
    private val adapter = SettingListAdapter()
    private var domain: String = ""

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
        val normalized = SettingsStandalonePolicy.normalizeSiteDomain(arguments?.getString(ARG_DOMAIN))
        if (normalized == null) {
            (activity as? SettingsHostNavigator)?.navigateBackFromFragment()
                ?: activity?.onBackPressedDispatcher?.onBackPressed()
            return
        }
        domain = normalized

        binding.settingsListTitle.text = getString(R.string.site_settings_header_title)
        binding.settingsListBackButton.setOnClickListener {
            (activity as? SettingsHostNavigator)?.navigateBackFromFragment()
                ?: activity?.onBackPressedDispatcher?.onBackPressed()
        }
        binding.settingsListResetButton.isVisible = true
        binding.settingsListResetButton.tooltipText = getString(R.string.site_opt_reset)
        binding.settingsListResetButton.setOnClickListener { confirmResetSiteSettings() }

        binding.settingsListRecyclerView.layoutManager = LinearLayoutManager(requireContext())
        binding.settingsListRecyclerView.adapter = adapter
        binding.settingsListRoot.applySystemBarInsets(
            headerView = binding.settingsListHeader,
            contentView = binding.settingsListRecyclerView,
            includeIme = true
        )
        observeDomainConfig()
    }

    override fun onDestroyView() {
        _binding?.settingsListRecyclerView?.adapter = null
        _binding = null
        super.onDestroyView()
    }

    private fun confirmResetSiteSettings() {
        val ctx = context ?: return
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.site_opt_reset)
            .setMessage(getString(R.string.site_opt_reset_confirm, domain))
            .setPositiveButton(R.string.site_opt_reset_short) { _, _ ->
                lifecycleScope.launch {
                    siteConfigRepository.clearOverride(domain)
                    eventBus.emit(BrowserTransientEvent.SiteConfigUpdated(domain))
                    context?.let { Toast.makeText(it, R.string.site_reset_toast, Toast.LENGTH_SHORT).show() }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun observeDomainConfig() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    preferences.settingsFlow,
                    siteConfigRepository.configsByDomain,
                    adBlockManager.observeCustomRules()
                ) { global, allOverrides, _ ->
                    global to allOverrides[domain]
                }.collect { (global, override) ->
                    adapter.submitList(buildSiteRows(global, override))
                }
            }
        }
    }

    private fun buildSiteRows(
        global: BrowserSettingsSnapshot,
        override: SiteConfig?
    ): List<SettingRow> {
        val masterEnabled = override != null && override.enabled
        val effective = SiteSettingsResolver.resolve(domain, global, override)
        val uaLabel = effective.userAgent?.takeIf { it.isNotBlank() }
            ?: getString(R.string.site_opt_ua_default)
        val textSizeSuffix = if (override?.textSize == null || !masterEnabled) "% (默认)" else "%"

        return listOf(
            SettingRow.SwitchRow(
                id = "site_master_enabled",
                title = getString(R.string.site_opt_enable_for_domain, domain),
                checked = masterEnabled,
                onToggle = { enabled ->
                    updateOverride { existing -> (existing ?: SiteConfig()).copy(enabled = enabled) }
                }
            ),

            SettingRow.Header("s_content", getString(R.string.site_group_content)),
            SettingRow.SliderRow(
                id = "site_text_size",
                title = getString(R.string.site_opt_text_size),
                value = effective.textSize,
                min = 50,
                max = 250,
                step = 5,
                unitSuffix = textSizeSuffix,
                onCommitted = { v ->
                    updateOverride { existing ->
                        (existing ?: SiteConfig(enabled = true)).copy(enabled = true, textSize = v)
                    }
                },
                enabled = masterEnabled
            ),
            SettingRow.ActionRow(
                id = "site_ua",
                title = getString(R.string.site_opt_user_agent),
                summary = uaLabel,
                onClick = { showUserAgentDialog() },
                enabled = masterEnabled
            ),
            SettingRow.SwitchRow(
                id = "site_js",
                title = getString(R.string.site_opt_javascript),
                checked = effective.javascript,
                onToggle = { v ->
                    updateOverride { existing ->
                        (existing ?: SiteConfig(enabled = true)).copy(enabled = true, javascript = v)
                    }
                },
                enabled = masterEnabled
            ),
            SettingRow.ActionRow(
                id = "site_cookies",
                title = getString(R.string.site_opt_cookies),
                summary = cookiePolicySummary(
                    effective.cookies,
                    isDefault = !masterEnabled || override?.cookies == null
                ),
                onClick = {
                    showCookiePolicyDialog(effective.cookies) { policy ->
                        updateOverride { existing ->
                            (existing ?: SiteConfig(enabled = true)).copy(enabled = true, cookies = policy)
                        }
                    }
                },
                enabled = masterEnabled
            ),
            SettingRow.SwitchRow(
                id = "site_images",
                title = getString(R.string.site_opt_images),
                checked = effective.images,
                onToggle = { v ->
                    updateOverride { existing ->
                        (existing ?: SiteConfig(enabled = true)).copy(enabled = true, images = v)
                    }
                },
                enabled = masterEnabled
            ),
            SettingRow.SwitchRow(
                id = "site_desktop",
                title = getString(R.string.site_opt_desktop),
                checked = effective.desktopMode,
                onToggle = { v ->
                    updateOverride { existing ->
                        (existing ?: SiteConfig(enabled = true)).copy(enabled = true, desktopMode = v)
                    }
                },
                enabled = masterEnabled
            ),

            SettingRow.Header("s_behavior", getString(R.string.site_group_behavior)),
            SettingRow.SwitchRow(
                id = "site_adblock",
                title = getString(R.string.site_opt_adblock),
                checked = effective.adBlock,
                onToggle = { v ->
                    updateOverride { existing ->
                        (existing ?: SiteConfig(enabled = true)).copy(enabled = true, adBlock = v)
                    }
                },
                enabled = masterEnabled
            ),
            SettingRow.ActionRow(
                id = "site_marked_ads",
                title = getString(
                    R.string.site_opt_marked_ads,
                    adBlockManager.customRuleCountForDomain(domain)
                ),
                summary = getString(R.string.site_opt_marked_ads_desc),
                onClick = { (activity as? SettingsHostNavigator)?.openAdBlockFragment() },
                showChevron = true,
                enabled = true
            ),
            SettingRow.SwitchRow(
                id = "site_popups",
                title = getString(R.string.site_opt_popups),
                checked = effective.popups,
                onToggle = { v ->
                    updateOverride { existing ->
                        (existing ?: SiteConfig(enabled = true)).copy(enabled = true, popups = v)
                    }
                },
                enabled = masterEnabled
            ),
            SettingRow.ActionRow(
                id = "site_redirect",
                title = getString(R.string.site_opt_redirect),
                summary = permissionSummary(effective.pageRedirection, isDefault = !masterEnabled || override?.pageRedirection == null),
                onClick = {
                    showPermissionModeDialog(R.string.site_opt_redirect, effective.pageRedirection) { mode ->
                        updateOverride { existing ->
                            (existing ?: SiteConfig(enabled = true)).copy(enabled = true, pageRedirection = mode)
                        }
                    }
                },
                enabled = masterEnabled
            ),
            SettingRow.ActionRow(
                id = "site_open_app",
                title = getString(R.string.site_opt_open_app),
                summary = permissionSummary(effective.openApp, isDefault = !masterEnabled || override?.openApp == null),
                onClick = {
                    showPermissionModeDialog(R.string.site_opt_open_app, effective.openApp) { mode ->
                        updateOverride { existing ->
                            (existing ?: SiteConfig(enabled = true)).copy(enabled = true, openApp = mode)
                        }
                    }
                },
                enabled = masterEnabled
            ),
            SettingRow.SwitchRow(
                id = "site_back_no_reload",
                title = getString(R.string.site_opt_back_no_reload),
                checked = effective.goBackWithoutReloading,
                onToggle = { v ->
                    updateOverride { existing ->
                        (existing ?: SiteConfig(enabled = true)).copy(enabled = true, goBackWithoutReloading = v)
                    }
                },
                enabled = masterEnabled
            ),

            SettingRow.Header("s_perms", getString(R.string.site_group_permissions)),
            SettingRow.ActionRow(
                id = "site_location",
                title = getString(R.string.site_opt_location),
                summary = permissionSummary(effective.location, isDefault = !masterEnabled || override?.location == null),
                onClick = {
                    showPermissionModeDialog(R.string.site_opt_location, effective.location) { mode ->
                        updateOverride { existing ->
                            (existing ?: SiteConfig(enabled = true)).copy(enabled = true, location = mode)
                        }
                    }
                },
                enabled = masterEnabled
            ),
            SettingRow.ActionRow(
                id = "site_camera",
                title = getString(R.string.site_opt_camera),
                summary = permissionSummary(effective.camera, isDefault = !masterEnabled || override?.camera == null),
                onClick = {
                    showPermissionModeDialog(R.string.site_opt_camera, effective.camera) { mode ->
                        updateOverride { existing ->
                            (existing ?: SiteConfig(enabled = true)).copy(enabled = true, camera = mode)
                        }
                    }
                },
                enabled = masterEnabled
            ),
            SettingRow.ActionRow(
                id = "site_microphone",
                title = getString(R.string.site_opt_microphone),
                summary = permissionSummary(effective.microphone, isDefault = !masterEnabled || override?.microphone == null),
                onClick = {
                    showPermissionModeDialog(R.string.site_opt_microphone, effective.microphone) { mode ->
                        updateOverride { existing ->
                            (existing ?: SiteConfig(enabled = true)).copy(enabled = true, microphone = mode)
                        }
                    }
                },
                enabled = masterEnabled
            ),
            SettingRow.ActionRow(
                id = "site_clipboard",
                title = getString(R.string.site_opt_clipboard),
                summary = permissionSummary(effective.clipboard, isDefault = !masterEnabled || override?.clipboard == null),
                onClick = {
                    showPermissionModeDialog(R.string.site_opt_clipboard, effective.clipboard) { mode ->
                        updateOverride { existing ->
                            (existing ?: SiteConfig(enabled = true)).copy(enabled = true, clipboard = mode)
                        }
                    }
                },
                enabled = masterEnabled
            )
        )
    }

    private fun cookiePolicyLabel(policy: CookiePolicy): String = when (policy) {
        CookiePolicy.ALLOW -> getString(R.string.cookie_policy_allow)
        CookiePolicy.BLOCK_THIRD_PARTY -> getString(R.string.cookie_policy_block_third_party)
        CookiePolicy.BLOCK -> getString(R.string.cookie_policy_block)
    }

    private fun cookiePolicySummary(policy: CookiePolicy, isDefault: Boolean): String {
        val label = cookiePolicyLabel(policy)
        return if (isDefault) getString(R.string.site_perm_default_format, label) else label
    }

    private fun showCookiePolicyDialog(
        current: CookiePolicy,
        onSelected: (CookiePolicy) -> Unit
    ) {
        val ctx = context ?: return
        val policies = listOf(CookiePolicy.ALLOW, CookiePolicy.BLOCK_THIRD_PARTY, CookiePolicy.BLOCK)
        val labels = policies.map { cookiePolicyLabel(it) }
        val selectedIndex = policies.indexOf(current).coerceAtLeast(0)
        MaterialDialogChoices.showSingleChoice(
            context = ctx,
            titleRes = R.string.site_opt_cookies,
            options = labels,
            selectedIndex = selectedIndex,
            onSelected = { idx -> policies.getOrNull(idx)?.let(onSelected) }
        )
    }

    private fun permissionLabel(mode: SitePermissionMode): String = when (mode) {
        SitePermissionMode.ALLOW -> getString(R.string.site_perm_allow)
        SitePermissionMode.ASK -> getString(R.string.site_perm_ask)
        SitePermissionMode.BLOCK -> getString(R.string.site_perm_block)
    }

    private fun permissionSummary(mode: SitePermissionMode, isDefault: Boolean): String {
        val label = permissionLabel(mode)
        return if (isDefault) getString(R.string.site_perm_default_format, label) else label
    }

    private fun showPermissionModeDialog(
        titleRes: Int,
        current: SitePermissionMode,
        onSelected: (SitePermissionMode) -> Unit
    ) {
        val ctx = context ?: return
        val modes = listOf(SitePermissionMode.ALLOW, SitePermissionMode.ASK, SitePermissionMode.BLOCK)
        val labels = modes.map { permissionLabel(it) }
        val selectedIndex = modes.indexOf(current).coerceAtLeast(0)
        MaterialDialogChoices.showSingleChoice(
            context = ctx,
            titleRes = titleRes,
            options = labels,
            selectedIndex = selectedIndex,
            onSelected = { idx -> modes.getOrNull(idx)?.let(onSelected) }
        )
    }

    private fun showUserAgentDialog() {
        val ctx = context ?: return
        val currentUa = siteConfigRepository.getOverrideSync(domain)?.userAgent.orEmpty()
        val (field, input) = MaterialDialogInputs.createField(
            context = ctx,
            hint = getString(R.string.site_opt_ua_hint),
            initialValue = currentUa
        )
        val wrapper = MaterialDialogInputs.createContainer(ctx, field)
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.site_opt_user_agent)
            .setView(wrapper)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val value = input.text?.toString()?.trim().takeUnless { it.isNullOrEmpty() }
                updateOverride { existing ->
                    (existing ?: SiteConfig(enabled = true)).copy(enabled = true, userAgent = value)
                }
            }
            .setNeutralButton(R.string.site_opt_ua_default) { _, _ ->
                updateOverride { existing ->
                    (existing ?: SiteConfig(enabled = true)).copy(enabled = true, userAgent = null)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun updateOverride(transform: (SiteConfig?) -> SiteConfig) {
        lifecycleScope.launch {
            siteConfigRepository.updateOverride(domain, transform)
            eventBus.emit(BrowserTransientEvent.SiteConfigUpdated(domain))
        }
    }

    companion object {
        private const val ARG_DOMAIN = "arg_domain"

        fun newInstance(domain: String): SiteSettingsFragment =
            SiteSettingsFragment().apply {
                arguments = Bundle().apply {
                    putString(ARG_DOMAIN, domain)
                }
            }
    }
}
