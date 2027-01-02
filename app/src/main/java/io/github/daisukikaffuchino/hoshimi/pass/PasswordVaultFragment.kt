package io.github.daisukikaffuchino.hoshimi.pass

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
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
import io.github.daisukikaffuchino.hoshimi.data.db.entity.PasswordEntryEntity
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import io.github.daisukikaffuchino.hoshimi.databinding.FragmentSettingsListBinding
import io.github.daisukikaffuchino.hoshimi.settings.SettingListAdapter
import io.github.daisukikaffuchino.hoshimi.settings.SettingRow
import io.github.daisukikaffuchino.hoshimi.settings.SettingsHostNavigator
import io.github.daisukikaffuchino.hoshimi.site.SiteSettingsResolver
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogInputs
import io.github.daisukikaffuchino.hoshimi.ui.applySystemBarInsets
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject
import androidx.core.view.isVisible

/**
 * Local password vault UI hosted inside [io.github.daisukikaffuchino.hoshimi.settings.SettingsActivity].
 * Host automatically applies `FLAG_SECURE` while this Fragment is active, and
 * [DeviceAuthHelper] gates decryption/copying of any stored password.
 */
@AndroidEntryPoint
class PasswordVaultFragment : Fragment() {

    @Inject
    lateinit var vault: PasswordVaultRepository

    @Inject
    lateinit var preferences: BrowserPreferences

    private var _binding: FragmentSettingsListBinding? = null
    private val binding: FragmentSettingsListBinding get() = _binding!!
    private val adapter = SettingListAdapter()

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
        binding.settingsListTitle.text = getString(R.string.pass_vault_title)
        binding.settingsListBackButton.setOnClickListener {
            (activity as? SettingsHostNavigator)?.navigateBackFromFragment()
                ?: activity?.onBackPressedDispatcher?.onBackPressed()
        }
        binding.settingsListAddButton.isVisible = true
        binding.settingsListAddButton.contentDescription = getString(R.string.pass_add_new)
        binding.settingsListAddButton.tooltipText = getString(R.string.pass_add_new)
        binding.settingsListAddButton.setOnClickListener { showAddPasswordDialog() }

        binding.settingsListRecyclerView.layoutManager = LinearLayoutManager(requireContext())
        binding.settingsListRecyclerView.adapter = adapter
        binding.settingsListRoot.applySystemBarInsets(
            headerView = binding.settingsListHeader,
            contentView = binding.settingsListRecyclerView,
            includeIme = true
        )
        observeVault()
    }

    override fun onDestroyView() {
        _binding?.settingsListRecyclerView?.adapter = null
        _binding = null
        super.onDestroyView()
    }

    private fun observeVault() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    vault.observeAll(),
                    preferences.settingsFlow
                ) { entries, snapshot ->
                    entries to snapshot
                }.collect { (entries, snapshot) ->
                    val rows = ArrayList<SettingRow>()
                    rows += SettingRow.SwitchRow(
                        id = "p_prompt_save",
                        title = getString(R.string.pass_prompt_save_toggle),
                        summary = getString(R.string.pass_prompt_save_toggle_desc),
                        checked = snapshot.promptSavePassword,
                        onToggle = { checked ->
                            lifecycleScope.launch { preferences.setPromptSavePassword(checked) }
                        }
                    )
                    rows += SettingRow.Header(
                        "p_h_list",
                        getString(R.string.pass_group_saved, entries.size)
                    )
                    entries.forEach { entry ->
                        rows += SettingRow.ActionRow(
                            id = "p_${entry.id}",
                            title = entry.url,
                            summary = entry.username,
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
                                    val ctx = context ?: return@ActionRow
                                    MaterialAlertDialogBuilder(ctx)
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
                    rows += SettingRow.ActionRow(
                        id = "p_add_never",
                        title = getString(R.string.pass_never_save_add),
                        iconRes = R.drawable.ic_sym_add,
                        onClick = { showAddNeverSaveDomainDialog() }
                    )
                    adapter.submitList(rows)
                }
            }
        }
    }

    private fun authenticateAndOpenEntry(entry: PasswordEntryEntity) {
        val hostActivity = activity ?: return
        DeviceAuthHelper.authenticate(
            activity = hostActivity,
            title = getString(R.string.pass_biometric_title),
            subtitle = entry.url,
            onSuccess = { showUnlockedEntryDialog(entry) }
        )
    }

    private fun showUnlockedEntryDialog(entry: PasswordEntryEntity) {
        if (!isAdded) return
        val ctx = context ?: return
        val plain = runCatching { vault.decryptPassword(entry) }.getOrElse {
            Toast.makeText(ctx, R.string.pass_decrypt_failed, Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(entry.url)
            .setMessage("账号：${entry.username}\n密码：$plain")
            .setPositiveButton(R.string.pass_copy_password) { _, _ ->
                val copyCtx = context ?: return@setPositiveButton
                val cm = copyCtx.getSystemService(ClipboardManager::class.java)
                val clip = ClipData.newPlainText("Hoshimi Password", plain)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    clip.description.extras = PersistableBundle().apply {
                        putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                    }
                }
                cm?.setPrimaryClip(clip)
                Toast.makeText(copyCtx, R.string.pass_copied_toast, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.download_action_delete) { _, _ ->
                val confirmCtx = context ?: return@setNegativeButton
                MaterialAlertDialogBuilder(confirmCtx)
                    .setTitle(R.string.download_action_delete)
                    .setMessage(confirmCtx.getString(R.string.pass_delete_confirm_msg, entry.url, entry.username))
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
        val ctx = context ?: return
        val (field, input) = MaterialDialogInputs.createField(
            context = ctx,
            hint = "example.com"
        )
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.pass_never_save_add)
            .setView(MaterialDialogInputs.createContainer(ctx, field))
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val raw = input.text?.toString()?.trim().orEmpty()
                val domain = SiteSettingsResolver.extractDomain(raw) ?: raw.lowercase()
                if (domain.isNotEmpty()) {
                    lifecycleScope.launch {
                        preferences.addNeverSavePasswordDomain(domain)
                        context?.let { toastCtx ->
                            Toast.makeText(
                                toastCtx,
                                toastCtx.getString(R.string.pass_never_save_added_toast, domain),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showAddPasswordDialog(prefillHost: String = "") {
        val ctx = context ?: return
        val (hostField, hostInput) = MaterialDialogInputs.createField(
            context = ctx,
            hint = "域名，例如 example.com",
            initialValue = prefillHost
        )
        val (userField, userInput) = MaterialDialogInputs.createField(
            context = ctx,
            hint = "用户名 / 邮箱",
            topMarginDp = 12
        )
        val (passField, passInput) = MaterialDialogInputs.createField(
            context = ctx,
            hint = "密码",
            isPassword = true,
            topMarginDp = 12
        )
        val box = MaterialDialogInputs.createContainer(ctx, hostField, userField, passField)
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.pass_add_new)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val h = hostInput.text?.toString()?.trim().orEmpty()
                val u = userInput.text?.toString()?.trim().orEmpty()
                val p = passInput.text?.toString().orEmpty()
                if (h.isNotEmpty() && u.isNotEmpty() && p.isNotEmpty()) {
                    lifecycleScope.launch {
                        vault.saveCredential(h, u, p)
                        context?.let { Toast.makeText(it, R.string.pass_saved_toast, Toast.LENGTH_SHORT).show() }
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    companion object {
        fun newInstance(): PasswordVaultFragment = PasswordVaultFragment()
    }
}
