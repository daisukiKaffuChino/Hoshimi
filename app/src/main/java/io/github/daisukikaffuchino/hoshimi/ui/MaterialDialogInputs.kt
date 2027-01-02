package io.github.daisukikaffuchino.hoshimi.ui

import android.annotation.SuppressLint
import android.content.Context
import android.text.InputType
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import io.github.daisukikaffuchino.hoshimi.R

/**
 * Shared Material 3 OutlinedBox input builders for dialogs across Hoshimi.
 */
object MaterialDialogInputs {

    @SuppressLint("InflateParams")
    fun createField(
        context: Context,
        hint: CharSequence,
        initialValue: String = "",
        inputType: Int = InputType.TYPE_CLASS_TEXT,
        isPassword: Boolean = false,
        topMarginDp: Int = 0,
        singleLine: Boolean = true,
        minLines: Int = 1,
        maxLines: Int = 1
    ): Pair<TextInputLayout, TextInputEditText> {
        val layout = LayoutInflater.from(context)
            .inflate(R.layout.view_dialog_text_input, null, false) as TextInputLayout
        val edit = layout.findViewById<TextInputEditText>(R.id.dialogTextInputEdit)
        layout.hint = hint
        edit.isSingleLine = singleLine
        if (!singleLine) {
            edit.minLines = minLines.coerceAtLeast(2)
            edit.maxLines = maxLines.coerceAtLeast(minLines)
            edit.gravity = Gravity.TOP or Gravity.START
        }
        edit.inputType = if (isPassword) {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        } else {
            inputType
        }
        if (isPassword) {
            layout.endIconMode = TextInputLayout.END_ICON_PASSWORD_TOGGLE
        }
        if (initialValue.isNotEmpty()) {
            edit.setText(initialValue)
            edit.setSelection(initialValue.length)
        }
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        if (topMarginDp > 0) {
            lp.topMargin = (topMarginDp * context.resources.displayMetrics.density).toInt()
        }
        layout.layoutParams = lp
        return layout to edit
    }

    fun createContainer(context: Context, vararg views: View): LinearLayout {
        val density = context.resources.displayMetrics.density
        val padH = (24 * density).toInt()
        val padTop = (12 * density).toInt()
        val padBottom = (4 * density).toInt()
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padH, padTop, padH, padBottom)
            views.forEach { addView(it) }
        }
    }
}
