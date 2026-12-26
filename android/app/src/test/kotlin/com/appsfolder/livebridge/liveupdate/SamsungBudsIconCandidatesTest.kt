package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SamsungBudsIconCandidatesTest {

    @Test fun offAncGlyphAlphaBoundsCenterExactly() {
        // Round 607: asymmetric Samsung viewport padding
        // is translated away; size is preserved because
        // only the offset changes.
        val offset = SamsungDeviceIcons.alphaCenterOffset(
            alphaLeft = 40, alphaTop = 30,
            alphaRight = 140, alphaBottom = 150,
            canvasWidth = 192, canvasHeight = 192
        )
        assertEquals(6f, offset[0], 0f)
        assertEquals(6f, offset[1], 0f)
        // Already centred bounds do not move.
        val centered = SamsungDeviceIcons.alphaCenterOffset(
            alphaLeft = 46, alphaTop = 36,
            alphaRight = 146, alphaBottom = 156,
            canvasWidth = 192, canvasHeight = 192
        )
        assertEquals(0f, centered[0], 0f)
        assertEquals(0f, centered[1], 0f)
    }

    @Test fun glyphCenteringScopedToShadeOffAncOnly() {
        // Round 608: shade card Tắt/ANC centre; lock
        // card and Galaxy Buds home (shadeCard=false)
        // keep the original glyph, as do the other
        // modes on every surface.
        for (mode in listOf(
            GalaxyBudsNoiseMode.OFF,
            GalaxyBudsNoiseMode.ANC
        )) {
            assertTrue(
                SamsungDeviceIcons
                    .shouldCenterBudsNoiseGlyph(mode, true)
            )
            assertFalse(
                SamsungDeviceIcons
                    .shouldCenterBudsNoiseGlyph(mode, false)
            )
        }
        for (mode in listOf(
            GalaxyBudsNoiseMode.AMBIENT,
            GalaxyBudsNoiseMode.ADAPTIVE
        )) {
            assertFalse(
                SamsungDeviceIcons
                    .shouldCenterBudsNoiseGlyph(mode, true)
            )
            assertFalse(
                SamsungDeviceIcons
                    .shouldCenterBudsNoiseGlyph(mode, false)
            )
        }
    }

    @Test fun buds3PairIconProbesBeforeSingleEarbudGlyphs() {
        val candidates =
            SamsungDeviceIcons.budsIconCandidates(GalaxyBudsModel.BUDS3)
        assertEquals("ic_buds", candidates.first())
        assertTrue(
            candidates.indexOf("ic_buds") <
                candidates.indexOf("systemui_ic_buds3_solid")
        )
        assertTrue(
            candidates.indexOf("ic_buds") <
                candidates.indexOf("tw_ic_audio_buds3_solid")
        )
    }

    @Test fun pairGlyphFirstWhereSystemUiShipsOne() {
        for (model in listOf(
            GalaxyBudsModel.BUDS3_PRO,
            GalaxyBudsModel.BUDS3_FE,
            GalaxyBudsModel.UNKNOWN
        )) {
            assertEquals(
                model.name,
                "ic_buds",
                SamsungDeviceIcons.budsIconCandidates(model).first()
            )
        }
        // Bean generation: the Buds2 pair, never the stem
        // pair ic_buds (2026-12-23 REA; ic_buds first for
        // Buds/+/Live/Pro/FE/Core showed stem earbuds).
        for (model in listOf(
            GalaxyBudsModel.BUDS,
            GalaxyBudsModel.BUDS_PLUS,
            GalaxyBudsModel.BUDS_PRO,
            GalaxyBudsModel.BUDS2,
            GalaxyBudsModel.BUDS2_PRO,
            GalaxyBudsModel.BUDS_FE,
            GalaxyBudsModel.BUDS_CORE
        )) {
            assertEquals(
                model.name,
                "soundcraft_ic_buds2_pair_solid",
                SamsungDeviceIcons.budsIconCandidates(model).first()
            )
            val candidates =
                SamsungDeviceIcons.budsIconCandidates(model)
            assertTrue(
                model.name,
                candidates.indexOf("ic_buds2") <
                    candidates.indexOf("ic_buds")
            )
        }
    }

    @Test fun budsLiveExactBeanGlyphDetailedSolidFirst() {
        // Round 421 REA: list_ic_bean is SystemUI's exact
        // Buds Live bean shape, outline only. Round 423:
        // #detailpair fills it solid, carves Samsung's
        // stroke back out as a groove, and composes the
        // pair; plain filling erased the rear-bean arc.
        val candidates = SamsungDeviceIcons.budsIconCandidates(
            GalaxyBudsModel.BUDS_LIVE
        )
        assertEquals("list_ic_bean#livedetailpair", candidates.first())
        assertEquals(
            "soundcraft_ic_buds2_pair_solid", candidates[1]
        )
        // Flood fill: enclosed centre becomes opaque,
        // exterior stays transparent.
        val alpha = intArrayOf(
            0, 255, 255, 0,
            255, 0, 0, 255,
            255, 0, 0, 255,
            0, 255, 255, 0
        )
        val filled = SamsungDeviceIcons.filledAlphaMask(
            alpha, 4, 4
        )
        assertEquals(0, filled[0])
        assertEquals(255, filled[5])
        assertEquals(255, filled[10])
        // Detailed solid: interior fills, but the
        // original stroke/detail is carved back out.
        val detailed = SamsungDeviceIcons.detailedAlphaMask(
            intArrayOf(
                0, 255, 255, 255, 0,
                255, 0, 0, 0, 255,
                255, 0, 255, 0, 255,
                255, 0, 0, 0, 255,
                0, 255, 255, 255, 0
            ), 5, 5
        )
        assertEquals(0, detailed[0]) // exterior
        assertEquals(0, detailed[1]) // outline groove
        assertEquals(255, detailed[6]) // solid interior
        assertEquals(0, detailed[12]) // detail mark groove
    }

    @Test fun budsLivePhotoDetailsCarvedAndMirrored() {
        // Round 424: speaker grille + two holes from the
        // owner's Buds Live photo, mapped by alpha-bounds
        // fractions. Synthetic bean: concave left at
        // mid-height, convex right, so holes sit right.
        val width = 60
        val height = 100
        fun bean(mirror: Boolean): IntArray {
            val alpha = IntArray(width * height)
            fun set(x: Int, y: Int) {
                alpha[y * width + if (mirror) width - 1 - x else x] =
                    255
            }
            for (x in 5..54) {
                set(x, 5)
                set(x, 94)
            }
            for (y in 5..94) {
                set(54, y)
                set(if (y in 43..57) 12 else 5, y)
            }
            for (x in 5..12) {
                set(x, 43)
                set(x, 57)
            }
            // Separate old interior mark: replaced, not
            // carved alongside the photo details.
            set(20, 20)
            return alpha
        }
        val mask = SamsungDeviceIcons.budsLiveDetailedAlphaMask(
            bean(mirror = false), width, height,
            pillProfile = false
        )
        fun at(mask: IntArray, x: Int, y: Int) =
            mask[y * width + x]
        assertEquals(0, at(mask, 41, 26)) // upper hole
        assertEquals(0, at(mask, 41, 61)) // lower hole
        assertEquals(0, at(mask, 29, 42)) // grille opening
        assertTrue(at(mask, 26, 43) > 0) // grille mesh dot
        assertEquals(255, at(mask, 20, 20)) // old mark filled
        assertEquals(255, at(mask, 30, 80)) // solid body

        val mirrored =
            SamsungDeviceIcons.budsLiveDetailedAlphaMask(
                bean(mirror = true), width, height,
                pillProfile = false
            )
        assertEquals(0, at(mirrored, 18, 26))
        assertEquals(0, at(mirrored, 18, 61))
        assertEquals(0, at(mirrored, 30, 42))
    }

    @Test fun budsLiveNubAndFringeRingRemoved() {
        // Round 430: Buds Live has no nub, so the
        // rear-bean crescent enclosed above the body
        // drops on pill and L/R alike; a faint fringe
        // ring outside the stroke drops too.
        val width = 60
        val height = 100
        val alpha = IntArray(width * height)
        fun set(x: Int, y: Int, value: Int = 255) {
            alpha[y * width + x] = value
        }
        for (x in 5..54) {
            set(x, 5)
            set(x, 94)
        }
        for (y in 5..94) {
            set(54, y)
            set(if (y in 43..57) 12 else 5, y)
        }
        for (x in 5..12) {
            set(x, 43)
            set(x, 57)
        }
        // Rear-bean arc enclosing a crescent above the
        // body's top stroke.
        for (x in 20..40) set(x, 1)
        for (y in 1..5) {
            set(20, y)
            set(40, y)
        }
        // Anti-aliased fringe outside the left stroke.
        for (y in 20..80) set(3, y, 100)
        val mask = SamsungDeviceIcons.budsLiveDetailedAlphaMask(
            alpha, width, height, pillProfile = true
        )
        fun at(x: Int, y: Int) = mask[y * width + x]
        assertEquals(0, at(30, 3)) // crescent nub removed
        assertEquals(0, at(3, 50)) // fringe ring gone
        assertEquals(255, at(30, 80)) // solid body kept
    }

    @Test fun boxDownsampleAveragesAlpha() {
        // Round 426 supersampling: 4x4 blocks average
        // to one anti-aliased pixel, never a hard step.
        val alpha = IntArray(16) { if (it % 4 < 2) 255 else 0 }
        val out = SamsungDeviceIcons.boxDownsampleAlpha(
            alpha, 4, 4, 4
        )
        assertEquals(1, out.size)
        assertEquals(128, out[0])
        val identity = SamsungDeviceIcons.boxDownsampleAlpha(
            alpha, 4, 4, 1
        )
        assertEquals(255, identity[0])
        assertEquals(0, identity[3])
    }

    @Test fun exactGenerationGlyphKeptAsFallback() {
        assertTrue(
            "ic_buds3_pro" in SamsungDeviceIcons.budsIconCandidates(
                GalaxyBudsModel.BUDS3_PRO
            )
        )
        assertTrue(
            "ic_buds3f" in SamsungDeviceIcons.budsIconCandidates(
                GalaxyBudsModel.BUDS3_FE
            )
        )
        assertTrue(
            "list_ic_earbuds_buds4#pair" in
                SamsungDeviceIcons.budsIconCandidates(
                    GalaxyBudsModel.BUDS4_PRO
                )
        )
        assertTrue(
            "ic_buds2" in SamsungDeviceIcons.budsIconCandidates(
                GalaxyBudsModel.BUDS2
            )
        )
    }

    @Test fun solidGlyphBeforeOutlineFallback() {
        // 2026-12-23 solid REA: ic_buds pair is already
        // solid (coverage 0.47, hole 0.03); behind it the
        // solid single glyphs must answer before the
        // outline list_ic_earbuds_stem (0.30/0.27) and
        // list_ic_earbuds_buds4 (0.35/0.28).
        for (model in listOf(
            GalaxyBudsModel.BUDS3, GalaxyBudsModel.BUDS3_PRO,
            GalaxyBudsModel.BUDS3_FE
        )) {
            val candidates =
                SamsungDeviceIcons.budsIconCandidates(model)
            assertTrue(
                model.name,
                candidates.indexOf(
                    "list_ic_earbuds_steam_solid"
                ) < candidates.indexOf("list_ic_earbuds_stem")
            )
        }
        for (model in listOf(
            GalaxyBudsModel.BUDS4, GalaxyBudsModel.BUDS4_PRO
        )) {
            val candidates =
                SamsungDeviceIcons.budsIconCandidates(model)
            assertTrue(
                model.name,
                candidates.indexOf("systemui_ic_buds4_solid#pair") <
                    candidates.indexOf("list_ic_earbuds_buds4#pair")
            )
            assertTrue(
                model.name,
                candidates.indexOf(
                    "list_ic_earbuds_steam_solid"
                ) < candidates.indexOf("list_ic_earbuds_stem")
            )
        }
    }

    @Test fun buds4UsesExactSystemUiGlyphAsPair() {
        for (model in listOf(
            GalaxyBudsModel.BUDS4, GalaxyBudsModel.BUDS4_PRO
        )) {
            assertEquals(
                model.name,
                "systemui_ic_buds4_solid#pair",
                SamsungDeviceIcons.budsIconCandidates(model).first()
            )
        }
    }

    @Test fun mirroredPairBoundsPreserveGlyphAspect() {
        // Round 419: tall Buds4-style glyph. Each copy
        // must keep the alpha box aspect instead of being
        // squeezed into a 96x192 half; the pair fills the
        // 29/30 visual box (186px) centred with an 8px gap.
        val bounds = SamsungDeviceIcons.mirroredPairBounds(
            alphaWidth = 54,
            alphaHeight = 110,
            canvasSize = 192
        )
        val leftWidth = bounds[2] - bounds[0]
        val leftHeight = bounds[3] - bounds[1]
        val rightWidth = bounds[6] - bounds[4]
        val rightHeight = bounds[7] - bounds[5]
        assertEquals(leftWidth, rightWidth)
        assertEquals(leftHeight, rightHeight)
        // Aspect preserved within rounding: 54/110.
        assertTrue(
            kotlin.math.abs(
                leftWidth.toFloat() / leftHeight - 54f / 110f
            ) < 0.01f
        )
        // Pair width incl. gap is the 186px target,
        // centred in the 192 canvas.
        assertEquals(186, bounds[6] - bounds[0])
        assertEquals(3, bounds[0])
        assertEquals(8, bounds[4] - bounds[2])
        assertEquals(bounds[1], bounds[5])

        // Very tall glyph fits by height instead.
        val tall = SamsungDeviceIcons.mirroredPairBounds(
            alphaWidth = 30,
            alphaHeight = 160,
            canvasSize = 192
        )
        assertEquals(186, tall[3] - tall[1])
        assertTrue(tall[6] - tall[0] < 186)

        // Round 430: standard Buds Live Now Bar pill
        // keeps Round 427's 60% height cap (about
        // 140x115); only the small-size pill fills
        // the same 186px-wide visual box as the other
        // small pill icons. Centred, aspect preserved.
        val live = SamsungDeviceIcons.mirroredPairBounds(
            alphaWidth = 73,
            alphaHeight = 128,
            canvasSize = 192,
            maxHeightFraction =
                SamsungDeviceIcons.LIVE_PILL_MAX_HEIGHT_FRACTION
        )
        assertEquals(115, live[3] - live[1])
        assertEquals(140, live[6] - live[0])
        assertEquals(26, live[0])
        assertEquals(38, live[1])
        val liveSmall = SamsungDeviceIcons.mirroredPairBounds(
            alphaWidth = 73,
            alphaHeight = 128,
            canvasSize = 192,
            maxHeightFraction =
                SamsungDeviceIcons
                    .LIVE_SMALL_PILL_MAX_HEIGHT_FRACTION
        )
        assertEquals(156, liveSmall[3] - liveSmall[1])
        assertEquals(186, liveSmall[6] - liveSmall[0])
        assertEquals(3, liveSmall[0])
        assertEquals(18, liveSmall[1])
        assertEquals(8, live[4] - live[2])
        assertTrue(
            kotlin.math.abs(
                (live[2] - live[0]).toFloat() /
                    (live[3] - live[1]) - 73f / 128f
            ) < 0.01f
        )

        // Empty alpha falls back to the two halves.
        assertEquals(
            listOf(0, 0, 96, 192, 96, 0, 192, 192),
            SamsungDeviceIcons.mirroredPairBounds(0, 0, 192).toList()
        )
    }

    @Test fun candidatesAreDistinct() {
        for (model in GalaxyBudsModel.entries) {
            val candidates = SamsungDeviceIcons.budsIconCandidates(model)
            assertEquals(model.name, candidates.size, candidates.distinct().size)
        }
    }
}
