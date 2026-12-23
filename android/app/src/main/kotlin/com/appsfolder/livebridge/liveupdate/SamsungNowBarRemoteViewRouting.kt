package com.kakao.taxi.liveupdate

/**
 * Round 437: which Samsung slot each RemoteViews body
 * occupies. Full custom bodies go to expandedRemoteView
 * (tapped-open card only) on Android 15 / One UI 7 and
 * every later release, so the collapsed pill can never
 * clip a body row under its standard title/content.
 * Explicit chronometer views keep their designed slot.
 * Pre-Android-15 builds have no proven expanded slot,
 * so the legacy chronometer route remains there with
 * the layout clearance profile as its guard.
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
            hasFallback && expanded == Source.NONE ->
                Source.FALLBACK
            else -> Source.NONE
        }
        return Routing(chronometer, expanded)
    }
}
