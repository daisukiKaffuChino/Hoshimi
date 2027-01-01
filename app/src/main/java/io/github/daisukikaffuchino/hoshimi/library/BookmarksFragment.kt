package io.github.daisukikaffuchino.hoshimi.library

import android.content.res.ColorStateList
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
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
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogChoices
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogInputs
import io.github.daisukikaffuchino.hoshimi.ui.ThemeAttrColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject

sealed interface BookmarkRow {
    val stableId: String
    val displayTitle: String

    data class FolderRow(val folder: BookmarkFolderEntity, val itemCount: Int) : BookmarkRow {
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

    private var activeFolder: BookmarkFolderEntity? = null
    private val currentFolderId = MutableStateFlow<String?>(null)
    private val searchQuery = MutableStateFlow("")
    private val selectedIds = LinkedHashSet<String>()
    private var selectionModeActive = false
    private var listItemAnimator: SimpleItemAnimator? = null
    private var isShowingEmpty = false
    private var hasRenderedInitialList = false
    private var animatorRestoreToken = 0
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
        updateBreadcrumb()

        adapter = BookmarkRowAdapter(
            faviconCache = faviconCache,
            onRowClick = { row ->
                if (selectionModeActive) {
                    toggleSelection(row.stableId)
                } else {
                    when (row) {
                        is BookmarkRow.FolderRow -> {
                            activeFolder = row.folder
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
            onMoreClick = { row -> showRowActionDialog(row) }
        )
        binding.bookmarksRecyclerView.layoutManager = LinearLayoutManager(requireContext())
        binding.bookmarksRecyclerView.adapter = adapter
        listItemAnimator = DefaultItemAnimator().apply { supportsChangeAnimations = false }
        binding.bookmarksRecyclerView.itemAnimator = listItemAnimator
        binding.bookmarksRecyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (selectionModeActive) return
                val fab = _binding?.bookmarksFab ?: return
                if (dy > 8 && fab.isShown) {
                    fab.hide()
                } else if (dy < -8 && !fab.isShown) {
                    fab.show()
                }
            }
        })

        binding.bookmarksActionBar.setOnClickListener { navigateUpFolder() }
        binding.bookmarksFab.setOnClickListener { anchor ->
            if (activeFolder == null) {
                PopupMenu(requireContext(), anchor).apply {
                    menu.add(0, FAB_ADD_BOOKMARK, 0, R.string.bookmarks_add_item)
                    menu.add(0, FAB_ADD_FOLDER, 1, R.string.bookmarks_add_folder)
                    setOnMenuItemClickListener { item ->
                        when (item.itemId) {
                            FAB_ADD_BOOKMARK -> showBookmarkDialog(null)
                            FAB_ADD_FOLDER -> showAddFolderDialog()
                        }
                        true
                    }
                    show()
                }
            } else {
                showBookmarkDialog(null)
            }
        }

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
        binding.bookmarksRecyclerView.clearOnScrollListeners()
        animatorRestoreToken++
        listItemAnimator = null
        isShowingEmpty = false
        hasRenderedInitialList = false
        _binding = null
        super.onDestroyView()
    }

    fun exitSelectionModeIfActive(): Boolean {
        if (!selectionModeActive) return false
        exitSelectionMode()
        return true
    }

