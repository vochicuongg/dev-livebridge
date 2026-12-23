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
            // Round 445: subtitle flush with Samsung's
            // title by structure, never a negative margin
            // into parent padding (clipToPadding cut the
            // name head on device).
            assertEquals(
                profile.name, 0f,
                profile.contentHorizontalPaddingDp, 0.001f
            )
            assertEquals(
                profile.name, 0f,
                profile.subtitleStartMarginDp, 0.001f
            )
            assertEquals(
                profile.name, 16f, profile.bodyInsetDp, 0.001f
            )
            // Round 462: Title line box grows 6dp to
            // lower its baseline; subtitle margin
            // drops the same 6dp, so subtitle and
            // first row keep Round 461 depth and no
            // thừa chân returns.
            assertEquals(
                profile.name, 0f,
                profile.subtitleTopMarginDp, 0.001f
            )
            assertEquals(
                profile.name, 6f,
                profile.titleLineHeightExtraDp, 0.001f
            )
            assertTrue(
                profile.name,
                profile.titleLineHeightExtraDp +
                    profile.subtitleTopMarginDp +
                    profile.rowClearanceDp >= 22f
            )
        }
    }

    @Test
    fun longSubtitleShrinksToFit() {
        assertEquals(
            13f,
            BudsNowBarLayoutProfile.subtitleTextSizeSp(
                "Buds3 · Tai nghe", 240f
            ),
            0.001f
        )
        val shrunk = BudsNowBarLayoutProfile.subtitleTextSizeSp(
            "Galaxy Buds3 Pro (Giả lập) · Tai nghe", 210f
        )
        assertTrue(shrunk < 13f)
        assertTrue(shrunk >= 9f)
        assertEquals(
            9f,
            BudsNowBarLayoutProfile.subtitleTextSizeSp(
                "A very long device name that cannot fit · Tai nghe",
                120f
            ),
            0.001f
        )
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
