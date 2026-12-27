package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OtherHeadphonesThemeTest {
    @Test
    fun lightDiscSinksWhiteIconSoItFlipsBlack() {
        // Round 638: Cường's PNG icon is #FFFFFF. Samsung's
        // host does not recolour it (Round 558 proved the
        // white Watch glyph sinks into light discs), so a
        // light custom colour must flip the icon to black.
        for (light in listOf(
            0xFFFFFFFF.toInt(), // white disc: icon invisible
            0xFFD6BE96.toInt(), // cream
            0xFFE3C341.toInt(), // light yellow
            0xFF8F9BA8.toInt()  // silver
        )) {
            assertTrue(
                "expected black icon on " +
                    Integer.toHexString(light),
                OtherHeadphonesTheme.useBlackIcon(light)
            )
        }
    }

    @Test
    fun darkAndDefaultDiscsKeepWhiteIcon() {
        for (dark in listOf(
            OtherHeadphonesTheme.DEFAULT_BLUE, // #2E7CF6
            0xFFE53935.toInt(), // low-battery red override
            0xFF383D42.toInt(), // charcoal
            0xFF2B5DB1.toInt(), // sapphire
            0xFF000000.toInt()  // black disc
        )) {
            assertFalse(
                "expected white icon on " +
                    Integer.toHexString(dark),
                OtherHeadphonesTheme.useBlackIcon(dark)
            )
        }
    }

    @Test
    fun colourMapSurvivesNamesWithDelimiters() {
        // Bluetooth names may contain ';' and '=', which the
        // plain Watch entry list cannot carry; the encoded
        // key must round-trip them exactly.
        val colors = mapOf(
            "headphones:soundcore r50i; pro=1" to
                0xFF123456.toInt(),
            "headphones:sony wh-1000xm5" to
                0xFFFFFFFF.toInt()
        )
        assertEquals(
            colors,
            OtherHeadphonesTheme.decodeEntries(
                OtherHeadphonesTheme.encodeEntries(colors)
            )
        )
        assertEquals(
            emptyMap<String, Int>(),
            OtherHeadphonesTheme.decodeEntries(null)
        )
        assertEquals(
            emptyMap<String, Int>(),
            OtherHeadphonesTheme.decodeEntries("garbage;;=x")
        )
    }
}
