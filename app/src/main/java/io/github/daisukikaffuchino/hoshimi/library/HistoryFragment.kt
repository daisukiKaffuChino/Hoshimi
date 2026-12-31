package io.github.daisukikaffuchino.hoshimi.library

import android.content.res.ColorStateList
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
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
import io.github.daisukikaffuchino.hoshimi.data.db.dao.HistoryDao
import io.github.daisukikaffuchino.hoshimi.data.db.entity.HistoryEntity
import io.github.daisukikaffuchino.hoshimi.databinding.FragmentHistoryBinding
import io.github.daisukikaffuchino.hoshimi.databinding.ItemLibraryRowBinding
import io.github.daisukikaffuchino.hoshimi.databinding.ItemSettingHeaderBinding
import io.github.daisukikaffuchino.hoshimi.routing.ShellIntents
import io.github.daisukikaffuchino.hoshimi.ui.ThemeAttrColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@AndroidEntryPoint
class HistoryFragment : Fragment() {

    @Inject
    lateinit var historyDao: HistoryDao

    @Inject
    lateinit var faviconCache: FaviconCache

    private var _binding: FragmentHistoryBinding? = null
    private val binding get() = _binding!!

    private val searchQuery = MutableStateFlow("")
    private val selectedIds = LinkedHashSet<Long>()
    private var selectionModeActive = false
    private var listItemAnimator: SimpleItemAnimator? = null
    private var isShowingEmpty = false
    private var hasRenderedInitialList = false
    private var animatorRestoreToken = 0
    private lateinit var adapter: HistoryAdapter

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHistoryBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        adapter = HistoryAdapter(
            faviconCache = faviconCache,
            onRowClick = { item ->
                if (selectionModeActive) {
                    toggleSelection(item.id)
                } else {
                    startActivity(ShellIntents.openUrl(requireContext(), item.url, newTab = false, source = "history"))
                    requireActivity().finish()
                }
            },
            onRowLongClick = { item ->
                if (!selectionModeActive) selectionModeActive = true
                toggleSelection(item.id)
            },
            onDelete = { item -> deleteItemsWithUndo(listOf(item)) }
        )
        binding.historyRecyclerView.layoutManager = LinearLayoutManager(requireContext())
        binding.historyRecyclerView.adapter = adapter
        listItemAnimator = DefaultItemAnimator().apply { supportsChangeAnimations = false }
        binding.historyRecyclerView.itemAnimator = listItemAnimator

        binding.historySearchClearButton.setOnClickListener {
            binding.historySearchInput.setText("")
        }

