package com.kakao.taxi.liveupdate

import kotlin.math.ceil

/**
 * Round 473: Round 434 is the settled Buds Now Bar form.
 * Its only defect was the lock-screen pill "foot": Samsung
 * clips the expanded RemoteViews to form the pill, and on
 * some One UI 8+ interfaces that clip sits deeper, letting
 * the top of the first battery row peek out under the
 * title/subtitle.
 *
 * One UI 8 and later are treated as one interface family:
 * no per-model exception. Every Samsung One UI 8+ device
 * gets the same deterministic head (fixed title/subtitle
 * line boxes, no font padding) and the same deeper
 * clearance before the first battery row, scaled with the
 * user's font scale. Everything else stays exactly as
 * Round 434: battery rows, slider, golden buttons, EQ.
 */
internal object BudsNowBarLayoutProfile {
    data class Profile(
        val fixedHead: Boolean,
        val rowClearanceDp: Float,
        val titleHeightDp: Float,
        val subtitleHeightDp: Float
    )

    fun resolve(
        manufacturer: String?,
        brand: String?,
        sdkInt: Int,
        oneUiVersion: Int?,
        fontScale: Float
    ): Profile {
        val scale = fontScale.takeIf { it > 0f } ?: 1f
        val samsung = listOf(manufacturer, brand).any {
            it?.contains("samsung", ignoreCase = true) == true
        }
        val oneUiMajor = oneUiVersion?.div(10_000)
        // One UI 8+; when Samsung hides the One UI version,
        // Android 16 (SDK 36) is the One UI 8 baseline. A
        // lower bound, so One UI 9/10/future stay covered.
        val oneUi8Plus = samsung &&
            ((oneUiMajor ?: 0) >= 8 ||
                (oneUiMajor == null && sdkInt >= 36))
        if (!oneUi8Plus) {
            // Pre-One UI 8 keeps the exact Round 434 head.
            return Profile(
                fixedHead = false,
                rowClearanceDp = 14f,
                titleHeightDp = 0f,
                subtitleHeightDp = 0f
            )
        }
        val fontExtra = ceil(
            ((scale - 1f).coerceAtLeast(0f) * 27f).toDouble()
        ).toFloat()
        return Profile(
            fixedHead = true,
            // 22dp covers the photographed row peek plus
            // build/font variance; the first row (or its
            // spacer) starts below the deepest clip.
            rowClearanceDp = (22f + fontExtra).coerceAtMost(36f),
            titleHeightDp = maxOf(
                19f, ceil((18f * scale).toDouble()).toFloat()
            ),
            subtitleHeightDp = maxOf(
                16f, ceil((15f * scale).toDouble()).toFloat()
            )
        )
    }
}
