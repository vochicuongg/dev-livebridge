package com.kakao.taxi.liveupdate

import android.content.Context
import android.util.Base64
import kotlin.math.roundToInt

/**
 * Round 643: remaining-time estimate for non-Galaxy
 * headphones, measured from the pair itself — never a
 * guessed prior, catalogue figure or form-factor average.
 *
 * The Bluetooth stack only reports an integer percent, and
 * many lines report it in coarse steps (70 -> 60). A rate
 * measured from an arbitrary first sighting would therefore
 * carry up to a whole step of boundary error. Instead the
 * first observed drop only marks a reporting boundary; the
 * segment from that boundary to a later drop of at least
 * [MIN_SEGMENT_POINTS] points is timed exactly, and pooled
 * segments give this pair's measured minutes-per-point.
 * Until one such segment exists there is no ETA at all;
 * instead the pill shows the honest learning slot
 * ("học N/7") in the exact place the ETA will occupy,
 * so a pair that is still being measured never looks
 * like the feature is missing. N is measurement
 * progress, not days: 0 before the first reporting
 * boundary, 1 once a boundary is anchored, then the
 * timed drop toward the 10-point segment, capped at
 * 6/7 until the segment qualifies and the numeric ETA
 * replaces it. Progress never falls back when a charge
 * or gap voids the open segment.
 *
 * A charge (level rises), a long unobserved gap
 * (disconnect / process death) or an implausible jump
 * discards the open segment. Measured history is
 * recency-capped and expires after 30 days: battery aging
 * (chai pin), temperature and a changed usage pattern all
 * change the real drain, so an old rate must not dominate
 * or outlive the pair it was measured on. Segments wholly
 * in the low band (<=30%) are also learned separately,
 * because lithium discharge and firmware percent mapping
 * are not guaranteed linear near empty. Between reporting
 * boundaries the ETA counts down by elapsed time, bounded
 * by one reporting step, and is rounded to the reporting
 * resolution instead of claiming exact minutes from a
 * coarse percent. It is still rendered with "≈": volume,
 * ANC, calls and idle time can change the future drain,
 * so no future time can be promised exactly.
 */
internal object OtherHeadphonesBatteryEta {
    const val MIN_SEGMENT_POINTS = 10
    const val MIN_SEGMENT_MINUTES = 20.0
    const val MAX_OBSERVATION_GAP_MS = 3 * 60_000L
    const val MIN_MINUTES_PER_POINT = 0.3
    const val MAX_MINUTES_PER_POINT = 90.0
    const val LOW_BAND_LEVEL = 30
    // Effective history cap: a fresh 10-point segment
    // always carries at least a third of the weight, so
    // aging or a usage change is relearned within a few
    // segments instead of being diluted by all history.
    const val MAX_EFFECTIVE_MEASURED_POINTS = 20
    const val MEASURED_HISTORY_MAX_AGE_MS =
        30L * 24 * 60 * 60_000L

    internal data class State(
        // Reporting boundary the open segment started at;
        // null while waiting for the first drop to mark one.
        val anchorLevel: Int? = null,
        val anchorAtMs: Long = 0L,
        val lastLevel: Int,
        val lastSeenAtMs: Long,
        val measuredPoints: Int = 0,
        val measuredMinutes: Double = 0.0,
        val lastDropAtMs: Long = 0L,
        val reportingStep: Int = 0,
        val lastMeasuredAtMs: Long = 0L,
        val lowMeasuredPoints: Int = 0,
        val lowMeasuredMinutes: Double = 0.0,
        // Round 644: furthest học N/7 progress reached;
        // retained across charge/gap so the slot never
        // falls back to 0/7 while re-anchoring.
        val maxLearningProgress: Int = 0
    )

