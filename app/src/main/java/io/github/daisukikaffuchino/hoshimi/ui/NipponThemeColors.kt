package io.github.daisukikaffuchino.hoshimi.ui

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
            id = "ai",
            kanji = "藍",
            romaji = "AI",
            desc = "沉静染织 · 传统蓝",
            hexLabel = "#0D5661",
            isBrandInk = false,
            c = 87, m = 11, y = 0, k = 62,
            overlayRes = R.style.ThemeOverlay_Hoshimi_Ai,
            lightPrimary = 0xFF0D5661.toInt(),
            lightContainer = 0xFFCCEBF0.toInt(),
            lightOnContainer = 0xFF002025.toInt(),
            darkPrimary = 0xFF7ED4E1.toInt(),
            darkContainer = 0xFF004F59.toInt(),
            darkOnContainer = 0xFFCCEBF0.toInt(),
            lightPrimaryCss = "#0D5661",
            darkPrimaryCss = "#7ED4E1",
            lightContainerCss = "#CCEBF0",
            darkContainerCss = "#004F59",
            lightOnContainerCss = "#002025",
            darkOnContainerCss = "#CCEBF0"
        ),
        NipponColor(
            id = "tokiwa",
            kanji = "常磐",
            romaji = "TOKIWA",
            desc = "长青松柏 · 苍翠绿",
            hexLabel = "#1B813E",
            isBrandInk = false,
            c = 79, m = 0, y = 52, k = 49,
            overlayRes = R.style.ThemeOverlay_Hoshimi_Tokiwa,
            lightPrimary = 0xFF1B813E.toInt(),
            lightContainer = 0xFFD2F5DC.toInt(),
            lightOnContainer = 0xFF00210C.toInt(),
            darkPrimary = 0xFF7EE09B.toInt(),
            darkContainer = 0xFF0D5226.toInt(),
            darkOnContainer = 0xFFD2F5DC.toInt(),
            lightPrimaryCss = "#1B813E",
            darkPrimaryCss = "#7EE09B",
            lightContainerCss = "#D2F5DC",
            darkContainerCss = "#0D5226",
            lightOnContainerCss = "#00210C",
            darkOnContainerCss = "#D2F5DC"
        ),
        NipponColor(
            id = "matsuba",
            kanji = "松葉",
            romaji = "MATSUBA",
            desc = "温润草木 · 松针绿",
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
            id = "edomurasaki",
            kanji = "江戸紫",
            romaji = "EDOMURASAKI",
            desc = "浮世古韵 · 江户紫",
            hexLabel = "#77428D",
            isBrandInk = false,
            c = 16, m = 53, y = 0, k = 45,
            overlayRes = R.style.ThemeOverlay_Hoshimi_Edomurasaki,
            lightPrimary = 0xFF77428D.toInt(),
            lightContainer = 0xFFF4DFFF.toInt(),
            lightOnContainer = 0xFF2D0E3B.toInt(),
            darkPrimary = 0xFFE4B5F7.toInt(),
            darkContainer = 0xFF5D2F72.toInt(),
            darkOnContainer = 0xFFF4DFFF.toInt(),
            lightPrimaryCss = "#77428D",
            darkPrimaryCss = "#E4B5F7",
            lightContainerCss = "#F4DFFF",
            darkContainerCss = "#5D2F72",
            lightOnContainerCss = "#2D0E3B",
            darkOnContainerCss = "#F4DFFF"
        ),
        NipponColor(
            id = "botan",
            kanji = "牡丹",
            romaji = "BOTAN",
            desc = "春深花影 · 牡丹红",
            hexLabel = "#C1328E",
            isBrandInk = false,
            c = 0, m = 74, y = 26, k = 24,
            overlayRes = R.style.ThemeOverlay_Hoshimi_Botan,
            lightPrimary = 0xFFC1328E.toInt(),
            lightContainer = 0xFFFFD7EE.toInt(),
            lightOnContainer = 0xFF3D002A.toInt(),
            darkPrimary = 0xFFFFABE0.toInt(),
            darkContainer = 0xFF8D1264.toInt(),
            darkOnContainer = 0xFFFFD7EE.toInt(),
            lightPrimaryCss = "#C1328E",
            darkPrimaryCss = "#FFABE0",
            lightContainerCss = "#FFD7EE",
            darkContainerCss = "#8D1264",
            lightOnContainerCss = "#3D002A",
            darkOnContainerCss = "#FFD7EE"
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
            id = "akane",
            kanji = "茜",
            romaji = "AKANE",
            desc = "暮云晚霞 · 茜草红",
            hexLabel = "#B7282E",
            isBrandInk = false,
            c = 0, m = 78, y = 75, k = 28,
            overlayRes = R.style.ThemeOverlay_Hoshimi_Akane,
            lightPrimary = 0xFFB7282E.toInt(),
            lightContainer = 0xFFFFDAD7.toInt(),
            lightOnContainer = 0xFF410004.toInt(),
            darkPrimary = 0xFFFFB3AE.toInt(),
            darkContainer = 0xFF92161E.toInt(),
            darkOnContainer = 0xFFFFDAD7.toInt(),
            lightPrimaryCss = "#B7282E",
            darkPrimaryCss = "#FFB3AE",
            lightContainerCss = "#FFDAD7",
            darkContainerCss = "#92161E",
            lightOnContainerCss = "#410004",
            darkOnContainerCss = "#FFDAD7"
        ),
        NipponColor(
            id = "benikaba",
            kanji = "紅樺",
            romaji = "BENIKABA",
            desc = "秋林暖木 · 红桦橙",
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
            desc = "温润时光 · 琥珀茶",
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
        )
    )

    val brandInks: List<NipponColor> get() = entries.filter { it.isBrandInk }
    val traditionalColors: List<NipponColor> get() = entries.filter { !it.isBrandInk }

    fun byId(id: String?): NipponColor =
        entries.firstOrNull { it.id == id } ?: entries.first()

    fun getCachedId(context: Context): String =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_THEME_COLOR_ID, DEFAULT_ID)
            ?.takeIf { candidate -> entries.any { it.id == candidate } }
            ?: DEFAULT_ID

    fun saveCachedId(context: Context, id: String) {
        val normalized = byId(id).id
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_THEME_COLOR_ID, normalized)
            .apply()
    }

    fun applyToActivity(activity: Activity) {
        if (activity is TrampolineActivity || activity is SearchActivity) return
        val color = byId(getCachedId(activity))
        activity.theme.applyStyle(color.overlayRes, true)
    }

    fun isNightMode(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
}

object ThemeAttrColors {
    fun primary(context: Context): Int =
        resolveColor(context, androidx.appcompat.R.attr.colorPrimary, R.color.md_theme_primary)

    fun primaryContainer(context: Context): Int =
        resolveColor(context, MaterialR.attr.colorPrimaryContainer, R.color.md_theme_primaryContainer)

    fun onPrimaryContainer(context: Context): Int =
        resolveColor(context, MaterialR.attr.colorOnPrimaryContainer, R.color.md_theme_onPrimaryContainer)

    private fun resolveColor(context: Context, attrRes: Int, fallbackRes: Int): Int {
        val tv = TypedValue()
        return if (context.theme.resolveAttribute(attrRes, tv, true)) {
            if (tv.resourceId != 0) ContextCompat.getColor(context, tv.resourceId) else tv.data
        } else {
            ContextCompat.getColor(context, fallbackRes)
        }
    }
}
