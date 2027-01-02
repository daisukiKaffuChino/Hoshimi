package io.github.daisukikaffuchino.hoshimi.ui

import androidx.core.content.edit

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.util.TypedValue
import androidx.annotation.StyleRes
import androidx.core.content.ContextCompat
import com.google.android.material.R as MaterialR
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.routing.SearchActivity
import io.github.daisukikaffuchino.hoshimi.routing.TrampolineActivity

data class NipponColor(
    val id: String,
    val kanji: String,
    val romaji: String,
    val desc: String,
    val hexLabel: String,
    val isBrandInk: Boolean,
    val c: Int,
    val m: Int,
    val y: Int,
    val k: Int,
    @param:StyleRes val overlayRes: Int,
    val lightPrimary: Int,
    val specimenLight: Int = lightPrimary,
    val lightContainer: Int,
    val lightOnContainer: Int,
    val darkPrimary: Int,
    val darkContainer: Int,
    val darkOnContainer: Int,
    val lightPrimaryCss: String,
    val darkPrimaryCss: String,
    val lightContainerCss: String,
    val darkContainerCss: String,
    val lightOnContainerCss: String,
    val darkOnContainerCss: String,
    val paperLightCss: String = "#F6F3EB",
    val cardLightCss: String = "#FCFBF7"
) {
    fun swatchForNightMode(isNight: Boolean): Int = if (isNight) darkPrimary else lightPrimary
    fun specimenBandForNightMode(isNight: Boolean): Int = if (isNight) darkContainer else specimenLight
    fun previewDotForNightMode(isNight: Boolean): Int = if (isNight) darkPrimary else specimenLight
    fun verticalKanji(): String = kanji.toCharArray().joinToString("\n")
}

/**
 * Curated Washi ink brand themes and traditional Japanese colors inspired by nipponcolors.com.
 * Every light/dark pair maintains WCAG AA+ contrast against Hoshimi's Washi & Moonlit Night surfaces.
 */
object NipponThemeColors {
    const val DEFAULT_ID = "seitai"
    private const val PREFS_NAME = "hoshimi_appearance"
    private const val KEY_THEME_COLOR_ID = "theme_color_id"