    /** Measured ETA in minutes, or null until measured. */
    fun etaMinutes(
        state: State,
        level: Int,
        nowMs: Long = state.lastSeenAtMs
    ): Int? {
        if (level !in 1..100) return null
        if (state.measuredPoints < MIN_SEGMENT_POINTS ||
            state.measuredMinutes < MIN_SEGMENT_MINUTES ||
            state.lastMeasuredAtMs <= 0L ||
            nowMs - state.lastMeasuredAtMs >
            MEASURED_HISTORY_MAX_AGE_MS
        ) {
            return null
        }
        val overallRate =
            state.measuredMinutes / state.measuredPoints
        if (overallRate !in
            MIN_MINUTES_PER_POINT..MAX_MINUTES_PER_POINT
        ) {
            return null
        }
        val lowRate = if (
            state.lowMeasuredPoints >= MIN_SEGMENT_POINTS &&
            state.lowMeasuredMinutes >= MIN_SEGMENT_MINUTES
        ) {
            (state.lowMeasuredMinutes /
                state.lowMeasuredPoints).takeIf {
                it in MIN_MINUTES_PER_POINT..
                    MAX_MINUTES_PER_POINT
            }
        } else {
            null
        }
        val nonLowPoints =
            state.measuredPoints - state.lowMeasuredPoints
        val nonLowMinutes =
            state.measuredMinutes - state.lowMeasuredMinutes
        val highRate = if (
            lowRate != null &&
            nonLowPoints >= MIN_SEGMENT_POINTS &&
            nonLowMinutes >= MIN_SEGMENT_MINUTES
        ) {
            (nonLowMinutes / nonLowPoints).takeIf {
                it in MIN_MINUTES_PER_POINT..
                    MAX_MINUTES_PER_POINT
            } ?: overallRate
        } else {
            overallRate
        }
        val currentRate = if (
            level <= LOW_BAND_LEVEL && lowRate != null
        ) {
            lowRate
        } else {
            highRate
        }
        var eta = when {
            lowRate == null -> level * overallRate
            level <= LOW_BAND_LEVEL -> level * lowRate
            else -> (level - LOW_BAND_LEVEL) * highRate +
                LOW_BAND_LEVEL * lowRate
        }
        // Count down inside one reporting step: a coarse
        // pair still showing 50% half an hour after the
        // 60 -> 50 boundary is no longer at the boundary.
        // The subtraction is bounded by one step so a long
        // idle spell cannot contradict the reported level.
        if (state.lastDropAtMs > 0L &&
            level == state.lastLevel &&
            nowMs >= state.lastDropAtMs &&
            state.reportingStep > 0
        ) {
            val elapsedMinutes =
                (nowMs - state.lastDropAtMs) / 60_000.0
            eta -= minOf(
                elapsedMinutes,
                state.reportingStep * currentRate
            )
        }
        // Honest precision: a percent reported in 10-point
        // steps cannot support an exact-minute ETA.
        val rounding = when {
            state.reportingStep >= 10 -> 10
            state.reportingStep >= 5 -> 5
            else -> 5
        }
        return ((eta / rounding).roundToInt() * rounding)
            .coerceIn(
                rounding,
                100 * MAX_MINUTES_PER_POINT.toInt()
            )
    }

    private fun isMeasuredReady(
        state: State,
        nowMs: Long
    ): Boolean =
        state.measuredPoints >= MIN_SEGMENT_POINTS &&
            state.measuredMinutes >= MIN_SEGMENT_MINUTES &&
            state.lastMeasuredAtMs > 0L &&
            nowMs - state.lastMeasuredAtMs <=
            MEASURED_HISTORY_MAX_AGE_MS &&
            (state.measuredMinutes / state.measuredPoints) in
            MIN_MINUTES_PER_POINT..MAX_MINUTES_PER_POINT

    /**
     * Round 644: học N/7 progress while no numeric ETA
     * can be shown yet; null once measured (the ETA
     * itself occupies the slot) or without a percent.
     */
    fun learningProgress(
        state: State,
        level: Int,
        nowMs: Long = state.lastSeenAtMs
    ): Int? {
        if (level !in 1..100 ||
            isMeasuredReady(state, nowMs)
        ) {
            return null
        }
        val anchor = state.anchorLevel
        val candidate = if (anchor == null) {
            0
        } else {
            val drop = (anchor - level).coerceAtLeast(0)
            if (drop >= MIN_SEGMENT_POINTS) {
                6
            } else {
                1 + drop / 2
            }
        }
        return maxOf(state.maxLearningProgress, candidate)
            .coerceIn(0, 6)
    }

