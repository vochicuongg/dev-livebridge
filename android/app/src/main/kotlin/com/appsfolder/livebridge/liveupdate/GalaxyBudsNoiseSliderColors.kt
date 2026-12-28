package com.kakao.taxi.liveupdate

/**
 * Round 648: Galaxy Buds noise-slider colours for the Now
 * Bar card. Dark Mode keeps the established palette exactly
 * (inactive #3E3E3E circles/track, near-white labels and
 * icons, blue selection). Light Mode previously reused that
 * dark palette on a pale card: inactive buttons turned
 * near-black and their labels stayed white, so Tắt / Xuyên
 * âm / Thích ứng were unreadable. Light cards therefore use
 * a pale inactive circle/track with dark labels/icons;
 * the selected blue button and white selected icon are the
 * same in both themes. The Samsung lock/shade card is
 * translucent, so a bright wallpaper can make that card
 * pale even in Dark Mode; unselected near-white labels
 * therefore carry a thin dark halo in the bitmap. On a
 * genuinely dark card the halo is effectively invisible,
 * and it fades out as the blue selection arrives. The
 * vector circle/track layer reads
 * the matching @color/buds_noise_inactive resource
 * (values = light, values-night = dark), so settled and
 * host-animated AVD states cannot drift from this palette.
 */
internal object GalaxyBudsNoiseSliderColors {
    const val SELECTED = 0xFF387AFF.toInt()
    const val DARK_INACTIVE = 0xFF3E3E3E.toInt()
    const val LIGHT_INACTIVE = 0xFFDDE3EA.toInt()
    const val DARK_LABEL = 0xFFFAFAFF.toInt()
    const val DARK_LABEL_HALO = 0xB3141820.toInt()
    const val LIGHT_LABEL = 0xFF343A42.toInt()
    const val DARK_ICON = 0xFFFFFFFF.toInt()
    const val LIGHT_ICON = 0xFF343A42.toInt()
    const val SELECTED_ICON = 0xFFFFFFFF.toInt()

    fun inactive(nightMode: Boolean): Int =
        if (nightMode) DARK_INACTIVE else LIGHT_INACTIVE

    fun label(nightMode: Boolean): Int =
        if (nightMode) DARK_LABEL else LIGHT_LABEL

    /**
     * Dark outline behind an unselected Dark Mode label.
     * Light Mode labels are already dark on the pale card,
     * and the selected blue label needs no halo, so both
     * return transparent.
     */
    fun labelHalo(
        nightMode: Boolean,
        selectionWeight: Float
    ): Int {
        if (!nightMode) return 0
        val alpha = ((DARK_LABEL_HALO ushr 24) *
            (1f - selectionWeight.coerceIn(0f, 1f))).toInt()
        return (alpha shl 24) or
            (DARK_LABEL_HALO and 0x00FFFFFF)
    }

    fun icon(nightMode: Boolean, selectionWeight: Float): Int =
        lerpColor(
            if (nightMode) DARK_ICON else LIGHT_ICON,
            SELECTED_ICON,
            selectionWeight
        )

    fun lerpColor(from: Int, to: Int, fraction: Float): Int {
        val f = fraction.coerceIn(0f, 1f)
        fun channel(shift: Int): Int {
            val a = (from shr shift) and 0xFF
            val b = (to shr shift) and 0xFF
            return (a + (b - a) * f).toInt().coerceIn(0, 255)
        }
        return (channel(24) shl 24) or (channel(16) shl 16) or
            (channel(8) shl 8) or channel(0)
    }
}
