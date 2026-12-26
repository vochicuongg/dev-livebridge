package com.kakao.taxi.liveupdate

/**
 * Round 594: Buds Core stale-SPP provisional recovery stays
 * Core-only. Round 598: owner Buds3 open-lid flap proved the
 * twin representative rank is shared: a stale explicit-
 * disconnect twin must never beat the visible/live twin.
 */
internal object GalaxyBudsCapsuleVisibilityPolicy {

    fun isVisible(device: ConnectedDeviceInfo): Boolean {
        if (device.budsExplicitDisconnect) return false
        if (device.budsLidClosed &&
            device.budsInCaseLeft && device.budsInCaseRight
        ) {
            return false
        }
        if (!device.budsDetailKnown) return true
        if (device.budsSessionConnected || device.budsSessionGrace) {
            return device.budsBatteryLeft != null ||
                device.budsBatteryRight != null
        }
        // Core-only: stale SPP detail/session gone, but stack
        // still lists pair connected; keep provisional pill.
        // Other models retain pre-594 hide.
        return device.budsModel == GalaxyBudsModel.BUDS_CORE
    }

    private fun representativeRank(
        device: ConnectedDeviceInfo
    ): List<Int> = listOf(
        if (isVisible(device)) 1 else 0,
        if (device.hasBudsDetail &&
            (device.budsSessionConnected ||
                device.budsSessionGrace)
        ) 1 else 0,
        if (device.hasBudsDetail) 1 else 0,
        if (!device.budsExplicitDisconnect) 1 else 0,
        if (device.batteryLevel != null) 1 else 0,
        if (device.budsModel != null &&
            device.budsModel != GalaxyBudsModel.UNKNOWN
        ) 1 else 0,
        if (device.budsDetailKnown) 1 else 0
    )

    fun representative(
        group: List<ConnectedDeviceInfo>
    ): ConnectedDeviceInfo {
        return group.maxWithOrNull { a, b ->
            val ra = representativeRank(a)
            val rb = representativeRank(b)
            var result = 0
            for (i in ra.indices) {
                if (ra[i] != rb[i]) {
                    result = ra[i].compareTo(rb[i])
                    break
                }
            }
            result
        } ?: group.first()
    }
}
