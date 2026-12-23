package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BudsNowBarLayoutProfileTest {
    @Test
    fun flip5DefaultFontKeepsProvenProfile() {
        val profile = BudsNowBarLayoutProfile.resolve(
            manufacturer = "samsung",
            brand = "samsung",
            model = "SM-F731B",
            device = "b5q",
            sdkInt = 36,
            oneUiVersion = 80_000,
            fontScale = 1f
        )
        assertEquals("flip5-proven", profile.name)
        assertEquals(14f, profile.rowClearanceDp, 0.001f)
        assertFalse(profile.fixedHead)
    }

    @Test
    fun otherOneUi8GetsDeeperFixedHead() {
        val profile = BudsNowBarLayoutProfile.resolve(
            manufacturer = "samsung",
            brand = "samsung",
            model = "SM-S928B",
            device = "e3q",
            sdkInt = 36,
            oneUiVersion = 80_000,
            fontScale = 1f
        )
        assertEquals("samsung-oneui8", profile.name)
        assertEquals(22f, profile.rowClearanceDp, 0.001f)
        assertTrue(profile.fixedHead)
        assertEquals(19f, profile.titleHeightDp, 0.001f)
        assertEquals(16f, profile.subtitleHeightDp, 0.001f)
    }

    @Test
    fun oneUi7AndLargeFontScaleClearance() {
        val profile = BudsNowBarLayoutProfile.resolve(
            manufacturer = "samsung",
            brand = "samsung",
            model = "SM-A556E",
            device = "a55x",
            sdkInt = 35,
            oneUiVersion = 70_000,
            fontScale = 1.3f
        )
        assertEquals("samsung-oneui7", profile.name)
        assertEquals(31f, profile.rowClearanceDp, 0.001f)
        assertEquals(24f, profile.titleHeightDp, 0.001f)
        assertEquals(20f, profile.subtitleHeightDp, 0.001f)
    }

    @Test
    fun flip5LargeFontUsesAdaptiveProfile() {
        val profile = BudsNowBarLayoutProfile.resolve(
            manufacturer = "samsung",
            brand = "samsung",
            model = "SM-F731B",
            device = "b5q",
            sdkInt = 36,
            oneUiVersion = 80_000,
            fontScale = 1.3f
        )
        assertTrue(profile.fixedHead)
        assertEquals(31f, profile.rowClearanceDp, 0.001f)
    }
}
