package io.github.daisukikaffuchino.hoshimi.pass

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.text.InputType
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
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
import io.github.daisukikaffuchino.hoshimi.data.db.entity.PasswordEntryEntity
import io.github.daisukikaffuchino.hoshimi.databinding.ActivitySettingsBinding
import io.github.daisukikaffuchino.hoshimi.settings.SettingListAdapter
import io.github.daisukikaffuchino.hoshimi.settings.SettingRow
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

    private lateinit var binding: ActivitySettingsBinding
    private val adapter = SettingListAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.settingsTitle.text = getString(R.string.pass_vault_title)
        binding.settingsBackButton.setOnClickListener { finish() }
        binding.settingsRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.settingsRecyclerView.adapter = adapter

        setupInsets()
        syncSystemBars()
        observeVault()
    }

    private fun syncSystemBars() {
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !isDark
        controller.isAppearanceLightNavigationBars = !isDark
    }

    private fun setupInsets() {
        val baseTop = binding.settingsHeader.paddingTop
        val baseBottom = binding.settingsRecyclerView.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.settingsRoot) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            binding.settingsHeader.setPadding(
                binding.settingsHeader.paddingLeft,
                baseTop + bars.top,
                binding.settingsHeader.paddingRight,
                binding.settingsHeader.paddingBottom
            )
            binding.settingsRecyclerView.setPadding(
                bars.left,
                0,
                bars.right,
                baseBottom + bars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(binding.settingsRoot)
    }

    private fun observeVault() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vault.observeAll().collect { entries ->
                    val rows = ArrayList<SettingRow>()
                    rows += SettingRow.Header("p_h_add", getString(R.string.pass_group_actions))
                    rows += SettingRow.ActionRow(
                        id = "p_add",
                        title = getString(R.string.pass_add_new),
                        summary = getString(R.string.pass_add_new_desc),
                        onClick = { showAddPasswordDialog() }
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
                lifecycleScope.launch { vault.delete(entry.id) }
            }
            .setNeutralButton(android.R.string.cancel, null)
            .show()
    }

    private fun showAddPasswordDialog(prefillHost: String = "") {
        val hostInput = EditText(this).apply {
            setText(prefillHost)
            hint = "域名，例如 example.com"
            setSingleLine(true)
        }
        val userInput = EditText(this).apply {
            hint = "用户名 / 邮箱"
            setSingleLine(true)
        }
        val passInput = EditText(this).apply {
            hint = "密码"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
        }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(hostInput)
            addView(userInput)
            addView(passInput)
        }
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