    fun navigateUpFolder(): Boolean {
        if (activeFolder == null) return false
        exitSelectionMode()
        activeFolder = null
        currentFolderId.value = null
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
        val showBreadcrumb = !selectionModeActive && activeFolder != null
        binding.bookmarksActionBar.visibility = if (showBreadcrumb) View.VISIBLE else View.GONE
        binding.bookmarksActionDivider.visibility = if (showBreadcrumb) View.VISIBLE else View.GONE
        binding.selectionCountText.text = getString(R.string.selection_count, selectedIds.size)
        if (selectionModeActive) {
            binding.bookmarksFab.hide()
        } else {
            binding.bookmarksFab.show()
        }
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

                val targetFolderIds = rows.filterIsInstance<BookmarkRow.FolderRow>()
                    .mapTo(HashSet()) { it.folder.id }
                val directItemIds = rows.filterIsInstance<BookmarkRow.ItemRow>()
                    .mapTo(HashSet()) { it.item.id }
                val deletedFolders = allFolders.filter { it.id in targetFolderIds }
                val deletedItems = allItems.filter { it.id in directItemIds || it.folderId in targetFolderIds }

                rows.forEach { row ->
                    when (row) {
                        is BookmarkRow.FolderRow -> bookmarkDao.deleteFolder(row.folder.id)
                        is BookmarkRow.ItemRow -> bookmarkDao.deleteItem(row.item.id)
                    }
                }
                deletedFolders to deletedItems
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

    private fun observeCurrentFolder() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    searchQuery,
                    currentFolderId,
                    bookmarkDao.observeAllFolders(),
                    bookmarkDao.observeAllItems()
                ) { q, folderId, allFolders, allItems ->
                    val countsByFolder = allItems.groupingBy { it.folderId }.eachCount()
                    if (q.isEmpty()) {
                        if (folderId == null) {
                            allFolders.map { BookmarkRow.FolderRow(it, countsByFolder[it.id] ?: 0) } +
                                allItems.filter { it.folderId == null }.map { BookmarkRow.ItemRow(it) }
                        } else {
                            allItems.filter { it.folderId == folderId }.map { BookmarkRow.ItemRow(it) }
                        }
                    } else {
                        val lower = q.lowercase()
                        allFolders.filter { it.title.lowercase().contains(lower) }
                            .map { BookmarkRow.FolderRow(it, countsByFolder[it.id] ?: 0) } +
                            allItems.filter {
                                it.title.lowercase().contains(lower) ||
                                    it.url.lowercase().contains(lower)
                            }.map { BookmarkRow.ItemRow(it) }
                    }
                }.collect { rows ->
                    val b = _binding ?: return@collect
                    if (rows.isEmpty()) {
                        val token = ++animatorRestoreToken
                        b.bookmarksRecyclerView.itemAnimator = null
                        // Keep INVISIBLE (not GONE) so RecyclerView still runs layout and drains pending removals.
                        b.bookmarksRecyclerView.visibility = View.INVISIBLE
                        b.emptyBookmarksView.visibility = View.VISIBLE
                        if (!selectionModeActive && !b.bookmarksFab.isShown) {
                            b.bookmarksFab.show()
                        }
                        isShowingEmpty = true
                        hasRenderedInitialList = true
                        adapter.submitList(emptyList()) {
                            val live = _binding ?: return@submitList
                            live.bookmarksRecyclerView.post {
                                val latest = _binding ?: return@post
                                if (animatorRestoreToken == token) {
                                    latest.bookmarksRecyclerView.itemAnimator = listItemAnimator
                                }
                            }
                        }
                    } else {
                        val snapReveal = isShowingEmpty ||
                            !hasRenderedInitialList ||
                            b.bookmarksRecyclerView.visibility != View.VISIBLE
                        isShowingEmpty = false
                        hasRenderedInitialList = true
                        if (snapReveal) {
                            val token = ++animatorRestoreToken
                            b.bookmarksRecyclerView.itemAnimator = null
                            adapter.submitList(rows) {
                                val live = _binding ?: return@submitList
                                if (adapter.currentList.isNotEmpty()) {
                                    live.emptyBookmarksView.visibility = View.GONE
                                    live.bookmarksRecyclerView.visibility = View.VISIBLE
                                    live.bookmarksRecyclerView.post {
                                        val latest = _binding ?: return@post
                                        if (animatorRestoreToken == token) {
                                            latest.bookmarksRecyclerView.itemAnimator = listItemAnimator
                                        }
                                    }
                                }
                            }
                        } else {
                            adapter.submitList(rows)
                        }
                    }
                }
            }
        }
    }

    private fun updateBreadcrumb() {
        val rootLabel = getString(R.string.bookmarks_root_folder)
        val current = activeFolder
        binding.breadcrumbText.text = if (current == null) rootLabel else "$rootLabel / ${current.title}"
        val showBreadcrumb = !selectionModeActive && current != null
        binding.bookmarksActionBar.visibility = if (showBreadcrumb) View.VISIBLE else View.GONE
        binding.bookmarksActionDivider.visibility = if (showBreadcrumb) View.VISIBLE else View.GONE
        if (!selectionModeActive && !binding.bookmarksFab.isShown) {
            binding.bookmarksFab.show()
        }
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
                    viewLifecycleOwner.lifecycleScope.launch {
                        val duplicate = withContext(Dispatchers.IO) {
                            bookmarkDao.getAllFolders().any { it.title.trim().equals(title, ignoreCase = true) }
                        }
                        if (duplicate) {
                            if (isAdded) {
                                Toast.makeText(ctx, R.string.bookmarks_folder_duplicate_toast, Toast.LENGTH_SHORT).show()
                            }
                            return@launch
                        }
                        val now = System.currentTimeMillis()
                        withContext(Dispatchers.IO) {
                            bookmarkDao.upsertFolder(
                                BookmarkFolderEntity(
                                    id = "fld-${UUID.randomUUID()}",
                                    title = title,
                                    parentFolderId = null,
                                    createdAt = now,
                                    lastUpdatedAt = now
                                )
                            )
                        }
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showRowActionDialog(row: BookmarkRow) {
        when (row) {
            is BookmarkRow.ItemRow -> {
                val options = arrayOf(
                    getString(R.string.bookmark_action_edit),
                    getString(R.string.bookmark_action_move),
                    getString(R.string.bookmark_dialog_delete)
                )
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle(row.displayTitle)
                    .setItems(options) { _, which ->
                        when (which) {
                            0 -> showBookmarkDialog(row.item)
                            1 -> showMoveBookmarkFolderPicker(row.item)
                            2 -> deleteRowsWithUndo(listOf(row))
                        }
                    }
                    .show()
            }
            is BookmarkRow.FolderRow -> {
                val options = arrayOf(
                    getString(R.string.bookmark_action_rename_folder),
                    getString(R.string.bookmark_dialog_delete)
                )
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle(row.displayTitle)
                    .setItems(options) { _, which ->
                        when (which) {
                            0 -> showRenameFolderDialog(row.folder)
                            1 -> deleteRowsWithUndo(listOf(row))
                        }
                    }
                    .show()
            }
        }
    }

    private suspend fun buildFolderOptions(): List<Pair<String?, String>> =
        withContext(Dispatchers.IO) {
            val allFolders = bookmarkDao.getAllFolders().sortedBy { it.title.lowercase() }
            buildList(allFolders.size + 1) {
                add(null to getString(R.string.bookmarks_root_folder))
                allFolders.forEach { folder -> add(folder.id to folder.title) }
            }
        }

    private fun showBookmarkDialog(existing: BookmarkItemEntity?) {
        val ctx = requireContext()
        BookmarkEditorDialog.show(
            context = ctx,
            layoutInflater = layoutInflater,
            scope = viewLifecycleOwner.lifecycleScope,
            bookmarkDao = bookmarkDao,
            existing = existing,
            defaultFolderId = currentFolderId.value,
            titleRes = if (existing == null) R.string.bookmarks_add_item else R.string.bookmark_dialog_edit_title,
            isAlive = { isAdded },
            resolveUrl = NavigationInputResolver::resolveUserInput,
            invalidUrlMessageRes = null,
            savedToastRes = if (existing == null) R.string.menu_bookmark_added else R.string.bookmark_updated_toast,
            onDelete = if (existing != null) {
                { item -> deleteRowsWithUndo(listOf(BookmarkRow.ItemRow(item))) }
            } else {
                null
            }
        )
    }

    private fun showMoveBookmarkFolderPicker(item: BookmarkItemEntity) {
        val ctx = requireContext()
        viewLifecycleOwner.lifecycleScope.launch {
            val folderOptions = buildFolderOptions()
            if (!isAdded) return@launch
            val currentIdx = folderOptions.indexOfFirst { it.first == item.folderId }.coerceAtLeast(0)
            MaterialDialogChoices.showSingleChoice(
                context = ctx,
                title = getString(R.string.bookmark_dialog_choose_folder),
                options = folderOptions.map { it.second },
                selectedIndex = currentIdx,
                onSelected = { idx ->
                    val targetFolderId = folderOptions[idx].first
                    val targetLabel = folderOptions[idx].second.trim().removePrefix("└ ")
                    viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                        bookmarkDao.upsertItem(
                            item.copy(
                                folderId = targetFolderId,
                                lastUpdatedAt = System.currentTimeMillis()
                            )
                        )
                    }
                    Toast.makeText(ctx, getString(R.string.bookmark_moved_toast, targetLabel), Toast.LENGTH_SHORT).show()
                }
            )
        }
    }

    private fun showRenameFolderDialog(folder: BookmarkFolderEntity) {
        val ctx = requireContext()
        val (field, input) = MaterialDialogInputs.createField(
            context = ctx,
            hint = getString(R.string.bookmarks_folder_name_hint),
            initialValue = folder.title
        )
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.bookmark_action_rename_folder)
            .setView(MaterialDialogInputs.createContainer(ctx, field))
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val title = input.text?.toString()?.trim().orEmpty()
                if (title.isNotEmpty()) {
                    viewLifecycleOwner.lifecycleScope.launch {
                        val duplicate = withContext(Dispatchers.IO) {
                            bookmarkDao.getAllFolders().any {
                                it.id != folder.id && it.title.trim().equals(title, ignoreCase = true)
                            }
                        }
                        if (duplicate) {
                            if (isAdded) {
                                Toast.makeText(ctx, R.string.bookmarks_folder_duplicate_toast, Toast.LENGTH_SHORT).show()
                            }
                            return@launch
                        }
                        withContext(Dispatchers.IO) {
                            bookmarkDao.upsertFolder(
                                folder.copy(
                                    title = title,
                                    parentFolderId = null,
                                    lastUpdatedAt = System.currentTimeMillis()
                                )
                            )
                        }
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private inner class BookmarkRowAdapter(
        private val faviconCache: FaviconCache,
        private val onRowClick: (BookmarkRow) -> Unit,
        private val onRowLongClick: (BookmarkRow) -> Unit,
        private val onMoreClick: (BookmarkRow) -> Unit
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
                rowBinding.rowDeleteButton.setImageResource(R.drawable.ic_sym_more_vert)
                rowBinding.rowDeleteButton.contentDescription = getString(R.string.cd_more_actions)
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
                        rowBinding.rowSubtitle.text = if (row.itemCount == 0) {
                            getString(R.string.bookmarks_folder_subtitle_empty)
                        } else {
                            getString(R.string.bookmarks_folder_subtitle_count, row.itemCount)
                        }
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
                            val boundUrl = row.item.url
                            iconJob = viewLifecycleOwner.lifecycleScope.launch {
                                val loaded = faviconCache.getOrLoad(boundUrl)
                                val pos = bindingAdapterPosition
                                if (loaded != null &&
                                    pos != RecyclerView.NO_POSITION &&
                                    (getItem(pos) as? BookmarkRow.ItemRow)?.item?.url == boundUrl
                                ) {
                                    rowBinding.rowIcon.imageTintList = null
                                    rowBinding.rowIcon.setImageBitmap(loaded)
                                }
                            }
                        }
                    }
                }
                rowBinding.rowCard.setOnClickListener {
                    val pos = bindingAdapterPosition
                    if (pos != RecyclerView.NO_POSITION) {
                        onRowClick(getItem(pos))
                    }
                }
                rowBinding.rowCard.setOnLongClickListener {
                    val pos = bindingAdapterPosition
                    if (pos != RecyclerView.NO_POSITION) {
                        onRowLongClick(getItem(pos))
                        true
                    } else {
                        false
                    }
                }
                rowBinding.rowDeleteButton.setOnClickListener {
                    val pos = bindingAdapterPosition
                    if (pos != RecyclerView.NO_POSITION) {
                        onMoreClick(getItem(pos))
                    }
                }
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

    companion object {
        private const val FAB_ADD_BOOKMARK = 1
        private const val FAB_ADD_FOLDER = 2
    }
}
