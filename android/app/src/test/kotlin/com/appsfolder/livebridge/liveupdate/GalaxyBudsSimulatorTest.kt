package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GalaxyBudsSimulatorTest {
    @Test
    fun `all 13 models with colours and noise buttons`() {
        assertEquals(13, GalaxyBudsSimulator.models.size)
        assertTrue(
            GalaxyBudsModel.UNKNOWN !in GalaxyBudsSimulator.models
        )
        for (model in GalaxyBudsSimulator.models) {
            assertTrue(
                GalaxyBudsSimulator.colorsByModel
                    .getValue(model).isNotEmpty()
            )
            assertTrue(model.noiseModes.size in 2..4)
        }
        assertEquals(
            3, GalaxyBudsModel.BUDS2.noiseModes.size
        )
        assertEquals(
            4, GalaxyBudsModel.BUDS3_PRO.noiseModes.size
        )
        assertEquals(
            4, GalaxyBudsModel.BUDS4_PRO.noiseModes.size
        )
        // Round 414: simulator shows the canonical order.
        assertEquals(
            listOf(
                GalaxyBudsNoiseMode.OFF,
                GalaxyBudsNoiseMode.AMBIENT,
                GalaxyBudsNoiseMode.ADAPTIVE,
                GalaxyBudsNoiseMode.ANC
            ),
            GalaxyBudsModel.BUDS3_PRO.noiseModes
        )
        assertEquals(
            listOf(
                GalaxyBudsNoiseMode.ANC,
                GalaxyBudsNoiseMode.OFF,
                GalaxyBudsNoiseMode.AMBIENT
            ),
            GalaxyBudsModel.BUDS2.noiseModes
        )
        assertEquals(
            listOf(
                GalaxyBudsNoiseMode.OFF,
                GalaxyBudsNoiseMode.ANC
            ),
            GalaxyBudsModel.BUDS3.noiseModes
        )
    }

    @Test
    fun `only original Buds has no case battery`() {
        // 2026-12-23 fridaymgr REA + SM-R170 manual: the
        // 2019 Buds reports L/R only; case level is LED
        // bands on the case itself. Buds+ onward report a
        // real case percent, so the simulator/UI hide the
        // case row for BUDS and only BUDS.
        assertFalse(GalaxyBudsModel.BUDS.reportsCaseBattery)
        assertTrue(GalaxyBudsModel.BUDS_PLUS.reportsCaseBattery)
        for (model in GalaxyBudsSimulator.models) {
            assertEquals(
                model != GalaxyBudsModel.BUDS,
                model.reportsCaseBattery
            )
        }
    }
}