    /**
     * Fold one stack-percent observation into [previous]
     * and return the new state plus the ETA to display at
     * [level] (null while unmeasured).
     */
    fun observe(
        previous: State?,
        level: Int,
        nowMs: Long
    ): Pair<State, Int?> {
        if (level !in 0..100) {
            val state = previous ?: State(
                lastLevel = level, lastSeenAtMs = nowMs
            )
            return state to null
        }
        if (previous == null) {
            val state = State(
                lastLevel = level, lastSeenAtMs = nowMs
            )
            return state to null
        }
        var anchorLevel = previous.anchorLevel
        var anchorAtMs = previous.anchorAtMs
        var measuredPoints = previous.measuredPoints
        var measuredMinutes = previous.measuredMinutes
        var lastDropAtMs = previous.lastDropAtMs
        var reportingStep = previous.reportingStep
        var lastMeasuredAtMs = previous.lastMeasuredAtMs
        var lowMeasuredPoints = previous.lowMeasuredPoints
        var lowMeasuredMinutes = previous.lowMeasuredMinutes
        var maxLearningProgress =
            previous.maxLearningProgress
        if (lastMeasuredAtMs > 0L &&
            nowMs - lastMeasuredAtMs >
            MEASURED_HISTORY_MAX_AGE_MS
        ) {
            // Aged battery / changed usage: a rate older
            // than 30 days is history, not a measurement
            // of the pair as it is now. Relearn it.
            measuredPoints = 0
            measuredMinutes = 0.0
            lowMeasuredPoints = 0
            lowMeasuredMinutes = 0.0
            lastMeasuredAtMs = 0L
            maxLearningProgress = 0
        }
        val gapMs = nowMs - previous.lastSeenAtMs
        when {
            // Unobserved interval: the pair may have been
            // disconnected, idle in its case or charged.
            // Timing across it would not be a measurement.
            gapMs < 0 || gapMs > MAX_OBSERVATION_GAP_MS -> {
                anchorLevel = null
                lastDropAtMs = 0L
            }
            // Level rose: charging (or a bud swap). The open
            // segment is void; measured history stays.
            level > previous.lastLevel -> {
                anchorLevel = null
                lastDropAtMs = 0L
            }
            level < previous.lastLevel -> {
                val dropStep = previous.lastLevel - level
                if (dropStep in 1..10) {
                    reportingStep = if (reportingStep == 0) {
                        dropStep
                    } else {
                        minOf(reportingStep, dropStep)
                    }
                    lastDropAtMs = nowMs
                }
                val anchor = anchorLevel
                if (anchor == null) {
                    // This drop crossed a reporting boundary;
                    // start timing from here, count nothing yet.
                    // 100% is capped for an unknown duration,
                    // so a drop from 100 anchors at the new
                    // level exactly like any other boundary.
                    anchorLevel = level
                    anchorAtMs = nowMs
                } else {
                    val drop = anchor - level
                    val elapsedMinutes =
                        (nowMs - anchorAtMs) / 60_000.0
                    if (drop >= MIN_SEGMENT_POINTS &&
                        elapsedMinutes >= MIN_SEGMENT_MINUTES
                    ) {
                        val rate = elapsedMinutes / drop
                        if (rate in MIN_MINUTES_PER_POINT..
                            MAX_MINUTES_PER_POINT
                        ) {
                            if (measuredPoints >
                                MAX_EFFECTIVE_MEASURED_POINTS
                            ) {
                                measuredMinutes *=
                                    MAX_EFFECTIVE_MEASURED_POINTS
                                        .toDouble() /
                                        measuredPoints
                                measuredPoints =
                                    MAX_EFFECTIVE_MEASURED_POINTS
                            }
                            measuredPoints += drop
                            measuredMinutes += elapsedMinutes
                            if (anchor <= LOW_BAND_LEVEL) {
                                if (lowMeasuredPoints >
                                    MAX_EFFECTIVE_MEASURED_POINTS
                                ) {
                                    lowMeasuredMinutes *=
                                        MAX_EFFECTIVE_MEASURED_POINTS
                                            .toDouble() /
                                            lowMeasuredPoints
                                    lowMeasuredPoints =
                                        MAX_EFFECTIVE_MEASURED_POINTS
                                }
                                lowMeasuredPoints += drop
                                lowMeasuredMinutes +=
                                    elapsedMinutes
                            }
                            lastMeasuredAtMs = nowMs
                            anchorLevel = level
                            anchorAtMs = nowMs
                        } else {
                            // Too fast (swap/noise) or too slow
                            // (idle-connected) to be this pair's
                            // listening drain: discard the
                            // segment, re-anchor at this
                            // boundary, learn nothing from it.
                            anchorLevel = level
                            anchorAtMs = nowMs
                        }
                    } else if (drop >= MIN_SEGMENT_POINTS &&
                        elapsedMinutes <
                        drop * MIN_MINUTES_PER_POINT
                    ) {
                        // Implausibly fast even before the
                        // minimum segment time: do not let a
                        // longer wait launder it into a rate.
                        anchorLevel = null
                    }
                    // Otherwise the segment is still short;
                    // keep timing from the same boundary.
                }
            }
        }
        val provisional = State(
            anchorLevel = anchorLevel,
            anchorAtMs = anchorAtMs,
            lastLevel = level,
            lastSeenAtMs = nowMs,
            measuredPoints = measuredPoints,
            measuredMinutes = measuredMinutes,
            lastDropAtMs = lastDropAtMs,
            reportingStep = reportingStep,
            lastMeasuredAtMs = lastMeasuredAtMs,
            lowMeasuredPoints = lowMeasuredPoints,
            lowMeasuredMinutes = lowMeasuredMinutes,
            maxLearningProgress = maxLearningProgress
        )
        maxLearningProgress = if (
            isMeasuredReady(provisional, nowMs)
        ) {
            7
        } else {
            learningProgress(provisional, level, nowMs)
                ?: maxLearningProgress
        }
        val state = State(
            anchorLevel = anchorLevel,
            anchorAtMs = anchorAtMs,
            lastLevel = level,
            lastSeenAtMs = nowMs,
            measuredPoints = measuredPoints,
            measuredMinutes = measuredMinutes,
            lastDropAtMs = lastDropAtMs,
            reportingStep = reportingStep,
            lastMeasuredAtMs = lastMeasuredAtMs,
            lowMeasuredPoints = lowMeasuredPoints,
            lowMeasuredMinutes = lowMeasuredMinutes,
            maxLearningProgress = maxLearningProgress
        )
        return state to etaMinutes(state, level, nowMs)
    }

