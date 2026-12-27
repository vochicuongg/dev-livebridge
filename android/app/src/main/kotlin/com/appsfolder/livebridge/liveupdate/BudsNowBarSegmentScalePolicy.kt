package com.kakao.taxi.liveupdate

/**
 * Round 631: the Buds noise segment is one 330x84dp design
 * (bitmap + vector circle layer + weighted tap areas, so
 * 2/3/4 buttons all share it). Portrait main-screen cards
 * are ~330dp inside and keep that size untouched.
 *
 * Two hosts break the design size:
 * - Landscape shade caps the card height (~58-60dp for the
 *   segment), so a 330dp-wide segment is squashed into wide
 *   ovals; the landscape heads-up card also blows the
 *   buttons up. A 240dp segment is 61dp tall at the design
 *   aspect, fits the cap, and stays round.
 * - The Flip cover screen card is narrower than the design
 *   and the host crops the segment sides (Tat circle flat
 *   on the left, ANC label cut on the right). Pixel
 *   measurement of the owner's cover screenshot puts the
 *   segment ~17% wider than the card content column, so
 *   272dp (0.82x, 69dp tall) fits with margin.
 *
 * The cover display is near-square (748x720) while the main
 * display is long in both orientations, so aspect ratio
 * alone separates them; no model table is guessed.
 */
internal object BudsNowBarSegmentScalePolicy {
    const val PORTRAIT_WIDTH_DP = 330f
    const val LANDSCAPE_WIDTH_DP = 240f
    const val COVER_WIDTH_DP = 272f
    private const val DESIGN_HEIGHT_DP = 84f

    enum class Surface { PORTRAIT, LANDSCAPE, COVER }

    /**
     * [onDisplays] are the real sizes of displays currently
     * ON. Folded, the Flip main panel is off and only the
     * near-square cover panel is on; the default display
     * alone can still report the main panel, so every ON
     * display is considered.
     */
    fun surfaceForOnDisplays(
        onDisplays: List<Pair<Int, Int>>
    ): Surface {
        val surfaces = onDisplays.map { (w, h) -> surface(w, h) }
        return when {
            Surface.COVER in surfaces -> Surface.COVER
            Surface.LANDSCAPE in surfaces -> Surface.LANDSCAPE
            else -> Surface.PORTRAIT
        }
    }

    fun surface(displayWidthPx: Int, displayHeightPx: Int): Surface {
        if (displayWidthPx <= 0 || displayHeightPx <= 0) {
            return Surface.PORTRAIT
        }
        val longSide = maxOf(displayWidthPx, displayHeightPx)
        val shortSide = minOf(displayWidthPx, displayHeightPx)
        // Near-square panel: Flip cover screen. The main
        // panel is ~2.4:1, tablets stay above 1.25:1.
        if (longSide.toFloat() / shortSide.toFloat() < 1.25f) {
            return Surface.COVER
        }
        return if (displayWidthPx > displayHeightPx) {
            Surface.LANDSCAPE
        } else {
            Surface.PORTRAIT
        }
    }

    fun widthDp(surface: Surface): Float = when (surface) {
        Surface.PORTRAIT -> PORTRAIT_WIDTH_DP
        Surface.LANDSCAPE -> LANDSCAPE_WIDTH_DP
        Surface.COVER -> COVER_WIDTH_DP
    }

    /** Height at the exact 330:84 design aspect. */
    fun heightDp(surface: Surface): Float =
        widthDp(surface) * DESIGN_HEIGHT_DP / PORTRAIT_WIDTH_DP
}
