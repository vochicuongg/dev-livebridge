package com.kakao.taxi.liveupdate

/**
 * Round 439: which Samsung slot each RemoteViews body
 * occupies. Device evidence from Round 438: Samsung
 * renders the standard title/content head, but does not
 * inflate expandedRemoteView as the tapped-open Now Bar
 * card body, so the Buds battery/slider card vanished.
 * The proven card-body slot is chronometerRemoteView.
 * A full custom body therefore rides chronometer at
 * position 2 (below Samsung's standard secondary line)
 * on every release. Round 440 device video: also placing
 * the same RemoteViews in expanded/sub-screen slots left
 * the expanded card stuck as a home/shade overlay that
 * swipe-up could not collapse, so a fallback body now
 * occupies exactly one slot. The body itself carries
 * no duplicate head on modern builds, so the pill keeps
 * Samsung's standard title/content position while the
 * expanded card keeps its full interface.
 */
internal object SamsungNowBarRemoteViewRouting {
    enum class Source { NONE, EXPLICIT_CHRONOMETER, EXPLICIT_EXPANDED, FALLBACK }

    data class Routing(val chronometer: Source, val expanded: Source)

    fun decide(
        sdkInt: Int,
        hasExplicitChronometer: Boolean,
        hasExplicitExpanded: Boolean,
        hasFallback: Boolean,
        suppressed: Boolean,
        fullCustomBody: Boolean = false
    ): Routing {
        if (suppressed) return Routing(Source.NONE, Source.NONE)
        // Round 456 audit (REA SystemUI Android 16
        // createExpandView + AODService v80 plugin):
        // chronometer position 2 selects the plugin
        // pill layout with no sub-text view (Rounds
        // 443-448 lost the subtitle), and position 0
        // never adds the chronometer body to the
        // expanded card at all (only positions 1/2
        // are added), so Round 455's chronometer
        // body at position 0 would vanish from the
        // tapped-open card. The only combination
        // that keeps both proven surfaces is Round
        // 454's: no chronometer view (plugin default
        // two-line pill) and the body in the expanded
        // slots, carrying a head matched to the
        // Round 447 card. Expanded + nowbar-expand
        // are alternative slots, never both drawn;
        // no sub-screen duplicate (Round 440 stuck).
        if (fullCustomBody) {
            return Routing(
                chronometer = Source.NONE,
                expanded = if (hasFallback) Source.FALLBACK else Source.NONE
            )
        }
        val expanded = when {
            hasExplicitExpanded -> Source.EXPLICIT_EXPANDED
            else -> Source.NONE
        }
        val chronometer = when {
            hasExplicitChronometer -> Source.EXPLICIT_CHRONOMETER
            // Round 439: expandedRemoteView alone lost the
            // card body on device; chronometer is the slot
            // Samsung actually inflates for the card, so a
            // fallback body always rides it too.
            hasFallback -> Source.FALLBACK
            else -> Source.NONE
        }
        return Routing(chronometer, expanded)
    }
}
