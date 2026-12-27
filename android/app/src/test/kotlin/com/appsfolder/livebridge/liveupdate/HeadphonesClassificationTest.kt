package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadphonesClassificationTest {

    @Test fun otherBrandEarbudsClassifyAsHeadphones() {
        // Round 636: display-only Now Bar for non-Galaxy
        // headphones/earbuds, recognised by name even when
        // the Bluetooth class is generic.
        assertEquals(
            ConnectedDeviceKind.HEADPHONES,
            ConnectedDeviceScanner.classify("AirPods Pro", null)
        )
        assertEquals(
            ConnectedDeviceKind.HEADPHONES,
            ConnectedDeviceScanner.classify("soundcore K20i", null)
        )
        assertEquals(
            ConnectedDeviceKind.HEADPHONES,
            ConnectedDeviceScanner.classify("Redmi Buds 5", null)
        )
        assertEquals(
            ConnectedDeviceKind.HEADPHONES,
            ConnectedDeviceScanner.classify("WH-1000XM5", null)
        )
        assertTrue(
            ConnectedDeviceScanner.isHeadphonesName("JBL Tune Buds")
        )
    }

    @Test fun watchAndSpeakerNamesAreNotHeadphones() {
        assertFalse(
            ConnectedDeviceScanner.isHeadphonesName("Galaxy Watch FE")
        )
        assertEquals(
            ConnectedDeviceKind.WATCH,
            ConnectedDeviceScanner.classify("Galaxy Watch FE", null)
        )
        assertFalse(
            ConnectedDeviceScanner.isHeadphonesName("Living Room Speaker")
        )
        assertFalse(
            ConnectedDeviceScanner.isHeadphonesName(
                "soundcore Motion Speaker"
            )
        )
    }

    @Test fun headphonesToggleKeySurvivesTwinAddressChange() {
        val classic = ConnectedDeviceInfo(
            address = "AA:BB:CC:DD:EE:01",
            name = "soundcore K20i",
            kind = ConnectedDeviceKind.HEADPHONES
        )
        val leTwin = classic.copy(address = "AA:BB:CC:DD:EE:02")
        assertEquals(classic.capsuleKey, leTwin.capsuleKey)
        assertTrue(
            "addr:AA:BB:CC:DD:EE:01" in classic.capsuleKeyVariants
        )
    }
}
