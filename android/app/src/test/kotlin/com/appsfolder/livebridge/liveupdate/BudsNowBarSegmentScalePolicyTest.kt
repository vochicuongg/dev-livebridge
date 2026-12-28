package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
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

    @Test fun portraitMainCapsAtRoundShadeWidth() {
        val surface = BudsNowBarSegmentScalePolicy.surface(1080, 2640)
        assertEquals(
            BudsNowBarSegmentScalePolicy.Surface.PORTRAIT, surface
        )
        // Round 648: the owner-confirmed shade segment is
        // ~263dp wide / ~60.6dp tall and round. A wider
        // phone's match_parent segment stretched into the
        // host height cap and squashed buttons into ovals,
        // so portrait caps at 264dp on every wider screen.
        for (screenWidthDp in listOf(360, 393, 412, 480)) {
            assertEquals(
                264f,
                BudsNowBarSegmentScalePolicy.widthDp(
                    surface, screenWidthDp
                )
            )
        }
        assertEquals(
            60.8f,
            BudsNowBarSegmentScalePolicy.heightDp(surface, 412),
            0.01f
        )
        // A narrow phone shrinks below the cap instead of
        // overflowing its card.
        assertEquals(
            224f,
            BudsNowBarSegmentScalePolicy.widthDp(surface, 320)
        )
        assertEquals(
            264f,
            BudsNowBarSegmentScalePolicy.widthDp(surface, 0)
        )
    }

    @Test fun lockedPortraitCapsInsideLockBodyOnly() {
        // Round 649: unlocked shade keeps the confirmed
        // 264dp form; the narrower lock body clipped both
        // outer circles there, so locked portrait alone
        // caps at 248dp / 57.1dp tall for 2/3/4 buttons.
        val surface = BudsNowBarSegmentScalePolicy.Surface.PORTRAIT
        for (screenWidthDp in listOf(360, 393, 412, 480)) {
            assertEquals(
                248f,
                BudsNowBarSegmentScalePolicy.widthDp(
                    surface, screenWidthDp, locked = true
                )
            )
            assertEquals(
                264f,
                BudsNowBarSegmentScalePolicy.widthDp(
                    surface, screenWidthDp, locked = false
                )
            )
        }
        assertEquals(
            57.12f,
            BudsNowBarSegmentScalePolicy.heightDp(
                surface, 412, locked = true
            ),
            0.01f
        )
        // Landscape/cover forms are untouched by locking.
        assertEquals(
            240f,
            BudsNowBarSegmentScalePolicy.widthDp(
                BudsNowBarSegmentScalePolicy.Surface.LANDSCAPE,
                412, locked = true
            )
        )
        assertEquals(
            260f,
            BudsNowBarSegmentScalePolicy.widthDp(
                BudsNowBarSegmentScalePolicy.Surface.COVER,
                412, locked = true
            )
        )
    }

    @Test fun landscapeMainShrinksToShadeHeightCap() {
        val surface = BudsNowBarSegmentScalePolicy.surface(2640, 1080)
        assertEquals(
            BudsNowBarSegmentScalePolicy.Surface.LANDSCAPE, surface
        )
        assertEquals(
            240f, BudsNowBarSegmentScalePolicy.widthDp(surface)
        )
        // 55.3dp tall: fits the ~58-60dp landscape shade
        // cap instead of squashing into ovals.
        assertEquals(
            55.27f,
            BudsNowBarSegmentScalePolicy.heightDp(surface),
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
            59.88f,
            BudsNowBarSegmentScalePolicy.heightDp(surface),
            0.01f
        )
    }

    @Test fun scaledSurfacesPreserveDesignAspect() {
        // One segment serves 2/3/4 buttons; preserving the
        // 330:76 aspect keeps every circle round and every
        // tap area centred on its button, portrait included.
        for (surface in listOf(
            BudsNowBarSegmentScalePolicy.Surface.PORTRAIT,
            BudsNowBarSegmentScalePolicy.Surface.LANDSCAPE,
            BudsNowBarSegmentScalePolicy.Surface.COVER
        )) {
            assertEquals(
                330f / 76f,
                BudsNowBarSegmentScalePolicy.widthDp(surface, 412) /
                    BudsNowBarSegmentScalePolicy.heightDp(surface, 412),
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
