package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        // Round 349: below 20 points of clean evidence the
        // learned discharge rate is ignored entirely; the
        // spec figure stands alone.
        assertEquals(
            150,
            eta(level = 50, learnedRate = 10.0, learnedWeight = 2.0)
        )
        assertEquals(
            150,
            eta(level = 50, learnedRate = 10.0, learnedWeight = 19.0)
        )
        // At full evidence a slow learned rate may lift the
        // estimate at most 8% over spec (150 -> 162), never
        // to the idle-inflated figure the raw rate implies.
        assertEquals(
            162,
            eta(level = 50, learnedRate = 10.0, learnedWeight = 60.0)
        )
        // A fast learned rate (talk time / worn cell) may
        // pull it down further, bounded at -25% of spec.
        val fast = eta(
            level = 50, mode = GalaxyBudsNoiseMode.OFF,
            learnedRate = 30.0, learnedWeight = 60.0
        )!!
        assertTrue(fast in 127..135)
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

    @Test fun ownerRound348CaseSeparatesNearFull() {
        // Round 348 owner report: L 97% and R 99% both read
        // ≈5h55p because a young slow learned rate blended
        // L97 into the 359-minute cap. With insufficient
        // clean evidence the spec figures stand: off
        // 97/98/99/100% = 5h45p/5h50p/5h55p/6h.
        for ((level, text) in listOf(
            97 to "≈ 5h 45p", 98 to "≈ 5h 50p",
            99 to "≈ 5h 55p", 100 to "≈ 6h"
        )) {
            val minutes = eta(
                level = level, mode = GalaxyBudsNoiseMode.OFF,
                learnedRate = 5.0, learnedWeight = 3.0
            )!!
            assertEquals(
                text,
                GalaxyBudsBatteryEta.formatCompact(
                    minutes, false, true
                )
            )
        }
        // ANC 97% is 291 spec minutes, floored to 4h50p.
        assertEquals(
            "≈ 4h 50p",
            GalaxyBudsBatteryEta.formatCompact(
                eta(
                    level = 97, learnedRate = 5.0,
                    learnedWeight = 3.0
                )!!, false, true
            )
        )
        // R 99% charging shows time-to-full only: ~3 min by
        // the taper curve, rendered ≈5p, never a discharge
        // figure.
        val charging99 = eta(level = 99, charging = true)!!
        assertEquals(3, charging99)
        assertEquals(
            "≈ 5p",
            GalaxyBudsBatteryEta.formatCompact(
                charging99, true, true
            )
        )
        // Case 94% off is extra listening time by spec:
        // 1440 * 0.94 = 1354 min, floored to 22h30p. Kept.
        val case94 = eta(
            part = GalaxyBudsBatteryEta.Part.CASE,
            level = 94, mode = GalaxyBudsNoiseMode.OFF
        )!!
        assertEquals(1354, case94)
        assertEquals(
            "≈ 22h 30p",
            GalaxyBudsBatteryEta.formatCompact(case94, false, true)
        )
    }

    @Test fun dischargeLearningNeedsRealAudio() {
        // Worn but idle: standby, not listening evidence.
        assertEquals(
            false,
            GalaxyBudsBatteryHistory.dischargeLearningActive(
                wearing = true, charging = false,
                audioActive = false
            )
        )
        // Worn with music/call active: evidence.
        assertEquals(
            true,
            GalaxyBudsBatteryHistory.dischargeLearningActive(
                wearing = true, charging = false,
                audioActive = true
            )
        )
        // Charging or not worn never teaches discharge.
        assertEquals(
            false,
            GalaxyBudsBatteryHistory.dischargeLearningActive(
                wearing = true, charging = true,
                audioActive = true
            )
        )
        assertEquals(
            false,
            GalaxyBudsBatteryHistory.dischargeLearningActive(
                wearing = false, charging = false,
                audioActive = true
            )
        )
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

    @Test fun learningWindowNeedsSevenDaysAndEvidence() {
        val day = GalaxyBudsBatteryEta.LEARNING_DAY_MS
        val start = 1_000_000L
        // No clean anchor yet: day 0, never ready.
        val none = GalaxyBudsBatteryEta.learningState(
            null, 60.0, start
        )
        assertEquals(0, none.day)
        assertFalse(none.ready)
        // Day 0 of the window (first clean anchor): day 1.
        val first = GalaxyBudsBatteryEta.learningState(
            start, 0.0, start
        )
        assertEquals(1, first.day)
        assertFalse(first.ready)
        // Six days in, full evidence: still learning, day 7.
        val six = GalaxyBudsBatteryEta.learningState(
            start, 60.0, start + 6 * day
        )
        assertEquals(7, six.day)
        assertFalse(six.ready)
        // Seven full days but only 19 clean points: the day
        // caps at 7 and the number stays hidden.
        val thin = GalaxyBudsBatteryEta.learningState(
            start, 19.0, start + 7 * day
        )
        assertEquals(7, thin.day)
        assertFalse(thin.ready)
        // Seven days and 20 points: numeric ETA may show.
        val ready = GalaxyBudsBatteryEta.learningState(
            start, 20.0, start + 7 * day
        )
        assertEquals(7, ready.day)
        assertTrue(ready.ready)
        // Long past the week with evidence stays ready.
        assertTrue(
            GalaxyBudsBatteryEta.learningState(
                start, 25.0, start + 30 * day
            ).ready
        )
    }

    @Test fun learningBucketsSeparateModesAndCharging() {
        // Discharge ANC and off learn apart.
        assertEquals(
            "disch-anc",
            GalaxyBudsBatteryEta.learningBucket(
                GalaxyBudsBatteryEta.Part.LEFT, false,
                GalaxyBudsNoiseMode.ANC
            )
        )
        assertEquals(
            "disch-off",
            GalaxyBudsBatteryEta.learningBucket(
                GalaxyBudsBatteryEta.Part.RIGHT, false,
                GalaxyBudsNoiseMode.OFF
            )
        )
        // Earbud charging and case charging learn apart from
        // discharge; the non-charging case follows the
        // current discharge bucket instead of inventing its
        // own drain evidence.
        assertEquals(
            "chg",
            GalaxyBudsBatteryEta.learningBucket(
                GalaxyBudsBatteryEta.Part.LEFT, true,
                GalaxyBudsNoiseMode.OFF
            )
        )
        assertEquals(
            GalaxyBudsBatteryEta.Part.CASE,
            GalaxyBudsBatteryEta.learningPart(
                GalaxyBudsBatteryEta.Part.CASE, true
            )
        )
        assertEquals(
            "chg",
            GalaxyBudsBatteryEta.learningBucket(
                GalaxyBudsBatteryEta.Part.CASE, true,
                GalaxyBudsNoiseMode.OFF
            )
        )
        assertEquals(
            GalaxyBudsBatteryEta.Part.LEFT,
            GalaxyBudsBatteryEta.learningPart(
                GalaxyBudsBatteryEta.Part.CASE, false
            )
        )
        assertEquals(
            "disch-off",
            GalaxyBudsBatteryEta.learningBucket(
                GalaxyBudsBatteryEta.Part.CASE, false,
                GalaxyBudsNoiseMode.OFF
            )
        )
        // Gated by discharge learning, estimated by spec:
        // the earbud rate must not shrink case listening.
        assertFalse(
            GalaxyBudsBatteryEta.estimateUsesLearned(
                GalaxyBudsBatteryEta.Part.CASE, false
            )
        )
        assertTrue(
            GalaxyBudsBatteryEta.estimateUsesLearned(
                GalaxyBudsBatteryEta.Part.CASE, true
            )
        )
        assertTrue(
            GalaxyBudsBatteryEta.estimateUsesLearned(
                GalaxyBudsBatteryEta.Part.LEFT, false
            )
        )
    }

    @Test fun displayedLearningDayNeverDropsAcrossStates() {
        // Round 352 owner report: charging showed học 1/7,
        // unplugging fell back to học 0/7. The displayed day
        // now comes from one common pair clock; only the
        // evidence gate is bucket-local.
        val dayMs = GalaxyBudsBatteryEta.LEARNING_DAY_MS
        val start = 1_000_000L
        // First clean anchor is earbud charging: day 1.
        val charging = GalaxyBudsBatteryEta.displayLearningState(
            start, 0.0, start
        )
        assertEquals(1, charging.day)
        assertFalse(charging.ready)
        // Unplug into discharge (no evidence there yet),
        // switch ANC <-> off, look at the case: same day,
        // never 0/7 again.
        for (evidence in listOf(0.0, 5.0, 20.0)) {
            val state = GalaxyBudsBatteryEta.displayLearningState(
                start, evidence, start + 2 * dayMs
            )
            assertEquals(3, state.day)
            assertFalse(state.ready)
        }
        // Past the week, a bucket still short of evidence
        // holds học 7/7 instead of dropping or showing a
        // number; with evidence it becomes ready.
        val thin = GalaxyBudsBatteryEta.displayLearningState(
            start, 19.0, start + 9 * dayMs
        )
        assertEquals(7, thin.day)
        assertFalse(thin.ready)
        val ready = GalaxyBudsBatteryEta.displayLearningState(
            start, 20.0, start + 9 * dayMs
        )
        assertEquals(7, ready.day)
        assertTrue(ready.ready)
        // Common start is the earliest clean anchor in any
        // bucket/part; empty/zero starts do not count.
        assertEquals(
            start,
            GalaxyBudsBatteryEta.commonLearningStartedAt(
                listOf(null, 0L, start + dayMs, start)
            )
        )
        assertNull(
            GalaxyBudsBatteryEta.commonLearningStartedAt(
                listOf(null, 0L)
            )
        )
    }

    @Test fun commonLearningStartMigratesFromV4AndRestarts() {
        // Round 350 v4 data on Cường's device: only the
        // charging bucket had started; discharge/case had
        // no start and displayed 0/7. Migration adopts the
        // earliest bucket start as the common clock.
        val identity = GalaxyBudsBatteryHistory.identityKey(
            GalaxyBudsModel.BUDS3, "AA:BB"
        )
        val persisted = mapOf(
            "$identity|LEFT|chg" to "1000|99||0|1000|1000",
            "$identity|RIGHT|disch-off" to "2000|99||0|2000|0",
            "$identity|CASE|chg" to "3000|92||0|3000|0",
            // A different pair/model never inherits the clock.
            "BUDS3|CC:DD|LEFT|chg" to "500|99||0|500|500",
            "BUDS3_PRO|AA:BB|LEFT|chg" to "600|99||0|600|600"
        )
        val migrated = GalaxyBudsBatteryHistory
            .migratedCommonLearningStarts(persisted)
        assertEquals(1000L, migrated[identity])
        assertEquals(500L, migrated["BUDS3|CC:DD"])
        assertEquals(600L, migrated["BUDS3_PRO|AA:BB"])

        // Restart: the persisted common record plus bucket
        // entries round-trip, and an explicit earlier common
        // start wins over later bucket starts.
        val entry = GalaxyBudsBatteryHistory.Entry(
            anchorAtMs = 4000L,
            anchorLevel = 97,
            rate = 16.7,
            weight = 20.0,
            lastSeenMs = 4000L,
            learningStartedAtMs = 1000L
        )
        val restored = GalaxyBudsBatteryHistory
            .parsePersistedEntry(
                GalaxyBudsBatteryHistory
                    .serializePersistedEntry(entry)
            )
        assertEquals(entry, restored)
        val afterRestart = GalaxyBudsBatteryHistory
            .migratedCommonLearningStarts(
                mapOf(
                    GalaxyBudsBatteryHistory
                        .commonLearningKey(identity) to "900",
                    "$identity|LEFT|chg" to
                        GalaxyBudsBatteryHistory
                            .serializePersistedEntry(entry)
                )
            )
        assertEquals(900L, afterRestart[identity])
    }

    @Test fun learningLabelFitsEtaSlot() {
        assertEquals(
            "học 0/7",
            GalaxyBudsBatteryEta.formatLearningCompact(0, true)
        )
        assertEquals(
            "học 3/7",
            GalaxyBudsBatteryEta.formatLearningCompact(3, true)
        )
        assertEquals(
            "học 7/7",
            GalaxyBudsBatteryEta.formatLearningCompact(9, true)
        )
        // No longer than the numeric ETA it replaces, so the
        // Now Bar value column/bar/slider never move.
        assertTrue(
            GalaxyBudsBatteryEta.formatLearningCompact(7, true)
                .length <= "≈ 5h 55p".length
        )
    }
}
