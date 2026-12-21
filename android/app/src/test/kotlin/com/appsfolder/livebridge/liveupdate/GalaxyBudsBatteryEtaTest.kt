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
        // Round 347: learned drain 10%/h is below the plausible
        // band for ANC spec 20%/h (low bound 13%/h = standby),
        // so it is clamped to 13%/h before blending: 50% lasts
        // ~219 min, not the idle-inflated 300.
        val blended = eta(
            level = 50, learnedRate = 10.0, learnedWeight = 60.0
        )!!
        assertTrue(blended in 200..240)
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
        // Round 348: discharge floors to 5 min.
        assertEquals(
            "≈ 4h 35p",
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
        // Too short / small move / jump.
        assertNull(
            GalaxyBudsBatteryEta.updatedRate(
                null, 0.0, 5, 60 * 1000L
            )
        )
        assertNull(
            GalaxyBudsBatteryEta.updatedRate(
                null, 0.0, 2, 60 * 60 * 1000L
            )
        )
        assertNull(
            GalaxyBudsBatteryEta.updatedRate(
                null, 0.0, 40, 5 * 60 * 1000L
            )
        )
        // Idle-rate segment (3%/h) rejected by the spec band
        // for Buds3 off (low bound ~10.8%/h).
        val bounds = GalaxyBudsBatteryEta.rateBounds(
            GalaxyBudsModel.BUDS3,
            GalaxyBudsBatteryEta.Part.LEFT,
            charging = false,
            mode = GalaxyBudsNoiseMode.OFF
        )
        assertTrue(bounds.first in 10.0..11.5)
        assertTrue(bounds.second in 29.0..31.0)
        assertNull(
            GalaxyBudsBatteryEta.updatedRate(
                null, 0.0, 3, 60 * 60 * 1000L,
                bounds.first, bounds.second
            )
        )
        // Real listening segment inside the band learns.
        val real = GalaxyBudsBatteryEta.updatedRate(
            null, 0.0, 8, 30 * 60 * 1000L,
            bounds.first, bounds.second
        )!!
        assertEquals(16.0, real.first, 0.001)
    }

    @Test fun ownerScreenshotCaseIsMonotonicAndCapped() {
        // Round 344 screenshot: Tắt, L 97% showed ≈6h15p and
        // R 98% ≈6h. Spec-only now reads 349 / 353 min.
        val left = eta(level = 97, mode = GalaxyBudsNoiseMode.OFF)!!
        val right = eta(level = 98, mode = GalaxyBudsNoiseMode.OFF)!!
        assertEquals(349, left)
        assertEquals(353, right)
        assertTrue(left < right)
        assertEquals(
            "≈ 5h 45p",
            GalaxyBudsBatteryEta.formatCompact(left, false, true)
        )
        assertEquals(
            "≈ 5h 50p",
            GalaxyBudsBatteryEta.formatCompact(right, false, true)
        )
        // Even a dirty slow learned rate at full weight can
        // neither exceed the 6h spec ceiling nor invert L/R
        // when both share the pooled rate.
        val dirtyLeft = eta(
            level = 97, mode = GalaxyBudsNoiseMode.OFF,
            learnedRate = 5.0, learnedWeight = 60.0
        )!!
        val dirtyRight = eta(
            level = 98, mode = GalaxyBudsNoiseMode.OFF,
            learnedRate = 5.0, learnedWeight = 60.0
        )!!
        assertTrue(dirtyLeft <= 360)
        assertTrue(dirtyLeft <= dirtyRight)
    }

    @Test fun nearFullPercentStaysBelowFullSpec() {
        // Round 348 owner report: L 98% and R 99% both read
        // ≈6h. Spec-only off is 353 / 356 min; flooring to
        // 5 min separates them and reserves 6h for 100%.
        val off98 = eta(level = 98, mode = GalaxyBudsNoiseMode.OFF)!!
        val off99 = eta(level = 99, mode = GalaxyBudsNoiseMode.OFF)!!
        val off100 = eta(level = 100, mode = GalaxyBudsNoiseMode.OFF)!!
        assertEquals(353, off98)
        assertEquals(356, off99)
        assertEquals(360, off100)
        assertEquals(
            "≈ 5h 50p",
            GalaxyBudsBatteryEta.formatCompact(off98, false, true)
        )
        assertEquals(
            "≈ 5h 55p",
            GalaxyBudsBatteryEta.formatCompact(off99, false, true)
        )
        assertEquals(
            "≈ 6h",
            GalaxyBudsBatteryEta.formatCompact(off100, false, true)
        )
        // ANC: 294 / 297 / 300 min.
        val anc98 = eta(level = 98)!!
        val anc99 = eta(level = 99)!!
        val anc100 = eta(level = 100)!!
        assertEquals(
            "≈ 4h 50p",
            GalaxyBudsBatteryEta.formatCompact(anc98, false, true)
        )
        assertEquals(
            "≈ 4h 55p",
            GalaxyBudsBatteryEta.formatCompact(anc99, false, true)
        )
        assertEquals(
            "≈ 5h",
            GalaxyBudsBatteryEta.formatCompact(anc100, false, true)
        )
        // A dirty slow learned rate below 100% still cannot
        // reach the full-charge figure on either mode.
        for (mode in listOf(
            GalaxyBudsNoiseMode.OFF, GalaxyBudsNoiseMode.ANC
        )) {
            val full = eta(level = 100, mode = mode)!!
            for (level in listOf(98, 99)) {
                val dirty = eta(
                    level = level, mode = mode,
                    learnedRate = 5.0, learnedWeight = 60.0
                )!!
                assertTrue(dirty < full)
            }
        }
    }

    @Test fun chargingLearnedRateKeepsTaper() {
        // Fast early-charge rate must not promise a linear
        // finish at 90%: taper keeps several minutes.
        val at90 = eta(
            level = 90, charging = true,
            learnedRate = 200.0, learnedWeight = 60.0
        )!!
        assertTrue(at90 in 5..14)
    }
}
