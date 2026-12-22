package com.kakao.taxi.liveupdate

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalDevicesDefaultTest {

    @Test fun freshInstallDefaultsExternalDevicesOff() {
        // Empty prefs = fresh install / cleared data: the user
        // turns external devices on themselves.
        assertFalse(
            ConverterPrefs.externalDevicesDefaultForMissingKey(
                hasExistingPrefs = false
            )
        )
    }

    @Test fun existingInstallKeepsPreviousEffectiveOnState() {
        // Prefs already hold settings from before the default
        // changed, so a missing key was effectively ON and an
        // upgrade must not silently turn it off.
        assertTrue(
            ConverterPrefs.externalDevicesDefaultForMissingKey(
                hasExistingPrefs = true
            )
        )
    }
}
