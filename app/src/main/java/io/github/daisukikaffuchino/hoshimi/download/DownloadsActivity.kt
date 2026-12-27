package io.github.daisukikaffuchino.hoshimi.download

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.BaseTransientBottomBar
import com.google.android.material.snackbar.Snackbar
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.data.db.entity.DownloadTaskEntity
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import io.github.daisukikaffuchino.hoshimi.databinding.ActivityDownloadsBinding
import io.github.daisukikaffuchino.hoshimi.ui.SafeSystemLaunch.launchSafely
import io.github.daisukikaffuchino.hoshimi.databinding.ItemDownloadTaskBinding
import io.github.daisukikaffuchino.hoshimi.ui.SwipeToDeleteHelper
import io.github.daisukikaffuchino.hoshimi.ui.ThemeAttrColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Downloads manager Activity driven strictly by Room `tasks` [kotlinx.coroutines.flow.Flow] (SSOT).
 * Supports swipe-to-delete with deferred-commit Undo Snackbar and multi-select batch deletion.
 */
@AndroidEntryPoint
class DownloadsActivity : FragmentActivity() {

    @Inject
    lateinit var coordinator: DownloadCoordinator

    @Inject
    lateinit var preferences: BrowserPreferences

    private lateinit var binding: ActivityDownloadsBinding
    private lateinit var adapter: DownloadTaskAdapter

