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
        assertEquals("shinbashi", NipponThemeColors.byId("shinbashi").id)
        assertEquals("botan", NipponThemeColors.byId("botan").id)
        assertEquals("benikaba", NipponThemeColors.byId("benikaba").id)
        assertEquals("青\n黛", NipponThemeColors.byId("seitai").verticalKanji())
    }
}
