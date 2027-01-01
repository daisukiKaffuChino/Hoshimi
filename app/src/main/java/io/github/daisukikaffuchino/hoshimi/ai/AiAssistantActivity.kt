package io.github.daisukikaffuchino.hoshimi.ai

import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiBackendEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiSuggestionEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiThreadEntity
import io.github.daisukikaffuchino.hoshimi.databinding.ActivityAiAssistantBinding
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogInputs
import io.github.daisukikaffuchino.hoshimi.ui.SafeSystemLaunch.launchSafely
import io.github.daisukikaffuchino.hoshimi.ui.ThemeAttrColors
import io.github.daisukikaffuchino.hoshimi.ui.applySystemBarInsets
import io.github.daisukikaffuchino.hoshimi.ui.enableEdgeToEdgeAndSyncBars
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Built-in extensible AI Chat Assistant Activity (`FragmentActivity`, zero AppCompat).
 * - OpenAI-compatible SSE streaming with collapsible reasoning chains
 * - AndroidKeyStore AES-256-GCM encrypted backend API tokens
 * - Global system prompt, custom variable prompt templates, and conversation export (.md/.txt)
 */
@AndroidEntryPoint
class AiAssistantActivity : FragmentActivity() {

    @Inject
    lateinit var aiRepository: AiRepository

    private lateinit var binding: ActivityAiAssistantBinding
    private val messageAdapter = AiMessageAdapter()

    private val activeThreadId = MutableStateFlow<String?>(null)
    private var backends: List<AiBackendEntity> = emptyList()
    private var threads: List<AiThreadEntity> = emptyList()
    private var suggestions: List<AiSuggestionEntity> = emptyList()
    private var selectedBackend: AiBackendEntity? = null
    private var pageContextTitle: String = ""
    private var pageContextUrl: String = ""
    private var pageContextText: String = ""
    private var streamingJob: Job? = null
    private var pendingExportContent: String? = null
    private var isDraftNewThread: Boolean = false

