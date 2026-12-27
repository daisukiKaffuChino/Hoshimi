package io.github.daisukikaffuchino.hoshimi.backup

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.data.db.dao.BookmarkDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.PasswordDao
import io.github.daisukikaffuchino.hoshimi.databinding.ActivitySettingsBinding
import io.github.daisukikaffuchino.hoshimi.events.BrowserEventBus
import io.github.daisukikaffuchino.hoshimi.events.BrowserTransientEvent
import io.github.daisukikaffuchino.hoshimi.pass.PasswordVaultRepository
import io.github.daisukikaffuchino.hoshimi.settings.SettingListAdapter
import io.github.daisukikaffuchino.hoshimi.settings.SettingRow
import io.github.daisukikaffuchino.hoshimi.ui.SafeSystemLaunch.launchSafely
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

/**
 * Pure local SAF Backup, Restore & Standard Format Interop Activity:
 * - Full `.zip` backup & restore (`ZipBackupManager`)
 * - Netscape Bookmark `.html` export/import (`BookmarkHtmlConverter`)
 * - Standard Password `.csv` export (mandatory `BiometricPrompt` gate) & import (`PasswordCsvConverter`)
 */
@AndroidEntryPoint
class BackupRestoreActivity : FragmentActivity() {

    @Inject
    lateinit var zipBackupManager: ZipBackupManager

    @Inject
    lateinit var bookmarkDao: BookmarkDao

    @Inject
    lateinit var passwordDao: PasswordDao

    @Inject
    lateinit var passwordVaultRepository: PasswordVaultRepository

    @Inject
    lateinit var eventBus: BrowserEventBus

    private lateinit var binding: ActivitySettingsBinding
    private val adapter = SettingListAdapter()

