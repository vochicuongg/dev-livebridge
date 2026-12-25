package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GalaxyWatchThemeTest {
    @Test
    fun explicitColourWordIsRecognised() {
        assertEquals(
            0xFF383D42.toInt(),
            GalaxyWatchTheme.automaticColorArgb(
                "Galaxy Watch FE Black", null
            )
        )
        assertEquals(
            0xFFD07482.toInt(),
            GalaxyWatchTheme.automaticColorArgb(
                "Watch FE của Chí Cường", "Galaxy Watch FE Pink Gold"
            )
        )
    }

    @Test
    fun vietnameseColourWordIsRecognised() {
        assertEquals(
            0xFF3DA164.toInt(),
            GalaxyWatchTheme.automaticColorArgb(
                "Galaxy Watch7 xanh lá", null
            )
        )
    }

    @Test
    fun noGuessingFromModelAlone() {
        // Round 548: FE/Ultra model alone proves no colour.
        assertNull(
            GalaxyWatchTheme.automaticColorArgb(
                "Watch FE của Chí Cường", null
            )
        )
        assertNull(
            GalaxyWatchTheme.automaticColorArgb(
                "Galaxy Watch Ultra", null
            )
        )
    }

    @Test
    fun provenSkuColourPerBaseModel() {
        assertEquals(
            0xFF383D42.toInt(),
            GalaxyWatchTheme.automaticColorArgb("SM-R861NZKAXXV", null)
        )
        assertEquals(
            0xFFD07482.toInt(),
            GalaxyWatchTheme.automaticColorArgb("SM-R861NIDAXAA", null)
        )
        // Same ZK code, different generation: Graphite.
        assertEquals(
            0xFF575F6C.toInt(),
            GalaxyWatchTheme.automaticColorArgb("SM-R930NZKAMEA", null)
        )
        // Unknown base/code pair stays neutral.
        assertNull(
            GalaxyWatchTheme.automaticColorArgb("SM-R999NZKAXAA", null)
        )
    }

    @Test
    fun lightDiscTakesBlackIconDarkDiscKeepsWhite() {
        // Round 558: light case colours sink the white
        // SystemUI glyph, so they switch to a black icon.
        for (light in listOf(
            0xFFD07482.toInt(), // Pink Gold
            0xFF8F9BA8.toInt(), // Silver
            0xFFC79A55.toInt(), // Gold/Cream
            0xFF9FAAB5.toInt(), // White
            0xFF8C78C4.toInt(), // Bora Purple
            0xFFE86F28.toInt(), // Titanium Orange
            0xFF3DA164.toInt(), // Watch7 Green
            0xFFFFFFFF.toInt() // user-picked pure white
        )) {
            assertTrue(GalaxyWatchTheme.useBlackIcon(light))
        }
        for (dark in listOf(
            0xFF383D42.toInt(), // Black FE
            0xFF575F6C.toInt(), // Graphite
            0xFF66717D.toInt(), // Titanium Gray
            0xFF2B5DB1.toInt(), // Sapphire
            0xFF2E71B7.toInt(), // Titanium Blue
            0xFF000000.toInt() // user-picked pure black
        )) {
            assertFalse(GalaxyWatchTheme.useBlackIcon(dark))
        }
    }

    @Test
    fun silverWhiteGateExcludesOtherLightColours() {
        // Round 567: post-558 icon fixes only Silver/White.
        for (silverWhite in listOf(
            0xFF8F9BA8.toInt(), // Silver
            0xFF9FAAB5.toInt(), // White
            0xFFFFFFFF.toInt(), // hand-picked pure white
            0xFFC0C0C0.toInt(), // hand-picked light silver
            // Custom colours inside the continuous
            // Silver-to-White range, not palette points:
            0xFFA8B4BE.toInt(), // between Silver and White
            0xFFB9C2CA.toInt(), // lighter custom silver
            0xFFD8DDE1.toInt(), // near-white custom
            0xFF8FA3B5.toInt(), // blue-tinted custom silver
            0xFFA0A0A0.toInt() // neutral custom silver
        )) {
            assertTrue(
                GalaxyWatchTheme.isSilverOrWhiteDisc(silverWhite)
            )
        }
        for (other in listOf(
            0xFFD07482.toInt(), // Pink Gold
            0xFFC79A55.toInt(), // Gold/Cream
            0xFF8C78C4.toInt(), // Bora Purple
            0xFFE86F28.toInt(), // Titanium Orange
            0xFF3DA164.toInt(), // Watch7 Green
            0xFF9783D0.toInt(), // Lavender
            0xFF383D42.toInt(), // Black FE
            0xFF66717D.toInt(), // Titanium Gray
            // Just below palette Silver: outside range.
            0xFF8E9AA7.toInt()
        )) {
            assertFalse(
                GalaxyWatchTheme.isSilverOrWhiteDisc(other)
            )
        }
    }

    @Test
    fun nearThresholdTonesKeepReadableIconContrast() {
        // Round 570: tones just either side of the
        // black/white crossover are the weakest case.
        // The chosen glyph must still clear 4.5:1.
        for (tone in listOf(
            0xFF737373.toInt(), // just below: white icon
            0xFF787878.toInt(), // just above: black icon
            0xFF2E71B7.toInt(), // Titanium Blue: white
            0xFFDA4646.toInt(), // Red: black
            0xFF66717D.toInt(), // Titanium Gray: white
            0xFF8C78C4.toInt() // Bora Purple: black
        )) {
            val luminance =
                GalaxyWatchTheme.relativeLuminance(tone)
            val contrast = if (
                GalaxyWatchTheme.useBlackIcon(tone)
            ) {
                (luminance + 0.05) / 0.05
            } else {
                1.05 / (luminance + 0.05)
            }
            assertTrue(contrast >= 4.5)
        }
        assertFalse(
            GalaxyWatchTheme.useBlackIcon(0xFF737373.toInt())
        )
        assertTrue(
            GalaxyWatchTheme.useBlackIcon(0xFF787878.toInt())
        )
    }

    @Test
    fun paleLavenderUsesLightCardRoute() {
        // Round 570: #CFBEE0 is a light colour, so
        // its card uses notification.color theme
        // disc + near-black full-height glyph, the
        // same stable route as Silver/White. No
        // adaptive bitmap (Round 569 was inset).
        assertTrue(
            GalaxyWatchTheme.useBlackIcon(0xFFCFBEE0.toInt())
        )
    }

    @Test
    fun unknownWatchHasNoAutomaticColour() {
        assertNull(
            GalaxyWatchTheme.automaticColorArgb(
                "Đồng hồ của tôi", null
            )
        )
    }
}
