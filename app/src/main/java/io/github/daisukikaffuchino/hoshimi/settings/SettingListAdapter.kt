package io.github.daisukikaffuchino.hoshimi.settings

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.slider.Slider
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.databinding.ItemAboutBrandHeroBinding
import io.github.daisukikaffuchino.hoshimi.databinding.ItemAboutGleaningBinding
import io.github.daisukikaffuchino.hoshimi.databinding.ItemAdblockStatsCardBinding
import io.github.daisukikaffuchino.hoshimi.databinding.ItemSettingActionBinding
import io.github.daisukikaffuchino.hoshimi.databinding.ItemSettingHeaderBinding
import io.github.daisukikaffuchino.hoshimi.databinding.ItemSettingSliderBinding
import io.github.daisukikaffuchino.hoshimi.databinding.ItemSettingSwitchBinding
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogChoices
import io.github.daisukikaffuchino.hoshimi.ui.MotionTokens
import io.github.daisukikaffuchino.hoshimi.ui.ThemeAttrColors
import java.util.WeakHashMap

class SettingListAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private var items: List<SettingRow> = emptyList()
    private var pendingHighlightRowId: String? = null
    private val activeHighlightAnimators = WeakHashMap<View, ValueAnimator>()
    private val activeReducedHighlightRunnables = WeakHashMap<View, Runnable>()
    private val highlightRestoreClickable = WeakHashMap<View, Boolean>()

    val currentList: List<SettingRow>
        get() = items

    override fun getItemCount(): Int = items.size

    private fun getItem(position: Int): SettingRow = items[position]

    private inline fun <reified T : SettingRow> currentRowAt(position: Int): T? {
        if (position == RecyclerView.NO_POSITION || position !in items.indices) return null
        return items[position] as? T
    }

    fun submitList(newList: List<SettingRow>?, commitCallback: (() -> Unit)? = null) {
        val next = newList?.toList() ?: emptyList()
        val old = items
        if (old === next) {
            commitCallback?.invoke()
            return
        }
        val diffResult = DiffUtil.calculateDiff(RowDiffCallback(old, next))
        items = next
        diffResult.dispatchUpdatesTo(this)
        commitCallback?.invoke()
    }

    @SuppressLint("NotifyDataSetChanged")
    fun replaceAllImmediately(newList: List<SettingRow>, onCommitted: (() -> Unit)? = null) {
        cancelAllHighlightAnimations()
        pendingHighlightRowId = null
        items = newList.toList()
        notifyDataSetChanged()
        onCommitted?.invoke()
    }

    fun highlightRow(rowId: String) {
        pendingHighlightRowId = rowId
        val idx = items.indexOfFirst { it.id == rowId }
        if (idx >= 0) notifyItemChanged(idx, PAYLOAD_HIGHLIGHT)
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        cancelHighlightAnimation(holder.itemView)
        super.onViewRecycled(holder)
    }

    private fun cancelHighlightAnimation(view: View) {
        activeHighlightAnimators.remove(view)?.cancel()
        activeReducedHighlightRunnables.remove(view)?.let { view.removeCallbacks(it) }
        highlightRestoreClickable.remove(view)?.let { restoreRowBackground(view, it) }
    }

    private fun cancelAllHighlightAnimations() {
        val animSnapshot = activeHighlightAnimators.values.toList()
        activeHighlightAnimators.clear()
        animSnapshot.forEach { it.cancel() }
        val runnableSnapshot = activeReducedHighlightRunnables.entries.toList()
        activeReducedHighlightRunnables.clear()
        runnableSnapshot.forEach { (view, runnable) -> view.removeCallbacks(runnable) }
        val restoreSnapshot = highlightRestoreClickable.entries.toList()
        highlightRestoreClickable.clear()
        restoreSnapshot.forEach { (view, clickable) -> restoreRowBackground(view, clickable) }
    }

    private fun restoreRowBackground(view: View, clickable: Boolean) {
        if (clickable) {
            val outValue = TypedValue()
            if (view.context.theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true)) {
                view.setBackgroundResource(outValue.resourceId)
            } else {
                view.setBackgroundColor(Color.TRANSPARENT)
            }
        } else {
            view.background = null
        }
    }

    override fun onBindViewHolder(
        holder: RecyclerView.ViewHolder,
        position: Int,
        payloads: MutableList<Any>
    ) {
        if (payloads.contains(PAYLOAD_HIGHLIGHT)) {
            if (pendingHighlightRowId != null && getItem(position).id == pendingHighlightRowId) {
                pendingHighlightRowId = null
                playHighlightAnimation(holder.itemView)
            }
            return
        }
        super.onBindViewHolder(holder, position, payloads)
    }

    override fun getItemViewType(position: Int): Int = when (getItem(position)) {
        is SettingRow.Header -> TYPE_HEADER
        is SettingRow.BrandHeroRow -> TYPE_BRAND_HERO
        is SettingRow.AdBlockStatsRow -> TYPE_ADBLOCK_STATS
        is SettingRow.GleaningRow -> TYPE_GLEANING
        is SettingRow.SwitchRow -> TYPE_SWITCH
        is SettingRow.ActionRow, is SettingRow.SingleChoiceRow -> TYPE_ACTION
        is SettingRow.SliderRow -> TYPE_SLIDER
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_HEADER -> HeaderHolder(ItemSettingHeaderBinding.inflate(inflater, parent, false))
            TYPE_BRAND_HERO -> BrandHeroHolder(ItemAboutBrandHeroBinding.inflate(inflater, parent, false))
            TYPE_ADBLOCK_STATS -> AdBlockStatsHolder(ItemAdblockStatsCardBinding.inflate(inflater, parent, false))
            TYPE_GLEANING -> GleaningHolder(ItemAboutGleaningBinding.inflate(inflater, parent, false))
            TYPE_SWITCH -> SwitchHolder(ItemSettingSwitchBinding.inflate(inflater, parent, false))
            TYPE_SLIDER -> SliderHolder(ItemSettingSliderBinding.inflate(inflater, parent, false))
            else -> ActionHolder(ItemSettingActionBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        cancelHighlightAnimation(holder.itemView)
        val row = getItem(position)
        when (row) {
            is SettingRow.Header -> {
                val prev = if (position > 0) getItem(position - 1) else null
                val showTopDivider = prev != null &&
                    prev !is SettingRow.BrandHeroRow &&
                    prev !is SettingRow.AdBlockStatsRow
                (holder as HeaderHolder).bind(row, showTopDivider)
            }
            is SettingRow.BrandHeroRow -> (holder as BrandHeroHolder).bind(row)
            is SettingRow.AdBlockStatsRow -> (holder as AdBlockStatsHolder).bind(row)
            is SettingRow.GleaningRow -> (holder as GleaningHolder).bind(row)
            is SettingRow.SwitchRow -> (holder as SwitchHolder).bind(row)
            is SettingRow.ActionRow -> (holder as ActionHolder).bindAction(row)
            is SettingRow.SingleChoiceRow -> (holder as ActionHolder).bindSingleChoice(row)
            is SettingRow.SliderRow -> (holder as SliderHolder).bind(row)
        }
        if (pendingHighlightRowId != null && row.id == pendingHighlightRowId) {
            pendingHighlightRowId = null
            playHighlightAnimation(holder.itemView)
        }
    }

    private fun playHighlightAnimation(view: View) {
        cancelHighlightAnimation(view)
        val ctx = view.context
        val highlightColor = ThemeAttrColors.primaryContainer(ctx)
        val wasClickable = view.isClickable
        highlightRestoreClickable[view] = wasClickable

        if (MotionTokens.isReducedMotionEnabled(ctx)) {
            view.setBackgroundColor(highlightColor)
            val runnable = Runnable {
                activeReducedHighlightRunnables.remove(view)
                val clickable = highlightRestoreClickable.remove(view) ?: wasClickable
                restoreRowBackground(view, clickable)
            }
            activeReducedHighlightRunnables[view] = runnable
            view.postDelayed(runnable, 650L)
            return
        }

        val animator = ValueAnimator.ofObject(ArgbEvaluator(), highlightColor, Color.TRANSPARENT).apply {
            duration = 900L
            addUpdateListener { anim ->
                view.setBackgroundColor(anim.animatedValue as Int)
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    activeHighlightAnimators.remove(view)
                    val clickable = highlightRestoreClickable.remove(view) ?: wasClickable
                    restoreRowBackground(view, clickable)
                }

                override fun onAnimationCancel(animation: Animator) {
                    activeHighlightAnimators.remove(view)
                    val clickable = highlightRestoreClickable.remove(view) ?: wasClickable
                    restoreRowBackground(view, clickable)
                }
            })
        }
        activeHighlightAnimators[view] = animator
        animator.start()
    }

    private class HeaderHolder(private val binding: ItemSettingHeaderBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(row: SettingRow.Header, showTopDivider: Boolean) {
            binding.settingHeaderDivider.visibility = if (showTopDivider) View.VISIBLE else View.GONE
            binding.settingHeaderTitle.text = row.title
        }
    }

    private class BrandHeroHolder(private val binding: ItemAboutBrandHeroBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(row: SettingRow.BrandHeroRow) {
            binding.brandHeroTitle.text = row.title
            binding.brandHeroSubtitle.text = row.subtitle
            binding.brandHeroVersion.text = row.versionText
        }
    }

    private class AdBlockStatsHolder(private val binding: ItemAdblockStatsCardBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(row: SettingRow.AdBlockStatsRow) {
            val ctx = binding.root.context
            binding.adblockStatBlockedValue.text = row.totalBlocked.toString()
            binding.adblockStatSavedValue.text = row.savedBytesLabel
            binding.adblockStatNetworkValue.text = row.networkRuleCount.toString()
            binding.adblockStatCosmeticValue.text = row.cosmeticRuleCount.toString()
            binding.adblockStatAllowValue.text = row.exceptionRuleCount.toString()
            binding.adblockStatSessionLabel.text = ctx.getString(
                R.string.adblock_stat_session_format,
                row.sessionBlockedCount
            )
        }
    }

    private inner class GleaningHolder(private val binding: ItemAboutGleaningBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(row: SettingRow.GleaningRow) {
            binding.gleaningContent.text = row.content
            binding.gleaningSource.text = "—— ${row.source}"
            binding.root.setOnClickListener {
                currentRowAt<SettingRow.GleaningRow>(bindingAdapterPosition)?.onClick?.invoke()
            }
        }
    }

    private inner class SwitchHolder(private val binding: ItemSettingSwitchBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(row: SettingRow.SwitchRow) {
            binding.settingTitle.text = row.title
            if (row.summary.isNotEmpty()) {
                binding.settingSummary.visibility = View.VISIBLE
                binding.settingSummary.text = row.summary
            } else {
                binding.settingSummary.visibility = View.GONE
            }
            binding.settingSwitch.setOnCheckedChangeListener(null)
            binding.settingSwitch.isChecked = row.checked
            binding.settingSwitch.isEnabled = row.enabled
            binding.root.alpha = if (row.enabled) 1.0f else 0.42f

            if (row.onRowClick != null) {
                binding.settingSwitch.isClickable = row.enabled
                binding.settingSwitch.isFocusable = row.enabled
                if (row.enabled) {
                    binding.settingSwitch.setOnCheckedChangeListener { _, isChecked ->
                        val latest = currentRowAt<SettingRow.SwitchRow>(bindingAdapterPosition)
                            ?: return@setOnCheckedChangeListener
                        if (latest.enabled) {
                            latest.onToggle(isChecked)
                        }
                    }
                    binding.root.isEnabled = true
                    binding.root.isClickable = true
                    binding.root.isFocusable = true
                    binding.root.setOnClickListener {
                        val latest = currentRowAt<SettingRow.SwitchRow>(bindingAdapterPosition)
                            ?: return@setOnClickListener
                        if (latest.enabled) {
                            latest.onRowClick?.invoke()
                        }
                    }
                } else {
                    binding.root.isEnabled = true
                    binding.root.isClickable = false
                    binding.root.isFocusable = false
                    binding.root.setOnClickListener(null)
                }
            } else {
                binding.settingSwitch.isClickable = false
                binding.settingSwitch.isFocusable = false
                binding.root.isEnabled = row.enabled
                binding.root.isClickable = row.enabled
                binding.root.isFocusable = row.enabled
                if (row.enabled) {
                    binding.root.setOnClickListener {
                        val latest = currentRowAt<SettingRow.SwitchRow>(bindingAdapterPosition)
                            ?: return@setOnClickListener
                        if (!latest.enabled) return@setOnClickListener
                        val next = !binding.settingSwitch.isChecked
                        binding.settingSwitch.isChecked = next
                        latest.onToggle(next)
                    }
                } else {
                    binding.root.setOnClickListener(null)
                }
            }

            if (row.onLongClick != null) {
                binding.root.isLongClickable = true
                binding.root.setOnLongClickListener {
                    val latest = currentRowAt<SettingRow.SwitchRow>(bindingAdapterPosition)
                    val handler = latest?.onLongClick
                    if (handler != null) {
                        handler.invoke()
                        true
                    } else {
                        false
                    }
                }
            } else {
                binding.root.setOnLongClickListener(null)
                binding.root.isLongClickable = false
            }
        }
    }

    private inner class ActionHolder(private val binding: ItemSettingActionBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bindAction(row: SettingRow.ActionRow) {
            val ctx = binding.root.context
            binding.settingTitle.text = row.title
            bindSummary(row.summary, maxLines = row.summaryMaxLines, monospace = row.summaryMonospace)
            if (row.iconRes != null) {
                binding.settingIcon.visibility = View.VISIBLE
                val sizePx = if (row.isAvatarIcon) {
                    (28f * ctx.resources.displayMetrics.density).toInt()
                } else {
                    ctx.resources.getDimensionPixelSize(R.dimen.icon_size_md)
                }
                val lp = binding.settingIcon.layoutParams
                if (lp.width != sizePx || lp.height != sizePx) {
                    lp.width = sizePx
                    lp.height = sizePx
                    binding.settingIcon.layoutParams = lp
                }
                binding.settingIcon.imageTintList = if (row.tintIcon) {
                    ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.md_theme_onSurfaceVariant))
                } else {
                    null
                }
                binding.settingIcon.setImageResource(row.iconRes)
            } else {
                binding.settingIcon.visibility = View.GONE
            }
            if (row.trailingSwatchColor != null) {
                binding.settingColorSwatch.visibility = View.VISIBLE
                val density = ctx.resources.displayMetrics.density
                binding.settingColorSwatch.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(row.trailingSwatchColor)
                    setStroke((1 * density).toInt().coerceAtLeast(1), ContextCompat.getColor(ctx, R.color.md_theme_outlineVariant))
                }
            } else {
                binding.settingColorSwatch.visibility = View.GONE
            }
            binding.settingChevron.visibility = if (row.showChevron) View.VISIBLE else View.GONE
            binding.root.alpha = if (row.enabled) 1.0f else 0.42f

            val interactive = row.clickable && row.enabled
            if (interactive) {
                restoreRippleBackground(binding.root)
                binding.root.isClickable = true
                binding.root.isFocusable = true
                binding.root.setOnClickListener {
                    val latest = currentRowAt<SettingRow.ActionRow>(bindingAdapterPosition)
                    if (latest != null && latest.clickable && latest.enabled) {
                        latest.onClick()
                    }
                }
            } else {
                binding.root.setOnClickListener(null)
                binding.root.isClickable = false
                binding.root.isFocusable = false
                binding.root.background = null
            }
        }

        fun bindSingleChoice(row: SettingRow.SingleChoiceRow) {
            binding.settingTitle.text = row.title
            bindSummary(row.currentLabel, maxLines = 3, monospace = false)
            binding.settingIcon.visibility = View.GONE
            binding.settingColorSwatch.visibility = View.GONE
            binding.settingChevron.visibility = View.GONE
            binding.root.alpha = if (row.enabled) 1.0f else 0.42f
            if (row.enabled) {
                restoreRippleBackground(binding.root)
                binding.root.isClickable = true
                binding.root.isFocusable = true
                binding.root.setOnClickListener {
                    val latest = currentRowAt<SettingRow.SingleChoiceRow>(bindingAdapterPosition)
                    if (latest != null && latest.enabled) {
                        MaterialDialogChoices.showSingleChoice(
                            context = binding.root.context,
                            title = latest.title,
                            options = latest.options,
                            selectedIndex = latest.selectedIndex,
                            onSelected = latest.onSelected
                        )
                    }
                }
            } else {
                binding.root.setOnClickListener(null)
                binding.root.isClickable = false
                binding.root.isFocusable = false
                binding.root.background = null
            }
        }

        private fun restoreRippleBackground(view: View) {
            val outValue = TypedValue()
            if (view.context.theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true)) {
                view.setBackgroundResource(outValue.resourceId)
            }
        }

        private fun bindSummary(summary: String, maxLines: Int, monospace: Boolean) {
            if (summary.isNotEmpty()) {
                binding.settingSummary.visibility = View.VISIBLE
                binding.settingSummary.maxLines = maxLines
                binding.settingSummary.ellipsize =
                    if (maxLines == Int.MAX_VALUE) null else TextUtils.TruncateAt.END
                binding.settingSummary.typeface = if (monospace) Typeface.MONOSPACE else Typeface.DEFAULT
                binding.settingSummary.text = summary
            } else {
                binding.settingSummary.visibility = View.GONE
            }
        }
    }

    private inner class SliderHolder(private val binding: ItemSettingSliderBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(row: SettingRow.SliderRow) {
            binding.settingTitle.text = row.title
            val safeStep = row.step.coerceAtLeast(1)
            val safeMax = maxOf(
                row.min + safeStep,
                row.min + ((row.max - row.min) / safeStep) * safeStep
            )
            val snappedValue = (row.min + ((row.value - row.min + safeStep / 2) / safeStep) * safeStep)
                .coerceIn(row.min, safeMax)

            binding.settingSlider.clearOnChangeListeners()
            binding.settingSlider.clearOnSliderTouchListeners()
            binding.settingSlider.valueFrom = row.min.toFloat()
            binding.settingSlider.valueTo = safeMax.toFloat()
            binding.settingSlider.stepSize = safeStep.toFloat()
            binding.settingSlider.value = snappedValue.toFloat()
            binding.settingSlider.isEnabled = row.enabled
            binding.root.alpha = if (row.enabled) 1.0f else 0.42f
            binding.settingValueLabel.text = "${snappedValue}${row.unitSuffix}"

            if (row.enabled) {
                binding.settingSlider.addOnChangeListener { _, value, _ ->
                    val suffix = currentRowAt<SettingRow.SliderRow>(bindingAdapterPosition)?.unitSuffix.orEmpty()
                    binding.settingValueLabel.text = "${value.toInt()}${suffix}"
                }
                binding.settingSlider.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
                    override fun onStartTrackingTouch(slider: Slider) = Unit
                    override fun onStopTrackingTouch(slider: Slider) {
                        val latest = currentRowAt<SettingRow.SliderRow>(bindingAdapterPosition)
                        if (latest != null && latest.enabled) {
                            latest.onCommitted(slider.value.toInt())
                        }
                    }
                })
            }
        }
    }

    private class RowDiffCallback(
        private val oldList: List<SettingRow>,
        private val newList: List<SettingRow>
    ) : DiffUtil.Callback() {
        override fun getOldListSize(): Int = oldList.size
        override fun getNewListSize(): Int = newList.size
        override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
            oldList[oldItemPosition].id == newList[newItemPosition].id

        override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
            oldList[oldItemPosition] == newList[newItemPosition]
    }

    companion object {
        private const val TYPE_HEADER = 0
        private const val TYPE_SWITCH = 1
        private const val TYPE_ACTION = 2
        private const val TYPE_SLIDER = 3
        private const val TYPE_BRAND_HERO = 4
        private const val TYPE_GLEANING = 5
        private const val TYPE_ADBLOCK_STATS = 6
        private const val PAYLOAD_HIGHLIGHT = "highlight"
    }
}
