package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SamsungLiveUpdateReparserTextExtrasTest {

    private fun resolve(
        suppressChipExpandedText: Boolean = false,
        showSecondaryInNowBar: Boolean = true,
        hasChronometerRemoteView: Boolean = true,
        fullCustomBody: Boolean = true
    ) = SamsungLiveUpdateReparser.resolveTextExtras(
        primary = "L 92% · R 90%",
        secondary = "Galaxy Buds3 · Tai nghe",
        nowBarPrimary = "L 92% · R 90%",
        nowBarSecondary = "Galaxy Buds3 · Tai nghe",
        chipText = "92%",
        suppressChipExpandedText = suppressChipExpandedText,
        showSecondaryInNowBar = showSecondaryInNowBar,
        hasChronometerRemoteView = hasChronometerRemoteView,
        fullCustomBody = fullCustomBody
    )

    @Test
    fun budsBodyMirrorsClaudeTextExtras() {
        // Round 469: Muse dump = plain-String primary/
        // secondary/description, chipExpandedText equal
        // to the title, no chronometer in the pill.
        // Buds keeps its chronometer card body, so the
        // secondary line survives beside it and every
        // text extra is a real String.
        val extras = resolve()
        assertTrue(extras.plainStrings)
        assertEquals("L 92% · R 90%", extras.primary)
        assertEquals("Galaxy Buds3 · Tai nghe", extras.secondary)
        assertEquals(extras.primary, extras.chipExpandedText)
        assertEquals(extras.primary, extras.nowBarPrimary)
        assertEquals(extras.secondary, extras.nowBarSecondary)
        assertEquals(extras.secondary, extras.description)
    }

    @Test
    fun nonBudsCapsuleKeepsPreviousExtras() {
        // Regression guard: charging / mirrored /
        // notification capsules resolve exactly as
        // before Round 469 — CharSequence extras,
        // caller chip text, secondary suppressed
        // beside a chronometer body, description
        // still present.
        val extras = resolve(fullCustomBody = false)
        assertFalse(extras.plainStrings)
        assertNull(extras.secondary)
        assertEquals("92%", extras.chipExpandedText)
        assertEquals("Galaxy Buds3 · Tai nghe", extras.description)

        val noChronometer = resolve(
            fullCustomBody = false,
            hasChronometerRemoteView = false
        )
        assertEquals(
            "Galaxy Buds3 · Tai nghe", noChronometer.secondary
        )
    }

    @Test
    fun suppressionSwitchesStillWin() {
        val extras = resolve(
            suppressChipExpandedText = true,
            showSecondaryInNowBar = false
        )
        assertNull(extras.chipExpandedText)
        assertNull(extras.secondary)
        assertNull(extras.nowBarSecondary)
        assertNull(extras.description)
        assertEquals("L 92% · R 90%", extras.primary)
    }
}