    val entries: List<NipponColor> = listOf(
        // 3 Washi Ink brand themes
        NipponColor(
            id = "seitai",
            kanji = "青黛",
            romaji = "SEITAI",
            desc = "星见本色 · 和纸青黛墨",
            hexLabel = "#232D42",
            isBrandInk = true,
            c = 47, m = 32, y = 0, k = 74,
            overlayRes = R.style.ThemeOverlay_Hoshimi_Seitai,
            lightPrimary = 0xFF232D42.toInt(),
            lightContainer = 0xFFDCE3F0.toInt(),
            lightOnContainer = 0xFF101829.toInt(),
            darkPrimary = 0xFFBACBFF.toInt(),
            darkContainer = 0xFF2E3E5C.toInt(),
            darkOnContainer = 0xFFDCE3F0.toInt(),
            lightPrimaryCss = "#232D42",
            darkPrimaryCss = "#BACBFF",
            lightContainerCss = "#DCE3F0",
            darkContainerCss = "#2E3E5C",
            lightOnContainerCss = "#101829",
            darkOnContainerCss = "#DCE3F0",
            paperLightCss = "#F6F3EB",
            cardLightCss = "#FCFBF7"
        ),
        NipponColor(
            id = "sumi",
            kanji = "純炭",
            romaji = "SUMI",
            desc = "素净无印 · 纯炭墨",
            hexLabel = "#222428",
            isBrandInk = true,
            c = 15, m = 10, y = 0, k = 84,
            overlayRes = R.style.ThemeOverlay_Hoshimi_Sumi,
            lightPrimary = 0xFF222428.toInt(),
            lightContainer = 0xFFE2E3E6.toInt(),
            lightOnContainer = 0xFF121316.toInt(),
            darkPrimary = 0xFFD0D2D6.toInt(),
            darkContainer = 0xFF383B40.toInt(),
            darkOnContainer = 0xFFE2E3E6.toInt(),
            lightPrimaryCss = "#222428",
            darkPrimaryCss = "#D0D2D6",
            lightContainerCss = "#E2E3E6",
            darkContainerCss = "#383B40",
            lightOnContainerCss = "#121316",
            darkOnContainerCss = "#E2E3E6",
            paperLightCss = "#F7F5F0",
            cardLightCss = "#FDFCFA"
        ),
        NipponColor(
            id = "shoen",
            kanji = "松煙",
            romaji = "SHOEN",
            desc = "古书文具 · 暖松烟",
            hexLabel = "#322B26",
            isBrandInk = true,
            c = 0, m = 14, y = 24, k = 80,
            overlayRes = R.style.ThemeOverlay_Hoshimi_Shoen,
            lightPrimary = 0xFF322B26.toInt(),
            lightContainer = 0xFFEAE0D6.toInt(),
            lightOnContainer = 0xFF1C1713.toInt(),
            darkPrimary = 0xFFDFCEC0.toInt(),
            darkContainer = 0xFF463A31.toInt(),
            darkOnContainer = 0xFFEAE0D6.toInt(),
            lightPrimaryCss = "#322B26",
            darkPrimaryCss = "#DFCEC0",
            lightContainerCss = "#EAE0D6",
            darkContainerCss = "#463A31",
            lightOnContainerCss = "#1C1713",
            darkOnContainerCss = "#EAE0D6",
            paperLightCss = "#F5F0E6",
            cardLightCss = "#FBF8F2"
        ),
        // 12 Traditional Japanese Colors
        NipponColor(
            id = "ruri",
            kanji = "瑠璃",
            romaji = "RURI",
            desc = "清澄夜空 · 琉璃蓝",
            hexLabel = "#005CAF",
            isBrandInk = false,
            c = 100, m = 48, y = 0, k = 31,
            overlayRes = R.style.ThemeOverlay_Hoshimi_Ruri,
            lightPrimary = 0xFF005CAF.toInt(),
            lightContainer = 0xFFD6E7FF.toInt(),
            lightOnContainer = 0xFF001C3A.toInt(),
            darkPrimary = 0xFF8FC5FF.toInt(),
            darkContainer = 0xFF004788.toInt(),
            darkOnContainer = 0xFFD6E7FF.toInt(),
            lightPrimaryCss = "#005CAF",
            darkPrimaryCss = "#8FC5FF",
            lightContainerCss = "#D6E7FF",
            darkContainerCss = "#004788",
            lightOnContainerCss = "#001C3A",
            darkOnContainerCss = "#D6E7FF"
        ),
        NipponColor(
            id = "shinbashi",
            kanji = "新橋",
            romaji = "SHINBASHI",
            desc = "晴空水色 · 新桥青",
            hexLabel = "#007E99",
            isBrandInk = false,
            c = 100, m = 18, y = 0, k = 40,
            overlayRes = R.style.ThemeOverlay_Hoshimi_Shinbashi,
            lightPrimary = 0xFF007E99.toInt(),
            lightContainer = 0xFFC4EEFA.toInt(),
            lightOnContainer = 0xFF001F27.toInt(),
            darkPrimary = 0xFF7AD4ED.toInt(),
            darkContainer = 0xFF004E5F.toInt(),
            darkOnContainer = 0xFFC4EEFA.toInt(),
            lightPrimaryCss = "#007E99",
            darkPrimaryCss = "#7AD4ED",
            lightContainerCss = "#C4EEFA",
            darkContainerCss = "#004E5F",
            lightOnContainerCss = "#001F27",
            darkOnContainerCss = "#C4EEFA"
        ),
        NipponColor(
            id = "omeshionando",
            kanji = "御召御納戸",
            romaji = "OMESHIONANDO",
            desc = "素雅织帛 · 御召御纳户",
            hexLabel = "#2E5C6E",
            isBrandInk = false,
            c = 58, m = 16, y = 0, k = 57,
            overlayRes = R.style.ThemeOverlay_Hoshimi_Omeshionando,
            lightPrimary = 0xFF2E5C6E.toInt(),
            specimenLight = 0xFF2E5C6E.toInt(),
            lightContainer = 0xFFCBEBF6.toInt(),
            lightOnContainer = 0xFF07212B.toInt(),
            darkPrimary = 0xFF89C7DF.toInt(),
            darkContainer = 0xFF1B495A.toInt(),
            darkOnContainer = 0xFFCBEBF6.toInt(),
            lightPrimaryCss = "#2E5C6E",
            darkPrimaryCss = "#89C7DF",
            lightContainerCss = "#CBEBF6",
            darkContainerCss = "#1B495A",
            lightOnContainerCss = "#07212B",
            darkOnContainerCss = "#CBEBF6"
        ),
        NipponColor(
            id = "hiwacha",
            kanji = "鶸茶",
            romaji = "HIWACHA",
            desc = "温润茶影 · 鶸茶",
            hexLabel = "#A5A051",
            isBrandInk = false,
            c = 0, m = 3, y = 51, k = 35,
            overlayRes = R.style.ThemeOverlay_Hoshimi_Hiwacha,
            lightPrimary = 0xFF6E6A23.toInt(),
            specimenLight = 0xFFA5A051.toInt(),
            lightContainer = 0xFFECE9B8.toInt(),
            lightOnContainer = 0xFF212004.toInt(),
            darkPrimary = 0xFFD5CF7E.toInt(),
            darkContainer = 0xFF545017.toInt(),
            darkOnContainer = 0xFFECE9B8.toInt(),
            lightPrimaryCss = "#6E6A23",
            darkPrimaryCss = "#D5CF7E",
            lightContainerCss = "#ECE9B8",
            darkContainerCss = "#545017",
            lightOnContainerCss = "#212004",
            darkOnContainerCss = "#ECE9B8"
        ),
        NipponColor(
            id = "matsuba",
            kanji = "松葉",
            romaji = "MATSUBA",
            desc = "岁寒苍松 · 松针绿",
            hexLabel = "#42602D",
            isBrandInk = false,
            c = 31, m = 0, y = 53, k = 62,
            overlayRes = R.style.ThemeOverlay_Hoshimi_Matsuba,
            lightPrimary = 0xFF42602D.toInt(),
            lightContainer = 0xFFD9ECCB.toInt(),
            lightOnContainer = 0xFF102006.toInt(),
            darkPrimary = 0xFFA7D388.toInt(),
            darkContainer = 0xFF2E4D1B.toInt(),
            darkOnContainer = 0xFFD9ECCB.toInt(),
            lightPrimaryCss = "#42602D",
            darkPrimaryCss = "#A7D388",
            lightContainerCss = "#D9ECCB",
            darkContainerCss = "#2E4D1B",
            lightOnContainerCss = "#102006",
            darkOnContainerCss = "#D9ECCB"
        ),
        NipponColor(
            id = "kikyo",
            kanji = "桔梗",
            romaji = "KIKYO",
            desc = "秋草清雅 · 桔梗紫",
            hexLabel = "#6A4C9C",
            isBrandInk = false,
            c = 32, m = 51, y = 0, k = 39,
            overlayRes = R.style.ThemeOverlay_Hoshimi_Kikyo,
            lightPrimary = 0xFF6A4C9C.toInt(),
            lightContainer = 0xFFEAE0FF.toInt(),
            lightOnContainer = 0xFF220F45.toInt(),
            darkPrimary = 0xFFD2BCFF.toInt(),
            darkContainer = 0xFF513680.toInt(),
            darkOnContainer = 0xFFEAE0FF.toInt(),
            lightPrimaryCss = "#6A4C9C",
            darkPrimaryCss = "#D2BCFF",
            lightContainerCss = "#EAE0FF",
            darkContainerCss = "#513680",
            lightOnContainerCss = "#220F45",
            darkOnContainerCss = "#EAE0FF"
        ),
        NipponColor(
            id = "kokimurasaki",
            kanji = "深紫",
            romaji = "KOKIMURASAKI",
            desc = "幽夜雅韵 · 深紫",
            hexLabel = "#4A225D",
            isBrandInk = false,
            c = 20, m = 63, y = 0, k = 64,
            overlayRes = R.style.ThemeOverlay_Hoshimi_Kokimurasaki,
            lightPrimary = 0xFF4A225D.toInt(),
            specimenLight = 0xFF4A225D.toInt(),
            lightContainer = 0xFFEEDBF8.toInt(),
            lightOnContainer = 0xFF220830.toInt(),
            darkPrimary = 0xFFDEB8F5.toInt(),
            darkContainer = 0xFF4E2661.toInt(),
            darkOnContainer = 0xFFF2E2FB.toInt(),
            lightPrimaryCss = "#4A225D",
            darkPrimaryCss = "#DEB8F5",
            lightContainerCss = "#EEDBF8",
            darkContainerCss = "#4E2661",
            lightOnContainerCss = "#220830",
            darkOnContainerCss = "#F2E2FB"
        ),
        NipponColor(
            id = "suoh",
            kanji = "蘇芳",
            romaji = "SUOH",
            desc = "古木染韵 · 苏芳红",
            hexLabel = "#8E354A",
            isBrandInk = false,
            c = 0, m = 63, y = 48, k = 44,
            overlayRes = R.style.ThemeOverlay_Hoshimi_Suoh,
            lightPrimary = 0xFF8E354A.toInt(),
            lightContainer = 0xFFFFD9DF.toInt(),
            lightOnContainer = 0xFF3B0816.toInt(),
            darkPrimary = 0xFFFFB1BE.toInt(),
            darkContainer = 0xFF722437.toInt(),
            darkOnContainer = 0xFFFFD9DF.toInt(),
            lightPrimaryCss = "#8E354A",
            darkPrimaryCss = "#FFB1BE",
            lightContainerCss = "#FFD9DF",
            darkContainerCss = "#722437",
            lightOnContainerCss = "#3B0816",
            darkOnContainerCss = "#FFD9DF"
        ),
        NipponColor(
            id = "ichigo",
            kanji = "苺",
            romaji = "ICHIGO",
            desc = "春露绯果 · 莓红",
            hexLabel = "#B5495B",
            isBrandInk = false,
            c = 0, m = 60, y = 50, k = 29,
            overlayRes = R.style.ThemeOverlay_Hoshimi_Ichigo,
            lightPrimary = 0xFFB5495B.toInt(),
            specimenLight = 0xFFB5495B.toInt(),
            lightContainer = 0xFFFFD9DF.toInt(),
            lightOnContainer = 0xFF3E0614.toInt(),
            darkPrimary = 0xFFFFB2BE.toInt(),
            darkContainer = 0xFF832A3C.toInt(),
            darkOnContainer = 0xFFFFD9DF.toInt(),
            lightPrimaryCss = "#B5495B",
            darkPrimaryCss = "#FFB2BE",
            lightContainerCss = "#FFD9DF",
            darkContainerCss = "#832A3C",
            lightOnContainerCss = "#3E0614",
            darkOnContainerCss = "#FFD9DF"
        ),
        NipponColor(
            id = "benikaba",
            kanji = "紅樺",
            romaji = "BENIKABA",
            desc = "晚枫暖木 · 红桦橙",
            hexLabel = "#B54434",
            isBrandInk = false,
            c = 0, m = 62, y = 71, k = 29,
            overlayRes = R.style.ThemeOverlay_Hoshimi_Benikaba,
            lightPrimary = 0xFFB54434.toInt(),
            lightContainer = 0xFFFFDAD4.toInt(),
            lightOnContainer = 0xFF3E0902.toInt(),
            darkPrimary = 0xFFFFB4A8.toInt(),
            darkContainer = 0xFF8F2A1B.toInt(),
            darkOnContainer = 0xFFFFDAD4.toInt(),
            lightPrimaryCss = "#B54434",
            darkPrimaryCss = "#FFB4A8",
            lightContainerCss = "#FFDAD4",
            darkContainerCss = "#8F2A1B",
            lightOnContainerCss = "#3E0902",
            darkOnContainerCss = "#FFDAD4"
        ),
        NipponColor(
            id = "kohaku",
            kanji = "琥珀",
            romaji = "KOHAKU",
            desc = "凝光松脂 · 琥珀茶",
            hexLabel = "#985F2A",
            isBrandInk = false,
            c = 0, m = 37, y = 72, k = 40,
            overlayRes = R.style.ThemeOverlay_Hoshimi_Kohaku,
            lightPrimary = 0xFF985F2A.toInt(),
            lightContainer = 0xFFFFE0C2.toInt(),
            lightOnContainer = 0xFF331900.toInt(),
            darkPrimary = 0xFFF4BD84.toInt(),
            darkContainer = 0xFF704114.toInt(),
            darkOnContainer = 0xFFFFE0C2.toInt(),
            lightPrimaryCss = "#985F2A",
            darkPrimaryCss = "#F4BD84",
            lightContainerCss = "#FFE0C2",
            darkContainerCss = "#704114",
            lightOnContainerCss = "#331900",
            darkOnContainerCss = "#FFE0C2"
        ),
        NipponColor(
            id = "hajizome",
            kanji = "櫨染",
            romaji = "HAJIZOME",
            desc = "秋木染金 · 栌染黄",
            hexLabel = "#DDA52D",
            isBrandInk = false,
            c = 0, m = 25, y = 80, k = 13,
            overlayRes = R.style.ThemeOverlay_Hoshimi_Hajizome,
            lightPrimary = 0xFF8B6200.toInt(),
            specimenLight = 0xFFDDA52D.toInt(),
            lightContainer = 0xFFFFE7B0.toInt(),
            lightOnContainer = 0xFF2B1D00.toInt(),
            darkPrimary = 0xFFF2C15A.toInt(),
            darkContainer = 0xFF674800.toInt(),
            darkOnContainer = 0xFFFFE7B0.toInt(),
            lightPrimaryCss = "#8B6200",
            darkPrimaryCss = "#F2C15A",
            lightContainerCss = "#FFE7B0",
            darkContainerCss = "#674800",
            lightOnContainerCss = "#2B1D00",
            darkOnContainerCss = "#FFE7B0"
        )
    )

