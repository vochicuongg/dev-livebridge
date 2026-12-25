package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GalaxyWatchThemeTest {
    @Test
    fun explicitColourWordWinsOverModelTheme() {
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
    fun modelThemeWhenNoColourWord() {
        assertEquals(
            0xFFB76E79.toInt(),
            GalaxyWatchTheme.automaticColorArgb(
                "Watch FE của Chí Cường", null
            )
        )
        assertEquals(
            0xFFC75B21.toInt(),
            GalaxyWatchTheme.automaticColorArgb(
                "Galaxy Watch Ultra", null
            )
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
