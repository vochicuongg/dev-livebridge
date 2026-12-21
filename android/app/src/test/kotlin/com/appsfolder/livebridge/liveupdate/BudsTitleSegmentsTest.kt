package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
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

    @Test fun standbyChipPairsCompositeBoltWithChargingFirst() {
        // Round 359: Samsung draws the standby pill from
        // chipIcon + plain text, so the composite Buds +
        // real bolt icon stands before the whole text and
        // the charging segment leads it without a glyph.
        val leftCharging = LiveUpdateNotifier.budsBatteryTitleSegments(
            left = 95, right = 89, case = 99,
            chargingLeft = true, chargingRight = false,
            chargingCase = false, caseLabel = "Hộp"
        )
        assertEquals(
            "L 95% · R 89% · Hộp 99%",
            LiveUpdateNotifier.budsStandbyChipText(
                leftCharging, compositeBoltAvailable = true
            )
        )
        val rightCharging = LiveUpdateNotifier.budsBatteryTitleSegments(
            left = 90, right = 88, case = 64,
            chargingLeft = false, chargingRight = true,
            chargingCase = false, caseLabel = "Hộp"
        )
        assertEquals(
            "R 88% · L 90% · Hộp 64%",
            LiveUpdateNotifier.budsStandbyChipText(
                rightCharging, compositeBoltAvailable = true
            )
        )
        // A second charging part keeps its glyph so its
        // state is not lost behind the one composite bolt.
        val bothCharging = LiveUpdateNotifier.budsBatteryTitleSegments(
            left = 90, right = 88, case = 64,
            chargingLeft = true, chargingRight = true,
            chargingCase = false, caseLabel = "Hộp"
        )
        assertEquals(
            "L 90% · ⚡︎ R 88% · Hộp 64%",
            LiveUpdateNotifier.budsStandbyChipText(
                bothCharging, compositeBoltAvailable = true
            )
        )
        // No Samsung drawable: plain title, glyph and
        // original order unchanged.
        assertEquals(
            "L 90% · ⚡︎ R 88% · Hộp 64%",
            LiveUpdateNotifier.budsStandbyChipText(
                rightCharging, compositeBoltAvailable = false
            )
        )
    }

    @Test fun standbyChipCompositeLayoutKeepsBoltDigitHeight() {
        // Tall narrow Samsung bolt, as trimmed at runtime.
        val layout = SamsungDeviceIcons.budsChargingChipLayout(
            boltWidth = 64, boltHeight = 192
        )
        assertEquals(192, layout.canvasSize)
        // Buds glyph stays the dominant left element.
        assertTrue(layout.budsRect.width > layout.canvasSize * 0.7f)
        assertTrue(layout.budsRect.right <= layout.boltRect.left)
        // Bolt is digit-height next to the pill text, not
        // the full icon height, and stays inside the slot.
        assertTrue(layout.boltRect.height < layout.canvasSize * 0.6f)
        assertTrue(layout.boltRect.height > layout.canvasSize * 0.45f)
        assertTrue(layout.boltRect.right <= layout.canvasSize)
        assertTrue(layout.boltRect.top >= 0f)
        assertTrue(layout.boltRect.bottom <= layout.canvasSize)
    }
}
