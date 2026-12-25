package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GalaxyWatchThemeTest {
    @Test
    fun explicitColourWordIsRecognised() {
        assertEquals(
            0xFF2B2D30.toInt(),
            GalaxyWatchTheme.automaticColorArgb(
                "Galaxy Watch FE Black", null
            )
        )
        assertEquals(
            0xFFB76E79.toInt(),
            GalaxyWatchTheme.automaticColorArgb(
                "Watch FE của Chí Cường", "Galaxy Watch FE Pink Gold"
            )
        )
    }

    @Test
    fun vietnameseColourWordIsRecognised() {
        assertEquals(
            0xFF3E6B4F.toInt(),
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
            0xFF2B2D30.toInt(),
            GalaxyWatchTheme.automaticColorArgb("SM-R861NZKAXXV", null)
        )
        assertEquals(
            0xFFB76E79.toInt(),
            GalaxyWatchTheme.automaticColorArgb("SM-R861NIDAXAA", null)
        )
        // Same ZK code, different generation: Graphite.
        assertEquals(
            0xFF4A4D52.toInt(),
            GalaxyWatchTheme.automaticColorArgb("SM-R930NZKAMEA", null)
        )
        // Unknown base/code pair stays neutral.
        assertNull(
            GalaxyWatchTheme.automaticColorArgb("SM-R999NZKAXAA", null)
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
