package io.github.daisukikaffuchino.hoshimi.shell

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.databinding.ActivityShellBinding
import io.github.daisukikaffuchino.hoshimi.ui.ThemeAttrColors

/**
 * Applies normal vs. incognito visual chrome styling across [ShellActivity]'s top address bar,
 * bottom toolbar, find-in-page bar, omnibox/page-info cards, floating banners, ad-marking bar,
 * read-aloud bar, and menu/tab bottom sheets.
 */
class ShellIncognitoChromeController(
    private val activity: FragmentActivity,
    private val binding: ActivityShellBinding,
    private val omniboxController: ShellOmniboxController,
    private val adMarkingController: ShellAdMarkingController,
    private val webPromptBar: ShellWebPromptBar
) {

    fun applyChromeTheme(isIncognito: Boolean, currentUrl: String) {
        binding.tabCountButton.background = createTabCountDrawable(isIncognito)
        binding.tabCountButton.setTextColor(
            ContextCompat.getColor(
                activity,
                if (isIncognito) R.color.hoshimi_incognito_accent else R.color.md_theme_onSurface
            )
        )
        binding.topBar.setBackgroundColor(
            ContextCompat.getColor(
                activity,
                if (isIncognito) R.color.hoshimi_incognito_bg else R.color.md_theme_surfaceContainerLow
            )
        )
        binding.rootContainer.setBackgroundColor(
            ContextCompat.getColor(
                activity,
                if (isIncognito) R.color.hoshimi_incognito_bg else R.color.md_theme_surface
            )
        )
        binding.webViewContainer.setBackgroundColor(
            ContextCompat.getColor(
                activity,
                if (isIncognito) R.color.hoshimi_incognito_bg else R.color.md_theme_surface
            )
        )
        binding.bottomBar.setBackgroundColor(
            ContextCompat.getColor(
                activity,
                if (isIncognito) R.color.hoshimi_incognito_bg else R.color.md_theme_surfaceContainerLow
            )
        )
        binding.bottomBarDivider.setBackgroundColor(
            ContextCompat.getColor(
                activity,
                if (isIncognito) R.color.hoshimi_incognito_outline else R.color.md_theme_outlineVariant
            )
        )
        val navIconTint = ColorStateList.valueOf(
            ContextCompat.getColor(
                activity,
                if (isIncognito) R.color.hoshimi_incognito_fg else R.color.md_theme_onSurface
            )
        )
        binding.backButton.imageTintList = navIconTint
        binding.forwardButton.imageTintList = navIconTint
        binding.homeButton.imageTintList = navIconTint
        binding.menuButton.imageTintList = navIconTint
        binding.addressPill.background = createAddressPillDrawable(isIncognito)
        omniboxController.updateTopBarMode(currentUrl)
        binding.addressInput.setTextColor(
            ContextCompat.getColor(
                activity,
                if (isIncognito) R.color.hoshimi_incognito_fg else R.color.md_theme_onSurface
            )
        )
        binding.addressInput.setHintTextColor(
            ContextCompat.getColor(
                activity,
                if (isIncognito) R.color.hoshimi_incognito_accent else R.color.md_theme_onSurfaceVariant
            )
        )
        val actionTint = ColorStateList.valueOf(
            ContextCompat.getColor(
                activity,
                if (isIncognito) R.color.hoshimi_incognito_fg else R.color.md_theme_onSurfaceVariant
            )
        )
        binding.addressActionButton.imageTintList = actionTint
        binding.addressClearButton.imageTintList = actionTint
        binding.addressGoButton.imageTintList = actionTint

        applySecondaryChromeTheme(isIncognito)
        omniboxController.updateAddressBarIcons(currentUrl)
    }

    private fun applySecondaryChromeTheme(isIncognito: Boolean) {
        val fgColor = ContextCompat.getColor(
            activity,
            if (isIncognito) R.color.hoshimi_incognito_fg else R.color.md_theme_onSurface
        )
        val mutedColor = ContextCompat.getColor(
            activity,
            if (isIncognito) R.color.hoshimi_incognito_accent else R.color.md_theme_onSurfaceVariant
        )
        val outlineColor = ContextCompat.getColor(
            activity,
            if (isIncognito) R.color.hoshimi_incognito_outline else R.color.md_theme_outlineVariant
        )
        val accentLinkColor = if (isIncognito) {
            ContextCompat.getColor(activity, R.color.hoshimi_incognito_link)
        } else {
            ThemeAttrColors.primary(activity)
        }
        val fgTint = ColorStateList.valueOf(fgColor)

        binding.topBarDivider.setBackgroundColor(outlineColor)
        binding.loadProgressBar.setIndicatorColor(accentLinkColor)

        // Find-in-page bar
        binding.findBar.setBackgroundColor(
            ContextCompat.getColor(
                activity,
                if (isIncognito) R.color.hoshimi_incognito_bg else R.color.md_theme_surfaceContainer
            )
        )
        binding.findQueryInput.background = createAddressPillDrawable(isIncognito)
        binding.findQueryInput.setTextColor(fgColor)
        binding.findQueryInput.setHintTextColor(mutedColor)
        binding.findMatchesLabel.setTextColor(mutedColor)
        binding.findPrevButton.imageTintList = fgTint
        binding.findNextButton.imageTintList = fgTint
        binding.findCloseButton.imageTintList = fgTint

        // Omnibox suggestions dropdown
        binding.omniboxCard.setCardBackgroundColor(
            ContextCompat.getColor(
                activity,
                if (isIncognito) R.color.hoshimi_incognito_surface_container else R.color.md_theme_surfaceContainerLowest
            )
        )
        omniboxController.setIncognitoStyle(isIncognito)
        webPromptBar.setIncognitoStyle(isIncognito)

        // Page info dropdown
        binding.pageInfoCard.setCardBackgroundColor(
            ContextCompat.getColor(
                activity,
                if (isIncognito) R.color.hoshimi_incognito_surface_container else R.color.md_theme_surfaceContainerLowest
            )
        )
        binding.pageInfoTitle.setTextColor(fgColor)
        binding.pageInfoHistoryButton.imageTintList = fgTint
        binding.pageInfoQrButton.imageTintList = fgTint
        binding.pageInfoCertAction.setTextColor(accentLinkColor)
        binding.pageInfoCookiesAction.setTextColor(accentLinkColor)
        binding.pageInfoSiteSettingsAction.setTextColor(accentLinkColor)
        binding.pageInfoScriptsAction.setTextColor(accentLinkColor)
        binding.pageInfoReadModeAction.setTextColor(accentLinkColor)

        // Floating session recovery banner
        binding.sessionRecoveryBanner.setCardBackgroundColor(
            ContextCompat.getColor(
                activity,
                if (isIncognito) R.color.hoshimi_incognito_surface_container else R.color.md_theme_surfaceContainerHigh
            )
        )
        binding.sessionRecoveryBanner.strokeColor = outlineColor
        binding.sessionRecoveryText.setTextColor(fgColor)
        binding.sessionRecoveryRestoreButton.setTextColor(accentLinkColor)
        binding.sessionRecoveryDismissButton.setTextColor(mutedColor)

        // Native Ad-Marking floating bar
        binding.adMarkBar.setCardBackgroundColor(
            ContextCompat.getColor(
                activity,
                if (isIncognito) R.color.hoshimi_incognito_surface_container else R.color.md_theme_surfaceContainerHigh
            )
        )
        binding.adMarkBar.strokeColor = outlineColor
        binding.adMarkSelectorText.setTextColor(mutedColor)
        binding.adMarkMoveButton.imageTintList = fgTint
        binding.adMarkExpandButton.setTextColor(fgColor)
        binding.adMarkShrinkButton.setTextColor(fgColor)
        adMarkingController.applyTheme(accentLinkColor, fgColor)
        binding.adMarkCancelButton.setTextColor(fgColor)

        // In-page Read Aloud control bar
        binding.readAloudTopDivider.setBackgroundColor(outlineColor)
        binding.readAloudBar.setBackgroundColor(
            ContextCompat.getColor(
                activity,
                if (isIncognito) R.color.hoshimi_incognito_bg else R.color.md_theme_surfaceContainer
            )
        )
        binding.readAloudIcon.imageTintList = ColorStateList.valueOf(mutedColor)
        binding.readAloudTitle.setTextColor(fgColor)
        binding.readAloudProgress.setTextColor(mutedColor)
        binding.readAloudPrevButton.imageTintList = fgTint
        binding.readAloudPlayPauseButton.imageTintList = fgTint
        binding.readAloudNextButton.imageTintList = fgTint
        binding.readAloudSpeedButton.setTextColor(accentLinkColor)
        binding.readAloudCloseButton.imageTintList = fgTint

        applyMenuSheetTheme(isIncognito)
    }

    fun applyMenuSheetTheme(isIncognito: Boolean) {
        val fgColor = ContextCompat.getColor(
            activity,
            if (isIncognito) R.color.hoshimi_incognito_fg else R.color.md_theme_onSurface
        )
        val mutedColor = ContextCompat.getColor(
            activity,
            if (isIncognito) R.color.hoshimi_incognito_accent else R.color.md_theme_onSurfaceVariant
        )
        val outlineColor = ContextCompat.getColor(
            activity,
            if (isIncognito) R.color.hoshimi_incognito_outline else R.color.md_theme_outlineVariant
        )
        val fgTint = ColorStateList.valueOf(fgColor)
        val mutedTint = ColorStateList.valueOf(mutedColor)
        val sheetRadius = activity.resources.getDimension(R.dimen.radius_lg)
        val sheetBgColor = ContextCompat.getColor(
            activity,
            if (isIncognito) R.color.hoshimi_incognito_bg else R.color.md_theme_surfaceContainerLow
        )
        val sheetRadii = floatArrayOf(
            sheetRadius, sheetRadius,
            sheetRadius, sheetRadius,
            0f, 0f, 0f, 0f
        )

        binding.menuSheet.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(sheetBgColor)
            cornerRadii = sheetRadii
        }
        binding.tabSwitcherSheet.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(sheetBgColor)
            cornerRadii = sheetRadii
        }
        binding.tabSheetTitle.setTextColor(fgColor)
        binding.tabSheetClearAllButton.imageTintList = fgTint
        val newTabBg = ContextCompat.getColor(
            activity,
            if (isIncognito) R.color.hoshimi_incognito_surface_container else R.color.md_theme_secondaryContainer
        )
        binding.newNormalTabButton.backgroundTintList = ColorStateList.valueOf(newTabBg)
        binding.newNormalTabButton.setTextColor(fgColor)
        binding.newNormalTabButton.iconTint = fgTint
        binding.menuDragHandle.backgroundTintList =
            if (isIncognito) ColorStateList.valueOf(outlineColor) else null
        binding.menuDivider.setBackgroundColor(outlineColor)

        tintMenuTileGrid(binding.menuGridContainer, fgTint, fgColor)

        binding.menuVaultButton.setTextColor(fgColor)
        binding.menuVaultButton.iconTint = mutedTint
        binding.menuSniffedMediaButton.setTextColor(fgColor)
        binding.menuSniffedMediaButton.iconTint = mutedTint
        binding.menuScriptCommandsButton.setTextColor(fgColor)
        binding.menuScriptCommandsButton.iconTint = mutedTint

        binding.menuToolboxBackButton.imageTintList = fgTint
        binding.menuToolboxTitle.setTextColor(fgColor)
        tintMenuTileGrid(binding.menuToolboxGridContainer, fgTint, fgColor)
    }

    private fun tintMenuTileGrid(container: ViewGroup, fgTint: ColorStateList, fgColor: Int) {
        for (i in 0 until container.childCount) {
            val row = container.getChildAt(i) as? ViewGroup ?: continue
            for (j in 0 until row.childCount) {
                val tile = row.getChildAt(j) as? ViewGroup ?: continue
                for (k in 0 until tile.childCount) {
                    when (val child = tile.getChildAt(k)) {
                        is ImageView -> child.imageTintList = fgTint
                        is TextView -> child.setTextColor(fgColor)
                    }
                }
            }
        }
    }

    private fun createAddressPillDrawable(isIncognito: Boolean): GradientDrawable {
        val density = activity.resources.displayMetrics.density
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = activity.resources.getDimension(R.dimen.radius_address)
            setColor(
                ContextCompat.getColor(
                    activity,
                    if (isIncognito) R.color.hoshimi_incognito_surface_container else R.color.md_theme_surfaceContainerLowest
                )
            )
            setStroke(
                (1f * density).toInt().coerceAtLeast(1),
                ContextCompat.getColor(
                    activity,
                    if (isIncognito) R.color.hoshimi_incognito_outline else R.color.md_theme_outlineVariant
                )
            )
        }
    }

    private fun createTabCountDrawable(isIncognito: Boolean): GradientDrawable {
        val density = activity.resources.displayMetrics.density
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 4f * density
            setColor(Color.TRANSPARENT)
            setStroke(
                (1.6f * density).toInt().coerceAtLeast(1),
                ContextCompat.getColor(
                    activity,
                    if (isIncognito) R.color.hoshimi_incognito_fg else R.color.md_theme_onSurface
                )
            )
        }
    }
}
