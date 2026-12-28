package io.github.daisukikaffuchino.hoshimi.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NipponThemeColorsTest {

    @Test
    fun containsThreeWashiInksAndTwelveTraditionalColors() {
        val entries = NipponThemeColors.entries
        assertEquals(15, entries.size)
        assertEquals(3, NipponThemeColors.brandInks.size)
        assertEquals(12, NipponThemeColors.traditionalColors.size)
        assertEquals(15, entries.map { it.id }.toSet().size)
        assertEquals(15, entries.map { it.overlayRes }.toSet().size)
        entries.forEach { color ->
            assertTrue("Invalid hex ${color.hexLabel}", color.hexLabel.matches(Regex("#[0-9A-F]{6}")))
            assertTrue("Empty kanji for ${color.id}", color.kanji.isNotBlank())
            assertTrue("Empty romaji for ${color.id}", color.romaji.isNotBlank())
            assertTrue(color.c in 0..100 && color.m in 0..100 && color.y in 0..100 && color.k in 0..100)
            assertTrue(color.lightPrimaryCss.startsWith("#"))
            assertTrue(color.darkPrimaryCss.startsWith("#"))
        }
    }

    @Test
    fun byIdFallsBackToSeitaiAndIncludesNewColors() {
        assertEquals("seitai", NipponThemeColors.byId(null).id)
        assertEquals("seitai", NipponThemeColors.byId("unknown_color").id)
        assertEquals("seitai", NipponThemeColors.byId("ai").id)
        assertEquals("seitai", NipponThemeColors.byId("edomurasaki").id)
        assertEquals("seitai", NipponThemeColors.byId("botan").id)
        assertEquals("seitai", NipponThemeColors.byId("akane").id)
        assertEquals("seitai", NipponThemeColors.byId("tokiwa").id)
        assertEquals("seitai", NipponThemeColors.byId("momo").id)
        assertEquals("seitai", NipponThemeColors.byId("tamago").id)
        assertEquals("shinbashi", NipponThemeColors.byId("shinbashi").id)
        assertEquals("omeshionando", NipponThemeColors.byId("omeshionando").id)
        assertEquals("hiwacha", NipponThemeColors.byId("hiwacha").id)
        assertEquals("kokimurasaki", NipponThemeColors.byId("kokimurasaki").id)
        assertEquals("ichigo", NipponThemeColors.byId("ichigo").id)
        assertEquals("hajizome", NipponThemeColors.byId("hajizome").id)
        assertEquals("hajizome", NipponThemeColors.byId("kuchinashi").id)
        assertEquals("benikaba", NipponThemeColors.byId("benikaba").id)
        assertEquals("青\n黛", NipponThemeColors.byId("seitai").verticalKanji())
        assertEquals("御\n召\n御\n納\n戸", NipponThemeColors.byId("omeshionando").verticalKanji())
        assertEquals("櫨\n染", NipponThemeColors.byId("hajizome").verticalKanji())
    }

    @Test
    fun brandInkThemesUseBlueToggleAccentWhileTraditionalColorsFollowPrimary() {
        NipponThemeColors.brandInks.forEach { ink ->
            assertEquals(
                NipponThemeColors.INK_TOGGLE_ACCENT_LIGHT,
                NipponThemeColors.toggleAccentColor(ink, isNight = false)
            )
            assertEquals(
                NipponThemeColors.INK_TOGGLE_ACCENT_DARK,
                NipponThemeColors.toggleAccentColor(ink, isNight = true)
            )
        }
        NipponThemeColors.traditionalColors.forEach { color ->
            assertEquals(color.lightPrimary, NipponThemeColors.toggleAccentColor(color, isNight = false))
            assertEquals(color.darkPrimary, NipponThemeColors.toggleAccentColor(color, isNight = true))
        }
    }
}
