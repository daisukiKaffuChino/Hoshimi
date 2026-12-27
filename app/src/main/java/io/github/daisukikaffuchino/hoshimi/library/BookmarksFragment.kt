package io.github.daisukikaffuchino.hoshimi.library

import android.content.res.ColorStateList
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogInputs
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.cache.FaviconCache
import io.github.daisukikaffuchino.hoshimi.data.db.dao.BookmarkDao
import io.github.daisukikaffuchino.hoshimi.data.db.entity.BookmarkFolderEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.BookmarkItemEntity
import io.github.daisukikaffuchino.hoshimi.databinding.FragmentBookmarksBinding
import io.github.daisukikaffuchino.hoshimi.databinding.ItemLibraryRowBinding
import io.github.daisukikaffuchino.hoshimi.routing.NavigationInputResolver
import io.github.daisukikaffuchino.hoshimi.routing.ShellIntents
import io.github.daisukikaffuchino.hoshimi.ui.ThemeAttrColors
import io.github.daisukikaffuchino.hoshimi.ui.SwipeToDeleteHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject

sealed interface BookmarkRow {
    val stableId: String
    val displayTitle: String

    data class FolderRow(val folder: BookmarkFolderEntity) : BookmarkRow {
        override val stableId: String = "folder:${folder.id}"
        override val displayTitle: String get() = folder.title
    }

    data class ItemRow(val item: BookmarkItemEntity) : BookmarkRow {
        override val stableId: String = "item:${item.id}"
        override val displayTitle: String get() = item.title.ifBlank { item.url }
    }
}

@AndroidEntryPoint
class BookmarksFragment : Fragment() {

    @Inject
    lateinit var bookmarkDao: BookmarkDao

    @Inject
    lateinit var faviconCache: FaviconCache

    private var _binding: FragmentBookmarksBinding? = null
    private val binding get() = _binding!!

    private data class FolderCrumb(val id: String?, val title: String)

    private val folderStack = mutableListOf<FolderCrumb>()
    private val currentFolderId = MutableStateFlow<String?>(null)
    private val searchQuery = MutableStateFlow("")
    private val selectedIds = LinkedHashSet<String>()
    private var selectionModeActive = false
    private lateinit var adapter: BookmarkRowAdapter

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentBookmarksBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (folderStack.isEmpty()) {
            folderStack += FolderCrumb(null, getString(R.string.bookmarks_root_folder))
        }
        updateBreadcrumb()

        adapter = BookmarkRowAdapter(
            faviconCache = faviconCache,
            onRowClick = { row ->
                if (selectionModeActive) {
                    toggleSelection(row.stableId)
                } else {
                    when (row) {
                        is BookmarkRow.FolderRow -> {
                            folderStack += FolderCrumb(row.folder.id, row.folder.title)
                            currentFolderId.value = row.folder.id
                            updateBreadcrumb()
                        }
                        is BookmarkRow.ItemRow -> {
                            startActivity(ShellIntents.openUrl(requireContext(), row.item.url, newTab = false, source = "bookmark"))
                            requireActivity().finish()
                        }
                    }
                }
            },
            onRowLongClick = { row ->
                if (!selectionModeActive) {
                    selectionModeActive = true
                }
                toggleSelection(row.stableId)
            },
            onDeleteRow = { row -> deleteRowsWithUndo(listOf(row)) }
        )
        binding.bookmarksRecyclerView.layoutManager = LinearLayoutManager(requireContext())
        binding.bookmarksRecyclerView.adapter = adapter

        SwipeToDeleteHelper.attach(
            recyclerView = binding.bookmarksRecyclerView,
            isEnabled = { !selectionModeActive },
            onSwiped = { pos ->
                if (pos in 0 until adapter.currentList.size) {
                    deleteRowsWithUndo(listOf(adapter.currentList[pos]))
                }
            }
        )

        binding.breadcrumbText.setOnClickListener { navigateUpFolder() }
        binding.addFolderButton.setOnClickListener { showAddFolderDialog() }
        binding.addBookmarkButton.setOnClickListener { showAddBookmarkDialog() }

