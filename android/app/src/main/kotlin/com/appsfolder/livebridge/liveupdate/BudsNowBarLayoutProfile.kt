package com.kakao.taxi.liveupdate

import kotlin.math.ceil

/**
 * Round 439: standard head, proven body slot.
 *
 * Round 438 proved Samsung draws its standard
 * title/content head when the Buds body carries no
 * duplicate head, but expandedRemoteView alone does
 * not inflate as the tapped-open card body. Modern
 * builds (Android 15 / One UI 7+, One UI 9 and future
 * by lower bound) therefore keep the body headless and
 * ride chronometer position 2, below Samsung's
 * standard secondary line, with deep clearance so the
 * first battery row stays below the lock-screen pill
 * clip ("thừa chân") at any font scale. Legacy builds
 * keep the custom fixed head inside the body.
 */
internal object BudsNowBarLayoutProfile {
    data class Profile(
        val name: String,
        val structuralExpandedSlot: Boolean,
        val rowClearanceDp: Float,
        val fixedHead: Boolean,
        val titleHeightDp: Float,
        val subtitleHeightDp: Float,
        // Round 445: modern body geometry. Samsung adds
        // the chronometer body inside its secondary
        // container, whose start edge is the title start.
        // The subtitle therefore sits at that edge with
        // zero parent padding and zero margin; battery
        // rows and the slider carry the 16dp inset
        // themselves. A negative subtitle margin into
        // parent padding is clipped by clipToPadding
        // (Round 444 lost "Gal" of "Galaxy").
        val contentHorizontalPaddingDp: Float = 0f,
        val subtitleStartMarginDp: Float = 0f,
        val bodyInsetDp: Float = 0f,
        // Round 467: measured against the Muse pill
        // icon disc (red lines in owner shots), the
        // whole Buds Title/Subtitle block sat high:
        // Title top above the disc top, Subtitle
        // baseline above the disc bottom. Lower the
        // block by 7dp — subtitle margin here, Title
        // baseline in the reparser — and take the
        // same 7dp out of row clearance so battery
        // rows, slider and card depth do not move
        // and no thừa chân returns.
        val subtitleTopMarginDp: Float = 0f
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
            val fontExtra = ceil(
                ((scale - 1f).coerceAtLeast(0f) * 27f).toDouble()
            ).toFloat()
            return Profile(
                name = "expanded-slot-standard-head-sdk$sdkInt",
                structuralExpandedSlot = true,
                // Round 442: body carries the device
                // subtitle line itself (Samsung omits
                // its secondary line at chronometer
                // position 2); clearance is the gap
                // from that line to the first row.
                rowClearanceDp = (15f + fontExtra).coerceAtMost(29f),
                fixedHead = false,
                titleHeightDp = titleHeight,
                subtitleHeightDp = subtitleHeight,
                contentHorizontalPaddingDp = 0f,
                subtitleStartMarginDp = 0f,
                bodyInsetDp = 16f,
                subtitleTopMarginDp = 7f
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
