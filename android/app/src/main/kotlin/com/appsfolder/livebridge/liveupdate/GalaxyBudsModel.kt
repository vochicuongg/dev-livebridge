package com.kakao.taxi.liveupdate

import java.util.Locale

/**
 * Noise-control modes across the whole Galaxy Buds line (round 152).
 *
 * [code] is the value in the SPP noise-control messages
 * (NOISE_CONTROLS / NOISE_CONTROLS_UPDATE and byte 12 of the extended
 * status), as documented by the GalaxyBudsClient project. Legacy
 * models that predate the unified noise-control message map their
 * single ambient/ANC toggle onto these same modes.
 */
internal enum class GalaxyBudsNoiseMode(val code: Int) {
    OFF(0),
    ANC(1),
    AMBIENT(2),
    ADAPTIVE(3);

    companion object {
        fun fromCode(code: Int?): GalaxyBudsNoiseMode? =
            entries.firstOrNull { it.code == code }
    }
}

/**
 * Round 319: one stale-frame / cooldown policy for both
 * surfaces (Galaxy Buds home and Now Bar), kept pure so the
 * full switch matrix is unit-testable.
 *
 * A frame matching the in-flight command is the newest truth
 * and must win over the previous command's ACK guard: after
 * ANC was ACK-confirmed, the 5s guard still said ANC, so the
 * buds' own OFF report for the next switch was swallowed as
 * "stale", the cache stayed ANC and Now Bar kept showing ANC
 * (stuck at the 87% hold, then reverting) while Galaxy Buds
 * home's optimistic slider already showed Tắt. The guard only
 * arbitrates when no command is in flight.
 */
internal object GalaxyBudsNoiseFramePolicy {
    fun isStale(
        reported: GalaxyBudsNoiseMode,
        pendingMode: GalaxyBudsNoiseMode?,
        ackGuardMode: GalaxyBudsNoiseMode?
    ): Boolean = when {
        pendingMode != null -> reported != pendingMode
        ackGuardMode != null -> reported != ackGuardMode
        else -> false
    }

    /**
     * Rest interval between switches (Samsung): taps inside
     * [cooldownMs] of the accepted tap are ignored on either
     * surface; a duplicate tap on the mode already switching
     * stays rested until that switch resolves.
     */
    fun cooldownRemainingMs(
        lastTapAtElapsedMs: Long?,
        nowElapsedMs: Long,
        cooldownMs: Long,
        duplicateTarget: Boolean
    ): Long {
        val lastTapAt = lastTapAtElapsedMs ?: return 0L
        val remaining = cooldownMs - (nowElapsedMs - lastTapAt)
        return if (duplicateTarget) {
            remaining.coerceAtLeast(1L)
        } else {
            remaining.coerceAtLeast(0L)
        }
    }
}

/**
 * Round 329: one noise-slider geometry for Galaxy Buds home
 * and Now Bar, back to the Round 327 fixed span for every
 * mode count (no per-count auto spacing). Only tweak from
 * Round 327: edge inset 34dp -> 38dp, so the span is just
 * 8dp shorter, matching the slightly bigger 48dp circles.
 */
internal object GalaxyBudsNoiseSliderGeometry {
    const val EDGE_INSET_DP = 38f

    // Round 376: one continuous blue bar, no separate
    // cars or gaps; length mirrored by
    // budsNoiseTrainLength in Galaxy Buds home.
    const val TRAIN_LENGTH_DP = 129f
    const val TRAIN_HOLD_PROGRESS = 0.87f
    // Round 381: slightly slower than Round 380 on the
    // owner's device; home mirrors both durations.
    const val TRAVEL_DURATION_MS = 520L
    const val ARRIVAL_DURATION_MS = 260L

    /**
     * Round 417: one timing model for every surface.
     * Round 414 gave 3/4-mode Now Bar AVDs the golden
     * two-mode 520+260ms for every span, so an adjacent
     * four-mode switch crawled at a quarter of the golden
     * bar speed, while Galaxy Buds home scaled its own
     * durations by span and the native progress driver /
     * confirmation finish still ran the fixed 520+260ms:
     * home raced to the hold, parked, arrived early, then
     * froze at the liquid cap until the native arrival
     * cleared. Travel/arrival now scale by travelled
     * steps on home, the native driver, the confirmation
     * finish and the AVD animator XML alike. The factor
     * is sub-linear (0.45 + 0.55 * steps/(count-1)) so a
     * short hop is snappy without blinking past, and the
     * full span / golden two-mode pair keeps exactly
     * 520+260ms. Home mirrors the factor on its wider
     * canvas durations (573+317ms golden).
     */
    fun noiseTimingFactor(modeCount: Int, steps: Int): Float {
        if (modeCount !in 2..4) return 1f
        val fraction = steps.coerceIn(1, modeCount - 1)
            .toFloat() / (modeCount - 1)
        return 0.45f + 0.55f * fraction
    }

    // Round 428 (owner request): far jumps run at the
    // golden two-mode head speed, not merely for the
    // same total duration. Three-mode 1<->3 and
    // four-mode 1<->4 already span the full 254dp, so
    // they keep 520+260ms; four-mode 1<->3 / 2<->4
    // (and reverse) scale travel by travelled span and
    // arrival by arrival head distance (span tail leg
    // plus train length), giving the same average head
    // speed as two-mode in both legs: 347+158ms.
    // Adjacent hops keep the Round 417 sub-linear
    // factor so they do not blink past.
    fun noiseTravelTimingFactor(
        modeCount: Int,
        steps: Int
    ): Float {
        if (modeCount !in 2..4) return 1f
        val clampedSteps = steps.coerceIn(1, modeCount - 1)
        return if (clampedSteps >= 2) {
            clampedSteps.toFloat() / (modeCount - 1)
        } else {
            noiseTimingFactor(modeCount, steps)
        }
    }

    fun noiseArrivalTimingFactor(
        modeCount: Int,
        steps: Int
    ): Float {
        if (modeCount !in 2..4) return 1f
        val clampedSteps = steps.coerceIn(1, modeCount - 1)
        if (clampedSteps < 2) {
            return noiseTimingFactor(modeCount, steps)
        }
        // Round 430: four-mode two-step arrival is
        // decompressed 158 -> 194ms (home's arrival
        // duration). The Round 428 golden-speed rescale
        // made it the shortest arrival carrying the
        // joint-highest end velocity, with head contact
        // ~2dp before the hold: a visible surge into
        // the station. 194ms matches the full-span
        // mean acceleration; travel stays 346ms.
        if (modeCount == 4 && clampedSteps == 2) {
            return 194f / ARRIVAL_DURATION_MS
        }
        val span = 254f * clampedSteps / (modeCount - 1)
        val arrivalDistance = span * (1f - TRAIN_HOLD_PROGRESS) +
            trainLengthDp(span)
        val goldenDistance = 254f * (1f - TRAIN_HOLD_PROGRESS) +
            TRAIN_LENGTH_DP
        return arrivalDistance / goldenDistance
    }

    fun noiseTravelDurationMs(modeCount: Int, steps: Int): Long =
        (TRAVEL_DURATION_MS *
            noiseTravelTimingFactor(modeCount, steps)).toLong()
            .coerceAtLeast(1L)

    fun noiseArrivalDurationMs(modeCount: Int, steps: Int): Long =
        (ARRIVAL_DURATION_MS *
            noiseArrivalTimingFactor(modeCount, steps)).toLong()
            .coerceAtLeast(1L)

    // Round 421: velocity-continuous station entry,
    // mirroring Dart budsNoiseTravelFraction /
    // budsNoiseArrivalFraction and the Now Bar AVDs.
    // Travel brakes smoothly to 62% of its average head
    // speed at the 87% hold; arrival starts at exactly
    // that head speed and eases to rest as the tail
    // enters. The old linear/linear swap changed head
    // speed by +32% (two-mode/full span) to -16%
    // (adjacent four-mode) at the hold, the slight
    // hitch just before the station. Endpoints and
    // total durations are unchanged.
    const val STATION_ENTRY_VELOCITY_FACTOR = 0.62f

    fun travelFraction(raw: Float): Float {
        val x = raw.coerceIn(0f, 1f)
        val b = STATION_ENTRY_VELOCITY_FACTOR
        return x + (1f - b) * x * x + (b - 1f) * x * x * x
    }

    /** Segment of [travelFraction] entered at [start]. */
    fun travelSegmentFraction(start: Float, raw: Float): Float {
        val s = start.coerceIn(0f, 1f)
        val base = travelFraction(s)
        if (base >= 1f) return 1f
        return ((travelFraction(
            s + (1f - s) * raw.coerceIn(0f, 1f)
        ) - base) / (1f - base)).coerceIn(0f, 1f)
    }

    fun arrivalFraction(
        raw: Float,
        modeCount: Int,
        steps: Int
    ): Float {
        val x = raw.coerceIn(0f, 1f)
        val span = 254f * steps / (modeCount - 1)
        val train = trainLengthDp(span)
        val travelAvg = span * TRAIN_HOLD_PROGRESS /
            noiseTravelDurationMs(modeCount, steps)
        val arrivalAvg = (span * (1f - TRAIN_HOLD_PROGRESS) +
            train) / noiseArrivalDurationMs(modeCount, steps)
        val r = STATION_ENTRY_VELOCITY_FACTOR *
            travelAvg / arrivalAvg
        // Round 428: 3/4-mode arrival keeps head speed
        // at tail entry (end slope 1) so destination
        // liquid velocity does not collapse to ~0 at
        // the 1/3 / 1/2 cap then surge into post-fill.
        // Golden two-mode still eases to rest at full.
        val endSlope = if (modeCount == 2) 0f else 1f
        return r * x + (3f - 2f * r - endSlope) * x * x +
            (r + endSlope - 2f) * x * x * x
    }

    /**
     * Round 428: post-fill starts at the exact liquid
     * velocity held at the cap, then eases to rest at
     * full. Mirrors Dart budsNoiseLiquidPostFillFraction
     * and the generated Now Bar destination AVDs.
     */
    fun liquidPostFillFraction(
        raw: Float,
        modeCount: Int,
        steps: Int
    ): Float {
        val x = raw.coerceIn(0f, 1f)
        if (modeCount < 3) return x * x * (3f - 2f * x)
        val span = 254f * steps / (modeCount - 1)
        val train = trainLengthDp(span)
        val arrivalAvg = (span * (1f - TRAIN_HOLD_PROGRESS) +
            train) / noiseArrivalDurationMs(modeCount, steps)
        val cap = liquidCapFraction(modeCount)
        val endSlope = if (modeCount == 3) 1.35f else 1.05f
        val capVelocity = 48f * cap * endSlope * arrivalAvg /
            (train + BUTTON_RADIUS_DP)
        val startSlope = capVelocity * 240f /
            (48f * (1f - cap))
        return (startSlope * x +
            (3f - 2f * startSlope) * x * x +
            (startSlope - 2f) * x * x * x).coerceIn(0f, 1f)
    }

    /**
     * Progress velocity (per second) the arrival leg
     * starts with, so its head speed equals the travel
     * leg's braked speed at the hold. Head distance per
     * progress jumps at the hold (span before,
     * span + train/0.13 after), so this is far below
     * the travel leg's progress velocity.
     */
    fun arrivalInitialProgressVelocity(
        modeCount: Int,
        steps: Int,
        startProgress: Float
    ): Float {
        val span = 254f * steps / (modeCount - 1)
        val travelAvgHead = span * TRAIN_HOLD_PROGRESS /
            (noiseTravelDurationMs(modeCount, steps) / 1000f)
        val headPerProgress = if (
            startProgress < TRAIN_HOLD_PROGRESS
        ) {
            span
        } else {
            span + trainLengthDp(span) /
                (1f - TRAIN_HOLD_PROGRESS)
        }
        return STATION_ENTRY_VELOCITY_FACTOR *
            travelAvgHead / headPerProgress
    }

    // Round 383: Now Bar host bar runs only in the tube
    // between the two 48dp button edges on the 330dp
    // canvas (centres 38/292, radius 24): clip 62..268.
    // Head starts exactly at the source edge, holds at
    // translate 196.98 (87% of the 254dp span, less the
    // 24dp radius), touches the destination edge at
    // translate 206, and the tail is fully in at
    // translate 359 (254 span + 129 bar - 24 radius), so
    // no blue ever lies on either button/icon. Round 429:
    // these constants now match the animator XML (they
    // still said 202/335 from the Round 383 geometry,
    // skewing the arrival-variant prediction by ~2.5%).
    const val NOW_BAR_TRAIN_CLIP_LEFT_DP = 62f
    const val NOW_BAR_TRAIN_CLIP_WIDTH_DP = 206f
    const val NOW_BAR_TRAIN_HOLD_TRANSLATE_DP = 196.98f
    const val NOW_BAR_TRAIN_CONTACT_TRANSLATE_DP = 206f
    const val NOW_BAR_TRAIN_FINAL_TRANSLATE_DP = 359f

