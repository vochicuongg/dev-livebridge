package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class GalaxyBudsBatteryBarColorsTest {

    @Test fun chargingBarKeepsEstablishedBlue() {
        assertEquals(
            0xFF2E7CF6.toInt(),
            GalaxyBudsBatteryBarColors.fillColor(charging = true)
        )
    }

    @Test fun lowBatteryBarIsRedAtTwentyAndBelow() {
        // Round 645: battery tube only; charging keeps
        // the established blue, pill colour unchanged.
        assertEquals(
            0xFFE53935.toInt(),
            GalaxyBudsBatteryBarColors.fillColor(
                charging = false, level = 20
            )
        )
        assertEquals(
            0xFFE53935.toInt(),
            GalaxyBudsBatteryBarColors.fillColor(
                charging = false, level = 5
            )
        )
        assertEquals(
            0xFFFFFFFF.toInt(),
            GalaxyBudsBatteryBarColors.fillColor(
                charging = false, level = 21
            )
        )
        assertEquals(
            0xFF2E7CF6.toInt(),
            GalaxyBudsBatteryBarColors.fillColor(
                charging = true, level = 20
            )
        )
    }

    @Test fun notChargingBarFollowsCardTheme() {
        // Dark card keeps the established white fill.
        assertEquals(
            0xFFFFFFFF.toInt(),
            GalaxyBudsBatteryBarColors.fillColor(
                charging = false, nightMode = true
            )
        )
        // Round 648: white vanished on the pale Light Mode
        // card, so the light fill is primary dark. Charging
        // blue and low red still win in both themes.
        assertEquals(
            0xFF1A1C20.toInt(),
            GalaxyBudsBatteryBarColors.fillColor(
                charging = false, level = 98, nightMode = false
            )
        )
        assertEquals(
            0xFF2E7CF6.toInt(),
            GalaxyBudsBatteryBarColors.fillColor(
                charging = true, level = 98, nightMode = false
            )
        )
        assertEquals(
            0xFFE53935.toInt(),
            GalaxyBudsBatteryBarColors.fillColor(
                charging = false, level = 20, nightMode = false
            )
        )
    }

    @Test fun trackContrastsFillInBothThemes() {
        // Round 356 dark track unchanged. Round 651 makes
        // the Light standby/shade track a darker grey than
        // Round 648's #D7DCE3 so its frame remains visible
        // on the translucent card; locked cards still take
        // the dark track through cardNight.
        assertEquals(
            0xFF7A828F.toInt(),
            GalaxyBudsBatteryBarColors.trackColor(nightMode = true)
        )
        assertEquals(
            0xFFA9B4C1.toInt(),
            GalaxyBudsBatteryBarColors.trackColor(nightMode = false)
        )
        assertNotEquals(
            GalaxyBudsBatteryBarColors.NOT_CHARGING_FILL,
            GalaxyBudsBatteryBarColors.trackColor(nightMode = true)
        )
        assertNotEquals(
            GalaxyBudsBatteryBarColors.LIGHT_NOT_CHARGING_FILL,
            GalaxyBudsBatteryBarColors.trackColor(nightMode = false)
        )
    }
}
