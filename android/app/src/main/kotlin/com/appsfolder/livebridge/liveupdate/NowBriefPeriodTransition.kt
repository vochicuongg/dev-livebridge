package com.kakao.taxi.liveupdate

import android.content.Context
import android.provider.Settings
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * F88 amendment: smooth period-colour transition for
 * the surfaces Android cannot animate for us.
 *
 * Platform limits, audited before choosing this:
 * - The Now Bar pill is Samsung-drawn from
 *   notification extras. There is no colour-animation
 *   API, and the custom gradient RemoteView route
 *   double-rendered on device (F5) and stays dead.
 *   The only lever is re-posting the same
 *   notification id with interpolated chip colour /
 *   disc bitmap, inside the notification update
 *   budget (~5 updates/second).
 * - App widgets are RemoteViews: no view animation
 *   runs in the launcher process for our bitmaps.
 *   The only lever is updateAppWidget with an
 *   interpolated background/icon bitmap.
 *
 * So the boundary receiver starts one short
 * stepwise crossfade: six frames over 1.2s (one per
 * 240ms, inside the update budget), text/title/
 * subtitle already naming the new period from the
 * first frame while colours ease across. Native
 * evidence: REA found per-period colours/icons and
 * brief-type change re-ranking, but no native
 * period-transition animation; the 1.2s ease is a
 * clone choice, disclosed as such. Reduced motion
 * (animator duration scale 0) skips it entirely.
 */
internal object NowBriefPeriodTransition {
    const val DURATION_MS = 1200L
    val STEP_DELAYS_MS = longArrayOf(240, 480, 720, 960, 1200)

    data class Frame(
        val from: NowBriefPeriod,
        val to: NowBriefPeriod,
        /** Eased 0..1; 0 = old colours, 1 = new. */
        val fraction: Float
    )

    @Volatile
    private var from: NowBriefPeriod? = null

    @Volatile
    private var to: NowBriefPeriod? = null

    @Volatile
    private var startedAtMs: Long = 0L

    @Volatile
    private var boundaryKey: String? = null

    /**
     * Start the crossfade if [now] is within the
     * first moments of a new period (the boundary
     * alarm just fired). A sync minutes later (app
     * resume, widget wake) must snap, not replay a
     * stale transition. Returns true once per
     * boundary so the caller schedules the steps.
     */
    fun beginIfBoundary(context: Context, now: LocalDateTime): Boolean {
        if (animationsDisabled(context)) return false
        val boundary = periodStart(now)
        val elapsedMs = Duration.between(boundary, now).toMillis()
        if (elapsedMs !in 0..1500) return false
        val key = boundary.toString()
        synchronized(this) {
            if (boundaryKey == key) return false
            boundaryKey = key
            from = NowBriefPolicy.periodAt(boundary.minusSeconds(1))
            to = NowBriefPolicy.periodAt(now)
            if (from == to) return false
            startedAtMs = boundary
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
            return true
        }
    }

    /** Current frame, or null when no crossfade runs. */
    fun frame(nowMs: Long = System.currentTimeMillis()): Frame? {
        val f = from ?: return null
        val t = to ?: return null
        val elapsed = nowMs - startedAtMs
        if (elapsed < 0 || elapsed >= DURATION_MS) return null
        return Frame(f, t, ease(elapsed.toFloat() / DURATION_MS))
    }

    fun clear() {
        synchronized(this) {
            from = null
            to = null
            boundaryKey = null
            startedAtMs = 0L
        }
    }

    /** Start of the period containing [now]. */
    fun periodStart(now: LocalDateTime): LocalDateTime {
        val boundaries = listOf(22, 17, 13, 11, 5)
        for (hour in boundaries) {
            val candidate = now.toLocalDate().atTime(hour, 0)
            if (!candidate.isAfter(now)) return candidate
        }
        return now.toLocalDate().minusDays(1).atTime(22, 0)
    }

    /** Smoothstep ease, matching the page crossfade. */
    fun ease(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    fun lerpColor(from: Int, to: Int, fraction: Float): Int {
        fun channel(shift: Int): Int {
            val a = (from ushr shift) and 0xFF
            val b = (to ushr shift) and 0xFF
            return (a + (b - a) * fraction).roundToInt()
                .coerceIn(0, 255)
        }
        return (channel(24) shl 24) or (channel(16) shl 16) or
            (channel(8) shl 8) or channel(0)
    }

    private fun animationsDisabled(context: Context): Boolean =
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        }.getOrDefault(false)
}
