package io.github.daisukikaffuchino.hoshimi.pass

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.view.WindowManager
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.data.db.entity.PasswordEntryEntity
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import io.github.daisukikaffuchino.hoshimi.databinding.ActivitySettingsBinding
import io.github.daisukikaffuchino.hoshimi.settings.SettingListAdapter
import io.github.daisukikaffuchino.hoshimi.settings.SettingRow
import io.github.daisukikaffuchino.hoshimi.site.SiteSettingsResolver
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogInputs
import io.github.daisukikaffuchino.hoshimi.ui.applySystemBarInsets
import io.github.daisukikaffuchino.hoshimi.ui.enableEdgeToEdgeAndSyncBars
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Local password vault UI (`FragmentActivity` + `SettingListAdapter`).
 * Enforces [BiometricPrompt] authentication before decrypting/copying any stored password.
 */
@AndroidEntryPoint
class PasswordVaultActivity : FragmentActivity() {

    @Inject
    lateinit var vault: PasswordVaultRepository

    @Inject
    lateinit var preferences: BrowserPreferences

    private lateinit var binding: ActivitySettingsBinding
    private val adapter = SettingListAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        enableEdgeToEdgeAndSyncBars()

        binding.settingsTitle.text = getString(R.string.pass_vault_title)
        binding.settingsBackButton.setOnClickListener { finish() }
        binding.settingsRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.settingsRecyclerView.adapter = adapter

