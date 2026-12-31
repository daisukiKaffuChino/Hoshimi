package io.github.daisukikaffuchino.hoshimi.ai

import android.content.ClipData
import android.content.ClipboardManager
import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.ui.ThemeAttrColors
import io.github.daisukikaffuchino.hoshimi.data.db.entity.AiMessageEntity
import io.github.daisukikaffuchino.hoshimi.databinding.ItemAiMessageBinding
import io.github.daisukikaffuchino.hoshimi.ui.MotionTokens

class AiMessageAdapter : ListAdapter<AiMessageEntity, AiMessageAdapter.MessageHolder>(Diff) {

    private val expandedReasoningIds = HashSet<String>()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MessageHolder {
        val binding = ItemAiMessageBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return MessageHolder(binding)
    }

    override fun onBindViewHolder(holder: MessageHolder, position: Int) {
        holder.bind(getItem(position))
    }

    override fun onViewRecycled(holder: MessageHolder) {
        holder.cancelAnimations()
        super.onViewRecycled(holder)
    }

    inner class MessageHolder(private val binding: ItemAiMessageBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(msg: AiMessageEntity) {
            val ctx = binding.root.context
            val density = ctx.resources.displayMetrics.density
            val isUser = msg.role == "user"

            val cardLp = binding.aiMessageCard.layoutParams as LinearLayout.LayoutParams
            if (isUser) {
                cardLp.marginStart = (40f * density).toInt()
                cardLp.marginEnd = 0
                binding.aiMessageCard.setCardBackgroundColor(ThemeAttrColors.primaryContainer(ctx))
                binding.aiMessageCard.strokeColor = ThemeAttrColors.primary(ctx)
                val onPrimaryContainer = ThemeAttrColors.onPrimaryContainer(ctx)
                binding.aiRoleLabel.text = ctx.getString(R.string.ai_role_user)
                binding.aiRoleLabel.setTextColor(onPrimaryContainer)
                binding.aiCopyButton.imageTintList = ColorStateList.valueOf(onPrimaryContainer)
                binding.aiMessageBody.setTextColor(onPrimaryContainer)
            } else {
                cardLp.marginStart = 0
                cardLp.marginEnd = (20f * density).toInt()
                binding.aiMessageCard.setCardBackgroundColor(
                    ContextCompat.getColor(ctx, R.color.md_theme_surfaceContainerLowest)
                )
                binding.aiMessageCard.strokeColor = ContextCompat.getColor(ctx, R.color.md_theme_outlineVariant)
                binding.aiRoleLabel.text = ctx.getString(R.string.ai_role_assistant)
                binding.aiRoleLabel.setTextColor(ThemeAttrColors.primary(ctx))
                binding.aiCopyButton.imageTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(ctx, R.color.md_theme_onSurfaceVariant)
                )
                binding.aiMessageBody.setTextColor(ContextCompat.getColor(ctx, R.color.md_theme_onSurface))
            }
            binding.aiMessageCard.layoutParams = cardLp

            binding.aiCopyButton.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION) return@setOnClickListener
                val latest = getItem(pos)
                val cm = ctx.getSystemService(ClipboardManager::class.java)
                cm?.setPrimaryClip(ClipData.newPlainText("Hoshimi AI", latest.content))
                Toast.makeText(ctx, R.string.pass_copied_toast, Toast.LENGTH_SHORT).show()
            }

            binding.aiReasoningChevron.animate().cancel()
            val reasoning = msg.reasoning
            if (!reasoning.isNullOrBlank()) {
                val expanded = msg.id in expandedReasoningIds
                binding.aiReasoningToggleRow.visibility = View.VISIBLE
                binding.aiReasoningToggle.setText(
                    if (expanded) R.string.ai_reasoning_expanded else R.string.ai_reasoning_collapsed
                )
                val targetRotation = if (expanded) 180f else 0f
                if (MotionTokens.isReducedMotionEnabled(ctx)) {
                    binding.aiReasoningChevron.rotation = targetRotation
                } else {
                    binding.aiReasoningChevron.animate()
                        .rotation(targetRotation)
                        .setDuration(MotionTokens.DURATION_MICRO)
                        .start()
                }
                binding.aiReasoningBody.visibility = if (expanded) View.VISIBLE else View.GONE
                binding.aiReasoningBody.text = reasoning
                binding.aiReasoningToggleRow.setOnClickListener {
                    val pos = bindingAdapterPosition
                    if (pos == RecyclerView.NO_POSITION) return@setOnClickListener
                    val latestId = getItem(pos).id
                    if (latestId in expandedReasoningIds) {
                        expandedReasoningIds.remove(latestId)
                    } else {
                        expandedReasoningIds.add(latestId)
                    }
                    notifyItemChanged(pos)
                }
            } else {
                binding.aiReasoningToggleRow.setOnClickListener(null)
                binding.aiReasoningToggleRow.visibility = View.GONE
                binding.aiReasoningBody.visibility = View.GONE
            }

            binding.aiMessageBody.text = if (!isUser) {
                val codeBg = ContextCompat.getColor(ctx, R.color.md_theme_surfaceContainerHigh)
                val quoteFg = ContextCompat.getColor(ctx, R.color.md_theme_onSurfaceVariant)
                MarkdownRenderer.render(msg.content.ifEmpty { "…" }, codeBg, quoteFg)
            } else {
                msg.content
            }
        }

        fun cancelAnimations() {
            binding.aiReasoningChevron.animate().cancel()
        }
    }

    private object Diff : DiffUtil.ItemCallback<AiMessageEntity>() {
        override fun areItemsTheSame(oldItem: AiMessageEntity, newItem: AiMessageEntity): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: AiMessageEntity, newItem: AiMessageEntity): Boolean =
            oldItem == newItem
    }
}
