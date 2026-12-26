package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SamsungBudsEntryIconCandidatesTest {

    @Test fun everyEntryProbesSystemUiThenSamsungManagers() {
        val entries = listOf(
            "EQUALIZER", "TOUCH_CONTROLS", "IN_EAR_DETECTION",
            "FIND_EARBUDS", "AUDIO", "HEARING_ENHANCEMENTS",
            "AUDIO_360", "NECK_STRETCH", "VOICE_CONTROLS",
            "NOTIFICATIONS", "FIT_TEST", "SEAMLESS_CONNECTION",
            "GAMING_MODE", "TIPS", "ABOUT"
        )
        for (entry in entries) {
            val candidates =
                SamsungDeviceIcons.budsEntryIconCandidates(entry)
            assertTrue(entry, candidates.isNotEmpty())
            assertEquals(
                entry,
                "com.android.systemui",
                candidates.first().first
            )
            assertTrue(
                entry,
                candidates.any {
                    it.first == "com.samsung.accessory.jellymgr"
                }
            )
            assertTrue(
                entry,
                candidates.any {
                    it.first == "com.samsung.accessory.budsunitemgr"
                }
            )
            assertEquals(
                entry,
                candidates.size,
                candidates.distinct().size
            )
        }
    }

    @Test fun buds3MenuGlyphsAreExactCandidates() {
        assertTrue(
            SamsungDeviceIcons.budsEntryIconCandidates("TOUCH_CONTROLS")
                .any { it.second == "ic_touch_controls_buds3" }
        )
        assertTrue(
            SamsungDeviceIcons.budsEntryIconCandidates("IN_EAR_DETECTION")
                .any { it.second == "ic_inear_detection_buds3" }
        )
        assertTrue(
            SamsungDeviceIcons.budsEntryIconCandidates("FIND_EARBUDS")
                .any { it.second == "ic_fme_buds3" }
        )
        assertTrue(
            SamsungDeviceIcons.budsEntryIconCandidates("SEAMLESS_CONNECTION")
                .any { it.second == "ic_earbuds_connection_buds3" }
        )
    }

    @Test fun unknownAndLightsKeepFallback() {
        assertTrue(
            SamsungDeviceIcons.budsEntryIconCandidates("EARBUD_LIGHTS")
                .isEmpty()
        )
        assertTrue(
            SamsungDeviceIcons.budsEntryIconCandidates("UNKNOWN")
                .isEmpty()
        )
    }
}
