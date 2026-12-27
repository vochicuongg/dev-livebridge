package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Test

class BudsNowBarSegmentScalePolicyTest {

    @Test fun portraitMainKeepsDesignSize() {
        val surface = BudsNowBarSegmentScalePolicy.surface(1080, 2640)
        assertEquals(
            BudsNowBarSegmentScalePolicy.Surface.PORTRAIT, surface
        )
        assertEquals(
            330f, BudsNowBarSegmentScalePolicy.widthDp(surface), 0f
        )
        assertEquals(
            84f, BudsNowBarSegmentScalePolicy.heightDp(surface), 0f
        )
    }

    @Test fun landscapeMainShrinksToShadeHeightCap() {
        val surface = BudsNowBarSegmentScalePolicy.surface(2640, 1080)
        assertEquals(
            BudsNowBarSegmentScalePolicy.Surface.LANDSCAPE, surface
        )
        assertEquals(
            240f, BudsNowBarSegmentScalePolicy.widthDp(surface), 0f
        )
        // 61dp tall: fits the ~58-60dp landscape shade cap
        // instead of squashing 84dp into ovals.
        assertEquals(
            61.09f, BudsNowBarSegmentScalePolicy.heightDp(surface), 0.01f
        )
    }

    @Test fun coverScreenShrinksInsideCard() {
        val surface = BudsNowBarSegmentScalePolicy.surface(748, 720)
        assertEquals(
            BudsNowBarSegmentScalePolicy.Surface.COVER, surface
        )
        assertEquals(
            272f, BudsNowBarSegmentScalePolicy.widthDp(surface), 0f
        )
        assertEquals(
            69.24f, BudsNowBarSegmentScalePolicy.heightDp(surface), 0.01f
        )
    }

    @Test fun aspectPreservedForEverySurface() {
        // One segment serves 2/3/4 buttons; preserving the
        // 330:84 aspect is what keeps every circle round
        // and every tap area centred on its button.
        for (surface in BudsNowBarSegmentScalePolicy.Surface.entries) {
            assertEquals(
                330f / 84f,
                BudsNowBarSegmentScalePolicy.widthDp(surface) /
                    BudsNowBarSegmentScalePolicy.heightDp(surface),
                0.001f
            )
        }
    }

    @Test fun foldedOnlyCoverDisplayOn() {
        // Folded: main panel off, only cover panel on.
        assertEquals(
            BudsNowBarSegmentScalePolicy.Surface.COVER,
            BudsNowBarSegmentScalePolicy.surfaceForOnDisplays(
                listOf(748 to 720)
            )
        )
        assertEquals(
            BudsNowBarSegmentScalePolicy.Surface.LANDSCAPE,
            BudsNowBarSegmentScalePolicy.surfaceForOnDisplays(
                listOf(2640 to 1080)
            )
        )
        assertEquals(
            BudsNowBarSegmentScalePolicy.Surface.PORTRAIT,
            BudsNowBarSegmentScalePolicy.surfaceForOnDisplays(
                emptyList()
            )
        )
    }

    @Test fun unknownDisplayFallsBackToPortrait() {
        assertEquals(
            BudsNowBarSegmentScalePolicy.Surface.PORTRAIT,
            BudsNowBarSegmentScalePolicy.surface(0, 0)
        )
    }
}