    // Round 386: the arrival swap is posted this long
    // before the travel drawable reaches its edge hold.
    // Building/parcelling/notifying only after the hold
    // (Round 383-385) turned that latency into a visible
    // pause with the head parked 4dp from the button.
    // The lead covers build + notify + SystemUI apply, so
    // the arrival drawable lands as the head reaches the
    // hold and keeps moving at the same total speed.
    const val ARRIVAL_POST_LEAD_MS = 50L

    // Round 430: four-mode two-step jumps (2->4 and
    // reverse) swap travel->arrival AVD this early,
    // into the a75 variant, instead of at the hold.
    // Their head contact lands ~2dp before the hold
    // and the arrival leg was compressed (now 194ms), so
    // a swap at the hold restarted the drawable
    // exactly at station entry and read as a hitch;
    // swapping 100ms early lets one AVD run
    // uninterrupted through contact and entry. Home
    // timing is unchanged (its arrival edge still
    // fires at the normal lead).
    const val TWO_STEP_ARRIVAL_POST_LEAD_MS = 100L

    // Round 387: after the visible arrival run, every
    // arrival animator holds the final (invisible, tail
    // fully inside) translate this long. A ProgressBar
    // indeterminate drawable is restarted by the host
    // when its Animatable finishes; settled cleanup is
    // delayed 1s (Round 385), so a bare 260ms arrival
    // replayed about five times before settled hid the
    // overlay. The hold must outlast that settled delay;
    // it does not change the visible run speed.
    const val ARRIVAL_FINAL_HOLD_MS = 2_500L

    // Arrival drawable start translates (dp), mirrored by
    // the buds_train_arrival_* animator XML. Variant
    // durations keep one constant total run
    // (travel + arrival = 780ms from the travel post):
    // an early swap therefore neither jumps in speed nor
    // finishes before the tail should enter.
    val NOW_BAR_ARRIVAL_STARTS_DP =
        listOf(0f, 73.76f, 135.53f, 177.48f, 196.98f)

    fun arrivalDurationMs(startTranslateDp: Float): Long {
        val travelElapsedMs = startTranslateDp
            .coerceIn(0f, NOW_BAR_TRAIN_HOLD_TRANSLATE_DP) *
            TRAVEL_DURATION_MS / NOW_BAR_TRAIN_HOLD_TRANSLATE_DP
        return (TRAVEL_DURATION_MS + ARRIVAL_DURATION_MS -
            travelElapsedMs).toLong()
            .coerceAtLeast(ARRIVAL_DURATION_MS)
    }

    // Round 391: Now Bar liquid button levels mirror the
    // Galaxy Buds physics in the host AVDs. Source blue
    // drains top-down (translateY 0 -> 48dp) while the bar
    // leaves, reaching empty exactly at head contact
    // (translate 206); destination stays empty until that
    // contact, then fills bottom-up (48 -> 0) while the
    // 129dp tail enters, full at final translate 335.
    // buds_liquid_* animator XML mirrors these numbers for
    // every travel/arrival variant, in the same posts as
    // the train, so notify count is unchanged.
    const val NOW_BAR_LIQUID_DIAMETER_DP = 48f

    fun liquidSourceTranslateYDp(
        barTranslateDp: Float
    ): Float = NOW_BAR_LIQUID_DIAMETER_DP *
        barTranslateDp.coerceIn(
            0f, NOW_BAR_TRAIN_CONTACT_TRANSLATE_DP
        ) / NOW_BAR_TRAIN_CONTACT_TRANSLATE_DP

    fun liquidContactDurationMs(
        startTranslateDp: Float
    ): Long {
        val start = startTranslateDp.coerceIn(
            0f, NOW_BAR_TRAIN_HOLD_TRANSLATE_DP
        )
        return (arrivalDurationMs(start) *
            (NOW_BAR_TRAIN_CONTACT_TRANSLATE_DP - start) /
            (NOW_BAR_TRAIN_FINAL_TRANSLATE_DP - start))
            .toLong()
    }

    fun liquidFillDurationMs(
        startTranslateDp: Float
    ): Long = arrivalDurationMs(startTranslateDp) -
        liquidContactDurationMs(startTranslateDp)

    /** Nearest arrival variant start to a predicted head. */
    fun arrivalVariantStartDp(
        predictedTranslateDp: Float
    ): Float = NOW_BAR_ARRIVAL_STARTS_DP.minByOrNull {
        kotlin.math.abs(it - predictedTranslateDp)
    } ?: NOW_BAR_TRAIN_HOLD_TRANSLATE_DP

    /**
     * Predicted host-bar head translate at the moment an
     * arrival post started now will be applied: linear
     * travel from the travel post, plus the post lead,
     * capped at the edge hold.
     */
    fun predictedNowBarTranslateDp(
        travelPostedAtElapsedMs: Long?,
        nowElapsedMs: Long
    ): Float {
        if (travelPostedAtElapsedMs == null) {
            return NOW_BAR_TRAIN_HOLD_TRANSLATE_DP
        }
        val elapsedMs = (nowElapsedMs - travelPostedAtElapsedMs +
            ARRIVAL_POST_LEAD_MS).coerceAtLeast(0L)
        // Round 421: travel head follows the braked
        // curve, so prediction samples the same curve.
        return (travelFraction(
            elapsedMs.toFloat() / TRAVEL_DURATION_MS
        ) * NOW_BAR_TRAIN_HOLD_TRANSLATE_DP)
            .coerceIn(0f, NOW_BAR_TRAIN_HOLD_TRANSLATE_DP)
    }

    /**
     * Round 376: confirmation arrival easing. Smootherstep
     * has zero velocity at both ends, so the bar neither
     * jumps away from the 87% hold nor stops abruptly at
     * the station; progress 1 still lands exactly on the
     * confirmed activation frame.
     */
    fun arrivalProgress(
        startProgress: Float,
        t: Float,
        initialVelocityPerSec: Float = 0f,
        arrivalDurationMs: Long = ARRIVAL_DURATION_MS
    ): Float {
        val start = startProgress.coerceIn(0f, 1f)
        val x = t.coerceIn(0f, 1f)
        val delta = 1f - start
        if (delta <= 0f) return 1f
        // Round 380: cubic Hermite carrying the travel
        // velocity into the station. Smootherstep starts at
        // zero velocity, so an early confirmation while the
        // bar was still moving fast visibly stuttered.
        // Initial slope is clamped for monotonicity; final
        // slope is zero, landing exactly at progress 1.
        val durationSec = arrivalDurationMs / 1000f
        val m0 = (initialVelocityPerSec * durationSec)
            .coerceIn(0f, 2.5f * delta)
        val x2 = x * x
        val x3 = x2 * x
        return (start + m0 * x +
            (3f * delta - 2f * m0) * x2 +
            (m0 - 2f * delta) * x3).coerceIn(start, 1f)
    }

    /**
     * Round 378: destination-button blue fraction gated
     * by the bar head touching the destination circle
     * (radius 24dp). Exactly 0 before contact, then it
     * fills as the solid bar enters and reaches 1 only
     * when the tail is in the station at progress 1.
     */
    fun destinationBlueFraction(
        progress: Float,
        spanDp: Float,
        modeCount: Int = 2
    ): Float {
        val p = progress.coerceIn(0f, 1f)
        val length = trainLengthDp(spanDp)
        val arrival = if (p <= TRAIN_HOLD_PROGRESS) {
            0f
        } else {
            (p - TRAIN_HOLD_PROGRESS) / (1f - TRAIN_HOLD_PROGRESS)
        }
        val headDistance = spanDp * p + length * arrival
        val contactDistance = spanDp - BUTTON_RADIUS_DP
        val raw = ((headDistance - contactDistance) /
            (length + BUTTON_RADIUS_DP)).coerceIn(0f, 1f)
        return smoothDestinationLiquid(raw, modeCount) *
            liquidCapFraction(modeCount)
    }

    /**
     * Round 418: destination fill as one continuous
     * Hermite curve instead of linear segments. The old
     * level rose at one speed to the 1/3 / 1/2 cap, then
     * jumped to the faster post-fill speed, which read as
     * steps entering the station. Zero slope at head
     * contact and an end slope matched to the post-fill
     * leg (see Dart budsNoiseLiquidPostFillFraction and
     * the generated Now Bar destination AVDs) keep one
     * velocity through the cap. Two modes end at full,
     * so their end slope is zero.
     */
    fun smoothDestinationLiquid(
        raw: Float,
        modeCount: Int = 2
    ): Float {
        val x = raw.coerceIn(0f, 1f)
        val endSlope = when (modeCount) {
            3 -> 1.35f
            4 -> 1.05f
            else -> 0f
        }
        val x2 = x * x
        return ((3f - endSlope) * x2 +
            (endSlope - 2f) * x2 * x).coerceIn(0f, 1f)
    }

    // Round 412: three/four-mode stops are much closer
    // than the two-mode span. A fixed 129dp bar therefore
    // stretched across neighbouring, unselected stops.
    // Scale the train to the travelled span (the golden
    // two-mode 254/256dp span still gets the full 129dp)
    // and clip it to the tube between the source and
    // destination button edges only.
    fun trainLengthDp(spanDp: Float): Float {
        val tubeDp = (kotlin.math.abs(spanDp) -
            2f * BUTTON_RADIUS_DP).coerceAtLeast(0f)
        return minOf(TRAIN_LENGTH_DP, tubeDp * 0.63f)
    }

    // Round 430: flat bar ends tuck 3dp into each
    // station (the button circle draws over the tuck
    // in the 3/4-mode vector and home), so head and
    // tail sit flush against the station edge with
    // no curved-cap gap. Mirrors the vector clip
    // paths and Dart budsNoiseSegmentBounds.
    const val TRAIN_STATION_TUCK_DP = 3f

    fun segmentClipLeftDp(
        sourceDp: Float,
        destinationDp: Float
    ): Float = minOf(sourceDp, destinationDp) +
        BUTTON_RADIUS_DP - TRAIN_STATION_TUCK_DP

    fun segmentClipRightDp(
        sourceDp: Float,
        destinationDp: Float
    ): Float = maxOf(sourceDp, destinationDp) -
        BUTTON_RADIUS_DP + TRAIN_STATION_TUCK_DP

    /** Progress where the head first touches destination edge. */
    fun liquidFillStartProgress(spanDp: Float): Float {
        val span = kotlin.math.abs(spanDp)
        val touchDistance = span - BUTTON_RADIUS_DP
        if (touchDistance <= 0f) return 0f
        val holdDistance = span * TRAIN_HOLD_PROGRESS
        if (touchDistance <= holdDistance) {
            return touchDistance / span
        }
        return TRAIN_HOLD_PROGRESS +
            (1f - TRAIN_HOLD_PROGRESS) *
            (touchDistance - holdDistance) /
            (span * (1f - TRAIN_HOLD_PROGRESS) +
                trainLengthDp(span))
    }

    /**
     * Liquid levels mirroring Galaxy Buds home and the
     * host AVDs, as a function of head position (dp),
     * not progress fraction. Round 417: the old
     * progress-space model made the destination rise
     * several times faster during late travel than
     * during arrival on short 3/4-mode spans (fillStart
     * far before the hold), a visible velocity cliff at
     * the hold. Head-space levels keep one liquid speed
     * per head speed: source empties exactly at head
     * contact, destination is empty before contact and
     * fills while the tail enters, capped per mode
     * count at progress 1 (post-fill completes it).
     */
    fun liquidFractions(
        progress: Float,
        spanDp: Float,
        modeCount: Int = 2
    ): Pair<Float, Float> {
        val p = progress.coerceIn(0f, 1f)
        val span = kotlin.math.abs(spanDp)
        val arrival = if (p <= TRAIN_HOLD_PROGRESS) {
            0f
        } else {
            (p - TRAIN_HOLD_PROGRESS) / (1f - TRAIN_HOLD_PROGRESS)
        }
        val headDistance = span * p +
            trainLengthDp(span) * arrival
        val contactDistance = span - BUTTON_RADIUS_DP
        // Round 421: smoothstep drain, zero slope at
        // contact like the destination fill, instead of
        // linear drain stopping abruptly there.
        val drain = if (contactDistance <= 0f) {
            1f
        } else {
            (headDistance / contactDistance).coerceIn(0f, 1f)
        }
        val source = 1f - drain * drain * (3f - 2f * drain)
        return source to destinationBlueFraction(
            p, span, modeCount
        )
    }

