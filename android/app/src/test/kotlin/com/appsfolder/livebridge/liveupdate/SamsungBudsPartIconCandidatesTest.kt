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

    @Test fun buds3ProSolidTrioFirst() {
        // 2026-12-23 solid REA: manager ic_battery_*_buds3
        // is outline (hole 0.27/0.55 of bbox); the solid
        // trio is SystemUI soundcraft_ic_buds3_*_solid
        // (hole 0.07/0.00), then the same assets in
        // paranmgr as ic_buds3_main_*_solid (mainpair is
        // the case), outline trio only after both.
        val model = GalaxyBudsModel.BUDS3_PRO
        assertEquals(
            "com.android.systemui" to
                "soundcraft_ic_buds3_left_solid",
            first(SamsungDeviceIcons.BudsPart.LEFT, model)
        )
        assertEquals(
            "com.android.systemui" to
                "soundcraft_ic_buds3_right_solid",
            first(SamsungDeviceIcons.BudsPart.RIGHT, model)
        )
        assertEquals(
            "com.android.systemui" to
                "soundcraft_ic_buds3_case_solid",
            first(SamsungDeviceIcons.BudsPart.CASE, model)
        )
        val second = SamsungDeviceIcons.BudsPart.entries.map {
            SamsungDeviceIcons.partIconCandidates(it, model)[1]
        }
        assertEquals(
            listOf(
                "com.samsung.accessory.paranmgr" to
                    "ic_buds3_main_left_solid",
                "com.samsung.accessory.paranmgr" to
                    "ic_buds3_main_right_solid",
                "com.samsung.accessory.paranmgr" to
                    "ic_buds3_mainpair_solid"
            ),
            second
        )
        for (part in SamsungDeviceIcons.BudsPart.entries) {
            val names = SamsungDeviceIcons
                .partIconCandidates(part, model).map { it.second }
            assertTrue(
                part.name,
                names.indexOfFirst { it.contains("_solid") } <
                    names.indexOfFirst {
                        it.startsWith("ic_battery_")
                    }
            )
        }
    }

    @Test fun stemModelsProbeSolidTrioAtomically() {
        // Buds3 and later must be solid (owner
        // 2026-12-23). No solid Buds4 trio exists in
        // SystemUI A15/16 or budsunitemgr, so Buds4/4 Pro
        // probe the solid Buds3 trio first too, with the
        // exact outline buds4 trio after the solid sets.
        // Every set stays atomic: same candidate index
        // for L/R/Hộp.
        for (model in listOf(
            GalaxyBudsModel.BUDS3, GalaxyBudsModel.BUDS3_PRO,
            GalaxyBudsModel.BUDS3_FE, GalaxyBudsModel.UNKNOWN
        )) {
            assertEquals(
                model.name,
                "com.android.systemui" to
                    "soundcraft_ic_buds3_right_solid",
                first(SamsungDeviceIcons.BudsPart.RIGHT, model)
            )
            assertEquals(
                model.name,
                "com.android.systemui" to
                    "soundcraft_ic_buds3_case_solid",
                first(SamsungDeviceIcons.BudsPart.CASE, model)
            )
            val mainSolidIndices =
                SamsungDeviceIcons.BudsPart.entries.map { part ->
                    SamsungDeviceIcons
                        .partIconCandidates(part, model)
                        .indexOfFirst {
                            it.second ==
                                "ic_buds3_main_left_solid" ||
                                it.second ==
                                "ic_buds3_main_right_solid" ||
                                it.second ==
                                "ic_buds3_mainpair_solid"
                        }
                }
            assertEquals(
                model.name, 1, mainSolidIndices.distinct().size
            )
            assertEquals(model.name, 1, mainSolidIndices.first())
        }
        // Round 418: Buds4 exact SystemUI glyph L, mirror
        // R. Round 420: no exact solid Buds4 case exists
        // in SystemUI/manager REA, so the solid SystemUI
        // SoundCraft case answers before the identical
        // manager mainpair asset and the exact outline
        // Buds4 case.
        for (model in listOf(
            GalaxyBudsModel.BUDS4, GalaxyBudsModel.BUDS4_PRO
        )) {
            assertEquals(
                model.name,
                "com.android.systemui" to "systemui_ic_buds4_solid",
                first(SamsungDeviceIcons.BudsPart.LEFT, model)
            )
            assertEquals(
                model.name,
                "com.android.systemui" to
                    "systemui_ic_buds4_solid#mirror",
                first(SamsungDeviceIcons.BudsPart.RIGHT, model)
            )
            val caseCandidates = SamsungDeviceIcons
                .partIconCandidates(
                    SamsungDeviceIcons.BudsPart.CASE, model
                )
            assertEquals(
                model.name,
                "com.android.systemui" to
                    "soundcraft_ic_buds3_case_solid",
                caseCandidates.first()
            )
            assertEquals(
                model.name,
                "ic_buds3_mainpair_solid",
                caseCandidates[1].second
            )
            assertTrue(
                model.name,
                caseCandidates.indexOfFirst {
                    it.second == "ic_battery_case_buds4"
                } > 1
            )
        }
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
            // Round 426: L/R take SystemUI list_ic_bean
            // Round 430: nub removed; native glyph
            // is the left ear, mirrored for the right.
            GalaxyBudsModel.BUDS_LIVE to
                ("com.android.systemui" to
                    "list_ic_bean#livepilldetail"),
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
            // Solid trio first from Buds3 on (2026-12-23
            // REA); no solid Buds4 trio exists, so Buds4
            // uses the solid Buds3 trio too.
            GalaxyBudsModel.BUDS3 to
                ("com.android.systemui" to
                    "soundcraft_ic_buds3_left_solid"),
            GalaxyBudsModel.BUDS3_PRO to
                ("com.android.systemui" to
                    "soundcraft_ic_buds3_left_solid"),
            GalaxyBudsModel.BUDS3_FE to
                ("com.android.systemui" to
                    "soundcraft_ic_buds3_left_solid"),
            GalaxyBudsModel.BUDS4 to
                ("com.android.systemui" to
                    "systemui_ic_buds4_solid"),
            GalaxyBudsModel.BUDS4_PRO to
                ("com.android.systemui" to
                    "systemui_ic_buds4_solid")
        )
        for ((model, candidate) in expected) {
            assertEquals(
                model.name, candidate,
                first(SamsungDeviceIcons.BudsPart.LEFT, model)
            )
        }
    }

    @Test fun budsLiveExactTrioDetailedSolid() {
        // Round 426: SystemUI list_ic_bean L/R first
        // (nub removed), exact neobeanmgr cradle for
        // Hộp, detailed solid throughout. Round 430:
        // native glyph is L, its mirror is R (the two
        // were swapped before).
        assertEquals(
            "com.android.systemui" to
                "list_ic_bean#livepilldetail",
            first(
                SamsungDeviceIcons.BudsPart.LEFT,
                GalaxyBudsModel.BUDS_LIVE
            )
        )
        assertEquals(
            "com.android.systemui" to
                "list_ic_bean#livepilldetail#mirror",
            first(
                SamsungDeviceIcons.BudsPart.RIGHT,
                GalaxyBudsModel.BUDS_LIVE
            )
        )
        assertEquals(
            "com.samsung.accessory.neobeanmgr" to
                "widget_buds_cradle_white#detail",
            first(
                SamsungDeviceIcons.BudsPart.CASE,
                GalaxyBudsModel.BUDS_LIVE
            )
        )
    }

    @Test fun beanModelsProbeSystemUiTrioAtomically() {
        // 2026-12-23 REA: SystemUI Android 16 soundcraft
        // buds2 trio is the bean generation's L/R/Hộp set;
        // Android 15 has none of the three names, so the
        // manager generic trio (next candidate, same index
        // for every part) answers whole.
        for (model in listOf(
            GalaxyBudsModel.BUDS_PLUS,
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

    @Test fun alphaNormalizedBoundsEnlargesPaddedBeanPair() {
        // Real pair alpha box approx (23,53)-(170,140)
        // in 192: target 29/30 gives glyph about 186px
        // wide like Buds3+ ic_buds, aspect preserved,
        // whole-bitmap dest may exceed canvas only in
        // transparent padding.
        val bounds = SamsungDeviceIcons.alphaNormalizedBounds(
            23, 53, 170, 140, 192
        )
        assertEquals(185, (170 - 23) * (bounds[2] - bounds[0]) / 192)
        assertEquals(bounds[2] - bounds[0], bounds[3] - bounds[1])
        assertTrue(bounds[0] < 0)
        // Empty alpha falls back to the full canvas.
        assertEquals(
            listOf(0, 0, 192, 192),
            SamsungDeviceIcons.alphaNormalizedBounds(
                10, 10, 10, 10, 192
            ).toList()
        )
    }

    @Test fun budsLivePartIconAlphaNormalizedLarger() {
        // Round 428: list_ic_bean's L/R alpha box is
        // about 73x128 in the 192 canvas. At the 80%
        // target the glyph is about 154px tall (roughly
        // 16dp in the 20dp Now Bar row) instead of the
        // old 128px (about 12dp in the padded slot),
        // aspect preserved.
        val bounds = SamsungDeviceIcons.alphaNormalizedBounds(
            60, 32, 133, 160, 192,
            SamsungDeviceIcons.LIVE_PART_ICON_TARGET_FRACTION
        )
        val scale = (bounds[2] - bounds[0]).toFloat() / 192f
        assertEquals(154, (128 * scale).toInt())
        assertEquals(87, (73 * scale).toInt())
    }

    @Test fun outlineFallbacksAreFilledSolid() {
        // Round 434: phones without the solid
        // SystemUI/manager asset fell through to the
        // outline manager trio (Buds3 Pro screenshot).
        assertTrue(SamsungDeviceIcons.isOutlinePartIcon(
            "ic_battery_left_buds3"))
        assertTrue(SamsungDeviceIcons.isOutlinePartIcon(
            "ic_battery_case"))
        assertTrue(SamsungDeviceIcons.isOutlinePartIcon(
            "fd_home_gear_triathlon_left"))
        assertTrue(SamsungDeviceIcons.isOutlinePartIcon(
            "widget_buds_cradle_white"))
        assertFalse(SamsungDeviceIcons.isOutlinePartIcon(
            "soundcraft_ic_buds3_left_solid"))
        assertFalse(SamsungDeviceIcons.isOutlinePartIcon(
            "ic_buds3_main_left_solid"))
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
