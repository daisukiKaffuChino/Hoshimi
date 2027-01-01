package io.github.daisukikaffuchino.hoshimi.download

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.format.Formatter
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.data.db.entity.DownloadTaskEntity
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import io.github.daisukikaffuchino.hoshimi.databinding.ActivityDownloadsBinding
import io.github.daisukikaffuchino.hoshimi.databinding.ItemDownloadDateHeaderBinding
import io.github.daisukikaffuchino.hoshimi.databinding.ItemDownloadTaskBinding
import io.github.daisukikaffuchino.hoshimi.routing.isHttpOrHttpsUrl
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogInputs
import io.github.daisukikaffuchino.hoshimi.ui.SafeSystemLaunch.launchSafely
import io.github.daisukikaffuchino.hoshimi.ui.ThemeAttrColors
import io.github.daisukikaffuchino.hoshimi.ui.applySystemBarInsets
import io.github.daisukikaffuchino.hoshimi.ui.enableEdgeToEdgeAndSyncBars
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Downloads manager Activity driven strictly by Room `tasks` flow with category filtering,
 * search, sort popup menu, date grouping, live throughput/ETA, and real APK archive icons.
 */
@AndroidEntryPoint
class DownloadsActivity : FragmentActivity() {

    @Inject
    lateinit var coordinator: DownloadCoordinator

    @Inject
    lateinit var preferences: BrowserPreferences

    private lateinit var binding: ActivityDownloadsBinding
    private lateinit var adapter: DownloadListAdapter

    private val selectedCategoryFlow = MutableStateFlow(DownloadFileCategory.ALL)
    private val searchQueryFlow = MutableStateFlow("")
    private val sortModeFlow = MutableStateFlow(DownloadSortMode.TIME_DESC)

    private val categoryViews = LinkedHashMap<DownloadFileCategory, TextView>()
    private val selectedIds = LinkedHashSet<Long>()
    private val listItemAnimator = DefaultItemAnimator().apply { supportsChangeAnimations = false }
    private var selectionModeActive = false
    private var lastSelectionModeActive = false
    private var searchBarVisible = false
    private var scrollToTopPending = false
    private var isShowingEmpty = false
    private var hasRenderedInitialList = false
    private var animatorRestoreToken = 0
    private var latestSpeeds: Map<Long, Long> = emptyMap()
    private var allTasksCount = 0

