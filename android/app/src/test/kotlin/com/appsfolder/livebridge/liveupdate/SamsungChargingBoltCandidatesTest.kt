package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SamsungChargingBoltCandidatesTest {

    @Test fun systemUiBoltPatternsProbeFirst() {
        val candidates = SamsungDeviceIcons.chargingBoltCandidates()
        assertEquals(
            "com.android.systemui" to
                "widget_ic_battery_charging_white",
            candidates.first()
        )
        // Every bolt-specific SystemUI pattern comes before
        // the Samsung manager packages.
        val jellyIndex = candidates.indexOf(
            "com.samsung.accessory.jellymgr" to
                "widget_ic_battery_charging_white"
        )
        assertTrue(jellyIndex > 0)
        assertTrue(
            candidates.take(jellyIndex).all {
                it.first == "com.android.systemui" &&
                    it.second.contains("bolt") ||
                    it.second ==
                    "widget_ic_battery_charging_white"
            }
        )
    }

    @Test fun reaProvenManagerDrawableBeforeBroadSystemUiNames() {
        val candidates = SamsungDeviceIcons.chargingBoltCandidates()
        val jellyIndex = candidates.indexOf(
            "com.samsung.accessory.jellymgr" to
                "widget_ic_battery_charging_white"
        )
        val budsIndex = candidates.indexOf(
            "com.samsung.accessory.budsunitemgr" to
                "widget_ic_battery_charging_white"
        )
        val broadIndex = candidates.indexOf(
            "com.android.systemui" to "stat_sys_battery_charging"
        )
        assertTrue(jellyIndex >= 0)
        assertTrue(budsIndex > jellyIndex)
        // Broad names may be a whole battery glyph on some
        // builds, so they only run after the REA-proven
        // manager bolt.
        assertTrue(broadIndex > budsIndex)
    }

    @Test fun candidatesAreDistinct() {
        val candidates = SamsungDeviceIcons.chargingBoltCandidates()
        assertEquals(candidates.size, candidates.distinct().size)
    }
}