    /**
     * Head-front x in dp. Travel reaches the 87%
     * confirmation hold as before; the arrival leg
     * (0.87..1) overshoots the destination centre by one
     * full bar length, so the continuous tail follows
     * into the station and no blue is left on the track
     * at progress 1, in either direction.
     */
    fun trainHeadDp(
        sourceDp: Float,
        destinationDp: Float,
        progress: Float
    ): Float {
        val p = progress.coerceIn(0f, 1f)
        val direction = when {
            destinationDp > sourceDp -> 1f
            destinationDp < sourceDp -> -1f
            else -> 0f
        }
        val arrival = if (p <= TRAIN_HOLD_PROGRESS) {
            0f
        } else {
            (p - TRAIN_HOLD_PROGRESS) / (1f - TRAIN_HOLD_PROGRESS)
        }
        return sourceDp + (destinationDp - sourceDp) * p +
            direction * trainLengthDp(destinationDp - sourceDp) *
            arrival
    }

    // Round 392: grey track bounds are the outer button
    // edges, never the centres. A round-capped line drawn
    // to an edge still protrudes half its 6dp width onto
    // the button, so the bitmap also uses a butt cap.
    const val BUTTON_RADIUS_DP = 24f

    fun trackLeftDp(centersDp: List<Float>): Float =
        centersDp.first() + BUTTON_RADIUS_DP

    fun trackRightDp(centersDp: List<Float>): Float =
        centersDp.last() - BUTTON_RADIUS_DP

    fun centersDp(widthDp: Float, modeCount: Int): List<Float> {
        require(widthDp >= 0f) { "widthDp must not be negative" }
        require(modeCount in 1..4) { "modeCount must be in 1..4" }
        if (modeCount == 1) return listOf(widthDp / 2f)
        val edgeInset = minOf(EDGE_INSET_DP, widthDp / 4f)
        val spacing = (widthDp - 2f * edgeInset) / (modeCount - 1)
        return List(modeCount) { index -> edgeInset + index * spacing }
    }

    /**
     * Display order for Galaxy Buds home, Now Bar and
     * the simulator. Four modes run
     * Off -> Ambient -> Adaptive -> ANC and the golden
     * two-mode pair stays Off left, ANC right. Three
     * modes are per-model (see ANC_OFF_AMBIENT /
     * OFF_AMBIENT_ANC below): the caller's list is the
     * model's own noiseModes in display order, so it is
     * preserved as given. Unknown extra modes (a
     * reported mode outside the model set) keep their
     * relative order after the canonical stops.
     */
    fun orderedModes(
        modes: List<GalaxyBudsNoiseMode>
    ): List<GalaxyBudsNoiseMode> {
        val distinct = modes.distinct()
        val canonical = when (distinct.size) {
            4 -> listOf(
                GalaxyBudsNoiseMode.OFF,
                GalaxyBudsNoiseMode.AMBIENT,
                GalaxyBudsNoiseMode.ADAPTIVE,
                GalaxyBudsNoiseMode.ANC
            )
            // Per-model order, preserved from the model.
            3 -> distinct
            2 -> listOf(
                GalaxyBudsNoiseMode.OFF,
                GalaxyBudsNoiseMode.ANC,
                GalaxyBudsNoiseMode.AMBIENT,
                GalaxyBudsNoiseMode.ADAPTIVE
            )
            else -> distinct
        }
        return canonical.filter { it in distinct } +
            distinct.filter { it !in canonical }
    }

    /**
     * Round 414: destination liquid level at the moment
     * the train tail has fully entered the station
     * (progress 1). Four-mode buttons are half blue,
     * three-mode buttons about a third blue, then the
     * level keeps rising to full over
     * [LIQUID_POST_FILL_MS]. The golden two-mode pair
     * is full exactly at tail entry, as before.
     */
    fun liquidCapFraction(modeCount: Int): Float = when (modeCount) {
        4 -> 0.5f
        3 -> 1f / 3f
        else -> 1f
    }

    const val LIQUID_POST_FILL_MS = 240L

    /**
     * Round 414: nearest 3/4-mode arrival AVD variant
     * (start progress) to the host bar's predicted real
     * position when an arrival post started now will be
     * applied, mirroring the two-mode predicted
     * translate. No travel post on record means the bar
     * is assumed parked at the hold.
     */
    fun arrivalVariantProgress(
        travelPostedAtElapsedMs: Long?,
        nowElapsedMs: Long,
        travelDurationMs: Long = TRAVEL_DURATION_MS,
        leadMs: Long = ARRIVAL_POST_LEAD_MS,
        allowA75: Boolean = false
    ): Float {
        if (travelPostedAtElapsedMs == null) {
            return TRAIN_HOLD_PROGRESS
        }
        val elapsedMs = (nowElapsedMs - travelPostedAtElapsedMs +
            leadMs).coerceAtLeast(0L)
        val predicted = (travelFraction(
            elapsedMs.toFloat() /
                travelDurationMs.coerceAtLeast(1L)
        ) * TRAIN_HOLD_PROGRESS)
            .coerceIn(0f, TRAIN_HOLD_PROGRESS)
        // Round 429: the a55 variant timeline actually
        // starts at effective progress ~0.599, not its
        // 0.55 label (its remaining-travel segment is
        // entered at travel time fraction 0.55/0.87), so
        // pick the nearest actual start while still
        // returning the label the AVD slot map keys on.
        val a55Effective = travelFraction(
            0.55f / TRAIN_HOLD_PROGRESS
        ) * TRAIN_HOLD_PROGRESS
        // Round 430: a75 (four-mode two-step only)
        // starts at effective progress ~0.784.
        val a75Effective = travelFraction(
            0.75f / TRAIN_HOLD_PROGRESS
        ) * TRAIN_HOLD_PROGRESS
        val candidates = mutableListOf(
            0f to 0f,
            a55Effective to 0.55f,
            TRAIN_HOLD_PROGRESS to TRAIN_HOLD_PROGRESS
        )
        if (allowA75) {
            candidates.add(a75Effective to 0.75f)
        }
        return candidates.minByOrNull {
            kotlin.math.abs(it.first - predicted)
        }?.second ?: TRAIN_HOLD_PROGRESS
    }
}

/**
 * Round 322: Now Bar is a notification, not a Flutter surface.
 * Android rate-limits notification enqueueing (about five
 * updates per second per package) and silently drops excess
 * updates. The old 60-120Hz bitmap flipbook therefore lost
 * intermediate and, critically, final confirmed frames; the
 * signature cache then believed that final state had posted,
 * so nothing repainted it while Galaxy Buds home (local
 * AnimatedContainer) already showed the real mode. Capsule
 * posts are coalesced to a safe cadence and the latest state
 * is always trailed after the window.
 */
internal object GalaxyBudsCapsulePostPolicy {
    const val MIN_POST_INTERVAL_MS = 250L

    // Round 380: the 250ms window swallowed the whole
    // Tắt<->ANC blue-bar animation on Now Bar: the initial
    // pending frame (progress 0, bar still clipped behind
    // the source circle) posted, every travel/arrival frame
    // inside the window deferred, and the trailing refresh
    // then posted only the final settled state, so Cường
    // never saw the bar. While a noise switch is pending,
    // capsule frames post at 50ms (20fps: ~8 travel frames
    // + ~4 arrival frames, far below the old 60-120Hz
    // flipbook that lost frames); ordinary capsule updates
    // keep the 250ms window, and the final settled state
    // still gets a forced verification repost after 250ms.
    // Round 382: two-mode sliders no longer post animation
    // frames at all (host AnimatedVectorDrawable).
    // Round 414: three/four-mode sliders run the same
    // host AVD mechanism per ordered pair, so no slider
    // posts bitmap animation frames any more; this
    // interval only paces non-host capsule refreshes.
    const val NOISE_ANIMATION_POST_INTERVAL_MS = 200L

    // Round 385: the two-mode arrival post already carries
    // the final button colours and its finite host bar ends
    // with the tail inside the station, so the settled
    // cleanup post is not part of the visible animation.
    // Posting it immediately made every rapid switch spend
    // three notification updates inside ~780ms; after
    // repeated switches that burst, plus ordinary package
    // updates, ate the enqueue budget and later travel /
    // arrival posts were delayed or dropped. Delay the
    // cleanup/verification by one second and cancel it on
    // the next tap: rapid switches spend only travel +
    // arrival, while a stopped switch still gets its
    // settled verification. Bitmap-frame sliders keep the
    // shorter verification delay.
    const val HOST_TRAIN_SETTLED_DELAY_MS = 1_000L

    fun needsSettledVerification(modeCount: Int): Boolean = true

    fun settledVerificationDelayMs(modeCount: Int): Long =
        // Round 414: every mode count settles through the
        // host AVD (arrival + liquid post-fill), so the
        // cleanup post is delayed the same second.
        HOST_TRAIN_SETTLED_DELAY_MS

    /**
     * True while a host-AVD settled-only refresh should be
     * held back after the arrival post. The arrival frame
     * is visually final, so holding cleanup cannot strand
     * the slider; it only spreads notification updates out
     * of Android's rate-limit burst window.
     */
    fun shouldHoldHostTrainSettled(
        modeCount: Int,
        lastPostAtElapsedMs: Long?,
        nowElapsedMs: Long,
        forceRepost: Boolean
    ): Boolean =
        modeCount in 2..4 && !forceRepost &&
            lastPostAtElapsedMs != null &&
            nowElapsedMs - lastPostAtElapsedMs <
            HOST_TRAIN_SETTLED_DELAY_MS

    enum class Decision { POST, DEFER, DEDUPE }

    fun decision(
        lastPostAtElapsedMs: Long?,
        nowElapsedMs: Long,
        signatureChanged: Boolean,
        forceRepost: Boolean = false,
        minIntervalMs: Long = MIN_POST_INTERVAL_MS
    ): Decision = when {
        !signatureChanged && !forceRepost -> Decision.DEDUPE
        lastPostAtElapsedMs == null -> Decision.POST
        nowElapsedMs - lastPostAtElapsedMs >= minIntervalMs ->
            Decision.POST
        else -> Decision.DEFER
    }

    fun delayRemainingMs(
        lastPostAtElapsedMs: Long?,
        nowElapsedMs: Long,
        minIntervalMs: Long = MIN_POST_INTERVAL_MS
    ): Long {
        val last = lastPostAtElapsedMs ?: return 0L
        return (minIntervalMs - (nowElapsedMs - last))
            .coerceAtLeast(0L)
    }
}

/**
 * Round 370: after the spanned-text rounds, Cường's Buds
 * notification still existed with chip text/icons and SPP/BLE
 * running, but Samsung no longer drew the standby pill.
 * Updating that same notification id in place did not make
 * Samsung rebuild the Now Bar. The first Buds post of a
 * process/service start (or after a capsule style-version
 * change) therefore cancels the surviving notification and
 * posts the same data again, exactly once per pair; later
 * scans return to ordinary signature dedupe.
 */
internal object GalaxyBudsCapsuleCleanRepostPolicy {
    fun needsCleanRepost(
        notificationActive: Boolean,
        alreadyCleanedThisStart: Boolean,
        lastPostedStyleVersion: Int?,
        currentStyleVersion: Int
    ): Boolean =
        notificationActive &&
            !alreadyCleanedThisStart &&
            lastPostedStyleVersion != currentStyleVersion
}

/**
 * Round 320: an earbud dropped into the open case must show
 * its white bolt and % beside the case % at once. The old
 * parse only kept a charging earbud's level when the other
 * earbud was NOT charging, so both earbuds in the open case
 * vanished and Now Bar showed case % alone; and a plain
 * status frame arriving before the charging byte settled
 * hid the in-case earbud the same way. Placement in-case
 * (3/4) with a real SPP level below full is charging in the
 * open case; the level itself is always the SPP raw level,
 * never BLE, so no stale percent can return. A closed lid
 * still hides everything via lidClosed in mergeInto.
 */
/**
 * Round 596/597: any of the 13 lines can scan as UNKNOWN
 * when fully renamed and neither BLE nor cached SDP carries
 * its device-ID UUID. Round 596 covered only the nine
 * SPP_NEW lines (Buds2..Buds4 Pro). The four older lines
 * were still stuck at --: Buds+ / Live / Pro use
 * SPP_STANDARD and original Buds uses SPP_LEGACY with the
 * legacy frame. UNKNOWN still gets no guessed model or
 * features; an explicit manager open may read battery over
 * whichever of those three channels SDP actually proves,
 * in that priority (modern pairs may also advertise the
 * generic UUIDs). Buds2 is the only SPP_NEW generation
 * whose extended-status charging byte sits at [36]
 * (Pro [42], FE/Core [43]), so a short 37..41-byte
 * extended payload may use that byte; longer payloads keep
 * placement-derived charging only.
 */
internal enum class GalaxyBudsUnknownProbeChannel(
    val sppUuid: String,
    val legacyFrame: Boolean,
    val reportsCaseBattery: Boolean
) {
    SPP_NEW(
        "2e73a4ad-332d-41fc-90e2-16bef06523f2",
        legacyFrame = false, reportsCaseBattery = true
    ),
    SPP_STANDARD(
        "00001101-0000-1000-8000-00805f9b34fb",
        legacyFrame = false,
        reportsCaseBattery = true
    ),
    SPP_LEGACY(
        "00001102-0000-1000-8000-00805f9b34fd",
        legacyFrame = true,
        reportsCaseBattery = false
    )
}

