package com.kakao.taxi.liveupdate

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupBackupTest {
    @Test fun setupStoresExcludeAddressesAndSecrets() {
        assertTrue(SetupBackup.isAllowedKey(
            "live_bridge_prefs", "enabled_device_capsule_keys"))
        assertTrue(SetupBackup.isAllowedKey(
            "live_bridge_prefs", "watch_theme_colors_v1"))
        assertFalse(SetupBackup.isAllowedKey(
            "live_bridge_prefs", "watch_device_codes_v1"))
        assertFalse(SetupBackup.isAllowedKey(
            "live_bridge_prefs", "auth_token"))
        assertTrue(SetupBackup.isAllowedKey(
            "buds_eq", "BUDS3|bands"))
        assertFalse(SetupBackup.isAllowedKey(
            "buds_eq", "AA:BB:CC:DD:EE:FF|BUDS3|bands"))
        assertTrue(SetupBackup.isAllowedKey(
            "buds_feature_settings", "SIM_BUDS3_inEar"))
        assertTrue(SetupBackup.isAllowedKey(
            "buds_simulator", "eqBands_BUDS3"))
        assertFalse(SetupBackup.isAllowedKey("buds_snapshot", "x"))
    }

    @Test fun eqEditOutsideCustomIsBlocked() {
        assertFalse(GalaxyBudsSppClient.canEditCustomEq(2, true, false))
        assertFalse(GalaxyBudsSppClient.canEditCustomEq(null, false, false))
        assertTrue(GalaxyBudsSppClient.canEditCustomEq(6, true, false))
        assertTrue(GalaxyBudsSppClient.canEditCustomEq(2, true, true))
    }
}
