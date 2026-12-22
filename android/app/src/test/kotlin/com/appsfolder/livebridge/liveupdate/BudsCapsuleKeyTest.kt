package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BudsCapsuleKeyTest {

    @Test fun unknownTwinKeyAndVariantsCoverLegacyForms() {
        // Round 402: the LE twin can report UNKNOWN while the
        // classic entry reports BUDS3. Its stored toggle key
        // must still match the pair through the variant set.
        val twin = ConnectedDeviceInfo(
            address = "AA:BB:CC:DD:EE:01",
            name = "Buds3 của Chí Cường",
            kind = ConnectedDeviceKind.BUDS,
            budsModel = GalaxyBudsModel.UNKNOWN
        )
        assertEquals(
            "buds:unknown:buds3 của chí cường",
            twin.capsuleKey
        )
        assertTrue(
            "buds:buds3 của chí cường:UNKNOWN" in
                twin.capsuleKeyVariants
        )
        assertTrue(
            "addr:AA:BB:CC:DD:EE:01" in twin.capsuleKeyVariants
        )
    }

    @Test fun nonBudsDeviceKeysByAddress() {
        val watch = ConnectedDeviceInfo(
            address = "AA:BB:CC:DD:EE:02",
            name = "Watch FE của Chí Cường",
            kind = ConnectedDeviceKind.WATCH
        )
        assertEquals("addr:AA:BB:CC:DD:EE:02", watch.capsuleKey)
    }
}
