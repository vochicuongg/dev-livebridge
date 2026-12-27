package com.kakao.taxi.liveupdate

/**
 * Round 632: only the two hosts that broke the segment
 * are scaled. Portrait main-screen lock / standby /
 * shade keep the pre-landscape form exactly:
 * match_parent width and wrap_content height (the
 * 330dp cap from Rounds 628/631 changed all three).
 *
 * - Landscape shade caps the card height (~58-60dp for
 *   the segment), so the portrait segment squashed into
 *   wide ovals and the heads-up buttons blew up. A
 *   240dp segment is 61dp tall at the design aspect,
 *   fits the cap, and stays round (owner-confirmed).
 * - The Flip cover shade fits a 272dp segment
 *   (owner-confirmed), but its lock pill still showed
 *   cropped label text: folded, the cover panel can be
 *   DOZE rather than ON, so an ON-only scan fell back
 *   to the portrait form for the lock pill while the
 *   unlocked shade got the cover form.
 *
 * Surface choice therefore reads every display state
 * and never lets a secondary cover panel shrink the
 * main screen: a long panel that is ON wins over a
 * near-square panel that is also ON (Round 631 gave
 * the cover priority and shrank the main screen).
 * The cover form applies only when no long panel is
 * ON, including cover DOZE for the lock pill; a long
 * panel in DOZE with the cover off is main-screen AOD
 * and keeps the portrait form.
 *
 * The cover display is near-square (748x720) while the
 * main display is long in both orientations, so aspect
 * ratio alone separates them; no model table is guessed.
 */
internal object BudsNowBarSegmentScalePolicy {
    const val LANDSCAPE_WIDTH_DP = 240f
    const val COVER_WIDTH_DP = 272f
    private const val DESIGN_WIDTH_DP = 330f
    private const val DESIGN_HEIGHT_DP = 84f

    enum class Surface { PORTRAIT, LANDSCAPE, COVER }

    enum class DisplayState { ON, DOZE, OFF, OTHER }

    data class DisplayReading(
        val widthPx: Int,
        val heightPx: Int,
        val state: DisplayState,
        val isDefault: Boolean = false
    )

    fun surfaceForDisplays(
        displays: List<DisplayReading>
    ): Surface {
        val valid = displays.filter {
            it.widthPx > 0 && it.heightPx > 0 &&
                it.state != DisplayState.OFF &&
                it.state != DisplayState.OTHER
        }
        val on = valid.filter { it.state == DisplayState.ON }
        // Main panel actually in use: it wins even if a
        // near-square secondary panel also reports ON.
        on.firstOrNull { it.isDefault && !it.isCoverPanel() }
            ?.let { return it.orientation() }
        on.firstOrNull { !it.isCoverPanel() }
            ?.let { return it.orientation() }
        // Folded and awake on the cover panel.
        if (on.any { it.isCoverPanel() }) return Surface.COVER
        val doze = valid.filter { it.state == DisplayState.DOZE }
        // Main-screen AOD: long panel dozing, cover off.
        doze.firstOrNull { it.isDefault && !it.isCoverPanel() }
            ?.let { return it.orientation() }
        doze.firstOrNull { !it.isCoverPanel() }
            ?.let { return it.orientation() }
        // Folded lock pill / cover AOD: cover panel dozing.
        if (doze.any { it.isCoverPanel() }) return Surface.COVER
        return Surface.PORTRAIT
    }

    fun surface(displayWidthPx: Int, displayHeightPx: Int): Surface =
        surfaceForDisplays(
            listOf(
                DisplayReading(
                    displayWidthPx,
                    displayHeightPx,
                    DisplayState.ON
                )
            )
        )

    private fun DisplayReading.isCoverPanel(): Boolean {
        val longSide = maxOf(widthPx, heightPx)
        val shortSide = minOf(widthPx, heightPx)
        // Near-square panel: Flip cover screen. The main
        // panel is ~2.4:1, tablets stay above 1.25:1.
        return longSide.toFloat() / shortSide.toFloat() < 1.25f
    }

    private fun DisplayReading.orientation(): Surface =
        if (widthPx > heightPx) Surface.LANDSCAPE
        else Surface.PORTRAIT

    /**
     * Fixed segment width for scaled surfaces, or null
     * for portrait main, which must stay match_parent
     * exactly as before the landscape rounds.
     */
    fun widthDp(surface: Surface): Float? = when (surface) {
        Surface.PORTRAIT -> null
        Surface.LANDSCAPE -> LANDSCAPE_WIDTH_DP
        Surface.COVER -> COVER_WIDTH_DP
    }

    /** Aspect height for scaled surfaces; null = wrap. */
    fun heightDp(surface: Surface): Float? =
        widthDp(surface)?.let {
            it * DESIGN_HEIGHT_DP / DESIGN_WIDTH_DP
        }
}
