package io.github.daisukikaffuchino.hoshimi.search

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.databinding.ItemOmniboxSuggestionBinding

enum class OmniboxSuggestionKind {
    OPEN_TAB,
    BOOKMARK,
    HISTORY,
    SEARCH
}

data class OmniboxSuggestion(
    val id: String,
    val kind: OmniboxSuggestionKind,
    val title: String,
    val subtitle: String,
    val targetUrl: String,
    val fillText: String,
    val tabId: String? = null
)

class OmniboxSuggestionAdapter(
    private val onSelect: (OmniboxSuggestion) -> Unit,
    private val onFill: (OmniboxSuggestion) -> Unit
) : ListAdapter<OmniboxSuggestion, OmniboxSuggestionAdapter.Holder>(Diff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemOmniboxSuggestionBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class Holder(private val binding: ItemOmniboxSuggestionBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: OmniboxSuggestion) {
            val iconRes = when (item.kind) {
                OmniboxSuggestionKind.OPEN_TAB -> R.drawable.ic_sym_open_in_new
                OmniboxSuggestionKind.BOOKMARK -> R.drawable.ic_sym_bookmark
                OmniboxSuggestionKind.HISTORY -> R.drawable.ic_sym_history
                OmniboxSuggestionKind.SEARCH -> R.drawable.ic_sym_search
            }
            binding.omniboxItemIcon.setImageResource(iconRes)
            binding.omniboxItemTitle.text = item.title
            if (item.subtitle.isNotBlank()) {
                binding.omniboxItemSubtitle.visibility = View.VISIBLE
                binding.omniboxItemSubtitle.text = item.subtitle
            } else {
                binding.omniboxItemSubtitle.visibility = View.GONE
            }
            binding.root.setOnClickListener { onSelect(item) }
            binding.omniboxItemFill.setOnClickListener { onFill(item) }
        }
    }

    private object Diff : DiffUtil.ItemCallback<OmniboxSuggestion>() {
        override fun areItemsTheSame(oldItem: OmniboxSuggestion, newItem: OmniboxSuggestion): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: OmniboxSuggestion, newItem: OmniboxSuggestion): Boolean =
            oldItem == newItem
    }
}
