package io.github.daisukikaffuchino.hoshimi.settings

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.data.prefs.BrowserPreferences
import io.github.daisukikaffuchino.hoshimi.databinding.FragmentThemeColorPickerBinding
import io.github.daisukikaffuchino.hoshimi.databinding.ItemNipponSpecimenBinding
import io.github.daisukikaffuchino.hoshimi.events.BrowserEventBus
import io.github.daisukikaffuchino.hoshimi.events.BrowserTransientEvent
import io.github.daisukikaffuchino.hoshimi.ui.MotionTokens
import io.github.daisukikaffuchino.hoshimi.ui.NipponColor
import io.github.daisukikaffuchino.hoshimi.ui.NipponSpecimenHeroBinder
import io.github.daisukikaffuchino.hoshimi.ui.NipponThemeColors
import io.github.daisukikaffuchino.hoshimi.ui.syncEdgeToEdgeSystemBars
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Full-screen Japanese editorial specimen picker (色見本) hosted inside [SettingsActivity].
 * Features a live color hero stage with vertical Kanji typography, CMYK hairline bars,
 * mini Hoshimi preview bar, and 3+12 dye-paper specimen swatches.
 */
@AndroidEntryPoint
class ThemeColorPickerFragment : Fragment() {

    @Inject
    lateinit var preferences: BrowserPreferences

    @Inject
    lateinit var eventBus: BrowserEventBus

    private var _binding: FragmentThemeColorPickerBinding? = null
    private val binding: FragmentThemeColorPickerBinding get() = _binding!!
    private lateinit var savedColorId: String
    private lateinit var selectedColor: NipponColor
    private var currentHeroBg: Int = 0
    private var heroAnimator: ValueAnimator? = null
    private val cardBindings = HashMap<String, ItemNipponSpecimenBinding>()
    private var isNight: Boolean = false
    private var isApplyingColor: Boolean = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentThemeColorPickerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()
        isNight = NipponThemeColors.isNightMode(ctx)
        savedColorId = NipponThemeColors.getCachedId(ctx)
        val restoredId = savedInstanceState?.getString(STATE_SELECTED_COLOR_ID)
        selectedColor = NipponThemeColors.byId(restoredId ?: savedColorId)
        currentHeroBg = heroSurfaceColor(selectedColor)
        isApplyingColor = false

        setupRoundedSheet()
        setupInsets()
        buildSwatchGrids()
        applySpecimen(selectedColor, animate = false)