internal object GalaxyBudsUnknownProbePolicy {
    fun channelFor(
        serviceUuids: Collection<String>
    ): GalaxyBudsUnknownProbeChannel? {
        val uuids = serviceUuids.map { it.lowercase(Locale.ROOT) }
        return when {
            SPP_NEW in uuids ->
                GalaxyBudsUnknownProbeChannel.SPP_NEW
            SPP_STANDARD in uuids ->
                GalaxyBudsUnknownProbeChannel.SPP_STANDARD
            SPP_LEGACY in uuids ->
                GalaxyBudsUnknownProbeChannel.SPP_LEGACY
            else -> null
        }
    }

    fun canReadBattery(
        model: GalaxyBudsModel,
        channel: GalaxyBudsUnknownProbeChannel?
    ): Boolean = model == GalaxyBudsModel.UNKNOWN &&
        channel != null

    fun chargingByteIndex(
        model: GalaxyBudsModel,
        payloadSize: Int
    ): Int? = when (model) {
        GalaxyBudsModel.BUDS2 -> 36
        GalaxyBudsModel.BUDS2_PRO,
        GalaxyBudsModel.BUDS3_PRO -> 42
        GalaxyBudsModel.BUDS3,
        GalaxyBudsModel.BUDS_FE, GalaxyBudsModel.BUDS_CORE,
        GalaxyBudsModel.BUDS3_FE, GalaxyBudsModel.BUDS4,
        GalaxyBudsModel.BUDS4_PRO -> 43
        GalaxyBudsModel.UNKNOWN ->
            if (payloadSize in 37..41) 36 else null
        else -> null
    }
}

internal object GalaxyBudsChargingPolicy {
    fun isCharging(
        chargingByteFlag: Boolean,
        placement: Int?,
        level: Int?
    ): Boolean = chargingByteFlag ||
        (placement in 3..4 && level != null && level in 1..99)

    fun showsLevel(
        wornLevel: Int?,
        charging: Boolean,
        placement: Int?
    ): Boolean = wornLevel != null || charging ||
        placement in 3..4

    // Round 321: case % follows the open case holding an
    // earbud, not the charging flags. A full (100%) in-case
    // earbud derives no charging, so the old merge rule
    // "both levels shown and neither charging hides case"
    // dropped case % exactly when the in-case earbud was
    // full, beside a worn earbud or with both inside.
    // Both worn means neither in case, so case still hides.
    fun showsCaseLevel(
        inCaseLeft: Boolean,
        inCaseRight: Boolean,
        batteryLeft: Int?,
        batteryRight: Int?
    ): Boolean = (inCaseLeft || inCaseRight) &&
        (batteryLeft != null || batteryRight != null)

    // Round 601 (owner Buds3 test): both earbuds stayed
    // stable in the open case and the case read connected,
    // but its percent vanished. L/R parsing already falls
    // back to the previous level when a status frame reports
    // 0/absent; case parsing did not, so one such frame wiped
    // only the case percent while placement still proved the
    // earbuds were inside. Retain the last reported case
    // level through that frame. A frame proving both earbuds
    // are out of the case still clears it, and a newly
    // reported level always wins.
    fun retainedCaseLevel(
        reported: Int?,
        previous: Int?,
        placementLeft: Int?,
        placementRight: Int?,
        previousInCase: Boolean
    ): Int? = reported ?: previous?.takeIf {
        placementLeft in 3..4 || placementRight in 3..4 ||
            (placementLeft == null && placementRight == null &&
                previousInCase)
    }

    // Round 325 (owner report): one earbud charging in the
    // open case flickered on Now Bar, then charging earbud +
    // case hid although the lid was never closed. BLE
    // advertisements go sparse once an earbud settles in the
    // open case, and the LE twin ACL drops on its own; the
    // Round 304 watchdog read both as a closed lid, the next
    // SPP frame reopened it, and the cycle flickered until a
    // false close stuck. Neither signal proves a closed lid
    // while the SPP session is alive: its status frames are
    // authoritative, and a real lid close shows there as the
    // in-case earbud vanishing. Only with no live session may
    // long BLE silence close the case.
    // Round 599: 2.5s was not sustained silence. Open-case
    // advertisements go sparse and Android may duty-cycle a
    // long scan, so that threshold false-closed a pair whose
    // lid was still open. Only the sustained-silence window
    // in GalaxyBudsDisconnectPolicy may close it, and only
    // with no live SPP session (placement frames win).
    fun shouldMarkCaseClosed(
        sessionAlive: Boolean,
        bleSilenceMs: Long
    ): Boolean = !sessionAlive &&
        bleSilenceMs >=
        GalaxyBudsDisconnectPolicy.BLE_SILENCE_CONFIRM_MS
}

/**
 * Round 396 (owner video): opening the lid without taking
 * the earbuds out made Galaxy Buds home alternate every
 * second between 100/100/84 connected and --/--/--
 * disconnected. The ACL/scan flap was treated as an explicit
 * disconnect at once, which hid the last SPP snapshot even
 * though the pair returned immediately. A known open-case
 * snapshot is therefore held through a short grace window;
 * only expiry with no live SPP session and no fresh BLE
 * advertisement confirms a real disconnect / closed lid.
 */
internal object GalaxyBudsDisconnectPolicy {
    const val GRACE_MS = 8_000L

    // Round 599: a fresh advertisement from this pair is
    // presence proof for an open case, with no total hold
    // cap: every new advertisement resets the age, so the
    // entry/snapshot is held indefinitely while they keep
    // arriving. The same boundary is the sustained-silence
    // confirmation: age reaching it (with no live SPP
    // session) is the first moment BLE may close the case.
    // 30s trades a slower hide after a real lid close when
    // SPP is already dead (placement/lidClosed/explicit
    // signals still close at once) against false-closing
    // sparse open-case advertisements.
    const val BLE_FRESH_MS = 30_000L
    const val BLE_SILENCE_CONFIRM_MS = 30_000L

    fun isBleFresh(
        bleAdvertisementAgeMs: Long?
    ): Boolean = bleAdvertisementAgeMs != null &&
        bleAdvertisementAgeMs in 0L until BLE_FRESH_MS

    /**
     * Age of the newest advertisement from one of this
     * pair's known addresses (classic/LE twins, session,
     * held entry). Advertisements from any other address
     * never count: a nearby pair must not hold this one,
     * and the old global last-advertisement timestamp did
     * exactly that. Null = this pair has never been heard
     * advertising on a known address.
     */
    fun advertisementAgeMs(
        nowElapsedMs: Long,
        candidateAddresses: Collection<String>,
        lastAdvertisementAtByAddress: Map<String, Long>
    ): Long? {
        val candidates = candidateAddresses
            .mapTo(mutableSetOf()) { it.uppercase() }
        val newest = lastAdvertisementAtByAddress.entries
            .filter { it.key.uppercase() in candidates }
            .maxOfOrNull { it.value } ?: return null
        return nowElapsedMs - newest
    }

    fun shouldHoldSnapshot(
        detailKnown: Boolean,
        lidClosed: Boolean,
        explicitDisconnect: Boolean,
        hasLevel: Boolean,
        anyConnected: Boolean,
        anyInCase: Boolean,
        anyWearing: Boolean
    ): Boolean = detailKnown && !lidClosed &&
        !explicitDisconnect && hasLevel &&
        (anyConnected || anyInCase || anyWearing)

    // Round 598: snapshot grace alone did not stabilise
    // surfaces. Scan/profile list itself flaps open-lid, so
    // Connected island/Now Bar and Tùy chỉnh lost the pair
    // even while snapshot was held. Hold last detailed
    // open-case device entry while SPP live or grace active.
    // Round 599: grace/sessionLost expiry must not drop it
    // while this pair's own advertisement is still fresh;
    // that expiry was the remaining open-lid flicker.
    fun shouldHoldOpenCaseDevice(
        detailKnown: Boolean,
        lidClosed: Boolean,
        explicitDisconnect: Boolean,
        hasLevel: Boolean,
        anyInCase: Boolean,
        sessionAlive: Boolean,
        graceActive: Boolean,
        sessionLostAgeMs: Long?,
        bleAdvertisementAgeMs: Long? = null
    ): Boolean = detailKnown && !lidClosed &&
        !explicitDisconnect && hasLevel && anyInCase &&
        (sessionAlive || graceActive ||
            isBleFresh(bleAdvertisementAgeMs) ||
            (sessionLostAgeMs != null &&
                sessionLostAgeMs in 0L until 15_000L))

    fun shouldConfirmDisconnect(
        elapsedMs: Long,
        sessionAlive: Boolean,
        bleAdvertisementAgeMs: Long?,
        openCase: Boolean = false
    ): Boolean {
        if (sessionAlive || elapsedMs < GRACE_MS) {
            return false
        }
        if (!openCase) {
            return bleAdvertisementAgeMs == null ||
                bleAdvertisementAgeMs >= 2_500L
        }
        // Open case: fresh own-pair BLE holds indefinitely.
        // Sustained silence confirms; never hearing this
        // pair on a known address also needs the full
        // sustained window, so scan/SPP get time to prove
        // the twin address instead of closing at grace end.
        return if (bleAdvertisementAgeMs == null) {
            elapsedMs >= BLE_SILENCE_CONFIRM_MS
        } else {
            bleAdvertisementAgeMs >= BLE_SILENCE_CONFIRM_MS
        }
    }

    /**
     * Round 599: an identical event signature is the same
     * surface state (levels, charging, placement, session,
     * lid, mode, fit/find all ride the signature), so
     * republishing it only reposts Now Bar and rebuilds
     * Tùy chỉnh — the visible flicker. Force is lifecycle
     * intent, not a licence to republish identical state;
     * recovery reads current state on attach/poll instead.
     */
    fun shouldPublishSnapshot(
        previousSignature: String?,
        signature: String,
        forcePublish: Boolean
    ): Boolean = previousSignature != signature
}

/**
 * User-facing Galaxy Buds features (Rounds 286, 353). The home
 * UI and native command guard are driven only by this catalog:
 * a feature a model does not list is hidden and its command is
 * refused, never shown as a dead button. UNKNOWN lists only
 * About because guessing capabilities for an unidentified pair
 * would show controls its firmware may not have.
 *
 * Catalog sources, in priority order: Samsung manuals/support
 * for whether a model offers a feature, REA of jellymgr /
 * budsunitemgr for Buds3/Buds4-generation protocol, and the
 * GalaxyBudsClient device specs for legacy protocol/revision
 * gates. A feature Samsung offers only through phone-side or
 * Round 579 REA: 360 audio, neck stretch, Blade Lights,
 * hearing enhancements, voice notifications and Bixby/voice
 * controls are driven independently (SPP + phone engines);
 * only controls a model truly lacks stay hidden.
 * Firmware update is deliberately absent (owner decision).
 */
internal enum class GalaxyBudsFeature {
    NOISE_CONTROL,
    EQUALIZER,
    CUSTOM_EQUALIZER,
    TOUCH_CONTROLS,
    TOUCH_LOCK,
    TOUCH_CALL_CONTROLS,
    IN_EAR_DETECTION,
    FIND_EARBUDS,
    AUDIO,
    VOICE_DETECT,
    ADAPTIVE_EQ,
    SOUND_BALANCE,
    ONE_EAR_NOISE,
    VOICE_BOOST,
    HEARING_ENHANCEMENTS,
    GAMING_MODE,
    NOTIFICATIONS,
    EARBUD_LIGHTS,
    FIT_TEST,
    SEAMLESS_CONNECTION,
    VOICE_CONTROLS,
    AUDIO_360,
    NECK_STRETCH,
    TIPS,
    RENAME,
    RESET,
    ABOUT
}

/** Gesture family; drives touch UI wording and payload shape. */
internal enum class GalaxyBudsTouchProfile {
    /** Buds / Buds+ / Live: tap, touch-and-hold, 5-byte lock. */
    LEGACY_TAP,

    /** Buds Pro..Buds Core: tap, touch-and-hold, 5/7-byte lock. */
    STANDARD_TAP,

    /** Buds3 family: pinch, pinch-hold, swipe, 9-byte lock. */
    PINCH,

    /** Buds4 family: pinch/swipe, 10-byte lock, master forced on. */
    PINCH_BUDS4
}

private val F = GalaxyBudsFeature.entries.associateBy { it.name }

private fun featuresOf(vararg names: String): Set<GalaxyBudsFeature> =
    names.map { F.getValue(it) }.toSet()

