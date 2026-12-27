package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OtherHeadphonesBatteryEtaTest {
    private val minute = 60_000L

    @Test fun noEtaBeforeAnyMeasuredSegment() {
        var (state, eta) =
            OtherHeadphonesBatteryEta.observe(null, 70, 0L)
        assertNull(eta)
        // First drop only marks a reporting boundary.
        val firstDrop =
            OtherHeadphonesBatteryEta.observe(state, 60, 30 * minute)
        state = firstDrop.first
        assertNull(firstDrop.second)
        // Still inside the segment: no guessing.
        val inside =
            OtherHeadphonesBatteryEta.observe(state, 60, 60 * minute)
        assertNull(inside.second)
    }

    @Test fun learningProgressOccupiesEtaSlotUntilMeasured() {
        // Round 644: học 0/7 at first sighting, 1/7 once
        // the first drop anchors a boundary, then the
        // timed drop; numeric ETA replaces 7/7.
        var state = OtherHeadphonesBatteryEta
            .observe(null, 70, 0L).first
        assertEquals(
            0,
            OtherHeadphonesBatteryEta
                .learningProgress(state, 70, 0L)
        )
        state = OtherHeadphonesBatteryEta
            .observe(state, 60, 10 * minute).first
        assertEquals(
            1,
            OtherHeadphonesBatteryEta
                .learningProgress(state, 60, 10 * minute)
        )
        // Charge voids the segment but progress holds.
        val charged = OtherHeadphonesBatteryEta
            .observe(state, 90, 12 * minute).first
        assertEquals(
            1,
            OtherHeadphonesBatteryEta
                .learningProgress(charged, 90, 12 * minute)
        )
        val (measured, eta) = OtherHeadphonesBatteryEta
            .observe(state, 50, 70 * minute)
        assertEquals(300, eta)
        assertNull(
            OtherHeadphonesBatteryEta
                .learningProgress(measured, 50, 70 * minute)
        )
    }

    @Test fun learningProgressCountsTimedDrop() {
        var state = OtherHeadphonesBatteryEta
            .observe(null, 82, 0L).first
        state = OtherHeadphonesBatteryEta
            .observe(state, 81, 4 * minute).first
        state = OtherHeadphonesBatteryEta
            .observe(state, 75, 28 * minute).first
        // Anchored at 81, timed drop 6 points: 1 + 6/2.
        assertEquals(
            4,
            OtherHeadphonesBatteryEta
                .learningProgress(state, 75, 28 * minute)
        )
    }

    @Test fun coarseStepSegmentIsTimedBoundaryToBoundary() {
        var state = OtherHeadphonesBatteryEta
            .observe(null, 70, 0L).first
        state = OtherHeadphonesBatteryEta
            .observe(state, 60, 10 * minute).first
        // 60 -> 50 took exactly 60 minutes: 6 min/point,
        // so 50% measures 300 minutes remaining.
        val (next, eta) = OtherHeadphonesBatteryEta
            .observe(state, 50, 70 * minute)
        assertEquals(300, eta)
        assertEquals(10, next.measuredPoints)
    }

    @Test fun onePercentStepsPoolIntoOneRate() {
        var state = OtherHeadphonesBatteryEta
            .observe(null, 82, 0L).first
        state = OtherHeadphonesBatteryEta
            .observe(state, 81, 4 * minute).first
        val (_, eta) = OtherHeadphonesBatteryEta
            .observe(state, 71, 44 * minute)
        // 10 points in 40 minutes = 4 min/point;
        // 71 x 4 = 284, shown at honest 5-minute
        // precision.
        assertEquals(285, eta)
    }

    @Test fun chargeAndGapVoidOpenSegmentButKeepMeasured() {
        var state = OtherHeadphonesBatteryEta
            .observe(null, 70, 0L).first
        state = OtherHeadphonesBatteryEta
            .observe(state, 60, 10 * minute).first
        state = OtherHeadphonesBatteryEta
            .observe(state, 50, 70 * minute).first
        // Charged back up: open segment void, ETA still
        // from the measured rate (6 min/point).
        val charged = OtherHeadphonesBatteryEta
            .observe(state, 90, 80 * minute)
        assertEquals(540, charged.second)
        assertNull(charged.first.anchorLevel)
        // Long unobserved gap: no timing across it.
        val gapped = OtherHeadphonesBatteryEta
            .observe(charged.first, 80, 80 * minute + 60 * minute)
        assertNull(gapped.first.anchorLevel)
        assertEquals(480, gapped.second)
    }

    @Test fun implausibleDropsLearnNothing() {
        var state = OtherHeadphonesBatteryEta
            .observe(null, 90, 0L).first
        state = OtherHeadphonesBatteryEta
            .observe(state, 80, 10 * minute).first
        // 80 -> 60 in 2 minutes is a swap/noise, not drain.
        val jumped = OtherHeadphonesBatteryEta
            .observe(state, 60, 12 * minute)
        assertNull(jumped.second)
        assertEquals(0, jumped.first.measuredPoints)
    }

    @Test fun encodeDecodeRoundTrips() {
        val state = OtherHeadphonesBatteryEta.State(
            anchorLevel = 60,
            anchorAtMs = 123L,
            lastLevel = 55,
            lastSeenAtMs = 456L,
            measuredPoints = 20,
            measuredMinutes = 120.0,
            lastDropAtMs = 400L,
            reportingStep = 10,
            lastMeasuredAtMs = 456L,
            lowMeasuredPoints = 10,
            lowMeasuredMinutes = 30.0,
            maxLearningProgress = 4
        )
        assertEquals(
            state,
            OtherHeadphonesBatteryEta.decode(
                OtherHeadphonesBatteryEta.encode(state)
            )
        )
        assertNull(OtherHeadphonesBatteryEta.decode("garbage"))
        assertNull(OtherHeadphonesBatteryEta.decode(null))
    }

    @Test fun recentSegmentOutweighsAgedHistory() {
        // Chai pin / changed usage: history measured
        // 6 min/point, the fresh segment measures
        // 3 min/point. Recency cap (20 effective points)
        // makes the rate (120 + 30) / 30 = 5, not the
        // all-history 630 / 110.
        var state = OtherHeadphonesBatteryEta.State(
            anchorLevel = 60,
            anchorAtMs = 0L,
            lastLevel = 60,
            lastSeenAtMs = 0L,
            measuredPoints = 100,
            measuredMinutes = 600.0,
            reportingStep = 10,
            lastMeasuredAtMs = 0L
        )
        val (_, eta) = OtherHeadphonesBatteryEta
            .observe(state, 50, 30 * minute)
        assertEquals(250, eta)
    }

    @Test fun etaCountsDownInsideCoarseStep() {
        var state = OtherHeadphonesBatteryEta
            .observe(null, 70, 0L).first
        state = OtherHeadphonesBatteryEta
            .observe(state, 60, 10 * minute).first
        state = OtherHeadphonesBatteryEta
            .observe(state, 50, 70 * minute).first
        // 24 minutes after the 60 -> 50 boundary the
        // pair still reports 50%, but 300 - 24 = 276,
        // shown as 280 at 10-minute precision.
        val inside = OtherHeadphonesBatteryEta
            .observe(state, 50, 94 * minute)
        assertEquals(280, inside.second)
        // Bounded by one step: a long idle spell cannot
        // push the estimate below (50 - 10) x 6 = 240.
        val idle = OtherHeadphonesBatteryEta
            .observe(inside.first, 50, 300 * minute)
        assertEquals(240, idle.second)
    }

    @Test fun staleMeasuredHistoryExpires() {
        val now = 40L * 24 * 60 * minute
        val state = OtherHeadphonesBatteryEta.State(
            lastLevel = 50,
            lastSeenAtMs = now - minute,
            measuredPoints = 10,
            measuredMinutes = 60.0,
            reportingStep = 10,
            lastMeasuredAtMs = now - 31L * 24 * 60 * minute
        )
        val (_, eta) = OtherHeadphonesBatteryEta
            .observe(state, 50, now)
        assertNull(eta)
    }

    @Test fun lowBandRateIsPiecewise() {
        // Non-low rate 7.5 min/point, low-band rate
        // 3 min/point: 50% = 20 x 7.5 + 30 x 3 = 240.
        val state = OtherHeadphonesBatteryEta.State(
            lastLevel = 50,
            lastSeenAtMs = 100 * minute,
            measuredPoints = 30,
            measuredMinutes = 180.0,
            lastDropAtMs = 100 * minute,
            reportingStep = 10,
            lastMeasuredAtMs = 100 * minute,
            lowMeasuredPoints = 10,
            lowMeasuredMinutes = 30.0,
            maxLearningProgress = 4
        )
        assertEquals(
            240,
            OtherHeadphonesBatteryEta
                .etaMinutes(state, 50, 100 * minute)
        )
        assertEquals(
            60,
            OtherHeadphonesBatteryEta
                .etaMinutes(state, 20, 100 * minute)
        )
    }
}
