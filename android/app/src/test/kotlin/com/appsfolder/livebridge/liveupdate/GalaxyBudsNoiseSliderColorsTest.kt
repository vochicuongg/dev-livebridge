package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class GalaxyBudsNoiseSliderColorsTest {

    @Test fun darkModePaletteIsUnchanged() {
        assertEquals(
            0xFF3E3E3E.toInt(),
            GalaxyBudsNoiseSliderColors.inactive(nightMode = true)
        )
        assertEquals(
            0xFFFAFAFF.toInt(),
            GalaxyBudsNoiseSliderColors.label(nightMode = true)
        )
        assertEquals(
            0xFFFFFFFF.toInt(),
            GalaxyBudsNoiseSliderColors.icon(
                nightMode = true, selectionWeight = 0f
            )
        )
    }

    @Test fun lightModeLabelsAndIconsAreDark() {
        // Round 648 screenshot: inactive buttons were
        // near-black with white labels on a pale card.
        assertEquals(
            0xFFDDE3EA.toInt(),
            GalaxyBudsNoiseSliderColors.inactive(nightMode = false)
        )
        assertEquals(
            0xFF343A42.toInt(),
            GalaxyBudsNoiseSliderColors.label(nightMode = false)
        )
        assertEquals(
            0xFF343A42.toInt(),
            GalaxyBudsNoiseSliderColors.icon(
                nightMode = false, selectionWeight = 0f
            )
        )
        // Selected blue button keeps the white icon and
        // blue label in both themes.
        assertEquals(
            0xFFFFFFFF.toInt(),
            GalaxyBudsNoiseSliderColors.icon(
                nightMode = false, selectionWeight = 1f
            )
        )
        assertEquals(
            GalaxyBudsNoiseSliderColors.SELECTED,
            GalaxyBudsNoiseSliderColors.lerpColor(
                GalaxyBudsNoiseSliderColors.label(nightMode = false),
                GalaxyBudsNoiseSliderColors.SELECTED,
                1f
            )
        )
        assertNotEquals(
            GalaxyBudsNoiseSliderColors.inactive(nightMode = false),
            GalaxyBudsNoiseSliderColors.label(nightMode = false)
        )
    }

    @Test fun lockedLightLabelsTurnNearWhiteOnlyWhenLocked() {
        // Round 649: unlocked Light shade stays Round 648
        // dark labels/no halo; the deep-blue Light lock
        // card gets near-white labels, light-blue selected
        // label and the dark halo. Inactive circles/icons
        // keep the confirmed Light palette either way.
        assertEquals(
            0xFF343A42.toInt(),
            GalaxyBudsNoiseSliderColors.label(
                nightMode = false, locked = false
            )
        )
        assertEquals(
            0xFFFAFAFF.toInt(),
            GalaxyBudsNoiseSliderColors.label(
                nightMode = false, locked = true
            )
        )
        assertEquals(
            GalaxyBudsNoiseSliderColors.SELECTED,
            GalaxyBudsNoiseSliderColors.selectedLabel(
                nightMode = false, locked = false
            )
        )
        assertEquals(
            0xFF9CC2FF.toInt(),
            GalaxyBudsNoiseSliderColors.selectedLabel(
                nightMode = false, locked = true
            )
        )
        assertEquals(
            GalaxyBudsNoiseSliderColors.DARK_LABEL_HALO,
            GalaxyBudsNoiseSliderColors.labelHalo(
                nightMode = false, selectionWeight = 0f,
                locked = true
            )
        )
        assertEquals(
            0xFFDDE3EA.toInt(),
            GalaxyBudsNoiseSliderColors.inactive(nightMode = false)
        )
    }

    @Test fun darkLabelHaloOnlyForUnselectedDarkLabels() {
        // Translucent lock/shade card can pale over a
        // bright wallpaper even in Dark Mode.
        assertEquals(
            GalaxyBudsNoiseSliderColors.DARK_LABEL_HALO,
            GalaxyBudsNoiseSliderColors.labelHalo(
                nightMode = true, selectionWeight = 0f
            )
        )
        assertEquals(
            0,
            GalaxyBudsNoiseSliderColors.labelHalo(
                nightMode = true, selectionWeight = 1f
            )
        )
        assertEquals(
            0,
            GalaxyBudsNoiseSliderColors.labelHalo(
                nightMode = false, selectionWeight = 0f
            )
        )
        val fading = GalaxyBudsNoiseSliderColors.labelHalo(
            nightMode = true, selectionWeight = 0.5f
        )
        assertEquals(89, fading ushr 24)
        assertEquals(
            GalaxyBudsNoiseSliderColors.DARK_LABEL_HALO and
                0x00FFFFFF,
            fading and 0x00FFFFFF
        )
    }
}
