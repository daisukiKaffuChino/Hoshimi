package io.github.daisukikaffuchino.hoshimi.backup

import android.content.DialogInterface
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.data.db.dao.BookmarkDao
import io.github.daisukikaffuchino.hoshimi.data.db.dao.PasswordDao
import io.github.daisukikaffuchino.hoshimi.databinding.FragmentSettingsListBinding
import io.github.daisukikaffuchino.hoshimi.events.BrowserEventBus
import io.github.daisukikaffuchino.hoshimi.events.BrowserTransientEvent
import io.github.daisukikaffuchino.hoshimi.pass.DeviceAuthHelper
import io.github.daisukikaffuchino.hoshimi.pass.PasswordVaultRepository
import io.github.daisukikaffuchino.hoshimi.settings.SettingListAdapter
import io.github.daisukikaffuchino.hoshimi.settings.SettingRow
import io.github.daisukikaffuchino.hoshimi.settings.SettingsHostNavigator
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogInputs
import io.github.daisukikaffuchino.hoshimi.ui.SafeSystemLaunch.launchSafely
import io.github.daisukikaffuchino.hoshimi.ui.applySystemBarInsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

/**
 * Pure local SAF Backup, Restore & Standard Format Interop Fragment:
 * - Password-protected `.zip` backup & restore (`ZipBackupManager`)
 * - Netscape Bookmark `.html` export/import (`BookmarkHtmlConverter`)
 * - Standard Password `.csv` export (mandatory `BiometricPrompt` gate) & import (`PasswordCsvConverter`)
 */
@AndroidEntryPoint
class BackupRestoreFragment : Fragment() {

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

    private var _binding: FragmentSettingsListBinding? = null
    private val binding: FragmentSettingsListBinding get() = _binding!!
    private val adapter = SettingListAdapter()
    private var pendingExportPassword: CharArray? = null

