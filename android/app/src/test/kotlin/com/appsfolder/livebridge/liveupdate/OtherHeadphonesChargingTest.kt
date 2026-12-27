package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OtherHeadphonesChargingTest {

    @Before fun reset() {
        OtherHeadphonesCharging.resetForTest()
    }

    @Test fun lowBatteryIsTwentyAndBelowNotCharging() {
        assertTrue(
            OtherHeadphonesCharging.isLowBattery(20, false)
        )
        assertTrue(
            OtherHeadphonesCharging.isLowBattery(0, false)
        )
        assertFalse(
            OtherHeadphonesCharging.isLowBattery(21, false)
        )
        // Charging keeps blue + bolt, like Watch/Fit.
        assertFalse(
            OtherHeadphonesCharging.isLowBattery(20, true)
        )
        assertFalse(
            OtherHeadphonesCharging.isLowBattery(null, false)
        )
    }

    @Test fun widgetBoltIsDirectEvidence() {
        assertTrue(
            OtherHeadphonesCharging.observe(
                "soundpeats", 70, 0L, widgetCharging = true
            )
        )
        // Explicit widget entry without bolt clears it.
        assertFalse(
            OtherHeadphonesCharging.observe(
                "soundpeats", 70, 60_000L,
                widgetCharging = false
            )
        )
    }

    @Test fun percentRiseWhileConnectedIsCharging() {
        assertFalse(
            OtherHeadphonesCharging.observe(
                "acme", 60, 0L, widgetCharging = null
            )
        )
        assertTrue(
            OtherHeadphonesCharging.observe(
                "acme", 70, 10L * 60_000L,
                widgetCharging = null
            )
        )
        // Bolt holds between coarse steps, then expires.
        assertTrue(
            OtherHeadphonesCharging.observe(
                "acme", 70, 30L * 60_000L,
                widgetCharging = null
            )
        )
        assertFalse(
            OtherHeadphonesCharging.observe(
                "acme", 70, 56L * 60_000L,
                widgetCharging = null
            )
        )
    }

    @Test fun riseAfterLongGapIsNotCharging() {
        // Charged in the case and reconnected: the rise
        // happened while unobserved, no bolt invented.
        OtherHeadphonesCharging.observe(
            "acme", 60, 0L, widgetCharging = null
        )
        assertFalse(
            OtherHeadphonesCharging.observe(
                "acme", 90, 2L * 60L * 60_000L,
                widgetCharging = null
            )
        )
    }

    @Test fun percentDropClearsBolt() {
        OtherHeadphonesCharging.observe(
            "acme", 60, 0L, widgetCharging = null
        )
        assertTrue(
            OtherHeadphonesCharging.observe(
                "acme", 70, 10L * 60_000L,
                widgetCharging = null
            )
        )
        assertFalse(
            OtherHeadphonesCharging.observe(
                "acme", 60, 20L * 60_000L,
                widgetCharging = null
            )
        )
    }

    @Test fun keyPrefersNormalizedName() {
        assertEquals(
            "soundpeats air3",
            OtherHeadphonesCharging.keyFor(
                " SOUNDPEATS Air3 ", "AA:BB"
            )
        )
        assertEquals(
            "AA:BB",
            OtherHeadphonesCharging.keyFor(null, "AA:BB")
        )
    }
}
