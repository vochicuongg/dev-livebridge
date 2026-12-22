package com.kakao.taxi.liveupdate

import android.app.NotificationManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertsChannelPolicyTest {

    @Test fun alertsChannelIsDefaultImportanceSoItDoesNotPopUp() {
        // IMPORTANCE_HIGH heads-up/peeks and auto-opens the Now Bar
        // on Samsung; DEFAULT still sounds and lands in the shade.
        assertEquals(
            NotificationManager.IMPORTANCE_DEFAULT,
            LiveUpdateNotifier.alertsChannelImportance()
        )
    }

    @Test fun alertsChannelIdMovedPastHighImportanceV3() {
        assertEquals("livebridge_alerts_v4", LiveUpdateNotifier.ALERTS_CHANNEL_ID)
        assertFalse(
            LiveUpdateNotifier.LEGACY_ALERTS_CHANNEL_IDS.contains(
                LiveUpdateNotifier.ALERTS_CHANNEL_ID
            )
        )
    }

    @Test fun everyLegacyAlertsVariantIsDeletedOnMigrate() {
        val legacy = LiveUpdateNotifier.LEGACY_ALERTS_CHANNEL_IDS
        listOf("v1", "v2", "v3").forEach { version ->
            listOf("", "_sound", "_vibration", "_sound_vibration").forEach { suffix ->
                assertTrue(
                    "missing livebridge_alerts_$version$suffix",
                    legacy.contains("livebridge_alerts_$version$suffix")
                )
            }
        }
        assertEquals(12, legacy.size)
        assertEquals(legacy.size, legacy.toSet().size)
    }
}
