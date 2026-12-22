package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SamsungBudsPartIconCandidatesTest {

    private fun first(
        part: SamsungDeviceIcons.BudsPart,
        model: GalaxyBudsModel
    ) = SamsungDeviceIcons.partIconCandidates(part, model).first()

    @Test fun buds3ProTrioFromParanmgrBuds3Set() {
        val model = GalaxyBudsModel.BUDS3_PRO
        assertEquals(
            "com.samsung.accessory.paranmgr" to
                "ic_battery_left_buds3",
            first(SamsungDeviceIcons.BudsPart.LEFT, model)
        )
        assertEquals(
            "com.samsung.accessory.paranmgr" to
                "ic_battery_right_buds3",
            first(SamsungDeviceIcons.BudsPart.RIGHT, model)
        )
        assertEquals(
            "com.samsung.accessory.paranmgr" to
                "ic_battery_case_buds3",
            first(SamsungDeviceIcons.BudsPart.CASE, model)
        )
    }

    @Test fun noPartialSetCarrierMixesGenerations() {
        // budsunitemgr carries only left_buds3; it must
        // never answer for a Buds3-family left icon, or
        // R/Hộp fall through to the slanted buds4 set.
        for (model in listOf(
            GalaxyBudsModel.BUDS3,
            GalaxyBudsModel.BUDS3_PRO,
            GalaxyBudsModel.BUDS3_FE,
            GalaxyBudsModel.UNKNOWN
        )) {
            val left = SamsungDeviceIcons.partIconCandidates(
                SamsungDeviceIcons.BudsPart.LEFT, model
            )
            assertFalse(
                model.name,
                left.any {
                    it.first ==
                        "com.samsung.accessory.budsunitemgr" &&
                        it.second == "ic_battery_left_buds3"
                }
            )
            // Buds4 fallback is the whole trio, same index
            // for every part.
            val indices = SamsungDeviceIcons.BudsPart.entries.map {
                SamsungDeviceIcons.partIconCandidates(it, model)
                    .indexOfFirst { candidate ->
                        candidate.second.endsWith("_buds4")
                    }
            }
            assertEquals(model.name, 1, indices.distinct().size)
        }
    }

    @Test fun exactManagerPerModel() {
        val expected = mapOf(
            GalaxyBudsModel.BUDS to
                ("com.samsung.accessory.fridaymgr" to
                    "fd_home_gear_triathlon_left"),
            GalaxyBudsModel.BUDS_PLUS to
                ("com.android.systemui" to
                    "soundcraft_ic_buds2_left_solid"),
            GalaxyBudsModel.BUDS_LIVE to
                ("com.android.systemui" to
                    "soundcraft_ic_buds2_left_solid"),
            GalaxyBudsModel.BUDS_PRO to
                ("com.android.systemui" to
                    "soundcraft_ic_buds2_left_solid"),
            GalaxyBudsModel.BUDS2 to
                ("com.android.systemui" to
                    "soundcraft_ic_buds2_left_solid"),
            GalaxyBudsModel.BUDS2_PRO to
                ("com.android.systemui" to
                    "soundcraft_ic_buds2_left_solid"),
            GalaxyBudsModel.BUDS_FE to
                ("com.android.systemui" to
                    "soundcraft_ic_buds2_left_solid"),
            GalaxyBudsModel.BUDS_CORE to
                ("com.android.systemui" to
                    "soundcraft_ic_buds2_left_solid"),
            GalaxyBudsModel.BUDS3 to
                ("com.samsung.accessory.jellymgr" to
                    "ic_battery_left_buds3"),
            GalaxyBudsModel.BUDS3_FE to
                ("com.samsung.accessory.gemstonemgr" to
                    "ic_battery_left_buds3"),
            GalaxyBudsModel.BUDS4 to
                ("com.samsung.accessory.budsunitemgr" to
                    "ic_battery_left_buds4"),
            GalaxyBudsModel.BUDS4_PRO to
                ("com.samsung.accessory.budsunitemgr" to
                    "ic_battery_left_buds4")
        )
        for ((model, candidate) in expected) {
            assertEquals(
                model.name, candidate,
                first(SamsungDeviceIcons.BudsPart.LEFT, model)
            )
        }
    }

    @Test fun beanModelsProbeSystemUiTrioAtomically() {
        // 2026-12-23 REA: SystemUI Android 16 soundcraft
        // buds2 trio is the bean generation's L/R/Hộp set;
        // Android 15 has none of the three names, so the
        // manager generic trio (next candidate, same index
        // for every part) answers whole.
        for (model in listOf(
            GalaxyBudsModel.BUDS_PLUS, GalaxyBudsModel.BUDS_LIVE,
            GalaxyBudsModel.BUDS_PRO, GalaxyBudsModel.BUDS2,
            GalaxyBudsModel.BUDS2_PRO, GalaxyBudsModel.BUDS_FE,
            GalaxyBudsModel.BUDS_CORE
        )) {
            assertEquals(
                model.name,
                "com.android.systemui" to
                    "soundcraft_ic_buds2_right_solid",
                first(SamsungDeviceIcons.BudsPart.RIGHT, model)
            )
            assertEquals(
                model.name,
                "com.android.systemui" to
                    "soundcraft_ic_buds2_case_solid",
                first(SamsungDeviceIcons.BudsPart.CASE, model)
            )
            val secondIndices =
                SamsungDeviceIcons.BudsPart.entries.map { part ->
                    SamsungDeviceIcons
                        .partIconCandidates(part, model)[1].second
                }
            assertEquals(
                model.name,
                listOf(
                    "ic_battery_left", "ic_battery_right",
                    "ic_battery_case"
                ),
                secondIndices
            )
        }
    }

    @Test fun buds2019CaseFromPopcornCradleThenSystemUi() {
        // fridaymgr has no case drawable (2026-12-23 REA);
        // Buds+ pill cradle first, SystemUI buds2 case
        // second, generic manager case after.
        val candidates = SamsungDeviceIcons.partIconCandidates(
            SamsungDeviceIcons.BudsPart.CASE, GalaxyBudsModel.BUDS
        )
        assertEquals(
            "com.samsung.accessory.popcornmgr" to
                "widget_buds_cradle_white",
            candidates[0]
        )
        assertEquals(
            "com.android.systemui" to
                "soundcraft_ic_buds2_case_solid",
            candidates[1]
        )
        assertEquals("ic_battery_case", candidates[2].second)
    }

    @Test fun fittedBoundsKeepsAspect() {
        // Buds2 pair 38x22 in a 192 canvas: full width,
        // height scaled by 22/38, centred vertically;
        // never squeezed to the square.
        assertEquals(
            listOf(0, 40, 192, 151),
            SamsungDeviceIcons.fittedBounds(38, 22, 192).toList()
        )
        // Tall glyph (buds3 left 54x66) fits by height.
        assertEquals(
            listOf(17, 0, 174, 192),
            SamsungDeviceIcons.fittedBounds(54, 66, 192).toList()
        )
        // Square and unknown intrinsic sizes fill the canvas.
        assertEquals(
            listOf(0, 0, 192, 192),
            SamsungDeviceIcons.fittedBounds(60, 60, 192).toList()
        )
        assertEquals(
            listOf(0, 0, 192, 192),
            SamsungDeviceIcons.fittedBounds(-1, -1, 192).toList()
        )
    }

    @Test fun candidatesDistinctAndNonEmpty() {
        for (model in GalaxyBudsModel.entries) {
            for (part in SamsungDeviceIcons.BudsPart.entries) {
                val candidates =
                    SamsungDeviceIcons.partIconCandidates(part, model)
                assertTrue(model.name, candidates.isNotEmpty())
                assertEquals(
                    model.name,
                    candidates.size, candidates.distinct().size
                )
            }
        }
    }
}