// Every identified model: noise, preset EQ, touch, wearing
// detection, find, Samsung-delegated voice notifications,
// tips/manual, rename, reset and About. Gaming, seamless and
// the rest are added per model below; the original Buds has
// neither gaming nor seamless/auto-switch in Samsung docs.
private val KNOWN_BASE = featuresOf(
    "NOISE_CONTROL", "EQUALIZER", "TOUCH_CONTROLS",
    "IN_EAR_DETECTION", "FIND_EARBUDS", "NOTIFICATIONS",
    "TIPS", "RENAME", "RESET", "ABOUT"
)
// Round 626 audit (Samsung manuals/support, Dec 2026):
// original Buds has wear sensors but no configurable
// in-ear detection setting (that starts at Buds+).
private val KNOWN_BASE_NO_IN_EAR = KNOWN_BASE -
    GalaxyBudsFeature.IN_EAR_DETECTION
private val GAMING_SEAMLESS = featuresOf(
    "GAMING_MODE", "SEAMLESS_CONNECTION"
)
private val AUDIO_BALANCE = featuresOf("AUDIO", "SOUND_BALANCE")
private val ONE_EAR = featuresOf("ONE_EAR_NOISE")
private val CALL_TOUCH = featuresOf("TOUCH_CALL_CONTROLS")
// REA 2026-12-27: official touch lock exists on tap
// generations only. Pinch models (Buds3/3 Pro/3 FE/
// Buds4/4 Pro) have no lock row in Samsung manager;
// the old master byte did not block pinch/swipe.
private val TOUCH_LOCK = featuresOf("TOUCH_LOCK")
private val VOICE = featuresOf("VOICE_CONTROLS")
private val AUDIO_360 = featuresOf("AUDIO_360")

private val BUDS_FEATURES = KNOWN_BASE_NO_IN_EAR + TOUCH_LOCK
// Bixby voice wake-up starts at Buds Live; Buds+ only
// launches Bixby by touch-and-hold, no wake toggle.
private val BUDS_PLUS_FEATURES = KNOWN_BASE + TOUCH_LOCK +
    GAMING_SEAMLESS
private val BUDS_LIVE_FEATURES = KNOWN_BASE + TOUCH_LOCK +
    GAMING_SEAMLESS +
    AUDIO_BALANCE + VOICE + AUDIO_360
// Buds Live "hearing enhancement" firmware was the L/R
// balance slider only; customize-ambient hearing
// enhancements (msg 130) start at Buds2 Pro / Buds FE.
private val BUDS_PRO_FEATURES = KNOWN_BASE + TOUCH_LOCK +
    GAMING_SEAMLESS +
    AUDIO_BALANCE + ONE_EAR + VOICE + AUDIO_360 +
    featuresOf("VOICE_DETECT")
private val BUDS2_FEATURES = KNOWN_BASE + TOUCH_LOCK +
    GAMING_SEAMLESS +
    AUDIO_BALANCE + ONE_EAR + CALL_TOUCH + VOICE + AUDIO_360 +
    featuresOf("FIT_TEST")
private val BUDS2_PRO_FEATURES = BUDS2_FEATURES +
    featuresOf("VOICE_DETECT", "HEARING_ENHANCEMENTS", "NECK_STRETCH")
private val BUDS_FE_FEATURES = KNOWN_BASE + TOUCH_LOCK +
    GAMING_SEAMLESS +
    AUDIO_BALANCE + ONE_EAR + CALL_TOUCH + VOICE +
    featuresOf("FIT_TEST", "HEARING_ENHANCEMENTS")
// Samsung spec: Bixby Voice Wake-up No, 360 Audio No;
// SM-R410 manual lists Earbud fit test.
private val BUDS_CORE_FEATURES = KNOWN_BASE + TOUCH_LOCK +
    GAMING_SEAMLESS +
    AUDIO_BALANCE + ONE_EAR + CALL_TOUCH +
    featuresOf("FIT_TEST")
// Buds3 (open-type): ANC/Tắt only, no ambient, no voice
// detect, no fit test (Round 333 device proof: msg 157
// written twice, never ACKed). Adaptive EQ, balance,
// one-ear noise and the voice-boost pair are REA-proven.
private val BUDS3_FEATURES = KNOWN_BASE + GAMING_SEAMLESS +
    AUDIO_BALANCE + ONE_EAR + CALL_TOUCH + VOICE + AUDIO_360 +
    featuresOf(
        "CUSTOM_EQUALIZER", "ADAPTIVE_EQ", "VOICE_BOOST",
        "NECK_STRETCH"
    )
private val BUDS3_PRO_FEATURES = KNOWN_BASE + GAMING_SEAMLESS +
    AUDIO_BALANCE + ONE_EAR + CALL_TOUCH + VOICE + AUDIO_360 +
    featuresOf(
        "CUSTOM_EQUALIZER", "VOICE_DETECT", "ADAPTIVE_EQ",
        "VOICE_BOOST", "HEARING_ENHANCEMENTS",
        "EARBUD_LIGHTS", "FIT_TEST", "NECK_STRETCH"
    )
// Round 625: Buds3 FE has no earbud blade LED (only
// the case status LED), so EARBUD_LIGHTS is Buds3 Pro
// only. Round 626 (SM-R420 manual): Custom EQ and the
// Boost dialogue + Loudness normalization pair ARE
// offered; no accelerometer/gyro, so no neck stretch
// and 360 runs without head tracking (already gated
// in GalaxyBudsCommandPolicy).
private val BUDS3_FE_FEATURES = KNOWN_BASE + GAMING_SEAMLESS +
    AUDIO_BALANCE + ONE_EAR + CALL_TOUCH + VOICE + AUDIO_360 +
    featuresOf("CUSTOM_EQUALIZER", "VOICE_BOOST", "FIT_TEST")
private val BUDS4_FEATURES = KNOWN_BASE + GAMING_SEAMLESS +
    AUDIO_BALANCE + ONE_EAR + CALL_TOUCH + VOICE + AUDIO_360 +
    featuresOf("CUSTOM_EQUALIZER", "ADAPTIVE_EQ", "NECK_STRETCH")
private val BUDS4_PRO_FEATURES = BUDS4_FEATURES + featuresOf(
    "VOICE_DETECT", "HEARING_ENHANCEMENTS", "FIT_TEST"
)

/** How a model accepts a noise-mode command over SPP. */
internal enum class GalaxyBudsNoiseCommand {
    /** Unified NOISE_CONTROLS (120) with the mode code: Buds Pro and later. */
    MODERN,

    /** SET_AMBIENT_MODE (128) with 1/0: Galaxy Buds and Buds+. */
    LEGACY_AMBIENT,

    /** SET_NOISE_REDUCTION (152) with 1/0: Galaxy Buds Live. */
    LEGACY_ANC
}

// Samsung SPP service UUIDs by generation (GalaxyBudsClient).
private const val SPP_LEGACY = "00001102-0000-1000-8000-00805f9b34fd"
private const val SPP_STANDARD = "00001101-0000-1000-8000-00805f9b34fb"
private const val SPP_NEW = "2e73a4ad-332d-41fc-90e2-16bef06523f2"

// Three-mode display order is per-model. REA of the
// manager APKs (2026-12-23): every 8.5 manager
// (berry/zenith/pearl/piano/gemstone) ships two
// card_noise_control layouts and picks
// card_noise_control_oneui8x (Off -> Ambient -> ANC)
// when isSupportOneUIVersion(80000), else the legacy
// card_noise_control (ANC -> Off -> Ambient).
// atticmgr (Buds Pro, 6.0) ships only the legacy
// layout, so Buds Pro stays ANC -> Off -> Ambient;
// Buds2 keeps that order too (owner-verified).
// Buds2 Pro / FE / Core / Buds3 FE follow the OneUI 8
// layout, matching the four-mode order below.
private val ANC_OFF_AMBIENT = listOf(
    GalaxyBudsNoiseMode.ANC,
    GalaxyBudsNoiseMode.OFF,
    GalaxyBudsNoiseMode.AMBIENT
)
private val OFF_AMBIENT_ANC = listOf(
    GalaxyBudsNoiseMode.OFF,
    GalaxyBudsNoiseMode.AMBIENT,
    GalaxyBudsNoiseMode.ANC
)
private val OFF_AMBIENT_ADAPTIVE_ANC = listOf(
    GalaxyBudsNoiseMode.OFF,
    GalaxyBudsNoiseMode.AMBIENT,
    GalaxyBudsNoiseMode.ADAPTIVE,
    GalaxyBudsNoiseMode.ANC
)

/**
 * Every Galaxy Buds model Samsung has shipped, with the noise modes
 * its own settings page offers, the SPP service UUID its manager
 * channel listens on, and the frame format it speaks.
 *
 * Mode sets follow Samsung's manuals, not just the protocol: the
 * open-fit Buds3 exposes ANC on/off only (no ambient/adaptive in its
 * settings), while Buds3 Pro / Buds4 / Buds4 Pro add ambient and
 * adaptive, the sealed models (Buds Pro, Buds2, Buds2 Pro, Buds FE,
 * Buds Core, Buds3 FE) offer ANC + ambient, Buds Live is ANC-only,
 * and the original Buds / Buds+ are ambient-only.
 */
