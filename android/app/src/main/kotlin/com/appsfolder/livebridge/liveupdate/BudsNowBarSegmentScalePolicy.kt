package com.kakao.taxi.liveupdate

/**
 * Round 632: landscape and cover hosts are scaled.
 * Portrait main-screen lock / standby / shade originally
 * kept match_parent width and wrap_content height (the
 * 330dp cap from Rounds 628/631 changed all three).
 * Round 648: a wider portrait phone (Buds4 screenshot)
 * stretched that match_parent segment past the host
 * height cap again and the buttons turned into wide
 * ovals. Portrait therefore caps at the ~264dp width the
 * owner-confirmed shade form already had (60.8dp tall,
 * inside the cap); narrower screens shrink below it from
 * their screen width instead of overflowing. The segment
 * stays centred and every layer shares the same bounds,
 * so circles, glyphs, labels and tap areas stay aligned
 * for 2/3/4 buttons. Round 649: that 264dp form is
 * confirmed good in the unlocked shade, but the lock
 * card body is narrower and Samsung clipped both outer
 * circles there, so only the locked portrait form caps
 * at 248dp; unlocked geometry is unchanged.
 *
 * - Landscape shade caps the card height (~58-60dp for
 *   the segment), so the portrait segment squashed into
 *   wide ovals and the heads-up buttons blew up. A
 *   240dp segment stays round (owner-confirmed scale).
 * - The Flip cover shade fits a scaled segment
 *   (owner-confirmed), but its lock pill still cropped
 *   the ANC label at 272dp in Round 632, so the cover
 *   form is 260dp: the label right edge moves ~6dp
 *   inside the lock card, circles unchanged in shape.
 *
 * Round 633 trimmed the 84dp design canvas to 79dp,
 * but the owner still measured a slight oval outside
 * landscape (portrait shade circle 107x104px): at the
 * ~263dp portrait segment width the 79dp canvas is
 * ~63dp tall and the host still caps it near 61dp.
 * Round 634 trims the canvas to 330x76dp -- same
 * width, same 48dp circles at the same horizontal
 * centres, circle centre/labels shifted up 3dp -- so
 * portrait is ~60.6dp tall and cover ~59.9dp, inside
 * the cap instead of being compressed by it.
 * Landscape stays round; its 240dp width is unchanged
 * and the circle diameter is unchanged on every
 * surface because only the canvas foot/top trim.
 *
 * Surface choice reads every display state. Open, the
 * long main panel is the default display ON and wins
 * even if the cover also reports ON (Round 631 gave
 * the cover priority and shrank the main screen).
 * Folded, the cover panel ON wins over a main panel
 * still reporting ON/DOZE as a non-default display,
 * which otherwise kept the portrait form on the cover
 * lock pill and cropped its label. With nothing ON, a
 * dozing cover panel is the folded lock pill/AOD; a
 * dozing long panel alone is main-screen AOD.
 *
 * The cover display is near-square (748x720) while the
 * main display is long in both orientations, so aspect
 * ratio alone separates them; no model table is guessed.
 */
internal object BudsNowBarSegmentScalePolicy {
    const val LANDSCAPE_WIDTH_DP = 240f
    const val COVER_WIDTH_DP = 260f
    const val PORTRAIT_MAX_WIDTH_DP = 264f
    const val PORTRAIT_LOCKED_MAX_WIDTH_DP = 248f
    private const val PORTRAIT_MIN_WIDTH_DP = 220f
    // Card margins plus the 58dp + 16dp content padding
    // around the segment on a portrait phone.
    private const val PORTRAIT_CHROME_DP = 96f
    private const val DESIGN_WIDTH_DP = 330f
    private const val DESIGN_HEIGHT_DP = 76f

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
        // Open: the default long panel ON is in use, even
        // if the cover panel also reports ON.
        on.firstOrNull { it.isDefault && !it.isCoverPanel() }
            ?.let { return it.orientation() }
        // Folded: cover ON wins over a main panel still
        // reporting ON as a non-default display.
        if (on.any { it.isCoverPanel() }) return Surface.COVER
        on.firstOrNull { !it.isCoverPanel() }
            ?.let { return it.orientation() }
        val doze = valid.filter { it.state == DisplayState.DOZE }
        // Folded lock pill / cover AOD: cover panel dozing
        // (the main panel may also report DOZE folded).
        if (doze.any { it.isCoverPanel() }) return Surface.COVER
        // Main-screen AOD: long panel dozing, cover off.
        doze.firstOrNull { !it.isCoverPanel() }
            ?.let { return it.orientation() }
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
     * Fixed segment width for every surface. Portrait is
     * capped at [PORTRAIT_MAX_WIDTH_DP] so a wide phone
     * cannot stretch the segment into the host height cap
     * and squash the circles; a narrow phone gets its
     * available width instead of an overflowing cap.
     */
    fun widthDp(
        surface: Surface,
        screenWidthDp: Int = 0,
        locked: Boolean = false
    ): Float = when (surface) {
        Surface.PORTRAIT -> {
            val maxWidth = if (locked) {
                PORTRAIT_LOCKED_MAX_WIDTH_DP
            } else {
                PORTRAIT_MAX_WIDTH_DP
            }
            if (screenWidthDp > 0) {
                (screenWidthDp - PORTRAIT_CHROME_DP)
                    .coerceIn(PORTRAIT_MIN_WIDTH_DP, maxWidth)
            } else {
                maxWidth
            }
        }
        Surface.LANDSCAPE -> LANDSCAPE_WIDTH_DP
        Surface.COVER -> COVER_WIDTH_DP
    }

    /** Aspect height preserving the 330:76 design. */
    fun heightDp(
        surface: Surface,
        screenWidthDp: Int = 0,
        locked: Boolean = false
    ): Float =
        widthDp(surface, screenWidthDp, locked) *
            DESIGN_HEIGHT_DP / DESIGN_WIDTH_DP
}
