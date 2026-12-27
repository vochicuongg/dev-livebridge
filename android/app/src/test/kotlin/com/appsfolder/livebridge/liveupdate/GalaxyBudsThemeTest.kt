package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GalaxyBudsThemeTest {
    @Test
    fun lightCustomDiscFlipsBudsGlyphBlack() {
        // Round 639: custom colour is Galaxy Buds only;
        // Samsung does not recolour the white glyph, so a
        // light disc must flip it black.
        for (light in listOf(
            0xFFFFFFFF.toInt(),
            0xFFD6BE96.toInt(),
            0xFFE3C341.toInt()
        )) {
            assertTrue(GalaxyBudsTheme.useBlackIcon(light))
        }
        assertFalse(
            GalaxyBudsTheme.useBlackIcon(
                GalaxyBudsTheme.DEFAULT_BLUE
            )
        )
    }

    @Test
    fun colourMapSurvivesNamesWithDelimiters() {
        val colors = mapOf(
            "buds:unknown:buds3; pro=1" to 0xFF123456.toInt()
        )
        assertEquals(
            colors,
            GalaxyBudsTheme.decodeEntries(
                GalaxyBudsTheme.encodeEntries(colors)
            )
        )
        assertEquals(
            emptyMap<String, Int>(),
            GalaxyBudsTheme.decodeEntries(null)
        )
    }
}
