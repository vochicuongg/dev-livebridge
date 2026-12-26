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

    @Test fun touchLockedJsonDropsWrongModelAndType() {
        val store = "buds_feature_settings"
        // Tap model + boolean: the real setting survives.
        assertFalse(SetupBackup.shouldDropTouchLockedJson(
            store, "BUDS2_touchLocked", "boolean", true))
        assertFalse(SetupBackup.shouldDropTouchLockedJson(
            store, "SIM_BUDS_CORE_touchLocked", "boolean", false))
        // Pinch / UNKNOWN / unrecognised model: stale.
        assertTrue(SetupBackup.shouldDropTouchLockedJson(
            store, "BUDS3_touchLocked", "boolean", true))
        assertTrue(SetupBackup.shouldDropTouchLockedJson(
            store, "SIM_BUDS4_PRO_touchLocked", "boolean", true))
        assertTrue(SetupBackup.shouldDropTouchLockedJson(
            store, "UNKNOWN_touchLocked", "boolean", true))
        assertTrue(SetupBackup.shouldDropTouchLockedJson(
            store, "NOPE_touchLocked", "boolean", true))
        // Wrong type would crash boolean pref reads.
        assertTrue(SetupBackup.shouldDropTouchLockedJson(
            store, "BUDS2_touchLocked", "int", 1))
        assertTrue(SetupBackup.shouldDropTouchLockedJson(
            store, "BUDS2_touchLocked", "boolean", "true"))
        assertTrue(SetupBackup.shouldDropTouchLockedJson(
            store, "BUDS2_touchLocked", null, null))
        // Other keys/stores are untouched by the lock rule.
        assertFalse(SetupBackup.shouldDropTouchLockedJson(
            store, "BUDS3_mediaControls", "boolean", true))
        assertFalse(SetupBackup.shouldDropTouchLockedJson(
            "buds_simulator", "BUDS3_touchLocked", "int", 1))
    }

    @Test fun touchLockedExportFiltersStale() {
        val store = "buds_feature_settings"
        assertFalse(SetupBackup.shouldDropTouchLockedExport(
            store, "BUDS2_touchLocked", true))
        assertTrue(SetupBackup.shouldDropTouchLockedExport(
            store, "BUDS3_touchLocked", true))
        assertTrue(SetupBackup.shouldDropTouchLockedExport(
            store, "SIM_BUDS3_FE_touchLocked", false))
        assertTrue(SetupBackup.shouldDropTouchLockedExport(
            store, "BUDS2_touchLocked", 1))
        assertFalse(SetupBackup.shouldDropTouchLockedExport(
            store, "BUDS3_mediaControls", true))
    }

    @Test fun eqEditOutsideCustomIsBlocked() {
        assertFalse(GalaxyBudsSppClient.canEditCustomEq(2, true, false))
        assertFalse(GalaxyBudsSppClient.canEditCustomEq(null, false, false))
        assertTrue(GalaxyBudsSppClient.canEditCustomEq(6, true, false))
        assertTrue(GalaxyBudsSppClient.canEditCustomEq(2, true, true))
    }
}