    fun encode(state: State): String = listOf(
        state.anchorLevel?.toString().orEmpty(),
        state.anchorAtMs.toString(),
        state.lastLevel.toString(),
        state.lastSeenAtMs.toString(),
        state.measuredPoints.toString(),
        state.measuredMinutes.toString(),
        state.lastDropAtMs.toString(),
        state.reportingStep.toString(),
        state.lastMeasuredAtMs.toString(),
        state.lowMeasuredPoints.toString(),
        state.lowMeasuredMinutes.toString(),
        state.maxLearningProgress.toString()
    ).joinToString(";")

    fun decode(raw: String?): State? {
        val parts = raw?.split(";") ?: return null
        if (parts.size != 6 && parts.size != 11 &&
            parts.size != 12
        ) {
            return null
        }
        val lastLevel = parts[2].toIntOrNull() ?: return null
        val lastSeenAtMs = parts[3].toLongOrNull() ?: return null
        val measuredPoints = parts[4].toIntOrNull() ?: return null
        val measuredMinutes =
            parts[5].toDoubleOrNull() ?: return null
        if (lastLevel !in 0..100 || measuredPoints < 0 ||
            measuredMinutes < 0.0
        ) {
            return null
        }
        return State(
            anchorLevel = parts[0].toIntOrNull()
                ?.takeIf { it in 0..100 },
            anchorAtMs = parts[1].toLongOrNull() ?: 0L,
            lastLevel = lastLevel,
            lastSeenAtMs = lastSeenAtMs,
            measuredPoints = measuredPoints,
            measuredMinutes = measuredMinutes,
            lastDropAtMs = parts.getOrNull(6)
                ?.toLongOrNull() ?: 0L,
            reportingStep = parts.getOrNull(7)
                ?.toIntOrNull()?.takeIf { it in 0..10 } ?: 0,
            // Pre-research states have no measured-at;
            // last-seen is the closest honest proxy.
            lastMeasuredAtMs = parts.getOrNull(8)
                ?.toLongOrNull() ?: lastSeenAtMs,
            lowMeasuredPoints = parts.getOrNull(9)
                ?.toIntOrNull()?.takeIf { it >= 0 } ?: 0,
            lowMeasuredMinutes = parts.getOrNull(10)
                ?.toDoubleOrNull()?.takeIf { it >= 0.0 } ?: 0.0,
            maxLearningProgress = parts.getOrNull(11)
                ?.toIntOrNull()?.takeIf { it in 0..7 } ?: 0
        )
    }

