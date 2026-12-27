package io.github.daisukikaffuchino.hoshimi.userscript

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.core.content.ContextCompat
import androidx.core.text.HtmlCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.databinding.ActivityUserScriptEditorBinding
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Full-screen editor for creating a local UserScript with default Metadata template and built-in help.
 */
@AndroidEntryPoint
class UserScriptEditorActivity : FragmentActivity() {

    @Inject
    lateinit var userScriptManager: UserScriptManager

    private lateinit var binding: ActivityUserScriptEditorBinding
    private var defaultDomain: String? = null
    private var editingScriptId: String? = null
    private var initialContent: String = ""
    private var isReadOnly: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityUserScriptEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)

        defaultDomain = intent.getStringExtra(EXTRA_DEFAULT_DOMAIN)?.trim()?.takeIf { it.isNotEmpty() }
        editingScriptId = intent.getStringExtra(EXTRA_EDIT_SCRIPT_ID)?.trim()?.takeIf { it.isNotEmpty() }
        isReadOnly = editingScriptId != null && BuiltInUserScripts.isBuiltIn(editingScriptId!!)

        if (isReadOnly) {
            binding.editorTitle.setText(R.string.script_editor_view_title)
            binding.editorSubtitle.setText(R.string.script_editor_builtin_readonly)
            binding.editorSubtitle.visibility = View.VISIBLE
            binding.editorSaveButton.apply {
                isEnabled = false
                isClickable = false
                isFocusable = false
                alpha = 0.38f
                background = null
                imageTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(this@UserScriptEditorActivity, R.color.md_theme_onSurfaceVariant)
                )
            }
            binding.editorCodeInput.apply {
                setTextIsSelectable(true)
                keyListener = null
                isCursorVisible = false
                showSoftInputOnFocus = false
            }
        } else {
            binding.editorSubtitle.visibility = View.GONE
        }

        if (editingScriptId != null) {
            if (!isReadOnly) {
                binding.editorTitle.setText(R.string.script_editor_edit_title)
            }
            val targetId = editingScriptId!!
            lifecycleScope.launch {
                val loaded = userScriptManager.readScriptSourceById(targetId)
                if (loaded == null) {
                    Toast.makeText(this@UserScriptEditorActivity, R.string.userscripts_fetch_failed_toast, Toast.LENGTH_SHORT).show()
                    finish()
                    return@launch
                }
                initialContent = loaded.second
                if (savedInstanceState == null) {
                    binding.editorCodeInput.setText(initialContent)
                }
            }
        } else {
            initialContent = buildDefaultTemplate(defaultDomain)
            if (savedInstanceState == null) {
                binding.editorCodeInput.setText(initialContent)
                val cursorAnchor = initialContent.indexOf("'use strict';")
                if (cursorAnchor >= 0) {
                    val target = (cursorAnchor + "'use strict';\n    ".length).coerceAtMost(initialContent.length)
                    binding.editorCodeInput.setSelection(target)
                }
            }
        }

        binding.editorBackButton.setOnClickListener { handleExitAttempt() }
        binding.editorHelpButton.setOnClickListener { showHelpDialog() }
        binding.editorSaveButton.setOnClickListener { attemptSave() }

        setupInsets()
        syncSystemBars()
        setupBackDispatcher()
    }

    private fun syncSystemBars() {
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !isDark
        controller.isAppearanceLightNavigationBars = !isDark
    }

    private fun setupInsets() {
        val baseHeaderTop = binding.editorHeader.paddingTop
        val baseScrollBottom = binding.editorScrollView.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.editorRoot) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            binding.editorHeader.setPadding(
                binding.editorHeader.paddingLeft,
                baseHeaderTop + bars.top,
                binding.editorHeader.paddingRight,
                binding.editorHeader.paddingBottom
            )
            binding.editorScrollView.setPadding(
                bars.left,
                0,
                bars.right,
                baseScrollBottom + bars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(binding.editorRoot)
    }

    private fun setupBackDispatcher() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    handleExitAttempt()
                }
            }
        )
    }

    private fun handleExitAttempt() {
        if (isReadOnly) {
            finish()
            return
        }
        val current = binding.editorCodeInput.text?.toString().orEmpty()
        if (current == initialContent || current.isBlank()) {
            finish()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setMessage(R.string.script_editor_unsaved_message)
            .setPositiveButton(R.string.script_editor_save) { _, _ -> attemptSave() }
            .setNegativeButton(R.string.script_editor_discard) { _, _ -> finish() }
            .setNeutralButton(android.R.string.cancel, null)
            .show()
    }

    private fun attemptSave() {
        if (isReadOnly) return
        val source = binding.editorCodeInput.text?.toString().orEmpty()
        if (source.isBlank()) {
            Toast.makeText(this, R.string.script_editor_empty_toast, Toast.LENGTH_SHORT).show()
            return
        }
        val parsed = UserScriptHeaderParser.parse(source)
        if (parsed == null) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.script_editor_no_meta_title)
                .setMessage(R.string.script_editor_no_meta_message)
                .setPositiveButton(R.string.script_editor_no_meta_add) { _, _ ->
                    val merged = buildMetadataBlock(defaultDomain) + "\n\n" + source
                    binding.editorCodeInput.setText(merged)
                    binding.editorCodeInput.setSelection(merged.length)
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
            return
        }
        lifecycleScope.launch {
            val saved = userScriptManager.saveEditedScript(parsed, editingScriptId)
            Toast.makeText(
                this@UserScriptEditorActivity,
                getString(
                    if (editingScriptId != null) R.string.script_editor_saved_toast
                    else R.string.userscripts_installed_toast,
                    saved.name
                ),
                Toast.LENGTH_SHORT
            ).show()
            finish()
        }
    }

    private fun showHelpDialog() {
        val padH = (24 * resources.displayMetrics.density).toInt()
        val padV = (12 * resources.displayMetrics.density).toInt()
        val content = HtmlCompat.fromHtml(
            getString(R.string.script_editor_help_html),
            HtmlCompat.FROM_HTML_MODE_LEGACY
        )
        val scroll = ScrollView(this).apply {
            addView(
                TextView(this@UserScriptEditorActivity).apply {
                    text = content
                    setTextIsSelectable(true)
                    setTextAppearance(R.style.TextAppearance_Hoshimi_BodyMedium)
                    setLineSpacing(0f, 1.3f)
                    setPadding(padH, padV, padH, padV)
                }
            )
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.script_editor_help)
            .setView(scroll)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun buildMetadataBlock(domain: String?): String {
        val matchPattern = if (!domain.isNullOrBlank()) "*://$domain/*" else "*://*/*"
        return buildString {
            append("// ==UserScript==\n")
            append("// @name         ").append(getString(R.string.script_editor_title)).append('\n')
            append("// @namespace    https://hoshimi.local/\n")
            append("// @version      0.1\n")
            append("// @description  \n")
            append("// @author       \n")
            append("// @match        ").append(matchPattern).append('\n')
            append("// @run-at       document-end\n")
            append("// @grant        none\n")
            append("// ==/UserScript==")
        }
    }

    private fun buildDefaultTemplate(domain: String?): String {
        return buildMetadataBlock(domain) + "\n\n(function() {\n    'use strict';\n    \n})();"
    }

    companion object {
        private const val EXTRA_DEFAULT_DOMAIN = "extra_default_domain"
        private const val EXTRA_EDIT_SCRIPT_ID = "extra_edit_script_id"

        fun createIntent(
            context: Context,
            defaultDomain: String? = null,
            editScriptId: String? = null
        ): Intent = Intent(context, UserScriptEditorActivity::class.java).apply {
            if (!defaultDomain.isNullOrBlank()) {
                putExtra(EXTRA_DEFAULT_DOMAIN, defaultDomain)
            }
            if (!editScriptId.isNullOrBlank()) {
                putExtra(EXTRA_EDIT_SCRIPT_ID, editScriptId)
            }
        }
    }
}
