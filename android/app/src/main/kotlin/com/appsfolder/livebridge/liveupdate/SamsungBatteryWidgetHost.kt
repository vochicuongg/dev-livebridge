package com.kakao.taxi.liveupdate

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.RemoteViews
import java.util.Locale

/**
 * Round 510: hidden host for Samsung's own Battery widget.
 *
 * The widget already shows Galaxy Watch percent from Samsung's
 * private companion channel. LiveBridge asks the system to bind
 * that widget once (user consent dialog), hosts it invisibly
 * (never on the home screen), and reads the percent text from
 * the RemoteViews updates Samsung sends. No app is installed on
 * the watch. If the provider cannot bind, or the percent is
 * drawn as a bitmap instead of text, no number is invented and
 * the Round 483 setup card stays.
 */

/**
 * Round 584: a Watch sitting on its dock at 100% may lose
 * the widget bolt (charging is complete, not active), so
 * "no bolt" at exactly 100% is not proof of removal when
 * the watch was charging into full or the full-dock entry
 * signature is unchanged. Removal is recognised when the
 * Watch entry signature changes after the full state has
 * settled; a worn 100% with no charging evidence stays
 * discharging. Pure policy so the state machine is
 * unit-testable without the widget tree.
 */
internal object WatchFullDockPolicy {
    const val ADOPTION_WINDOW_MS = 3L * 60L * 1000L
    // Round 588: a changed entry signature is only a
    // removal candidate until the same new signature is
    // seen again after this delay. The signature is now
    // stable across host recreations (no view id / alpha),
    // so three seconds of identical captures is enough;
    // jitter that reverts cancels the candidate.
    const val REMOVAL_CONFIRM_MS = 3L * 1000L

    data class Decision(
        val charging: Boolean,
        val fullSignature: String?,
        val explicitAtMs: Long,
        val reason: String,
        val candidateSignature: String? = null,
        val candidateSinceMs: Long = 0L
    )

    fun resolve(
        level: Int,
        previousLevel: Int,
        previousCharging: Boolean,
        evidenceFresh: Boolean,
        directCharging: Boolean?,
        chargingKeyword: Boolean,
        fullKeyword: Boolean,
        signature: String?,
        storedFullSignature: String?,
        explicitAtMs: Long,
        nowMs: Long,
        candidateSignature: String? = null,
        candidateSinceMs: Long = 0L
    ): Decision {
        if (level < 100) {
            return Decision(false, null, 0L, "below-full")
        }
        val explicit = directCharging == true ||
            chargingKeyword || fullKeyword
        if (explicit) {
            // Adoption clock starts when full is first
            // seen, not at the last explicit capture:
            // a bolt disappearing hours later is removal,
            // not bolt-off-at-full.
            val clock = if (explicitAtMs > 0L &&
                previousLevel >= 100 && previousCharging
            ) explicitAtMs else nowMs
            return Decision(
                true, signature ?: storedFullSignature,
                clock, "explicit-full"
            )
        }
        val enteredFullCharging = previousLevel in 0..99 &&
            previousCharging
        if (enteredFullCharging) {
            return Decision(
                true, signature ?: storedFullSignature,
                nowMs, "entered-full-charging"
            )
        }
        // Round 588: no recovery re-adoption. Round 587
        // re-adopted a just-removed Watch on the next
        // capture because charging evidence was still
        // recent, then held the worn signature as the
        // dock signature forever. A cleared full state
        // only re-enters on explicit evidence or by
        // charging into full again. A legacy rich587
        // signature is likewise not adopted without
        // explicit evidence: it may be the worn form
        // Round 587 recovery stored, so it goes through
        // the removal candidate below and clears.
        if (storedFullSignature != null &&
            signature == storedFullSignature
        ) {
            return Decision(
                true, storedFullSignature, explicitAtMs,
                "full-signature-held"
            )
        }
        val withinAdoption = explicitAtMs > 0L &&
            nowMs - explicitAtMs <= ADOPTION_WINDOW_MS
        if (previousCharging && withinAdoption &&
            storedFullSignature?.startsWith("rich588|") == true
        ) {
            // Bolt-off-at-full transition: adopt the new
            // entry signature as the dock signature. A
            // later signature change is removal.
            return Decision(
                true, signature ?: storedFullSignature,
                explicitAtMs, "bolt-off-adopted"
            )
        }
        if (previousCharging && evidenceFresh &&
            storedFullSignature == null
        ) {
            return Decision(
                true, signature, nowMs,
                "full-evidence-adopted"
            )
        }
        if (previousCharging &&
            storedFullSignature != null &&
            signature != null &&
            signature != storedFullSignature
        ) {
            // Changed signature after settling: confirm
            // before clearing. Jitter that reverts to the
            // stored form cancels via full-signature-held
            // above; a stable new form is removal.
            if (candidateSignature != signature ||
                candidateSinceMs <= 0L
            ) {
                return Decision(
                    true, storedFullSignature, explicitAtMs,
                    "removal-candidate",
                    candidateSignature = signature,
                    candidateSinceMs = nowMs
                )
            }
            if (nowMs - candidateSinceMs <
                REMOVAL_CONFIRM_MS
            ) {
                return Decision(
                    true, storedFullSignature, explicitAtMs,
                    "removal-confirming",
                    candidateSignature = signature,
                    candidateSinceMs = candidateSinceMs
                )
            }
        }
        return Decision(false, null, 0L, "full-not-charging")
    }
}

internal object SamsungBatteryWidgetHost {
    private const val TAG = "LiveUpdateListener"
    private const val HOST_ID = 510510
    private const val PREFS = "samsung_battery_widget"
    private const val KEY_WIDGET_ID = "widget_id"
    private const val KEY_PROVIDER = "provider"
    private const val KEY_LEVEL = "watch_level"
    private const val KEY_LEVEL_AT_MS = "watch_level_at_ms"
    private const val KEY_SAMPLE_LEVEL = "sample_level"
    private const val KEY_SAMPLE_AT_MS = "sample_at_ms"
    private const val KEY_ETA_MINUTES = "eta_minutes"
    // Round 523: discharge rate only. The old eta_minutes
    // could hold time-to-full while charging (the wrong
    // "≈ 8p" at 99%), so it is never read again.
    // Round 526: v2 resets the Round 524 rate, which was
    // blended toward the too-optimistic 35h spec prior and
    // showed 97% ~= 33h57p while Galaxy Wearable showed
    // 97% = 16h32p remaining on the same watch.
    // Round 538: v4 abandons the v3 rate. v3 blended each
    // single 1-point drop at 75% weight, but integer percent
    // is quantized: one displayed step can be anywhere from
    // a fraction of a point to almost two true points, so a
    // single step swung ETA far from Wearable. v4 is computed
    // from accumulated evidence (points and hours below).
    private const val KEY_DRAIN_RATE_PER_HOUR =
        "drain_rate_per_hour_v4"
    // Round 539: v2 sums replace the Round 538 v1 sums.
    // Owner device showed ~10p ETA error after Round 538:
    // v1 learned from the first single 1-point drop and
    // applied the learned rate through zero
    // (ETA = level / rate). Wearable's own points
    // (98%=16h41p, 95%=16h09p, 93%=15h47p) prove its ETA
    // is affine, not through zero: slope ~10.8 min/point
    // with a ~5.3-point reserve, so a correctly measured
    // slower drain rate pushed the through-zero ETA
    // further from Wearable, not closer.
    private const val KEY_DRAIN_POINTS_SUM =
        "drain_points_sum_v3"
    private const val KEY_DRAIN_MINUTES_SUM =
        "drain_minutes_sum_v3"
    private const val KEY_DRAIN_SUM_AT_MS =
        "drain_sum_at_ms_v3"
    private const val KEY_DRAIN_SLOPE =
        "drain_minutes_per_percent_v2"
    private const val KEY_SAMPLE_ANCHORED =
        "sample_anchored_v1"
    private const val KEY_WATCH_PROFILE = "watch_profile_v1"
    private const val KEY_BAND_PROFILE = "band_profile_v1"
    private const val KEY_CHARGING = "watch_charging"
    private const val KEY_CHARGING_AT_MS = "watch_charging_at_ms"
    private const val KEY_CHARGING_KEYWORD_SEEN = "watch_charging_keyword_seen"
    // Round 645: per-label widget entries (label, percent,
    // bolt) so a Tai nghe khác pair the widget lists can
    // show its real charging bolt. Watch/Fit keep their
    // dedicated keys above; this map is read only for
    // other headphones, matched by device name + percent.
    private const val KEY_ENTRY_STATES = "entry_states_v1"
    private const val KEY_ENTRY_STATES_AT_MS =
        "entry_states_at_ms_v1"
    const val REQUEST_BIND = 51051

    // A widget percent older than this is not shown as current.
    private const val FRESH_MS = 60L * 60L * 1000L
    // Round 522: device log 99% charging=false yet bolt stayed,
    // because rising evidence lived 7 minutes. Two minutes is
    // the honest bound: widget gives no unplug signal, so the
    // bolt clears within ~2 minutes of unplugging (refresh
    // cycle reposts), instead of waiting for a percent drop.
    private const val CHARGING_EVIDENCE_MS = 2L * 60L * 1000L
    // Round 537: owner confirmed charging now updates
    // fast and asked for the fastest possible. The bolt
    // only appears when the provider pushes, and the
    // recreate/options nudge is what makes it push, so
    // nudge cadence is the latency floor: 2s -> 1s.
    // Battery balance comes from deduping identical
    // captures below (no parse/scan/log/prefs churn on
    // unchanged reads), not from slower nudges.
    private const val REFRESH_MS = 1_000L
    // Round 524: ETA must appear together with the percent.
    // Round 526: the 35h spec prior contradicted Galaxy
    // Wearable on device (97% ~= 33h57p here vs 16h32p in
    // Wearable, implying roughly 17h full-charge life with
    // this watch's settings/usage). Seed from that proven
    // Wearable estimate instead; measured drain then
    // replaces it quickly (see captureKind weighting).
    // Round 527: REA watchmanager 2.2.72.26092361 proves
    // no legal exact ETA source: DashboardContentProvider
    // dashboard_table has only battery_info INTEGER (no
    // remaining-time column), query() is signature-gated
    // (ACCESS_UNIFIED_HOST_MANAGER), and the remaining
    // time shown in Galaxy Wearable is computed inside
    // the separate watch plugin, not exposed to outside
    // apps. Calibrate to the owner's proven Wearable
    // points instead: 98% = 16h41p remaining implies
    // ~17.03h full life; 97% = 16h32p implies ~17.05h.
    // 17.03h + rounding matches 98% exactly and lands
    // within 1 minute at 97%; measured drain then takes
    // over. Exact-to-the-minute forever is not claimable
    // without Samsung's own number.
    // Round 528: REA docs/rea-wearable-eta.md. Samsung's
    // ETA moves with model/capacity, AOD (40h off vs 30h
    // on for Watch FE), usage (GPS/LTE/sensors), and
    // battery aging, which shows up as faster percent
    // drop rather than a health term outside apps can
    // read. Measured drain captures all of those factors
    // for this specific watch, so it must keep replacing
    // the prior instead of the prior staying fixed.
    // Round 539: affine discharge ETA fitted to the
    // owner's proven Wearable points: 98%=16h41p,
    // 97%=16h32p, 95%=16h09p, 93%=15h47p. Slope
    // (1001-947)/(98-93) = 10.8 min/point and reserve
    // 98 - 1001/10.8 = 5.3 points reproduce 98/95/93
    // exactly and 97% within 2 minutes. The slope is
    // learned from multi-point drops below (carrying
    // AOD/usage/aging); the reserve stays fixed so a
    // slope change scales ETA the way Wearable's does.
    private const val PRIOR_DRAIN_MINUTES_PER_PERCENT = 10.93
    private const val DRAIN_RESERVE_PERCENT = 6.36

    // Round 540: ETA is per Watch model, not locked to
    // Watch FE. Every Galaxy Watch model carries its
    // capacity (mAh), Samsung rated life (hours, AOD
    // off where published) and charge power; the prior
    // slope scales from the FE calibration by rated
    // life, and the charge taper scales by capacity and
    // charge power. Learned slope/scale are stored per
    // profile, so switching watches never contaminates
    // another model's ETA, and real drain/charge on
    // that watch replaces its prior as before. A
    // renamed watch whose name carries no model falls
    // back to the standard 40h profile and learns.
    private data class WatchProfile(
        val id: String,
        val capacityMah: Int,
        val ratedHours: Double,
        val chargeWatts: Double
    ) {
        val priorSlope: Double
            get() = PRIOR_DRAIN_MINUTES_PER_PERCENT *
                ratedHours / 40.0
        val priorChargeScale: Double
            get() = (Math.sqrt(capacityMah / 247.0) *
                Math.sqrt(5.0 / chargeWatts))
                .coerceIn(0.5, 1.6)
    }