    private val pendingDeletionTasks = LinkedHashMap<Long, DownloadTaskEntity>()
    private val pendingDeletionIds = MutableStateFlow<Set<Long>>(emptySet())
    private val selectedIds = LinkedHashSet<Long>()
    private var selectionModeActive = false
    private val commitScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityDownloadsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupInsets()
        syncSystemBars()
        setupUi()
        setupBackDispatcher()
        observeRoomSsot()
    }

    override fun onDestroy() {
        // Flush any deferred deletions that were still waiting for a Snackbar timeout.
        if (pendingDeletionTasks.isNotEmpty()) {
            val remaining = pendingDeletionTasks.values.toList()
            pendingDeletionTasks.clear()
            val appScope = (applicationContext as? io.github.daisukikaffuchino.hoshimi.HoshimiApplication)?.appScope
                ?: commitScope
            appScope.launch(Dispatchers.IO) {
                remaining.forEach { task ->
                    coordinator.deleteTask(task.id, deleteFile = task.state != DownloadState.COMPLETED)
                }
            }
        }
        super.onDestroy()
    }

    private fun setupInsets() {
        val baseHeaderTop = binding.downloadsHeader.paddingTop
        val baseListLeft = binding.downloadsRecyclerView.paddingLeft
        val baseListRight = binding.downloadsRecyclerView.paddingRight
        val baseListBottom = binding.downloadsRecyclerView.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.downloadsRoot) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            binding.downloadsHeader.setPadding(
                binding.downloadsHeader.paddingLeft,
                baseHeaderTop + bars.top,
                binding.downloadsHeader.paddingRight,
                binding.downloadsHeader.paddingBottom
            )
            binding.downloadsRecyclerView.setPadding(
                baseListLeft + bars.left,
                binding.downloadsRecyclerView.paddingTop,
                baseListRight + bars.right,
                baseListBottom + bars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(binding.downloadsRoot)
    }

    private fun syncSystemBars() {
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !isDark
        controller.isAppearanceLightNavigationBars = !isDark
    }

    private fun setupBackDispatcher() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (selectionModeActive) {
                    exitSelectionMode()
                } else {
                    finish()
                }
            }
        })
    }

    private fun setupUi() {
        binding.downloadsBackButton.setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        binding.chooseSafDirButton.setOnClickListener {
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

        binding.selectionCloseButton.setOnClickListener { exitSelectionMode() }
        binding.selectionSelectAllButton.setOnClickListener {
            val allIds = adapter.currentList.map { it.id }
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
            val toDelete = adapter.currentList.filter { it.id in selectedIds }
            exitSelectionMode()
            if (toDelete.isNotEmpty()) {
                deleteTasksWithUndo(toDelete)
            }
        }

        adapter = DownloadTaskAdapter(
            onCardClick = { task ->
                if (selectionModeActive) {
                    toggleSelection(task.id)
                } else if (task.state == DownloadState.COMPLETED) {
                    handlePrimaryAction(task)
                }
            },
            onCardLongClick = { task ->
                if (!selectionModeActive) selectionModeActive = true
                toggleSelection(task.id)
            },
            onPrimaryAction = { task -> handlePrimaryAction(task) },
            onDelete = { task -> deleteTasksWithUndo(listOf(task)) }
        )
        binding.downloadsRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.downloadsRecyclerView.adapter = adapter

        SwipeToDeleteHelper.attach(
            recyclerView = binding.downloadsRecyclerView,
            isEnabled = { !selectionModeActive },
            onSwiped = { pos ->
                if (pos in 0 until adapter.currentList.size) {
                    deleteTasksWithUndo(listOf(adapter.currentList[pos]))
                }
            }
        )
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
        binding.selectionBar.visibility = if (selectionModeActive) View.VISIBLE else View.GONE
        binding.selectionCountText.text = getString(R.string.selection_count, selectedIds.size)
    }

    private fun deleteTasksWithUndo(tasks: List<DownloadTaskEntity>) {
        if (tasks.isEmpty()) return
        val ids = tasks.map { it.id }.toSet()
        tasks.forEach { pendingDeletionTasks[it.id] = it }
        pendingDeletionIds.value = pendingDeletionTasks.keys.toSet()

        val label = if (tasks.size == 1) {
            getString(R.string.snackbar_deleted_one, tasks.first().name)
        } else {
            getString(R.string.snackbar_deleted_many, tasks.size)
        }

        var undone = false
        Snackbar.make(binding.downloadsRoot, label, Snackbar.LENGTH_LONG)
            .setAction(R.string.snackbar_undo) {
                undone = true
                ids.forEach { pendingDeletionTasks.remove(it) }
                pendingDeletionIds.value = pendingDeletionTasks.keys.toSet()
            }
            .addCallback(object : BaseTransientBottomBar.BaseCallback<Snackbar>() {
                override fun onDismissed(transientBottomBar: Snackbar?, event: Int) {
                    if (undone || event == DISMISS_EVENT_ACTION) return
                    val commitTasks = ids.mapNotNull { pendingDeletionTasks.remove(it) }
                    pendingDeletionIds.value = pendingDeletionTasks.keys.toSet()
                    if (commitTasks.isNotEmpty()) {
                        commitScope.launch {
                            commitTasks.forEach { task ->
                                coordinator.deleteTask(task.id, deleteFile = task.state != DownloadState.COMPLETED)
                            }
                        }
                    }
                }
            })
            .show()
    }

    private fun observeRoomSsot() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(coordinator.tasksFlow, pendingDeletionIds) { tasks, hiddenIds ->
                        if (hiddenIds.isEmpty()) tasks else tasks.filter { it.id !in hiddenIds }
                    }.collect { visibleTasks ->
                        adapter.submitList(visibleTasks)
                        binding.emptyDownloadsView.visibility =
                            if (visibleTasks.isEmpty()) View.VISIBLE else View.GONE
                    }
                }
                launch {
                    preferences.settingsFlow.collect { snapshot ->
                        binding.downloadDirSummary.text = if (snapshot.downloadTreeUri.isBlank()) {
                            getString(R.string.downloads_dir_mediastore_label)
                        } else {
                            getString(R.string.downloads_dir_saf_label, snapshot.downloadTreeUri)
                        }
                    }
                }
            }
        }
    }

    private fun handlePrimaryAction(task: DownloadTaskEntity) {
        when (task.state) {
            DownloadState.RUNNING, DownloadState.QUEUED -> {
                lifecycleScope.launch { coordinator.pauseTask(task.id) }
            }

            DownloadState.PAUSED -> {
                lifecycleScope.launch { coordinator.resumeTask(task.id) }
            }

            DownloadState.FAILED, DownloadState.CANCELED -> {
                lifecycleScope.launch { coordinator.redownloadTask(task.id) }
            }

            DownloadState.COMPLETED -> {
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
        }
    }

    private inner class DownloadTaskAdapter(
        private val onCardClick: (DownloadTaskEntity) -> Unit,
        private val onCardLongClick: (DownloadTaskEntity) -> Unit,
        private val onPrimaryAction: (DownloadTaskEntity) -> Unit,
        private val onDelete: (DownloadTaskEntity) -> Unit
    ) : ListAdapter<DownloadTaskEntity, DownloadTaskAdapter.Holder>(Diff) {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
            Holder(ItemDownloadTaskBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(getItem(position))

        inner class Holder(private val itemBinding: ItemDownloadTaskBinding) :
            RecyclerView.ViewHolder(itemBinding.root) {

            fun bind(task: DownloadTaskEntity) {
                val ctx = itemBinding.root.context
                val isSelected = task.id in selectedIds
                val primary = ThemeAttrColors.primary(ctx)
                val muted = ContextCompat.getColor(ctx, R.color.md_theme_onSurfaceVariant)
                val outline = ContextCompat.getColor(ctx, R.color.md_theme_outlineVariant)

                itemBinding.rowSelectIcon.visibility = if (selectionModeActive) View.VISIBLE else View.GONE
                itemBinding.rowSelectIcon.setImageResource(
                    if (isSelected) R.drawable.ic_sym_check_circle else R.drawable.ic_sym_radio_button_unchecked
                )
                itemBinding.rowSelectIcon.imageTintList = ColorStateList.valueOf(if (isSelected) primary else muted)
                itemBinding.taskCard.strokeColor = if (isSelected) primary else outline
                itemBinding.taskCard.setCardBackgroundColor(
                    if (isSelected) ThemeAttrColors.primaryContainer(ctx)
                    else ContextCompat.getColor(ctx, R.color.md_theme_surfaceContainerLowest)
                )

                itemBinding.taskName.text = task.name
                itemBinding.taskStateBadge.text = stateLabel(ctx, task.state)
                itemBinding.taskStateBadge.setTextColor(
                    when (task.state) {
                        DownloadState.COMPLETED -> ContextCompat.getColor(ctx, R.color.md_theme_tertiary)
                        DownloadState.FAILED -> ContextCompat.getColor(ctx, R.color.md_theme_error)
                        else -> primary
                    }
                )

                val downloadedStr = Formatter.formatShortFileSize(ctx, task.downloadedSize.coerceAtLeast(0L))
                val totalStr = if (task.totalSize > 0L) {
                    Formatter.formatShortFileSize(ctx, task.totalSize)
                } else {
                    "?"
                }
                itemBinding.taskMeta.text = if (!task.errorMessage.isNullOrBlank() && task.state == DownloadState.FAILED) {
                    "$downloadedStr / $totalStr · ${task.errorMessage}"
                } else {
                    "$downloadedStr / $totalStr"
                }

                val showProgress = task.state == DownloadState.RUNNING ||
                    task.state == DownloadState.QUEUED ||
                    task.state == DownloadState.PAUSED
                itemBinding.taskProgressBar.visibility = if (showProgress) View.VISIBLE else View.GONE
                if (showProgress) {
                    if (task.totalSize > 0L) {
                        itemBinding.taskProgressBar.isIndeterminate = false
                        itemBinding.taskProgressBar.progress =
                            ((task.downloadedSize * 100L) / task.totalSize).toInt().coerceIn(0, 100)
                    } else {
                        itemBinding.taskProgressBar.isIndeterminate = task.state == DownloadState.RUNNING
                    }
                }

                itemBinding.taskPrimaryAction.text = primaryActionLabel(ctx, task.state)
                itemBinding.taskPrimaryAction.isEnabled = !selectionModeActive
                itemBinding.taskDeleteAction.isEnabled = !selectionModeActive
                itemBinding.taskPrimaryAction.setOnClickListener { onPrimaryAction(task) }
                itemBinding.taskDeleteAction.setOnClickListener { onDelete(task) }
                itemBinding.taskCard.setOnClickListener { onCardClick(task) }
                itemBinding.taskCard.setOnLongClickListener {
                    onCardLongClick(task)
                    true
                }
            }
        }
    }

    private fun stateLabel(ctx: Context, state: Int): String = when (state) {
        DownloadState.QUEUED -> ctx.getString(R.string.download_state_queued)
        DownloadState.RUNNING -> ctx.getString(R.string.download_state_running)
        DownloadState.PAUSED -> ctx.getString(R.string.download_state_paused)
        DownloadState.COMPLETED -> ctx.getString(R.string.download_state_completed)
        DownloadState.FAILED -> ctx.getString(R.string.download_state_failed)
        else -> ctx.getString(R.string.download_state_canceled)
    }

    private fun primaryActionLabel(ctx: Context, state: Int): String = when (state) {
        DownloadState.RUNNING, DownloadState.QUEUED -> ctx.getString(R.string.download_action_pause)
        DownloadState.PAUSED -> ctx.getString(R.string.download_action_resume)
        DownloadState.COMPLETED -> ctx.getString(R.string.download_action_open)
        else -> ctx.getString(R.string.download_action_retry)
    }

    private object Diff : DiffUtil.ItemCallback<DownloadTaskEntity>() {
        override fun areItemsTheSame(oldItem: DownloadTaskEntity, newItem: DownloadTaskEntity): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: DownloadTaskEntity, newItem: DownloadTaskEntity): Boolean =
            oldItem == newItem
    }

    companion object {
        fun createIntent(context: Context): Intent = Intent(context, DownloadsActivity::class.java)
    }
}
