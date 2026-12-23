package com.kakao.taxi.liveupdate

import com.kakao.taxi.liveupdate.SamsungNowBarRemoteViewRouting.Source
import org.junit.Assert.assertEquals
import org.junit.Test

class SamsungNowBarRemoteViewRoutingTest {
    @Test
    fun fullBodyUsesChronometerSlotOnlyOnEveryModernRelease() {
        for (sdk in listOf(35, 36, 37, 38, 40)) {
            val routing = SamsungNowBarRemoteViewRouting.decide(
                sdkInt = sdk,
                hasExplicitChronometer = false,
                hasExplicitExpanded = false,
                hasFallback = true,
                suppressed = false,
                fullCustomBody = true
            )
            // Round 455: body in the single
            // chronometer slot at position 0; plugin
            // default two-line pill, standard head
            // above the body in the opened card.
            assertEquals(Source.FALLBACK, routing.chronometer)
            assertEquals(Source.NONE, routing.expanded)
        }
    }

    @Test
    fun sourceBodyKeepsStandardCardChronometerRoute() {
        val routing = SamsungNowBarRemoteViewRouting.decide(
            sdkInt = 37,
            hasExplicitChronometer = false,
            hasExplicitExpanded = false,
            hasFallback = true,
            suppressed = false
        )
        assertEquals(Source.FALLBACK, routing.chronometer)
        assertEquals(Source.NONE, routing.expanded)
    }

    @Test
    fun explicitSlotsArePreserved() {
        val routing = SamsungNowBarRemoteViewRouting.decide(
            sdkInt = 37,
            hasExplicitChronometer = true,
            hasExplicitExpanded = true,
            hasFallback = true,
            suppressed = false
        )
        assertEquals(Source.EXPLICIT_CHRONOMETER, routing.chronometer)
        assertEquals(Source.EXPLICIT_EXPANDED, routing.expanded)
    }

    @Test
    fun legacyAndSuppressedRoutes() {
        val legacy = SamsungNowBarRemoteViewRouting.decide(
            sdkInt = 34,
            hasExplicitChronometer = false,
            hasExplicitExpanded = false,
            hasFallback = true,
            suppressed = false
        )
        assertEquals(Source.FALLBACK, legacy.chronometer)
        assertEquals(Source.NONE, legacy.expanded)

        val suppressed = SamsungNowBarRemoteViewRouting.decide(
            sdkInt = 37,
            hasExplicitChronometer = true,
            hasExplicitExpanded = true,
            hasFallback = true,
            suppressed = true
        )
        assertEquals(Source.NONE, suppressed.chronometer)
        assertEquals(Source.NONE, suppressed.expanded)
    }
}