        binding.pickerBackButton.setOnClickListener {
            (activity as? SettingsHostNavigator)?.navigateBackFromFragment()
                ?: activity?.onBackPressedDispatcher?.onBackPressed()
        }
        binding.applyColorButton.setOnClickListener {
            if (isApplyingColor) return@setOnClickListener
            if (selectedColor.id == savedColorId) {
                (activity as? SettingsHostNavigator)?.navigateBackFromFragment()
                    ?: activity?.onBackPressedDispatcher?.onBackPressed()
                return@setOnClickListener
            }
            val hostActivity = activity ?: return@setOnClickListener
            isApplyingColor = true
            binding.applyColorButton.isEnabled = false
            val chosenId = selectedColor.id
            NipponThemeColors.saveCachedId(hostActivity, chosenId)
            hostActivity.lifecycleScope.launch {
                withContext(Dispatchers.IO) {
                    preferences.setThemeColorId(chosenId)
                }
                eventBus.emit(BrowserTransientEvent.GlobalSettingsUpdated)
                if (!hostActivity.isFinishing && !hostActivity.isDestroyed) {
                    val navigator = hostActivity as? SettingsHostNavigator
                    if (navigator != null) {
                        navigator.onThemeColorApplied()
                    } else {
                        hostActivity.recreate()
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::selectedColor.isInitialized) {
            syncHeroSystemBars(heroSurfaceColor(selectedColor))
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::selectedColor.isInitialized) {
            outState.putString(STATE_SELECTED_COLOR_ID, selectedColor.id)
        }
    }

    override fun onDestroyView() {
        heroAnimator?.cancel()
        heroAnimator = null
        _binding?.let { NipponSpecimenHeroBinder.cancelAnimations(it.specimenBody) }
        cardBindings.clear()
        _binding = null
        super.onDestroyView()
    }

    private fun setupRoundedSheet() {
        val ctx = requireContext()
        val density = resources.displayMetrics.density
        val sheetBg = ContextCompat.getColor(ctx, R.color.md_theme_surface)
        binding.swatchSheet.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(sheetBg)
            cornerRadii = floatArrayOf(
                24f * density, 24f * density,
                24f * density, 24f * density,
                0f, 0f, 0f, 0f
            )
        }
    }

    private fun setupInsets() {
        val baseHeaderPadH = binding.pickerHeader.paddingLeft
        val baseApplyBottom = binding.applyBar.paddingBottom
        val density = resources.displayMetrics.density
        ViewCompat.setOnApplyWindowInsetsListener(binding.pickerRoot) { _, insets ->
            val currentBinding = _binding ?: return@setOnApplyWindowInsetsListener insets
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            currentBinding.pickerHeader.setPadding(
                baseHeaderPadH + bars.left,
                bars.top + (6 * density).toInt(),
                baseHeaderPadH + bars.right,
                0
            )
            currentBinding.applyBar.setPadding(
                currentBinding.applyBar.paddingLeft,
                currentBinding.applyBar.paddingTop,
                currentBinding.applyBar.paddingRight,
                baseApplyBottom + bars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(binding.pickerRoot)
    }

    private fun buildSwatchGrids() {
        populateGrid(binding.washiSwatchGrid, NipponThemeColors.brandInks)
        populateGrid(binding.nipponSwatchGrid, NipponThemeColors.traditionalColors)
    }

    private fun populateGrid(grid: GridLayout, colors: List<NipponColor>) {
        val density = resources.displayMetrics.density
        val gap = (8 * density).toInt()
        val thirdGap = (gap / 2f).toInt()

        colors.forEachIndexed { index, color ->
            val item = ItemNipponSpecimenBinding.inflate(layoutInflater, grid, false)
            cardBindings[color.id] = item
            val bandColor = color.specimenBandForNightMode(isNight)
            item.specimenColorBand.setBackgroundColor(bandColor)
            val isDarkBand = ColorUtils.calculateLuminance(bandColor) < 0.28
            item.specimenCheck.imageTintList = ColorStateList.valueOf(
                if (isDarkBand) 0xFFFAF8F2.toInt() else 0xFF1E2430.toInt()
            )
            item.specimenKanji.textSize = if (color.kanji.length >= 5) 13f else 15f
            item.specimenKanji.text = color.kanji
            item.specimenHex.text = color.hexLabel

            val col = index % 3
            val lp = GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED),
                GridLayout.spec(col, 1f)
            ).apply {
                width = 0
                height = GridLayout.LayoutParams.WRAP_CONTENT
                setMargins(
                    if (col == 0) 0 else thirdGap,
                    0,
                    if (col == 2) 0 else thirdGap,
                    gap
                )
            }
            item.root.layoutParams = lp
            item.root.setOnClickListener {
                if (selectedColor.id != color.id) {
                    selectedColor = color
                    applySpecimen(color, animate = true)
                }
            }
            grid.addView(item.root)
        }
    }

    private fun syncHeroSystemBars(heroBg: Int) {
        val fg = NipponSpecimenHeroBinder.heroForegroundColor(heroBg)
        val isDarkHero = fg == 0xFFFAF8F2.toInt()
        activity?.syncEdgeToEdgeSystemBars(
            lightStatusBars = !isDarkHero,
            lightNavigationBars = !isNight
        )
    }

    private fun applySpecimen(color: NipponColor, animate: Boolean) {
        val ctx = context ?: return
        val targetBg = heroSurfaceColor(color)
        val fg = NipponSpecimenHeroBinder.heroForegroundColor(targetBg)
        val density = resources.displayMetrics.density

        syncHeroSystemBars(targetBg)

        // Animate hero backdrop & apply button tint
        heroAnimator?.cancel()
        if (!animate || MotionTokens.isReducedMotionEnabled(ctx)) {
            currentHeroBg = targetBg
            binding.pickerRoot.setBackgroundColor(targetBg)
            binding.applyColorButton.backgroundTintList = ColorStateList.valueOf(targetBg)
        } else {
            val from = currentHeroBg
            heroAnimator = ValueAnimator.ofObject(ArgbEvaluator(), from, targetBg).apply {
                duration = 280L
                addUpdateListener { anim ->
                    val currentBinding = _binding ?: return@addUpdateListener
                    val value = anim.animatedValue as Int
                    currentHeroBg = value
                    currentBinding.pickerRoot.setBackgroundColor(value)
                    currentBinding.applyColorButton.backgroundTintList = ColorStateList.valueOf(value)
                }
                start()
            }
        }

        // Foreground text colors
        binding.pickerBackButton.imageTintList = ColorStateList.valueOf(fg)
        binding.pickerTitle.setTextColor(fg)
        binding.heroWatermark.imageTintList = ColorStateList.valueOf(fg)

        // Badge pill
        val isSaved = color.id == savedColorId
        binding.heroCurrentBadge.visibility = if (isSaved) View.VISIBLE else View.GONE
        binding.heroCurrentBadge.setTextColor(fg)
        binding.heroCurrentBadge.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 12 * density
            setColor(ColorUtils.setAlphaComponent(fg, 36))
            setStroke((1 * density).toInt().coerceAtLeast(1), ColorUtils.setAlphaComponent(fg, 80))
        }

        // Shared specimen body (CMYK bars + vertical Kanji)
        NipponSpecimenHeroBinder.bind(
            binding = binding.specimenBody,
            color = color,
            fgColor = fg,
            animateBars = animate,
            reducedMotion = MotionTokens.isReducedMotionEnabled(ctx),
            showMiniPreview = true
        )

        // Mini live Hoshimi browser bar preview
        val miniBg = if (isNight) 0xFF20242E.toInt() else Color.parseColor(color.cardLightCss)
        val miniAccent = color.swatchForNightMode(isNight)
        val miniText = if (isNight) 0xFFECE8DE.toInt() else 0xFF232D42.toInt()
        binding.specimenBody.heroMiniPreview.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 17 * density
            setColor(miniBg)
        }
        binding.specimenBody.heroMiniIcon.imageTintList = ColorStateList.valueOf(miniAccent)
        binding.specimenBody.heroMiniTitle.setTextColor(miniText)
        binding.specimenBody.heroMiniDivider.setBackgroundColor(miniText)
        binding.specimenBody.heroMiniAction.setTextColor(miniAccent)