    private val exportZipLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        val password = takePendingExportPassword()
        if (uri == null) {
            password?.fill('\u0000')
            return@registerForActivityResult
        }
        if (password == null) {
            showSetBackupPasswordDialog(targetUri = uri)
            return@registerForActivityResult
        }
        performZipExport(uri, password)
    }

    private val importZipLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            runCatching { zipBackupManager.validateArchiveForRestore(uri) }.fold(
                onSuccess = {
                    if (isAdded) {
                        showEnterBackupPasswordDialog(uri)
                    }
                },
                onFailure = { err ->
                    val msgRes = when (err) {
                        is UnsupportedZipEncryptionException -> R.string.backup_zip_unsupported_encryption
                        is InvalidZipArchiveException -> R.string.backup_zip_invalid_archive
                        else -> R.string.backup_operation_failed
                    }
                    context?.let { Toast.makeText(it, msgRes, Toast.LENGTH_SHORT).show() }
                }
            )
        }
    }

    private val exportBookmarksHtmlLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/html")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        val resolver = context?.applicationContext?.contentResolver ?: return@registerForActivityResult
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val folders = bookmarkDao.getAllFolders()
                    val items = bookmarkDao.getAllItems()
                    val html = BookmarkHtmlConverter.exportToHtml(folders, items)
                    val out = requireNotNull(resolver.openOutputStream(uri, "w")) { "Cannot open stream" }
                    out.use { it.write(html.toByteArray(Charsets.UTF_8)) }
                    items.size
                }
            }
            context?.let { ctx ->
                val msg = result.fold(
                    onSuccess = { ctx.getString(R.string.backup_bookmarks_export_ok, it) },
                    onFailure = { ctx.getString(R.string.backup_operation_failed) }
                )
                Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val importBookmarksHtmlLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        val resolver = context?.applicationContext?.contentResolver ?: return@registerForActivityResult
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val input = requireNotNull(resolver.openInputStream(uri)) { "Cannot open stream" }
                    val html = input.use { readUtf8Bounded(it, MAX_IMPORT_BYTES) }
                    val parsed = BookmarkHtmlConverter.parseFromHtml(html)
                    parsed.folders.forEach { bookmarkDao.upsertFolder(it) }
                    parsed.items.forEach { bookmarkDao.upsertItem(it) }
                    parsed.items.size
                }
            }
            context?.let { ctx ->
                val msg = result.fold(
                    onSuccess = { ctx.getString(R.string.backup_bookmarks_import_ok, it) },
                    onFailure = { ctx.getString(R.string.backup_operation_failed) }
                )
                Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val exportPasswordsCsvLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        val resolver = context?.applicationContext?.contentResolver ?: return@registerForActivityResult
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
                    val out = requireNotNull(resolver.openOutputStream(uri, "w")) { "Cannot open stream" }
                    out.use { it.write(csv.toByteArray(Charsets.UTF_8)) }
                    plainRecords.size
                }
            }
            context?.let { ctx ->
                val msg = result.fold(
                    onSuccess = { ctx.getString(R.string.backup_passwords_export_ok, it) },
                    onFailure = { ctx.getString(R.string.backup_operation_failed) }
                )
                Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val importPasswordsCsvLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        val resolver = context?.applicationContext?.contentResolver ?: return@registerForActivityResult
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val input = requireNotNull(resolver.openInputStream(uri)) { "Cannot open stream" }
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
            context?.let { ctx ->
                val msg = result.fold(
                    onSuccess = { ctx.getString(R.string.backup_passwords_import_ok, it) },
                    onFailure = { ctx.getString(R.string.backup_operation_failed) }
                )
                Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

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
        binding.settingsListTitle.text = getString(R.string.backup_title)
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
        renderRows()
    }

    override fun onDestroyView() {
        _binding?.settingsListRecyclerView?.adapter = null
        _binding = null
        super.onDestroyView()
    }

    override fun onDestroy() {
        clearPendingExportPassword()
        super.onDestroy()
    }

    private fun clearPendingExportPassword() {
        pendingExportPassword?.fill('\u0000')
        pendingExportPassword = null
    }

    private fun takePendingExportPassword(): CharArray? {
        val current = pendingExportPassword
        pendingExportPassword = null
        return current
    }

    private fun showSetBackupPasswordDialog(
        defaultFileName: String? = null,
        targetUri: Uri? = null
    ) {
        val ctx = context ?: return
        val (passField, passInput) = MaterialDialogInputs.createField(
            context = ctx,
            hint = getString(R.string.backup_zip_password_hint),
            isPassword = true
        )
        val (confirmField, confirmInput) = MaterialDialogInputs.createField(
            context = ctx,
            hint = getString(R.string.backup_zip_password_confirm_hint),
            isPassword = true,
            topMarginDp = 12
        )
        val dialog = MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.backup_zip_password_set_title)
            .setView(MaterialDialogInputs.createContainer(ctx, passField, confirmField))
            .setPositiveButton(
                if (targetUri != null) android.R.string.ok else R.string.backup_zip_password_next,
                null
            )
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val p1 = passInput.text?.toString().orEmpty()
                val p2 = confirmInput.text?.toString().orEmpty()
                passField.error = null
                confirmField.error = null
                if (p1.isEmpty()) {
                    passField.error = getString(R.string.backup_zip_password_empty)
                    return@setOnClickListener
                }
                if (p1 != p2) {
                    confirmField.error = getString(R.string.backup_zip_password_mismatch)
                    return@setOnClickListener
                }
                val passwordChars = p1.toCharArray()
                passInput.text?.clear()
                confirmInput.text?.clear()
                dialog.dismiss()
                if (targetUri != null) {
                    performZipExport(targetUri, passwordChars)
                } else {
                    val launchCtx = context
                    if (launchCtx == null) {
                        passwordChars.fill('\u0000')
                        return@setOnClickListener
                    }
                    clearPendingExportPassword()
                    pendingExportPassword = passwordChars
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                    val launched = exportZipLauncher.launchSafely(
                        launchCtx,
                        defaultFileName ?: "hoshimi_backup_$stamp.zip"
                    )
                    if (!launched) {
                        clearPendingExportPassword()
                    }
                }
            }
        }
        dialog.show()
    }

    private fun performZipExport(uri: Uri, password: CharArray) {
        lifecycleScope.launch {
            val ok = try {
                runCatching { zipBackupManager.exportToUri(uri, password) }.getOrDefault(false)
            } finally {
                password.fill('\u0000')
            }
            context?.let { ctx ->
                Toast.makeText(
                    ctx,
                    if (ok) R.string.backup_zip_export_ok else R.string.backup_operation_failed,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun showEnterBackupPasswordDialog(uri: Uri) {
        val ctx = context ?: return
        val (passField, passInput) = MaterialDialogInputs.createField(
            context = ctx,
            hint = getString(R.string.backup_zip_password_hint),
            isPassword = true
        )
        val dialog = MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.backup_zip_password_enter_title)
            .setView(MaterialDialogInputs.createContainer(ctx, passField))
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.setOnShowListener {
            val okBtn = dialog.getButton(DialogInterface.BUTTON_POSITIVE)
            okBtn.setOnClickListener {
                val entered = passInput.text?.toString().orEmpty()
                if (entered.isEmpty()) {
                    passField.error = getString(R.string.backup_zip_password_empty)
                    return@setOnClickListener
                }
                passField.error = null
                okBtn.isEnabled = false
                val passwordChars = entered.toCharArray()
                lifecycleScope.launch {
                    val result = try {
                        runCatching { zipBackupManager.restoreFromUri(uri, passwordChars) }
                    } finally {
                        passwordChars.fill('\u0000')
                    }
                    if (!isAdded) return@launch
                    val toastCtx = context ?: return@launch
                    result.fold(
                        onSuccess = { restored ->
                            passInput.text?.clear()
                            dialog.dismiss()
                            onZipRestoreSucceeded(restored)
                        },
                        onFailure = { err ->
                            okBtn.isEnabled = true
                            when (err) {
                                is ZipWrongPasswordException -> {
                                    passField.error = toastCtx.getString(R.string.backup_zip_password_wrong)
                                    passInput.selectAll()
                                }
                                is UnsupportedZipEncryptionException -> {
                                    dialog.dismiss()
                                    Toast.makeText(
                                        toastCtx,
                                        R.string.backup_zip_unsupported_encryption,
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                                is InvalidZipArchiveException -> {
                                    dialog.dismiss()
                                    Toast.makeText(
                                        toastCtx,
                                        R.string.backup_zip_invalid_archive,
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                                else -> {
                                    dialog.dismiss()
                                    Toast.makeText(
                                        toastCtx,
                                        R.string.backup_operation_failed,
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        }
                    )
                }
            }
        }
        dialog.show()
    }

    private suspend fun onZipRestoreSucceeded(result: RestoreResult) {
        eventBus.emit(BrowserTransientEvent.GlobalSettingsUpdated)
        eventBus.emit(BrowserTransientEvent.AdBlockRulesUpdated)
        context?.let { ctx ->
            Toast.makeText(
                ctx,
                ctx.getString(
                    R.string.backup_zip_import_summary,
                    result.bookmarksRestored,
                    result.siteConfsRestored,
                    result.scriptsRestored,
                    result.customAdRulesRestored
                ),
                Toast.LENGTH_LONG
            ).show()
        }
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
                    onClick = { showSetBackupPasswordDialog() }
                ),
                SettingRow.ActionRow(
                    id = "b_zip_import",
                    title = getString(R.string.backup_zip_import),
                    summary = getString(R.string.backup_zip_import_desc),
                    onClick = {
                        context?.let {
                            importZipLauncher.launchSafely(it, arrayOf("application/zip", "application/octet-stream"))
                        }
                    }
                ),

                SettingRow.Header("b_h_bm", getString(R.string.backup_group_bookmarks)),
                SettingRow.ActionRow(
                    id = "b_bm_export",
                    title = getString(R.string.backup_bookmarks_export),
                    summary = getString(R.string.backup_bookmarks_export_desc),
                    onClick = {
                        context?.let {
                            exportBookmarksHtmlLauncher.launchSafely(it, "hoshimi_bookmarks_$stamp.html")
                        }
                    }
                ),
                SettingRow.ActionRow(
                    id = "b_bm_import",
                    title = getString(R.string.backup_bookmarks_import),
                    summary = getString(R.string.backup_bookmarks_import_desc),
                    onClick = {
                        context?.let {
                            importBookmarksHtmlLauncher.launchSafely(it, arrayOf("text/html", "text/*"))
                        }
                    }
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
                    onClick = {
                        context?.let {
                            importPasswordsCsvLauncher.launchSafely(
                                it,
                                arrayOf("text/csv", "text/comma-separated-values", "text/*")
                            )
                        }
                    }
                )
            )
        )
    }

    private fun readUtf8Bounded(input: InputStream, maxBytes: Int): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) {
                throw IOException("Input exceeds max size ($maxBytes bytes)")
            }
            out.write(buf, 0, n)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun authenticateThenExportPasswordsCsv(defaultFileName: String) {
        val hostActivity = activity ?: return
        DeviceAuthHelper.authenticate(
            activity = hostActivity,
            title = getString(R.string.backup_passwords_biometric_title),
            subtitle = getString(R.string.backup_passwords_biometric_subtitle),
            onSuccess = {
                context?.let { exportPasswordsCsvLauncher.launchSafely(it, defaultFileName) }
            }
        )
    }

    companion object {
        private const val MAX_IMPORT_BYTES = 16 * 1024 * 1024

        fun newInstance(): BackupRestoreFragment = BackupRestoreFragment()
    }
}
