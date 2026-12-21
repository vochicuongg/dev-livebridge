package com.kakao.taxi.liveupdate

import android.content.Context
import android.util.Log
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Round 342, recalibrated Rounds 347-349: estimated battery
 * time for Galaxy Buds.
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
 *    for the same state. Round 349: discharge learning only
 *    runs while audio is really active (music/call), and a
 *    learned discharge rate is ignored until it rests on at
 *    least 20 observed percent-points; even then the estimate
 *    may only deviate gradually from the spec figure at the
 *    current level (up to +8% / -25% at 60 points). One slow
 *    segment at weight 3 previously blended 97% off from the
 *    349-minute spec figure straight into the 359-minute cap,
 *    reading the same 5h55p as 99% (owner report, Round 348).
 *    Charging keeps the lighter 10-point prior: its taper
 *    curve and rate band already behaved on device.
 * 3. Round 350 learning window (owner request): no numeric
 *    ETA is shown until the pair has been learning for a
 *    full 7 calendar days AND rests on at least 20 clean
 *    observed percent-points. Until then both surfaces show
 *    a learning state ("học 3/7") in the exact slot the
 *    number will occupy. Internal rates/evidence stay per
 *    pair + model + bucket: earbud discharge ANC-ish and
 *    off learn apart (different drain), earbud charging
 *    learns apart, case charging learns apart, and the
 *    non-charging case (extra listening time) follows the
 *    current discharge bucket because it has no direct
 *    drain evidence of its own. Round 352 (owner report):
 *    the DISPLAYED day is one common clock per pair +
 *    model, starting at the first clean evidence anchor in
 *    any state (audio-active discharge / active charging).
 *    Per-bucket display days fell back to 0/7 whenever the
 *    owner unplugged an earbud or switched mode, which
 *    reads as lost progress; the common day only moves
 *    1/7 -> 7/7 for left/right/case alike, while a bucket
 *    still short of evidence after the week keeps showing
 *    "học 7/7" instead of a number. The common start
 *    persists across restarts and migrates from the
 *    earliest Round 350 bucket start already on device.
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
    private const val CHARGING_PRIOR_WEIGHT = 10.0
    // Round 349 discharge evidence gate: below this many
    // observed percent-points the spec figure stands alone,
    // and the prior stays heavy once learning does count.
    private const val DISCHARGE_PRIOR_WEIGHT = 30.0
    private const val DISCHARGE_MIN_LEARNED_WEIGHT = 20.0
    private const val MAX_LEARNED_WEIGHT = 60.0
    // Round 350: numeric ETA gate. Seven calendar days of
    // learning and 20 clean percent-points, both required;
    // either one alone still shows the learning state.
    const val LEARNING_DAYS = 7
    const val LEARNING_DAY_MS = 24L * 60L * 60L * 1000L
    const val LEARNING_MIN_EVIDENCE = 20.0

    /**
     * Round 350 learning-window state. [day] is the common
     * displayed day for the pair (Round 352); [evidence] and
     * [ready] still belong to the current internal bucket.
     */
    data class LearningState(
        val day: Int,
        val ready: Boolean,
        val evidence: Double,
        val startedAtMs: Long?
    )

    /**
     * Pure learning-window arithmetic. [day] is 0 before the
     * first clean anchor in any state, then 1 on the first
     * day through 7 (capped: past a week with too little
     * bucket evidence it stays "học 7/7" until the evidence
     * gate also passes). [ready] needs the full 7 days
     * elapsed on the common clock and at least
     * [LEARNING_MIN_EVIDENCE] clean percent-points in the
     * current bucket.
     */
    fun learningState(
        startedAtMs: Long?,
        evidence: Double,
        nowMs: Long
    ): LearningState {
        if (startedAtMs == null || startedAtMs <= 0L) {
            return LearningState(0, false, evidence, null)
        }
        val elapsed = nowMs - startedAtMs
        val day = if (elapsed < 0L) {
            1
        } else {
            (elapsed / LEARNING_DAY_MS).toInt() + 1
        }.coerceIn(1, LEARNING_DAYS)
        val ready = elapsed >= LEARNING_DAYS * LEARNING_DAY_MS &&
            evidence >= LEARNING_MIN_EVIDENCE
        return LearningState(day, ready, evidence, startedAtMs)
    }

    /**
     * Round 352: earliest clean start across every bucket
     * of one pair + model. This is the single displayed
     * learning clock, so charging -> discharge, ANC <-> off
     * and earbud <-> case can never drop the day back.
     */
    fun commonLearningStartedAt(
        starts: Iterable<Long?>
    ): Long? = starts
        .filterNotNull()
        .filter { it > 0L }
        .minOrNull()

    /**
     * Displayed learning state: common pair clock for the
     * day, current bucket evidence for numeric readiness.
     */
    fun displayLearningState(
        commonStartedAtMs: Long?,
        bucketEvidence: Double,
        nowMs: Long
    ): LearningState = learningState(
        commonStartedAtMs, bucketEvidence, nowMs
    )

    /**
     * Which part's pooled evidence gates this ETA. The
     * non-charging case estimate is extra listening time, so
     * it follows the earbud discharge bucket; every other
     * part gates on its own bucket.
     */
    fun learningPart(part: Part, charging: Boolean): Part =
        if (part == Part.CASE && !charging) Part.LEFT else part

    /**
     * Whether the learned rate may move this estimate. The
     * non-charging case is gated by the discharge window but
     * estimated from its spec extra-listening figure alone:
     * feeding it the earbud discharge rate would shrink
     * 22h30p of case listening toward one earbud charge.
     */
    fun estimateUsesLearned(part: Part, charging: Boolean): Boolean =
        !(part == Part.CASE && !charging)

    /** Bucket whose learning window gates this ETA. */
    fun learningBucket(
        part: Part,
        charging: Boolean,
        mode: GalaxyBudsNoiseMode?
    ): String = GalaxyBudsBatteryHistory.bucket(
        learningPart(part, charging), charging, mode
    )

    /**
     * Compact learning label for the Now Bar value column,
     * in the slot after the percent where the numeric ETA
     * will sit. Deliberately no longer than "≈ 5h 55p" so
     * the value column, battery bar, slider and pill keep
     * their exact geometry.
     */
    fun formatLearningCompact(day: Int, vietnamese: Boolean): String {
        // Round 355 (owner request): Now Bar shows only the
        // fraction ("1/7") after the percent; the words live
        // in Galaxy Buds home ("Đang học cách sử dụng pin /
        // Ngày 1/7"). Shorter than the ETA it replaces, so
        // the value column/bar/slider geometry is unchanged.
        val clamped = day.coerceIn(0, LEARNING_DAYS)
        return "$clamped/$LEARNING_DAYS"
    }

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
        val weight = learnedWeight.coerceIn(0.0, MAX_LEARNED_WEIGHT)
        // Round 349: with a spec to stand on, a discharge
        // learned rate counts only once it rests on enough
        // clean audio-active evidence. Below the gate the
        // spec figure at the current level is the estimate,
        // so near-full levels stay distinguishable (Buds3 off
        // 97/98/99/100% = 5h45p/5h50p/5h55p/6h). Models with
        // no spec still estimate from learned history alone.
        val learnedCounts = charging || specMinutes == null ||
            weight >= DISCHARGE_MIN_LEARNED_WEIGHT
        val blended = when {
            specMinutes != null && learnedMinutes != null &&
                learnedCounts -> {
                val prior = if (charging) {
                    CHARGING_PRIOR_WEIGHT
                } else {
                    DISCHARGE_PRIOR_WEIGHT
                }
                (specMinutes * prior + learnedMinutes * weight) /
                    (prior + weight)
            }
            specMinutes != null -> specMinutes
            learnedMinutes != null -> learnedMinutes
            else -> return null
        }
        // Round 349 deviation bound: even past the gate, a
        // discharge estimate may only move gradually away
        // from the spec figure at the current level as clean
        // evidence accumulates: no deviation at 20 points,
        // up to +8% (slower than spec: low volume, healthy
        // cell) or -25% (talk time, worn cell) at 60 points.
        // The blend alone let one slow segment at weight 3
        // push 97% off into the full-charge cap.
        val minutes = if (!charging && specMinutes != null &&
            learnedMinutes != null && learnedCounts
        ) {
            val evidence = ((weight - DISCHARGE_MIN_LEARNED_WEIGHT) /
                (MAX_LEARNED_WEIGHT - DISCHARGE_MIN_LEARNED_WEIGHT))
                .coerceIn(0.0, 1.0)
            blended.coerceIn(
                specMinutes * (1.0 - 0.25 * evidence),
                specMinutes * (1.0 + 0.08 * evidence)
            )
        } else {
            blended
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
 * the model spec rate. Round 349: discharge segments only
 * run while audio is really active (music/call) — worn-but-
 * idle drain taught a standby rate that inflated the
 * listening ETA — and the prefs name is versioned again so
 * rates learned from worn-idle segments are discarded, not
 * carried into the audio-gated estimate. Round 350: the
 * prefs name bumps again (v4) so the 7-day learning window
 * starts fresh, entries key by model + address + part +
 * bucket (a different pair or model never inherits another
 * window), and each entry persists its learning start.
 * Round 352: bucket entries/evidence stay separate, but a
 * common learning start per model + address is persisted
 * beside them in the same v4 prefs and drives the
 * displayed day for every part/state. On first load after
 * the update it migrates from the earliest bucket start
 * already stored, so an in-progress week never resets.
 */
internal object GalaxyBudsBatteryHistory {

    private const val TAG = "LiveUpdateListener"
    private const val PREFS = "buds_battery_history_v4"
    private const val MAX_ANCHOR_AGE_MS = 3 * 60 * 60 * 1000L
    private const val MAX_RECORD_GAP_MS = 20 * 60 * 1000L

    internal data class Entry(
        var anchorAtMs: Long,
        var anchorLevel: Int,
        var rate: Double?,
        var weight: Double,
        var lastSeenMs: Long = 0L,
        var learningStartedAtMs: Long = 0L
    )

    private val entries = mutableMapOf<String, Entry>()

    // Round 352: one displayed learning clock per
    // model + address, keyed by identityKey(). Bucket
    // entries above keep their own starts/evidence; this
    // map only stops the visible day falling back when the
    // current state changes.
    private val commonLearningStarts = mutableMapOf<String, Long>()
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
        model: GalaxyBudsModel,
        address: String,
        part: GalaxyBudsBatteryEta.Part,
        bucket: String
    ): Pair<Double, Double>? {
        if (context == null) return null
        ensureLoaded(context)
        if (part == GalaxyBudsBatteryEta.Part.CASE) {
            val entry = entries[key(model, address, part, bucket)]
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
        ).mapNotNull { entries[key(model, address, it, bucket)] }
            .filter { it.rate != null }
        val entry = candidates.maxByOrNull { it.weight }
            ?: return null
        return entry.rate!! to entry.weight
    }

    /**
     * Round 350/352: learning-window state for one pair +
     * model + bucket. Evidence is bucket-local (earbud
     * buckets pool left/right, matching the pooled rate;
     * the case bucket reads its own entry), but the
     * displayed day comes from the common pair clock: the
     * earliest clean start in ANY bucket/part. Switching
     * charging -> discharge, ANC <-> off, or earbud <-> case
     * therefore keeps the same day instead of falling back
     * to that bucket's own 0/7. Only a pair with no clean
     * anchor anywhere still shows day 0.
     */
    @Synchronized
    fun learningState(
        context: Context?,
        model: GalaxyBudsModel,
        address: String,
        part: GalaxyBudsBatteryEta.Part,
        bucket: String,
        nowMs: Long = System.currentTimeMillis()
    ): GalaxyBudsBatteryEta.LearningState {
        if (context == null) {
            return GalaxyBudsBatteryEta.displayLearningState(
                null, 0.0, nowMs
            )
        }
        ensureLoaded(context)
        val pool = if (part == GalaxyBudsBatteryEta.Part.CASE) {
            listOf(part)
        } else {
            listOf(
                GalaxyBudsBatteryEta.Part.LEFT,
                GalaxyBudsBatteryEta.Part.RIGHT
            )
        }
        val found = pool.mapNotNull {
            entries[key(model, address, it, bucket)]
        }
        val evidence = found.maxOfOrNull { it.weight } ?: 0.0
        val identity = identityKey(model, address)
        // Defensive derivation as well as the load-time
        // migration: if a bucket start exists but the common
        // record is somehow missing, adopt/persist the
        // earliest one instead of showing 0/7 again.
        val derived = GalaxyBudsBatteryEta.commonLearningStartedAt(
            entries
                .filterKeys { it.startsWith("$identity|") }
                .values
                .map { it.learningStartedAtMs }
        )
        val commonStartedAt = GalaxyBudsBatteryEta
            .commonLearningStartedAt(
                listOf(commonLearningStarts[identity], derived)
            )
        if (commonStartedAt != null &&
            commonLearningStarts[identity] != commonStartedAt
        ) {
            commonLearningStarts[identity] = commonStartedAt
            persistCommonLearningStart(context, identity)
        }
        return GalaxyBudsBatteryEta.displayLearningState(
            commonStartedAt, evidence, nowMs
        )
    }

    /**
     * Round 349: a discharge segment is listening evidence
     * only while the earbud is worn AND audio is really
     * active (music/call). Worn-but-idle drain is standby,
     * not listening, and must never teach the ETA.
     */
    fun dischargeLearningActive(
        wearing: Boolean,
        charging: Boolean,
        audioActive: Boolean
    ): Boolean = wearing && !charging && audioActive

    /** Records one live snapshot's levels into history. */
    @Synchronized
    fun record(
        context: Context,
        snapshot: GalaxyBudsSnapshot,
        audioActive: Boolean
    ) {
        ensureLoaded(context)
        val now = System.currentTimeMillis()
        // Round 349: keep only the discharge bucket matching
        // the current mode while audio is active; every other
        // discharge anchor (audio stopped, mode switched away)
        // ends here so no segment spans idle/other-mode time.
        val keepBucket = if (audioActive) {
            bucket(
                GalaxyBudsBatteryEta.Part.LEFT, false,
                snapshot.noiseMode
            )
        } else {
            null
        }
        invalidateDischargeAnchors(
            context, snapshot.address, keepBucket, now
        )
        recordPart(
            context, snapshot.model, snapshot.address,
            GalaxyBudsBatteryEta.Part.LEFT,
            snapshot.batteryLeft, snapshot.chargingLeft,
            active = snapshot.chargingLeft ||
                dischargeLearningActive(
                    snapshot.wearingLeft, snapshot.chargingLeft,
                    audioActive
                ),
            mode = snapshot.noiseMode, now = now
        )
        recordPart(
            context, snapshot.model, snapshot.address,
            GalaxyBudsBatteryEta.Part.RIGHT,
            snapshot.batteryRight, snapshot.chargingRight,
            active = snapshot.chargingRight ||
                dischargeLearningActive(
                    snapshot.wearingRight, snapshot.chargingRight,
                    audioActive
                ),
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
        val key = key(model, address, part, bucket)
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
            // Round 350: first clean anchor (audio-active
            // discharge / active charging) starts this
            // bucket's learning. Round 352: it also starts
            // the pair's common displayed clock if this is
            // the first clean anchor in any state.
            entries[key] = Entry(
                now, level, null, 0.0, now,
                learningStartedAtMs = now
            )
            persist(context, key)
            ensureCommonLearningStart(
                context, identityKey(model, address), now
            )
            return
        }
        if (entry.learningStartedAtMs <= 0L) {
            entry.learningStartedAtMs = now
            persist(context, key)
        }
        // Adopt an older bucket start into the common clock
        // (migration / defensive path); never move it later.
        ensureCommonLearningStart(
            context, identityKey(model, address),
            entry.learningStartedAtMs
        )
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
                        val siblingKey =
                            key(model, address, siblingPart, bucket)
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
     * Round 349: drop discharge anchors for a pair except
     * [keepBucket] (audio stopped or mode switched), so no
     * discharge segment spans idle/other-mode time. Charging
     * anchors and learned rates are kept.
     */
    @Synchronized
    fun invalidateDischargeAnchors(
        context: Context?,
        address: String,
        keepBucket: String? = null,
        now: Long = System.currentTimeMillis()
    ) {
        if (context == null) return
        ensureLoaded(context)
        entries.forEach { (key, entry) ->
            val bucket = key.substringAfterLast('|')
            if (keyAddress(key) == address &&
                bucket.startsWith("disch-") &&
                bucket != keepBucket && entry.anchorLevel != 0
            ) {
                entry.anchorLevel = 0
                entry.anchorAtMs = now
                entry.lastSeenMs = now
                persist(context, key)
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
            if (keyAddress(key) == address && entry.anchorLevel != 0) {
                entry.anchorLevel = 0
                entry.anchorAtMs = now
                entry.lastSeenMs = now
                persist(context, key)
            }
        }
    }

    // Round 350: model is part of the identity, so the same
    // address reporting a different model (or a different
    // pair reusing an address) starts its own window.
    internal fun identityKey(
        model: GalaxyBudsModel,
        address: String
    ): String = "${model.name}|$address"

    private fun key(
        model: GalaxyBudsModel,
        address: String,
        part: GalaxyBudsBatteryEta.Part,
        bucket: String
    ): String = "${identityKey(model, address)}|${part.name}|$bucket"

    // Round 352 common displayed clock, stored in the same
    // v4 prefs beside the bucket entries. An older build
    // reading it sees a one-field value and ignores it.
    internal fun commonLearningKey(identity: String): String =
        "$identity|LEARNING|common"

    private fun keyAddress(key: String): String? =
        key.split("|").getOrNull(1)

    private fun keyIdentity(key: String): String? {
        val parts = key.split("|")
        if (parts.size < 4 || parts[0].isEmpty() ||
            parts[1].isEmpty()
        ) {
            return null
        }
        return "${parts[0]}|${parts[1]}"
    }

    /** Parse one persisted v4 bucket entry; null if malformed. */
    internal fun parsePersistedEntry(value: String): Entry? {
        val parts = value.split("|")
        if (parts.size < 4) return null
        return Entry(
            anchorAtMs = parts[0].toLongOrNull() ?: 0L,
            anchorLevel = parts[1].toIntOrNull() ?: 0,
            rate = parts[2].toDoubleOrNull(),
            weight = parts[3].toDoubleOrNull() ?: 0.0,
            lastSeenMs = parts.getOrNull(4)?.toLongOrNull() ?: 0L,
            learningStartedAtMs = parts.getOrNull(5)
                ?.toLongOrNull() ?: 0L
        )
    }

    internal fun serializePersistedEntry(entry: Entry): String =
        listOf(
            entry.anchorAtMs.toString(),
            entry.anchorLevel.toString(),
            entry.rate?.toString() ?: "",
            entry.weight.toString(),
            entry.lastSeenMs.toString(),
            entry.learningStartedAtMs.toString()
        ).joinToString("|")

    /**
     * Round 352 migration: derive each pair's common start
     * from persisted v4 data — explicit common records and
     * every bucket entry's own learning start — taking the
     * earliest positive value per identity. A week already
     * in progress under Round 350 therefore continues from
     * its first clean anchor instead of resetting.
     */
    internal fun migratedCommonLearningStarts(
        persisted: Map<String, *>
    ): Map<String, Long> {
        val starts = mutableMapOf<String, MutableList<Long?>>()
        persisted.forEach { (key, value) ->
            val identity = keyIdentity(key) ?: return@forEach
            val text = value as? String ?: return@forEach
            val startedAt = if (
                key == commonLearningKey(identity)
            ) {
                text.toLongOrNull()
            } else {
                parsePersistedEntry(text)?.learningStartedAtMs
            }
            starts.getOrPut(identity) { mutableListOf() }
                .add(startedAt)
        }
        return starts.mapNotNull { (identity, candidates) ->
            GalaxyBudsBatteryEta.commonLearningStartedAt(candidates)
                ?.let { identity to it }
        }.toMap()
    }

    private fun ensureCommonLearningStart(
        context: Context,
        identity: String,
        candidateMs: Long
    ) {
        if (candidateMs <= 0L) return
        val current = commonLearningStarts[identity]
        if (current == null || candidateMs < current) {
            commonLearningStarts[identity] = candidateMs
            persistCommonLearningStart(context, identity)
        }
    }

    private fun persistCommonLearningStart(
        context: Context,
        identity: String
    ) {
        val startedAt = commonLearningStarts[identity] ?: return
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(
                    commonLearningKey(identity),
                    startedAt.toString()
                )
                .apply()
        }
    }

    private fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        runCatching {
            val prefs = context.getSharedPreferences(
                PREFS, Context.MODE_PRIVATE
            )
            val persisted = prefs.all
            persisted.forEach { (key, value) ->
                val identity = keyIdentity(key) ?: return@forEach
                if (key == commonLearningKey(identity)) {
                    return@forEach
                }
                val entry = (value as? String)
                    ?.let(::parsePersistedEntry)
                    ?: return@forEach
                entries[key] = entry
            }
            // Round 352 migration/restart: restore the common
            // clock from explicit records or the earliest
            // Round 350 bucket start, then persist it so the
            // displayed day survives every later restart and
            // state switch.
            val migrated = migratedCommonLearningStarts(persisted)
            commonLearningStarts.putAll(migrated)
            migrated.forEach { (identity, startedAt) ->
                if (persisted[commonLearningKey(identity)] !=
                    startedAt.toString()
                ) {
                    persistCommonLearningStart(context, identity)
                }
            }
        }
    }

    private fun persist(context: Context, key: String) {
        val entry = entries[key] ?: return
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(key, serializePersistedEntry(entry))
                .apply()
        }
    }
}
