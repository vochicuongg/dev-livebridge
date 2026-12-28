package com.kakao.taxi.liveupdate

/**
 * Round 351: Buds battery-bar colours, shared by the Now Bar
 * rows and mirrored in Galaxy Buds home. A part that is
 * really charging keeps the established blue. Round 645: a
 * part at ≤20% and not charging fills red (owner) — the
 * battery tube only; the Buds Now Bar pill colour is
 * unchanged. Round 648 fixes Light Mode: the old white
 * not-charging fill vanished on the pale card, so light
 * cards use the primary dark fill over a pale track. Dark
 * cards keep the established white fill and Round 356
 * neutral-grey track exactly. Round 651 darkens only the
 * unlocked Light standby/shade track: the Round 648 track
 * was so pale that the remaining battery frame nearly
 * vanished into the translucent card. Locked cards use
 * the dark-card palette, so the lock pill is unchanged.
 */
internal object GalaxyBudsBatteryBarColors {
    const val CHARGING_FILL = 0xFF2E7CF6.toInt()
    const val NOT_CHARGING_FILL = 0xFFFFFFFF.toInt()
    const val LIGHT_NOT_CHARGING_FILL = 0xFF1A1C20.toInt()
    const val LOW_BATTERY_FILL = 0xFFE53935.toInt()
    const val LOW_BATTERY_THRESHOLD_PERCENT = 20

    // Dark card: mid neutral grey, clearly lifted from the
    // card but still darker than the white fill.
    const val DARK_TRACK = 0xFF7A828F.toInt()

    // Light card: mid-light grey track behind the dark
    // fill. Round 651: darker than Round 648's #D7DCE3 so
    // the unfilled frame stays visible on the translucent
    // standby/shade card without looking like filled level.
    const val LIGHT_TRACK = 0xFFA9B4C1.toInt()

    fun fillColor(
        charging: Boolean,
        level: Int? = null,
        nightMode: Boolean = true
    ): Int =
        when {
            charging -> CHARGING_FILL
            level != null &&
                level <= LOW_BATTERY_THRESHOLD_PERCENT ->
                LOW_BATTERY_FILL
            nightMode -> NOT_CHARGING_FILL
            else -> LIGHT_NOT_CHARGING_FILL
        }

    fun trackColor(nightMode: Boolean): Int =
        if (nightMode) DARK_TRACK else LIGHT_TRACK
}
