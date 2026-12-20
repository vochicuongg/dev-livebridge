package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GalaxyBudsBatteryEtaTest {

    private fun eta(
        model: GalaxyBudsModel = GalaxyBudsModel.BUDS3,
        part: GalaxyBudsBatteryEta.Part =
            GalaxyBudsBatteryEta.Part.LEFT,
        level: Int?,
        charging: Boolean = false,
        mode: GalaxyBudsNoiseMode? = GalaxyBudsNoiseMode.ANC,
        learnedRate: Double? = null,
        learnedWeight: Double = 0.0
    ): Int? = GalaxyBudsBatteryEta.estimateMinutes(
        model, part, level, charging, mode,
        learnedRate, learnedWeight
    )

    @Test fun buds3SpecDischargeByMode() {
        // Buds3 published: 5h ANC / 6h off.
        assertEquals(150, eta(level = 50))
        assertEquals(
            180,
            eta(level = 50, mode = GalaxyBudsNoiseMode.OFF)
        )
        assertEquals(300, eta(level = 100))
    }

    @Test fun buds3CaseIsExtraListeningTime() {
        // 24h total ANC - 5h earbud = 19h in the case.
        assertEquals(
            1140,
            eta(
                part = GalaxyBudsBatteryEta.Part.CASE,
                level = 100
            )
        )
        assertEquals(
            720,
            eta(
                part = GalaxyBudsBatteryEta.Part.CASE,
                level = 50,
                mode = GalaxyBudsNoiseMode.OFF
            )
        )
    }

    @Test fun chargingTaperMakesLastPercentSlow() {
        val at50 = eta(level = 50, charging = true)!!
        val at90 = eta(level = 90, charging = true)!!
        // Spec total 66 min: linear would say 33 / 7 min;
        // taper curve says more remains, especially near full.
        assertTrue(at50 in 34..45)
        assertTrue(at90 in 10..18)
        assertNull(eta(level = 100, charging = true))
    }

    @Test fun learnedRateBlendsWithSpecPrior() {
        // Learned drain 10%/h (idle-ish) vs spec ANC 20%/h:
        // weight 60 dominates the 10-point prior, so 50%
        // lasts close to the learned 300 min, not spec 150.
        val blended = eta(
            level = 50, learnedRate = 10.0, learnedWeight = 60.0
        )!!
        assertTrue(blended in 260..300)
        // Small weight barely moves the spec estimate.
        val slight = eta(
            level = 50, learnedRate = 10.0, learnedWeight = 2.0
        )!!
        assertTrue(slight in 150..185)
    }

    @Test fun unknownModelWaitsForHistory() {
        assertNull(
            eta(model = GalaxyBudsModel.UNKNOWN, level = 50)
        )
        assertEquals(
            150,
            eta(
                model = GalaxyBudsModel.UNKNOWN, level = 50,
                learnedRate = 20.0, learnedWeight = 30.0
            )
        )
    }

    @Test fun noLevelNoEstimate() {
        assertNull(eta(level = null))
        assertNull(eta(level = 0))
    }

    @Test fun formatRoundsHonestly() {
        assertEquals(
            "≈ 2h 30p",
            GalaxyBudsBatteryEta.formatCompact(150, false, true)
        )
        assertEquals(
            "≈ 4h 30p",
            GalaxyBudsBatteryEta.formatCompact(276, false, true)
        )
        assertEquals(
            "≈ 35p",
            GalaxyBudsBatteryEta.formatCompact(33, true, true)
        )
        assertEquals(
            "≈ 18h",
            GalaxyBudsBatteryEta.formatCompact(1080, false, true)
        )
        assertEquals(
            "≈ 1h 25m",
            GalaxyBudsBatteryEta.formatCompact(87, true, false)
        )
        // Same no-zero-pad minute form as charging Now Bar.
        assertEquals(
            "≈ 1h 5p",
            GalaxyBudsBatteryEta.formatCompact(65, true, true)
        )
    }

    @Test fun segmentLearningRejectsNoise() {
        // 5% in one hour = 5%/h learned from nothing.
        val first = GalaxyBudsBatteryEta.updatedRate(
            null, 0.0, 5, 60 * 60 * 1000L
        )!!
        assertEquals(5.0, first.first, 0.001)
        assertEquals(5.0, first.second, 0.001)
        // Too short / single point in a short window / jump.
        assertNull(
            GalaxyBudsBatteryEta.updatedRate(
                null, 0.0, 5, 60 * 1000L
            )
        )
        assertNull(
            GalaxyBudsBatteryEta.updatedRate(
                null, 0.0, 1, 10 * 60 * 1000L
            )
        )
        assertNull(
            GalaxyBudsBatteryEta.updatedRate(
                null, 0.0, 40, 5 * 60 * 1000L
            )
        )
    }
}