    private val exportZipLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val ok = runCatching { zipBackupManager.exportToUri(uri) }.getOrDefault(false)
            Toast.makeText(
                this@BackupRestoreActivity,
                if (ok) R.string.backup_zip_export_ok else R.string.backup_operation_failed,
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private val importZipLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val result = runCatching { zipBackupManager.restoreFromUri(uri) }.getOrNull()
            if (result != null) {
                eventBus.emit(BrowserTransientEvent.GlobalSettingsUpdated)
                eventBus.emit(BrowserTransientEvent.AdBlockRulesUpdated)
                Toast.makeText(
                    this@BackupRestoreActivity,
                    getString(
                        R.string.backup_zip_import_summary,
                        result.bookmarksRestored,
                        result.siteConfsRestored,
                        result.scriptsRestored,
                        result.customAdRulesRestored
                    ),
                    Toast.LENGTH_LONG
                ).show()
            } else {
                Toast.makeText(this@BackupRestoreActivity, R.string.backup_operation_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val exportBookmarksHtmlLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/html")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val folders = bookmarkDao.getAllFolders()
                    val items = bookmarkDao.getAllItems()
                    val html = BookmarkHtmlConverter.exportToHtml(folders, items)
                    val out = requireNotNull(contentResolver.openOutputStream(uri, "w")) { "Cannot open stream" }
                    out.use { it.write(html.toByteArray(Charsets.UTF_8)) }
                    items.size
                }
            }
            val msg = result.fold(
                onSuccess = { getString(R.string.backup_bookmarks_export_ok, it) },
                onFailure = { getString(R.string.backup_operation_failed) }
            )
            Toast.makeText(this@BackupRestoreActivity, msg, Toast.LENGTH_SHORT).show()
        }
    }

    private val importBookmarksHtmlLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val input = requireNotNull(contentResolver.openInputStream(uri)) { "Cannot open stream" }
                    val html = input.use { readUtf8Bounded(it, MAX_IMPORT_BYTES) }
                    val parsed = BookmarkHtmlConverter.parseFromHtml(html)
                    parsed.folders.forEach { bookmarkDao.upsertFolder(it) }
                    parsed.items.forEach { bookmarkDao.upsertItem(it) }
                    parsed.items.size
                }
            }
            val msg = result.fold(
                onSuccess = { getString(R.string.backup_bookmarks_import_ok, it) },
                onFailure = { getString(R.string.backup_operation_failed) }
            )
            Toast.makeText(this@BackupRestoreActivity, msg, Toast.LENGTH_SHORT).show()
        }
    }

    private val exportPasswordsCsvLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val entries = passwordDao.getAll()
                    val plainRecords = entries.mapNotNull { entry ->
                        val plain = runCatching { passwordVaultRepository.decryptPassword(entry) }.getOrNull()
                            ?: return@mapNotNull null
                        PlainPasswordRecord(
                            name = entry.name ?: entry.url,
                            url = entry.url,
                            username = entry.username,
                            password = plain,
                            note = entry.note.orEmpty()
                        )
                    }
                    val csv = PasswordCsvConverter.exportToCsv(plainRecords)
                    val out = requireNotNull(contentResolver.openOutputStream(uri, "w")) { "Cannot open stream" }
                    out.use { it.write(csv.toByteArray(Charsets.UTF_8)) }
                    plainRecords.size
                }
            }
            val msg = result.fold(
                onSuccess = { getString(R.string.backup_passwords_export_ok, it) },
                onFailure = { getString(R.string.backup_operation_failed) }
            )
            Toast.makeText(this@BackupRestoreActivity, msg, Toast.LENGTH_SHORT).show()
        }
    }

    private val importPasswordsCsvLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val input = requireNotNull(contentResolver.openInputStream(uri)) { "Cannot open stream" }
                    val csv = input.use { readUtf8Bounded(it, MAX_IMPORT_BYTES) }
                    val records = PasswordCsvConverter.parseFromCsv(csv)
                    for (r in records) {
                        passwordVaultRepository.saveCredential(
                            urlOrDomain = r.url,
                            username = r.username,
                            plaintextPassword = r.password,
                            name = r.name,
                            note = r.note
                        )
                    }
                    records.size
                }
            }
            val msg = result.fold(
                onSuccess = { getString(R.string.backup_passwords_import_ok, it) },
                onFailure = { getString(R.string.backup_operation_failed) }
            )
            Toast.makeText(this@BackupRestoreActivity, msg, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.settingsTitle.text = getString(R.string.backup_title)
        binding.settingsBackButton.setOnClickListener { finish() }
        binding.settingsRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.settingsRecyclerView.adapter = adapter

        setupInsets()
        syncSystemBars()
        renderRows()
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
            binding.settingsRecyclerView.setPadding(bars.left, 0, bars.right, baseBottom + bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(binding.settingsRoot)
    }

    private fun renderRows() {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        adapter.submitList(
            listOf(
                SettingRow.Header("b_h_zip", getString(R.string.backup_group_zip)),
                SettingRow.ActionRow(
                    id = "b_zip_export",
                    title = getString(R.string.backup_zip_export),
                    summary = getString(R.string.backup_zip_export_desc),
                    onClick = { exportZipLauncher.launchSafely(this, "hoshimi_backup_$stamp.zip") }
                ),
                SettingRow.ActionRow(
                    id = "b_zip_import",
                    title = getString(R.string.backup_zip_import),
                    summary = getString(R.string.backup_zip_import_desc),
                    onClick = { importZipLauncher.launchSafely(this, arrayOf("application/zip", "application/octet-stream")) }
                ),

                SettingRow.Header("b_h_bm", getString(R.string.backup_group_bookmarks)),
                SettingRow.ActionRow(
                    id = "b_bm_export",
                    title = getString(R.string.backup_bookmarks_export),
                    summary = getString(R.string.backup_bookmarks_export_desc),
                    onClick = { exportBookmarksHtmlLauncher.launchSafely(this, "hoshimi_bookmarks_$stamp.html") }
                ),
                SettingRow.ActionRow(
                    id = "b_bm_import",
                    title = getString(R.string.backup_bookmarks_import),
                    summary = getString(R.string.backup_bookmarks_import_desc),
                    onClick = { importBookmarksHtmlLauncher.launchSafely(this, arrayOf("text/html", "text/*")) }
                ),

                SettingRow.Header("b_h_pass", getString(R.string.backup_group_passwords)),
                SettingRow.ActionRow(
                    id = "b_pass_export",
                    title = getString(R.string.backup_passwords_export),
                    summary = getString(R.string.backup_passwords_export_desc),
                    onClick = { authenticateThenExportPasswordsCsv("hoshimi_passwords_$stamp.csv") }
                ),
                SettingRow.ActionRow(
                    id = "b_pass_import",
                    title = getString(R.string.backup_passwords_import),
                    summary = getString(R.string.backup_passwords_import_desc),
                    onClick = { importPasswordsCsvLauncher.launchSafely(this, arrayOf("text/csv", "text/comma-separated-values", "text/*")) }
                )
            )
        )
    }

    private fun readUtf8Bounded(input: java.io.InputStream, maxBytes: Int): String {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) {
                throw java.io.IOException("Input exceeds max size ($maxBytes bytes)")
            }
            out.write(buf, 0, n)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun authenticateThenExportPasswordsCsv(defaultFileName: String) {
        io.github.daisukikaffuchino.hoshimi.pass.DeviceAuthHelper.authenticate(
            activity = this,
            title = getString(R.string.backup_passwords_biometric_title),
            subtitle = getString(R.string.backup_passwords_biometric_subtitle),
            onSuccess = { exportPasswordsCsvLauncher.launchSafely(this, defaultFileName) }
        )
    }

    companion object {
        private const val MAX_IMPORT_BYTES = 16 * 1024 * 1024
        fun createIntent(context: Context): Intent = Intent(context, BackupRestoreActivity::class.java)
    }
}
