package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceControlLeaseTest {

    private fun buds(
        address: String,
        model: GalaxyBudsModel = GalaxyBudsModel.BUDS3
    ) = DeviceControlTarget(
        capsuleKey = "buds:$address:${model.name}",
        kind = ConnectedDeviceKind.BUDS,
        address = address,
        budsModel = model
    )

    private fun watch(address: String) = DeviceControlTarget(
        capsuleKey = "addr:$address",
        kind = ConnectedDeviceKind.WATCH,
        address = address
    )

    private fun band(address: String) = DeviceControlTarget(
        capsuleKey = "addr:$address",
        kind = ConnectedDeviceKind.BAND,
        address = address
    )

    @Test fun disabledBudsReleasesWhileEnabledWatchRetains() {
        // Round 433 owner case: turning Buds Now Bar off must
        // yield Buds control without the master switch and
        // without disturbing another enabled device.
        val plan = DeviceControlLeasePolicy.plan(
            listOf(
                buds("AA:01") to false,
                watch("AA:02") to true,
                band("AA:03") to false
            )
        )
        assertEquals(listOf(watch("AA:02")), plan.retain)
        assertEquals(
            listOf(buds("AA:01"), band("AA:03")),
            plan.releaseNow
        )
    }

    @Test fun budsTwinsShareOneLeaseDecision() {
        val plan = DeviceControlLeasePolicy.plan(
            listOf(
                buds("AA:01") to false,
                buds("AA:99") to false
            )
        )
        assertEquals(1, plan.releaseNow.size)
        assertTrue(plan.retain.isEmpty())
    }

    @Test fun twoWatchesKeepSeparateLeases() {
        val plan = DeviceControlLeasePolicy.plan(
            listOf(
                watch("AA:02") to true,
                watch("AA:04") to false
            )
        )
        assertEquals(listOf(watch("AA:02")), plan.retain)
        assertEquals(listOf(watch("AA:04")), plan.releaseNow)
    }

    @Test fun managerDispatchesOnlyTheReleasedKind() {
        val released = mutableListOf<String>()
        DeviceControlLeaseManager.registerReleaseHandler(
            ConnectedDeviceKind.BAND
        ) { target, reason ->
            released += "${target.address}:$reason"
        }
        DeviceControlLeaseManager.release(
            band("AA:03"),
            DeviceControlReleaseReason.NOW_BAR_DISABLED
        )
        assertEquals(
            listOf("AA:03:NOW_BAR_DISABLED"),
            released
        )
    }
}