    private val WATCH_PROFILES = listOf(
        WatchProfile("ultra2", 800, 80.0, 10.0),
        WatchProfile("ultra", 590, 80.0, 10.0),
        WatchProfile("watch9_44", 445, 40.0, 10.0),
        WatchProfile("watch9_40", 390, 40.0, 10.0),
        WatchProfile("watch8_classic", 445, 40.0, 10.0),
        WatchProfile("watch8_44", 435, 40.0, 10.0),
        WatchProfile("watch8_40", 325, 40.0, 10.0),
        WatchProfile("watch7_44", 425, 40.0, 15.0),
        WatchProfile("watch7_40", 300, 40.0, 15.0),
        WatchProfile("watch_fe", 247, 40.0, 5.0),
        WatchProfile("watch6_classic_47", 425, 40.0, 10.0),
        WatchProfile("watch6_classic_43", 300, 40.0, 10.0),
        WatchProfile("watch6_44", 425, 40.0, 10.0),
        WatchProfile("watch6_40", 300, 40.0, 10.0),
        WatchProfile("watch5_pro", 590, 80.0, 10.0),
        WatchProfile("watch5_44", 410, 40.0, 10.0),
        WatchProfile("watch5_40", 284, 40.0, 10.0),
        WatchProfile("watch4_classic_46", 361, 40.0, 5.0),
        WatchProfile("watch4_classic_42", 247, 40.0, 5.0),
        WatchProfile("watch4_44", 361, 40.0, 5.0),
        WatchProfile("watch4_40", 247, 40.0, 5.0),
        WatchProfile("watch3_45", 340, 43.0, 5.0),
        WatchProfile("watch3_41", 247, 43.0, 5.0),
        WatchProfile("active2_44", 340, 43.0, 5.0),
        WatchProfile("active2_40", 247, 43.0, 5.0),
        WatchProfile("active", 230, 45.0, 5.0),
        WatchProfile("watch_46", 472, 80.0, 5.0),
        WatchProfile("watch_42", 270, 45.0, 5.0),
        WatchProfile("generic", 300, 40.0, 5.0)
    )

    private fun watchProfile(id: String?): WatchProfile =
        WATCH_PROFILES.firstOrNull { it.id == id }
            ?: WATCH_PROFILES.last()

