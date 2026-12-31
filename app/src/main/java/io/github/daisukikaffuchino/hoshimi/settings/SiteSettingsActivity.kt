package io.github.daisukikaffuchino.hoshimi.settings

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogInputs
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
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.adblock.AdBlockActivity
import io.github.daisukikaffuchino.hoshimi.adblock.AdBlockManager
import io.github.daisukikaffuchino.hoshimi.data.model.SiteConfig
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserSettingsSnapshot
import io.github.daisukikaffuchino.hoshimi.databinding.ActivitySettingsBinding
import io.github.daisukikaffuchino.hoshimi.events.BrowserEventBus
import io.github.daisukikaffuchino.hoshimi.events.BrowserTransientEvent
import io.github.daisukikaffuchino.hoshimi.site.SiteConfigRepository
import io.github.daisukikaffuchino.hoshimi.site.SiteSettingsResolver
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Per-site 14-item configuration + master toggle + single-site AdBlock toggle backed by Room `conf`.
 * Emits [BrowserTransientEvent.SiteConfigUpdated] so [ShellActivity] applies changes live.
 */
@AndroidEntryPoint
class SiteSettingsActivity : FragmentActivity() {

    @Inject
    lateinit var preferences: BrowserPreferences

    @Inject
    lateinit var siteConfigRepository: SiteConfigRepository

    @Inject
    lateinit var eventBus: BrowserEventBus

    @Inject
    lateinit var adBlockManager: AdBlockManager

    private lateinit var binding: ActivitySettingsBinding
    private val adapter = SettingListAdapter()
    private lateinit var domain: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        domain = intent.getStringExtra(EXTRA_DOMAIN)?.trim()?.lowercase().orEmpty()
        if (domain.isEmpty()) {
            finish()
            return
        }

        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        enableEdgeToEdgeAndSyncBars()

        binding.settingsTitle.text = getString(R.string.site_settings_header_title)
        binding.settingsBackButton.setOnClickListener { finish() }
        binding.settingsResetButton.visibility = View.VISIBLE
        binding.settingsResetButton.tooltipText = getString(R.string.site_opt_reset)
        binding.settingsResetButton.setOnClickListener { confirmResetSiteSettings() }

        binding.settingsRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.settingsRecyclerView.adapter = adapter

        binding.settingsRoot.applySystemBarInsets(
            headerView = binding.settingsHeader,
            contentView = binding.settingsRecyclerView,
            includeIme = true
        )
        observeDomainConfig()
    }

    private fun confirmResetSiteSettings() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.site_opt_reset)
            .setMessage(getString(R.string.site_opt_reset_confirm, domain))
            .setPositiveButton(R.string.site_opt_reset_short) { _, _ ->
                lifecycleScope.launch {
                    siteConfigRepository.clearOverride(domain)
                    eventBus.emit(BrowserTransientEvent.SiteConfigUpdated(domain))
                    Toast.makeText(this@SiteSettingsActivity, R.string.site_reset_toast, Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun observeDomainConfig() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    preferences.settingsFlow,
                    siteConfigRepository.configsByDomain
                ) { global, allOverrides ->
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
            SettingRow.SwitchRow(
                id = "site_cookies",
                title = getString(R.string.site_opt_cookies),
                checked = effective.cookies,
                onToggle = { v ->
                    updateOverride { existing ->
                        (existing ?: SiteConfig(enabled = true)).copy(enabled = true, cookies = v)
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
                onClick = { startActivity(AdBlockActivity.createIntent(this)) },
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
            SettingRow.SwitchRow(
                id = "site_redirect",
                title = getString(R.string.site_opt_redirect),
                checked = effective.pageRedirection,
                onToggle = { v ->
                    updateOverride { existing ->
                        (existing ?: SiteConfig(enabled = true)).copy(enabled = true, pageRedirection = v)
                    }
                },
                enabled = masterEnabled
            ),
            SettingRow.SwitchRow(
                id = "site_open_app",
                title = getString(R.string.site_opt_open_app),
                checked = effective.openApp,
                onToggle = { v ->
                    updateOverride { existing ->
                        (existing ?: SiteConfig(enabled = true)).copy(enabled = true, openApp = v)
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
            SettingRow.SwitchRow(
                id = "site_location",
                title = getString(R.string.site_opt_location),
                checked = effective.location,
                onToggle = { v ->
                    updateOverride { existing ->
                        (existing ?: SiteConfig(enabled = true)).copy(enabled = true, location = v)
                    }
                },
                enabled = masterEnabled
            ),
            SettingRow.SwitchRow(
                id = "site_camera",
                title = getString(R.string.site_opt_camera),
                checked = effective.camera,
                onToggle = { v ->
                    updateOverride { existing ->
                        (existing ?: SiteConfig(enabled = true)).copy(enabled = true, camera = v)
                    }
                },
                enabled = masterEnabled
            ),
            SettingRow.SwitchRow(
                id = "site_microphone",
                title = getString(R.string.site_opt_microphone),
                checked = effective.microphone,
                onToggle = { v ->
                    updateOverride { existing ->
                        (existing ?: SiteConfig(enabled = true)).copy(enabled = true, microphone = v)
                    }
                },
                enabled = masterEnabled
            ),
            SettingRow.SwitchRow(
                id = "site_clipboard",
                title = getString(R.string.site_opt_clipboard),
                checked = effective.clipboard,
                onToggle = { v ->
                    updateOverride { existing ->
                        (existing ?: SiteConfig(enabled = true)).copy(enabled = true, clipboard = v)
                    }
                },
                enabled = masterEnabled
            )
        )
    }

    private fun showUserAgentDialog() {
        val currentUa = siteConfigRepository.getOverrideSync(domain)?.userAgent.orEmpty()
        val (field, input) = MaterialDialogInputs.createField(
            context = this,
            hint = getString(R.string.site_opt_ua_hint),
            initialValue = currentUa
        )
        val wrapper = MaterialDialogInputs.createContainer(this, field)
        MaterialAlertDialogBuilder(this)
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
        private const val EXTRA_DOMAIN = "extra_domain"

        fun createIntent(context: Context, domain: String): Intent =
            Intent(context, SiteSettingsActivity::class.java).putExtra(EXTRA_DOMAIN, domain)
    }
}