        // Apply button label & contrast
        binding.applyColorButton.setTextColor(fg)
        binding.applyColorButton.text = if (isSaved) {
            getString(R.string.color_picker_apply_current, color.kanji)
        } else {
            getString(R.string.color_picker_apply_format, color.kanji)
        }

        // Update specimen card selection state
        val outlineIdle = ContextCompat.getColor(ctx, R.color.md_theme_outlineVariant)
        val outlineApplied = ColorUtils.setAlphaComponent(
            ContextCompat.getColor(ctx, R.color.md_theme_outline),
            if (isNight) 220 else 185
        )
        cardBindings.forEach { (id, item) ->
            val cardColor = NipponThemeColors.byId(id)
            val isSelected = id == color.id
            val isApplied = id == savedColorId
            val accent = cardColor.swatchForNightMode(isNight)
            item.specimenCheck.visibility = if (isSelected) View.VISIBLE else View.GONE
            item.specimenCard.strokeColor = when {
                isSelected -> accent
                isApplied -> outlineApplied
                else -> outlineIdle
            }
            item.specimenCard.strokeWidth = (when {
                isSelected -> 2f
                isApplied -> 1.5f
                else -> 1f
            } * density).toInt().coerceAtLeast(1)
            val baseSurface = ContextCompat.getColor(ctx, R.color.md_theme_surfaceContainerLowest)
            item.specimenCard.setCardBackgroundColor(
                if (isSelected) {
                    if (isNight) {
                        ColorUtils.blendARGB(baseSurface, cardColor.darkPrimary, 0.14f)
                    } else {
                        cardColor.lightContainer
                    }
                } else {
                    baseSurface
                }
            )
            item.specimenKanji.setTextColor(
                if (isSelected && !isNight) {
                    cardColor.lightOnContainer
                } else {
                    ContextCompat.getColor(ctx, R.color.md_theme_onSurface)
                }
            )
        }
    }

    private fun heroSurfaceColor(color: NipponColor): Int =
        color.specimenBandForNightMode(isNight)

    companion object {
        private const val STATE_SELECTED_COLOR_ID = "state_selected_color_id"

        fun newInstance(): ThemeColorPickerFragment = ThemeColorPickerFragment()
    }
}
