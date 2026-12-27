package com.kakao.taxi.liveupdate

import java.util.Base64

/**
 * Round 638: per-pair custom Now Bar colour for Tai nghe
 * khác. Unlike Galaxy Watch/Fit there is no official colour
 * catalog to restrict the owner to — every other-brand line
 * is different — so any opaque colour from the HSV/hex
 * picker is a valid choice.
 *
 * Cường's shared icon PNG is a #FFFFFF silhouette with
 * transparent details. On a light custom disc that white
 * sinks into the background, so the icon flips to black
 * (same silhouette, same transparent details showing the
 * disc colour through) once white no longer contrasts
 * enough. The switch is the WCAG 3:1 large-graphic contrast
 * point: white contrast = 1.05 / (luminance + 0.05), which
 * drops below 3:1 above relative luminance 0.30. That keeps
 * the white icon on the default blue #2E7CF6 (contrast
 * ~3.9:1, the Samsung disc look) and on the low-battery red,
 * and turns it black on white/cream/light-yellow discs
 * where #FFFFFF would disappear.
 */
internal object OtherHeadphonesTheme {
    const val DEFAULT_BLUE = 0xFF2E7CF6.toInt()

    private const val BLACK_ICON_LUMINANCE_THRESHOLD = 0.30

    /** True when [backgroundArgb] would sink a #FFFFFF icon. */
    fun useBlackIcon(backgroundArgb: Int): Boolean =
        GalaxyWatchTheme.relativeLuminance(backgroundArgb) >
            BLACK_ICON_LUMINANCE_THRESHOLD

    /**
     * Storage codec for the per-pair colour map. Capsule keys
     * carry the Bluetooth name, which may itself contain ';'
     * or '=', so the key is Base64-url encoded before it
     * joins the "key=color;key=color" entry list.
     */
    fun encodeEntries(colors: Map<String, Int>): String =
        colors.entries.joinToString(";") { (key, color) ->
            val encodedKey = Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(key.toByteArray(Charsets.UTF_8))
            "$encodedKey=${color or 0xFF000000.toInt()}"
        }

    fun decodeEntries(raw: String?): Map<String, Int> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split(';').mapNotNull { entry ->
            val parts = entry.split('=', limit = 2)
            val color = parts.getOrNull(1)?.toIntOrNull()
            val key = parts.getOrNull(0)?.let { encoded ->
                runCatching {
                    String(
                        Base64.getUrlDecoder().decode(encoded),
                        Charsets.UTF_8
                    )
                }.getOrNull()
            }
            if (key.isNullOrEmpty() || color == null) {
                null
            } else {
                key to (color or 0xFF000000.toInt())
            }
        }.toMap()
    }
}
