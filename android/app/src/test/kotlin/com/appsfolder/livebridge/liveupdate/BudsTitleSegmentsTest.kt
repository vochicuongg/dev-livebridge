package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    @Test fun standbyFallbackBoltAttachesToEveryChargingPart() {
        val segments = LiveUpdateNotifier.budsBatteryTitleSegments(
            left = 98,
            right = 97,
            case = 100,
            chargingLeft = true,
            chargingRight = true,
            chargingCase = true,
            caseLabel = "Hộp"
        )
        // Round 379: U+1F5F2 was tofu on the Flip5 chip;
        // fallback is ⚡︎ + thin space before each part.
        assertEquals(
            "⚡︎\u2009L 98% · ⚡︎\u2009R 97% · ⚡︎\u2009Hộp 100%",
            LiveUpdateNotifier.budsStandbyChipPlainText(segments)
        )
        // Expanded/plain title keeps the Round 358 fallback glyph;
        // its RemoteViews row carries the real Samsung bitmap.
        assertEquals(
            "⚡︎ L 98% · ⚡︎ R 97% · ⚡︎ Hộp 100%",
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
}