internal enum class GalaxyBudsModel(
    val displayName: String,
    /** Modes in slider display order (Round 414). */
    val noiseModes: List<GalaxyBudsNoiseMode>,
    val sppUuid: String,
    val noiseCommand: GalaxyBudsNoiseCommand,
    /** Original Buds: 0xFE/0xEE frames with a type+size header. */
    val legacyFrame: Boolean = false,
    /**
     * Original Buds (2019, SM-R170) never reports a case
     * battery: fridaymgr REA (2026-12-23) has only
     * main_battery_left/right + widget gauges L/R, no case
     * gauge/drawable; the SM-R170 manual shows each earbud
     * in Galaxy Wearable and the case level only as front
     * LED bands (<30 / 30-60 / >60). Buds+ is the first
     * model whose status frame carries a case percent.
     * Every surface must hide the case row/percent for a
     * model with this false, never invent one.
     */
    val reportsCaseBattery: Boolean = true,
    /** Bluetooth-name fragments, matched most-specific model first. */
    val nameFragments: List<String> = emptyList(),
    /** Samsung device IDs (colour variants) from the SPP service UUID. */
    val deviceIds: Set<Int> = emptySet(),
    /** Proven device-ID -> colour name. Round 431 REA of
     * Samsung manager APKs: each manager switches directly
     * on this ID in getEarBudsColorCode()/analytics and
     * returns its home_image_<colour>; GalaxyBudsClient
     * DeviceIds agrees except Buds3 FE marketing labels.
     * Still unknown, never guessed: Buds 257/14336 (no
     * colour code in fridaymgr), Buds2 14337, Buds2 Pro 325.
     * Special colours without a bundled photo keep their
     * true colorName and use the representative model photo. */
    val colorByDeviceId: Map<Int, String> = emptyMap(),
    /** Round 278: 9-band custom EQ (Buds3 generation and later,
     * GalaxyBudsClient PR #722). Pre-Buds3 models and Buds Core
     * are presets-only; UNKNOWN stays off (never guess). */
    val supportsCustomEq: Boolean = false,
    /** Round 286/353 capability catalog driving UI + guard. */
    val features: Set<GalaxyBudsFeature> = KNOWN_BASE,
    /** Samsung manual model code, e.g. SM-R530; null = unknown. */
    val manualCode: String? = null,
    val touchProfile: GalaxyBudsTouchProfile =
        GalaxyBudsTouchProfile.STANDARD_TAP,
    /**
     * Minimum extended-status revision for revision-gated
     * features (legacy firmware). A gated feature is hidden
     * and refused until a status frame proves the revision;
     * Buds3 golden paths carry no gate.
     */
    val featureMinExtRevision: Map<GalaxyBudsFeature, Int> =
        emptyMap()
) {
    BUDS(
        displayName = "Galaxy Buds",
        noiseModes = listOf(GalaxyBudsNoiseMode.OFF, GalaxyBudsNoiseMode.AMBIENT),
        sppUuid = SPP_LEGACY,
        noiseCommand = GalaxyBudsNoiseCommand.LEGACY_AMBIENT,
        legacyFrame = true,
        reportsCaseBattery = false,
        nameFragments = listOf("galaxy buds (", "galaxy buds"),
        deviceIds = setOf(257, 14336),
        features = BUDS_FEATURES,
        manualCode = "SM-R170",
        touchProfile = GalaxyBudsTouchProfile.LEGACY_TAP
    ),
    BUDS_PLUS(
        displayName = "Galaxy Buds+",
        noiseModes = listOf(GalaxyBudsNoiseMode.OFF, GalaxyBudsNoiseMode.AMBIENT),
        sppUuid = SPP_STANDARD,
        noiseCommand = GalaxyBudsNoiseCommand.LEGACY_AMBIENT,
        nameFragments = listOf("buds+", "buds plus"),
        deviceIds = (258..266).toSet(),
        colorByDeviceId = mapOf(
            258 to "Blue", 259 to "Pink", 260 to "Black",
            261 to "White", 262 to "Thom Browne", 263 to "Red",
            264 to "Aura Blue", 265 to "Olympic",
            266 to "Purple"
        ),
        features = BUDS_PLUS_FEATURES,
        manualCode = "SM-R175",
        touchProfile = GalaxyBudsTouchProfile.LEGACY_TAP,
        featureMinExtRevision = mapOf(GalaxyBudsFeature.SEAMLESS_CONNECTION to 11)
    ),
    BUDS_LIVE(
        displayName = "Galaxy Buds Live",
        noiseModes = listOf(GalaxyBudsNoiseMode.OFF, GalaxyBudsNoiseMode.ANC),
        sppUuid = SPP_STANDARD,
        noiseCommand = GalaxyBudsNoiseCommand.LEGACY_ANC,
        nameFragments = listOf("buds live"),
        deviceIds = (278..284).toSet(),
        colorByDeviceId = mapOf(
            278 to "Mystic Black", 279 to "Mystic White",
            280 to "Mystic Bronze", 281 to "Mystic Red",
            282 to "Mystic Blue", 283 to "Thom Browne",
            284 to "Black Onyx"
        ),
        features = BUDS_LIVE_FEATURES,
        manualCode = "SM-R180",
        touchProfile = GalaxyBudsTouchProfile.LEGACY_TAP,
        featureMinExtRevision = mapOf(GalaxyBudsFeature.SEAMLESS_CONNECTION to 3, GalaxyBudsFeature.SOUND_BALANCE to 7, GalaxyBudsFeature.AUDIO_360 to 9)
    ),
    BUDS_PRO(
        displayName = "Galaxy Buds Pro",
        noiseModes = ANC_OFF_AMBIENT,
        sppUuid = SPP_STANDARD,
        noiseCommand = GalaxyBudsNoiseCommand.MODERN,
        // "buds pro" alone would also match Pixel Buds Pro.
        nameFragments = listOf("galaxy buds pro"),
        deviceIds = (298..301).toSet(),
        colorByDeviceId = mapOf(
            298 to "Phantom Black", 299 to "Phantom Silver",
            300 to "Phantom Violet", 301 to "Phantom White"
        ),
        features = BUDS_PRO_FEATURES,
        manualCode = "SM-R190",
        touchProfile = GalaxyBudsTouchProfile.STANDARD_TAP,
        featureMinExtRevision = mapOf(GalaxyBudsFeature.ONE_EAR_NOISE to 8, GalaxyBudsFeature.SOUND_BALANCE to 5, GalaxyBudsFeature.AUDIO_360 to 2)
    ),
    BUDS2(
        displayName = "Galaxy Buds2",
        noiseModes = ANC_OFF_AMBIENT,
        sppUuid = SPP_NEW,
        noiseCommand = GalaxyBudsNoiseCommand.MODERN,
        nameFragments = listOf("buds2"),
        deviceIds = (313..321).toSet() + 14337,
        colorByDeviceId = mapOf(
            313 to "White", 314 to "Graphite", 315 to "Yellow",
            316 to "Olive", 317 to "Lavender",
            318 to "Thom Browne", 319 to "Maison Kitsuné",
            320 to "Black Onyx", 321 to "Grey"
        ),
        features = BUDS2_FEATURES,
        manualCode = "SM-R177",
        touchProfile = GalaxyBudsTouchProfile.STANDARD_TAP,
        featureMinExtRevision = mapOf(GalaxyBudsFeature.ONE_EAR_NOISE to 3, GalaxyBudsFeature.TOUCH_CALL_CONTROLS to 7, GalaxyBudsFeature.AUDIO_360 to 8)
    ),
    BUDS2_PRO(
        displayName = "Galaxy Buds2 Pro",
        noiseModes = OFF_AMBIENT_ANC,
        sppUuid = SPP_NEW,
        noiseCommand = GalaxyBudsNoiseCommand.MODERN,
        nameFragments = listOf("buds2 pro"),
        deviceIds = (325..328).toSet(),
        colorByDeviceId = mapOf(
            326 to "Graphite", 327 to "White",
            328 to "Bora Purple"
        ),
        features = BUDS2_PRO_FEATURES,
        manualCode = "SM-R510",
        touchProfile = GalaxyBudsTouchProfile.STANDARD_TAP,
        featureMinExtRevision = mapOf(GalaxyBudsFeature.TOUCH_CALL_CONTROLS to 1)
    ),
    BUDS_FE(
        displayName = "Galaxy Buds FE",
        noiseModes = OFF_AMBIENT_ANC,
        sppUuid = SPP_NEW,
        noiseCommand = GalaxyBudsNoiseCommand.MODERN,
        nameFragments = listOf("buds fe"),
        deviceIds = setOf(330, 331),
        colorByDeviceId = mapOf(330 to "Graphite", 331 to "White"),
        features = BUDS_FE_FEATURES,
        manualCode = "SM-R400N",
        touchProfile = GalaxyBudsTouchProfile.STANDARD_TAP
    ),
    BUDS_CORE(
        displayName = "Galaxy Buds Core",
        noiseModes = OFF_AMBIENT_ANC,
        sppUuid = SPP_NEW,
        noiseCommand = GalaxyBudsNoiseCommand.MODERN,
        nameFragments = listOf("buds core"),
        deviceIds = setOf(322, 323),
        colorByDeviceId = mapOf(322 to "Black", 323 to "White"),
        features = BUDS_CORE_FEATURES,
        manualCode = "SM-R410",
        touchProfile = GalaxyBudsTouchProfile.STANDARD_TAP
    ),
    BUDS3(
        displayName = "Galaxy Buds3",
        noiseModes = listOf(GalaxyBudsNoiseMode.OFF, GalaxyBudsNoiseMode.ANC),
        sppUuid = SPP_NEW,
        noiseCommand = GalaxyBudsNoiseCommand.MODERN,
        nameFragments = listOf("buds3"),
        deviceIds = setOf(333, 334),
        colorByDeviceId = mapOf(333 to "Silver", 334 to "White"),
        supportsCustomEq = true,
        features = BUDS3_FEATURES,
        manualCode = "SM-R530",
        touchProfile = GalaxyBudsTouchProfile.PINCH,
        featureMinExtRevision = mapOf(GalaxyBudsFeature.VOICE_BOOST to 3)
    ),
    BUDS3_PRO(
        displayName = "Galaxy Buds3 Pro",
        noiseModes = OFF_AMBIENT_ADAPTIVE_ANC,
        sppUuid = SPP_NEW,
        noiseCommand = GalaxyBudsNoiseCommand.MODERN,
        nameFragments = listOf("buds3 pro"),
        deviceIds = setOf(340, 341),
        colorByDeviceId = mapOf(340 to "Silver", 341 to "White"),
        supportsCustomEq = true,
        features = BUDS3_PRO_FEATURES,
        manualCode = "SM-R630",
        touchProfile = GalaxyBudsTouchProfile.PINCH
    ),
    BUDS3_FE(
        displayName = "Galaxy Buds3 FE",
        noiseModes = OFF_AMBIENT_ANC,
        sppUuid = SPP_NEW,
        noiseCommand = GalaxyBudsNoiseCommand.MODERN,
        nameFragments = listOf("buds3 fe"),
        deviceIds = setOf(347, 348),
        // Manager resource names silver/white depict the
        // marketing Black/Gray pair; do not label Silver.
        colorByDeviceId = mapOf(347 to "Black", 348 to "Gray"),
        supportsCustomEq = true,
        features = BUDS3_FE_FEATURES,
        manualCode = "SM-R420",
        touchProfile = GalaxyBudsTouchProfile.PINCH
    ),
    BUDS4(
        displayName = "Galaxy Buds4",
        noiseModes = OFF_AMBIENT_ADAPTIVE_ANC,
        sppUuid = SPP_NEW,
        noiseCommand = GalaxyBudsNoiseCommand.MODERN,
        nameFragments = listOf("buds4"),
        deviceIds = setOf(355, 356),
        colorByDeviceId = mapOf(355 to "Black", 356 to "White"),
        supportsCustomEq = true,
        features = BUDS4_FEATURES,
        manualCode = "SM-R540",
        touchProfile = GalaxyBudsTouchProfile.PINCH_BUDS4
    ),
    BUDS4_PRO(
        displayName = "Galaxy Buds4 Pro",
        noiseModes = OFF_AMBIENT_ADAPTIVE_ANC,
        sppUuid = SPP_NEW,
        noiseCommand = GalaxyBudsNoiseCommand.MODERN,
        nameFragments = listOf("buds4 pro"),
        deviceIds = (359..361).toSet(),
        colorByDeviceId = mapOf(
            359 to "Black", 360 to "White", 361 to "Pink Gold"
        ),
        supportsCustomEq = true,
        features = BUDS4_PRO_FEATURES,
        manualCode = "SM-R640",
        touchProfile = GalaxyBudsTouchProfile.PINCH_BUDS4
    ),

    /**
     * A buds-shaped device whose exact model could not be read
     * (renamed/future pair). No capability is guessed: no noise
     * slider, no feature command, About only. Battery from a
     * status frame may still show; the reported mode is never
     * turned into a control.
     */
    UNKNOWN(
        displayName = "Galaxy Buds",
        noiseModes = emptyList(),
        sppUuid = SPP_NEW,
        noiseCommand = GalaxyBudsNoiseCommand.MODERN,
        features = setOf(GalaxyBudsFeature.ABOUT)
    );

    fun hasFeature(
        feature: GalaxyBudsFeature,
        extRevision: Int? = null
    ): Boolean {
        if (feature !in features) return false
        val min = featureMinExtRevision[feature] ?: return true
        return extRevision != null && extRevision >= min
    }

    fun availableFeatures(
        extRevision: Int? = null
    ): Set<GalaxyBudsFeature> =
        features.filter { hasFeature(it, extRevision) }.toSet()

    /** Touch-and-hold action codes this model accepts. */
    val touchHoldOptions: List<Int>
        get() = when (this) {
            BUDS -> listOf(0, 1, 2, 3, 4)
            BUDS_PLUS, BUDS_LIVE -> listOf(1, 2, 3, 4)
            BUDS_PRO, BUDS2, BUDS2_PRO, BUDS_FE, BUDS_CORE ->
                listOf(1, 2, 3, 4)
            BUDS3, BUDS3_PRO, BUDS3_FE, BUDS4, BUDS4_PRO ->
                listOf(1, 2, 3, 4, 5)
            UNKNOWN -> emptyList()
        }


    companion object {
        // Exposed for tests / callers checking the modern channel.
        const val SPP_LEGACY_UUID = SPP_LEGACY
        const val SPP_STANDARD_UUID = SPP_STANDARD
        const val SPP_NEW_UUID = SPP_NEW

        // Renamable models (>= Buds2) advertise a device-ID service
        // UUID: this prefix plus the 16-bit Samsung device ID, so
        // the model survives a rename that hides it from the name.
        private const val DEVICE_ID_UUID_PREFIX = "d908aab5-7a90-4cbe-8641-86a553db"

        // Round 354: strict model tokens. A future
        // "Galaxy Buds5" / "Galaxy Buds4 FE" must not fall
        // through substring matching into an old model and
        // its legacy UUID/frame; it is UNKNOWN read-only.
        // Owner text after a known model ("Buds3 Pro của
        // Cường", "Galaxy Buds2 Pro (AB12)") still matches.
        private val BY_NAME: List<Pair<GalaxyBudsModel, Regex>> =
            listOf(
                BUDS4_PRO to Regex("""buds4\s+pro(?![0-9a-z])"""),
                BUDS3_PRO to Regex("""buds3\s+pro(?![0-9a-z])"""),
                BUDS2_PRO to Regex("""buds2\s+pro(?![0-9a-z])"""),
                BUDS3_FE to Regex("""buds3\s+fe(?![0-9a-z])"""),
                BUDS_FE to Regex("""buds\s+fe(?![0-9a-z])"""),
                BUDS_CORE to Regex("""buds\s+core(?![0-9a-z])"""),
                BUDS_LIVE to Regex("""buds\s+live(?![0-9a-z])"""),
                BUDS_PLUS to Regex("""buds\+(?![0-9a-z])|buds\s+plus(?![0-9a-z])"""),
                BUDS_PRO to Regex("""galaxy\s+buds\s+pro(?![0-9a-z])"""),
                BUDS4 to Regex("""buds4(?![0-9a-z]|\s+(?:pro|fe|core|live|plus)\b)"""),
                BUDS3 to Regex("""buds3(?![0-9a-z]|\s+(?:pro|fe|core|live|plus)\b)"""),
                BUDS2 to Regex("""buds2(?![0-9a-z]|\s+(?:pro|fe|core|live|plus)\b)"""),
                BUDS to Regex("""galaxy\s+buds(?=\s*\(|\s*$)""")
            )

        /**
         * Identifies the model from the raw Bluetooth name and the
         * advertised service UUIDs. Returns null when neither says
         * this is a Galaxy Buds at all.
         */
        fun detect(name: String?, serviceUuids: Collection<String>): GalaxyBudsModel? =
            detectIdentity(name, serviceUuids)?.model

        /** Round 300: model + colour. Colour comes only from
         * the device-ID service UUID (Samsung colour variant);
         * name/SPP-only detection leaves colour null. */
        fun detectIdentity(
            name: String?,
            serviceUuids: Collection<String>
        ): GalaxyBudsIdentity? {
            val uuids = serviceUuids.map { it.lowercase(Locale.ROOT) }
            fromDeviceIdUuid(uuids)?.let { return it }
            val normalized = name?.lowercase(Locale.ROOT).orEmpty()
            BY_NAME.firstOrNull { (_, pattern) ->
                pattern.containsMatchIn(normalized)
            }?.let {
                return GalaxyBudsIdentity(it.first, null, null)
            }
            // Galaxy Buds name with an unrecognised model
            // suffix: future/renamed Samsung pair, UNKNOWN
            // read-only rather than an old model guess.
            if (normalized.contains("galaxy buds")) {
                return GalaxyBudsIdentity(UNKNOWN, null, null)
            }
            // SPP channel present but no readable model: a
            // renamed or future pair. SPP_NEW/SPP_LEGACY are
            // Samsung channels; SPP_STANDARD is the generic
            // Serial Port UUID other brands also expose, so
            // callers must let explicit other-brand evidence
            // defeat this weak UNKNOWN (Round 637).
            if (SPP_NEW in uuids || SPP_STANDARD in uuids || SPP_LEGACY in uuids) {
                return GalaxyBudsIdentity(UNKNOWN, null, null)
            }
            return null
        }

        /**
         * Round 637: service UUIDs that prove Samsung on
         * their own — a known device-ID UUID or Samsung's
         * proprietary/legacy SPP channel. The generic
         * Serial Port UUID (SPP_STANDARD, 0x1101) is
         * deliberately absent: soundcore and most other
         * headphone brands expose it for their own app.
         */
        fun hasProvenSamsungServiceUuid(
            serviceUuids: Collection<String>
        ): Boolean {
            val uuids = serviceUuids.map {
                it.lowercase(Locale.ROOT)
            }
            return fromDeviceIdUuid(uuids) != null ||
                SPP_NEW in uuids || SPP_LEGACY in uuids
        }

        /** Round 595: BLE advertisement service UUIDs may
         * carry the same device-ID UUID. Round 596: this is
         * only an identity upgrade when address/name match;
         * rename alone does not explain UNKNOWN. */
        fun identityFromServiceUuids(
            serviceUuids: Collection<String>
        ): GalaxyBudsIdentity? = fromDeviceIdUuid(
            serviceUuids.map { it.lowercase(Locale.ROOT) }
        )

        private fun fromDeviceIdUuid(
            uuids: List<String>
        ): GalaxyBudsIdentity? {
            for (uuid in uuids) {
                if (!uuid.startsWith(DEVICE_ID_UUID_PREFIX)) continue
                val suffix = uuid.removePrefix(DEVICE_ID_UUID_PREFIX)
                val raw = suffix.toIntOrNull(16) ?: continue
                // The ID is a 16-bit value; accept either byte order
                // and only when it lands on a known device ID.
                val swapped = ((raw and 0xFF) shl 8) or (raw shr 8)
                for (id in listOf(raw, swapped)) {
                    entries.firstOrNull { id in it.deviceIds }?.let { model ->
                        return GalaxyBudsIdentity(
                            model, model.colorByDeviceId[id], id
                        )
                    }
                }
            }
            return null
        }
    }
}

