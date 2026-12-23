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
        val bodyInsetDp: Float = 0f
    )

    /**
     * Round 443: card subtitle shrinks to fit one line
     * instead of losing its head under Samsung's
     * secondary-container clip. 13sp is the standard
     * content size; long device names scale down to a
     * 9sp floor, then ellipsize at the end only.
     */
    fun subtitleTextSizeSp(
        text: String,
        availableWidthDp: Float
    ): Float {
        if (text.isEmpty() || availableWidthDp <= 0f) return 13f
        // Average glyph advance for the Samsung UI font
        // at this size, with headroom for wide capitals.
        val estimatedWidthAt13 = text.length * 13f * 0.54f
        if (estimatedWidthAt13 <= availableWidthDp) return 13f
        return (13f * availableWidthDp / estimatedWidthAt13)
            .coerceIn(9f, 13f)
    }

    /**
     * Round 452: lock-pill subtitle shrinks to fit the
     * real text column instead of ellipsizing. 11sp is
     * the pill content size under the 15sp title; long
     * names scale to a 7.5sp floor (Round 451's 8.5sp
     * floor still truncated on device).
     */
    fun pillSubtitleTextSizeSp(
        text: String,
        availableWidthDp: Float
    ): Float {
        if (text.isEmpty() || availableWidthDp <= 0f) return 11f
        val estimatedWidthAt11 = text.length * 11f * 0.54f
        if (estimatedWidthAt11 <= availableWidthDp) return 11f
        return (11f * availableWidthDp / estimatedWidthAt11)
            .coerceIn(7.5f, 11f)
    }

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
                name = "standard-head-chronometer-sdk$sdkInt",
                structuralExpandedSlot = true,
                // Round 442: body carries the device
                // subtitle line itself (Samsung omits
                // its secondary line at chronometer
                // position 2); clearance is the gap
                // from that line to the first row.
                rowClearanceDp = (10f + fontExtra).coerceAtMost(24f),
                fixedHead = false,
                titleHeightDp = titleHeight,
                subtitleHeightDp = subtitleHeight,
                contentHorizontalPaddingDp = 0f,
                subtitleStartMarginDp = 0f,
                bodyInsetDp = 16f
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
