package com.kakao.taxi.liveupdate

/**
 * Round 448: text for Samsung's chipExpandedText extra on
 * the detailed Buds capsule.
 *
 * Device evidence across Rounds 443-447: this is the one
 * field both the standby pill (percent) and the lock-screen
 * pill (battery line) read. Suppressing it left standby
 * icon-only; adding chipExpandedView did the same and never
 * rendered; secondaryInfo/nowbarSecondaryInfo reach
 * NowBarItem (REA One UI 8 convertOngoingActivityData) but
 * the keyguard plugin never draws them as the generic
 * pill's second line; nowbarRemoteView doubled/blackened
 * the Flip5 lock pill in Round 377/388.
 *
 * So the device subtitle rides as a second line of this
 * text itself, percent first: standby keeps its percent on
 * line one, and the larger lock pill can show both lines.
 * Non-detailed capsules keep their one-line chip text.
 */
internal object BudsChipExpandedText {

    fun compose(
        chipText: String,
        subtitle: String,
        detailed: Boolean
    ): String {
        val percent = chipText.trim()
        val secondLine = subtitle.trim()
        if (!detailed || percent.isEmpty() || secondLine.isEmpty()) {
            return percent
        }
        if (percent.contains('\n')) {
            return percent
        }
        return "$percent\n$secondLine"
    }
}
