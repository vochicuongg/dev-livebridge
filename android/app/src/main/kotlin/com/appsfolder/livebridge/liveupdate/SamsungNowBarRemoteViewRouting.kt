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
        // Round 458: full custom body rides the
        // chronometer slot only (Round 447 card,
        // proven lock + standby). Expanded-slot
        // copies (Rounds 454-457) left the standby
        // card head-only on the Flip5, and duplicate
        // expanded/sub-screen copies stuck the card
        // open in Round 440. The pill subtitle is
        // preserved by the split position keys at
        // the call site: card chronometer position
        // 2, nowbar chronometer position -1 (no
        // chronometer in the pill, standard
        // Title-Subtitle head like the card).
        if (fullCustomBody) {
            return Routing(
                chronometer = if (hasFallback) Source.FALLBACK else Source.NONE,
                expanded = Source.NONE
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