    val brandInks: List<NipponColor> get() = entries.filter { it.isBrandInk }
    val traditionalColors: List<NipponColor> get() = entries.filter { !it.isBrandInk }

    fun byId(id: String?): NipponColor {
        val mapped = if (id == "kuchinashi") "hajizome" else id
        return entries.firstOrNull { it.id == mapped } ?: entries.first()
    }

    fun getCachedId(context: Context): String {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_THEME_COLOR_ID, DEFAULT_ID)
        val mapped = if (raw == "kuchinashi") "hajizome" else raw
        return mapped?.takeIf { candidate -> entries.any { it.id == candidate } }
            ?: DEFAULT_ID
    }

    fun saveCachedId(context: Context, id: String) {
        val normalized = byId(id).id
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putString(KEY_THEME_COLOR_ID, normalized)
            }
    }

    fun applyToActivity(activity: Activity) {
        if (activity is TrampolineActivity || activity is SearchActivity) return
        val color = byId(getCachedId(activity))
        activity.theme.applyStyle(color.overlayRes, true)
    }

    fun isNightMode(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    /**
     * Accent color for icon+text menu/toolbox toggles without background pills.
     * The 3 Washi Ink brand themes (`青黛`/`純炭`/`松煙`) use a restrained blue so active toggles
     * stay clearly distinguishable from monochrome ink icons; the 12 traditional colors follow
     * their own theme primary.
     */
    fun toggleAccentColor(color: NipponColor, isNight: Boolean): Int =
        if (color.isBrandInk) {
            if (isNight) INK_TOGGLE_ACCENT_DARK else INK_TOGGLE_ACCENT_LIGHT
        } else {
            color.swatchForNightMode(isNight)
        }

    const val INK_TOGGLE_ACCENT_LIGHT: Int = 0xFF1E5AA8.toInt()
    const val INK_TOGGLE_ACCENT_DARK: Int = 0xFFBACBFF.toInt()
}