/**
 * Round 353: one native guard for every Buds feature command.
 * UI hiding is not enough: a stale page, a model switch or a
 * direct platform call must never send a command the connected
 * model (at its proven firmware revision) does not support.
 * Pure and unit-tested across the whole matrix.
 */
internal object GalaxyBudsCommandPolicy {
    fun requiredFeature(command: String): GalaxyBudsFeature? =
        when (command) {
            "touchLock" -> GalaxyBudsFeature.TOUCH_LOCK
            "mediaControls", "touchHold",
            "touchHoldLeft", "touchHoldRight" ->
                GalaxyBudsFeature.TOUCH_CONTROLS
            "callPinch", "callPinchHold" ->
                GalaxyBudsFeature.TOUCH_CALL_CONTROLS
            "inEar" -> GalaxyBudsFeature.IN_EAR_DETECTION
            "gaming" -> GalaxyBudsFeature.GAMING_MODE
            "voiceDetect", "voiceDetectDuration" ->
                GalaxyBudsFeature.VOICE_DETECT
            "adaptiveEq" -> GalaxyBudsFeature.ADAPTIVE_EQ
            "soundBalance" -> GalaxyBudsFeature.SOUND_BALANCE
            "oneEarNoise" -> GalaxyBudsFeature.ONE_EAR_NOISE
            "voiceBoostPair", "voiceBoost",
            "loudnessNormalization" -> GalaxyBudsFeature.VOICE_BOOST
            "fitTest" -> GalaxyBudsFeature.FIT_TEST
            "seamless" -> GalaxyBudsFeature.SEAMLESS_CONNECTION
            "bladeLightStyle", "bladeLightsOff" ->
                GalaxyBudsFeature.EARBUD_LIGHTS
            "hearingAmbient", "hearingLeft", "hearingRight",
            "hearingBoost", "hearingNoiseReduction" ->
                GalaxyBudsFeature.HEARING_ENHANCEMENTS
            "spatialAudio", "headTracking",
            "gyroCalibration" -> GalaxyBudsFeature.AUDIO_360
            "neckStretch", "neckCalibration",
            "neckInterval" -> GalaxyBudsFeature.NECK_STRETCH
            "bixbyWakeUp", "bixbyLanguage", "bixbyKeyword",
            "hotCommand", "hotCommandLanguage" ->
                GalaxyBudsFeature.VOICE_CONTROLS
            "voiceNotifications", "voiceNotiIgnoreScreen" ->
                GalaxyBudsFeature.NOTIFICATIONS
            "resetBuds" -> GalaxyBudsFeature.RESET
            "findStart", "findStop", "findMute",
            "findMuteLeft", "findMuteRight" ->
                GalaxyBudsFeature.FIND_EARBUDS
            else -> null
        }

    fun allows(
        model: GalaxyBudsModel,
        command: String,
        value: Int = 0,
        left: Int = 0,
        right: Int = 0,
        extRevision: Int? = null
    ): Boolean {
        val feature = requiredFeature(command) ?: return false
        if (!model.hasFeature(feature, extRevision)) return false
        return when (command) {
            "touchHold" -> {
                // 0 = hold off, except original Buds where 0 is
                // the voice-assistant action itself.
                fun ok(v: Int) = v in model.touchHoldOptions ||
                    (v == 0 && model != GalaxyBudsModel.BUDS)
                ok(left) && ok(right)
            }
            // Round 583: touchNoiseCycle removed. It was an
            // orphan command with no UI, no persisted state
            // and no REA-proven payload semantics/readback;
            // inventing a cycle UI would guess the wire.
            "touchHoldLeft", "touchHoldRight" ->
                value in model.touchHoldOptions ||
                    (value == 0 &&
                        model != GalaxyBudsModel.BUDS)
            "findMuteLeft", "findMuteRight" -> value in 0..1
            "hearingLeft", "hearingRight" -> value in 0..4
            "voiceDetectDuration" -> value in 0..2
            "soundBalance" -> value in 0..32
            "findMute" -> left in 0..1 && right in 0..1
            "bladeLightStyle" -> value in 1..3
            // Round 615: boolean 360 commands take 0/1
            // only; value=2 used to read as "on".
            "spatialAudio", "gyroCalibration" -> value in 0..1
            "hearingAmbient" -> value in 0..1
            "hearingNoiseReduction" -> value in 0..14
            "bixbyLanguage" -> value in 0..10
            "hotCommandLanguage" -> value in 0..1
            "neckInterval" -> value in listOf(10, 20, 30)
            "headTracking" -> value in 0..1 && model !in setOf(
                GalaxyBudsModel.BUDS_LIVE,
                GalaxyBudsModel.BUDS_PRO,
                GalaxyBudsModel.BUDS2,
                GalaxyBudsModel.BUDS3_FE
            ) && (model != GalaxyBudsModel.BUDS2_PRO ||
                (extRevision ?: 0) >= 8)
            "bixbyKeyword" -> value in 0..1 && model !in setOf(
                GalaxyBudsModel.BUDS_PLUS,
                GalaxyBudsModel.BUDS_LIVE,
                GalaxyBudsModel.BUDS_PRO,
                GalaxyBudsModel.BUDS2
            )
            "hotCommand", "hotCommandLanguage" -> model !in setOf(
                GalaxyBudsModel.BUDS_PLUS,
                GalaxyBudsModel.BUDS_LIVE,
                GalaxyBudsModel.BUDS_PRO
            )
            else -> true
        }
    }

    fun allowsNoiseMode(
        model: GalaxyBudsModel,
        mode: GalaxyBudsNoiseMode
    ): Boolean = model.hasFeature(
        GalaxyBudsFeature.NOISE_CONTROL
    ) && mode in model.noiseModes

    /**
     * Round 614 migration: a pinch model carrying a stale
     * touchLocked preference from before Round 613 may still
     * have master=0 on the buds themselves, and the lock row
     * is gone so the user cannot undo it. The caller must
     * resend the full touch-options payload (master forced
     * to 1 by [touchOptionsPayload]) and only then delete
     * the preference; a failed send keeps it for the next
     * connection. UNKNOWN never migrates (no guessing).
     */
    fun needsStaleTouchLockMigration(
        model: GalaxyBudsModel,
        touchLockedPrefPresent: Boolean
    ): Boolean = touchLockedPrefPresent &&
        model != GalaxyBudsModel.UNKNOWN &&
        !model.hasFeature(GalaxyBudsFeature.TOUCH_LOCK)

    /**
     * LOCK_TOUCHPAD (144) payload by generation. Fields are
     * master, tap/pinch, double, triple, hold, then call
     * double/hold where supported. Buds3 adds swipe + double
     * pinch-hold advanced (REA jellymgr, 9 bytes); Buds4 is
     * 10 bytes with master/quick-launch/unused forced to 1
     * (budsunitemgr/GalaxyBudsClient). Legacy/standard tap
     * models take 5 bytes, or 7 with call controls proven.
     */
    fun touchOptionsPayload(
        model: GalaxyBudsModel,
        locked: Boolean,
        media: Boolean,
        callPinch: Boolean,
        callHold: Boolean,
        extRevision: Int? = null,
        lightingStyle: Int = 0,
        doublePinchAdvanced: Int = 0
    ): ByteArray {
        fun b(v: Boolean) = (if (v) 1 else 0).toByte()
        // Unsupported pinch models ignore any stale lock
        // preference: master stays on, media/call fields
        // keep their own switches.
        val master = !locked ||
            !model.hasFeature(GalaxyBudsFeature.TOUCH_LOCK)
        return when (model.touchProfile) {
            GalaxyBudsTouchProfile.PINCH_BUDS4 -> byteArrayOf(
                1, b(media && master), b(media && master),
                b(media && master), b(master),
                b(callPinch && master), b(callHold && master),
                b(media && master), 1, 1
            )
            GalaxyBudsTouchProfile.PINCH ->
                if (model == GalaxyBudsModel.BUDS3_PRO ||
                    model == GalaxyBudsModel.BUDS3_FE
                ) {
                    // REA paran/gemstone: 10 bytes, [8] lighting
                    // style, [9] double pinch-hold advanced.
                    // Buds3 FE has no blade LED, but keep its
                    // proven 10-byte touch payload and force the
                    // unused style byte to 0.
                    byteArrayOf(
                        b(master), b(media), b(media), b(media), 1,
                        b(callPinch), b(callHold), b(media),
                        if (model.hasFeature(
                                GalaxyBudsFeature.EARBUD_LIGHTS
                            )
                        ) {
                            lightingStyle.coerceIn(0, 3).toByte()
                        } else {
                            0
                        },
                        doublePinchAdvanced.coerceIn(0, 1).toByte()
                    )
                } else {
                    byteArrayOf(
                        b(master), b(media), b(media), b(media), 1,
                        b(callPinch), b(callHold), b(media),
                        doublePinchAdvanced.coerceIn(0, 1).toByte()
                    )
                }
            GalaxyBudsTouchProfile.STANDARD_TAP ->
                if (model.hasFeature(
                        GalaxyBudsFeature.TOUCH_CALL_CONTROLS,
                        extRevision
                    )
                ) {
                    byteArrayOf(
                        b(master), b(media), b(media), b(media), 1,
                        b(callPinch), b(callHold)
                    )
                } else {
                    byteArrayOf(
                        b(master), b(media), b(media), b(media), 1
                    )
                }
            GalaxyBudsTouchProfile.LEGACY_TAP -> byteArrayOf(
                b(master), b(media), b(media), b(media), 1
            )
        }
    }

