package com.kakao.taxi.liveupdate

import android.content.Context
import android.util.Log
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Round 342, recalibrated Round 347: estimated battery time
 * for Galaxy Buds.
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
 *    percent-per-hour per pair/state bucket, blended with the
 *    spec prior. Left/right share ONE learned earbud rate:
 *    per-part rates let a dirtier left segment show 97% with a
 *    longer ETA than 98% on the right (owner screenshot,
 *    Round 344). A shared rate makes ETA monotonic in level
 *    for the same state. The prior weighs as 10 observed
 *    percent-points, so after a session that moved ~10% the
 *    pair's own rate counts as much as the spec, and after
 *    ~60 points it dominates. Learned rates are also clamped
 *    to a plausible band around the spec rate, so worn-but-idle
 *    drain can never inflate a listening estimate past spec.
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
        // Round 347: a learned rate far from the spec rate is
        // a dirty segment (idle wear, anchor spanning a
        // disconnect or a mode switch), not listening drain.
        // Clamp it into the plausible band around spec before
        // it can move the estimate; discharge slower than
        // 0.65x spec rate is standby, faster than 1.8x is
        // beyond talk-time drain. Charging gets a wider band
        // for wireless/taper variation.
        val specRate = specTotalMinutes?.let { 100.0 * 60.0 / it }
        val clampedRate = learnedRatePercentPerHour
            ?.takeIf { it > 0.0 }
            ?.let { rate ->
                if (specRate == null) rate else {
                    val low = specRate * if (charging) 0.4 else 0.65
                    val high = specRate * 1.8
                    rate.coerceIn(low, high)
                }
            }
        val learnedMinutes = clampedRate?.let { rate ->
            if (charging) {
                // Same CC/CV taper as the spec curve: a rate
                // learned early in the charge must not promise
                // a linear finish near full.
                (100.0 / rate * 60.0) *
                    (remainingPercent / 100.0).pow(0.7)
            } else {
                remainingPercent / rate * 60.0
            }
        }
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
        // Round 347: a discharge estimate can never exceed
        // the model's full-charge spec time (97% off on Buds3
        // showed 6h15p against a 6h spec). Spec is Samsung's
        // "up to" figure, so it is the honest ceiling.
        // Round 348: below 100% the ceiling is one minute
        // under that full-charge figure, so a slow learned
        // rate cannot make 98/99% read as a full battery.
        val specCap = if (!charging) {
            specTotalMinutes?.let { total ->
                if (level < 100) total - 1.0 else total.toDouble()
            }
        } else {
            null
        }
        val capped = if (specCap != null) {
            minutes.coerceAtMost(specCap)
        } else {
            minutes
        }
        return capped.coerceIn(1.0, cap).roundToInt()
    }

    /**
     * Compact form synced with the charging Now Bar chip
     * (Round 343): "≈ 2h 30p" / "≈ 18h" / "≈ 35p" in
     * Vietnamese, "≈ 2h 30m" / "≈ 18h" / "≈ 35m" otherwise.
     * Round 348: discharge floors to 5 min. The old nearest
     * 15 min collapsed Buds3 off 98% (353 min) and 99%
     * (356 min) into the full-charge "≈ 6h"; flooring reads
     * 5h50p / 5h55p and keeps 100% alone at 6h. Charging
     * still rounds to the nearest 5 min.
     */
    fun formatCompact(
        minutes: Int,
        charging: Boolean,
        vietnamese: Boolean
    ): String {
        val step = 5
        val rounded = if (charging) {
            ((minutes + step / 2) / step * step)
        } else {
            minutes / step * step
        }.coerceAtLeast(step)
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
     * Plausible segment-rate band (%/h) for history learning:
     * around the model spec rate when known (same band the
     * estimate clamps to), else a generic physical range.
     */
    fun rateBounds(
        model: GalaxyBudsModel,
        part: Part,
        charging: Boolean,
        mode: GalaxyBudsNoiseMode?
    ): Pair<Double, Double> {
        val spec = SPECS[model]
        val off = mode == GalaxyBudsNoiseMode.OFF
        val total = when {
            part == Part.CASE && charging ->
                spec?.caseChargeMinutes ?: GENERIC_CASE_CHARGE_MINUTES
            part == Part.CASE ->
                spec?.let { if (off) it.caseOffMinutes else it.caseAncMinutes }
            charging ->
                spec?.earbudChargeMinutes ?: GENERIC_EARBUD_CHARGE_MINUTES
            else ->
                spec?.let { if (off) it.earbudOffMinutes else it.earbudAncMinutes }
        } ?: return 5.0 to 60.0
        val specRate = 100.0 * 60.0 / total
        val low = specRate * if (charging) 0.4 else 0.65
        return low to specRate * 1.8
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
        dtMs: Long,
        minRate: Double = 3.0,
        maxRate: Double = 250.0
    ): Pair<Double, Double>? {
        if (dtMs < 120_000L || dtMs > 3 * 60 * 60 * 1000L) return null
        // Round 347: at least 3 percent-points over at least
        // 10 minutes. Smaller moves are integer-percent
        // rounding and recalibration noise, and a 1-2 point
        // idle segment taught the old code a standby rate
        // that inflated the listening ETA.
        if (deltaPercent < 3 || dtMs < 10 * 60 * 1000L) return null
        if (deltaPercent > 60) return null
        val segmentRate = deltaPercent / (dtMs / 3_600_000.0)
        if (segmentRate !in minRate..maxRate) return null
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
 * resets on reboot. Round 347 segment hygiene: left/right
 * share one pooled learned rate per bucket; an anchor is
 * dropped the moment the part goes inactive (removed, in
 * case, lid closed, disconnect) or records stop for over
 * 20 minutes, so a segment can never span idle/disconnected
 * time; segment rates must sit in the plausible band around
 * the model spec rate. The prefs name is versioned so rates
 * learned under the old dirty rules are discarded, not
 * carried into the recalibrated estimate.
 */
internal object GalaxyBudsBatteryHistory {

    private const val TAG = "LiveUpdateListener"
    private const val PREFS = "buds_battery_history_v2"
    private const val MAX_ANCHOR_AGE_MS = 3 * 60 * 60 * 1000L
    private const val MAX_RECORD_GAP_MS = 20 * 60 * 1000L

    private data class Entry(
        var anchorAtMs: Long,
        var anchorLevel: Int,
        var rate: Double?,
        var weight: Double,
        var lastSeenMs: Long = 0L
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
        if (part == GalaxyBudsBatteryEta.Part.CASE) {
            val entry = entries[key(address, part, bucket)]
                ?: return null
            val rate = entry.rate ?: return null
            return rate to entry.weight
        }
        // Round 347: one pooled earbud rate. Anchors stay
        // per-part (a shared anchor would ping-pong between
        // the two levels in every snapshot), but the learned
        // rate/weight are synced to both entries on every
        // segment close, and reads take the heavier entry, so
        // L and R always estimate from the same rate and ETA
        // stays monotonic in level.
        val candidates = listOf(
            GalaxyBudsBatteryEta.Part.LEFT,
            GalaxyBudsBatteryEta.Part.RIGHT
        ).mapNotNull { entries[key(address, it, bucket)] }
            .filter { it.rate != null }
        val entry = candidates.maxByOrNull { it.weight }
            ?: return null
        return entry.rate!! to entry.weight
    }

    /** Records one live snapshot's levels into history. */
    @Synchronized
    fun record(context: Context, snapshot: GalaxyBudsSnapshot) {
        ensureLoaded(context)
        val now = System.currentTimeMillis()
        recordPart(
            context, snapshot.model, snapshot.address,
            GalaxyBudsBatteryEta.Part.LEFT,
            snapshot.batteryLeft, snapshot.chargingLeft,
            // Discharge only counts while worn: an earbud in
            // the case or in hand drains at standby rate and
            // would teach the listening estimate wrong.
            active = snapshot.chargingLeft || snapshot.wearingLeft,
            mode = snapshot.noiseMode, now = now
        )
        recordPart(
            context, snapshot.model, snapshot.address,
            GalaxyBudsBatteryEta.Part.RIGHT,
            snapshot.batteryRight, snapshot.chargingRight,
            active = snapshot.chargingRight || snapshot.wearingRight,
            mode = snapshot.noiseMode, now = now
        )
        recordPart(
            context, snapshot.model, snapshot.address,
            GalaxyBudsBatteryEta.Part.CASE,
            snapshot.batteryCase, snapshot.chargingCase,
            active = snapshot.chargingCase,
            mode = snapshot.noiseMode, now = now
        )
    }

    private fun recordPart(
        context: Context,
        model: GalaxyBudsModel,
        address: String,
        part: GalaxyBudsBatteryEta.Part,
        level: Int?,
        charging: Boolean,
        active: Boolean,
        mode: GalaxyBudsNoiseMode?,
        now: Long
    ) {
        val bucket = bucket(part, charging, mode)
        val key = key(address, part, bucket)
        if (!active || level == null || level !in 1..100) {
            // Round 347: segment ends here. Keeping the anchor
            // across removal/idle/disconnect let wall-clock
            // idle time dilute the drain rate.
            entries[key]?.let { entry ->
                if (entry.anchorLevel != 0) {
                    entry.anchorLevel = 0
                    entry.anchorAtMs = now
                    entry.lastSeenMs = now
                    persist(context, key)
                }
            }
            return
        }
        val entry = entries[key]
        if (entry == null) {
            entries[key] = Entry(now, level, null, 0.0, now)
            persist(context, key)
            return
        }
        if (entry.anchorLevel == 0 ||
            (entry.lastSeenMs > 0 &&
                now - entry.lastSeenMs > MAX_RECORD_GAP_MS)
        ) {
            // Fresh anchor after inactivity or a record gap
            // (disconnect, mode switch away and back, app
            // stopped): the unobserved interval is not
            // evidence about drain in this bucket.
            entry.anchorAtMs = now
            entry.anchorLevel = level
            entry.lastSeenMs = now
            persist(context, key)
            return
        }
        entry.lastSeenMs = now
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
                val bounds = GalaxyBudsBatteryEta.rateBounds(
                    model, part, charging, mode
                )
                val updated = GalaxyBudsBatteryEta.updatedRate(
                    entry.rate, entry.weight, delta, dt,
                    bounds.first, bounds.second
                )
                if (updated != null) {
                    entry.rate = updated.first
                    entry.weight = updated.second
                    entry.anchorAtMs = now
                    entry.anchorLevel = level
                    persist(context, key)
                    // Round 347: sync the pooled rate to the
                    // sibling earbud entry (its anchor is
                    // untouched).
                    if (part != GalaxyBudsBatteryEta.Part.CASE) {
                        val siblingPart = if (
                            part == GalaxyBudsBatteryEta.Part.LEFT
                        ) {
                            GalaxyBudsBatteryEta.Part.RIGHT
                        } else {
                            GalaxyBudsBatteryEta.Part.LEFT
                        }
                        val siblingKey = key(address, siblingPart, bucket)
                        val sibling = entries[siblingKey]
                            ?: Entry(now, 0, null, 0.0, now).also {
                                entries[siblingKey] = it
                            }
                        sibling.rate = updated.first
                        sibling.weight = updated.second
                        persist(context, siblingKey)
                    }
                    Log.i(
                        TAG,
                        "Buds ETA learned part=$part bucket=$bucket " +
                            "rate=${"%.1f".format(updated.first)}%/h " +
                            "weight=${updated.second.toInt()}"
                    )
                }
                // Unusable segment (too short/small): keep the
                // anchor so the segment can grow into evidence.
                // But a long segment whose rate is already
                // proven out of band (worn-idle standby, or a
                // recalibration jump) is re-anchored, so the
                // next clean listening segment is not diluted
                // by this one.
                if (updated == null && delta >= 3 &&
                    dt >= 30 * 60 * 1000L
                ) {
                    val segmentRate =
                        delta / (dt / 3_600_000.0)
                    if (segmentRate !in bounds.first..bounds.second) {
                        entry.anchorAtMs = now
                        entry.anchorLevel = level
                        persist(context, key)
                    }
                }
            }
        }
    }

    /**
     * Round 347: drop every anchor for a pair (disconnect,
     * lid closed, session lost) so no segment spans the gap.
     * Learned rates themselves are kept.
     */
    @Synchronized
    fun invalidateAnchors(context: Context?, address: String) {
        if (context == null) return
        ensureLoaded(context)
        val now = System.currentTimeMillis()
        entries.forEach { (key, entry) ->
            if (key.startsWith("$address|") && entry.anchorLevel != 0) {
                entry.anchorLevel = 0
                entry.anchorAtMs = now
                entry.lastSeenMs = now
                persist(context, key)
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
                        weight = parts[3].toDoubleOrNull() ?: 0.0,
                        lastSeenMs = parts.getOrNull(4)
                            ?.toLongOrNull() ?: 0L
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
                        entry.weight.toString(),
                        entry.lastSeenMs.toString()
                    ).joinToString("|")
                )
                .apply()
        }
    }
}
