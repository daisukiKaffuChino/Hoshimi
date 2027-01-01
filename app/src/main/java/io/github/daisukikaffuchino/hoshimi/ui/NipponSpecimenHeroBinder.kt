package io.github.daisukikaffuchino.hoshimi.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import io.github.daisukikaffuchino.hoshimi.databinding.ViewNipponSpecimenBodyBinding

/**
 * Shared binder for the Nippon traditional color specimen hero card used by both
 * `ThemeColorPickerFragment` and `WelcomeActivity`.
 */
object NipponSpecimenHeroBinder {
    private val barInterpolator = FastOutSlowInInterpolator()

    fun heroForegroundColor(heroBgColor: Int): Int =
        if (ColorUtils.calculateLuminance(heroBgColor) < 0.28) {
            0xFFFAF8F2.toInt()
        } else {
            0xFF1E2430.toInt()
        }

    fun contrastingForeground(bgColor: Int): Int {
        val whiteContrast = ColorUtils.calculateContrast(Color.WHITE, bgColor)
        val inkColor = 0xFF161922.toInt()
        val inkContrast = ColorUtils.calculateContrast(inkColor, bgColor)
        return if (whiteContrast >= inkContrast) Color.WHITE else inkColor
    }

    fun cancelAnimations(binding: ViewNipponSpecimenBodyBinding) {
        listOf(binding.barC, binding.barM, binding.barY, binding.barK).forEach { bar ->
            (bar.tag as? ObjectAnimator)?.cancel()
            bar.tag = null
        }
    }

    fun bind(
        binding: ViewNipponSpecimenBodyBinding,
        color: NipponColor,
        fgColor: Int,
        animateBars: Boolean,
        reducedMotion: Boolean,
        showMiniPreview: Boolean
    ) {
        val fgMuted = ColorUtils.setAlphaComponent(fgColor, 195)
        val trackBg = ColorUtils.setAlphaComponent(fgColor, 58)

        binding.heroRomaji.setTextColor(fgMuted)
        binding.heroDesc.setTextColor(fgColor)
        binding.heroHex.setTextColor(fgMuted)
        binding.heroVerticalRule.setBackgroundColor(fgColor)
        binding.heroVerticalKanji.setTextColor(fgColor)

        listOf(binding.labelC, binding.labelM, binding.labelY, binding.labelK).forEach {
            it.setTextColor(fgMuted)
        }
        listOf(binding.valC, binding.valM, binding.valY, binding.valK).forEach {
            it.setTextColor(fgMuted)
        }
        listOf(binding.barC, binding.barM, binding.barY, binding.barK).forEach {
            it.progressTintList = ColorStateList.valueOf(fgColor)
            it.progressBackgroundTintList = ColorStateList.valueOf(trackBg)
        }

        binding.heroRomaji.text = color.romaji
        binding.heroDesc.text = color.desc
        binding.heroHex.text = color.hexLabel
        binding.heroVerticalKanji.textSize = when {
            color.kanji.length >= 5 -> 20f
            color.kanji.length >= 3 -> 26f
            else -> 34f
        }
        binding.heroVerticalKanji.text = color.verticalKanji()

        setBarValue(binding.barC, binding.valC, color.c, animateBars && !reducedMotion)
        setBarValue(binding.barM, binding.valM, color.m, animateBars && !reducedMotion)
        setBarValue(binding.barY, binding.valY, color.y, animateBars && !reducedMotion)
        setBarValue(binding.barK, binding.valK, color.k, animateBars && !reducedMotion)

        binding.heroMiniPreview.visibility = if (showMiniPreview) View.VISIBLE else View.GONE
    }

    private fun setBarValue(bar: ProgressBar, valueLabel: TextView, target: Int, animate: Boolean) {
        (bar.tag as? ObjectAnimator)?.cancel()
        bar.tag = null
        val clamped = target.coerceIn(0, 100)
        valueLabel.text = clamped.toString()
        if (!animate) {
            bar.progress = clamped
            return
        }
        val animator = ObjectAnimator.ofInt(bar, "progress", bar.progress, clamped).apply {
            duration = 260L
            interpolator = barInterpolator
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (bar.tag === animation) bar.tag = null
                }

                override fun onAnimationCancel(animation: Animator) {
                    if (bar.tag === animation) bar.tag = null
                }
            })
        }
        bar.tag = animator
        animator.start()
    }
}
