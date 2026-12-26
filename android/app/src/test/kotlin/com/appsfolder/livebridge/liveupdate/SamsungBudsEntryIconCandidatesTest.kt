package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SamsungBudsEntryIconCandidatesTest {

    @Test fun everyEntryProbesSystemUiThenSamsungManagers() {
        val entries = listOf(
            "EQUALIZER", "TOUCH_CONTROLS", "IN_EAR_DETECTION",
            "FIND_EARBUDS", "AUDIO", "AUDIO_360", "VOICE_CONTROLS",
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

    @Test fun twoToneDiscKeepsDarkGlyphNotWhiteCircle() {
        // 10x10 light disc, dark glyph block in centre:
        // the Round 617 SRC_IN tint made this a solid
        // white circle; the mask must keep only glyph.
        val white = (0xFF shl 24) or 0xFFFFFF
        val black = (0xFF shl 24)
        val pixels = IntArray(100) { white }
        for (y in 3..6) for (x in 4..5) pixels[y * 10 + x] = black
        val masked = SamsungDeviceIcons.entryIconMaskPixels(
            pixels, 10, 10, white
        )
        assertNotNull(masked)
        val opaque = masked!!.count { (it ushr 24) >= 128 }
        assertEquals(8, opaque)
    }

    @Test fun singleColourGlyphKeepsAlphaMask() {
        val white = (0xFF shl 24) or 0xFFFFFF
        val pixels = IntArray(100)
        for (y in 2..7) for (x in 4..5) pixels[y * 10 + x] = white
        val masked = SamsungDeviceIcons.entryIconMaskPixels(
            pixels, 10, 10, white
        )
        assertNotNull(masked)
        assertEquals(12, masked!!.count { (it ushr 24) >= 128 })
    }

    @Test fun solidRenderFallsThroughToNextCandidate() {
        val white = (0xFF shl 24) or 0xFFFFFF
        assertNull(
            SamsungDeviceIcons.entryIconMaskPixels(
                IntArray(100) { white }, 10, 10, white
            )
        )
        assertNull(
            SamsungDeviceIcons.entryIconMaskPixels(
                IntArray(100), 10, 10, white
            )
        )
    }

    @Test fun colouredDiscKeepsWhiteGlyphNotWhiteCircle() {
        // Real Buds3 PNG shape: teal disc + white glyph.
        val teal = (0xFF shl 24) or 0x35BAAA
        val white = (0xFF shl 24) or 0xFFFFFF
        val pixels = IntArray(100) { teal }
        for (y in 3..6) for (x in 4..5) pixels[y * 10 + x] = white
        val masked = SamsungDeviceIcons.entryIconMaskPixels(
            pixels, 10, 10, white
        )
        assertNotNull(masked)
        assertEquals(8, masked!!.count { (it ushr 24) >= 128 })
    }

    @Test fun lightGreyDiscWhiteGlyphLandsFullWhite() {
        // Round 623: Find-my-earbuds shape — light-grey
        // disc + white glyph. Raw distance scaling left
        // the glyph at partial alpha (grey beside the
        // white icons); normalized mask must land the
        // glyph core at full alpha.
        val grey = (0xFF shl 24) or 0xC8C8C8
        val white = (0xFF shl 24) or 0xFFFFFF
        val pixels = IntArray(100) { grey }
        for (y in 3..6) for (x in 4..5) pixels[y * 10 + x] = white
        val masked = SamsungDeviceIcons.entryIconMaskPixels(
            pixels, 10, 10, white
        )
        assertNotNull(masked)
        assertEquals(8, masked!!.count { (it ushr 24) == 0xFF })
        assertTrue(masked.all { (it and 0x00FFFFFF) == 0xFFFFFF })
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
