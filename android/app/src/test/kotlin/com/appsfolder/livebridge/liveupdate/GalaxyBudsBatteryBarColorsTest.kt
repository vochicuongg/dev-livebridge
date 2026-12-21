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

    @Test fun notChargingBarIsWhite() {
        assertEquals(
            0xFFFFFFFF.toInt(),
            GalaxyBudsBatteryBarColors.fillColor(charging = false)
        )
    }

    @Test fun trackContrastsWhiteFillInBothThemes() {
        assertNotEquals(
            GalaxyBudsBatteryBarColors.NOT_CHARGING_FILL,
            GalaxyBudsBatteryBarColors.trackColor(nightMode = true)
        )
        assertNotEquals(
            GalaxyBudsBatteryBarColors.NOT_CHARGING_FILL,
            GalaxyBudsBatteryBarColors.trackColor(nightMode = false)
        )
        assertNotEquals(
            GalaxyBudsBatteryBarColors.trackColor(nightMode = true),
            GalaxyBudsBatteryBarColors.trackColor(nightMode = false)
        )
    }
}
