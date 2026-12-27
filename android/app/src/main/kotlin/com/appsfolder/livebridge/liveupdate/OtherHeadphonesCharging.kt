package com.kakao.taxi.liveupdate

import java.util.Locale

/**
 * Round 645: charging bolt + low-battery red for Tai nghe
 * khác, mirroring the Galaxy Buds Now Bar features the
 * owner asked to carry over. The Bluetooth stack reports
 * only a percent for other brands — no charging flag — so
 * the bolt is shown only on real evidence, never invented:
 *
 * 1. The Samsung Battery widget entry for this pair (when
 *    the widget is bound and lists it) carries the bolt
 *    node between label and percent, the same direct
 *    signal Round 534 proved for Watch/Fit.
 * 2. The stack percent rises while the pair stays
 *    continuously connected and observed. A percent cannot
 *    rise while discharging, so a rise inside the
 *    observation window is charging evidence; a rise after
 *    a long gap (charged in the case, reconnected) is not.
 *
 * A percent drop, an explicit widget entry without the
 * bolt, or evidence expiry clears the bolt. Low battery
 * is ≤20% (owner, Round 645); charging keeps the default
 * blue with the bolt, like Watch/Fit where the charging
 * colour wins over the low-battery red.
 */
internal object OtherHeadphonesCharging {
    const val LOW_BATTERY_THRESHOLD_PERCENT = 20

    // A rise only proves charging when the previous level
    // was seen recently enough that the pair cannot have
    // been charged in its case in between.
    const val RISE_WINDOW_MS = 15L * 60L * 1000L

    // Rising-percent evidence holds the bolt for a while
    // (coarse 10-point steps rise slowly), then expires so
    // an unplugged pair does not keep a stale bolt. A
    // further rise or a widget bolt renews it.
    const val EVIDENCE_MS = 45L * 60L * 1000L

    fun isLowBattery(level: Int?, charging: Boolean): Boolean =
        level != null && !charging &&
            level <= LOW_BATTERY_THRESHOLD_PERCENT

    fun keyFor(name: String?, address: String): String =
        name?.trim()?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotEmpty() } ?: address

    private data class State(
        val lastLevel: Int?,
        val lastSeenMs: Long,
        val evidenceUntilMs: Long
    )

    private val states = mutableMapOf<String, State>()

    /**
     * Observe one scan reading for a pair and return
     * whether the charging bolt should show now.
     * [widgetCharging] is the Samsung Battery widget's
     * direct bolt state for this pair, or null when the
     * widget is unbound / does not list it.
     */
    @Synchronized
    fun observe(
        key: String,
        level: Int?,
        nowMs: Long,
        widgetCharging: Boolean?
    ): Boolean {
        val previous = states[key]
        var evidenceUntilMs = previous?.evidenceUntilMs ?: 0L
        when (widgetCharging) {
            true -> evidenceUntilMs = nowMs + EVIDENCE_MS
            // Explicit widget entry, no bolt: not charging,
            // whatever an earlier rise suggested.
            false -> evidenceUntilMs = 0L
            null -> Unit
        }
        if (level != null && previous?.lastLevel != null) {
            val gapMs = nowMs - previous.lastSeenMs
            when {
                level > previous.lastLevel &&
                    gapMs in 0..RISE_WINDOW_MS ->
                    evidenceUntilMs = nowMs + EVIDENCE_MS
                level < previous.lastLevel ->
                    evidenceUntilMs = 0L
            }
        }
        states[key] = State(
            lastLevel = level ?: previous?.lastLevel,
            lastSeenMs = nowMs,
            evidenceUntilMs = evidenceUntilMs
        )
        // Prune pairs not seen for a day so the map stays
        // bounded by the pairs actually in use.
        states.entries.removeAll {
            nowMs - it.value.lastSeenMs > 24L * 60L * 60L * 1000L
        }
        return level != null && nowMs < evidenceUntilMs
    }

    @Synchronized
    fun resetForTest() {
        states.clear()
    }
}
