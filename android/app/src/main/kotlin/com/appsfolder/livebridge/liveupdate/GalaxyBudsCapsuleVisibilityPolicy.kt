package com.kakao.taxi.liveupdate

/**
 * Round 594: only Buds Core has been reported with toggle on,
 * stack battery 100% and no Buds pill while Watch showed.
 * Buds3 and other users' models are working, so recovery is
 * scoped to BUDS_CORE. Audit found no Core-specific fault in
 * model/device IDs (322/323), SPP_NEW UUID, OFF/AMBIENT/ANC
 * modes, icon candidates or catalog; those paths are shared
 * with Buds FE. Other models keep exact pre-594 behaviour.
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
        device: ConnectedDeviceInfo,
        coreGroup: Boolean
    ): List<Int> = if (coreGroup) {
        listOf(
            if (isVisible(device)) 1 else 0,
            if (device.hasBudsDetail &&
                (device.budsSessionConnected ||
                    device.budsSessionGrace)
            ) 1 else 0,
            if (device.batteryLevel != null) 1 else 0,
            if (device.budsModel != null &&
                device.budsModel != GalaxyBudsModel.UNKNOWN
            ) 1 else 0,
            if (device.budsDetailKnown) 1 else 0
        )
    } else {
        // Exact pre-594 rank for every non-Core pair.
        listOf(
            if (device.hasBudsDetail) 1 else 0,
            if (device.budsDetailKnown) 1 else 0,
            if (device.budsExplicitDisconnect) 1 else 0,
            if (device.batteryLevel != null) 1 else 0,
            if (device.budsModel != GalaxyBudsModel.UNKNOWN) 1 else 0
        )
    }

    fun representative(
        group: List<ConnectedDeviceInfo>
    ): ConnectedDeviceInfo {
        val coreGroup = group.any {
            it.budsModel == GalaxyBudsModel.BUDS_CORE
        }
        return group.maxWithOrNull { a, b ->
            val ra = representativeRank(a, coreGroup)
            val rb = representativeRank(b, coreGroup)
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
