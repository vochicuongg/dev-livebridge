package com.kakao.taxi.liveupdate

import kotlin.math.ceil

/**
 * Round 435/436: Samsung clips the expanded Buds RemoteViews to
 * form the lock-screen Now Bar pill. That clip depth is not
 * identical across One UI builds, display sizes and font
 * scales: the owner's Flip5 is correct with the historical
 * 14dp clearance before the first battery row, while another
 * Samsung interface lets the top of that row peek out under
 * the title/subtitle ("thừa chân").
 *
 * Keep the proven Flip5 profile byte-for-byte at default font
 * scale. Other Samsung interfaces get a deeper, deterministic
 * head: fixed title/subtitle line boxes plus extra clearance,
 * scaled when the user enlarges fonts. The expanded card's
 * rows, slider and golden buttons do not change.
 */
internal object BudsNowBarLayoutProfile {
    data class Profile(
        val name: String,
        val rowClearanceDp: Float,
        val fixedHead: Boolean,
        val titleHeightDp: Float,
        val subtitleHeightDp: Float
    )

    fun resolve(
        manufacturer: String?,
        brand: String?,
        model: String?,
        device: String?,
        sdkInt: Int,
        oneUiVersion: Int?,
        fontScale: Float
    ): Profile {
        val scale = fontScale.takeIf { it > 0f } ?: 1f
        val fontExtra = ceil(((scale - 1f).coerceAtLeast(0f) * 27f).toDouble())
            .toFloat()
        val titleHeight = maxOf(19f, ceil((18f * scale).toDouble()).toFloat())
        val subtitleHeight = maxOf(16f, ceil((15f * scale).toDouble()).toFloat())

        if (isFlip5(model, device) && scale <= 1.01f) {
            return Profile(
                name = "flip5-proven",
                rowClearanceDp = 14f,
                fixedHead = false,
                titleHeightDp = titleHeight,
                subtitleHeightDp = subtitleHeight
            )
        }

        val samsung = listOf(manufacturer, brand).any {
            it?.contains("samsung", ignoreCase = true) == true
        }
        val oneUiMajor = oneUiVersion?.div(10_000)
        val baseClearance = when {
            // One UI 7 and every later One UI (9 included),
            // or Android 15+ when Samsung does not expose the
            // One UI version. Their lock-screen clip can sit
            // a few dp deeper than Flip5's; 22dp covers the
            // photographed row peek plus build/font variance
            // without touching the slider or battery rows.
            // A lower bound, not an enumerated list, so a
            // future One UI/Android release cannot fall out
            // of the profile and revive the row peek.
            samsung && ((oneUiMajor ?: 0) >= 7 || sdkInt >= 35) -> 22f
            samsung -> 24f
            else -> 22f
        }
        return Profile(
            name = when {
                samsung && oneUiMajor != null -> "samsung-oneui$oneUiMajor"
                samsung -> "samsung-sdk$sdkInt"
                else -> "generic-sdk$sdkInt"
            },
            rowClearanceDp = (baseClearance + fontExtra).coerceAtMost(36f),
            fixedHead = true,
            titleHeightDp = titleHeight,
            subtitleHeightDp = subtitleHeight
        )
    }

    internal fun isFlip5(model: String?, device: String?): Boolean {
        val normalizedModel = model.orEmpty().uppercase()
        val normalizedDevice = device.orEmpty().lowercase()
        return normalizedModel.startsWith("SM-F731") ||
            normalizedDevice == "b5q" ||
            normalizedModel.contains("GALAXY Z FLIP5") ||
            normalizedModel.contains("Z FLIP5")
    }
}