    private val pickSafDirectory = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        if (treeUri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            lifecycleScope.launch(Dispatchers.IO) {
                preferences.setDownloadTreeUri(treeUri.toString())
            }
            Toast.makeText(this, R.string.downloads_dir_updated, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            restoreUiState(savedInstanceState)
        }
        binding = ActivityDownloadsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        enableEdgeToEdgeAndSyncBars()

        binding.downloadsRoot.applySystemBarInsets(
            headerView = binding.downloadsHeader,
            contentView = binding.downloadsRecyclerView,
            includeIme = true
        )
        setupCategoryChips()
        setupUi()
        syncRestoredSearchUi()
        setupBackDispatcher()
        observeState()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_SELECTED_CATEGORY, selectedCategoryFlow.value.name)
        outState.putString(KEY_SORT_MODE, sortModeFlow.value.name)
        outState.putBoolean(KEY_SEARCH_VISIBLE, searchBarVisible)
        outState.putString(KEY_SEARCH_QUERY, searchQueryFlow.value)
    }

    private fun restoreUiState(savedInstanceState: Bundle) {
        savedInstanceState.getString(KEY_SELECTED_CATEGORY)?.let { name ->
            runCatching { DownloadFileCategory.valueOf(name) }.getOrNull()?.let {
                selectedCategoryFlow.value = it
            }
        }
        savedInstanceState.getString(KEY_SORT_MODE)?.let { name ->
            runCatching { DownloadSortMode.valueOf(name) }.getOrNull()?.let {
                sortModeFlow.value = it
            }
        }
        searchBarVisible = savedInstanceState.getBoolean(KEY_SEARCH_VISIBLE, false)
        searchQueryFlow.value = savedInstanceState.getString(KEY_SEARCH_QUERY).orEmpty()
    }

    private fun syncRestoredSearchUi() {
        val restoredQuery = searchQueryFlow.value
        binding.downloadsSearchContainer.visibility = if (searchBarVisible) View.VISIBLE else View.GONE
        if (binding.downloadsSearchInput.text?.toString() != restoredQuery) {
            binding.downloadsSearchInput.setText(restoredQuery)
            binding.downloadsSearchInput.setSelection(restoredQuery.length)
        }
        binding.downloadsSearchClearButton.visibility =
            if (restoredQuery.isNotEmpty()) View.VISIBLE else View.GONE
    }

    private fun setupBackDispatcher() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    selectionModeActive -> exitSelectionMode()
                    searchBarVisible -> setSearchBarVisible(false)
                    else -> finish()
                }
            }
        })
    }

    private fun setupCategoryChips() {
        val density = resources.displayMetrics.density
        val categories = listOf(
            DownloadFileCategory.ALL to R.string.downloads_cat_all,
            DownloadFileCategory.APK to R.string.downloads_cat_apk,
            DownloadFileCategory.ARCHIVE to R.string.downloads_cat_archive,
            DownloadFileCategory.AUDIO to R.string.downloads_cat_audio,
            DownloadFileCategory.DOCUMENT to R.string.downloads_cat_document,
            DownloadFileCategory.IMAGE to R.string.downloads_cat_image,
            DownloadFileCategory.VIDEO to R.string.downloads_cat_video,
            DownloadFileCategory.OTHER to R.string.downloads_cat_other
        )
        val container = binding.downloadsCategoryContainer
        container.removeAllViews()
        categories.forEachIndexed { idx, (category, labelRes) ->
            val chip = TextView(this).apply {
                text = getString(labelRes)
                textSize = 13f
                gravity = Gravity.CENTER
                minHeight = (32 * density).toInt()
                setPadding(
                    (14 * density).toInt(),
                    (4 * density).toInt(),
                    (14 * density).toInt(),
                    (4 * density).toInt()
                )
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (selectionModeActive) {
                        exitSelectionMode()
                    }
                    if (selectedCategoryFlow.value != category) {
                        scrollToTopPending = true
                        selectedCategoryFlow.value = category
                    }
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (idx > 0) marginStart = (8 * density).toInt()
                }
            }
            categoryViews[category] = chip
            container.addView(chip)
        }
        updateCategoryChipStyles(selectedCategoryFlow.value)
    }

    private fun updateCategoryChipStyles(selected: DownloadFileCategory) {
        val density = resources.displayMetrics.density
        val cornerRadius = 16f * density
        val selectedBg = ThemeAttrColors.primaryContainer(this)
        val selectedFg = ThemeAttrColors.onPrimaryContainer(this)
        val normalBg = ContextCompat.getColor(this, R.color.md_theme_surfaceContainerHigh)
        val normalFg = ContextCompat.getColor(this, R.color.md_theme_onSurfaceVariant)

        categoryViews.forEach { (category, view) ->
            val isSelected = category == selected
            view.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                this.cornerRadius = cornerRadius
                setColor(if (isSelected) selectedBg else normalBg)
            }
            view.setTextColor(if (isSelected) selectedFg else normalFg)
            view.typeface = if (isSelected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
    }

    private fun setupUi() {
        binding.downloadsBackButton.setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        binding.downloadsSearchToggleButton.setOnClickListener {
            if (!selectionModeActive) {
                setSearchBarVisible(!searchBarVisible)
            }
        }
        binding.downloadsSortButton.tooltipText = getString(R.string.downloads_sort_title)
        binding.downloadsSortButton.setOnClickListener {
            if (!selectionModeActive) {
                showSortPopupMenu(it)
            }
        }
        binding.downloadsMoreButton.setOnClickListener {
            if (!selectionModeActive) {
                showOverflowMenu(it)
            }
        }

        binding.downloadsSearchClearButton.setOnClickListener {
            if (!selectionModeActive) {
                binding.downloadsSearchInput.text?.clear()
            }
        }
        binding.downloadsSearchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val q = s?.toString().orEmpty()
                binding.downloadsSearchClearButton.visibility = if (q.isNotEmpty()) View.VISIBLE else View.GONE
                searchQueryFlow.value = q
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        binding.selectionCloseButton.setOnClickListener { exitSelectionMode() }
        binding.selectionSelectAllButton.setOnClickListener {
            val allIds = adapter.currentList.mapNotNull { (it as? DownloadListItem.TaskItem)?.task?.id }
            if (selectedIds.size == allIds.size && allIds.isNotEmpty()) {
                selectedIds.clear()
            } else {
                selectedIds.clear()
                selectedIds.addAll(allIds)
            }
            updateSelectionChrome()
            adapter.notifyDataSetChanged()
        }
        binding.selectionDeleteButton.setOnClickListener {
            val selectedTasks = adapter.currentList
                .mapNotNull { (it as? DownloadListItem.TaskItem)?.task }
                .filter { it.id in selectedIds }
            if (selectedTasks.isNotEmpty()) {
                showDeleteConfirmDialog(selectedTasks) {
                    exitSelectionMode()
                }
            }
        }

        adapter = DownloadListAdapter()
        binding.downloadsRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.downloadsRecyclerView.adapter = adapter
        binding.downloadsRecyclerView.itemAnimator = listItemAnimator
        updateSelectionChrome()
    }

    private fun setSearchBarVisible(visible: Boolean, updateIme: Boolean = true) {
        searchBarVisible = visible
        binding.downloadsSearchContainer.visibility = if (visible) View.VISIBLE else View.GONE
        val insetsController = WindowInsetsControllerCompat(window, binding.downloadsSearchInput)
        if (visible) {
            if (updateIme) {
                binding.downloadsSearchInput.requestFocus()
                insetsController.show(WindowInsetsCompat.Type.ime())
            }
        } else {
            binding.downloadsSearchInput.text?.clear()
            searchQueryFlow.value = ""
            binding.downloadsSearchInput.clearFocus()
            if (updateIme) {
                insetsController.hide(WindowInsetsCompat.Type.ime())
            }
        }
    }

    private fun showNewDownloadDialog() {
        val (urlLayout, urlEdit) = MaterialDialogInputs.createField(
            context = this,
            hint = getString(R.string.downloads_new_url_hint),
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        )
        val container = MaterialDialogInputs.createContainer(this, urlLayout)
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.downloads_new_dialog_title)
            .setView(container)
            .setPositiveButton(R.string.download_action_start, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val rawUrl = urlEdit.text?.toString()?.trim().orEmpty()
                if (!rawUrl.isHttpOrHttpsUrl()) {
                    urlLayout.error = getString(R.string.downloads_new_url_invalid)
                    return@setOnClickListener
                }
                urlLayout.error = null
                dialog.dismiss()
                val fileName = ChunkPlanner.resolveFileName(rawUrl, null, null)
                val activeCategory = selectedCategoryFlow.value
                val newCategory = DownloadFileClassifier.classify(fileName, null)
                val activeQuery = searchQueryFlow.value.trim()
                lifecycleScope.launch {
                    coordinator.enqueue(url = rawUrl, suggestedName = fileName)
                    if (activeCategory != DownloadFileCategory.ALL && activeCategory != newCategory) {
                        selectedCategoryFlow.value = DownloadFileCategory.ALL
                    }
                    if (activeQuery.isNotEmpty() &&
                        !fileName.contains(activeQuery, ignoreCase = true) &&
                        !rawUrl.contains(activeQuery, ignoreCase = true)
                    ) {
                        setSearchBarVisible(false, updateIme = false)
                    }
                    scrollToTopPending = true
                }
            }
        }
        dialog.show()
    }

    private fun showSortPopupMenu(anchor: View) {
        val popup = PopupMenu(this, anchor)
        val current = sortModeFlow.value
        popup.menu.add(GROUP_SORT, SORT_TIME, 0, R.string.downloads_sort_time)
            .isChecked = current == DownloadSortMode.TIME_DESC
        popup.menu.add(GROUP_SORT, SORT_SIZE, 1, R.string.downloads_sort_size)
            .isChecked = current == DownloadSortMode.SIZE_DESC
        popup.menu.add(GROUP_SORT, SORT_NAME, 2, R.string.downloads_sort_name)
            .isChecked = current == DownloadSortMode.NAME_ASC
        popup.menu.setGroupCheckable(GROUP_SORT, true, true)
        popup.setOnMenuItemClickListener { item ->
            val next = when (item.itemId) {
                SORT_SIZE -> DownloadSortMode.SIZE_DESC
                SORT_NAME -> DownloadSortMode.NAME_ASC
                else -> DownloadSortMode.TIME_DESC
            }
            if (sortModeFlow.value != next) {
                scrollToTopPending = true
                sortModeFlow.value = next
            }
            true
        }
        popup.show()
    }

    private fun showOverflowMenu(anchor: View) {
        val popup = PopupMenu(this, anchor)
        popup.menu.add(0, MENU_NEW_DOWNLOAD, 0, R.string.downloads_new_dialog_title)
        popup.menu.add(0, MENU_DIR, 1, R.string.downloads_menu_dir)
        popup.menu.add(0, MENU_PAUSE_ALL, 2, R.string.downloads_menu_pause_all)
        popup.menu.add(0, MENU_RESUME_ALL, 3, R.string.downloads_menu_resume_all)
        popup.menu.add(0, MENU_CLEAR_COMPLETED, 4, R.string.downloads_menu_clear_completed)
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_NEW_DOWNLOAD -> showNewDownloadDialog()
                MENU_DIR -> showDirectoryDialog()
                MENU_PAUSE_ALL -> lifecycleScope.launch {
                    val count = coordinator.pauseAllActive()
                    Toast.makeText(
                        this@DownloadsActivity,
                        getString(R.string.downloads_paused_all_toast, count),
                        Toast.LENGTH_SHORT
                    ).show()
                }
                MENU_RESUME_ALL -> lifecycleScope.launch {
                    coordinator.resumeAllPaused()
                }
                MENU_CLEAR_COMPLETED -> showClearCompletedDialog()
            }
            true
        }
        popup.show()
    }

    private fun showDirectoryDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.downloads_dir_dialog_title)
            .setItems(
                arrayOf(
                    getString(R.string.downloads_dir_option_mediastore),
                    getString(R.string.downloads_dir_option_saf)
                )
            ) { _, which ->
                if (which == 0) {
                    lifecycleScope.launch(Dispatchers.IO) {
                        preferences.setDownloadTreeUri("")
                    }
                    Toast.makeText(this, R.string.downloads_dir_reset_mediastore, Toast.LENGTH_SHORT).show()
                } else {
                    pickSafDirectory.launchSafely(this, null)
                }
            }
            .show()
    }

    private fun showClearCompletedDialog() {
        val (view, checkBox) = createDeleteFileCheckboxView(
            message = getString(R.string.download_clear_completed_message),
            defaultChecked = false
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.download_clear_completed_title)
            .setView(view)
            .setPositiveButton(R.string.selection_delete) { _, _ ->
                val deleteFiles = checkBox.isChecked
                lifecycleScope.launch {
                    val count = coordinator.clearCompletedTasks(deleteFiles = deleteFiles)
                    val msg = if (count > 0) {
                        getString(R.string.downloads_cleared_toast, count)
                    } else {
                        getString(R.string.downloads_none_completed_toast)
                    }
                    Toast.makeText(this@DownloadsActivity, msg, Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showDeleteConfirmDialog(
        tasks: List<DownloadTaskEntity>,
        onConfirmed: () -> Unit = {}
    ) {
        if (tasks.isEmpty()) return
        val message = if (tasks.size == 1) {
            getString(R.string.download_delete_dialog_message, tasks.first().name)
        } else {
            getString(R.string.download_delete_dialog_message_many, tasks.size)
        }
        val hasCompleted = tasks.any { it.state == DownloadState.COMPLETED }
        val (view, checkBox) = createDeleteFileCheckboxView(
            message = message,
            defaultChecked = !hasCompleted
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.download_delete_dialog_title)
            .setView(view)
            .setPositiveButton(R.string.download_action_delete) { _, _ ->
                val deleteFiles = checkBox.isChecked
                coordinator.deleteTasksAsync(
                    tasks.map { task ->
                        task.id to (deleteFiles || task.state != DownloadState.COMPLETED)
                    }
                )
                onConfirmed()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun createDeleteFileCheckboxView(
        message: String,
        defaultChecked: Boolean
    ): Pair<View, MaterialCheckBox> {
        val density = resources.displayMetrics.density
        val padH = (24 * density).toInt()
        val padTop = (12 * density).toInt()
        val checkBox = MaterialCheckBox(this).apply {
            text = getString(R.string.download_delete_with_file)
            isChecked = defaultChecked
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (8 * density).toInt()
            }
        }
        val messageView = TextView(this).apply {
            text = message
            setTextColor(ContextCompat.getColor(this@DownloadsActivity, R.color.md_theme_onSurface))
            textSize = 15f
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padH, padTop, padH, 0)
            addView(messageView)
            addView(checkBox)
        }
        return container to checkBox
    }

    private fun showTaskMenu(anchor: View, task: DownloadTaskEntity) {
        val popup = PopupMenu(this, anchor)
        when (task.state) {
            DownloadState.COMPLETED -> {
                popup.menu.add(0, ACTION_OPEN, 0, R.string.download_action_open)
                popup.menu.add(0, ACTION_OPEN_WITH, 1, R.string.download_action_open_with)
                popup.menu.add(0, ACTION_SHARE, 2, R.string.download_action_share)
            }
            DownloadState.RUNNING, DownloadState.QUEUED -> {
                popup.menu.add(0, ACTION_PAUSE, 0, R.string.download_action_pause)
            }
            DownloadState.WAITING_NETWORK -> {
                popup.menu.add(0, ACTION_PAUSE, 0, R.string.download_action_pause)
                popup.menu.add(0, ACTION_RESUME, 1, R.string.download_action_resume)
            }
            DownloadState.PAUSED -> {
                popup.menu.add(0, ACTION_RESUME, 0, R.string.download_action_resume)
            }
            else -> {
                popup.menu.add(0, ACTION_REDOWNLOAD, 0, R.string.download_action_retry)
            }
        }
        popup.menu.add(0, ACTION_COPY_URL, 3, R.string.download_action_copy_url)
        if (task.state == DownloadState.COMPLETED ||
            task.state == DownloadState.PAUSED ||
            task.state == DownloadState.WAITING_NETWORK
        ) {
            popup.menu.add(0, ACTION_REDOWNLOAD, 4, R.string.download_action_redownload)
        }
        popup.menu.add(0, ACTION_DELETE, 5, R.string.download_action_delete)

        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                ACTION_OPEN -> openTask(task)
                ACTION_OPEN_WITH -> openTaskWithChooser(task)
                ACTION_SHARE -> shareTask(task)
                ACTION_PAUSE -> lifecycleScope.launch { coordinator.pauseTask(task.id) }
                ACTION_RESUME -> lifecycleScope.launch { coordinator.resumeTask(task.id) }
                ACTION_COPY_URL -> {
                    val cm = getSystemService(ClipboardManager::class.java)
                    cm?.setPrimaryClip(ClipData.newPlainText("Download URL", task.url))
                    Toast.makeText(this, R.string.download_link_copied_toast, Toast.LENGTH_SHORT).show()
                }
                ACTION_REDOWNLOAD -> lifecycleScope.launch { coordinator.redownloadTask(task.id) }
                ACTION_DELETE -> showDeleteConfirmDialog(listOf(task))
            }
            true
        }
        popup.show()
    }

    private fun openTask(task: DownloadTaskEntity) {
        val opened = DownloadFileOpener.openDownloadedFile(
            context = this,
            fileUriString = task.fileUri,
            fileName = task.name,
            mimeType = task.mimetype
        )
        if (!opened) {
            Toast.makeText(this, R.string.download_open_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun openTaskWithChooser(task: DownloadTaskEntity) {
        val opened = DownloadFileOpener.openWithChooser(
            context = this,
            fileUriString = task.fileUri,
            fileName = task.name,
            mimeType = task.mimetype
        )
        if (!opened) {
            Toast.makeText(this, R.string.download_open_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun shareTask(task: DownloadTaskEntity) {
        val shared = DownloadFileOpener.shareDownloadedFile(
            context = this,
            fileUriString = task.fileUri,
            fileName = task.name,
            mimeType = task.mimetype
        )
        if (!shared) {
            Toast.makeText(this, R.string.download_open_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun toggleSelection(id: Long) {
        if (id in selectedIds) selectedIds.remove(id) else selectedIds.add(id)
        if (selectedIds.isEmpty()) selectionModeActive = false
        updateSelectionChrome()
        adapter.notifyDataSetChanged()
    }

    private fun exitSelectionMode() {
        selectionModeActive = false
        selectedIds.clear()
        updateSelectionChrome()
        adapter.notifyDataSetChanged()
    }

    private fun updateSelectionChrome() {
        val enabled = !selectionModeActive
        val alpha = if (selectionModeActive) DISABLED_ALPHA else 1f
        val modeChanged = selectionModeActive != lastSelectionModeActive

        binding.downloadsCategoryScroll.animate().cancel()
        binding.selectionBar.animate().cancel()
        if (selectionModeActive) {
            binding.downloadsCategoryScroll.visibility = View.GONE
            binding.selectionBar.visibility = View.VISIBLE
            if (modeChanged) {
                binding.selectionBar.alpha = 0f
                binding.selectionBar.animate().alpha(1f).setDuration(SUB_BAR_FADE_MS).start()
            } else {
                binding.selectionBar.alpha = 1f
            }
        } else {
            binding.selectionBar.visibility = View.GONE
            binding.downloadsCategoryScroll.visibility = View.VISIBLE
            if (modeChanged) {
                binding.downloadsCategoryScroll.alpha = 0f
                binding.downloadsCategoryScroll.animate().alpha(1f).setDuration(SUB_BAR_FADE_MS).start()
            } else {
                binding.downloadsCategoryScroll.alpha = 1f
            }
        }
        lastSelectionModeActive = selectionModeActive
        binding.selectionCountText.text = getString(R.string.selection_count, selectedIds.size)

        binding.downloadsSearchToggleButton.isEnabled = enabled
        binding.downloadsSearchToggleButton.alpha = alpha
        binding.downloadsSortButton.isEnabled = enabled
        binding.downloadsSortButton.alpha = alpha
        binding.downloadsMoreButton.isEnabled = enabled
        binding.downloadsMoreButton.alpha = alpha

        binding.downloadsSearchContainer.alpha = alpha
        binding.downloadsSearchInput.isEnabled = enabled
        binding.downloadsSearchClearButton.isEnabled = enabled
        if (selectionModeActive && binding.downloadsSearchInput.hasFocus()) {
            binding.downloadsSearchInput.clearFocus()
            WindowInsetsControllerCompat(window, binding.downloadsSearchInput)
                .hide(WindowInsetsCompat.Type.ime())
        }
    }

    private fun observeState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    selectedCategoryFlow.collect { category ->
                        updateCategoryChipStyles(category)
                    }
                }
                launch {
                    combine(
                        coordinator.tasksFlow,
                        selectedCategoryFlow,
                        searchQueryFlow,
                        sortModeFlow
                    ) { tasks, category, query, sortMode ->
                        allTasksCount = tasks.size
                        val isFiltered = category != DownloadFileCategory.ALL || query.isNotBlank()
                        DownloadListOrganizer.buildList(
                            tasks = tasks,
                            category = category,
                            query = query,
                            sortMode = sortMode
                        ) to isFiltered
                    }.collect { (items, isFiltered) ->
                        if (items.isEmpty()) {
                            scrollToTopPending = false
                            val token = ++animatorRestoreToken
                            binding.downloadsRecyclerView.itemAnimator = null
                            // Keep INVISIBLE (not GONE) so RecyclerView still runs layout and drains pending removals.
                            binding.downloadsRecyclerView.visibility = View.INVISIBLE
                            binding.emptyDownloadsView.visibility = View.VISIBLE
                            val showFiltered = isFiltered && allTasksCount > 0
                            binding.emptyDownloadsTitle.setText(
                                if (showFiltered) R.string.downloads_empty_filtered else R.string.downloads_empty
                            )
                            binding.emptyDownloadsSubtitle.visibility =
                                if (showFiltered) View.GONE else View.VISIBLE
                            isShowingEmpty = true
                            hasRenderedInitialList = true
                            adapter.submitList(emptyList()) {
                                if (isFinishing || isDestroyed) return@submitList
                                binding.downloadsRecyclerView.post {
                                    if (!isFinishing && !isDestroyed && animatorRestoreToken == token) {
                                        binding.downloadsRecyclerView.itemAnimator = listItemAnimator
                                    }
                                }
                            }
                        } else {
                            val shouldScrollTop = scrollToTopPending
                            scrollToTopPending = false
                            val snapReveal = isShowingEmpty ||
                                !hasRenderedInitialList ||
                                binding.downloadsRecyclerView.visibility != View.VISIBLE
                            isShowingEmpty = false
                            hasRenderedInitialList = true
                            if (snapReveal) {
                                val token = ++animatorRestoreToken
                                binding.downloadsRecyclerView.itemAnimator = null
                                adapter.submitList(items) {
                                    if (isFinishing || isDestroyed) return@submitList
                                    if (adapter.currentList.isNotEmpty()) {
                                        if (shouldScrollTop) {
                                            binding.downloadsRecyclerView.scrollToPosition(0)
                                        }
                                        binding.emptyDownloadsView.visibility = View.GONE
                                        binding.downloadsRecyclerView.visibility = View.VISIBLE
                                        binding.downloadsRecyclerView.post {
                                            if (!isFinishing && !isDestroyed && animatorRestoreToken == token) {
                                                binding.downloadsRecyclerView.itemAnimator = listItemAnimator
                                            }
                                        }
                                    }
                                }
                            } else {
                                adapter.submitList(items) {
                                    if (isFinishing || isDestroyed) return@submitList
                                    if (adapter.currentList.isNotEmpty() && shouldScrollTop) {
                                        binding.downloadsRecyclerView.scrollToPosition(0)
                                    }
                                }
                            }
                        }
                    }
                }
                launch {
                    coordinator.speedsFlow.collect { speeds ->
                        latestSpeeds = speeds
                        val list = adapter.currentList
                        for (i in list.indices) {
                            val item = list[i]
                            if (item is DownloadListItem.TaskItem &&
                                item.task.state == DownloadState.RUNNING
                            ) {
                                adapter.notifyItemChanged(i, PAYLOAD_LIVE_META)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun formatMetaText(ctx: Context, task: DownloadTaskEntity): String {
        val safeDownloaded = task.downloadedSize.coerceAtLeast(0L)
        val hasTotal = task.totalSize > 0L
        val sizeSummary = if (hasTotal) {
            "${Formatter.formatShortFileSize(ctx, safeDownloaded)} / ${Formatter.formatShortFileSize(ctx, task.totalSize)}"
        } else {
            Formatter.formatShortFileSize(ctx, safeDownloaded)
        }
        return when (task.state) {
            DownloadState.RUNNING -> {
                val speed = latestSpeeds[task.id] ?: 0L
                if (speed > 0L) {
                    val speedStr = Formatter.formatShortFileSize(ctx, speed)
                    if (hasTotal && task.totalSize > safeDownloaded) {
                        val etaSec = DownloadSpeedTracker.formatEtaSeconds(task.totalSize - safeDownloaded, speed)
                        if (etaSec != null) {
                            ctx.getString(
                                R.string.download_meta_speed_eta,
                                sizeSummary,
                                speedStr,
                                DownloadSpeedTracker.formatEtaLabel(etaSec)
                            )
                        } else {
                            ctx.getString(R.string.download_meta_speed_only, sizeSummary, speedStr)
                        }
                    } else {
                        ctx.getString(R.string.download_meta_speed_only, sizeSummary, speedStr)
                    }
                } else {
                    ctx.getString(R.string.download_meta_unknown_speed, sizeSummary)
                }
            }
            DownloadState.QUEUED -> {
                if (safeDownloaded > 0L) {
                    "$sizeSummary · ${ctx.getString(R.string.download_meta_waiting)}"
                } else {
                    ctx.getString(R.string.download_meta_waiting)
                }
            }
            DownloadState.WAITING_NETWORK -> {
                if (safeDownloaded > 0L) {
                    "$sizeSummary · ${ctx.getString(R.string.download_meta_waiting_network)}"
                } else {
                    ctx.getString(R.string.download_meta_waiting_network)
                }
            }
            DownloadState.PAUSED -> ctx.getString(R.string.download_meta_paused, sizeSummary)
            DownloadState.COMPLETED -> Formatter.formatShortFileSize(
                ctx,
                maxOf(safeDownloaded, task.totalSize).coerceAtLeast(0L)
            )
            DownloadState.FAILED -> {
                val reason = task.errorMessage?.trim().orEmpty()
                if (reason.isNotEmpty()) {
                    ctx.getString(R.string.download_meta_failed, reason)
                } else {
                    ctx.getString(R.string.download_meta_failed_simple)
                }
            }
            else -> ctx.getString(R.string.download_meta_canceled)
        }
    }

    private fun handleRightActionClick(anchor: View, task: DownloadTaskEntity) {
        when (task.state) {
            DownloadState.RUNNING, DownloadState.QUEUED, DownloadState.WAITING_NETWORK -> lifecycleScope.launch {
                coordinator.pauseTask(task.id)
            }
            DownloadState.PAUSED -> lifecycleScope.launch {
                coordinator.resumeTask(task.id)
            }
            DownloadState.FAILED, DownloadState.CANCELED -> lifecycleScope.launch {
                coordinator.redownloadTask(task.id)
            }
            DownloadState.COMPLETED -> showTaskMenu(anchor, task)
        }
    }

    private inner class DownloadListAdapter :
        ListAdapter<DownloadListItem, RecyclerView.ViewHolder>(Diff) {

        override fun getItemViewType(position: Int): Int = when (getItem(position)) {
            is DownloadListItem.DateHeader -> TYPE_DATE_HEADER
            is DownloadListItem.TaskItem -> TYPE_TASK
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return if (viewType == TYPE_DATE_HEADER) {
                DateHeaderHolder(ItemDownloadDateHeaderBinding.inflate(inflater, parent, false))
            } else {
                TaskHolder(ItemDownloadTaskBinding.inflate(inflater, parent, false))
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val item = getItem(position)) {
                is DownloadListItem.DateHeader -> (holder as DateHeaderHolder).bind(item)
                is DownloadListItem.TaskItem -> (holder as TaskHolder).bind(item.task)
            }
        }

        override fun onBindViewHolder(
            holder: RecyclerView.ViewHolder,
            position: Int,
            payloads: MutableList<Any>
        ) {
            if (payloads.contains(PAYLOAD_LIVE_META) && holder is TaskHolder) {
                val item = getItem(position)
                if (item is DownloadListItem.TaskItem) {
                    holder.bindLiveMeta(item.task)
                    return
                }
            }
            super.onBindViewHolder(holder, position, payloads)
        }

        override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
            if (holder is TaskHolder) {
                holder.cancelIconJob()
            }
            super.onViewRecycled(holder)
        }

        inner class DateHeaderHolder(private val headerBinding: ItemDownloadDateHeaderBinding) :
            RecyclerView.ViewHolder(headerBinding.root) {
            fun bind(item: DownloadListItem.DateHeader) {
                headerBinding.dateHeaderText.text = item.label
            }
        }

        inner class TaskHolder(private val itemBinding: ItemDownloadTaskBinding) :
            RecyclerView.ViewHolder(itemBinding.root) {

            private var iconJob: Job? = null
            private var boundTaskId: Long = -1L

            fun cancelIconJob() {
                iconJob?.cancel()
                iconJob = null
            }

            fun bindLiveMeta(task: DownloadTaskEntity) {
                val ctx = itemBinding.root.context
                itemBinding.taskMeta.text = formatMetaText(ctx, task)
                if (task.totalSize > 0L) {
                    itemBinding.taskProgressBar.isIndeterminate = false
                    itemBinding.taskProgressBar.progress =
                        DownloadSpeedTracker.computeProgressPermille(task.downloadedSize, task.totalSize)
                } else {
                    itemBinding.taskProgressBar.isIndeterminate = task.state == DownloadState.RUNNING
                }
            }

            fun bind(task: DownloadTaskEntity) {
                cancelIconJob()
                boundTaskId = task.id

                val ctx = itemBinding.root.context
                val isSelected = task.id in selectedIds
                val primary = ThemeAttrColors.primary(ctx)
                val muted = ContextCompat.getColor(ctx, R.color.md_theme_onSurfaceVariant)
                val errorColor = ContextCompat.getColor(ctx, R.color.md_theme_error)

                itemBinding.rowSelectIcon.visibility = if (selectionModeActive) View.VISIBLE else View.GONE
                itemBinding.rowSelectIcon.setImageResource(
                    if (isSelected) R.drawable.ic_sym_check_circle else R.drawable.ic_sym_radio_button_unchecked
                )
                itemBinding.rowSelectIcon.imageTintList = ColorStateList.valueOf(if (isSelected) primary else muted)
                if (isSelected) {
                    itemBinding.taskRowRoot.setBackgroundColor(ThemeAttrColors.primaryContainer(ctx))
                } else {
                    val outValue = android.util.TypedValue()
                    ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true)
                    itemBinding.taskRowRoot.setBackgroundResource(outValue.resourceId)
                }

                itemBinding.taskName.text = task.name
                itemBinding.taskMeta.text = formatMetaText(ctx, task)
                itemBinding.taskMeta.setTextColor(
                    if (task.state == DownloadState.FAILED) errorColor else muted
                )

                val showProgress = task.state == DownloadState.RUNNING ||
                    task.state == DownloadState.QUEUED ||
                    task.state == DownloadState.WAITING_NETWORK ||
                    task.state == DownloadState.PAUSED
                itemBinding.taskProgressBar.visibility = if (showProgress) View.VISIBLE else View.GONE
                if (showProgress) {
                    if (task.totalSize > 0L) {
                        itemBinding.taskProgressBar.isIndeterminate = false
                        itemBinding.taskProgressBar.progress =
                            DownloadSpeedTracker.computeProgressPermille(task.downloadedSize, task.totalSize)
                    } else {
                        itemBinding.taskProgressBar.isIndeterminate = task.state == DownloadState.RUNNING
                    }
                }

                val actionRes = when (task.state) {
                    DownloadState.RUNNING, DownloadState.QUEUED, DownloadState.WAITING_NETWORK -> R.drawable.ic_sym_pause
                    DownloadState.PAUSED -> R.drawable.ic_sym_play_arrow
                    DownloadState.FAILED, DownloadState.CANCELED -> R.drawable.ic_sym_restart_alt
                    else -> R.drawable.ic_sym_more_vert
                }
                itemBinding.taskActionButton.setImageResource(actionRes)
                itemBinding.taskActionButton.imageTintList = ColorStateList.valueOf(
                    if (task.state == DownloadState.COMPLETED) muted else primary
                )
                itemBinding.taskActionButton.isEnabled = !selectionModeActive
                itemBinding.taskActionButton.alpha = if (selectionModeActive) 0.35f else 1f

                val category = DownloadFileClassifier.classify(task.name, task.mimetype)
                val cachedIcon = DownloadIconLoader.getCached(ctx, task)
                if (cachedIcon != null) {
                    applyLoadedDrawable(cachedIcon)
                } else {
                    applyFallbackIcon(ctx, category)
                    if (task.state == DownloadState.COMPLETED && category == DownloadFileCategory.APK) {
                        iconJob = lifecycleScope.launch {
                            val loaded = DownloadIconLoader.loadIcon(ctx, task) ?: return@launch
                            val livePos = bindingAdapterPosition
                            if (livePos == RecyclerView.NO_POSITION) return@launch
                            val liveItem = getItem(livePos) as? DownloadListItem.TaskItem ?: return@launch
                            if (boundTaskId == task.id && liveItem.task.id == task.id) {
                                applyLoadedDrawable(loaded)
                            }
                        }
                    }
                }

                itemBinding.taskActionButton.setOnClickListener { view ->
                    val pos = bindingAdapterPosition
                    if (pos == RecyclerView.NO_POSITION) return@setOnClickListener
                    val liveTask = (getItem(pos) as? DownloadListItem.TaskItem)?.task ?: return@setOnClickListener
                    handleRightActionClick(view, liveTask)
                }

                itemBinding.taskRowRoot.setOnClickListener {
                    val pos = bindingAdapterPosition
                    if (pos == RecyclerView.NO_POSITION) return@setOnClickListener
                    val liveTask = (getItem(pos) as? DownloadListItem.TaskItem)?.task ?: return@setOnClickListener
                    if (selectionModeActive) {
                        toggleSelection(liveTask.id)
                    } else if (liveTask.state == DownloadState.COMPLETED) {
                        openTask(liveTask)
                    } else {
                        showTaskMenu(itemBinding.taskActionButton, liveTask)
                    }
                }

                itemBinding.taskRowRoot.setOnLongClickListener {
                    val pos = bindingAdapterPosition
                    if (pos == RecyclerView.NO_POSITION) return@setOnLongClickListener false
                    val liveTask = (getItem(pos) as? DownloadListItem.TaskItem)?.task ?: return@setOnLongClickListener false
                    if (!selectionModeActive) selectionModeActive = true
                    toggleSelection(liveTask.id)
                    true
                }
            }

            private fun applyFallbackIcon(ctx: Context, category: DownloadFileCategory) {
                val density = ctx.resources.displayMetrics.density
                val pad = (9 * density).toInt()
                itemBinding.taskIconContainer.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 8f * density
                    setColor(ContextCompat.getColor(ctx, R.color.md_theme_surfaceContainerHigh))
                }
                itemBinding.taskIcon.setPadding(pad, pad, pad, pad)
                itemBinding.taskIcon.scaleType = ImageView.ScaleType.CENTER_INSIDE
                itemBinding.taskIcon.setImageResource(DownloadIconLoader.iconResFor(category))
                itemBinding.taskIcon.imageTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(ctx, R.color.md_theme_onSurfaceVariant)
                )
            }

            private fun applyLoadedDrawable(drawable: Drawable) {
                itemBinding.taskIconContainer.background = null
                itemBinding.taskIcon.setPadding(0, 0, 0, 0)
                itemBinding.taskIcon.scaleType = ImageView.ScaleType.FIT_CENTER
                itemBinding.taskIcon.imageTintList = null
                itemBinding.taskIcon.setImageDrawable(drawable)
            }
        }
    }

    private object Diff : DiffUtil.ItemCallback<DownloadListItem>() {
        override fun areItemsTheSame(oldItem: DownloadListItem, newItem: DownloadListItem): Boolean =
            when {
                oldItem is DownloadListItem.DateHeader && newItem is DownloadListItem.DateHeader ->
                    oldItem.key == newItem.key
                oldItem is DownloadListItem.TaskItem && newItem is DownloadListItem.TaskItem ->
                    oldItem.task.id == newItem.task.id
                else -> false
            }

        override fun areContentsTheSame(oldItem: DownloadListItem, newItem: DownloadListItem): Boolean =
            oldItem == newItem

        override fun getChangePayload(oldItem: DownloadListItem, newItem: DownloadListItem): Any? {
            if (oldItem is DownloadListItem.TaskItem && newItem is DownloadListItem.TaskItem) {
                val a = oldItem.task
                val b = newItem.task
                if (a.id == b.id &&
                    a.state == b.state &&
                    a.name == b.name &&
                    a.url == b.url &&
                    a.mimetype == b.mimetype &&
                    a.fileUri == b.fileUri &&
                    a.errorMessage == b.errorMessage &&
                    a.createdAt == b.createdAt
                ) {
                    return PAYLOAD_LIVE_META
                }
            }
            return null
        }
    }

    companion object {
        private const val TYPE_DATE_HEADER = 0
        private const val TYPE_TASK = 1
        private const val PAYLOAD_LIVE_META = "live_meta"
        private const val DISABLED_ALPHA = 0.38f
        private const val SUB_BAR_FADE_MS = 120L

        private const val KEY_SELECTED_CATEGORY = "selected_category"
        private const val KEY_SORT_MODE = "sort_mode"
        private const val KEY_SEARCH_VISIBLE = "search_visible"
        private const val KEY_SEARCH_QUERY = "search_query"

        private const val GROUP_SORT = 100
        private const val SORT_TIME = 101
        private const val SORT_SIZE = 102
        private const val SORT_NAME = 103

        private const val MENU_NEW_DOWNLOAD = 1
        private const val MENU_DIR = 2
        private const val MENU_PAUSE_ALL = 3
        private const val MENU_RESUME_ALL = 4
        private const val MENU_CLEAR_COMPLETED = 5

        private const val ACTION_OPEN = 10
        private const val ACTION_OPEN_WITH = 11
        private const val ACTION_SHARE = 12
        private const val ACTION_PAUSE = 13
        private const val ACTION_RESUME = 14
        private const val ACTION_COPY_URL = 15
        private const val ACTION_REDOWNLOAD = 16
        private const val ACTION_DELETE = 17

        fun createIntent(context: Context): Intent = Intent(context, DownloadsActivity::class.java)
    }
}
