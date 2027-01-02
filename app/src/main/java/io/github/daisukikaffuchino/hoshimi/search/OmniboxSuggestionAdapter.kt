package io.github.daisukikaffuchino.hoshimi.search

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.databinding.ItemOmniboxSuggestionBinding
import androidx.core.view.isVisible

enum class OmniboxSuggestionKind {
    OPEN_TAB,
    BOOKMARK,
    HISTORY,
    SEARCH_HISTORY,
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
    private val onFill: (OmniboxSuggestion) -> Unit,
    private val onLongPress: (OmniboxSuggestion) -> Unit = {}
) : ListAdapter<OmniboxSuggestion, OmniboxSuggestionAdapter.Holder>(Diff) {

    private var isIncognitoStyle: Boolean = false

    fun setIncognitoStyle(incognito: Boolean) {
        if (isIncognitoStyle == incognito) return
        isIncognitoStyle = incognito
        if (itemCount > 0) {
            notifyItemRangeChanged(0, itemCount)
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemOmniboxSuggestionBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class Holder(private val binding: ItemOmniboxSuggestionBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: OmniboxSuggestion) {
            val ctx = binding.root.context
            val titleColor = ContextCompat.getColor(
                ctx,
                if (isIncognitoStyle) R.color.hoshimi_incognito_fg else R.color.md_theme_onSurface
            )
            val mutedColor = ContextCompat.getColor(
                ctx,
                if (isIncognitoStyle) R.color.hoshimi_incognito_accent else R.color.md_theme_onSurfaceVariant
            )
            val mutedTint = ColorStateList.valueOf(mutedColor)
            val iconRes = when (item.kind) {
                OmniboxSuggestionKind.OPEN_TAB -> R.drawable.ic_sym_open_in_new
                OmniboxSuggestionKind.BOOKMARK -> R.drawable.ic_sym_bookmark
                OmniboxSuggestionKind.HISTORY, OmniboxSuggestionKind.SEARCH_HISTORY -> R.drawable.ic_sym_history
                OmniboxSuggestionKind.SEARCH -> R.drawable.ic_sym_search
            }
            binding.omniboxItemIcon.setImageResource(iconRes)
            binding.omniboxItemIcon.imageTintList = mutedTint
            binding.omniboxItemTitle.setTextColor(titleColor)
            binding.omniboxItemTitle.text = item.title
            binding.omniboxItemFill.imageTintList = mutedTint
            if (item.subtitle.isNotBlank()) {
                binding.omniboxItemSubtitle.isVisible = true
                binding.omniboxItemSubtitle.setTextColor(mutedColor)
                binding.omniboxItemSubtitle.text = item.subtitle
            } else {
                binding.omniboxItemSubtitle.isVisible = false
            }
            binding.root.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    onSelect(getItem(pos))
                }
            }
            binding.root.setOnLongClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    val current = getItem(pos)
                    if (current.kind == OmniboxSuggestionKind.SEARCH_HISTORY) {
                        onLongPress(current)
                        true
                    } else {
                        false
                    }
                } else {
                    false
                }
            }
            binding.omniboxItemFill.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    onFill(getItem(pos))
                }
            }
        }
    }

    private object Diff : DiffUtil.ItemCallback<OmniboxSuggestion>() {
        override fun areItemsTheSame(oldItem: OmniboxSuggestion, newItem: OmniboxSuggestion): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: OmniboxSuggestion, newItem: OmniboxSuggestion): Boolean =
            oldItem == newItem
    }
}
