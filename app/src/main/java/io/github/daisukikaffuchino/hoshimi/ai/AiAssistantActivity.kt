package io.github.daisukikaffuchino.hoshimi.ai

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.os.Bundle
import android.text.InputType
import android.view.View
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogInputs
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.ui.ThemeAttrColors
import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiBackendEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiSuggestionEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiThreadEntity
import io.github.daisukikaffuchino.hoshimi.databinding.ActivityAiAssistantBinding
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Built-in extensible AI Chat Assistant Activity (`FragmentActivity`, zero AppCompat).
 * - OpenAI-compatible SSE streaming with collapsible reasoning chains
 * - AndroidKeyStore AES-256-GCM encrypted backend API tokens
 * - Active web page context injection & quick prompt chips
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
    private var selectedBackend: AiBackendEntity? = null
    private var pageContextTitle: String = ""
    private var pageContextUrl: String = ""
    private var pageContextText: String = ""
    private var streamingJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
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

        setupInsets()
        syncSystemBars()
        setupControls()
        observeData()

        lifecycleScope.launch {
            aiRepository.ensureDefaultSuggestions()
        }
    }

    override fun onDestroy() {
        aiRepository.cancelActiveStream()
        streamingJob?.cancel()
        super.onDestroy()
    }

    private fun syncSystemBars() {
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !isDark
        controller.isAppearanceLightNavigationBars = !isDark
    }

    private fun setupInsets() {
        val baseTop = binding.aiHeader.paddingTop
        val baseBottom = binding.aiInputBar.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.aiRoot) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            binding.aiHeader.setPadding(
                binding.aiHeader.paddingLeft,
                baseTop + bars.top,
                binding.aiHeader.paddingRight,
                binding.aiHeader.paddingBottom
            )
            binding.aiInputBar.setPadding(
                binding.aiInputBar.paddingLeft,
                binding.aiInputBar.paddingTop,
                binding.aiInputBar.paddingRight,
                baseBottom + bars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(binding.aiRoot)
    }

    private fun setupControls() {
        binding.aiBackButton.setOnClickListener { finish() }
        binding.aiConfigButton.setOnClickListener { showBackendManagerDialog() }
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
                        if (selectedBackend == null || list.none { it.id == selectedBackend?.id }) {
                            selectedBackend = list.firstOrNull()
                        }
                        updateBackendSubtitle()
                    }
                }
                launch {
                    aiRepository.observeThreads().collect { list ->
                        threads = list
                        if (activeThreadId.value == null && list.isNotEmpty()) {
                            activeThreadId.value = list.first().id
                        }
                    }
                }
                launch {
                    aiRepository.observeSuggestions().collect { list ->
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
            "${be.name} · ${be.models.orEmpty()}"
        } else {
            getString(R.string.ai_no_backend_configured)
        }
    }

    private fun renderSuggestions(suggestions: List<AiSuggestionEntity>) {
        binding.aiSuggestionsContainer.removeAllViews()
        val padH = (12 * resources.displayMetrics.density).toInt()
        val marginEnd = (6 * resources.displayMetrics.density).toInt()
        val chipBg = ContextCompat.getColor(this, R.color.md_theme_surfaceContainerHigh)
        val chipFg = ContextCompat.getColor(this, R.color.md_theme_onSurface)
        val radius = resources.getDimensionPixelSize(R.dimen.radius_md)
        for (s in suggestions) {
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
                    val combined = if (existing.isEmpty()) content else "$content\n$existing"
                    binding.aiPromptInput.setText(combined)
                    binding.aiPromptInput.setSelection(combined.length)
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
            showAddBackendDialog()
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

    private fun showThreadsDialog() {
        val items = mutableListOf(getString(R.string.ai_new_thread))
        threads.forEach { t ->
            items += (t.name?.takeIf { it.isNotBlank() } ?: t.id)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.ai_threads_button)
            .setItems(items.toTypedArray()) { _, which ->
                if (which == 0) {
                    lifecycleScope.launch {
                        val created = aiRepository.createThread(getString(R.string.ai_new_thread))
                        activeThreadId.value = created.id
                    }
                } else {
                    activeThreadId.value = threads[which - 1].id
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showBackendManagerDialog() {
        val options = mutableListOf(getString(R.string.ai_add_backend))
        backends.forEach { be ->
            val mark = if (be.id == selectedBackend?.id) "✓ " else ""
            options += "$mark${be.name} (${be.models.orEmpty()})"
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.ai_config_button)
            .setItems(options.toTypedArray()) { _, which ->
                if (which == 0) {
                    showAddBackendDialog()
                } else {
                    val chosen = backends[which - 1]
                    selectedBackend = chosen
                    updateBackendSubtitle()
                    Toast.makeText(this, "已切换：${chosen.name}", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showAddBackendDialog() {
        val (nameField, nameInput) = MaterialDialogInputs.createField(
            context = this,
            hint = "名称（如 DeepSeek / OpenAI）"
        )
        val (urlField, urlInput) = MaterialDialogInputs.createField(
            context = this,
            hint = "接口地址 (Base URL)",
            initialValue = "https://api.openai.com/v1",
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
            topMarginDp = 12
        )
        val (modelField, modelInput) = MaterialDialogInputs.createField(
            context = this,
            hint = "模型名称（如 deepseek-reasoner / gpt-4o-mini）",
            initialValue = "gpt-4o-mini",
            topMarginDp = 12
        )
        val (keyField, keyInput) = MaterialDialogInputs.createField(
            context = this,
            hint = "API Key",
            isPassword = true,
            topMarginDp = 12
        )
        val box = MaterialDialogInputs.createContainer(this, nameField, urlField, modelField, keyField)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.ai_add_backend)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val name = nameInput.text?.toString()?.trim().orEmpty()
                val url = urlInput.text?.toString()?.trim().orEmpty()
                val model = modelInput.text?.toString()?.trim().orEmpty()
                val key = keyInput.text?.toString()?.trim().orEmpty()
                if (url.isNotEmpty()) {
                    lifecycleScope.launch {
                        val saved = aiRepository.saveBackend(name, url, key, model)
                        selectedBackend = saved
                        updateBackendSubtitle()
                        Toast.makeText(this@AiAssistantActivity, R.string.ai_backend_saved_toast, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    companion object {
        private const val EXTRA_PAGE_TITLE = "extra_page_title"
        private const val EXTRA_PAGE_URL = "extra_page_url"
        private const val EXTRA_PAGE_TEXT = "extra_page_text"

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
