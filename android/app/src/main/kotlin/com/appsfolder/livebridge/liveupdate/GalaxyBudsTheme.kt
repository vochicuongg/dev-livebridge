package com.kakao.taxi.liveupdate

import java.util.Base64

/**
 * Round 639: per-pair custom Now Bar colour for the Galaxy
 * Buds line only. Tai nghe khác keeps the default blue with
 * no custom colour. Any opaque colour from the HSV/hex
 * picker is valid for a Buds pair.
 *
 * Samsung's host does not recolour the supplied Buds glyph
 * to match the disc (Round 558 proved a white glyph sinks
 * into light discs), so a light custom colour flips the
 * glyph to black once white contrast drops below 3:1
 * (relative luminance above 0.30). Default blue keeps the
 * white glyph.
 */
internal object GalaxyBudsTheme {
    const val DEFAULT_BLUE = 0xFF2E7CF6.toInt()

    private const val BLACK_ICON_LUMINANCE_THRESHOLD = 0.30

    fun useBlackIcon(backgroundArgb: Int): Boolean =
        GalaxyWatchTheme.relativeLuminance(backgroundArgb) >
            BLACK_ICON_LUMINANCE_THRESHOLD

    /**
     * Capsule keys carry names/addresses that may contain
     * ';' or '=', so keys are Base64-url encoded in the
     * "key=color;key=color" entry list.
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
