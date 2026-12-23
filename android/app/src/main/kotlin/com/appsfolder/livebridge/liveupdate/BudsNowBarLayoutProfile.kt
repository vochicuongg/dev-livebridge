package com.kakao.taxi.liveupdate

import kotlin.math.ceil

/**
 * Round 437: structural pill/card separation.
 *
 * Android 15 / One UI 7 and every later release (One UI
 * 9 and future included by lower bound) route the Buds
 * body to Samsung's expandedRemoteView slot, which
 * SystemUI inflates only for the tapped-open card. The
 * collapsed pill therefore contains only Samsung's
 * standard title/content layout — the same baseline and
 * padding as media, maps and charging cards — and no
 * body row exists there to peek out ("thừa chân") at
 * any font scale, on Flip5 or any other interface.
 *
 * The expanded card replicates Samsung's standard head
 * metrics (REA ongoing_normal_view, One UI 8): 44dp
 * icon at 14dp margins, title 14sp, content 13sp 2dp
 * below it, body 10dp below the content, 16dp end
 * margin. Pre-Android-15 builds keep the legacy
 * chronometer route with fixed head boxes and deep
 * clearance as the guard.
 */
internal object BudsNowBarLayoutProfile {
    data class Profile(
        val name: String,
        val structuralExpandedSlot: Boolean,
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
        val titleHeight = maxOf(19f, ceil((18f * scale).toDouble()).toFloat())
        val subtitleHeight = maxOf(16f, ceil((15f * scale).toDouble()).toFloat())

        if (sdkInt >= 35) {
            return Profile(
                name = "standard-expanded-slot-sdk$sdkInt",
                structuralExpandedSlot = true,
                // Standard body gap under the content line;
                // no clip clearance is needed because the
                // body is not in the collapsed pill at all.
                rowClearanceDp = 10f,
                fixedHead = false,
                titleHeightDp = titleHeight,
                subtitleHeightDp = subtitleHeight
            )
        }

        val fontExtra = ceil(((scale - 1f).coerceAtLeast(0f) * 27f).toDouble())
            .toFloat()
        return Profile(
            name = "legacy-chronometer-sdk$sdkInt",
            structuralExpandedSlot = false,
            rowClearanceDp = (24f + fontExtra).coerceAtMost(36f),
            fixedHead = true,
            titleHeightDp = titleHeight,
            subtitleHeightDp = subtitleHeight
        )
    }
}
