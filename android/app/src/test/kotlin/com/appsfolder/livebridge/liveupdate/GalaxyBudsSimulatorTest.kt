package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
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
}