    // ---- Persistent per-pair store -----------------------

    private const val PREFS_NAME = "other_headphones_eta"
    private const val HEARTBEAT_PERSIST_MS = 60_000L
    private val cache = mutableMapOf<String, State>()
    private val persistedAtMs = mutableMapOf<String, Long>()

    /**
     * Observe [device]'s stack percent and return its
     * measured ETA minutes plus học N/7 progress while
     * unmeasured (exactly one of the two is non-null
     * when a percent exists). Called on every
     * connected-device sync (about once a second); writes
     * are throttled to real changes plus a heartbeat so a
     * process death still leaves a usable last-seen time
     * for gap detection.
     */
    @Synchronized
    fun observeDevice(
        context: Context,
        device: ConnectedDeviceInfo,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<Int?, Int?> {
        val level = device.batteryLevel
            ?: return null to null
        if (device.kind != ConnectedDeviceKind.HEADPHONES ||
            device.budsModel != null
        ) {
            return null to null
        }
        val key = storageKey(device.capsuleKey)
        val prefs = context.getSharedPreferences(
            PREFS_NAME, Context.MODE_PRIVATE
        )
        val previous = cache[key]
            ?: decode(prefs.getString(key, null))
        val (state, eta) = observe(previous, level, nowMs)
        cache[key] = state
        val materialChange = previous == null ||
            previous.anchorLevel != state.anchorLevel ||
            previous.anchorAtMs != state.anchorAtMs ||
            previous.lastLevel != state.lastLevel ||
            previous.measuredPoints != state.measuredPoints ||
            previous.measuredMinutes != state.measuredMinutes ||
            previous.lastDropAtMs != state.lastDropAtMs ||
            previous.reportingStep != state.reportingStep ||
            previous.lastMeasuredAtMs !=
            state.lastMeasuredAtMs ||
            previous.lowMeasuredPoints !=
            state.lowMeasuredPoints ||
            previous.lowMeasuredMinutes !=
            state.lowMeasuredMinutes ||
            previous.maxLearningProgress !=
            state.maxLearningProgress
        val lastPersisted = persistedAtMs[key] ?: 0L
        if (materialChange ||
            nowMs - lastPersisted >= HEARTBEAT_PERSIST_MS
        ) {
            prefs.edit().putString(key, encode(state)).apply()
            persistedAtMs[key] = nowMs
        }
        return eta to learningProgress(state, level, nowMs)
    }

    private fun storageKey(capsuleKey: String): String =
        "eta_" + Base64.encodeToString(
            capsuleKey.toByteArray(Charsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
}