        binding.historySearchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val raw = s?.toString().orEmpty()
                binding.historySearchClearButton.visibility = if (raw.isEmpty()) View.GONE else View.VISIBLE
                searchQuery.value = raw.trim()
            }

            override fun afterTextChanged(s: Editable?) {}
        })

        if (savedInstanceState == null) {
            val initialQuery = arguments?.getString(ARG_INITIAL_QUERY)?.trim().orEmpty()
            if (initialQuery.isNotEmpty()) {
                binding.historySearchInput.setText(initialQuery)
                binding.historySearchInput.setSelection(initialQuery.length)
            }
        }

        binding.clearHistoryButton.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.history_clear_all)
                .setMessage(R.string.history_clear_confirm)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                        historyDao.clearAll()
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }

        binding.selectionCloseButton.setOnClickListener { exitSelectionMode() }
        binding.selectionSelectAllButton.setOnClickListener {
            val allIds = adapter.currentList.filterIsInstance<HistoryListItem.Entry>().map { it.entity.id }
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
            val toDelete = adapter.currentList
                .filterIsInstance<HistoryListItem.Entry>()
                .map { it.entity }
                .filter { it.id in selectedIds }
            exitSelectionMode()
            if (toDelete.isNotEmpty()) {
                deleteItemsWithUndo(toDelete)
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(historyDao.observeRecent(300), searchQuery) { list, q ->
                    if (q.isEmpty()) {
                        list
                    } else {
                        val lower = q.lowercase()
                        list.filter {
                            it.title.lowercase().contains(lower) || it.url.lowercase().contains(lower)
                        }
                    }
                }.collect { filtered ->
                    val b = _binding ?: return@collect
                    val items = HistoryTimeBucketer.group(filtered)
                    if (items.isEmpty()) {
                        val token = ++animatorRestoreToken
                        b.historyRecyclerView.itemAnimator = null
                        // Keep INVISIBLE (not GONE) so RecyclerView still runs layout and drains pending removals.
                        b.historyRecyclerView.visibility = View.INVISIBLE
                        b.emptyHistoryView.visibility = View.VISIBLE
                        isShowingEmpty = true
                        hasRenderedInitialList = true
                        adapter.submitList(emptyList()) {
                            val live = _binding ?: return@submitList
                            live.historyRecyclerView.post {
                                val latest = _binding ?: return@post
                                if (animatorRestoreToken == token) {
                                    latest.historyRecyclerView.itemAnimator = listItemAnimator
                                }
                            }
                        }
                    } else {
                        val snapReveal = isShowingEmpty ||
                            !hasRenderedInitialList ||
                            b.historyRecyclerView.visibility != View.VISIBLE
                        isShowingEmpty = false
                        hasRenderedInitialList = true
                        if (snapReveal) {
                            val token = ++animatorRestoreToken
                            b.historyRecyclerView.itemAnimator = null
                            adapter.submitList(items) {
                                val live = _binding ?: return@submitList
                                if (adapter.currentList.isNotEmpty()) {
                                    live.emptyHistoryView.visibility = View.GONE
                                    live.historyRecyclerView.visibility = View.VISIBLE
                                    live.historyRecyclerView.post {
                                        val latest = _binding ?: return@post
                                        if (animatorRestoreToken == token) {
                                            latest.historyRecyclerView.itemAnimator = listItemAnimator
                                        }
                                    }
                                }
                            }
                        } else {
                            adapter.submitList(items)
                        }
                    }
                }
            }
        }
    }

    override fun onDestroyView() {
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

    private fun toggleSelection(id: Long) {
        if (id in selectedIds) selectedIds.remove(id) else selectedIds.add(id)
        if (selectedIds.isEmpty()) selectionModeActive = false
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
        binding.historyActionBar.visibility = if (selectionModeActive) View.GONE else View.VISIBLE
        binding.selectionCountText.text = getString(R.string.selection_count, selectedIds.size)
    }

    private fun deleteItemsWithUndo(items: List<HistoryEntity>) {
        if (items.isEmpty()) return
        val appScope = requireActivity().lifecycleScope
        val snackbarAnchor = requireActivity().findViewById<View>(android.R.id.content) ?: binding.root
        val label = if (items.size == 1) {
            getString(R.string.snackbar_deleted_one, items.first().title.ifBlank { items.first().url })
        } else {
            getString(R.string.snackbar_deleted_many, items.size)
        }

        appScope.launch {
            withContext(Dispatchers.IO) {
                items.forEach { historyDao.deleteById(it.id) }
            }
            Snackbar.make(snackbarAnchor, label, Snackbar.LENGTH_LONG)
                .setAction(R.string.snackbar_undo) {
                    appScope.launch(Dispatchers.IO) {
                        items.forEach { historyDao.upsertVisit(it.url, it.title, it.updatedAt) }
                    }
                }
                .show()
        }
    }

    private inner class HistoryAdapter(
        private val faviconCache: FaviconCache,
        private val onRowClick: (HistoryEntity) -> Unit,
        private val onRowLongClick: (HistoryEntity) -> Unit,
        private val onDelete: (HistoryEntity) -> Unit
    ) : ListAdapter<HistoryListItem, RecyclerView.ViewHolder>(Diff) {

        override fun getItemViewType(position: Int): Int = when (getItem(position)) {
            is HistoryListItem.SectionHeader -> TYPE_HEADER
            is HistoryListItem.Entry -> TYPE_ENTRY
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return when (viewType) {
                TYPE_HEADER -> HeaderHolder(ItemSettingHeaderBinding.inflate(inflater, parent, false))
                else -> EntryHolder(ItemLibraryRowBinding.inflate(inflater, parent, false))
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val item = getItem(position)) {
                is HistoryListItem.SectionHeader -> (holder as HeaderHolder).bind(item.bucket)
                is HistoryListItem.Entry -> (holder as EntryHolder).bind(item.entity)
            }
        }

        override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
            if (holder is EntryHolder) {
                holder.cancelIcon()
            }
            super.onViewRecycled(holder)
        }

        inner class HeaderHolder(private val headerBinding: ItemSettingHeaderBinding) :
            RecyclerView.ViewHolder(headerBinding.root) {
            fun bind(bucket: HistoryTimeBucket) {
                val resId = when (bucket) {
                    HistoryTimeBucket.WITHIN_1_DAY -> R.string.history_bucket_1_day
                    HistoryTimeBucket.WITHIN_7_DAYS -> R.string.history_bucket_7_days
                    HistoryTimeBucket.WITHIN_30_DAYS -> R.string.history_bucket_30_days
                    HistoryTimeBucket.OLDER -> R.string.history_bucket_older
                }
                headerBinding.settingHeaderTitle.setText(resId)
            }
        }

        inner class EntryHolder(private val rowBinding: ItemLibraryRowBinding) :
            RecyclerView.ViewHolder(rowBinding.root) {
            private var iconJob: Job? = null

            fun bind(item: HistoryEntity) {
                cancelIcon()
                val ctx = rowBinding.root.context
                val isSelected = item.id in selectedIds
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

                rowBinding.rowTitle.text = item.title.ifBlank { item.url }
                rowBinding.rowSubtitle.text = item.url
                val cached = faviconCache.getMemory(item.url)
                if (cached != null) {
                    rowBinding.rowIcon.imageTintList = null
                    rowBinding.rowIcon.setImageBitmap(cached)
                } else {
                    rowBinding.rowIcon.imageTintList = ColorStateList.valueOf(muted)
                    rowBinding.rowIcon.setImageResource(R.drawable.ic_sym_public)
                    val boundUrl = item.url
                    iconJob = viewLifecycleOwner.lifecycleScope.launch {
                        val loaded = faviconCache.getOrLoad(boundUrl)
                        val pos = bindingAdapterPosition
                        if (loaded != null &&
                            pos != RecyclerView.NO_POSITION &&
                            (getItem(pos) as? HistoryListItem.Entry)?.entity?.url == boundUrl
                        ) {
                            rowBinding.rowIcon.imageTintList = null
                            rowBinding.rowIcon.setImageBitmap(loaded)
                        }
                    }
                }
                rowBinding.rowCard.setOnClickListener {
                    val pos = bindingAdapterPosition
                    val entry = if (pos != RecyclerView.NO_POSITION) {
                        (getItem(pos) as? HistoryListItem.Entry)?.entity
                    } else null
                    if (entry != null) onRowClick(entry)
                }
                rowBinding.rowCard.setOnLongClickListener {
                    val pos = bindingAdapterPosition
                    val entry = if (pos != RecyclerView.NO_POSITION) {
                        (getItem(pos) as? HistoryListItem.Entry)?.entity
                    } else null
                    if (entry != null) {
                        onRowLongClick(entry)
                        true
                    } else {
                        false
                    }
                }
                rowBinding.rowDeleteButton.setOnClickListener {
                    val pos = bindingAdapterPosition
                    val entry = if (pos != RecyclerView.NO_POSITION) {
                        (getItem(pos) as? HistoryListItem.Entry)?.entity
                    } else null
                    if (entry != null) onDelete(entry)
                }
            }

            fun cancelIcon() {
                iconJob?.cancel()
                iconJob = null
            }
        }
    }

    private object Diff : DiffUtil.ItemCallback<HistoryListItem>() {
        override fun areItemsTheSame(oldItem: HistoryListItem, newItem: HistoryListItem): Boolean =
            when {
                oldItem is HistoryListItem.SectionHeader && newItem is HistoryListItem.SectionHeader ->
                    oldItem.bucket == newItem.bucket
                oldItem is HistoryListItem.Entry && newItem is HistoryListItem.Entry ->
                    oldItem.entity.id == newItem.entity.id
                else -> false
            }

        override fun areContentsTheSame(oldItem: HistoryListItem, newItem: HistoryListItem): Boolean =
            oldItem == newItem
    }

    companion object {
        private const val TYPE_HEADER = 0
        private const val TYPE_ENTRY = 1
        private const val ARG_INITIAL_QUERY = "arg_initial_query"

        fun newInstance(initialQuery: String? = null): HistoryFragment =
            HistoryFragment().apply {
                if (!initialQuery.isNullOrBlank()) {
                    arguments = Bundle().apply { putString(ARG_INITIAL_QUERY, initialQuery) }
                }
            }
    }
}
