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

    @Test fun notChargingBarIsWhite() {
        assertEquals(
            0xFFFFFFFF.toInt(),
            GalaxyBudsBatteryBarColors.fillColor(charging = false)
        )
    }

    @Test fun trackContrastsWhiteFillInBothThemes() {
        // Round 356: brighter neutral grey on dark cards,
        // one step darker on light cards.
        assertEquals(
            0xFF7A828F.toInt(),
            GalaxyBudsBatteryBarColors.trackColor(nightMode = true)
        )
        assertEquals(
            0xFF6B7280.toInt(),
            GalaxyBudsBatteryBarColors.trackColor(nightMode = false)
        )
        assertNotEquals(
            GalaxyBudsBatteryBarColors.NOT_CHARGING_FILL,
            GalaxyBudsBatteryBarColors.trackColor(nightMode = true)
        )
        assertNotEquals(
            GalaxyBudsBatteryBarColors.NOT_CHARGING_FILL,
            GalaxyBudsBatteryBarColors.trackColor(nightMode = false)
        )
    }
}
