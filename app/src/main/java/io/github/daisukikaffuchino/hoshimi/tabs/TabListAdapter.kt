package io.github.daisukikaffuchino.hoshimi.tabs

import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.cache.FaviconCache
import io.github.daisukikaffuchino.hoshimi.databinding.ItemTabBinding
import io.github.daisukikaffuchino.hoshimi.internal.InternalPageRoutes
import io.github.daisukikaffuchino.hoshimi.ui.ThemeAttrColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

data class TabRowItem(
    val record: TabRecord,
    val isActive: Boolean,
    val thumbnailVersion: Long = 0L
)

class TabListAdapter(
    private val faviconCache: FaviconCache,
    private val thumbnailProvider: (String) -> Bitmap?,
    private val uiScope: CoroutineScope,
    private val onSelectTab: (String) -> Unit,
    private val onCloseTab: (String) -> Unit,
    private val onUnlockTab: (String) -> Unit = {},
    private val onLongPressTab: (View, TabRecord) -> Unit = { _, _ -> }
) : ListAdapter<TabRowItem, TabListAdapter.TabViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TabViewHolder {
        val binding = ItemTabBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return TabViewHolder(binding)
    }

    override fun onBindViewHolder(holder: TabViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    override fun onViewRecycled(holder: TabViewHolder) {
        holder.cancelIconJob()
        super.onViewRecycled(holder)
    }

    inner class TabViewHolder(
        private val binding: ItemTabBinding
    ) : RecyclerView.ViewHolder(binding.root) {
        private var iconJob: Job? = null

        fun bind(item: TabRowItem) {
            val ctx = binding.root.context
            val record = item.record
            val displayUrl = InternalPageRoutes.toDisplayUrl(record.url)
            val isIncognito = record.isIncognito
            val strokePxActive = (2f * ctx.resources.displayMetrics.density).toInt()
            val strokePxIdle = (1f * ctx.resources.displayMetrics.density).toInt()

            if (isIncognito) {
                val bg = ContextCompat.getColor(ctx, R.color.hoshimi_incognito_bg)
                val headerBg = ContextCompat.getColor(ctx, R.color.hoshimi_incognito_surface_container)
                val fg = ContextCompat.getColor(ctx, R.color.hoshimi_incognito_fg)
                val accent = ContextCompat.getColor(ctx, R.color.hoshimi_incognito_accent)
                val divider = ContextCompat.getColor(ctx, R.color.hoshimi_incognito_surface_container)
                binding.tabCard.setCardBackgroundColor(bg)
                binding.tabCard.strokeColor = if (item.isActive) accent else divider
                binding.tabCard.strokeWidth = if (item.isActive) strokePxActive else strokePxIdle
                binding.tabCardHeader.setBackgroundColor(headerBg)
                binding.tabCardDivider.setBackgroundColor(accent)
                binding.tabCardDivider.alpha = if (item.isActive) 0.6f else 0.2f
                binding.tabTitle.setTextColor(fg)
                binding.tabCloseButton.imageTintList = ColorStateList.valueOf(fg)
                binding.tabPlaceholderIcon.setImageResource(R.drawable.ic_incognito)
                binding.tabPlaceholderIcon.imageTintList = ColorStateList.valueOf(accent)
                binding.tabSubtitle.setTextColor(fg)
                binding.tabSubtitle.alpha = 0.72f
            } else {
                val bg = ContextCompat.getColor(ctx, R.color.md_theme_surfaceContainerLowest)
                val headerBg = if (item.isActive) {
                    ThemeAttrColors.primaryContainer(ctx)
                } else {
                    ContextCompat.getColor(ctx, R.color.md_theme_surfaceContainerHigh)
                }
                val headerFg = if (item.isActive) {
                    ThemeAttrColors.onPrimaryContainer(ctx)
                } else {
                    ContextCompat.getColor(ctx, R.color.md_theme_onSurface)
                }
                val strokeColor = if (item.isActive) {
                    ThemeAttrColors.primary(ctx)
                } else {
                    ContextCompat.getColor(ctx, R.color.md_theme_outlineVariant)
                }
                val muted = ContextCompat.getColor(ctx, R.color.md_theme_onSurfaceVariant)
                binding.tabCard.setCardBackgroundColor(bg)
                binding.tabCard.strokeColor = strokeColor
                binding.tabCard.strokeWidth = if (item.isActive) strokePxActive else strokePxIdle
                binding.tabCardHeader.setBackgroundColor(headerBg)
                binding.tabCardDivider.setBackgroundColor(strokeColor)
                binding.tabCardDivider.alpha = if (item.isActive) 0.4f else 0.7f
                binding.tabTitle.setTextColor(headerFg)
                binding.tabCloseButton.imageTintList = ColorStateList.valueOf(headerFg)
                binding.tabPlaceholderIcon.setImageResource(R.drawable.ic_sym_public)
                binding.tabPlaceholderIcon.imageTintList = ColorStateList.valueOf(muted)
                binding.tabSubtitle.setTextColor(muted)
                binding.tabSubtitle.alpha = 1.0f
            }

            binding.tabTitle.text = record.title.ifBlank {
                displayUrl.ifBlank { ctx.getString(R.string.tab_home_title) }
            }
            binding.tabSubtitle.text = displayUrl.ifBlank { InternalPageRoutes.VIRTUAL_HOME }

            val thumb = thumbnailProvider(record.id)
            if (thumb != null && !thumb.isRecycled) {
                binding.tabThumbnail.setImageBitmap(thumb)
                binding.tabThumbnail.visibility = View.VISIBLE
                binding.tabThumbnailPlaceholder.visibility = View.GONE
            } else {
                binding.tabThumbnail.setImageDrawable(null)
                binding.tabThumbnail.visibility = View.GONE
                binding.tabThumbnailPlaceholder.visibility = View.VISIBLE
            }

            val badges = mutableListOf<String>()
            if (isIncognito) badges += ctx.getString(R.string.tab_badge_incognito)
            if (record.isFrozen) badges += ctx.getString(R.string.tab_badge_frozen)
            val isLocked = record.isPinned && !isIncognito
            if (isLocked) {
                binding.tabCloseButton.setImageResource(R.drawable.ic_sym_lock)
                binding.tabCloseButton.imageTintList = ColorStateList.valueOf(ThemeAttrColors.toggleAccent(ctx))
                binding.tabCloseButton.contentDescription = ctx.getString(R.string.cd_tab_locked)
                binding.tabCloseButton.isLongClickable = true
                binding.tabCloseButton.setOnLongClickListener { v ->
                    val pos = bindingAdapterPosition
                    if (pos != RecyclerView.NO_POSITION) {
                        v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                        onUnlockTab(getItem(pos).record.id)
                        true
                    } else {
                        false
                    }
                }
            } else {
                binding.tabCloseButton.setImageResource(R.drawable.ic_sym_close)
                binding.tabCloseButton.contentDescription = ctx.getString(R.string.cd_close_tab)
                binding.tabCloseButton.setOnLongClickListener(null)
                binding.tabCloseButton.isLongClickable = false
            }
            if (badges.isNotEmpty()) {
                binding.tabBadge.visibility = View.VISIBLE
                binding.tabBadge.text = badges.joinToString("  ")
                if (isIncognito) {
                    binding.tabBadge.setBackgroundResource(R.drawable.bg_tab_count_incognito)
                    binding.tabBadge.setTextColor(ContextCompat.getColor(ctx, R.color.hoshimi_incognito_accent))
                } else {
                    binding.tabBadge.setBackgroundResource(R.drawable.bg_tab_card)
                    binding.tabBadge.setTextColor(ContextCompat.getColor(ctx, R.color.md_theme_onSurfaceVariant))
                }
            } else {
                binding.tabBadge.visibility = View.GONE
            }

            cancelIconJob()
            val cachedIcon = if (!isIncognito) faviconCache.getMemory(record.url) else null
            if (cachedIcon != null) {
                binding.tabFavicon.imageTintList = null
                binding.tabFavicon.setImageBitmap(cachedIcon)
            } else {
                binding.tabFavicon.setImageResource(
                    if (isIncognito) R.drawable.ic_incognito
                    else if (InternalPageRoutes.isInternalUrl(record.url)) R.drawable.ic_sym_home
                    else R.drawable.ic_sym_public
                )
                val iconTintColor = when {
                    isIncognito -> ContextCompat.getColor(ctx, R.color.hoshimi_incognito_accent)
                    item.isActive -> ThemeAttrColors.onPrimaryContainer(ctx)
                    else -> ContextCompat.getColor(ctx, R.color.md_theme_onSurfaceVariant)
                }
                binding.tabFavicon.imageTintList = ColorStateList.valueOf(iconTintColor)

                if (!isIncognito && !InternalPageRoutes.isInternalUrl(record.url) && record.url.isNotBlank()) {
                    val boundUrl = record.url
                    iconJob = uiScope.launch {
                        val loaded = faviconCache.getOrLoad(boundUrl)
                        val pos = bindingAdapterPosition
                        if (loaded != null && pos != RecyclerView.NO_POSITION && getItem(pos).record.url == boundUrl) {
                            binding.tabFavicon.imageTintList = null
                            binding.tabFavicon.setImageBitmap(loaded)
                        }
                    }
                }
            }

            binding.tabCard.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    onSelectTab(getItem(pos).record.id)
                }
            }
            binding.tabCard.setOnLongClickListener { v ->
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    onLongPressTab(v, getItem(pos).record)
                    true
                } else {
                    false
                }
            }
            binding.tabCloseButton.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    onCloseTab(getItem(pos).record.id)
                }
            }
        }

        fun cancelIconJob() {
            iconJob?.cancel()
            iconJob = null
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<TabRowItem>() {
        override fun areItemsTheSame(oldItem: TabRowItem, newItem: TabRowItem): Boolean =
            oldItem.record.id == newItem.record.id

        override fun areContentsTheSame(oldItem: TabRowItem, newItem: TabRowItem): Boolean =
            oldItem == newItem
    }
}
