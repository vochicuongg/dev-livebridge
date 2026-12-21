package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BudsTitleSegmentsTest {

    @Test fun chargingPartCarriesBoltFlagInTitleOrder() {
        // Round 358: the title segment row places the real
        // Samsung bolt before whichever part is charging,
        // not only at the front of the title.
        val segments = LiveUpdateNotifier.budsBatteryTitleSegments(
            left = 89,
            right = 89,
            case = 99,
            chargingLeft = true,
            chargingRight = false,
            chargingCase = false,
            caseLabel = "Hộp"
        )
        assertEquals(
            listOf(
                LiveUpdateNotifier.BudsTitleSegment("L 89%", true),
                LiveUpdateNotifier.BudsTitleSegment("R 89%", false),
                LiveUpdateNotifier.BudsTitleSegment("Hộp 99%", false)
            ),
            segments
        )
        assertEquals(
            "⚡︎ L 89% · R 89% · Hộp 99%",
            LiveUpdateNotifier.budsBatteryTitlePlainText(segments)
        )
    }

    @Test fun middleAndCaseChargingKeepTheirPlaces() {
        val segments = LiveUpdateNotifier.budsBatteryTitleSegments(
            left = 90,
            right = 88,
            case = 64,
            chargingLeft = false,
            chargingRight = true,
            chargingCase = true,
            caseLabel = "Case"
        )
        assertEquals(listOf(false, true, true), segments.map { it.charging })
        assertEquals(
            "L 90% · ⚡︎ R 88% · ⚡︎ Case 64%",
            LiveUpdateNotifier.budsBatteryTitlePlainText(segments)
        )
    }

    @Test fun missingPartsAreOmittedNotInvented() {
        val segments = LiveUpdateNotifier.budsBatteryTitleSegments(
            left = null,
            right = 77,
            case = null,
            chargingLeft = true,
            chargingRight = false,
            chargingCase = true,
            caseLabel = "Hộp"
        )
        assertEquals(
            listOf(LiveUpdateNotifier.BudsTitleSegment("R 77%", false)),
            segments
        )
        assertNull(
            LiveUpdateNotifier.budsBatteryTitlePlainText(emptyList())
        )
    }

    @Test fun pillBoltProbeSplitsAtEachChargingPosition() {
        fun probe(
            chargingLeft: Boolean,
            chargingRight: Boolean,
            chargingCase: Boolean
        ) = LiveUpdateNotifier.budsPillBoltProbe(
            LiveUpdateNotifier.budsBatteryTitleSegments(
                left = 99,
                right = 98,
                case = 97,
                chargingLeft = chargingLeft,
                chargingRight = chargingRight,
                chargingCase = chargingCase,
                caseLabel = "Hộp"
            )
        )!!

        val left = probe(true, false, false)
        assertEquals("⚡︎ L 99%", left.primaryText)
        assertEquals("R 98% · Hộp 97%", left.secondaryText)
        assertTrue(left.firstIcon)
        assertFalse(left.secondaryIcon)

        val right = probe(false, true, false)
        assertEquals("L 99%", right.primaryText)
        assertEquals("⚡︎ R 98% · Hộp 97%", right.secondaryText)
        assertFalse(right.firstIcon)
        assertTrue(right.secondaryIcon)

        val case = probe(false, false, true)
        assertEquals("L 99% · R 98%", case.primaryText)
        assertEquals("⚡︎ Hộp 97%", case.secondaryText)
        assertFalse(case.firstIcon)
        assertTrue(case.secondaryIcon)

        // Three charging parts, only two icon boundaries:
        // L and R can carry a bolt, the case keeps its glyph.
        val all = probe(true, true, true)
        assertEquals("⚡︎ L 99%", all.primaryText)
        assertEquals("⚡︎ R 98% · ⚡︎ Hộp 97%", all.secondaryText)
        assertTrue(all.firstIcon)
        assertTrue(all.secondaryIcon)
    }
}