    private val exportMarkdownLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument(AiExportFormat.MARKDOWN.mimeType)
    ) { uri -> writePendingExportToUri(uri) }

    private val exportTextLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument(AiExportFormat.PLAIN_TEXT.mimeType)
    ) { uri -> writePendingExportToUri(uri) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAiAssistantBinding.inflate(layoutInflater)
        setContentView(binding.root)

        pageContextTitle = intent?.getStringExtra(EXTRA_PAGE_TITLE).orEmpty()
        pageContextUrl = intent?.getStringExtra(EXTRA_PAGE_URL).orEmpty()
        pageContextText = intent?.getStringExtra(EXTRA_PAGE_TEXT).orEmpty()
        if (pageContextTitle.isNotBlank() || pageContextUrl.isNotBlank()) {
            binding.aiContextBanner.visibility = View.VISIBLE
            binding.aiContextBanner.text = getString(
                R.string.ai_context_attached,
                pageContextTitle.ifBlank { pageContextUrl }
            )
        }

        binding.aiMessagesRecyclerView.layoutManager = LinearLayoutManager(this).apply {
            stackFromEnd = true
        }
        binding.aiMessagesRecyclerView.adapter = messageAdapter

        enableEdgeToEdgeAndSyncBars()
        binding.aiRoot.applySystemBarInsets(
            headerView = binding.aiHeader,
            contentView = binding.aiInputBar,
            includeIme = true
        )
        setupControls()
        observeData()

        lifecycleScope.launch {
            aiRepository.pruneEmptyThreads()
            aiRepository.ensureDefaultSuggestions()
        }
    }

    override fun onDestroy() {
        pendingExportContent = null
        aiRepository.cancelActiveStream()
        streamingJob?.cancel()
        super.onDestroy()
    }

    private fun setupControls() {
        binding.aiBackButton.setOnClickListener { finish() }
        binding.aiBackendSubtitle.setOnClickListener { showBackendManagerDialog() }
        binding.aiNewThreadButton.tooltipText = getString(R.string.ai_new_thread)
        binding.aiNewThreadButton.setOnClickListener { startNewConversation() }
        binding.aiConfigButton.setOnClickListener { anchor -> showConfigMenu(anchor) }
        binding.aiThreadsButton.tooltipText = getString(R.string.ai_threads_button)
        binding.aiThreadsButton.setOnClickListener { showThreadsDialog() }
        binding.aiSendButton.setOnClickListener {
            if (streamingJob?.isActive == true) {
                aiRepository.cancelActiveStream()
                streamingJob?.cancel()
                updateSendButtonState(isStreaming = false)
                return@setOnClickListener
            }
            val prompt = binding.aiPromptInput.text?.toString()?.trim().orEmpty()
            if (prompt.isEmpty()) return@setOnClickListener
            sendPrompt(prompt)
        }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun observeData() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    aiRepository.observeBackends().collect { list ->
                        backends = list
                        val currentId = selectedBackend?.id
                        selectedBackend = list.firstOrNull { it.id == currentId } ?: list.firstOrNull()
                        updateBackendSubtitle()
                    }
                }
                launch {
                    aiRepository.observeThreads().collect { list ->
                        threads = list
                        val current = activeThreadId.value
                        if (!isDraftNewThread && (current == null || list.none { it.id == current })) {
                            activeThreadId.value = list.firstOrNull()?.id
                        }
                    }
                }
                launch {
                    aiRepository.observeSuggestions().collect { list ->
                        suggestions = list
                        renderSuggestions(list)
                    }
                }
                launch {
                    activeThreadId.flatMapLatest { id ->
                        if (id == null) flowOf(emptyList()) else aiRepository.observeMessages(id)
                    }.collect { msgs ->
                        binding.aiEmptyView.visibility = if (msgs.isEmpty()) View.VISIBLE else View.GONE
                        messageAdapter.submitList(msgs) {
                            if (msgs.isNotEmpty()) {
                                binding.aiMessagesRecyclerView.scrollToPosition(msgs.lastIndex)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun updateBackendSubtitle() {
        val be = selectedBackend
        binding.aiBackendSubtitle.text = if (be != null) {
            be.models?.takeIf { it.isNotBlank() } ?: be.name
        } else {
            getString(R.string.ai_no_backend_configured)
        }
    }

    private fun renderSuggestions(list: List<AiSuggestionEntity>) {
        binding.aiSuggestionsContainer.removeAllViews()
        val padH = (12 * resources.displayMetrics.density).toInt()
        val marginEnd = (6 * resources.displayMetrics.density).toInt()
        val chipBg = ContextCompat.getColor(this, R.color.md_theme_surfaceContainerHigh)
        val chipFg = ContextCompat.getColor(this, R.color.md_theme_onSurface)
        val radius = resources.getDimensionPixelSize(R.dimen.radius_md)
        for (s in list) {
            val label = s.name?.takeIf { it.isNotBlank() } ?: continue
            val content = s.content.orEmpty()
            val chip = MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
                text = label
                isAllCaps = false
                textSize = 12f
                minWidth = 0
                minimumWidth = 0
                minHeight = (36 * resources.displayMetrics.density).toInt()
                minimumHeight = minHeight
                insetTop = 0
                insetBottom = 0
                cornerRadius = radius
                backgroundTintList = ColorStateList.valueOf(chipBg)
                setTextColor(chipFg)
                setPadding(padH, 0, padH, 0)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, 0, marginEnd, 0) }
                setOnClickListener {
                    val existing = binding.aiPromptInput.text?.toString()?.trim().orEmpty()
                    val expanded = AiPromptTemplates.expand(
                        template = content,
                        context = AiTemplateContext(
                            title = pageContextTitle,
                            url = pageContextUrl,
                            content = pageContextText,
                            input = existing
                        )
                    )
                    binding.aiPromptInput.setText(expanded)
                    binding.aiPromptInput.setSelection(expanded.length)
                }
                setOnLongClickListener {
                    showEditTemplateDialog(s)
                    true
                }
            }
            binding.aiSuggestionsContainer.addView(chip)
        }
    }

    private fun updateSendButtonState(isStreaming: Boolean) {
        if (isStreaming) {
            binding.aiSendButton.setImageResource(R.drawable.ic_sym_stop_circle)
            binding.aiSendButton.contentDescription = getString(R.string.cd_ai_stop)
            binding.aiSendButton.imageTintList = ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.md_theme_error)
            )
        } else {
            binding.aiSendButton.setImageResource(R.drawable.ic_sym_send)
            binding.aiSendButton.contentDescription = getString(R.string.cd_ai_send)
            binding.aiSendButton.imageTintList = ColorStateList.valueOf(ThemeAttrColors.primary(this))
        }
    }

    private fun sendPrompt(prompt: String) {
        val backend = selectedBackend
        if (backend == null) {
            Toast.makeText(this, R.string.ai_configure_backend_first, Toast.LENGTH_SHORT).show()
            showBackendEditorDialog(existing = null)
            return
        }
        binding.aiPromptInput.setText("")
        updateSendButtonState(isStreaming = true)

        val contextBlock = buildString {
            if (pageContextTitle.isNotBlank()) append("标题：").append(pageContextTitle).append('\n')
            if (pageContextUrl.isNotBlank()) append("网址：").append(pageContextUrl).append('\n')
            if (pageContextText.isNotBlank()) append("正文节选：\n").append(pageContextText)
        }.takeIf { it.isNotBlank() }

        streamingJob = lifecycleScope.launch {
            isDraftNewThread = false
            val tid = activeThreadId.value ?: aiRepository.createThread(prompt).id.also {
                activeThreadId.value = it
            }
            aiRepository.sendAndStreamReply(
                backend = backend,
                threadId = tid,
                userPrompt = prompt,
                pageContext = contextBlock
            ) { err ->
                runOnUiThread {
                    Toast.makeText(this@AiAssistantActivity, err, Toast.LENGTH_SHORT).show()
                }
            }
            updateSendButtonState(isStreaming = false)
        }
    }

    private fun showConfigMenu(anchor: View) {
        PopupMenu(this, anchor).apply {
            menu.add(0, MENU_BACKENDS, 0, R.string.ai_menu_backends)
            menu.add(0, MENU_SYSTEM_PROMPT, 1, R.string.ai_menu_system_prompt)
            menu.add(0, MENU_TEMPLATES, 2, R.string.ai_menu_templates)
            menu.add(0, MENU_EXPORT, 3, R.string.ai_menu_export)
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    MENU_BACKENDS -> showBackendManagerDialog()
                    MENU_SYSTEM_PROMPT -> showSystemPromptDialog()
                    MENU_TEMPLATES -> showTemplateManagerDialog()
                    MENU_EXPORT -> showExportConversationDialog()
                }
                true
            }
            show()
        }
    }

    private fun startNewConversation() {
        val wasBlank = activeThreadId.value == null && streamingJob?.isActive != true
        if (wasBlank) {
            binding.aiPromptInput.requestFocus()
            Toast.makeText(this, R.string.ai_already_new_thread_toast, Toast.LENGTH_SHORT).show()
            return
        }
        aiRepository.cancelActiveStream()
        streamingJob?.cancel()
        updateSendButtonState(isStreaming = false)
        isDraftNewThread = true
        activeThreadId.value = null
        binding.aiPromptInput.requestFocus()
        Toast.makeText(this, R.string.ai_new_thread_started_toast, Toast.LENGTH_SHORT).show()
    }

    private fun showThreadsDialog() {
        val currentId = activeThreadId.value
        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.ai_threads_button)
            .setPositiveButton(R.string.ai_new_thread) { _, _ -> startNewConversation() }
            .setNegativeButton(android.R.string.cancel, null)

        if (threads.isEmpty()) {
            builder.setMessage(R.string.ai_threads_empty)
        } else {
            val items = threads.map { t ->
                val mark = if (t.id == currentId) "✓ " else ""
                "$mark${t.name?.takeIf { it.isNotBlank() } ?: t.id}"
            }.toTypedArray()
            builder.setItems(items) { _, which ->
                isDraftNewThread = false
                activeThreadId.value = threads[which].id
            }
        }

        if (currentId != null) {
            builder.setNeutralButton(R.string.ai_delete_current_thread) { _, _ ->
                lifecycleScope.launch {
                    isDraftNewThread = false
                    aiRepository.deleteThread(currentId)
                    Toast.makeText(this@AiAssistantActivity, R.string.ai_thread_deleted_toast, Toast.LENGTH_SHORT).show()
                }
            }
        }
        builder.show()
    }

    private fun showBackendManagerDialog() {
        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.ai_menu_backends)
            .setPositiveButton(R.string.ai_add_backend) { _, _ ->
                showBackendEditorDialog(existing = null)
            }
            .setNegativeButton(android.R.string.cancel, null)

        if (backends.isEmpty()) {
            builder.setMessage(R.string.ai_backends_empty)
        } else {
            val options = backends.map { be ->
                val mark = if (be.id == selectedBackend?.id) "✓ " else ""
                val model = be.models.orEmpty().trim()
                if (model.isNotEmpty() && model != be.name) {
                    "$mark${be.name} ($model)"
                } else {
                    "$mark${be.name}"
                }
            }.toTypedArray()
            builder.setItems(options) { _, which ->
                val chosen = backends[which]
                selectedBackend = chosen
                updateBackendSubtitle()
                Toast.makeText(
                    this,
                    getString(R.string.ai_backend_switched_toast, chosen.name),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        val active = selectedBackend
        if (active != null) {
            builder.setNeutralButton(R.string.ai_edit_current_backend) { _, _ ->
                showBackendEditorDialog(existing = active)
            }
        }
        builder.show()
    }

    private fun showBackendEditorDialog(existing: AiBackendEntity?) {
        var selectedProtocol = existing?.let { AiApiProtocol.fromFlags(it.flags) } ?: AiApiProtocol.OPENAI_COMPAT
        val initialName = existing?.name ?: selectedProtocol.defaultName
        val initialUrl = existing?.let { AiRepository.stripEndpointSuffix(it.url, selectedProtocol) }
            ?: selectedProtocol.defaultBaseUrl
        val initialModel = existing?.models?.takeIf { it.isNotBlank() } ?: selectedProtocol.defaultModelId

        val (nameField, nameInput) = MaterialDialogInputs.createField(
            context = this,
            hint = getString(R.string.ai_field_name),
            initialValue = initialName
        )
        val (urlField, urlInput) = MaterialDialogInputs.createField(
            context = this,
            hint = getString(R.string.ai_field_endpoint),
            initialValue = initialUrl,
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
            topMarginDp = 12
        )
        val (modelField, modelInput) = MaterialDialogInputs.createField(
            context = this,
            hint = getString(R.string.ai_field_model),
            initialValue = initialModel,
            topMarginDp = 12
        )
        val (keyField, keyInput) = MaterialDialogInputs.createField(
            context = this,
            hint = getString(R.string.ai_field_api_key),
            isPassword = true,
            topMarginDp = 12
        )
        if (existing != null && existing.tokenEnc.isNotBlank()) {
            keyField.helperText = getString(R.string.ai_field_api_key_keep_helper)
        }

        val protocolStrip = buildProtocolSelectorStrip(
            initialProtocol = selectedProtocol,
            onProtocolChosen = { nextProtocol ->
                val prevProtocol = selectedProtocol
                selectedProtocol = nextProtocol
                if (existing == null || nameInput.text?.toString()?.trim() == prevProtocol.defaultName) {
                    nameInput.setText(nextProtocol.defaultName)
                }
                if (existing == null || urlInput.text?.toString()?.trim() == prevProtocol.defaultBaseUrl) {
                    urlInput.setText(nextProtocol.defaultBaseUrl)
                }
                if (existing == null || modelInput.text?.toString()?.trim() == prevProtocol.defaultModelId) {
                    modelInput.setText(nextProtocol.defaultModelId)
                }
                nameField.error = null
                urlField.error = null
                modelField.error = null
            }
        )

        val container = MaterialDialogInputs.createContainer(
            this,
            protocolStrip,
            nameField,
            urlField,
            modelField,
            keyField
        )
        val titleRes = if (existing == null) R.string.ai_add_backend_title else R.string.ai_edit_backend_title
        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(titleRes)
            .setView(container)
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)

        if (existing != null) {
            builder.setNeutralButton(R.string.download_action_delete) { _, _ ->
                lifecycleScope.launch {
                    aiRepository.deleteBackend(existing.id)
                    Toast.makeText(this@AiAssistantActivity, R.string.ai_backend_deleted_toast, Toast.LENGTH_SHORT).show()
                }
            }
        }

        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val name = nameInput.text?.toString()?.trim().orEmpty()
                val url = urlInput.text?.toString()?.trim().orEmpty()
                val model = modelInput.text?.toString()?.trim().orEmpty()
                val key = keyInput.text?.toString()?.trim().orEmpty()
                urlField.error = null
                if (url.isEmpty()) {
                    urlField.error = getString(R.string.ai_field_endpoint_required)
                    return@setOnClickListener
                }
                dialog.dismiss()
                lifecycleScope.launch {
                    val saved = aiRepository.saveBackend(
                        name = name,
                        baseUrl = url,
                        plaintextApiKey = key,
                        modelId = model,
                        protocol = selectedProtocol,
                        existing = existing
                    )
                    selectedBackend = saved
                    updateBackendSubtitle()
                    Toast.makeText(this@AiAssistantActivity, R.string.ai_backend_saved_toast, Toast.LENGTH_SHORT).show()
                }
            }
        }
        dialog.show()
    }

    private fun buildProtocolSelectorStrip(
        initialProtocol: AiApiProtocol,
        onProtocolChosen: (AiApiProtocol) -> Unit
    ): View {
        val density = resources.displayMetrics.density
        val padH = (14 * density).toInt()
        val gap = (8 * density).toInt()
        val radius = resources.getDimensionPixelSize(R.dimen.radius_md)
        val selectedBg = ThemeAttrColors.primaryContainer(this)
        val selectedFg = ThemeAttrColors.onPrimaryContainer(this)
        val normalBg = ContextCompat.getColor(this, R.color.md_theme_surfaceContainerHigh)
        val normalFg = ContextCompat.getColor(this, R.color.md_theme_onSurfaceVariant)

        var activeProtocol = initialProtocol
        val buttons = ArrayList<Pair<AiApiProtocol, MaterialButton>>()
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (12 * density).toInt()
            }
        }

        fun syncStyles() {
            buttons.forEach { (protocol, btn) ->
                val active = protocol == activeProtocol
                btn.backgroundTintList = ColorStateList.valueOf(if (active) selectedBg else normalBg)
                btn.setTextColor(if (active) selectedFg else normalFg)
            }
        }

        AiApiProtocol.entries.forEachIndexed { idx, protocol ->
            val btn = MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
                text = protocol.defaultName
                isAllCaps = false
                textSize = 13f
                minWidth = 0
                minimumWidth = 0
                minHeight = (36 * density).toInt()
                minimumHeight = minHeight
                insetTop = 0
                insetBottom = 0
                cornerRadius = radius
                setPadding(padH, 0, padH, 0)
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                ).apply {
                    if (idx > 0) marginStart = gap
                }
                setOnClickListener {
                    if (activeProtocol == protocol) return@setOnClickListener
                    activeProtocol = protocol
                    syncStyles()
                    onProtocolChosen(protocol)
                }
            }
            buttons += protocol to btn
            row.addView(btn)
        }
        syncStyles()
        return row
    }

    private fun showSystemPromptDialog() {
        lifecycleScope.launch {
            val current = aiRepository.getSystemPrompt()
            if (isFinishing || isDestroyed) return@launch
            val (field, input) = MaterialDialogInputs.createField(
                context = this@AiAssistantActivity,
                hint = getString(R.string.ai_system_prompt_hint),
                initialValue = current,
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
                singleLine = false,
                minLines = 4,
                maxLines = 8
            )
            MaterialAlertDialogBuilder(this@AiAssistantActivity)
                .setTitle(R.string.ai_menu_system_prompt)
                .setView(MaterialDialogInputs.createContainer(this@AiAssistantActivity, field))
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    val text = input.text?.toString().orEmpty()
                    lifecycleScope.launch {
                        aiRepository.setSystemPrompt(text)
                        Toast.makeText(
                            this@AiAssistantActivity,
                            R.string.ai_system_prompt_saved_toast,
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
                .setNeutralButton(R.string.action_clear) { _, _ ->
                    lifecycleScope.launch {
                        aiRepository.setSystemPrompt("")
                        Toast.makeText(
                            this@AiAssistantActivity,
                            R.string.ai_system_prompt_cleared_toast,
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    private fun showTemplateManagerDialog() {
        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.ai_menu_templates)
            .setPositiveButton(R.string.ai_template_add) { _, _ ->
                showEditTemplateDialog(existing = null)
            }
            .setNegativeButton(android.R.string.cancel, null)

        if (suggestions.isEmpty()) {
            builder.setMessage(R.string.ai_templates_empty)
        } else {
            val items = suggestions.map { s ->
                s.name?.takeIf { it.isNotBlank() } ?: s.id
            }.toTypedArray()
            builder.setItems(items) { _, which ->
                showEditTemplateDialog(existing = suggestions[which])
            }
        }
        builder.show()
    }

    private fun showEditTemplateDialog(existing: AiSuggestionEntity?) {
        val (nameField, nameInput) = MaterialDialogInputs.createField(
            context = this,
            hint = getString(R.string.ai_template_name_hint),
            initialValue = existing?.name.orEmpty()
        )
        val (contentField, contentInput) = MaterialDialogInputs.createField(
            context = this,
            hint = getString(R.string.ai_template_content_hint),
            initialValue = existing?.content.orEmpty(),
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
            singleLine = false,
            minLines = 3,
            maxLines = 6,
            topMarginDp = 12
        )
        val varsHint = TextView(this).apply {
            text = getString(R.string.ai_template_vars_hint)
            setTextAppearance(R.style.TextAppearance_Hoshimi_BodySmall)
            setTextColor(ContextCompat.getColor(this@AiAssistantActivity, R.color.md_theme_onSurfaceVariant))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (8 * resources.displayMetrics.density).toInt()
            }
        }
        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(if (existing == null) R.string.ai_template_add_title else R.string.ai_template_edit_title)
            .setView(MaterialDialogInputs.createContainer(this, nameField, contentField, varsHint))
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)

        if (existing != null) {
            builder.setNeutralButton(R.string.download_action_delete) { _, _ ->
                lifecycleScope.launch {
                    aiRepository.deleteSuggestion(existing.id)
                    Toast.makeText(this@AiAssistantActivity, R.string.ai_template_deleted_toast, Toast.LENGTH_SHORT).show()
                }
            }
        }

        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val title = nameInput.text?.toString()?.trim().orEmpty()
                val body = contentInput.text?.toString()?.trim().orEmpty()
                nameField.error = null
                contentField.error = null
                if (title.isEmpty()) {
                    nameField.error = getString(R.string.ai_template_name_required)
                    return@setOnClickListener
                }
                if (body.isEmpty()) {
                    contentField.error = getString(R.string.ai_template_content_required)
                    return@setOnClickListener
                }
                dialog.dismiss()
                lifecycleScope.launch {
                    aiRepository.saveSuggestion(existingId = existing?.id, name = title, content = body)
                    Toast.makeText(this@AiAssistantActivity, R.string.ai_template_saved_toast, Toast.LENGTH_SHORT).show()
                }
            }
        }
        dialog.show()
    }

    private fun showExportConversationDialog() {
        val threadId = activeThreadId.value
        if (threadId == null) {
            Toast.makeText(this, R.string.ai_export_empty_toast, Toast.LENGTH_SHORT).show()
            return
        }
        lifecycleScope.launch {
            val msgs = aiRepository.getMessagesSnapshot(threadId)
            if (isFinishing || isDestroyed) return@launch
            if (msgs.isEmpty()) {
                Toast.makeText(this@AiAssistantActivity, R.string.ai_export_empty_toast, Toast.LENGTH_SHORT).show()
                return@launch
            }
            val threadTitle = threads.firstOrNull { it.id == threadId }?.name.orEmpty()
            val formats = arrayOf(
                getString(R.string.ai_export_format_md),
                getString(R.string.ai_export_format_txt)
            )
            MaterialAlertDialogBuilder(this@AiAssistantActivity)
                .setTitle(R.string.ai_menu_export)
                .setItems(formats) { _, which ->
                    val format = if (which == 0) AiExportFormat.MARKDOWN else AiExportFormat.PLAIN_TEXT
                    pendingExportContent = AiConversationExporter.format(threadTitle, msgs, format)
                    val fileName = AiConversationExporter.buildSuggestedFileName(threadTitle, format)
                    val launched = when (format) {
                        AiExportFormat.MARKDOWN -> exportMarkdownLauncher.launchSafely(this@AiAssistantActivity, fileName)
                        AiExportFormat.PLAIN_TEXT -> exportTextLauncher.launchSafely(this@AiAssistantActivity, fileName)
                    }
                    if (!launched) {
                        pendingExportContent = null
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    private fun writePendingExportToUri(uri: Uri?) {
        val content = pendingExportContent
        pendingExportContent = null
        if (uri == null || content == null) return
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openOutputStream(uri, "w")?.use { os ->
                        os.write(content.toByteArray(Charsets.UTF_8))
                        true
                    } ?: false
                }.getOrDefault(false)
            }
            if (!isFinishing && !isDestroyed) {
                Toast.makeText(
                    this@AiAssistantActivity,
                    if (ok) R.string.ai_export_done_toast else R.string.ai_export_failed_toast,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    companion object {
        private const val EXTRA_PAGE_TITLE = "extra_page_title"
        private const val EXTRA_PAGE_URL = "extra_page_url"
        private const val EXTRA_PAGE_TEXT = "extra_page_text"

        private const val MENU_BACKENDS = 1
        private const val MENU_SYSTEM_PROMPT = 2
        private const val MENU_TEMPLATES = 3
        private const val MENU_EXPORT = 4

        fun createIntent(
            context: Context,
            pageTitle: String = "",
            pageUrl: String = "",
            pageText: String = ""
        ): Intent = Intent(context, AiAssistantActivity::class.java).apply {
            putExtra(EXTRA_PAGE_TITLE, pageTitle)
            putExtra(EXTRA_PAGE_URL, pageUrl)
            putExtra(EXTRA_PAGE_TEXT, pageText)
        }
    }
}
