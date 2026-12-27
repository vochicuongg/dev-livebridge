package com.kakao.taxi.liveupdate

import java.util.Locale

/**
 * Round 642: headphones Now Bar setup is general, with no
 * distinction between Galaxy Buds and Tai nghe khác.
 *
 * The first manual headphones setup readies every Bluetooth
 * headphone pair in both directions. This deliberately
 * applies to installs that enabled a pair before this round:
 * a stored Buds key readies SOUNDPEATS after switching away
 * from Buds, and a stored Tai nghe khác key readies Galaxy
 * Buds after switching back, with no fresh toggle per pair.
 * A new user still enables the first headphones pair by
 * hand during setup; that manual setup then readies the
 * next pair the same way.
 *
 * An explicit OFF for one pair is stored as an opt-out and
 * wins over the inherited general setup, whichever side of
 * the Buds/Tai nghe khác line that pair sits on. Fresh
 * installs still default every device OFF: with no stored
 * headphones key, nothing is inherited. Watch/Fit and other
 * device kinds never count as a headphones setup and never
 * inherit one.
 */
internal object HeadphonesCapsuleEnablePolicy {

    fun isEnabled(
        device: ConnectedDeviceInfo,
        enabledKeys: Set<String>,
        disabledKeys: Set<String>
    ): Boolean {
        if (!isHeadphones(device)) {
            return matches(device, enabledKeys)
        }
        // An exact opt-out for this pair wins outright. A
        // variant-form opt-out (old UNKNOWN/name key) only
        // blocks inheritance below, so re-enabling the pair
        // under its canonical key is never trapped by a
        // stale variant left in the disabled set.
        if (device.capsuleKey in disabledKeys) return false
        if (matches(device, enabledKeys)) return true
        if (matches(device, disabledKeys)) return false
        return enabledKeys.any(::isManualHeadphonesSetupKey)
    }

    /** Key-only form, kept consistent with the device form. */
    fun isEnabled(
        capsuleKey: String,
        enabledKeys: Set<String>,
        disabledKeys: Set<String>
    ): Boolean {
        if (!isHeadphonesKey(capsuleKey)) {
            return capsuleKey in enabledKeys
        }
        if (capsuleKey in disabledKeys) return false
        if (capsuleKey in enabledKeys) return true
        if (capsuleKey.startsWith("headphones:")) {
            val name = capsuleKey.removePrefix("headphones:")
            if (disabledKeys.any { isOtherHeadphonesKey(it, name) }) {
                return false
            }
        }
        return enabledKeys.any(::isManualHeadphonesSetupKey)
    }

    /**
     * Every stored key that belongs to this Tai nghe khác
     * pair, including the old misread Galaxy Buds UNKNOWN
     * forms. Toggling the pair cleans these from both sets
     * before recording the new explicit choice.
     */
    fun isOtherHeadphonesKey(key: String, normalizedName: String): Boolean =
        key == "headphones:$normalizedName" ||
            key == "buds:unknown:$normalizedName" ||
            key.startsWith("buds:$normalizedName:")

    private fun isHeadphones(device: ConnectedDeviceInfo): Boolean =
        device.kind == ConnectedDeviceKind.BUDS ||
            device.kind == ConnectedDeviceKind.HEADPHONES ||
            device.budsModel != null

    private fun isHeadphonesKey(key: String): Boolean =
        (key.startsWith("buds:") || key.startsWith("headphones:")) &&
            !key.contains(GalaxyBudsSimulator.ADDRESS)

    private fun matches(
        device: ConnectedDeviceInfo,
        keys: Set<String>
    ): Boolean {
        if (keys.isEmpty()) return false
        if (device.capsuleKeyVariants.any { it in keys }) {
            return true
        }
        // Legacy name+model key stored under either twin's
        // name (alias vs raw): any key ending in this model
        // counts, as does any "buds:<this name>:<anything>".
        // The model form also keeps an explicit Buds opt-out
        // effective on the LE twin entry, whose scan address
        // differs from the resolved address in the stored
        // canonical key; the island already groups known
        // Buds by model, so this stays consistent with it.
        val model = device.budsModel
        if (model != null &&
            model != GalaxyBudsModel.UNKNOWN &&
            keys.any {
                it.startsWith("buds:") &&
                    it.endsWith(":${model.name}")
            }
        ) {
            return true
        }
        val name = device.name?.trim()
            ?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotEmpty() }
            ?: return false
        return keys.any {
            it.startsWith("buds:$name:") ||
                (device.kind == ConnectedDeviceKind.HEADPHONES &&
                    isOtherHeadphonesKey(it, name))
        }
    }

    private fun isManualHeadphonesSetupKey(key: String): Boolean =
        isHeadphonesKey(key)
}
