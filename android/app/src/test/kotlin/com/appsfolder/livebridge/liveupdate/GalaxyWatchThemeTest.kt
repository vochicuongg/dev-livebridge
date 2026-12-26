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
    fun unknownWatchHasNoAutomaticColour() {
        assertNull(
            GalaxyWatchTheme.automaticColorArgb(
                "Đồng hồ của tôi", null
            )
        )
    }

    @Test
    fun lowBatteryRedChargingTealWins() {
        val base = 0xFF383D42.toInt()
        assertEquals(
            GalaxyWatchTheme.LOW_BATTERY_RED,
            GalaxyWatchTheme.statusColorArgb(base, 15, false)
        )
        assertEquals(
            base,
            GalaxyWatchTheme.statusColorArgb(base, 16, false)
        )
        // Charging wins even at/below the low threshold.
        assertEquals(
            GalaxyWatchTheme.CHARGING_TEAL,
            GalaxyWatchTheme.statusColorArgb(base, 10, true)
        )
        assertEquals(
            GalaxyWatchTheme.CHARGING_TEAL,
            GalaxyWatchTheme.statusColorArgb(null, 80, true)
        )
        assertNull(
            GalaxyWatchTheme.statusColorArgb(null, null, false)
        )
        // Icon contrast: white on red, black on teal.
        assertFalse(
            GalaxyWatchTheme.useBlackIcon(
                GalaxyWatchTheme.LOW_BATTERY_RED
            )
        )
        assertTrue(
            GalaxyWatchTheme.useBlackIcon(
                GalaxyWatchTheme.CHARGING_TEAL
            )
        )
    }

    @Test
    fun userColourIsCatalogOrDefaultBlueOnly() {
        // Round 571: no free-form user colour.
        assertTrue(
            GalaxyWatchTheme.isAllowedUserColor(
                GalaxyWatchTheme.DEFAULT_BLUE
            )
        )
        assertTrue(
            GalaxyWatchTheme.isAllowedUserColor(
                0xFF8C78C4.toInt() // Bora Purple strap
            )
        )
        assertTrue(
            GalaxyWatchTheme.isAllowedUserColor(
                0xFFE86F28.toInt() // Ultra orange default strap
            )
        )
        assertFalse(
            GalaxyWatchTheme.isAllowedUserColor(
                0xFFCFBEE0.toInt() // old free-form custom
            )
        )
        assertFalse(
            GalaxyWatchTheme.isAllowedUserColor(
                0xFFFFFFFF.toInt()
            )
        )
    }

    @Test
    fun fullChargeTealOnlyWhileCharging() {
        // Round 583: 100% charging stays teal; unplugging
        // returns to the device colour (title/ETA switch
        // in LiveUpdateNotifier/SamsungBatteryWidgetHost).
        val base = 0xFF383D42.toInt()
        assertEquals(
            GalaxyWatchTheme.CHARGING_TEAL,
            GalaxyWatchTheme.statusColorArgb(base, 100, true)
        )
        assertEquals(
            base,
            GalaxyWatchTheme.statusColorArgb(base, 100, false)
        )
    }

    @Test
    fun skuPreviewFollowsDefaultStrap() {
        // Round 591: Watch5 40 Silver -> Bora Purple band,
        // Watch6 Gold -> cream band, Watch8 Silver ->
        // white band, Ultra Gray -> orange Marine band.
        assertEquals(
            0xFF8C78C4.toInt(),
            GalaxyWatchTheme.automaticColorArgb("SM-R900NZSAMEA", null)
        )
        assertEquals(
            0xFFD6BE96.toInt(),
            GalaxyWatchTheme.automaticColorArgb("SM-R930NZEAMEA", null)
        )
        assertEquals(
            0xFF9FAAB5.toInt(),
            GalaxyWatchTheme.automaticColorArgb("SM-L320NZSAMEA", null)
        )
        assertEquals(
            0xFFE86F28.toInt(),
            GalaxyWatchTheme.automaticColorArgb("SM-L705FDAAXAA", null)
        )
        // New strap colours are allowed user choices.
        assertTrue(
            GalaxyWatchTheme.isAllowedUserColor(0xFF7E914D.toInt())
        )
        assertTrue(
            GalaxyWatchTheme.isAllowedUserColor(0xFF454B52.toInt())
        )
    }
}
