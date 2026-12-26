package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GalaxyBudsCapsuleVisibilityPolicyTest {

    private val models13 = GalaxyBudsModel.entries
        .filter { it != GalaxyBudsModel.UNKNOWN }

    private fun device(
        model: GalaxyBudsModel,
        address: String = "AA:BB:CC:DD:EE:01",
        batteryLevel: Int? = 100,
        detailKnown: Boolean = false,
        sessionConnected: Boolean = false,
        explicitDisconnect: Boolean = false,
        lidClosed: Boolean = false,
        left: Int? = null,
        right: Int? = null
    ) = ConnectedDeviceInfo(
        address = address,
        name = "Buds của Dương",
        kind = ConnectedDeviceKind.BUDS,
        batteryLevel = batteryLevel,
        budsModel = model,
        budsBatteryLeft = left,
        budsBatteryRight = right,
        budsDetailKnown = detailKnown,
        budsSessionConnected = sessionConnected,
        budsExplicitDisconnect = explicitDisconnect,
        budsLidClosed = lidClosed,
        budsInCaseLeft = lidClosed,
        budsInCaseRight = lidClosed
    )

    @Test
    fun `all 13 lines provisional pill before SPP detail`() {
        assertEquals(13, models13.size)
        for (model in models13) {
            assertTrue(
                model.name,
                GalaxyBudsCapsuleVisibilityPolicy.isVisible(
                    device(model)
                )
            )
        }
    }

    @Test
    fun `only Buds Core stale SPP keeps provisional pill`() {
        for (model in models13) {
            val visible = GalaxyBudsCapsuleVisibilityPolicy.isVisible(
                device(
                    model,
                    detailKnown = true,
                    sessionConnected = false
                )
            )
            if (model == GalaxyBudsModel.BUDS_CORE) {
                assertTrue(model.name, visible)
            } else {
                assertFalse(model.name, visible)
            }
        }
    }

    @Test
    fun `only Buds Core connected twin beats stale twin`() {
        for (model in models13) {
            val stale = device(
                model,
                address = "AA:BB:CC:DD:EE:02",
                detailKnown = true,
                explicitDisconnect = true,
                left = 100,
                right = 100
            )
            val connected = device(model)
            assertEquals(
                model.name,
                if (model == GalaxyBudsModel.BUDS_CORE) {
                    connected
                } else {
                    stale
                },
                GalaxyBudsCapsuleVisibilityPolicy.representative(
                    listOf(stale, connected)
                )
            )
        }
    }

    @Test
    fun `explicit disconnect and closed case still hide`() {
        for (model in models13) {
            assertFalse(
                model.name,
                GalaxyBudsCapsuleVisibilityPolicy.isVisible(
                    device(model, explicitDisconnect = true)
                )
            )
            assertFalse(
                model.name,
                GalaxyBudsCapsuleVisibilityPolicy.isVisible(
                    device(
                        model,
                        detailKnown = true,
                        sessionConnected = true,
                        lidClosed = true
                    )
                )
            )
            assertFalse(
                model.name,
                GalaxyBudsCapsuleVisibilityPolicy.isVisible(
                    device(
                        model,
                        detailKnown = true,
                        sessionConnected = true
                    )
                )
            )
        }
    }
}