object ThemeAttrColors {
    fun primary(context: Context): Int =
        resolveColor(context, androidx.appcompat.R.attr.colorPrimary, R.color.md_theme_primary)

    fun toggleAccent(context: Context): Int {
        val color = NipponThemeColors.byId(NipponThemeColors.getCachedId(context))
        return if (color.isBrandInk) {
            NipponThemeColors.toggleAccentColor(color, NipponThemeColors.isNightMode(context))
        } else {
            primary(context)
        }
    }

    fun primaryContainer(context: Context): Int =
        resolveColor(context, MaterialR.attr.colorPrimaryContainer, R.color.md_theme_primaryContainer)

    fun onPrimaryContainer(context: Context): Int =
        resolveColor(context, MaterialR.attr.colorOnPrimaryContainer, R.color.md_theme_onPrimaryContainer)

    fun surface(context: Context): Int =
        resolveColor(context, MaterialR.attr.colorSurface, R.color.md_theme_surface)

    fun surfaceContainerLowest(context: Context): Int =
        resolveColor(
            context,
            MaterialR.attr.colorSurfaceContainerLowest,
            R.color.md_theme_surfaceContainerLowest
        )

    private fun resolveColor(context: Context, attrRes: Int, fallbackRes: Int): Int {
        val tv = TypedValue()
        return if (context.theme.resolveAttribute(attrRes, tv, true)) {
            if (tv.resourceId != 0) ContextCompat.getColor(context, tv.resourceId) else tv.data
        } else {
            ContextCompat.getColor(context, fallbackRes)
        }
    }
}
