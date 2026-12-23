package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BudsNowBarLayoutProfileTest {
    private fun profile(
        model: String,
        device: String,
        sdkInt: Int,
        oneUiVersion: Int?,
        fontScale: Float = 1f
    ) = BudsNowBarLayoutProfile.resolve(
        manufacturer = "samsung",
        brand = "samsung",
        model = model,
        device = device,
        sdkInt = sdkInt,
        oneUiVersion = oneUiVersion,
        fontScale = fontScale
    )

    @Test
    fun everyModernInterfaceUsesStandardHeadProfile() {
        val cases = listOf(
            profile("SM-F731B", "b5q", 36, 80_000),
            profile("SM-F731B", "b5q", 37, 90_000),
            profile("SM-A556E", "a55x", 35, 70_000),
            profile("SM-S928B", "e3q", 36, 80_000),
            profile("SM-S948B", "m3q", 37, 90_000),
            profile("SM-S958B", "future", 38, 100_000),
            profile("SM-S948B", "m3q", 37, null),
            profile("SM-F731B", "b5q", 36, 80_000, fontScale = 1.3f),
            profile("SM-S948B", "m3q", 37, 90_000, fontScale = 1.5f)
        )
        for (profile in cases) {
            assertTrue(profile.name, profile.structuralExpandedSlot)
            assertFalse(profile.name, profile.fixedHead)
            assertTrue(profile.name, profile.rowClearanceDp >= 10f)
        }
    }

    @Test
    fun legacyInterfaceKeepsGuardedChronometerProfile() {
        val profile = profile("SM-S918B", "dm3q", 34, 60_000)
        assertFalse(profile.structuralExpandedSlot)
        assertTrue(profile.fixedHead)
        assertEquals(24f, profile.rowClearanceDp, 0.001f)
        val largeFont = profile(
            "SM-S918B", "dm3q", 34, 60_000, fontScale = 1.3f
        )
        assertEquals(33f, largeFont.rowClearanceDp, 0.001f)
    }
}
