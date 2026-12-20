package com.kakao.taxi.liveupdate

import android.content.Context
import android.util.Log
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Round 342: estimated battery time for Galaxy Buds.
 *
 * Firmware reports only integer percent + charging flags; there
 * is no ETA/voltage/current field in the SPP status frames, so
 * this is an estimate, always rendered with "≈". Two inputs:
 *
 * 1. Model specs: Samsung's published playback time (ANC /
 *    off) and the extra listening time the case adds
 *    (published total minus earbud time). Models without a
 *    proven spec table entry get no discharge estimate until
 *    history learning has a rate for the pair (never guess a
 *    spec). Charging uses the model's charge time when known
 *    (Buds3), else a generic prior (earbud ~65 min, case
 *    ~110 min) that learning quickly overrides.
 * 2. History learning ([GalaxyBudsBatteryHistory]): observed
 *    percent-per-hour per pair/part/state bucket, blended
 *    with the spec prior. The prior weighs as 10 observed
 *    percent-points, so after a session that moved ~10% the
 *    pair's own rate counts as much as the spec, and after
 *    ~60 points it dominates.
 *
 * Semantics: earbud discharging = listening time left at the
 * current noise mode; earbud/case charging = time to full;
 * case not charging = extra listening time the case still
 * holds (its idle drain while earbuds are worn is not a
 * meaningful "time to empty").
 */
internal object GalaxyBudsBatteryEta {

    enum class Part { LEFT, RIGHT, CASE }

    private data class Spec(
        val earbudAncMinutes: Int,
        val earbudOffMinutes: Int,
        val caseAncMinutes: Int,
        val caseOffMinutes: Int,
        val earbudChargeMinutes: Int? = null,
        val caseChargeMinutes: Int? = null
    )

    // Samsung published playback / total-with-case figures.
    // Case minutes = total - earbud (extra listening in case).
    // Ambient/adaptive discharge uses the ANC figure (closest
    // published number). Buds/Buds+ have no ANC: both columns
    // are the single published playback time.
    private val SPECS = mapOf(
        GalaxyBudsModel.BUDS to Spec(360, 360, 420, 420),
        GalaxyBudsModel.BUDS_PLUS to Spec(660, 660, 660, 660),
        GalaxyBudsModel.BUDS_LIVE to Spec(360, 480, 900, 1260),
        GalaxyBudsModel.BUDS_PRO to Spec(300, 480, 780, 1200),
        GalaxyBudsModel.BUDS2 to Spec(300, 450, 900, 1290),
        GalaxyBudsModel.BUDS2_PRO to Spec(300, 480, 780, 1260),
        GalaxyBudsModel.BUDS_FE to Spec(360, 510, 900, 1290),
        // Buds3: 5h ANC / 6h off, 24h / 30h with case;
        // charge ~1.1h earbuds, ~1.45h case.
        GalaxyBudsModel.BUDS3 to Spec(300, 360, 1140, 1440, 66, 87),
        GalaxyBudsModel.BUDS3_PRO to Spec(360, 420, 1200, 1380)
        // BUDS3_FE / BUDS_CORE / BUDS4 / BUDS4_PRO / UNKNOWN:
        // no proven spec table here; discharge ETA waits for
        // learned history instead of inventing a spec.
    )

    private const val GENERIC_EARBUD_CHARGE_MINUTES = 65
    private const val GENERIC_CASE_CHARGE_MINUTES = 110
    private const val PRIOR_WEIGHT = 10.0

    /**
     * Estimated minutes remaining (discharge) or to full
     * (charging), or null when there is nothing honest to
     * show (no level, already full, no spec and no learned
     * rate yet).
     */
    fun estimateMinutes(
        model: GalaxyBudsModel,
        part: Part,
        level: Int?,
        charging: Boolean,
        mode: GalaxyBudsNoiseMode?,
        learnedRatePercentPerHour: Double? = null,
        learnedWeight: Double = 0.0
    ): Int? {
        if (level == null || level !in 1..100) return null
        if (charging && level >= 100) return null
        val spec = SPECS[model]
        val off = mode == GalaxyBudsNoiseMode.OFF
        val specTotalMinutes: Int? = when {
            part == Part.CASE && charging ->
                spec?.caseChargeMinutes ?: GENERIC_CASE_CHARGE_MINUTES
            part == Part.CASE ->
                spec?.let { if (off) it.caseOffMinutes else it.caseAncMinutes }
            charging ->
                spec?.earbudChargeMinutes ?: GENERIC_EARBUD_CHARGE_MINUTES
            else ->
                spec?.let { if (off) it.earbudOffMinutes else it.earbudAncMinutes }
        }
        val remainingPercent =
            if (charging) (100 - level).toDouble() else level.toDouble()
        val specMinutes = specTotalMinutes?.let { total ->
            if (charging) {
                // CC/CV taper: the last percent-points take
                // far longer than the first, so remaining time
                // is not linear in remaining percent. The 0.7
                // exponent matches the observed shape (at 90%
                // roughly 20% of total charge time remains,
                // not 10%).
                total * (remainingPercent / 100.0).pow(0.7)
            } else {
                total * remainingPercent / 100.0
            }
        }
        val learnedMinutes = learnedRatePercentPerHour
            ?.takeIf { it > 0.0 }
            ?.let { remainingPercent / it * 60.0 }
        val minutes = when {
            specMinutes != null && learnedMinutes != null -> {
                val weight = learnedWeight.coerceIn(0.0, 60.0)
                (specMinutes * PRIOR_WEIGHT + learnedMinutes * weight) /
                    (PRIOR_WEIGHT + weight)
            }
            specMinutes != null -> specMinutes
            learnedMinutes != null -> learnedMinutes
            else -> return null
        }
        val cap = when {
            charging -> 240.0
            part == Part.CASE -> 2160.0
            else -> 1080.0
        }
        return minutes.coerceIn(1.0, cap).roundToInt()
    }

