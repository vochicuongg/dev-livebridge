package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class GalaxyBudsNowBarTextColorsTest {

    @Test fun subtitleIsSecondaryGreyInBothThemes() {
        // Round 651: like the other Now Bars, the Buds
        // device-name subtitle sits below title contrast
        // in Dark and Light instead of near-title white.
        assertEquals(
            0xFFB9C0C8.toInt(),
            GalaxyBudsNowBarTextColors.subtitleColor(
                cardNight = true
            )
        )
        assertEquals(
            0xFF646B75.toInt(),
            GalaxyBudsNowBarTextColors.subtitleColor(
                cardNight = false
            )
        )
        assertNotEquals(
            0xFFF5F7FA.toInt(),
            GalaxyBudsNowBarTextColors.subtitleColor(
                cardNight = true
            )
        )
        assertNotEquals(
            0xFF1A1C20.toInt(),
            GalaxyBudsNowBarTextColors.subtitleColor(
                cardNight = false
            )
        )
    }
}