    private fun detectWatchProfile(
        context: Context,
        texts: List<String>
    ): WatchProfile {
        val names = mutableListOf<String>()
        runCatching {
            ConnectedDeviceScanner.scan(context)
                .filter {
                    it.kind == ConnectedDeviceKind.WATCH
                }
                .forEach { names.add(it.name.orEmpty()) }
        }
        // Percent entries (phone 44%, Buds 47%) must not
        // fake a 44/47mm size or a model digit.
        names.addAll(texts.filter { '%' !in it })
        val joined = names.joinToString(" ")
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]"), "")
        fun has(vararg parts: String) =
            parts.any { it in joined }
        val large = has("44", "45", "46", "47")
        val id = when {
            has("ultra2") -> "ultra2"
            has("ultra") -> "ultra"
            has("watch9") ->
                if (large) "watch9_44" else "watch9_40"
            has("watch8classic") -> "watch8_classic"
            has("watch8") ->
                if (large) "watch8_44" else "watch8_40"
            has("watch7") ->
                if (large) "watch7_44" else "watch7_40"
            has("watchfe") -> "watch_fe"
            has("watch6classic") ->
                if (large) "watch6_classic_47"
                else "watch6_classic_43"
            has("watch6") ->
                if (large) "watch6_44" else "watch6_40"
            has("watch5pro") -> "watch5_pro"
            has("watch5") ->
                if (large) "watch5_44" else "watch5_40"
            has("watch4classic") ->
                if (large) "watch4_classic_46"
                else "watch4_classic_42"
            has("watch4") ->
                if (large) "watch4_44" else "watch4_40"
            has("watch3") ->
                if (large) "watch3_45" else "watch3_41"
            has("active2") ->
                if (large) "active2_44" else "active2_40"
            has("watchactive", "active") -> "active"
            has("galaxywatch") ->
                if (large) "watch_46" else "watch_42"
            else -> "generic"
        }
        return watchProfile(id)
    }
    // Round 635: Fit ETA prior is per released line, not
    // Fit3 for every band. Connected model wins, then the
    // widget label, then the last stored Fit profile.
    private fun detectFitProfile(
        context: Context,
        texts: List<String>
    ): GalaxyFitModel {
        runCatching {
            ConnectedDeviceScanner.scan(context)
                .firstOrNull { it.fitModel != null }
                ?.fitModel
        }.getOrNull()?.let { return it }
        texts.firstNotNullOfOrNull {
            GalaxyFitCatalog.detect(it)
        }?.let { return it }
        return storedFitProfile(context)
    }

    private fun storedFitProfile(
        context: Context
    ): GalaxyFitModel = GalaxyFitModel.entries.firstOrNull {
        it.name == prefs(context).getString(KEY_BAND_PROFILE, null)
    } ?: GalaxyFitModel.FIT

    // Round 527: time-to-full prior while charging, in
    // percent per hour, replaced by measured charge rate.
    // Round 535: a flat rate contradicts Galaxy Wearable
    // near full (owner device: 95% = 9p to full, while
    // 50%/hour gave about 5-6p). Charging tapers near
    // full, so Watch time-to-full is a piecewise model
    // in minutes per percent: slower above 90%, faster
    // below. 95% = 5 x 1.8 = 9p exactly; a full charge
    // models to about 95 minutes. A learned scale factor
    // (actual vs model time) then adjusts for charger,
    // temperature and battery aging without letting one
    // fast percent step erase the taper.
    private const val PRIOR_FIT_CHARGE_RATE_PER_HOUR = 20f

    // Round 538: accumulated ETA evidence decays so a
    // settings/usage change (AOD on/off, new charger,
    // battery aging) is eventually learned instead of
    // being outvoted forever by old samples. Drain
    // evidence halves every 3 days; charge evidence
    // halves every 14 days because charge sessions are
    // shorter and less frequent.
    private fun evidenceDecay(
        nowMs: Long,
        updatedAtMs: Long,
        halfLifeMs: Long
    ): Double {
        if (updatedAtMs <= 0L || nowMs <= updatedAtMs) {
            return 1.0
        }
        val elapsed = (nowMs - updatedAtMs).toDouble()
        return Math.pow(0.5, elapsed / halfLifeMs)
    }

    private fun modelChargeMinutes(level: Int): Double {
        var minutes = 0.0
        for (percent in level until 100) {
            minutes += taperMinutesAt(percent)
        }
        return minutes
    }

    // Round 544: time-to-full from a fractional level:
    // the partial current point plus every whole point
    // above it, so charging ETA ticks smoothly and
    // plugging in mid-point does not jump.
    private fun modelChargeMinutesFrac(
        fracLevel: Double
    ): Double {
        val whole = fracLevel.toInt().coerceIn(0, 99)
        val partial = (whole + 1 - fracLevel)
            .coerceIn(0.0, 1.0)
        return partial * taperMinutesAt(whole) +
            modelChargeMinutes(whole + 1)
    }
    // Round 525: Samsung Battery widget "Devices to show"
    // includes Galaxy Fit as its own entry, so Fit can use
    // the same hidden-host route as Watch. Fit3 is rated up
    // to 13 days; that seeds its time-to-empty estimate.
    private const val PRIOR_FIT_DRAIN_RATE_PER_HOUR =
        100f / (13f * 24f)

    private fun levelKey(kind: ConnectedDeviceKind) =
        if (kind == ConnectedDeviceKind.BAND) "band_level"
        else KEY_LEVEL
    private fun levelAtKey(kind: ConnectedDeviceKind) =
        if (kind == ConnectedDeviceKind.BAND) "band_level_at_ms"
        else KEY_LEVEL_AT_MS
    // Round 529: level_at is the moment the percent last
    // changed (ETA countdown anchor); seen_at is the last
    // capture, used only for freshness. Before this both
    // were one timestamp rewritten every 2s capture, so
    // ETA stood still between percent steps.
    private fun levelSeenAtKey(kind: ConnectedDeviceKind) =
        if (kind == ConnectedDeviceKind.BAND) {
            "band_level_seen_at_ms"
        } else "watch_level_seen_at_ms"
    private fun sampleLevelKey(kind: ConnectedDeviceKind) =
        if (kind == ConnectedDeviceKind.BAND) "band_sample_level"
        else KEY_SAMPLE_LEVEL
    private fun sampleAtKey(kind: ConnectedDeviceKind) =
        if (kind == ConnectedDeviceKind.BAND) "band_sample_at_ms"
        else KEY_SAMPLE_AT_MS
    private fun drainRateKey(kind: ConnectedDeviceKind) =
        if (kind == ConnectedDeviceKind.BAND) {
            "band_drain_rate_per_hour"
        } else KEY_DRAIN_RATE_PER_HOUR
    private fun chargingKey(kind: ConnectedDeviceKind) =
        if (kind == ConnectedDeviceKind.BAND) "band_charging"
        else KEY_CHARGING
    private fun chargingAtKey(kind: ConnectedDeviceKind) =
        if (kind == ConnectedDeviceKind.BAND) {
            "band_charging_at_ms"
        } else KEY_CHARGING_AT_MS
    private fun chargingKeywordKey(kind: ConnectedDeviceKind) =
        if (kind == ConnectedDeviceKind.BAND) {
            "band_charging_keyword_seen"
        } else KEY_CHARGING_KEYWORD_SEEN
    private fun fullDockSignatureKey(kind: ConnectedDeviceKind) =
        if (kind == ConnectedDeviceKind.BAND) {
            "band_full_dock_signature"
        } else "watch_full_dock_signature"
    private fun fullDockExplicitAtKey(kind: ConnectedDeviceKind) =
        if (kind == ConnectedDeviceKind.BAND) {
            "band_full_dock_explicit_at_ms"
        } else "watch_full_dock_explicit_at_ms"
    private fun fullDockCandidateKey(kind: ConnectedDeviceKind) =
        if (kind == ConnectedDeviceKind.BAND) {
            "band_full_dock_candidate_signature"
        } else "watch_full_dock_candidate_signature"
    private fun fullDockCandidateAtKey(kind: ConnectedDeviceKind) =
        if (kind == ConnectedDeviceKind.BAND) {
            "band_full_dock_candidate_at_ms"
        } else "watch_full_dock_candidate_at_ms"

    // Round 544: fractional level inside the displayed
    // percent point. Owner device: Round 543 discharge
    // error 3p and charge error 1p, but unplugging made
    // discharge ETA jump to ~6p error, because the tick
    // anchor reset at unplug and the fraction of the
    // current point already charged was thrown away.
    // The fraction is continuous across plug/unplug and
    // across percent steps, so ETA only ever ticks down
    // smoothly in either state and never jumps.
    private fun fracLevelKey(kind: ConnectedDeviceKind) =
        if (kind == ConnectedDeviceKind.BAND) {
            "band_frac_level_v1"
        } else "watch_frac_level_v1"
    private fun fracAtKey(kind: ConnectedDeviceKind) =
        if (kind == ConnectedDeviceKind.BAND) {
            "band_frac_at_ms_v1"
        } else "watch_frac_at_ms_v1"
    private fun fracChargingKey(kind: ConnectedDeviceKind) =
        if (kind == ConnectedDeviceKind.BAND) {
            "band_frac_charging_v1"
        } else "watch_frac_charging_v1"
    // Round 545: fraction at the moment charging began.
    // Owner device: discharge ETA 14h47p, charge briefly,
    // unplug and it read 14h52p. Round 544 credited the
    // fractional charge (about 30s of charging is worth
    // ~5 minutes of runtime at the drain slope), but
    // Wearable's estimate follows the displayed integer
    // percent and does not credit a partial point, so
    // the discharge ETA jumped +5p on unplug. Restoring
    // the pre-charge fraction on unplug (same percent)
    // returns discharge ETA to exactly its pre-plug
    // value; a real percent step during charging still
    // resyncs to the new integer and keeps the gain.
    private fun fracBeforeChargeKey(
        kind: ConnectedDeviceKind
    ) = if (kind == ConnectedDeviceKind.BAND) {
        "band_frac_before_charge_v1"
    } else "watch_frac_before_charge_v1"
    // Round 546: the mirror direction. Round 545 alone
    // made charge -> unplug -> charge jump back up:
    // unplug restored the pre-charge fraction, so the
    // next plug-in recomputed time-to-full from that
    // lower fraction and lost the minutes already
    // charged. Remember the charge fraction at unplug
    // (with its percent and time) and resume from it
    // on the next plug-in at the same percent, drained
    // by however long the device was unplugged. A
    // quick toggle therefore resumes charge ETA
    // exactly where it left off, and both directions
    // stay fixed with no jump.
    private fun fracChargeResumeKey(
        kind: ConnectedDeviceKind
    ) = if (kind == ConnectedDeviceKind.BAND) {
        "band_frac_charge_resume_v1"
    } else "watch_frac_charge_resume_v1"
    private fun fracChargeResumeAtKey(
        kind: ConnectedDeviceKind
    ) = if (kind == ConnectedDeviceKind.BAND) {
        "band_frac_charge_resume_at_ms_v1"
    } else "watch_frac_charge_resume_at_ms_v1"
    private fun fracChargeResumeLevelKey(
        kind: ConnectedDeviceKind
    ) = if (kind == ConnectedDeviceKind.BAND) {
        "band_frac_charge_resume_level_v1"
    } else "watch_frac_charge_resume_level_v1"

    private fun taperMinutesAt(percent: Int): Double =
        when {
            percent >= 98 -> 2.1
            percent >= 95 -> 1.6
            percent >= 90 -> 1.05
            percent >= 80 -> 0.95
            percent >= 50 -> 0.8
            else -> 0.85
        }

    // Minutes of charging per percent point at the
    // current fractional level, per model/Fit.
    private fun chargeMinutesPerPoint(
        context: Context,
        kind: ConnectedDeviceKind,
        fracLevel: Double
    ): Double {
        if (kind == ConnectedDeviceKind.BAND) {
            val profile = storedFitProfile(context)
            val learnedScale = prefs(context).getFloat(
                chargeScaleKey(kind) + "_" + profile.name, 0f
            )
            val scale = if (learnedScale in 0.5f..2f) {
                learnedScale.toDouble()
            } else 1.0
            return 60.0 / PRIOR_FIT_CHARGE_RATE_PER_HOUR * scale
        }
        val profile = watchProfile(
            prefs(context).getString(KEY_WATCH_PROFILE, null)
        )
        val learnedScale = prefs(context).getFloat(
            chargeScaleKey(kind) + "_" + profile.id, 0f
        )
        val scale = if (learnedScale in 0.5f..2f) {
            learnedScale.toDouble()
        } else profile.priorChargeScale
        return taperMinutesAt(
            fracLevel.toInt().coerceIn(0, 99)
        ) * scale
    }

    // Minutes of discharge per percent point, per
    // model/Fit.
    private fun drainMinutesPerPoint(
        context: Context,
        kind: ConnectedDeviceKind
    ): Double {
        if (kind == ConnectedDeviceKind.BAND) {
            val profile = storedFitProfile(context)
            val measured = prefs(context).getFloat(
                drainRateKey(kind) + "_" + profile.name, 0f
            )
            val ratePerHour = if (measured in 0.02f..2.0f) {
                measured.toDouble()
            } else profile.priorDrainRatePerHour
            return 60.0 / ratePerHour
        }
        val profile = watchProfile(
            prefs(context).getString(KEY_WATCH_PROFILE, null)
        )
        val learnedSlope = prefs(context).getFloat(
            KEY_DRAIN_SLOPE + "_" + profile.id, 0f
        ).toDouble()
        return if (learnedSlope in 4.0..30.0) {
            learnedSlope
        } else profile.priorSlope
    }

    // Advance a fractional level to nowMs in the given
    // state, capped inside the displayed point so a
    // stalled percent holds ETA fixed instead of
    // drifting past the next step's value.
    private fun advanceFracLevel(
        context: Context,
        kind: ConnectedDeviceKind,
        level: Int,
        fracLevel: Double,
        fracAtMs: Long,
        charging: Boolean,
        nowMs: Long
    ): Double {
        if (fracAtMs <= 0L || nowMs <= fracAtMs) {
            return fracLevel
        }
        val elapsedMinutes = (nowMs - fracAtMs) / 60_000.0
        return if (charging) {
            val perPoint = chargeMinutesPerPoint(
                context, kind, fracLevel
            )
            (fracLevel + elapsedMinutes / perPoint)
                .coerceAtMost(level + 0.99)
                .coerceAtLeast(fracLevel)
        } else {
            val perPoint = drainMinutesPerPoint(context, kind)
            (fracLevel - elapsedMinutes / perPoint)
                .coerceAtLeast(level - 0.99)
                .coerceAtMost(fracLevel)
        }
    }

    private fun currentFracLevel(
        context: Context,
        kind: ConnectedDeviceKind,
        level: Int,
        charging: Boolean
    ): Double {
        val store = prefs(context)
        val stored = store.getFloat(fracLevelKey(kind), -1f)
        if (stored !in 0f..100f) return level.toDouble()
        val advanced = advanceFracLevel(
            context, kind, level, stored.toDouble(),
            store.getLong(fracAtKey(kind), 0L),
            store.getBoolean(fracChargingKey(kind), charging),
            System.currentTimeMillis()
        )
        return advanced.coerceIn(
            level - 0.99, level + 0.99
        )
    }

    // Round 535: v2 stores a scale against the taper
    // model, not a flat percent-per-hour rate. The old
    // flat rate is intentionally abandoned: it produced
    // 5p at 95% against Wearable's proven 9p.
    // Round 538: v3 abandons the v2 scale for the same
    // quantization reason as drain v4: v2 moved halfway
    // toward every single 1-point charge step. v3 is the
    // ratio of accumulated actual vs model minutes.
    private fun chargeScaleKey(kind: ConnectedDeviceKind) =
        if (kind == ConnectedDeviceKind.BAND) {
            "band_charge_scale_v2"
        } else "watch_charge_scale_v5"
    private const val KEY_CHARGE_ACTUAL_SUM =
        "watch_charge_actual_minutes_sum_v3"
    private const val KEY_CHARGE_EXPECTED_SUM =
        "watch_charge_expected_minutes_sum_v3"
    private const val KEY_CHARGE_SUM_AT_MS =
        "watch_charge_sum_at_ms_v3"
    private const val KEY_CHARGE_SAMPLE_ANCHORED =
        "watch_charge_sample_anchored_v1"
    private fun chargeSampleLevelKey(kind: ConnectedDeviceKind) =
        if (kind == ConnectedDeviceKind.BAND) {
            "band_charge_sample_level"
        } else "watch_charge_sample_level"
    private fun chargeSampleAtKey(kind: ConnectedDeviceKind) =
        if (kind == ConnectedDeviceKind.BAND) {
            "band_charge_sample_at_ms"
        } else "watch_charge_sample_at_ms"
    private fun sampleAnchoredKey(kind: ConnectedDeviceKind) =
        if (kind == ConnectedDeviceKind.BAND) {
            "band_sample_anchored_v1"
        } else KEY_SAMPLE_ANCHORED
    private fun chargeSampleAnchoredKey(
        kind: ConnectedDeviceKind
    ) = if (kind == ConnectedDeviceKind.BAND) {
        "band_charge_sample_anchored_v1"
    } else KEY_CHARGE_SAMPLE_ANCHORED
    private fun chargingSignatureKey(kind: ConnectedDeviceKind) =
        if (kind == ConnectedDeviceKind.BAND) {
            "band_charging_signature"
        } else "watch_charging_signature"
    private fun dischargingSignatureKey(kind: ConnectedDeviceKind) =
        if (kind == ConnectedDeviceKind.BAND) {
            "band_discharging_signature"
        } else "watch_discharging_signature"

    @Volatile
    var onBatteryChanged: (() -> Unit)? = null

    // Round 543: last ETA minute notified per kind, so
    // the between-percent countdown tick (see
    // etaMinutes) reposts the capsule when the displayed
    // minute changes, not only on percent/charging
    // changes. The 60s capture heartbeat bounds this to
    // about one repost per minute.
    private val lastEtaNotified =
        mutableMapOf<ConnectedDeviceKind, Int?>()

    @Volatile
    private var host: HiddenHost? = null

    @Volatile
    private var hostView: AppWidgetHostView? = null

    @Volatile
    private var hostViewWidgetId: Int =
        AppWidgetManager.INVALID_APPWIDGET_ID

    // Round 518: Samsung only pushes RemoteViews on its own
    // schedule; a hidden host can sit on a stale percent
    // (90% shown, watch already 92%). Round 526: Cường
    // asked charging state to update within about 2s of
    // plugging/unplugging, not only when the percent moves
    // 1 point, so the legal refresh loop runs every 2s.
    private val refreshHandler = Handler(Looper.getMainLooper())
    @Volatile
    private var refreshScheduled = false
    @Volatile
    private var refreshWide = false

    // Round 527: device logs never contained a charging
    // keyword (keyword=false in every capture), so the
    // bolt only appeared when the percent rose. The
    // provider does send setVisibility actions (Round 516
    // action dump); a charging bolt icon toggling
    // visibility changes that signature. Learn the
    // signature while charging is proven by a rising
    // level and while discharge is proven by a falling
    // level, then recognise charging within one refresh
    // (~2s) from the signature alone. Nothing is guessed
    // before both signatures are learned and differ.
    @Volatile
    private var lastVisibilitySignature: String? = null
    private var lastViewTextsLog: String? = null
    private var lastVisibilityLog: String? = null

    // Round 530: Cường clarified real-time means charging/
    // unplug state and percent, as fast as legally possible
    // with battery/performance balance. The RemoteViews
    // action signature only arrives when Samsung pushes;
    // the rendered host tree is readable every refresh, and
    // a charging bolt icon toggling visibility changes its
    // view-state signature. Learn that signature too, so
    // plug/unplug is recognised within one 2s cycle instead
    // of waiting for the percent to move or evidence expiry.
    @Volatile
    private var lastViewSignature: String? = null

    // Round 537: identical consecutive captures (same
    // texts and same bolt nodes) skip parse/scan/log/
    // prefs entirely; only a 60s heartbeat capture runs
    // so the stored level stays fresh. This pays for
    // the 1s nudge cadence above.
    @Volatile
    private var lastCaptureKey: String? = null
    @Volatile
    private var lastCaptureAtMs = 0L
    private val lastEntryCharging =
        mutableMapOf<ConnectedDeviceKind, Boolean?>()
    private val lastFullDockLog =
        mutableMapOf<ConnectedDeviceKind, String>()

    private fun combinedSignature(): String? {
        val parts = listOfNotNull(
            lastVisibilitySignature, lastViewSignature
        )
        return if (parts.isEmpty()) null
        else parts.joinToString("|")
    }

    private class HiddenHost(context: Context) :
        AppWidgetHost(context, HOST_ID) {
        override fun onCreateView(
            context: Context,
            appWidgetId: Int,
            appWidget: AppWidgetProviderInfo?
        ): AppWidgetHostView {
            return object : AppWidgetHostView(context) {
                override fun updateAppWidget(remoteViews: RemoteViews?) {
                    super.updateAppWidget(remoteViews)
                    remoteViews?.let { capture(context, it) }
                }
            }
        }
    }

    private fun prefs(context: Context) =
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * One UI Battery widget provider, if this phone has one.
     *
     * REA evidence (Round 513): fridaymgr's WidgetBatteryProvider
     * is the Galaxy Buds (2019) battery widget — its RemoteViews
     * on device read [Galaxy Buds, L, R, Tai nghe, Đã tắt] with
     * no Watch entry. watchmanager (Galaxy Wearable) declares no
     * appwidget provider class at all, and budsunitemgr only
     * declares Buds controller/cover widgets. The One UI Battery
     * widget that lists phone/Watch/Buds therefore does not live
     * in any accessory manager; accessory packages are excluded
     * outright so a Buds percent can never bind as the Watch
     * source. Every installed provider is logged with its score
     * so the real provider on the phone is provable from logcat
     * instead of guessed.
     */
    fun findProvider(context: Context): AppWidgetProviderInfo? {
        val manager = AppWidgetManager.getInstance(context)
        val all = runCatching { manager.installedProviders }
            .getOrDefault(emptyList())
        fun textOf(info: AppWidgetProviderInfo): String {
            val label = runCatching {
                info.loadLabel(context.packageManager)
            }.getOrNull().orEmpty()
            val description = runCatching {
                info.loadDescription(context)
            }.getOrNull()?.toString().orEmpty()
            return (info.provider.flattenToString() + " " + label +
                " " + description).lowercase(Locale.ROOT)
        }
        fun score(info: AppWidgetProviderInfo): Int {
            val pkg = info.provider.packageName.lowercase(Locale.ROOT)
            val cls = info.provider.className.lowercase(Locale.ROOT)
            val text = textOf(info)
            // Accessory managers only ever show their own device.
            if ("accessory" in pkg || "friday" in pkg ||
                "hearable" in pkg || "buds" in cls ||
                "watchmanager" in pkg
            ) {
                return -1
            }
            var value = 0
            if ("samsung" in pkg) value += 10
            if ("battery" in cls) value += 40
            if ("battery" in text || "pin" in text) value += 30
            if ("watch" in text || "đồng hồ" in text) value += 30
            // Known One UI homes for the multi-device Battery
            // widget: Device Care and Settings/smart widgets.
            if ("lool" in pkg || "settings" in pkg ||
                "smartwidget" in pkg || "batterywidget" in pkg
            ) {
                value += 50
            }
            // Round 514: device log proved both One UI types
            // score 120 (GridTypeBatteryWidget and
            // ListTypeBatteryWidget, label Trang thai pin).
            // The list type carries device label + percent text
            // per entry; the grid type is rings. Prefer list
            // outright so tie order can never pick grid.
            if (cls.endsWith("listtypebatterywidget")) value += 200
            if (cls.endsWith("gridtypebatterywidget")) value -= 20
            return value
        }
        val scored = all.map { it to score(it) }
            .sortedByDescending { it.second }
        scored.filter { it.second >= 40 }.forEach { (info, value) ->
            Log.i(
                TAG,
                "Battery widget provider score=$value " +
                    "${info.provider.flattenToString()} label=" +
                    runCatching {
                        info.loadLabel(context.packageManager)
                    }.getOrNull()
            )
        }
        // Require a real battery signal, not just a Samsung
        // package, so an unrelated widget never binds.
        return scored.firstOrNull { it.second >= 40 }?.first
    }

    fun isBound(context: Context): Boolean {
        val id = prefs(context).getInt(
            KEY_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID
        )
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return false
        val info = AppWidgetManager.getInstance(context)
            .getAppWidgetInfo(id) ?: return false
        val bound = info.provider.flattenToString()
        if (bound != prefs(context).getString(KEY_PROVIDER, null)) {
            return false
        }
        // Round 510-512 bound the fridaymgr Buds widget, and
        // Round 513 could tie-pick the grid type. Only the
        // chosen provider (ListTypeBatteryWidget when present)
        // counts as bound; anything else is dropped so the UI
        // returns to tappable unbound and the next bind asks
        // consent for the right widget, clearing stale level.
        val chosen = findProvider(context)?.provider
            ?.flattenToString()
        if (chosen != null && bound != chosen) {
            Log.w(
                TAG,
                "Battery widget unbinding wrong provider $bound " +
                    "chosen=$chosen"
            )
            runCatching {
                (host ?: HiddenHost(context.applicationContext)
                    .also { host = it }).deleteAppWidgetId(id)
            }
            hostView = null
            hostViewWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
            prefs(context).edit()
                .remove(KEY_WIDGET_ID)
                .remove(KEY_PROVIDER)
                .remove(KEY_LEVEL)
                .remove(KEY_LEVEL_AT_MS)
                .remove(KEY_ETA_MINUTES)
                .remove(levelKey(ConnectedDeviceKind.BAND))
                .remove(levelAtKey(ConnectedDeviceKind.BAND))
                .apply()
            return false
        }
        return true
    }

    /**
     * Start listening invisibly when already bound. Safe to call
     * repeatedly; a no-op without a bound widget.
     */
    @Synchronized
    fun ensureListening(context: Context) {
        if (!isBound(context)) return
        scheduleRefresh(context.applicationContext)
        val appContext = context.applicationContext
        val activeHost = host ?: HiddenHost(appContext).also { host = it }
        runCatching { activeHost.startListening() }
            .onFailure { error ->
                Log.w(TAG, "Battery widget startListening failed", error)
            }
        val id = prefs(context).getInt(
            KEY_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID
        )
        // Round 515: a host view created for the old fridaymgr
        // bind must not block listening to the ListType bind.
        // Recreate whenever the bound id changes.
        if (hostView == null || hostViewWidgetId != id) {
            val info = AppWidgetManager.getInstance(context)
                .getAppWidgetInfo(id) ?: run {
                    Log.w(TAG, "Battery widget bound info missing id=$id")
                    return
                }
            hostView = runCatching {
                activeHost.createView(appContext, id, info)
            }.onFailure { error ->
                Log.w(TAG, "Battery widget host view failed", error)
            }.getOrNull()
            hostViewWidgetId = if (hostView != null) id
                else AppWidgetManager.INVALID_APPWIDGET_ID
            // Round 516: ListType sent RemoteViews with no text
            // at 250x110 unattached. Give the hidden host a real
            // large size and tell the provider, so list entries
            // are not collapsed away.
            runCatching {
                val options = Bundle().apply {
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 400)
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 300)
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 400)
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 300)
                }
                AppWidgetManager.getInstance(context)
                    .updateAppWidgetOptions(id, options)
                hostView?.measure(
                    android.view.View.MeasureSpec.makeMeasureSpec(
                        1200, android.view.View.MeasureSpec.EXACTLY
                    ),
                    android.view.View.MeasureSpec.makeMeasureSpec(
                        900, android.view.View.MeasureSpec.EXACTLY
                    )
                )
                hostView?.layout(0, 0, 1200, 900)
            }.onFailure { error ->
                Log.w(TAG, "Battery widget sizing failed", error)
            }
            Log.i(
                TAG,
                "Battery widget configure=" + info.configure +
                    " minWidth=" + info.minWidth +
                    " minHeight=" + info.minHeight +
                    " resizeMode=" + info.resizeMode
            )
            Log.i(
                TAG,
                "Battery widget hidden host listening id=$id " +
                    "provider=" + info.provider.flattenToString()
            )
        }
    }

    @Synchronized
    private fun scheduleRefresh(appContext: Context) {
        if (refreshScheduled) return
        refreshScheduled = true
        refreshHandler.postDelayed(object : Runnable {
            override fun run() {
                runCatching { forceRefresh(appContext) }
                    .onFailure { error ->
                        Log.w(TAG, "Battery widget refresh failed", error)
                    }
                refreshHandler.postDelayed(this, REFRESH_MS)
            }
        }, 250L)
    }

    private fun readHostViewTexts(): List<String> {
        val texts = mutableListOf<String>()
        val states = mutableListOf<String>()
        fun walk(view: android.view.View) {
            // View-state signature excludes text/percent
            // values; only structure, visibility and
            // digit-free content descriptions count, so a
            // charging bolt appearing/disappearing is the
            // change that matters.
            val description = view.contentDescription
                ?.toString()?.trim().orEmpty()
            // Round 531: REA of the rendered tree. A charging
            // bolt may swap drawable/alpha/selected state
            // instead of visibility, and keyword logs proved
            // no charging text exists. Capture every visual
            // state that can carry the bolt: resource name,
            // alpha, selected/activated, ImageView drawable
            // identity, compound drawables. Percent values
            // stay excluded so only state changes matter.
            val resourceName = runCatching {
                if (view.id != android.view.View.NO_ID) {
                    view.resources.getResourceEntryName(view.id)
                } else ""
            }.getOrDefault("")
            val drawableState = if (
                view is android.widget.ImageView
            ) {
                val drawable = view.drawable
                // No constantState hash: it changes on every
                // provider push/recreate, so a learned
                // charging signature could never match again.
                // Class + intrinsic size + alpha are stable
                // across pushes and still change when a bolt
                // drawable swaps in or out.
                (drawable?.javaClass?.simpleName ?: "none") +
                    "@" + (drawable?.intrinsicWidth ?: 0) +
                    "x" + (drawable?.intrinsicHeight ?: 0) +
                    ":a" + view.imageAlpha
            } else ""
            val compound = if (
                view is android.widget.TextView
            ) {
                view.compoundDrawables.joinToString("/") {
                    it?.javaClass?.simpleName ?: "-"
                }
            } else ""
            states.add(
                view.javaClass.simpleName + ":" + view.id +
                    ":" + resourceName +
                    ":" + view.visibility +
                    ":alpha" + view.alpha +
                    ":sel" + view.isSelected +
                    ":act" + view.isActivated +
                    ":" + drawableState +
                    ":" + compound +
                    ":" + description.replace(Regex("\\d+"), "#")
            )
            if (view is android.widget.TextView) {
                view.text?.toString()?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { texts.add(it) }
            }
            if (description.isNotEmpty()) texts.add(description)
            if (view is android.view.ViewGroup) {
                for (index in 0 until view.childCount) {
                    walk(view.getChildAt(index))
                }
            }
        }
        runCatching { hostView?.let { walk(it) } }
        if (states.isNotEmpty() && texts.isNotEmpty()) {
            val signature = states.joinToString(",")
            if (signature != lastViewSignature) {
                Log.i(
                    TAG,
                    "Battery widget viewNodes=" +
                        states.joinToString(" | ")
                )
            }
            lastViewSignature = signature
        }
        return texts
    }

    private fun forceRefresh(appContext: Context) {
        val id = prefs(appContext).getInt(
            KEY_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID
        )
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return
        // Round 521: device log proved ACTION_APPWIDGET_UPDATE
        // is a protected broadcast third parties may not send
        // (SecurityException every 30s). Legal nudges only:
        // relisten above, options change below, recreate the
        // host view so Glance session restarts, then re-read.
        runCatching {
            host?.stopListening()
            host?.startListening()
        }.onFailure { error ->
            Log.w(TAG, "Battery widget relisten failed", error)
        }
        // Round 532: device log proved the opposite of the
        // Round 531 assumption. With one stable host view,
        // relisten + options nudges only ever rendered the
        // widget title [Trang thai pin (danh sach)] — every
        // device entry, percent and bolt vanished. Creating
        // a fresh host view is what makes the provider push
        // the full entry list (that is how Rounds 516-530
        // read [phone, %, Watch, %]). Recreate every cycle,
        // measure/layout large, then reread below; charging
        // signatures are learned in prefs, so they survive
        // recreation, and the rich Round 531 view signature
        // (drawable/alpha/selected) is compared across
        // recreates to catch plug/unplug within one cycle.
        runCatching {
            val info = AppWidgetManager.getInstance(appContext)
                .getAppWidgetInfo(id)
            if (info != null) {
                hostView = host?.createView(appContext, id, info)
                hostViewWidgetId = id
                hostView?.measure(
                    android.view.View.MeasureSpec.makeMeasureSpec(
                        1200, android.view.View.MeasureSpec.EXACTLY
                    ),
                    android.view.View.MeasureSpec.makeMeasureSpec(
                        900, android.view.View.MeasureSpec.EXACTLY
                    )
                )
                hostView?.layout(0, 0, 1200, 900)
            }
        }.onFailure { error ->
            Log.w(TAG, "Battery widget host recreate failed", error)
        }
        // Expire rising-level charging evidence so unplugging
        // clears the bolt without waiting for a percent drop.
        run {
            val store = prefs(appContext)
            for (kind in listOf(
                ConnectedDeviceKind.WATCH,
                ConnectedDeviceKind.BAND
            )) {
                val chargingAt =
                    store.getLong(chargingAtKey(kind), 0L)
                val fullOnDock =
                    store.getInt(levelKey(kind), -1) >= 100 &&
                        store.getString(
                            fullDockSignatureKey(kind), null
                        ) != null
                if (!fullOnDock &&
                    store.getBoolean(chargingKey(kind), false) &&
                    System.currentTimeMillis() - chargingAt >
                    CHARGING_EVIDENCE_MS
                ) {
                    store.edit()
                        .putBoolean(chargingKey(kind), false)
                        .apply()
                    Log.i(
                        TAG,
                        "Battery widget $kind charging " +
                            "evidence expired"
                    )
                    onBatteryChanged?.invoke()
                }
            }
        }
        refreshWide = !refreshWide
        val width = if (refreshWide) 401 else 400
        runCatching {
            val options = Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, width)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 300)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, width)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 300)
            }
            AppWidgetManager.getInstance(appContext)
                .updateAppWidgetOptions(id, options)
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                hostView?.updateAppWidgetSize(options, width, 300, width, 300)
            }
        }
        // Provider push lands in capture() directly; also
        // re-read the rendered tree now and again after the
        // provider has had time to answer the nudge.
        val texts = readHostViewTexts()
        if (texts.isNotEmpty()) captureTexts(appContext, texts)
        // Round 530: provider answers the nudge at its own
        // pace; reread at several points inside the cycle
        // so a plug/unplug/percent push is caught at
        // the earliest legal moment, not the next cycle.
        // Reads are cheap tree walks; capsule reposts still
        // only happen when level/charging actually changes.
        for (delayMs in longArrayOf(250L, 500L, 750L)) {
            refreshHandler.postDelayed({
                val later = readHostViewTexts()
                if (later.isNotEmpty()) {
                    captureTexts(appContext, later)
                }
            }, delayMs)
        }
    }

    /**
     * Ask to bind. Returns true when binding is already allowed
     * or the consent dialog was launched from [activity].
     */
    fun requestBind(activity: Activity): Boolean {
        Log.i(TAG, "Battery widget bind tap received")
        val provider = findProvider(activity) ?: run {
            Log.w(TAG, "Battery widget provider not found")
            return false
        }
        Log.i(
            TAG,
            "Battery widget bind requested provider=" +
                provider.provider.flattenToString()
        )
        if (isBound(activity)) {
            Log.i(TAG, "Battery widget already bound, relistening")
            ensureListening(activity)
            return true
        }
        val manager = AppWidgetManager.getInstance(activity)
        val activeHost = host ?: HiddenHost(activity.applicationContext)
            .also { host = it }
        val widgetId = activeHost.allocateAppWidgetId()
        val options = Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 400)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 300)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 400)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 300)
        }
        val allowed = manager.bindAppWidgetIdIfAllowed(
            widgetId, provider.provider, options
        )
        Log.i(
            TAG,
            "Battery widget bindAppWidgetIdIfAllowed=$allowed id=$widgetId"
        )
        if (allowed) {
            saveBinding(activity, widgetId, provider.provider)
            ensureListening(activity)
            return true
        }
        val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            putExtra(
                AppWidgetManager.EXTRA_APPWIDGET_PROVIDER,
                provider.provider
            )
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_OPTIONS, options)
        }
        return runCatching {
            Log.i(TAG, "Battery widget launching consent dialog")
            activity.startActivityForResult(intent, REQUEST_BIND)
            // Remember the pending id so onActivityResult can
            // save it only after real consent.
            prefs(activity).edit()
                .putInt(KEY_WIDGET_ID, widgetId)
                .putString(
                    KEY_PROVIDER, provider.provider.flattenToString()
                )
                .apply()
            true
        }.onFailure { error ->
            Log.w(TAG, "Battery widget bind dialog failed", error)
            runCatching { activeHost.deleteAppWidgetId(widgetId) }
        }.getOrDefault(false)
    }

    fun onBindResult(context: Context, resultCode: Int) {
        Log.i(TAG, "Battery widget bind result=$resultCode")
        if (resultCode == Activity.RESULT_OK && isBound(context)) {
            Log.i(TAG, "Battery widget bind consented")
            ensureListening(context)
            onBatteryChanged?.invoke()
        } else {
            Log.w(TAG, "Battery widget bind declined result=$resultCode")
            val id = prefs(context).getInt(
                KEY_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID
            )
            if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
                runCatching { host?.deleteAppWidgetId(id) }
            }
            prefs(context).edit()
                .remove(KEY_WIDGET_ID)
                .remove(KEY_PROVIDER)
                .apply()
        }
    }

    private fun saveBinding(
        context: Context,
        widgetId: Int,
        provider: ComponentName
    ) {
        prefs(context).edit()
            .putInt(KEY_WIDGET_ID, widgetId)
            .putString(KEY_PROVIDER, provider.flattenToString())
            .apply()
    }

    /** Fresh widget percent for [kind], or null. */
    fun level(context: Context, kind: ConnectedDeviceKind): Int? {
        val store = prefs(context)
        val level = store.getInt(levelKey(kind), -1)
        val seenAtMs = store.getLong(
            levelSeenAtKey(kind),
            store.getLong(levelAtKey(kind), 0L)
        )
        if (level !in 0..100) return null
        if (System.currentTimeMillis() - seenAtMs > FRESH_MS) {
            return null
        }
        return level
    }

    fun watchLevel(context: Context): Int? =
        level(context, ConnectedDeviceKind.WATCH)

    /**
     * Learned time-to-empty estimate in minutes, or null.
     * Round 523: at 99% and below the estimate is always
     * time until 0%, never time until full. Round 585:
     * 100% has no ETA in either state; the title says
     * fully charged, with bolt + teal only on the dock.
     */
    fun etaMinutes(
        context: Context,
        kind: ConnectedDeviceKind
    ): Int? {
        val level = level(context, kind) ?: return null
        if (level >= 100) return null
        // Round 527: while charging the estimate is time
        // until full (owner request on plug-in); while
        // discharging it stays time until 0% (Round 523).
        // Round 544: both estimates are computed from
        // the continuous fractional level, not the
        // displayed integer percent. The fraction ticks
        // at the per-model drain slope / charge taper,
        // is capped inside the displayed point (ETA
        // holds fixed if the percent stalls), and is
        // carried across plug/unplug and percent steps,
        // so ETA never jumps in either state: unplugging
        // at the same percent returns discharge ETA to
        // its pre-plug value (Round 545), and plugging
        // back in resumes charge ETA where it left off
        // (Round 546).
        val charging = charging(context, kind)
        val frac = currentFracLevel(
            context, kind, level, charging
        )
        var minutes: Double
        var maxMinutes: Int
        if (charging) {
            maxMinutes = 24 * 60
            minutes = if (kind == ConnectedDeviceKind.BAND) {
                (100.0 - frac) * chargeMinutesPerPoint(
                    context, kind, frac
                )
            } else {
                val profile = watchProfile(
                    prefs(context)
                        .getString(KEY_WATCH_PROFILE, null)
                )
                val learnedScale = prefs(context).getFloat(
                    chargeScaleKey(kind) + "_" + profile.id, 0f
                )
                val scale = if (learnedScale in 0.5f..2f) {
                    learnedScale.toDouble()
                } else profile.priorChargeScale
                modelChargeMinutesFrac(frac) * scale
            }
        } else if (kind != ConnectedDeviceKind.BAND) {
            maxMinutes = 7 * 24 * 60
            val slope = drainMinutesPerPoint(context, kind)
            val usable = (frac - DRAIN_RESERVE_PERCENT)
                .coerceAtLeast(frac * 0.25)
            minutes = usable * slope
        } else {
            maxMinutes = 22 * 24 * 60
            minutes = frac *
                drainMinutesPerPoint(context, kind)
        }
        return Math.round(minutes)
            .toInt().coerceIn(1, maxMinutes)
    }

    fun watchEtaMinutes(context: Context): Int? =
        etaMinutes(context, ConnectedDeviceKind.WATCH)

    /** Charging state observed from the widget, fresh only. */
    fun charging(
        context: Context,
        kind: ConnectedDeviceKind
    ): Boolean {
        val currentLevel = level(context, kind) ?: return false
        val store = prefs(context)
        if (!store.getBoolean(chargingKey(kind), false)) {
            return false
        }
        // Round 584: full on the dock does not expire on
        // the 2-minute evidence clock; only a contrary
        // capture (entry signature change / level drop)
        // or stale level clears it.
        if (currentLevel >= 100 &&
            store.getString(fullDockSignatureKey(kind), null) != null
        ) {
            return true
        }
        val atMs = store.getLong(chargingAtKey(kind), 0L)
        return System.currentTimeMillis() - atMs <=
            CHARGING_EVIDENCE_MS
    }

    fun watchCharging(context: Context): Boolean =
        charging(context, ConnectedDeviceKind.WATCH)

    /**
     * Round 645: direct widget bolt state for one Tai
     * nghe khác pair, matched by its widget label (the
     * device name) and, when known, the same percent the
     * Bluetooth stack reports. Null when the widget is
     * unbound, stale, or does not list this pair — the
     * caller then falls back to rising-percent evidence
     * and never invents a bolt.
     */
    fun headphonesCharging(
        context: Context,
        name: String?,
        level: Int?
    ): Boolean? {
        val wanted = name?.trim()?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotEmpty() } ?: return null
        val store = prefs(context)
        val atMs = store.getLong(KEY_ENTRY_STATES_AT_MS, 0L)
        if (System.currentTimeMillis() - atMs > FRESH_MS) {
            return null
        }
        val raw = store.getString(KEY_ENTRY_STATES, null)
            ?: return null
        for (entry in raw.split("\u0002")) {
            val parts = entry.split("\u0001")
            if (parts.size != 3) continue
            val label = parts[0]
            val percent = parts[2].toIntOrNull()
            val labelMatches = label == wanted ||
                label.contains(wanted) ||
                wanted.contains(label)
            if (!labelMatches) continue
            if (level != null && percent != null &&
                percent != level
            ) {
                continue
            }
            return parts[1] == "1"
        }
        return null
    }

    // Round 645: every widget entry as label -> (bolt,
    // percent), read with the same rendered-tree events
    // as entryState: label TextView, optional bolt
    // ImageView, percent TextView.
    private fun entryStatesByLabel(
    ): Map<String, Pair<Boolean, Int>> {
        val root = hostView ?: return emptyMap()
        val entries = mutableListOf<android.view.View>()
        fun collect(view: android.view.View) {
            if (view.javaClass.simpleName ==
                "AdapterChildHostView"
            ) {
                entries.add(view)
                return
            }
            if (view is android.view.ViewGroup) {
                for (i in 0 until view.childCount) {
                    collect(view.getChildAt(i))
                }
            }
        }
        runCatching { collect(root) }
        val result = mutableMapOf<String, Pair<Boolean, Int>>()
        for (entry in entries) {
            val events = mutableListOf<String>()
            fun walk(view: android.view.View) {
                if (view.visibility !=
                    android.view.View.VISIBLE
                ) {
                    if (view is android.view.ViewGroup) {
                        for (i in 0 until view.childCount) {
                            walk(view.getChildAt(i))
                        }
                    }
                    return
                }
                if (view is android.widget.ImageView &&
                    view.drawable != null
                ) {
                    val desc = view.contentDescription
                        ?.toString()?.trim().orEmpty()
                        .lowercase(Locale.ROOT)
                    events.add("I|$desc")
                }
                if (view is android.widget.TextView) {
                    view.text?.toString()?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { events.add("T:$it") }
                }
                if (view is android.view.ViewGroup) {
                    for (i in 0 until view.childCount) {
                        walk(view.getChildAt(i))
                    }
                }
            }
            runCatching { walk(entry) }
            val percentIndex = events.indexOfFirst { event ->
                event.startsWith("T:") &&
                    Regex("""\d{1,3}\s*%""")
                        .containsMatchIn(event)
            }
            if (percentIndex <= 0) continue
            val percent = Regex("""(\d{1,3})\s*%""")
                .find(events[percentIndex])
                ?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?: continue
            val label = (0 until percentIndex)
                .map { events[it] }
                .firstOrNull { it.startsWith("T:") }
                ?.substring(2)?.trim()
                ?.lowercase(Locale.ROOT)
                ?.takeIf { it.isNotEmpty() }
                ?: continue
            val labelIndex = events.indexOfFirst {
                it.startsWith("T:") &&
                    it.substring(2).trim()
                        .lowercase(Locale.ROOT) == label
            }
            val bolt = (labelIndex + 1 until percentIndex)
                .any { events[it].startsWith("I|") } ||
                events.any { event ->
                    event.startsWith("I|") && (
                        "charging" in event ||
                            "sạc" in event ||
                            "bolt" in event
                        )
                }
            result[label] = bolt to percent
        }
        return result
    }

    fun status(context: Context): String {
        val provider = findProvider(context)
        if (provider == null) {
            Log.w(TAG, "Battery widget status=unavailable")
            return "unavailable"
        }
        if (!isBound(context)) {
            Log.i(TAG, "Battery widget status=unbound")
            return "unbound"
        }
        ensureListening(context)
        val status =
            if (watchLevel(context) != null ||
                level(context, ConnectedDeviceKind.BAND) != null
            ) "ready" else "bound"
        Log.i(TAG, "Battery widget status=$status")
        return status
    }

    private fun capture(context: Context, remoteViews: RemoteViews) {
        val actionTexts = extractTexts(remoteViews)
        // Round 516: percent may come from layout resources or
        // Glance composition, not reflective actions. Read the
        // rendered hidden host view tree as second source.
        val viewTexts = mutableListOf<String>()
        fun walk(view: android.view.View) {
            if (view is android.widget.TextView) {
                view.text?.toString()?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { viewTexts.add(it) }
            }
            view.contentDescription?.toString()?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { viewTexts.add(it) }
            if (view is android.view.ViewGroup) {
                for (index in 0 until view.childCount) {
                    walk(view.getChildAt(index))
                }
            }
        }
        runCatching { hostView?.let { walk(it) } }
        // Round 551: identical viewTexts every capture
        // (~6/sec) rotated the logcat buffer and pushed
        // rarer lines (Watch code probe) out before a log
        // grab. Log on change only; capture is unchanged.
        val viewTextsLog = viewTexts.toString()
        if (viewTextsLog != lastViewTextsLog) {
            lastViewTextsLog = viewTextsLog
            Log.i(TAG, "Battery widget viewTexts=$viewTexts")
        }
        // Round 526: merge both sources. Preferring action
        // texts discarded the rendered tree, which is where
        // a charging label/content-description lives, so
        // charging was only caught when the percent rose.
        // Consecutive duplicates are dropped so the merged
        // list keeps one entry per device.
        val texts = (actionTexts + viewTexts).filterIndexed {
            index, text ->
            index == 0 || text != (actionTexts + viewTexts)[index - 1]
        }
        captureTexts(context, texts)
    }

    // Round 534: REA of the real rendered tree (device log
    // 03:23) proves the charging signal directly. Each
    // AdapterChildHostView entry is: device icon ImageView,
    // label TextView, then percent TextView. A charging
    // entry inserts one extra ImageView (the bolt) between
    // label and percent: the phone entry while charging had
    // ImageView glance_view_id_008 + TextView 009, while the
    // Watch entry not charging had TextView 008 as percent
    // with no image between. Signature learning could never
    // fire before the percent rose/fell, which is why plug/
    // unplug never updated within 2s. Read the bolt node
    // itself per entry instead: image between label and
    // percent means charging, its absence means not.
    private data class EntryState(
        val charging: Boolean?,
        val signature: String?
    )

    private fun entryState(
        kind: ConnectedDeviceKind
    ): EntryState {
        val root = hostView ?: return EntryState(null, null)
        val entries = mutableListOf<android.view.View>()
        fun collect(view: android.view.View) {
            if (view.javaClass.simpleName ==
                "AdapterChildHostView"
            ) {
                entries.add(view)
                return
            }
            if (view is android.view.ViewGroup) {
                for (i in 0 until view.childCount) {
                    collect(view.getChildAt(i))
                }
            }
        }
        runCatching { collect(root) }
        for (entry in entries) {
            // Round 584: events carry image description /
            // size / alpha so a full-charge check icon or
            // a bolt moved after the percent is visible,
            // and the whole Watch entry is a stable
            // signature for full-on-dock holding.
            val events = mutableListOf<String>()
            // Round 586: owner removed a full Watch from
            // its dock and Now Bar stayed teal with bolt.
            // The old signature only kept visible image
            // desc/size and text, so dock-full and
            // worn-full could be byte-identical and the
            // held signature never changed. Keep a rich
            // per-view state signature (including hidden
            // views) for the full-dock decision; visible
            // events still drive bolt detection.
            val states = mutableListOf<String>()
            fun walk(view: android.view.View) {
                val resourceName = runCatching {
                    if (view.id != android.view.View.NO_ID) {
                        view.resources
                            .getResourceEntryName(view.id)
                    } else ""
                }.getOrDefault("")
                val drawableState = if (
                    view is android.widget.ImageView
                ) {
                    val drawable = view.drawable
                    (drawable?.javaClass?.simpleName
                        ?: "none") + "@" +
                        (drawable?.intrinsicWidth ?: 0) +
                        "x" +
                        (drawable?.intrinsicHeight ?: 0)
                } else ""
                val compound = if (
                    view is android.widget.TextView
                ) {
                    view.compoundDrawables.joinToString("/") {
                        it?.javaClass?.simpleName ?: "-"
                    }
                } else ""
                val desc = view.contentDescription
                    ?.toString()?.trim().orEmpty()
                    .lowercase(Locale.ROOT)
                states.add(
                    view.javaClass.simpleName + ":" +
                        resourceName +
                        ":" + view.visibility +
                        // Round 587: alpha/selected/activated
                        // are transient host states; including
                        // them made the dock signature jitter
                        // and read as removal. Structure,
                        // visibility, drawable and text are
                        // the stable discriminator.
                        ":" + drawableState +
                        ":" + compound + ":" + desc
                )
                if (view.visibility !=
                    android.view.View.VISIBLE
                ) {
                    if (view is android.view.ViewGroup) {
                        for (i in 0 until view.childCount) {
                            walk(view.getChildAt(i))
                        }
                    }
                    return
                }
                if (view is android.widget.ImageView &&
                    view.drawable != null
                ) {
                    val desc = view.contentDescription
                        ?.toString()?.trim().orEmpty()
                        .lowercase(Locale.ROOT)
                    events.add(
                        "I|$desc|" +
                            "${view.drawable.intrinsicWidth}x" +
                            "${view.drawable.intrinsicHeight}"
                    )
                }
                if (view is android.widget.TextView) {
                    view.text?.toString()?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { events.add("T:$it") }
                }
                if (view is android.view.ViewGroup) {
                    for (i in 0 until view.childCount) {
                        walk(view.getChildAt(i))
                    }
                }
            }
            runCatching { walk(entry) }
            val labelIndex = events.indexOfFirst { event ->
                if (!event.startsWith("T:")) return@indexOfFirst false
                val lower = event.substring(2)
                    .lowercase(Locale.ROOT)
                if (kind == ConnectedDeviceKind.BAND) {
                    GalaxyFitCatalog.isWidgetLabel(lower)
                } else {
                    "watch" in lower || "đồng hồ" in lower
                }
            }
            if (labelIndex < 0) continue
            val percentIndex = (labelIndex + 1 until events.size)
                .firstOrNull { index ->
                    events[index].startsWith("T:") &&
                        Regex("""\d{1,3}\s*%""")
                            .containsMatchIn(events[index])
                } ?: continue
            val boltBetween =
                (labelIndex + 1 until percentIndex)
                    .any { events[it].startsWith("I|") }
            val descKeyword = events.any { event ->
                event.startsWith("I|") && (
                    "charging" in event || "sạc" in event ||
                        "fully" in event || "đầy" in event ||
                        "bolt" in event
                    )
            }
            // Round 588: a status/check image after the
            // percent at 100% is part of the entry
            // signature, not explicit charging evidence.
            // Counting it as explicit kept a removed
            // Watch teal whenever the icon stayed in the
            // worn entry; the signature change on removal
            // is the discriminator instead.
            val bolt = boltBetween || descKeyword
            val signature = "rich588|" + (states + events)
                .joinToString(",") { event ->
                    event.replace(Regex("\\d+"), "#")
                }
            if (lastEntryCharging[kind] != bolt) {
                lastEntryCharging[kind] = bolt
                Log.i(
                    TAG,
                    "Battery widget $kind entryCharging=$bolt " +
                        "events=$events"
                )
            }
            return EntryState(bolt, signature)
        }
        return EntryState(null, null)
    }

    private fun captureTexts(context: Context, texts: List<String>) {
        // Title-only placeholder pushes carry no percent;
        // parsing them only spams reject logs and rescans
        // connected devices. The next full push captures.
        if (texts.none { Regex("""\d{1,3}\s*%""").containsMatchIn(it) }) {
            Log.i(TAG, "Battery widget texts placeholder=$texts")
            return
        }
        // Round 537: bolt state is part of the key, so a
        // plug/unplug with unchanged percent/texts is
        // never deduped away; identical reads are.
        val direct = listOf(
            ConnectedDeviceKind.WATCH,
            ConnectedDeviceKind.BAND
        ).associateWith { entryState(it) }
        // Round 645: a Tai nghe khác bolt toggling with
        // unchanged texts must not be deduped away either.
        val entryStates = entryStatesByLabel()
        val entryStatesEncoded = entryStates.entries
            .sortedBy { it.key }
            .joinToString("\u0002") { (label, state) ->
                label.replace("\u0001", " ")
                    .replace("\u0002", " ") +
                    "\u0001" +
                    (if (state.first) "1" else "0") +
                    "\u0001" + state.second
            }
        val key = texts.joinToString("\u0001") + "|" +
            direct.values.joinToString(",") {
                "${it.charging}:${it.signature}"
            } + "|" + entryStatesEncoded
        val nowMs = System.currentTimeMillis()
        // Round 588: identical captures are deduped for
        // 60s, which starved the removal candidate of
        // its confirming capture. While a candidate is
        // pending, let one capture per second through
        // so confirmation lands in seconds, not a minute.
        val store = prefs(context)
        val candidatePending = listOf(
            ConnectedDeviceKind.WATCH,
            ConnectedDeviceKind.BAND
        ).any {
            store.getString(fullDockCandidateKey(it), null) != null
        }
        if (key == lastCaptureKey &&
            nowMs - lastCaptureAtMs <
            if (candidatePending) 1_000L else 60_000L
        ) {
            return
        }
        lastCaptureKey = key
        lastCaptureAtMs = nowMs
        if (entryStates.isNotEmpty()) {
            prefs(context).edit()
                .putString(
                    KEY_ENTRY_STATES, entryStatesEncoded
                )
                .putLong(KEY_ENTRY_STATES_AT_MS, nowMs)
                .apply()
        }
        Log.i(TAG, "Battery widget texts=$texts")
        var captured = false
        for (kind in listOf(
            ConnectedDeviceKind.WATCH,
            ConnectedDeviceKind.BAND
        )) {
            val level = parseLevel(context, texts, kind)
                ?: continue
            captured = true
            captureKind(
                context, texts, kind, level,
                direct[kind]?.charging,
                direct[kind]?.signature
            )
        }
        if (!captured) {
            Log.w(
                TAG,
                "Battery widget no watch/fit percent in texts"
            )
        }
    }

    private fun captureKind(
        context: Context,
        texts: List<String>,
        kind: ConnectedDeviceKind,
        level: Int,
        directCharging: Boolean?,
        entrySignature: String?
    ) {
        val nowMs = System.currentTimeMillis()
        val store = prefs(context)
        val profile = if (kind == ConnectedDeviceKind.WATCH) {
            detectWatchProfile(context, texts)
        } else watchProfile(null)
        val fitProfile = if (kind == ConnectedDeviceKind.BAND) {
            detectFitProfile(context, texts)
        } else null
        val previous = store.getInt(levelKey(kind), -1)
        val previousCharging =
            store.getBoolean(chargingKey(kind), false)
        val editor = store.edit()
        // Round 541: only a Watch capture may write the
        // Watch profile. A Fit capture runs after Watch in
        // the same push and previously overwrote it with
        // generic, silently reverting Watch ETA priors.
        if (kind == ConnectedDeviceKind.WATCH) {
            editor.putString(KEY_WATCH_PROFILE, profile.id)
            // Switching watches mid-segment must not learn
            // the old watch's percent drop into the new
            // profile: re-anchor both samples on change.
            if (store.getString(KEY_WATCH_PROFILE, null) !=
                profile.id
            ) {
                editor.putInt(sampleLevelKey(kind), level)
                    .putLong(sampleAtKey(kind), nowMs)
                    .putBoolean(sampleAnchoredKey(kind), false)
                    .putInt(chargeSampleLevelKey(kind), level)
                    .putLong(chargeSampleAtKey(kind), nowMs)
                    .putBoolean(
                        chargeSampleAnchoredKey(kind), false
                    )
            }
        }
        if (fitProfile != null) {
            editor.putString(KEY_BAND_PROFILE, fitProfile.name)
            if (store.getString(KEY_BAND_PROFILE, null) !=
                fitProfile.name
            ) {
                editor.putInt(sampleLevelKey(kind), level)
                    .putLong(sampleAtKey(kind), nowMs)
                    .putBoolean(sampleAnchoredKey(kind), false)
                    .putInt(chargeSampleLevelKey(kind), level)
                    .putLong(chargeSampleAtKey(kind), nowMs)
                    .putBoolean(
                        chargeSampleAnchoredKey(kind), false
                    )
            }
        }
        editor.putInt(levelKey(kind), level)
            .putLong(levelSeenAtKey(kind), nowMs)
        if (level != previous ||
            store.getLong(levelAtKey(kind), 0L) == 0L
        ) {
            editor.putLong(levelAtKey(kind), nowMs)
        }
        // Round 518 charging: keyword in widget text (only
        // attributed to the Watch when the phone itself is
        // not charging, so a phone entry cannot lend its
        // bolt), or a rising level between captures.
        val lowerTexts = texts.map { it.lowercase(Locale.ROOT) }
        // Round 521: texts are labeled per entry
        // [phone label, 22%, Watch label, 98%], so only a
        // charging keyword inside the Watch entry counts;
        // the phone entry can never lend its bolt.
        // Round 526: merged action+view texts can repeat the
        // device label, and the charging label may sit in
        // either copy's window. Check every label window;
        // windows stay 3 entries so the phone entry (first)
        // can never lend its charging keyword to the Watch.
        val entryIndices = lowerTexts.indices.filter { index ->
            val text = lowerTexts[index]
            if (kind == ConnectedDeviceKind.BAND) {
                GalaxyFitCatalog.isWidgetLabel(text)
            } else {
                "watch" in text || "đồng hồ" in text
            }
        }
        val watchEntries = if (entryIndices.isEmpty()) {
            listOf(lowerTexts)
        } else entryIndices.map { index ->
            lowerTexts.subList(
                index, minOf(index + 3, lowerTexts.size)
            )
        }
        val chargingKeyword = watchEntries.any { entry ->
            entry.any { text ->
                "đang sạc" in text || "charging" in text ||
                    "⚡" in text
            }
        }
        // Round 584: full-on-dock wording is charging
        // evidence even when the bolt node is gone.
        val fullKeyword = watchEntries.any { entry ->
            entry.any { text ->
                "sạc đầy" in text || "đã đầy" in text ||
                    "fully charged" in text ||
                    "charge complete" in text ||
                    "charging complete" in text
            }
        }
        val phoneCharging = runCatching {
            val intent = context.registerReceiver(
                null,
                android.content.IntentFilter(
                    android.content.Intent.ACTION_BATTERY_CHANGED
                )
            )
            val status = intent?.getIntExtra(
                android.os.BatteryManager.EXTRA_STATUS, -1
            )
            status == android.os.BatteryManager.BATTERY_STATUS_CHARGING ||
                status == android.os.BatteryManager.BATTERY_STATUS_FULL
        }.getOrDefault(false)
        val rising = previous in 0..100 && level > previous
        // Round 522: if this widget format has ever shown a
        // charging keyword, its absence now is real evidence
        // of unplug and clears the bolt in this same capture.
        // Without a keyword format, rising evidence expires
        // after CHARGING_EVIDENCE_MS and capture clears it.
        val keywordSeen = store.getBoolean(
            chargingKeywordKey(kind), false
        )
        if (chargingKeyword) {
            editor.putBoolean(chargingKeywordKey(kind), true)
        }
        val evidenceFresh = previousCharging &&
            nowMs - store.getLong(chargingAtKey(kind), 0L) <=
            CHARGING_EVIDENCE_MS
        val signature = combinedSignature()
        if (signature != null && rising) {
            editor.putString(chargingSignatureKey(kind), signature)
        }
        if (signature != null && previous in 0..100 &&
            level < previous
        ) {
            editor.putString(
                dischargingSignatureKey(kind), signature
            )
        }
        val learnedChargingSignature =
            store.getString(chargingSignatureKey(kind), null)
        val learnedDischargingSignature =
            store.getString(dischargingSignatureKey(kind), null)
        val signatureCharging = signature != null &&
            signature == learnedChargingSignature &&
            signature != learnedDischargingSignature
        val signatureDischarging = signature != null &&
            signature == learnedDischargingSignature &&
            signature != learnedChargingSignature
        val visibilityLog = "Battery widget $kind " +
            "visibilitySignature=" + signature +
            " signatureCharging=" + signatureCharging
        if (visibilityLog != lastVisibilityLog) {
            lastVisibilityLog = visibilityLog
            Log.i(TAG, visibilityLog)
        }
        // Round 534: below full, the rendered entry's bolt
        // node is the direct signal and overrides every
        // inference. Round 584: at exactly 100% the bolt
        // may vanish while still on the dock, so the
        // full-dock policy decides there instead.
        val fullDecision = if (level >= 100) {
            WatchFullDockPolicy.resolve(
                level = level,
                previousLevel = previous,
                previousCharging = previousCharging,
                evidenceFresh = evidenceFresh,
                directCharging = directCharging,
                chargingKeyword = chargingKeyword,
                fullKeyword = fullKeyword,
                signature = entrySignature ?: signature,
                storedFullSignature = store.getString(
                    fullDockSignatureKey(kind), null
                ),
                explicitAtMs = store.getLong(
                    fullDockExplicitAtKey(kind), 0L
                ),
                nowMs = nowMs,
                candidateSignature = store.getString(
                    fullDockCandidateKey(kind), null
                ),
                candidateSinceMs = store.getLong(
                    fullDockCandidateAtKey(kind), 0L
                )
            )
        } else null
        val charging = fullDecision?.charging
            ?: (directCharging ?: (chargingKeyword ||
                fullKeyword || rising || signatureCharging ||
                (evidenceFresh && !keywordSeen &&
                    !signatureDischarging &&
                    !(previous in 0..100 && level < previous))))
        if (fullDecision != null) {
            val fullLog = "Battery widget $kind fullDock=" +
                "${fullDecision.charging} " +
                "reason=${fullDecision.reason} " +
                "direct=$directCharging " +
                "fullKeyword=$fullKeyword " +
                "candidateAgeMs=" +
                if (fullDecision.candidateSinceMs > 0L) {
                    nowMs - fullDecision.candidateSinceMs
                } else -1L
            if (lastFullDockLog[kind] != fullLog) {
                lastFullDockLog[kind] = fullLog
                Log.i(TAG, fullLog)
            }
            if (fullDecision.fullSignature != null) {
                editor.putString(
                    fullDockSignatureKey(kind),
                    fullDecision.fullSignature
                )
            } else {
                editor.remove(fullDockSignatureKey(kind))
            }
            editor.putLong(
                fullDockExplicitAtKey(kind),
                fullDecision.explicitAtMs
            )
            if (fullDecision.candidateSignature != null) {
                editor.putString(
                    fullDockCandidateKey(kind),
                    fullDecision.candidateSignature
                )
                editor.putLong(
                    fullDockCandidateAtKey(kind),
                    fullDecision.candidateSinceMs
                )
            } else {
                editor.remove(fullDockCandidateKey(kind))
                editor.remove(fullDockCandidateAtKey(kind))
            }
        } else {
            editor.remove(fullDockSignatureKey(kind))
            editor.remove(fullDockExplicitAtKey(kind))
            editor.remove(fullDockCandidateKey(kind))
            editor.remove(fullDockCandidateAtKey(kind))
        }
        if (charging) {
            editor.putBoolean(chargingKey(kind), true)
            if (directCharging == true || chargingKeyword ||
                fullKeyword || rising || signatureCharging ||
                fullDecision?.charging == true
            ) {
                editor.putLong(chargingAtKey(kind), nowMs)
            }
        } else {
            editor.putBoolean(chargingKey(kind), false)
            if (previousCharging) {
                // Charging ETA (time to full) is wrong once
                // unplugged; drop it until discharge is learned.
                editor.remove(KEY_ETA_MINUTES)
            }
        }
        // Round 523 ETA: discharge rate only, so the title
        // estimate at 99% and below is time until 0%, never
        // time until full. A 1-point drop over at least 5
        // minutes while not charging measures the drain
        // rate (5-minute minimum, blended with the spec
        // prior); charging captures only re-anchor
        // so charge time never contaminates the rate, and
        // never overwrite it with a time-to-full number.
        val sampleLevel = store.getInt(sampleLevelKey(kind), -1)
        val sampleAtMs = store.getLong(sampleAtKey(kind), 0L)
        val elapsedMs = nowMs - sampleAtMs
        if (kind == ConnectedDeviceKind.BAND) {
            // Round 635: learn per Fit line. First drop
            // only anchors (start was not a percent
            // crossing); later drops blend toward the
            // measured rate, bounded near that line's
            // rated-life prior so one quantized step
            // cannot invent a different device.
            val anchored = store.getBoolean(
                sampleAnchoredKey(kind), false
            )
            when {
                sampleLevel !in 0..100 || charging ||
                    level > sampleLevel -> {
                    editor.putInt(sampleLevelKey(kind), level)
                        .putLong(sampleAtKey(kind), nowMs)
                        .putBoolean(sampleAnchoredKey(kind), false)
                }
                level < sampleLevel && !anchored -> {
                    editor.putInt(sampleLevelKey(kind), level)
                        .putLong(sampleAtKey(kind), nowMs)
                        .putBoolean(sampleAnchoredKey(kind), true)
                }
                level < sampleLevel &&
                    elapsedMs >= 3L * 60L * 1000L -> {
                    val measuredRate =
                        (sampleLevel - level) * 3_600_000.0 /
                            elapsedMs
                    val prior = fitProfile
                        ?.priorDrainRatePerHour
                        ?: PRIOR_FIT_DRAIN_RATE_PER_HOUR.toDouble()
                    if (measuredRate in prior * 0.4..prior * 2.5) {
                        val key = drainRateKey(kind) + "_" +
                            (fitProfile?.name ?: "FIT")
                        val previousRate = store.getFloat(key, 0f)
                        val base = if (
                            previousRate in
                                (prior * 0.4).toFloat()..
                                (prior * 2.5).toFloat()
                        ) {
                            previousRate.toDouble()
                        } else prior
                        editor.putFloat(
                            key,
                            (measuredRate * 0.5 + base * 0.5)
                                .coerceIn(prior * 0.5, prior * 2.0)
                                .toFloat()
                        )
                    }
                    editor.putInt(sampleLevelKey(kind), level)
                        .putLong(sampleAtKey(kind), nowMs)
                        .putBoolean(sampleAnchoredKey(kind), true)
                }
            }
        } else {
            // Round 542: reset learned sums; short segments
            // moved ETA 5p from Wearable. Learn only from
            // a >=5-point drop measured between two real
            // percent crossings. The first drop after a
            // reset only anchors (its start time was not a
            // crossing, so its duration can be off by a
            // whole point); single-point drops never move
            // ETA again. Prior enters as 10 pseudo-points
            // at 10.8 min/point, so accumulated real drain
            // (AOD/usage/aging) replaces it gradually.
            val anchored = store.getBoolean(
                sampleAnchoredKey(kind), false
            )
            when {
                sampleLevel !in 0..100 || charging ||
                    level > sampleLevel -> {
                    editor.putInt(sampleLevelKey(kind), level)
                        .putLong(sampleAtKey(kind), nowMs)
                        .putBoolean(sampleAnchoredKey(kind), false)
                }
                level < sampleLevel && !anchored -> {
                    editor.putInt(sampleLevelKey(kind), level)
                        .putLong(sampleAtKey(kind), nowMs)
                        .putBoolean(sampleAnchoredKey(kind), true)
                }
                level <= sampleLevel - 5 &&
                    elapsedMs >= 30L * 60L * 1000L -> {
                    if (elapsedMs <=
                        24L * 60L * 60L * 1000L
                    ) {
                        val decay = evidenceDecay(
                            nowMs,
                            store.getLong(
                                KEY_DRAIN_SUM_AT_MS + "_" + profile.id, 0L
                            ),
                            3L * 24L * 60L * 60L * 1000L
                        )
                        val points = store.getFloat(
                            KEY_DRAIN_POINTS_SUM + "_" + profile.id, 0f
                        ) * decay + (sampleLevel - level)
                        val minutes = store.getFloat(
                            KEY_DRAIN_MINUTES_SUM + "_" + profile.id, 0f
                        ) * decay + elapsedMs / 60_000.0
                        val pseudoPoints = 60.0
                        val learnedSlope = (
                            (minutes + pseudoPoints *
                                profile.priorSlope) /
                                (points + pseudoPoints)
                            ).coerceIn(
                                profile.priorSlope * 0.75,
                                profile.priorSlope * 1.35
                            )
                        editor.putFloat(
                            KEY_DRAIN_POINTS_SUM + "_" +
                                profile.id,
                            points.toFloat()
                        ).putFloat(
                            KEY_DRAIN_MINUTES_SUM + "_" +
                                profile.id,
                            minutes.toFloat()
                        ).putLong(
                                KEY_DRAIN_SUM_AT_MS + "_" +
                                    profile.id, nowMs
                            )
                            .putFloat(
                                KEY_DRAIN_SLOPE + "_" +
                                    profile.id,
                                learnedSlope.toFloat()
                            )
                        Log.i(
                            TAG,
                            "Battery widget WATCH drain " +
                                "learned slope=$learnedSlope " +
                                "points=$points " +
                                "minutes=$minutes"
                        )
                    }
                    editor.putInt(sampleLevelKey(kind), level)
                        .putLong(sampleAtKey(kind), nowMs)
                        .putBoolean(sampleAnchoredKey(kind), true)
                }
            }
        }
        // Round 527: learn charge rate from rising level
        // while charging, for time-to-full ETA.
        // Round 542: reset charge scale; learned drift
        // still left 3p error. Owner charge ETA was off by
        // 3p. Same quantization flaw as drain: the first
        // rise after plug-in starts mid-point, so one
        // step's duration can be off by a whole point
        // (near full one point is 1.8 model minutes, so
        // scale error showed as ~3p). Anchor on the
        // first rise, learn only from >=3-point rises
        // between crossings, and strengthen the taper
        // prior to 30 pseudo-minutes.
        val chargeSampleLevel =
            store.getInt(chargeSampleLevelKey(kind), -1)
        val chargeSampleAtMs =
            store.getLong(chargeSampleAtKey(kind), 0L)
        val chargeAnchored = store.getBoolean(
            chargeSampleAnchoredKey(kind), false
        )
        when {
            !charging || chargeSampleLevel !in 0..100 ||
                level < chargeSampleLevel -> {
                editor.putInt(chargeSampleLevelKey(kind), level)
                    .putLong(chargeSampleAtKey(kind), nowMs)
                    .putBoolean(
                        chargeSampleAnchoredKey(kind), false
                    )
            }
            level > chargeSampleLevel && !chargeAnchored -> {
                editor.putInt(chargeSampleLevelKey(kind), level)
                    .putLong(chargeSampleAtKey(kind), nowMs)
                    .putBoolean(chargeSampleAnchoredKey(kind), true)
            }
            level >= chargeSampleLevel + 5 &&
                nowMs - chargeSampleAtMs >= 60_000L -> {
                run {
                    val expectedMinutes = if (
                        kind == ConnectedDeviceKind.BAND
                    ) {
                        (level - chargeSampleLevel) *
                            (60.0 /
                                PRIOR_FIT_CHARGE_RATE_PER_HOUR)
                    } else {
                        modelChargeMinutes(chargeSampleLevel) -
                            modelChargeMinutes(level)
                    }
                    val actualMinutes =
                        (nowMs - chargeSampleAtMs) / 60_000.0
                    if (expectedMinutes > 0.0 &&
                        actualMinutes > 0.0
                    ) {
                        val decay = evidenceDecay(
                            nowMs,
                            store.getLong(
                                KEY_CHARGE_SUM_AT_MS + "_" + (fitProfile?.name ?: profile.id), 0L
                            ),
                            14L * 24L * 60L * 60L * 1000L
                        )
                        val actualSum = store.getFloat(
                            KEY_CHARGE_ACTUAL_SUM + "_" + (fitProfile?.name ?: profile.id), 0f
                        ) * decay + actualMinutes
                        val expectedSum = store.getFloat(
                            KEY_CHARGE_EXPECTED_SUM + "_" + (fitProfile?.name ?: profile.id), 0f
                        ) * decay + expectedMinutes
                        val pseudoMinutes = 120.0
                        val priorScale = if (
                            kind == ConnectedDeviceKind.BAND
                        ) 1.0 else profile.priorChargeScale
                        val learnedScale = (
                            (actualSum + pseudoMinutes *
                                priorScale) /
                                (expectedSum + pseudoMinutes)
                            ).coerceIn(
                                priorScale * 0.75,
                                priorScale * 1.35
                            )
                        editor.putFloat(
                            KEY_CHARGE_ACTUAL_SUM + "_" +
                                profile.id,
                            actualSum.toFloat()
                        ).putFloat(
                            KEY_CHARGE_EXPECTED_SUM + "_" +
                                profile.id,
                            expectedSum.toFloat()
                        ).putLong(
                                KEY_CHARGE_SUM_AT_MS + "_" +
                                    profile.id, nowMs
                            )
                            .putFloat(
                                chargeScaleKey(kind) + "_" +
                                    (fitProfile?.name ?: profile.id),
                                learnedScale.toFloat()
                            )
                        Log.i(
                            TAG,
                            "Battery widget $kind charge " +
                                "learned scale=$learnedScale " +
                                "actual=$actualSum " +
                                "expected=$expectedSum"
                        )
                    }
                }
                editor.putInt(chargeSampleLevelKey(kind), level)
                    .putLong(chargeSampleAtKey(kind), nowMs)
                    .putBoolean(chargeSampleAnchoredKey(kind), true)
            }
        }
        // Round 544: keep the fractional level continuous.
        // A percent step resyncs to the new integer (the
        // fraction had ticked to its cap, so this is not
        // a jump); the same percent advances the fraction
        // in the previous state up to now, then the new
        // state takes over from exactly that fraction.
        // Plug/unplug therefore never resets or jumps
        // ETA in either state.
        run {
            val storedFrac = store.getFloat(
                fracLevelKey(kind), -1f
            )
            var frac = when {
                storedFrac !in 0f..100f ||
                    level != previous -> level.toDouble()
                else -> advanceFracLevel(
                    context, kind, level,
                    storedFrac.toDouble(),
                    store.getLong(fracAtKey(kind), 0L),
                    previousCharging, nowMs
                )
            }
            if (!previousCharging && charging) {
                // Plug-in: remember the discharge fraction
                // so unplug can return to it (Round 545).
                editor.putFloat(
                    fracBeforeChargeKey(kind), frac.toFloat()
                )
                // Round 546: resume the charge fraction
                // from the last unplug at this percent,
                // drained over the unplugged interval, so
                // charge -> unplug -> charge continues
                // time-to-full where it left off instead
                // of jumping back up.
                val resume = store.getFloat(
                    fracChargeResumeKey(kind), -1f
                )
                if (resume in 0f..100f &&
                    store.getInt(
                        fracChargeResumeLevelKey(kind), -1
                    ) == level
                ) {
                    val drained = advanceFracLevel(
                        context, kind, level,
                        resume.toDouble(),
                        store.getLong(
                            fracChargeResumeAtKey(kind), 0L
                        ),
                        false, nowMs
                    )
                    frac = maxOf(frac, drained).coerceIn(
                        level - 0.99, level + 0.99
                    )
                }
            } else if (previousCharging && !charging) {
                // Round 546: remember where charging left
                // off, for the next plug-in.
                editor.putFloat(
                    fracChargeResumeKey(kind), frac.toFloat()
                ).putLong(
                    fracChargeResumeAtKey(kind), nowMs
                ).putInt(
                    fracChargeResumeLevelKey(kind), level
                )
                if (level == previous) {
                    // Unplug at the same percent: no
                    // partial charge credit, discharge
                    // ETA resumes exactly where it was
                    // before plug-in. The > level - 1
                    // guard keeps a pre-charge fraction
                    // from an older, lower percent (the
                    // percent stepped up while charging)
                    // from dragging discharge ETA down.
                    val before = store.getFloat(
                        fracBeforeChargeKey(kind), -1f
                    )
                    if (before in 0f..100f &&
                        before > level - 1.0f
                    ) {
                        frac = before.toDouble().coerceIn(
                            level - 0.99, level + 0.99
                        )
                    }
                }
            }
            editor.putFloat(fracLevelKey(kind), frac.toFloat())
                .putLong(fracAtKey(kind), nowMs)
                .putBoolean(fracChargingKey(kind), charging)
        }
        // Drop the pre-523 stored ETA so a stale time-to-full
        // value can never resurface.
        editor.remove(KEY_ETA_MINUTES)
        editor.apply()
        Log.i(
            TAG,
            "Battery widget $kind level=$level charging=$charging " +
                "keyword=$chargingKeyword phoneCharging=$phoneCharging"
        )
        val eta = etaMinutes(context, kind)
        if (level != previous ||
            charging != previousCharging ||
            eta != lastEtaNotified[kind]
        ) {
            lastEtaNotified[kind] = eta
            onBatteryChanged?.invoke()
        }
    }

    /**
     * Percent belonging to the Watch entry. Widget text order
     * is device label then percent per entry; only a percent
     * next to a watch label is accepted. A lone percent with
     * no label at all is accepted only when it is the single
     * percent in the whole widget. Anything ambiguous returns
     * null instead of guessing another device's number.
     */
    private fun phoneLevel(context: Context): Int? {
        val intent = runCatching {
            context.registerReceiver(
                null,
                android.content.IntentFilter(
                    android.content.Intent.ACTION_BATTERY_CHANGED
                )
            )
        }.getOrNull() ?: return null
        val level = intent.getIntExtra(
            android.os.BatteryManager.EXTRA_LEVEL, -1
        )
        val scale = intent.getIntExtra(
            android.os.BatteryManager.EXTRA_SCALE, -1
        )
        if (level < 0 || scale <= 0) return null
        return Math.round(level * 100f / scale)
    }

    internal fun parseLevel(
        context: Context,
        texts: List<String>,
        kind: ConnectedDeviceKind
    ): Int? {
        val percent = Regex("""(\d{1,3})\s*%""")
        fun levelOf(text: String): Int? =
            percent.find(text)?.groupValues?.get(1)?.toIntOrNull()
                ?.takeIf { it in 0..100 }
        val watchIndex = texts.indexOfFirst { text ->
            val lower = text.lowercase(Locale.ROOT)
            if (kind == ConnectedDeviceKind.BAND) {
                GalaxyFitCatalog.isWidgetLabel(lower)
            } else {
                "watch" in lower || "đồng hồ" in lower
            }
        }
        // A Buds battery widget must never pass its percent
        // off as the Watch percent.
        if (watchIndex < 0 && texts.any { text ->
                val lower = text.lowercase(Locale.ROOT)
                "buds" in lower || "tai nghe" in lower
            }
        ) {
            return null
        }
        if (watchIndex >= 0) {
            // Same text first, then the next two entries.
            for (index in watchIndex..minOf(watchIndex + 2, texts.lastIndex)) {
                levelOf(texts[index])?.let { return it }
            }
            return null
        }
        // Round 517: device log viewTexts=[Trang thai pin
        // (danh sach), 14%, 85%] — real percents, no device
        // labels at all. Samsung list order puts the phone
        // first. Identify safely: drop the entry equal to
        // this phone's own level, then accept the single
        // remaining percent only when a Watch is connected
        // and no other battery device (Buds/band/ring/
        // headphones) is connected that the number could
        // belong to. Anything else stays ambiguous.
        val levels = texts.mapNotNull { levelOf(it) }
        val phone = phoneLevel(context)
        val scanned = runCatching {
            ConnectedDeviceScanner.scan(context)
        }.getOrDefault(emptyList())
        val kinds = scanned.map { it.kind }
        val watchConnected = if (
            kind == ConnectedDeviceKind.BAND
        ) {
            scanned.any { it.fitModel != null }
        } else {
            kind in kinds
        }
        val othersConnected = kinds.any {
            it != kind &&
                it != ConnectedDeviceKind.PHONE &&
                it != ConnectedDeviceKind.GENERIC &&
                it != ConnectedDeviceKind.SPEAKER
        }
        fun reject(reason: String): Int? {
            Log.w(
                TAG,
                "Battery widget parse reject: $reason " +
                    "levels=$levels phone=$phone kinds=$kinds"
            )
            return null
        }
        if (!watchConnected) return reject("no $kind connected")
        if (phone == null) return reject("phone level unknown")
        val remaining = levels.toMutableList()
        // Phone entry is first; only fall back to a unique
        // match elsewhere so a Watch sharing the phone's
        // percent is not dropped by mistake.
        when {
            remaining.firstOrNull() == phone ->
                remaining.removeAt(0)
            remaining.count { it == phone } == 1 ->
                remaining.remove(phone)
            else -> return reject("phone entry not identified")
        }
        if (othersConnected) {
            return reject("other battery device connected")
        }
        val chosen = remaining.singleOrNull()
            ?: return reject("remaining not single")
        Log.i(
            TAG,
            "Battery widget parse chosen=$chosen reason=" +
                "phone entry $phone dropped, $kind connected, " +
                "no other battery device, levels=$levels"
        )
        return chosen
    }

    /**
     * Text values carried by the RemoteViews actions, in order.
     *
     * Android stores each reflective view update as an action
     * with `mMethodName` (for example "setText") and `mValue`
     * (the CharSequence actually shown). Round 511 collected
     * every CharSequence field, so the log only held method
     * names and no percent could ever parse. Only setText and
     * setContentDescription values are widget text, kept in
     * action order because Samsung may put the device label
     * in a content description. Duplicates are preserved: two
     * entries showing the same percent are two devices, and
     * dropping one could make another device's number look
     * like a lone Watch percent.
     */
    private fun extractTexts(remoteViews: RemoteViews): List<String> {
        val texts = mutableListOf<String>()
        val visibility = sortedMapOf<String, String>()
        fun fieldValue(target: Any, name: String): Any? {
            var cls: Class<*>? = target.javaClass
            while (cls != null) {
                val field = cls.declaredFields
                    .firstOrNull { it.name == name }
                if (field != null) {
                    field.isAccessible = true
                    return runCatching { field.get(target) }.getOrNull()
                }
                cls = cls.superclass
            }
            return null
        }
        fun collect(views: RemoteViews) {
            val actions = fieldValue(views, "mActions") as? List<*>
                ?: return
            for (action in actions) {
                if (action == null) continue
                // Nested RemoteViews (addView and friends) carry
                // their own action list; walk into them so text
                // set on child layouts is not missed.
                var cls: Class<*>? = action.javaClass
                while (cls != null) {
                    for (field in cls.declaredFields) {
                        if (RemoteViews::class.java
                                .isAssignableFrom(field.type)
                        ) {
                            field.isAccessible = true
                            (runCatching { field.get(action) }
                                .getOrNull() as? RemoteViews)
                                ?.let { collect(it) }
                        }
                    }
                    cls = cls.superclass
                }
                val method = fieldValue(action, "mMethodName")
                    as? String
                val rawValue = fieldValue(action, "mValue")
                // Round 516 action dump proved percent is
                // rendered text, not actions. Round 530 drops
                // the per-action log: it fired on every push
                // and cost battery/performance for no signal.
                if (method == "setVisibility") {
                    visibility[
                        fieldValue(action, "mViewId").toString()
                    ] = rawValue.toString()
                }
                if (method == null) continue
                val value = (rawValue as? CharSequence)
                    ?.toString()?.trim()
                if (value.isNullOrEmpty()) continue
                if (method == "setText" ||
                    method == "setContentDescription"
                ) {
                    texts.add(value)
                }
            }
        }
        runCatching { collect(remoteViews) }
            .onFailure { error ->
                Log.w(TAG, "Battery widget text extraction failed", error)
            }
        if (visibility.isNotEmpty()) {
            lastVisibilitySignature = visibility.entries
                .joinToString(",") { it.key + "=" + it.value }
        }
        return texts
    }
}
