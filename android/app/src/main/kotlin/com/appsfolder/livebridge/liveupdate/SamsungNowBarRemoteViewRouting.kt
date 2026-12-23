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
 * on every release, and additionally expandedRemoteView
 * on Android 15 / One UI 7+ for surfaces that do use it
 * (chip/sub-screen expansion). The body itself carries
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
        val structural = sdkInt >= 35
        val expanded = when {
            hasExplicitExpanded -> Source.EXPLICIT_EXPANDED
            structural && fullCustomBody && hasFallback ->
                Source.FALLBACK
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