    /**
     * Compact form synced with the charging Now Bar chip
     * (Round 343): "≈ 2h 30p" / "≈ 18h" / "≈ 35p" in
     * Vietnamese, "≈ 2h 30m" / "≈ 18h" / "≈ 35m" otherwise.
     * Discharge rounds to 15 min (1% of a Buds3 earbud is
     * ~3 min, so minute precision would be fake), charging
     * to 5 min; under an hour both round to 5 min.
     */
    fun formatCompact(
        minutes: Int,
        charging: Boolean,
        vietnamese: Boolean
    ): String {
        val step = if (charging || minutes < 60) 5 else 15
        val rounded = ((minutes + step / 2) / step * step)
            .coerceAtLeast(step)
        val minuteUnit = if (vietnamese) "p" else "m"
        val hours = rounded / 60
        val rest = rounded % 60
        return when {
            hours == 0 -> "≈ $rest$minuteUnit"
            rest == 0 -> "≈ ${hours}h"
            else -> "≈ ${hours}h $rest$minuteUnit"
        }
    }

    /**
     * One learned-rate update from an observed segment.
     * Returns (rate %/h, weight) or null when the segment is
     * not usable evidence (too short, too small a move, or a
     * rate no Buds part can physically have, e.g. a percent
     * jump from recalibration).
     */
    fun updatedRate(
        previousRate: Double?,
        previousWeight: Double,
        deltaPercent: Int,
        dtMs: Long
    ): Pair<Double, Double>? {
        if (dtMs < 120_000L || dtMs > 6 * 60 * 60 * 1000L) return null
        // A single percent-point needs a long window before
        // its rate means anything (integer percent rounding).
        if (deltaPercent < 2 && dtMs < 30 * 60 * 1000L) return null
        if (deltaPercent !in 1..60) return null
        val segmentRate = deltaPercent / (dtMs / 3_600_000.0)
        if (segmentRate !in 1.0..250.0) return null
        val weight = previousWeight.coerceIn(0.0, 60.0)
        val rate = if (previousRate == null || weight <= 0.0) {
            segmentRate
        } else {
            (previousRate * weight + segmentRate * deltaPercent) /
                (weight + deltaPercent)
        }
        return rate to (weight + deltaPercent).coerceAtMost(60.0)
    }
}

/**
 * Round 342: per-pair battery history for ETA learning.
 *
 * Only segment anchors are kept (first time the current
 * level was seen in the current state bucket), never a raw
 * sample log: a segment closes when the level has moved
 * enough in the expected direction, then
 * [GalaxyBudsBatteryEta.updatedRate] folds it into the
 * learned rate. Buckets keep unlike states apart: earbud
 * discharge split by ANC-ish vs off (different drain),
 * charging separate. The case only learns while charging;
 * its non-charging estimate is the spec listening figure
 * (see [GalaxyBudsBatteryEta]).
 *
 * Persisted in SharedPreferences so learning survives
 * restarts; wall-clock timestamps because elapsedRealtime
 * resets on reboot. Stale anchors (>6h, or a level move
 * against the bucket direction, e.g. recalibration) reset
 * without touching the learned rate.
 */
internal object GalaxyBudsBatteryHistory {

    private const val TAG = "LiveUpdateListener"
    private const val PREFS = "buds_battery_history"
    private const val MAX_ANCHOR_AGE_MS = 6 * 60 * 60 * 1000L

    private data class Entry(
        var anchorAtMs: Long,
        var anchorLevel: Int,
        var rate: Double?,
        var weight: Double
    )

    private val entries = mutableMapOf<String, Entry>()
    private var loaded = false

