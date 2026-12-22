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
                ("com.samsung.accessory.popcornmgr" to
                    "ic_battery_left"),
            GalaxyBudsModel.BUDS_LIVE to
                ("com.samsung.accessory.neobeanmgr" to
                    "ic_battery_left"),
            GalaxyBudsModel.BUDS_PRO to
                ("com.samsung.accessory.atticmgr" to
                    "ic_battery_left"),
            GalaxyBudsModel.BUDS2 to
                ("com.samsung.accessory.berrymgr" to
                    "ic_battery_left"),
            GalaxyBudsModel.BUDS2_PRO to
                ("com.samsung.accessory.zenithmgr" to
                    "ic_battery_left"),
            GalaxyBudsModel.BUDS_FE to
                ("com.samsung.accessory.pearlmgr" to
                    "ic_battery_left"),
            GalaxyBudsModel.BUDS_CORE to
                ("com.samsung.accessory.pianomgr" to
                    "ic_battery_left"),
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
