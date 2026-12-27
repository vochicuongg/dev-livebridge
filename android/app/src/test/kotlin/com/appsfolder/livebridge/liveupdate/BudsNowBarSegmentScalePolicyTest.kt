package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BudsNowBarSegmentScalePolicyTest {

    private fun reading(
        width: Int,
        height: Int,
        state: BudsNowBarSegmentScalePolicy.DisplayState,
        isDefault: Boolean = false
    ) = BudsNowBarSegmentScalePolicy.DisplayReading(
        width, height, state, isDefault
    )

    @Test fun portraitMainIsNotScaled() {
        val surface = BudsNowBarSegmentScalePolicy.surface(1080, 2640)
        assertEquals(
            BudsNowBarSegmentScalePolicy.Surface.PORTRAIT, surface
        )
        // Null = match_parent x wrap_content, the exact
        // pre-landscape main lock/standby/shade form.
        assertNull(BudsNowBarSegmentScalePolicy.widthDp(surface))
        assertNull(BudsNowBarSegmentScalePolicy.heightDp(surface))
    }

    @Test fun landscapeMainShrinksToShadeHeightCap() {
        val surface = BudsNowBarSegmentScalePolicy.surface(2640, 1080)
        assertEquals(
            BudsNowBarSegmentScalePolicy.Surface.LANDSCAPE, surface
        )
        assertEquals(
            240f, BudsNowBarSegmentScalePolicy.widthDp(surface)
        )
        // 57.5dp tall: fits the ~58-60dp landscape shade
        // cap instead of squashing into ovals.
        assertEquals(
            57.45f,
            BudsNowBarSegmentScalePolicy.heightDp(surface)!!,
            0.01f
        )
    }

    @Test fun coverScreenShrinksInsideCard() {
        val surface = BudsNowBarSegmentScalePolicy.surface(748, 720)
        assertEquals(
            BudsNowBarSegmentScalePolicy.Surface.COVER, surface
        )
        assertEquals(
            260f, BudsNowBarSegmentScalePolicy.widthDp(surface)
        )
        assertEquals(
            62.24f,
            BudsNowBarSegmentScalePolicy.heightDp(surface)!!,
            0.01f
        )
    }

    @Test fun scaledSurfacesPreserveDesignAspect() {
        // One segment serves 2/3/4 buttons; preserving the
        // 330:79 aspect keeps every circle round and every
        // tap area centred on its button.
        for (surface in listOf(
            BudsNowBarSegmentScalePolicy.Surface.LANDSCAPE,
            BudsNowBarSegmentScalePolicy.Surface.COVER
        )) {
            assertEquals(
                330f / 79f,
                BudsNowBarSegmentScalePolicy.widthDp(surface)!! /
                    BudsNowBarSegmentScalePolicy.heightDp(surface)!!,
                0.001f
            )
        }
    }

    @Test fun mainOnWinsOverCoverOn() {
        // Round 631 gave the cover priority and shrank the
        // main screen; a long panel ON is the surface in
        // use even if the cover panel also reports ON.
        assertEquals(
            BudsNowBarSegmentScalePolicy.Surface.PORTRAIT,
            BudsNowBarSegmentScalePolicy.surfaceForDisplays(
                listOf(
                    reading(
                        748, 720,
                        BudsNowBarSegmentScalePolicy
                            .DisplayState.ON
                    ),
                    reading(
                        1080, 2640,
                        BudsNowBarSegmentScalePolicy
                            .DisplayState.ON,
                        isDefault = true
                    )
                )
            )
        )
        assertEquals(
            BudsNowBarSegmentScalePolicy.Surface.LANDSCAPE,
            BudsNowBarSegmentScalePolicy.surfaceForDisplays(
                listOf(
                    reading(
                        748, 720,
                        BudsNowBarSegmentScalePolicy
                            .DisplayState.ON
                    ),
                    reading(
                        2640, 1080,
                        BudsNowBarSegmentScalePolicy
                            .DisplayState.ON,
                        isDefault = true
                    )
                )
            )
        )
    }

    @Test fun foldedCoverOnAndDozeUseCoverForm() {
        // Shade awake and lock pill dozing both get the
        // 260dp cover form; ON-only reading cropped the
        // lock pill label.
        for (state in listOf(
            BudsNowBarSegmentScalePolicy.DisplayState.ON,
            BudsNowBarSegmentScalePolicy.DisplayState.DOZE
        )) {
            assertEquals(
                BudsNowBarSegmentScalePolicy.Surface.COVER,
                BudsNowBarSegmentScalePolicy.surfaceForDisplays(
                    listOf(
                        reading(
                            1080, 2640,
                            BudsNowBarSegmentScalePolicy
                                .DisplayState.OFF,
                            isDefault = true
                        ),
                        reading(748, 720, state)
                    )
                )
            )
        }
    }

    @Test fun foldedCoverOnWinsOverNonDefaultMainOn() {
        // Folded, the main panel can still report ON as a
        // non-default display; the cover lock pill must
        // get the cover form or its label crops.
        assertEquals(
            BudsNowBarSegmentScalePolicy.Surface.COVER,
            BudsNowBarSegmentScalePolicy.surfaceForDisplays(
                listOf(
                    reading(
                        1080, 2640,
                        BudsNowBarSegmentScalePolicy
                            .DisplayState.ON
                    ),
                    reading(
                        748, 720,
                        BudsNowBarSegmentScalePolicy
                            .DisplayState.ON
                    )
                )
            )
        )
    }

    @Test fun foldedCoverDozeWinsOverMainDoze() {
        assertEquals(
            BudsNowBarSegmentScalePolicy.Surface.COVER,
            BudsNowBarSegmentScalePolicy.surfaceForDisplays(
                listOf(
                    reading(
                        1080, 2640,
                        BudsNowBarSegmentScalePolicy
                            .DisplayState.DOZE,
                        isDefault = true
                    ),
                    reading(
                        748, 720,
                        BudsNowBarSegmentScalePolicy
                            .DisplayState.DOZE
                    )
                )
            )
        )
    }

    @Test fun mainDozeIsNotCover() {
        // Main-screen AOD keeps the portrait form.
        assertEquals(
            BudsNowBarSegmentScalePolicy.Surface.PORTRAIT,
            BudsNowBarSegmentScalePolicy.surfaceForDisplays(
                listOf(
                    reading(
                        1080, 2640,
                        BudsNowBarSegmentScalePolicy
                            .DisplayState.DOZE,
                        isDefault = true
                    ),
                    reading(
                        748, 720,
                        BudsNowBarSegmentScalePolicy
                            .DisplayState.OFF
                    )
                )
            )
        )
    }

    @Test fun unknownDisplayFallsBackToPortrait() {
        assertEquals(
            BudsNowBarSegmentScalePolicy.Surface.PORTRAIT,
            BudsNowBarSegmentScalePolicy.surface(0, 0)
        )
        assertEquals(
            BudsNowBarSegmentScalePolicy.Surface.PORTRAIT,
            BudsNowBarSegmentScalePolicy.surfaceForDisplays(
                emptyList()
            )
        )
    }
}
