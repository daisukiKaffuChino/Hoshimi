package io.github.daisukikaffuchino.hoshimi.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import io.github.daisukikaffuchino.hoshimi.R

/**
 * Reusable Material 3 swipe-to-delete helper drawing a rounded `errorContainer` background
 * and a `delete` Material Symbols Rounded icon behind the swiped card.
 */
object SwipeToDeleteHelper {

    fun attach(
        recyclerView: RecyclerView,
        isEnabled: () -> Boolean,
        canSwipePosition: (position: Int) -> Boolean = { true },
        onSwiped: (position: Int) -> Unit
    ): ItemTouchHelper {
        val ctx = recyclerView.context
        val density = ctx.resources.displayMetrics.density
        val cornerRadius = ctx.resources.getDimension(R.dimen.radius_md)
        val iconSize = (24f * density).toInt()
        val iconMargin = (20f * density).toInt()
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(ctx, R.color.md_theme_errorContainer)
        }
        val deleteIcon = ContextCompat.getDrawable(ctx, R.drawable.ic_sym_delete)?.mutate()?.apply {
            setTint(ContextCompat.getColor(ctx, R.color.md_theme_onErrorContainer))
        }
        val bgRect = RectF()

        val callback = object : ItemTouchHelper.SimpleCallback(
            0,
            ItemTouchHelper.START or ItemTouchHelper.END
        ) {
            override fun getSwipeDirs(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder
            ): Int {
                val pos = viewHolder.bindingAdapterPosition
                return if (isEnabled() && pos != RecyclerView.NO_POSITION && canSwipePosition(pos)) {
                    super.getSwipeDirs(recyclerView, viewHolder)
                } else {
                    0
                }
            }

            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean = false

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                val pos = viewHolder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    onSwiped(pos)
                }
            }

            override fun onChildDraw(
                c: Canvas,
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                dX: Float,
                dY: Float,
                actionState: Int,
                isCurrentlyActive: Boolean
            ) {
                val itemView = viewHolder.itemView
                if (actionState == ItemTouchHelper.ACTION_STATE_SWIPE && dX != 0f) {
                    bgRect.set(
                        itemView.left.toFloat(),
                        itemView.top.toFloat(),
                        itemView.right.toFloat(),
                        itemView.bottom.toFloat()
                    )
                    c.drawRoundRect(bgRect, cornerRadius, cornerRadius, bgPaint)

                    deleteIcon?.let { icon ->
                        val iconTop = itemView.top + (itemView.height - iconSize) / 2
                        val iconBottom = iconTop + iconSize
                        if (dX > 0f) {
                            val left = itemView.left + iconMargin
                            icon.setBounds(left, iconTop, left + iconSize, iconBottom)
                        } else {
                            val right = itemView.right - iconMargin
                            icon.setBounds(right - iconSize, iconTop, right, iconBottom)
                        }
                        icon.draw(c)
                    }
                }
                super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
            }
        }
        return ItemTouchHelper(callback).also { it.attachToRecyclerView(recyclerView) }
    }
}
