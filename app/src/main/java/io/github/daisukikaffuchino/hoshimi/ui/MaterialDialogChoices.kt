package io.github.daisukikaffuchino.hoshimi.ui

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.StringRes
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.radiobutton.MaterialRadioButton
import io.github.daisukikaffuchino.hoshimi.R

/**
 * Shared single- and multi-choice dialogs backed by real [MaterialRadioButton] / [MaterialCheckBox]
 * views so indicator circles and checkmarks render consistently under [androidx.fragment.app.FragmentActivity].
 */
object MaterialDialogChoices {

    fun showSingleChoice(
        context: Context,
        @StringRes titleRes: Int,
        options: List<String>,
        selectedIndex: Int,
        @StringRes negativeTextRes: Int = android.R.string.cancel,
        onSelected: (Int) -> Unit
    ) {
        showSingleChoice(
            context = context,
            title = context.getString(titleRes),
            options = options,
            selectedIndex = selectedIndex,
            negativeTextRes = negativeTextRes,
            onSelected = onSelected
        )
    }

    fun showSingleChoice(
        context: Context,
        title: CharSequence,
        options: List<String>,
        selectedIndex: Int,
        @StringRes negativeTextRes: Int = android.R.string.cancel,
        onSelected: (Int) -> Unit
    ) {
        val density = context.resources.displayMetrics.density
        val padTop = (8 * density).toInt()
        val padBottom = (4 * density).toInt()
        val padH = (24 * density).toInt()
        val minRowHeight = (52 * density).toInt()
        val labelStartPad = (12 * density).toInt()

        val listContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, padTop, 0, padBottom)
        }
        val scroll = ScrollView(context).apply {
            addView(listContainer)
        }

        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(title)
            .setView(scroll)
            .setNegativeButton(negativeTextRes, null)
            .create()

        options.forEachIndexed { idx, label ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = minRowHeight
                setPadding(padH, 0, padH, 0)
                isClickable = true
                isFocusable = true
                applySelectableRipple(this)
            }
            val radio = MaterialRadioButton(context).apply {
                isChecked = idx == selectedIndex
                isClickable = false
                isFocusable = false
                minWidth = 0
                minHeight = 0
                minimumWidth = 0
                minimumHeight = 0
            }
            val textView = TextView(context).apply {
                text = label
                setTextAppearance(R.style.TextAppearance_Hoshimi_BodyLarge)
                setPadding(labelStartPad, (10 * density).toInt(), 0, (10 * density).toInt())
            }
            row.addView(
                radio,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
            row.addView(
                textView,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
            row.setOnClickListener {
                radio.isChecked = true
                dialog.dismiss()
                onSelected(idx)
            }
            listContainer.addView(
                row,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
        }

        dialog.show()
    }

    fun showMultiChoice(
        context: Context,
        @StringRes titleRes: Int,
        options: List<String>,
        checked: BooleanArray,
        @StringRes positiveTextRes: Int = android.R.string.ok,
        @StringRes negativeTextRes: Int = android.R.string.cancel,
        onConfirm: (BooleanArray) -> Unit
    ) {
        showMultiChoice(
            context = context,
            title = context.getString(titleRes),
            options = options,
            checked = checked,
            positiveTextRes = positiveTextRes,
            negativeTextRes = negativeTextRes,
            onConfirm = onConfirm
        )
    }

    fun showMultiChoice(
        context: Context,
        title: CharSequence,
        options: List<String>,
        checked: BooleanArray,
        @StringRes positiveTextRes: Int = android.R.string.ok,
        @StringRes negativeTextRes: Int = android.R.string.cancel,
        onConfirm: (BooleanArray) -> Unit
    ) {
        val state = checked.copyOf(options.size)
        val density = context.resources.displayMetrics.density
        val padTop = (8 * density).toInt()
        val padBottom = (4 * density).toInt()
        val padH = (24 * density).toInt()
        val minRowHeight = (52 * density).toInt()
        val labelStartPad = (12 * density).toInt()

        val listContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, padTop, 0, padBottom)
        }
        val scroll = ScrollView(context).apply {
            addView(listContainer)
        }

        options.forEachIndexed { idx, label ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = minRowHeight
                setPadding(padH, 0, padH, 0)
                isClickable = true
                isFocusable = true
                applySelectableRipple(this)
            }
            val checkBox = MaterialCheckBox(context).apply {
                isChecked = state[idx]
                isClickable = false
                isFocusable = false
                minWidth = 0
                minHeight = 0
                minimumWidth = 0
                minimumHeight = 0
            }
            val textView = TextView(context).apply {
                text = label
                setTextAppearance(R.style.TextAppearance_Hoshimi_BodyLarge)
                setPadding(labelStartPad, (10 * density).toInt(), 0, (10 * density).toInt())
            }
            row.addView(
                checkBox,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
            row.addView(
                textView,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
            row.setOnClickListener {
                val next = !state[idx]
                state[idx] = next
                checkBox.isChecked = next
            }
            listContainer.addView(
                row,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
        }

        MaterialAlertDialogBuilder(context)
            .setTitle(title)
            .setView(scroll)
            .setPositiveButton(positiveTextRes) { _, _ -> onConfirm(state) }
            .setNegativeButton(negativeTextRes, null)
            .show()
    }

    private fun applySelectableRipple(view: LinearLayout) {
        val outValue = TypedValue()
        if (view.context.theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true)) {
            view.setBackgroundResource(outValue.resourceId)
        }
    }
}
