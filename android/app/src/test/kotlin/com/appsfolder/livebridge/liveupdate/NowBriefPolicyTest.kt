package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class NowBriefPolicyTest {

    private fun at(hour: Int, minute: Int = 0): LocalDateTime =
        LocalDateTime.of(2026, 12, 29, hour, minute)

    @Test
    fun periodBoundaries() {
        assertEquals(NowBriefPeriod.NIGHT, NowBriefPolicy.periodAt(at(4, 59)))
        assertEquals(NowBriefPeriod.MORNING, NowBriefPolicy.periodAt(at(5)))
        assertEquals(NowBriefPeriod.MORNING, NowBriefPolicy.periodAt(at(10, 59)))
        assertEquals(NowBriefPeriod.MIDDAY, NowBriefPolicy.periodAt(at(11)))
        assertEquals(NowBriefPeriod.MIDDAY, NowBriefPolicy.periodAt(at(12, 59)))
        assertEquals(NowBriefPeriod.AFTERNOON, NowBriefPolicy.periodAt(at(13)))
        assertEquals(NowBriefPeriod.AFTERNOON, NowBriefPolicy.periodAt(at(16, 11)))
        assertEquals(NowBriefPeriod.AFTERNOON, NowBriefPolicy.periodAt(at(16, 59)))
        assertEquals(NowBriefPeriod.EVENING, NowBriefPolicy.periodAt(at(17)))
        assertEquals(NowBriefPeriod.EVENING, NowBriefPolicy.periodAt(at(21, 59)))
        assertEquals(NowBriefPeriod.NIGHT, NowBriefPolicy.periodAt(at(22)))
    }

    @Test
    fun nightKeyBelongsToPreviousDateAfterMidnight() {
        assertEquals(
            "2026-12-28:NIGHT",
            NowBriefPolicy.periodKey(at(2))
        )
        assertEquals(
            "2026-12-29:NIGHT",
            NowBriefPolicy.periodKey(at(23))
        )
        assertEquals(
            "2026-12-29:MORNING",
            NowBriefPolicy.periodKey(at(6, 30))
        )
    }

    @Test
    fun disabledNeverPosts() {
        assertFalse(
            NowBriefPolicy.shouldPost(
                enabled = false,
                now = at(6, 30),
                consumedKey = null
            )
        )
    }

    @Test
    fun consumedPeriodDoesNotRepostButNextPeriodDoes() {
        val consumed = NowBriefPolicy.periodKey(at(6, 30))
        assertFalse(
            NowBriefPolicy.shouldPost(
                enabled = true,
                now = at(9),
                consumedKey = consumed
            )
        )
        assertTrue(
            NowBriefPolicy.shouldPost(
                enabled = true,
                now = at(12),
                consumedKey = consumed
            )
        )
    }

    @Test
    fun onlyCapsuleTapConsumes() {
        assertTrue(
            NowBriefPolicy.shouldConsume(NowBriefEntrySource.CAPSULE)
        )
        assertFalse(
            NowBriefPolicy.shouldConsume(NowBriefEntrySource.PREVIEW)
        )
    }

    @Test
    fun reshowAfterConsumePostsAgain() {
        // Clearing the consumed key (reshow) re-arms the
        // same period without waiting for the next boundary.
        val consumed = NowBriefPolicy.periodKey(at(3))
        assertFalse(
            NowBriefPolicy.shouldPost(
                enabled = true,
                now = at(3),
                consumedKey = consumed
            )
        )
        assertTrue(
            NowBriefPolicy.shouldPost(
                enabled = true,
                now = at(3),
                consumedKey = null
            )
        )
    }

    @Test
    fun dismissConsumesPostedPeriodOnly() {
        val morning = NowBriefPolicy.periodKey(at(6, 30))
        val day = NowBriefPolicy.periodKey(at(12))
        // Dismissing the posted period consumes it.
        assertTrue(
            NowBriefPolicy.shouldConsumeDismiss(
                dismissedKey = morning,
                postedKey = morning,
                consumedKey = null
            )
        )
        // A stale dismissal must not eat a newer period.
        assertFalse(
            NowBriefPolicy.shouldConsumeDismiss(
                dismissedKey = morning,
                postedKey = day,
                consumedKey = null
            )
        )
        // Already consumed: no double-consume.
        assertFalse(
            NowBriefPolicy.shouldConsumeDismiss(
                dismissedKey = morning,
                postedKey = morning,
                consumedKey = morning
            )
        )
        // Missing key never consumes.
        assertFalse(
            NowBriefPolicy.shouldConsumeDismiss(
                dismissedKey = null,
                postedKey = morning,
                consumedKey = null
            )
        )
    }

    @Test
    fun nextBoundaryRollsOverMidnight() {
        assertEquals(at(11), NowBriefPolicy.nextBoundary(at(6, 30)))
        assertEquals(at(13), NowBriefPolicy.nextBoundary(at(12, 30)))
        assertEquals(at(17), NowBriefPolicy.nextBoundary(at(16, 11)))
        assertEquals(at(22), NowBriefPolicy.nextBoundary(at(21)))
        assertEquals(
            LocalDateTime.of(2026, 12, 30, 5, 0),
            NowBriefPolicy.nextBoundary(at(23))
        )
        assertEquals(at(5), NowBriefPolicy.nextBoundary(at(2)))
    }

    @Test
    fun legacyDayConsumedKeyStaysConsumedThroughAfternoon() {
        assertFalse(
            NowBriefPolicy.shouldPost(
                enabled = true,
                now = at(16, 11),
                consumedKey = "2026-12-29:DAY"
            )
        )
        assertTrue(
            NowBriefPolicy.shouldPost(
                enabled = true,
                now = at(17),
                consumedKey = "2026-12-29:DAY"
            )
        )
    }

    @Test
    fun periodTransitionStepsAndColourLerp() {
        // Six frames over 1.2s: inside the ~5/s
        // notification update budget.
        assertEquals(1200L, NowBriefPeriodTransition.DURATION_MS)
        assertEquals(
            listOf(240L, 480L, 720L, 960L, 1200L),
            NowBriefPeriodTransition.STEP_DELAYS_MS.toList()
        )
        assertEquals(at(17), NowBriefPeriodTransition.periodStart(at(17)))
        assertEquals(at(17), NowBriefPeriodTransition.periodStart(at(21, 59)))
        assertEquals(
            LocalDateTime.of(2026, 12, 28, 22, 0),
            NowBriefPeriodTransition.periodStart(at(2))
        )
        assertEquals(0f, NowBriefPeriodTransition.ease(0f), 0.001f)
        assertEquals(0.5f, NowBriefPeriodTransition.ease(0.5f), 0.001f)
        assertEquals(1f, NowBriefPeriodTransition.ease(1f), 0.001f)
        assertEquals(
            0xFF000000.toInt(),
            NowBriefPeriodTransition.lerpColor(
                0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0f
            )
        )
        assertEquals(
            0xFF808080.toInt(),
            NowBriefPeriodTransition.lerpColor(
                0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0.5f
            )
        )
        assertEquals(
            0xFFFFFFFF.toInt(),
            NowBriefPeriodTransition.lerpColor(
                0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 1f
            )
        )
        NowBriefPeriodTransition.clear()
        assertNull(NowBriefPeriodTransition.frame())
    }
}
