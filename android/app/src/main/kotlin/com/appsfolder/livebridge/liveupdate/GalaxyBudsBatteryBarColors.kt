package com.kakao.taxi.liveupdate

/**
 * Round 351: Buds battery-bar colours, shared by the Now Bar
 * rows and mirrored in Galaxy Buds home. A part that is
 * really charging keeps the established blue; a part that is
 * not charging is white. The track stays contrasting in both
 * card themes so the white fill remains visible on a light
 * card without changing the fill colour itself.
 */
internal object GalaxyBudsBatteryBarColors {
    const val CHARGING_FILL = 0xFF2E7CF6.toInt()
    const val NOT_CHARGING_FILL = 0xFFFFFFFF.toInt()

    // Dark card: muted slate track behind white/blue fill.
    const val DARK_TRACK = 0xFF343A44.toInt()

    // Light card: blue-grey track, dark enough for the white
    // fill to read as a filled bar instead of disappearing.
    const val LIGHT_TRACK = 0xFFB9C4D3.toInt()

    fun fillColor(charging: Boolean): Int =
        if (charging) CHARGING_FILL else NOT_CHARGING_FILL

    fun trackColor(nightMode: Boolean): Int =
        if (nightMode) DARK_TRACK else LIGHT_TRACK
}
