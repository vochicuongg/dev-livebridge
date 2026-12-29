package com.kakao.taxi.liveupdate

import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Feature F1: Now Brief period policy.
 *
 * Pure logic, no Android dependencies, so the once-per-period
 * rule can be unit tested. A brief belongs to one of five
 * periods; the night period that starts before midnight keeps
 * owning the small hours after midnight, so its key carries
 * the previous date.
 */
internal enum class NowBriefPeriod {
    MORNING,
    MIDDAY,
    AFTERNOON,
    EVENING,
    NIGHT
}

/** Feature F2: how the Brief page was opened. */
internal enum class NowBriefEntrySource {
    PREVIEW,
    CAPSULE
}

internal object NowBriefPolicy {

    /**
     * Only a capsule tap consumes the period. Opening the
     * settings preview is a look, not a read, so it must
     * leave the pill standing.
     */
    fun shouldConsume(entry: NowBriefEntrySource): Boolean =
        entry == NowBriefEntrySource.CAPSULE

    /**
     * Feature F5b: swipe-dismissing the capsule consumes
     * that period, like opening it (Samsung behaviour: the
     * pill stays until opened or dismissed, then returns
     * next period). Only the period actually posted may be
     * consumed: a stale deleteIntent from a previous
     * period's notification, or one already consumed, must
     * not eat the current period.
     */
    fun shouldConsumeDismiss(
        dismissedKey: String?,
        postedKey: String?,
        consumedKey: String?
    ): Boolean =
        dismissedKey != null &&
            dismissedKey == postedKey &&
            dismissedKey != consumedKey

    fun periodAt(now: LocalDateTime): NowBriefPeriod =
        when (now.hour) {
            in 5..10 -> NowBriefPeriod.MORNING
            in 11..12 -> NowBriefPeriod.MIDDAY
            in 13..16 -> NowBriefPeriod.AFTERNOON
            in 17..21 -> NowBriefPeriod.EVENING
            else -> NowBriefPeriod.NIGHT
        }

    /** Stable identity of the brief for [now], e.g. "2026-12-29:MORNING". */
    fun periodKey(now: LocalDateTime): String {
        val date: LocalDate = if (now.hour < 5) {
            now.toLocalDate().minusDays(1)
        } else {
            now.toLocalDate()
        }
        return "$date:${periodAt(now).name}"
    }

    /**
     * The capsule may be (re)posted only when the feature is on
     * and this period's brief has not been consumed by opening
     * it. Re-posting the same period is a dedupe refresh of the
     * same notification id, never a second capsule.
     */
    fun shouldPost(
        enabled: Boolean,
        now: LocalDateTime,
        consumedKey: String?
    ): Boolean {
        if (!enabled) return false
        // F39 migration: builds before the midday/afternoon
        // split stored one DAY key for 11:00-17:00. A consumed
        // legacy DAY brief must stay consumed for the rest of
        // that span, not reappear as a new afternoon pill.
        val legacyDayKey = "${now.toLocalDate()}:DAY"
        if ((periodAt(now) == NowBriefPeriod.MIDDAY ||
                periodAt(now) == NowBriefPeriod.AFTERNOON) &&
            consumedKey == legacyDayKey
        ) {
            return false
        }
        return consumedKey != periodKey(now)
    }

    /** Next period boundary strictly after [now], for the wake-up alarm. */
    fun nextBoundary(now: LocalDateTime): LocalDateTime {
        val boundaries = listOf(5, 11, 13, 17, 22)
        for (hour in boundaries) {
            val candidate = now.toLocalDate().atTime(hour, 0)
            if (candidate.isAfter(now)) return candidate
        }
        return now.toLocalDate().plusDays(1).atTime(5, 0)
    }
}