    fun bucket(
        part: GalaxyBudsBatteryEta.Part,
        charging: Boolean,
        mode: GalaxyBudsNoiseMode?
    ): String = when {
        charging -> "chg"
        part == GalaxyBudsBatteryEta.Part.CASE -> "case"
        mode == GalaxyBudsNoiseMode.OFF -> "disch-off"
        else -> "disch-anc"
    }

    @Synchronized
    fun learned(
        context: Context?,
        address: String,
        part: GalaxyBudsBatteryEta.Part,
        bucket: String
    ): Pair<Double, Double>? {
        if (context == null) return null
        ensureLoaded(context)
        val entry = entries[key(address, part, bucket)] ?: return null
        val rate = entry.rate ?: return null
        return rate to entry.weight
    }

    /** Records one live snapshot's levels into history. */
    @Synchronized
    fun record(context: Context, snapshot: GalaxyBudsSnapshot) {
        ensureLoaded(context)
        val now = System.currentTimeMillis()
        recordPart(
            context, snapshot.address,
            GalaxyBudsBatteryEta.Part.LEFT,
            snapshot.batteryLeft, snapshot.chargingLeft,
            // Discharge only counts while worn: an earbud in
            // the case or in hand drains at standby rate and
            // would teach the listening estimate wrong.
            active = snapshot.chargingLeft || snapshot.wearingLeft,
            mode = snapshot.noiseMode, now = now
        )
        recordPart(
            context, snapshot.address,
            GalaxyBudsBatteryEta.Part.RIGHT,
            snapshot.batteryRight, snapshot.chargingRight,
            active = snapshot.chargingRight || snapshot.wearingRight,
            mode = snapshot.noiseMode, now = now
        )
        recordPart(
            context, snapshot.address,
            GalaxyBudsBatteryEta.Part.CASE,
            snapshot.batteryCase, snapshot.chargingCase,
            active = snapshot.chargingCase,
            mode = snapshot.noiseMode, now = now
        )
    }

    private fun recordPart(
        context: Context,
        address: String,
        part: GalaxyBudsBatteryEta.Part,
        level: Int?,
        charging: Boolean,
        active: Boolean,
        mode: GalaxyBudsNoiseMode?,
        now: Long
    ) {
        if (!active || level == null || level !in 1..100) return
        val bucket = bucket(part, charging, mode)
        val key = key(address, part, bucket)
        val entry = entries[key]
        if (entry == null) {
            entries[key] = Entry(now, level, null, 0.0)
            persist(context, key)
            return
        }
        val dt = now - entry.anchorAtMs
        val delta = if (charging) {
            level - entry.anchorLevel
        } else {
            entry.anchorLevel - level
        }
        when {
            dt > MAX_ANCHOR_AGE_MS || dt < 0 || delta < 0 -> {
                // Stale anchor or a move against the bucket
                // direction: re-anchor, keep the learned rate.
                entry.anchorAtMs = now
                entry.anchorLevel = level
                persist(context, key)
            }
            delta == 0 -> Unit // anchor stays at first sighting
            else -> {
                val updated = GalaxyBudsBatteryEta.updatedRate(
                    entry.rate, entry.weight, delta, dt
                )
                if (updated != null) {
                    entry.rate = updated.first
                    entry.weight = updated.second
                    entry.anchorAtMs = now
                    entry.anchorLevel = level
                    persist(context, key)
                    Log.i(
                        TAG,
                        "Buds ETA learned part=$part bucket=$bucket " +
                            "rate=${"%.1f".format(updated.first)}%/h " +
                            "weight=${updated.second.toInt()}"
                    )
                }
                // Unusable segment (too short/small): keep the
                // anchor so the segment can grow into evidence.
            }
        }
    }

    private fun key(
        address: String,
        part: GalaxyBudsBatteryEta.Part,
        bucket: String
    ): String = "$address|${part.name}|$bucket"

    private fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .all.forEach { (key, value) ->
                    val parts = (value as? String)?.split("|")
                        ?: return@forEach
                    if (parts.size < 4) return@forEach
                    entries[key] = Entry(
                        anchorAtMs = parts[0].toLongOrNull() ?: 0L,
                        anchorLevel = parts[1].toIntOrNull() ?: 0,
                        rate = parts[2].toDoubleOrNull(),
                        weight = parts[3].toDoubleOrNull() ?: 0.0
                    )
                }
        }
    }

    private fun persist(context: Context, key: String) {
        val entry = entries[key] ?: return
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(
                    key,
                    listOf(
                        entry.anchorAtMs.toString(),
                        entry.anchorLevel.toString(),
                        entry.rate?.toString() ?: "",
                        entry.weight.toString()
                    ).joinToString("|")
                )
                .apply()
        }
    }
}
