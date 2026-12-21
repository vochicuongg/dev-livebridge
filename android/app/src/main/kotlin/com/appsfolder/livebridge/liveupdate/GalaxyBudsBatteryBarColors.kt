package com.kakao.taxi.liveupdate

/**
 * Round 351: Buds battery-bar colours, shared by the Now Bar
 * rows and mirrored in Galaxy Buds home. A part that is
 * really charging keeps the established blue; a part that is
 * not charging is white. Round 356 brightens the neutral
 * grey track after the old slate looked submerged on the
 * dark card, while keeping both fills distinct in either
 * card theme.
 */
internal object GalaxyBudsBatteryBarColors {
    const val CHARGING_FILL = 0xFF2E7CF6.toInt()
    const val NOT_CHARGING_FILL = 0xFFFFFFFF.toInt()

    // Dark card: mid neutral grey, clearly lifted from the
    // card but still darker than the white fill.
    const val DARK_TRACK = 0xFF7A828F.toInt()

    // Light card: a step darker so the track and the white
    // fill both remain readable against the pale card.
    const val LIGHT_TRACK = 0xFF6B7280.toInt()

    fun fillColor(charging: Boolean): Int =
        if (charging) CHARGING_FILL else NOT_CHARGING_FILL

    fun trackColor(nightMode: Boolean): Int =
        if (nightMode) DARK_TRACK else LIGHT_TRACK
}
