package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SamsungBudsIconCandidatesTest {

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
            GalaxyBudsModel.BUDS4,
            GalaxyBudsModel.BUDS4_PRO,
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
            GalaxyBudsModel.BUDS_LIVE,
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
            "list_ic_earbuds_buds4" in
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

    @Test fun candidatesAreDistinct() {
        for (model in GalaxyBudsModel.entries) {
            val candidates = SamsungDeviceIcons.budsIconCandidates(model)
            assertEquals(model.name, candidates.size, candidates.distinct().size)
        }
    }
}