        binding.bookmarksSearchClearButton.setOnClickListener {
            binding.bookmarksSearchInput.setText("")
        }
        binding.bookmarksSearchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val raw = s?.toString().orEmpty()
                binding.bookmarksSearchClearButton.visibility = if (raw.isEmpty()) View.GONE else View.VISIBLE
                searchQuery.value = raw.trim()
            }

            override fun afterTextChanged(s: Editable?) {}
        })

        binding.selectionCloseButton.setOnClickListener { exitSelectionMode() }
        binding.selectionSelectAllButton.setOnClickListener {
            val allIds = adapter.currentList.map { it.stableId }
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
            val toDelete = adapter.currentList.filter { it.stableId in selectedIds }
            exitSelectionMode()
            if (toDelete.isNotEmpty()) {
                deleteRowsWithUndo(toDelete)
            }
        }

        observeCurrentFolder()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    fun exitSelectionModeIfActive(): Boolean {
        if (!selectionModeActive) return false
        exitSelectionMode()
        return true
    }

    fun navigateUpFolder(): Boolean {
        if (folderStack.size <= 1) return false
        exitSelectionMode()
        folderStack.removeAt(folderStack.lastIndex)
        currentFolderId.value = folderStack.last().id
        updateBreadcrumb()
        return true
    }

    private fun toggleSelection(stableId: String) {
        if (stableId in selectedIds) selectedIds.remove(stableId) else selectedIds.add(stableId)
        if (selectedIds.isEmpty()) {
            selectionModeActive = false
        }
        updateSelectionChrome()
        adapter.notifyDataSetChanged()
    }

    private fun exitSelectionMode() {
        selectionModeActive = false
        selectedIds.clear()
        if (_binding != null) {
            updateSelectionChrome()
            adapter.notifyDataSetChanged()
        }
    }

    private fun updateSelectionChrome() {
        binding.selectionBar.visibility = if (selectionModeActive) View.VISIBLE else View.GONE
        binding.bookmarksSearchContainer.visibility = if (selectionModeActive) View.GONE else View.VISIBLE
        binding.bookmarksActionBar.visibility = if (selectionModeActive) View.GONE else View.VISIBLE
        binding.selectionCountText.text = getString(R.string.selection_count, selectedIds.size)
    }

    private fun deleteRowsWithUndo(rows: List<BookmarkRow>) {
        if (rows.isEmpty()) return
        val appScope = requireActivity().lifecycleScope
        val snackbarAnchor = requireActivity().findViewById<View>(android.R.id.content) ?: binding.root
        val label = if (rows.size == 1) {
            getString(R.string.snackbar_deleted_one, rows.first().displayTitle)
        } else {
            getString(R.string.snackbar_deleted_many, rows.size)
        }

        appScope.launch {
            val (foldersSnapshot, itemsSnapshot) = withContext(Dispatchers.IO) {
                val allFolders = bookmarkDao.getAllFolders()
                val allItems = bookmarkDao.getAllItems()

                val targetFolderIds = HashSet<String>()
                rows.filterIsInstance<BookmarkRow.FolderRow>().forEach { targetFolderIds += it.folder.id }
                // BFS expand nested child folders so Undo restores full subtree cleanly.
                var changed = true
                while (changed) {
                    changed = false
                    for (f in allFolders) {
                        if (f.parentFolderId in targetFolderIds && f.id !in targetFolderIds) {
                            targetFolderIds += f.id
                            changed = true
                        }
                    }
                }

                val directItemIds = rows.filterIsInstance<BookmarkRow.ItemRow>().mapTo(HashSet()) { it.item.id }
                val deletedFolders = allFolders.filter { it.id in targetFolderIds }
                val deletedItems = allItems.filter { it.id in directItemIds || it.folderId in targetFolderIds }

                // Topological order (parents before children) for safe FK re-insertion.
                val orderedFolders = ArrayList<BookmarkFolderEntity>(deletedFolders.size)
                val inserted = HashSet<String>()
                var remaining = deletedFolders
                var guard = 0
                while (remaining.isNotEmpty() && guard < 16) {
                    val next = ArrayList<BookmarkFolderEntity>()
                    for (f in remaining) {
                        val pid = f.parentFolderId
                        if (pid == null || pid in inserted || deletedFolders.none { it.id == pid }) {
                            orderedFolders += f
                            inserted += f.id
                        } else {
                            next += f
                        }
                    }
                    remaining = next
                    guard++
                }

                rows.forEach { row ->
                    when (row) {
                        is BookmarkRow.FolderRow -> bookmarkDao.deleteFolder(row.folder.id)
                        is BookmarkRow.ItemRow -> bookmarkDao.deleteItem(row.item.id)
                    }
                }
                orderedFolders to deletedItems
            }

            Snackbar.make(snackbarAnchor, label, Snackbar.LENGTH_LONG)
                .setAction(R.string.snackbar_undo) {
                    appScope.launch(Dispatchers.IO) {
                        foldersSnapshot.forEach { bookmarkDao.upsertFolder(it) }
                        itemsSnapshot.forEach { bookmarkDao.upsertItem(it) }
                    }
                }
                .show()
        }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun observeCurrentFolder() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(searchQuery, currentFolderId) { q, fid -> q to fid }
                    .flatMapLatest { (q, folderId) ->
                        if (q.isEmpty()) {
                            combine(
                                bookmarkDao.observeFolders(folderId),
                                bookmarkDao.observeItems(folderId)
                            ) { folders, items ->
                                folders.map { BookmarkRow.FolderRow(it) } + items.map { BookmarkRow.ItemRow(it) }
                            }
                        } else {
                            val lower = q.lowercase()
                            combine(
                                bookmarkDao.observeAllFolders(),
                                bookmarkDao.observeAllItems()
                            ) { folders, items ->
                                folders.filter { it.title.lowercase().contains(lower) }
                                    .map { BookmarkRow.FolderRow(it) } +
                                    items.filter {
                                        it.title.lowercase().contains(lower) ||
                                            it.url.lowercase().contains(lower)
                                    }.map { BookmarkRow.ItemRow(it) }
                            }
                        }
                    }.collect { rows ->
                        adapter.submitList(rows)
                        binding.emptyBookmarksView.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
                    }
            }
        }
    }

    private fun updateBreadcrumb() {
        binding.breadcrumbText.text = folderStack.joinToString(" / ") { it.title }
    }

    private fun showAddFolderDialog() {
        val ctx = requireContext()
        val (field, input) = MaterialDialogInputs.createField(
            context = ctx,
            hint = getString(R.string.bookmarks_folder_name_hint)
        )
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.bookmarks_add_folder)
            .setView(MaterialDialogInputs.createContainer(ctx, field))
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val title = input.text?.toString()?.trim().orEmpty()
                if (title.isNotEmpty()) {
                    val parentId = currentFolderId.value
                    val now = System.currentTimeMillis()
                    viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                        bookmarkDao.upsertFolder(
                            BookmarkFolderEntity(
                                id = "fld-${UUID.randomUUID()}",
                                title = title,
                                parentFolderId = parentId,
                                createdAt = now,
                                lastUpdatedAt = now
                            )
                        )
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showAddBookmarkDialog() {
        val ctx = requireContext()
        val (titleField, titleInput) = MaterialDialogInputs.createField(
            context = ctx,
            hint = getString(R.string.bookmarks_title_hint)
        )
        val (urlField, urlInput) = MaterialDialogInputs.createField(
            context = ctx,
            hint = getString(R.string.bookmarks_url_hint),
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI,
            topMarginDp = 12
        )
        val pinHomeCheckbox = MaterialCheckBox(ctx).apply {
            text = getString(R.string.bookmark_dialog_pin_home)
            isChecked = false
            minimumHeight = resources.getDimensionPixelSize(R.dimen.touch_target_min)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (8 * resources.displayMetrics.density).toInt()
            }
        }
        val container = MaterialDialogInputs.createContainer(ctx, titleField, urlField, pinHomeCheckbox)
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.bookmarks_add_item)
            .setView(container)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val rawUrl = urlInput.text?.toString()?.trim().orEmpty()
                if (rawUrl.isNotEmpty()) {
                    val resolvedUrl = NavigationInputResolver.resolveUserInput(rawUrl)
                    val title = titleInput.text?.toString()?.trim().orEmpty().ifEmpty { resolvedUrl }
                    val folderId = currentFolderId.value
                    val pinnedToHome = pinHomeCheckbox.isChecked
                    val now = System.currentTimeMillis()
                    viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                        bookmarkDao.upsertItem(
                            BookmarkItemEntity(
                                id = "bm-${UUID.randomUUID()}",
                                url = resolvedUrl,
                                title = title,
                                folderId = folderId,
                                createdAt = now,
                                lastUpdatedAt = now,
                                pinnedToHome = pinnedToHome
                            )
                        )
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun wrapDialogPadding(view: View): View = LinearLayout(requireContext()).apply {
        val pad = (20 * resources.displayMetrics.density).toInt()
        setPadding(pad, pad / 2, pad, 0)
        addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private inner class BookmarkRowAdapter(
        private val faviconCache: FaviconCache,
        private val onRowClick: (BookmarkRow) -> Unit,
        private val onRowLongClick: (BookmarkRow) -> Unit,
        private val onDeleteRow: (BookmarkRow) -> Unit
    ) : ListAdapter<BookmarkRow, BookmarkRowAdapter.Holder>(Diff) {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
            Holder(ItemLibraryRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(getItem(position))

        override fun onViewRecycled(holder: Holder) {
            holder.cancelIcon()
            super.onViewRecycled(holder)
        }

        inner class Holder(private val rowBinding: ItemLibraryRowBinding) :
            RecyclerView.ViewHolder(rowBinding.root) {
            private var iconJob: Job? = null

            fun bind(row: BookmarkRow) {
                cancelIcon()
                val ctx = rowBinding.root.context
                val isSelected = row.stableId in selectedIds
                val primary = ThemeAttrColors.primary(ctx)
                val muted = ContextCompat.getColor(ctx, R.color.md_theme_onSurfaceVariant)
                val outline = ContextCompat.getColor(ctx, R.color.md_theme_outlineVariant)

                rowBinding.rowSelectIcon.visibility = if (selectionModeActive) View.VISIBLE else View.GONE
                rowBinding.rowSelectIcon.setImageResource(
                    if (isSelected) R.drawable.ic_sym_check_circle else R.drawable.ic_sym_radio_button_unchecked
                )
                rowBinding.rowSelectIcon.imageTintList = ColorStateList.valueOf(if (isSelected) primary else muted)
                rowBinding.rowDeleteButton.visibility = if (selectionModeActive) View.GONE else View.VISIBLE
                rowBinding.rowCard.strokeColor = if (isSelected) primary else outline
                rowBinding.rowCard.setCardBackgroundColor(
                    if (isSelected) ThemeAttrColors.primaryContainer(ctx)
                    else ContextCompat.getColor(ctx, R.color.md_theme_surfaceContainerLowest)
                )

                when (row) {
                    is BookmarkRow.FolderRow -> {
                        rowBinding.rowIcon.imageTintList = ColorStateList.valueOf(primary)
                        rowBinding.rowIcon.setImageResource(R.drawable.ic_sym_folder)
                        rowBinding.rowTitle.text = row.folder.title
                        rowBinding.rowSubtitle.text = getString(R.string.bookmarks_folder_subtitle)
                    }

                    is BookmarkRow.ItemRow -> {
                        rowBinding.rowTitle.text = row.item.title.ifBlank { row.item.url }
                        rowBinding.rowSubtitle.text = row.item.url
                        val cached = faviconCache.getMemory(row.item.url)
                        if (cached != null) {
                            rowBinding.rowIcon.imageTintList = null
                            rowBinding.rowIcon.setImageBitmap(cached)
                        } else {
                            rowBinding.rowIcon.imageTintList = ColorStateList.valueOf(muted)
                            rowBinding.rowIcon.setImageResource(R.drawable.ic_sym_public)
                            iconJob = viewLifecycleOwner.lifecycleScope.launch {
                                val loaded = faviconCache.getOrLoad(row.item.url)
                                if (loaded != null && bindingAdapterPosition != RecyclerView.NO_POSITION) {
                                    rowBinding.rowIcon.imageTintList = null
                                    rowBinding.rowIcon.setImageBitmap(loaded)
                                }
                            }
                        }
                    }
                }
                rowBinding.rowCard.setOnClickListener { onRowClick(row) }
                rowBinding.rowCard.setOnLongClickListener {
                    onRowLongClick(row)
                    true
                }
                rowBinding.rowDeleteButton.setOnClickListener { onDeleteRow(row) }
            }

            fun cancelIcon() {
                iconJob?.cancel()
                iconJob = null
            }
        }
    }

    private object Diff : DiffUtil.ItemCallback<BookmarkRow>() {
        override fun areItemsTheSame(oldItem: BookmarkRow, newItem: BookmarkRow): Boolean =
            oldItem.stableId == newItem.stableId

        override fun areContentsTheSame(oldItem: BookmarkRow, newItem: BookmarkRow): Boolean =
            oldItem == newItem
    }
}
