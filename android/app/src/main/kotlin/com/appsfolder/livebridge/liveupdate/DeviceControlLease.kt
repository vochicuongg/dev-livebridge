package com.kakao.taxi.liveupdate

import java.util.concurrent.ConcurrentHashMap

/**
 * Round 433: one control lease per external device.
 *
 * The per-device Now Bar toggle is also that device's control
 * switch: while it is on, LiveBridge may hold the device's
 * control channel (today the Galaxy Buds SPP session; a future
 * Watch/Band controller registers the same way). Turning that
 * one toggle off must release the channel at once so the
 * vendor app (Samsung Customize / Wearable) can take it back,
 * without turning off the master external-devices switch and
 * without disturbing any other device that stays enabled.
 *
 * An explicit toggle-off is not a disconnect flap: it never
 * waits out the Buds disconnect grace. A device that merely
 * vanishes from a scan while still enabled keeps the old
 * grace behaviour, so an open-lid flap cannot blank the pill.
 */
internal enum class DeviceControlReleaseReason {
    NOW_BAR_DISABLED,
    MASTER_DISABLED
}

internal data class DeviceControlTarget(
    val capsuleKey: String,
    val kind: ConnectedDeviceKind,
    val address: String,
    val budsModel: GalaxyBudsModel? = null
) {
    companion object {
        fun of(device: ConnectedDeviceInfo): DeviceControlTarget =
            DeviceControlTarget(
                capsuleKey = device.capsuleKey,
                kind = device.kind,
                address = device.address,
                budsModel = device.budsModel
            )
    }
}

/** Pure retain/release split, unit-tested without Android. */
internal object DeviceControlLeasePolicy {

    data class Plan(
        val retain: List<DeviceControlTarget>,
        val releaseNow: List<DeviceControlTarget>
    )

    /**
     * [devices] is the current scan with each device's own
     * Now Bar toggle state. Enabled devices retain their
     * lease; scanned-but-disabled devices release now.
     * Devices absent from the scan appear in neither list:
     * absence may be a flap, so their controller keeps its
     * existing grace/disconnect handling.
     */
    fun plan(
        devices: List<Pair<DeviceControlTarget, Boolean>>
    ): Plan {
        val retain = mutableListOf<DeviceControlTarget>()
        val releaseNow = mutableListOf<DeviceControlTarget>()
        val seen = mutableSetOf<String>()
        for ((target, enabled) in devices) {
            // LE/classic twins of one pair share a lease; the
            // first entry decides, duplicates never double-
            // release or resurrect a released lease.
            val leaseKey = leaseKey(target)
            if (!seen.add(leaseKey)) continue
            if (enabled) retain += target else releaseNow += target
        }
        return Plan(retain, releaseNow)
    }

    /**
     * Lease identity: Buds twins resolve to model level (the
     * SPP client holds one session per model), every other
     * kind keys by address so two watches/bands stay apart.
     */
    fun leaseKey(target: DeviceControlTarget): String {
        val model = target.budsModel
        return if (target.kind == ConnectedDeviceKind.BUDS &&
            model != null && model != GalaxyBudsModel.UNKNOWN
        ) {
            "buds:model:${model.name}"
        } else {
            "addr:${target.address}"
        }
    }
}

/**
 * Registry of per-kind control channels. Buds registers its
 * SPP release when a session starts; future Watch/Band
 * controllers register theirs the same way and inherit the
 * per-device toggle semantics without listener changes.
 */
internal object DeviceControlLeaseManager {

    private val releaseHandlers =
        ConcurrentHashMap<
            ConnectedDeviceKind,
            (DeviceControlTarget, DeviceControlReleaseReason) -> Unit
            >()

    fun registerReleaseHandler(
        kind: ConnectedDeviceKind,
        handler: (DeviceControlTarget, DeviceControlReleaseReason) -> Unit
    ) {
        releaseHandlers[kind] = handler
    }

    /** Releases one device's channel now; others untouched. */
    fun release(
        target: DeviceControlTarget,
        reason: DeviceControlReleaseReason
    ) {
        releaseHandlers[target.kind]?.invoke(target, reason)
    }

    fun releaseAll(
        targets: List<DeviceControlTarget>,
        reason: DeviceControlReleaseReason
    ) {
        targets.forEach { release(it, reason) }
    }
}