        binding.settingsRoot.applySystemBarInsets(
            headerView = binding.settingsHeader,
            contentView = binding.settingsRecyclerView,
            includeIme = true
        )
        observeVault()
    }

    private fun observeVault() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    vault.observeAll(),
                    preferences.settingsFlow
                ) { entries, snapshot ->
                    entries to snapshot
                }.collect { (entries, snapshot) ->
                    val rows = ArrayList<SettingRow>()
                    rows += SettingRow.Header("p_h_add", getString(R.string.pass_group_actions))
                    rows += SettingRow.SwitchRow(
                        id = "p_prompt_save",
                        title = getString(R.string.pass_prompt_save_toggle),
                        summary = getString(R.string.pass_prompt_save_toggle_desc),
                        checked = snapshot.promptSavePassword,
                        onToggle = { checked ->
                            lifecycleScope.launch { preferences.setPromptSavePassword(checked) }
                        }
                    )
                    rows += SettingRow.ActionRow(
                        id = "p_add",
                        title = getString(R.string.pass_add_new),
                        summary = getString(R.string.pass_add_new_desc),
                        onClick = { showAddPasswordDialog() }
                    )
                    rows += SettingRow.ActionRow(
                        id = "p_add_never",
                        title = getString(R.string.pass_never_save_add),
                        onClick = { showAddNeverSaveDomainDialog() }
                    )
                    rows += SettingRow.Header(
                        "p_h_list",
                        getString(R.string.pass_group_saved, entries.size)
                    )
                    entries.forEach { entry ->
                        rows += SettingRow.ActionRow(
                            id = "p_${entry.id}",
                            title = "${entry.url} · ${entry.username}",
                            summary = getString(R.string.pass_tap_to_unlock),
                            onClick = { authenticateAndOpenEntry(entry) }
                        )
                    }
                    val excludedDomains = snapshot.neverSavePasswordDomains.sorted()
                    rows += SettingRow.Header(
                        "p_h_never",
                        getString(R.string.pass_never_save_group, excludedDomains.size)
                    )
                    if (excludedDomains.isEmpty()) {
                        rows += SettingRow.ActionRow(
                            id = "p_never_empty",
                            title = getString(R.string.pass_never_save_empty),
                            onClick = {},
                            clickable = false
                        )
                    } else {
                        excludedDomains.forEach { domain ->
                            rows += SettingRow.ActionRow(
                                id = "p_never_$domain",
                                title = domain,
                                onClick = {
                                    MaterialAlertDialogBuilder(this@PasswordVaultActivity)
                                        .setTitle(domain)
                                        .setMessage(getString(R.string.pass_never_save_remove_confirm, domain))
                                        .setPositiveButton(android.R.string.ok) { _, _ ->
                                            lifecycleScope.launch {
                                                preferences.removeNeverSavePasswordDomain(domain)
                                            }
                                        }
                                        .setNegativeButton(android.R.string.cancel, null)
                                        .show()
                                }
                            )
                        }
                    }
                    adapter.submitList(rows)
                }
            }
        }
    }

    private fun authenticateAndOpenEntry(entry: PasswordEntryEntity) {
        DeviceAuthHelper.authenticate(
            activity = this,
            title = getString(R.string.pass_biometric_title),
            subtitle = entry.url,
            onSuccess = { showUnlockedEntryDialog(entry) }
        )
    }

    private fun showUnlockedEntryDialog(entry: PasswordEntryEntity) {
        if (isFinishing || isDestroyed) return
        val plain = runCatching { vault.decryptPassword(entry) }.getOrElse {
            Toast.makeText(this, R.string.pass_decrypt_failed, Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(entry.url)
            .setMessage("账号：${entry.username}\n密码：$plain")
            .setPositiveButton(R.string.pass_copy_password) { _, _ ->
                val cm = getSystemService(ClipboardManager::class.java)
                val clip = ClipData.newPlainText("Hoshimi Password", plain)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    clip.description.extras = PersistableBundle().apply {
                        putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                    }
                }
                cm?.setPrimaryClip(clip)
                Toast.makeText(this, R.string.pass_copied_toast, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.download_action_delete) { _, _ ->
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.download_action_delete)
                    .setMessage(getString(R.string.pass_delete_confirm_msg, entry.url, entry.username))
                    .setPositiveButton(R.string.download_action_delete) { _, _ ->
                        lifecycleScope.launch { vault.delete(entry.id) }
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
            .setNeutralButton(android.R.string.cancel, null)
            .show()
    }

    private fun showAddNeverSaveDomainDialog() {
        val (field, input) = MaterialDialogInputs.createField(
            context = this,
            hint = "example.com"
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pass_never_save_add)
            .setView(MaterialDialogInputs.createContainer(this, field))
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val raw = input.text?.toString()?.trim().orEmpty()
                val domain = SiteSettingsResolver.extractDomain(raw) ?: raw.lowercase()
                if (domain.isNotEmpty()) {
                    lifecycleScope.launch {
                        preferences.addNeverSavePasswordDomain(domain)
                        Toast.makeText(
                            this@PasswordVaultActivity,
                            getString(R.string.pass_never_save_added_toast, domain),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showAddPasswordDialog(prefillHost: String = "") {
        val (hostField, hostInput) = MaterialDialogInputs.createField(
            context = this,
            hint = "域名，例如 example.com",
            initialValue = prefillHost
        )
        val (userField, userInput) = MaterialDialogInputs.createField(
            context = this,
            hint = "用户名 / 邮箱",
            topMarginDp = 12
        )
        val (passField, passInput) = MaterialDialogInputs.createField(
            context = this,
            hint = "密码",
            isPassword = true,
            topMarginDp = 12
        )
        val box = MaterialDialogInputs.createContainer(this, hostField, userField, passField)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pass_add_new)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val h = hostInput.text?.toString()?.trim().orEmpty()
                val u = userInput.text?.toString()?.trim().orEmpty()
                val p = passInput.text?.toString().orEmpty()
                if (h.isNotEmpty() && u.isNotEmpty() && p.isNotEmpty()) {
                    lifecycleScope.launch {
                        vault.saveCredential(h, u, p)
                        Toast.makeText(this@PasswordVaultActivity, R.string.pass_saved_toast, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    companion object {
        fun createIntent(context: Context): Intent = Intent(context, PasswordVaultActivity::class.java)
    }
}