    /** Gaming message: 135 legacy, 133 Buds3 generation (REA). */
    fun gamingMessageId(model: GalaxyBudsModel): Int =
        when (model.touchProfile) {
            GalaxyBudsTouchProfile.PINCH,
            GalaxyBudsTouchProfile.PINCH_BUDS4 -> 133
            else -> 135
        }

    /** Gaming payload: legacy [2/0], Buds3 generation [1/0]. */
    fun gamingPayload(
        model: GalaxyBudsModel,
        enabled: Boolean
    ): ByteArray = when (model.touchProfile) {
        GalaxyBudsTouchProfile.PINCH,
        GalaxyBudsTouchProfile.PINCH_BUDS4 ->
            byteArrayOf(if (enabled) 1 else 0)
        else -> byteArrayOf(if (enabled) 2 else 0)
    }

    /**
     * Preset EQ (134) payload. UI preset index is 0-based in
     * Samsung order. Original Buds: [enabled, preset+5]
     * (Bass..Treble = 5..9, Dolby variants 0..4 unused).
     * Pre-Buds3: one byte, 0=off, 1..5=Bass..Treble.
     * Buds3 generation: 0=Balanced, 1..5=Bass..Treble,
     * 7=Custom (device-proven; custom handled separately).
     */
    fun eqPresetPayload(
        model: GalaxyBudsModel,
        presetIndex: Int?,
        enabled: Boolean
    ): ByteArray? {
        if (!model.hasFeature(GalaxyBudsFeature.EQUALIZER)) {
            return null
        }
        // Buds3 FE is pinch-generation preset EQ (Balanced
        // included) without the custom table.
        val customGen = model.touchProfile ==
            GalaxyBudsTouchProfile.PINCH ||
            model.touchProfile == GalaxyBudsTouchProfile.PINCH_BUDS4
        val maxPreset = if (customGen) 5 else 4
        if (enabled && (presetIndex == null ||
                presetIndex !in 0..maxPreset)
        ) {
            return null
        }
        return when {
            model == GalaxyBudsModel.BUDS -> byteArrayOf(
                if (enabled) 1 else 0,
                ((presetIndex ?: 0) + 5).toByte()
            )
            !enabled -> byteArrayOf(0)
            customGen -> byteArrayOf((presetIndex ?: 0).toByte())
            else -> byteArrayOf(((presetIndex ?: 0) + 1).toByte())
        }
    }

    /**
     * Full EQUALIZER (134) wire payload including the Custom
     * selection. UI index 6 is Custom only where the catalog
     * proves a custom table; its Buds3 wire byte is 7
     * (device-proven), never the UI index. Preset-only models
     * refuse index 6 instead of clamping it into a preset.
     */
    fun eqWirePayload(
        model: GalaxyBudsModel,
        presetIndex: Int?,
        enabled: Boolean
    ): ByteArray? = if (enabled && presetIndex == 6) {
        if (model.supportsCustomEq) byteArrayOf(7) else null
    } else {
        eqPresetPayload(model, presetIndex, enabled)
    }

    fun eqPresetCount(model: GalaxyBudsModel): Int =
        if (model.touchProfile == GalaxyBudsTouchProfile.PINCH ||
            model.touchProfile == GalaxyBudsTouchProfile.PINCH_BUDS4
        ) 6 else 5
}

/** Round 300: detected model plus proven colour, if any. */
internal data class GalaxyBudsIdentity(
    val model: GalaxyBudsModel,
    val colorName: String?,
    val deviceId: Int?
)

/**
 * Round 613 REA (jellymgr ShtCore): position is Euler
 * yaw/pitch/roll in degrees, fixed-point x128, pitch
 * sign-inverted on the wire. Fusion is buds GRV +
 * phone GAME_ROTATION_VECTOR + a head-to-buds constant,
 * all quaternions in w,x,y,z order here. The native
 * RelativeQuat library is not copied; this is standard
 * quaternion math whose axis/sign still needs the
 * owner's Buds3/Flip5 test to prove.
 */
internal data class GalaxyBudsSpatialEuler(
    val yawDeg: Double,
    val pitchDeg: Double,
    val rollDeg: Double
)

internal object GalaxyBudsSpatialPose {
    // jellymgr index 5 head-to-buds constants (w,x,y,z),
    // selected by the GRV role byte: role=(byte==0).
    val HEAD_TO_BUDS_ROLE_FALSE = doubleArrayOf(
        0.7421, 0.0005, -0.4442, -0.5019
    )
    val HEAD_TO_BUDS_ROLE_TRUE = doubleArrayOf(
        0.485, 0.381, -0.029, -0.786
    )

    fun normalize(q: DoubleArray): DoubleArray? {
        if (q.size < 4 || q.any { !it.isFinite() }) return null
        val n = kotlin.math.sqrt(
            q[0] * q[0] + q[1] * q[1] +
                q[2] * q[2] + q[3] * q[3]
        )
        if (!n.isFinite() || n < 0.5 || n > 1.5) return null
        return doubleArrayOf(q[0] / n, q[1] / n, q[2] / n, q[3] / n)
    }

    /** Hamilton product, w,x,y,z. */
    fun multiply(a: DoubleArray, b: DoubleArray): DoubleArray {
        val aw = a[0]; val ax = a[1]; val ay = a[2]; val az = a[3]
        val bw = b[0]; val bx = b[1]; val by = b[2]; val bz = b[3]
        return doubleArrayOf(
            aw * bw - ax * bx - ay * by - az * bz,
            aw * bx + ax * bw + ay * bz - az * by,
            aw * by - ax * bz + ay * bw + az * bx,
            aw * bz + ax * by - ay * bx + az * bw
        )
    }

    fun inverse(q: DoubleArray): DoubleArray =
        doubleArrayOf(q[0], -q[1], -q[2], -q[3])

    /**
     * Relative head pose. [budsXyzw] is the SPP GRV order,
     * [phoneXyzw] the Android GAME_ROTATION_VECTOR order;
     * both are converted to w,x,y,z. Without a phone
     * quaternion the buds pose is used relative to
     * [initialBudsXyzw] when present (buds-only fallback).
     */
    fun relativeEuler(
        budsXyzw: FloatArray,
        phoneXyzw: FloatArray?,
        role: Boolean,
        initialBudsXyzw: FloatArray? = null
    ): GalaxyBudsSpatialEuler? {
        if (budsXyzw.size < 4) return null
        val buds = normalize(
            doubleArrayOf(
                budsXyzw[3].toDouble(), budsXyzw[0].toDouble(),
                budsXyzw[1].toDouble(), budsXyzw[2].toDouble()
            )
        ) ?: return null
        val phone = phoneXyzw?.takeIf { it.size >= 4 }?.let {
            normalize(
                doubleArrayOf(
                    it[3].toDouble(), it[0].toDouble(),
                    it[1].toDouble(), it[2].toDouble()
                )
            )
        }
        val relative = if (phone != null) {
            val headToBuds = if (role) {
                HEAD_TO_BUDS_ROLE_TRUE
            } else {
                HEAD_TO_BUDS_ROLE_FALSE
            }
            multiply(
                multiply(inverse(phone), headToBuds), buds
            )
        } else if (initialBudsXyzw != null &&
            initialBudsXyzw.size >= 4
        ) {
            val initial = normalize(
                doubleArrayOf(
                    initialBudsXyzw[3].toDouble(),
                    initialBudsXyzw[0].toDouble(),
                    initialBudsXyzw[1].toDouble(),
                    initialBudsXyzw[2].toDouble()
                )
            ) ?: return null
            multiply(inverse(initial), buds)
        } else {
            buds
        }
        return eulerDegrees(normalize(relative) ?: return null)
    }

    /** Standard ZYX Euler extraction, degrees. */
    fun eulerDegrees(qWxyz: DoubleArray): GalaxyBudsSpatialEuler {
        val q = normalize(qWxyz)
            ?: return GalaxyBudsSpatialEuler(0.0, 0.0, 0.0)
        val w = q[0]; val x = q[1]; val y = q[2]; val z = q[3]
        val roll = kotlin.math.atan2(
            2.0 * (w * x + y * z),
            1.0 - 2.0 * (x * x + y * y)
        )
        val pitch = kotlin.math.asin(
            (2.0 * (w * y - z * x)).coerceIn(-1.0, 1.0)
        )
        val yaw = kotlin.math.atan2(
            2.0 * (w * z + x * y),
            1.0 - 2.0 * (y * y + z * z)
        )
        return GalaxyBudsSpatialEuler(
            Math.toDegrees(yaw),
            Math.toDegrees(pitch),
            Math.toDegrees(roll)
        )
    }

    /** Exact ShtCore wire format; pitch inverted, no ';'. */
    fun formatPosition(euler: GalaxyBudsSpatialEuler): String {
        fun fixed(deg: Double): Int =
            (deg * 128.0).toInt().coerceIn(-32768, 32767)
        return "g_effect_headtracking_fx;position=" +
            fixed(euler.yawDeg) + "," +
            fixed(-euler.pitchDeg) + "," +
            fixed(euler.rollDeg)
    }

    /**
     * Round 616 REA (jellymgr Ca.k + RelativeQuat.a):
     * the original gain is exactly 1:1 and smoothing is
     * EMA alpha=0.5 on sin/cos per angle, polled to the
     * wire every 10 ms. LiveBridge already matched both,
     * yet on the owner's Buds3 the 360 image moved less
     * than the Samsung app, so the hand-written fusion
     * loses some amplitude versus native RelativeQuat.
     * A modest 1.15 output gain compensates that loss
     * toward the original feel; alpha stays 0.5 so the
     * pose does not get jittery.
     */
    const val SENSITIVITY_GAIN = 1.15

    /**
     * ShtCore smoothing: EMA alpha=0.5 on sin/cos per
     * angle, yaw delta unwrapped/accumulated, yaw held
     * at zero until the recenter baseline is captured.
     */
    class Smoother {
        private var sinYaw = 0.0; private var cosYaw = 1.0
        private var sinPitch = 0.0; private var cosPitch = 1.0
        private var sinRoll = 0.0; private var cosRoll = 1.0
        private var seeded = false
        private var lastWrappedYaw: Double? = null
        private var accumulatedYaw = 0.0
        private var baselineYaw: Double? = null

        fun reset() {
            seeded = false
            lastWrappedYaw = null
            accumulatedYaw = 0.0
            baselineYaw = null
        }

        fun next(
            raw: GalaxyBudsSpatialEuler,
            recenterReady: Boolean
        ): GalaxyBudsSpatialEuler {
            fun ema(
                deg: Double, sin: Double, cos: Double
            ): Pair<Double, Double> {
                val rad = Math.toRadians(deg)
                return if (!seeded) {
                    kotlin.math.sin(rad) to kotlin.math.cos(rad)
                } else {
                    (sin + kotlin.math.sin(rad)) / 2.0 to
                        (cos + kotlin.math.cos(rad)) / 2.0
                }
            }
            val y = ema(raw.yawDeg, sinYaw, cosYaw)
            sinYaw = y.first; cosYaw = y.second
            val p = ema(raw.pitchDeg, sinPitch, cosPitch)
            sinPitch = p.first; cosPitch = p.second
            val r = ema(raw.rollDeg, sinRoll, cosRoll)
            sinRoll = r.first; cosRoll = r.second
            seeded = true
            val wrappedYaw = Math.toDegrees(
                kotlin.math.atan2(sinYaw, cosYaw)
            )
            val last = lastWrappedYaw
            if (last != null) {
                var delta = wrappedYaw - last
                while (delta > 180.0) delta -= 360.0
                while (delta < -180.0) delta += 360.0
                accumulatedYaw += delta
            } else {
                accumulatedYaw = wrappedYaw
            }
            lastWrappedYaw = wrappedYaw
            if (baselineYaw == null && recenterReady) {
                baselineYaw = accumulatedYaw
            }
            val base = baselineYaw
            return GalaxyBudsSpatialEuler(
                (if (base == null) 0.0
                else accumulatedYaw - base) * SENSITIVITY_GAIN,
                Math.toDegrees(
                    kotlin.math.atan2(sinPitch, cosPitch)
                ) * SENSITIVITY_GAIN,
                Math.toDegrees(
                    kotlin.math.atan2(sinRoll, cosRoll)
                ) * SENSITIVITY_GAIN
            )
        }
    }
}
