package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BudsNowBarLayoutProfileTest {

    private fun resolve(
        sdkInt: Int,
        oneUiVersion: Int?,
        fontScale: Float = 1f,
        manufacturer: String? = "samsung"
    ) = BudsNowBarLayoutProfile.resolve(
        manufacturer = manufacturer,
        brand = manufacturer,
        sdkInt = sdkInt,
        oneUiVersion = oneUiVersion,
        fontScale = fontScale
    )

    @Test fun oneUi8AndLaterShareOneProfile() {
        for ((sdk, oneUi) in listOf(
            36 to 80_000, 36 to 85_000, 37 to 90_000, 38 to 100_000
        )) {
            val profile = resolve(sdk, oneUi)
            assertTrue(profile.fixedHead)
            assertEquals(22f, profile.rowClearanceDp, 0f)
            assertEquals(19f, profile.titleHeightDp, 0f)
            assertEquals(16f, profile.subtitleHeightDp, 0f)
        }
    }

    @Test fun hiddenOneUiVersionFallsBackToSdk36() {
        val profile = resolve(sdkInt = 36, oneUiVersion = null)
        assertTrue(profile.fixedHead)
        assertEquals(22f, profile.rowClearanceDp, 0f)
    }

    @Test fun preOneUi8KeepsRound434Head() {
        for ((sdk, oneUi) in listOf(35 to 70_000, 35 to null)) {
            val profile = resolve(sdk, oneUi)
            assertFalse(profile.fixedHead)
            assertEquals(14f, profile.rowClearanceDp, 0f)
        }
        val other = resolve(36, 80_000, manufacturer = "google")
        assertFalse(other.fixedHead)
        assertEquals(14f, other.rowClearanceDp, 0f)
    }

    @Test fun largeFontScalesClearanceAndHead() {
        val profile = resolve(36, 80_000, fontScale = 1.3f)
        assertTrue(profile.fixedHead)
        assertEquals(31f, profile.rowClearanceDp, 0f)
        assertEquals(24f, profile.titleHeightDp, 0f)
        assertEquals(20f, profile.subtitleHeightDp, 0f)
    }
}
