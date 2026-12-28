package com.kakao.taxi.liveupdate

import android.app.NotificationManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NowBarCapsuleChannelPolicyTest {
    @Test
    fun nonBudsChannelsAreFreshDefaultImportanceSoTheyDoNotPeek() {
        // Round 432: only Alerts was DEFAULT; progress/media/
        // calls/smart/OTP/bypass/misc/notification-capsule and
        // charging/devices were HIGH, so auto-open depended on
        // the source app's route. Fresh ids are required because
        // Android will not lower an existing HIGH channel.
        assertEquals(
            "livebridge_charging_info_v6",
            LiveUpdateNotifier.CHARGING_INFO_CHANNEL_ID
        )
        assertEquals(
            "livebridge_connected_devices_v4",
            LiveUpdateNotifier.CONNECTED_DEVICES_CHANNEL_ID
        )
        assertEquals(
            NotificationManager.IMPORTANCE_DEFAULT,
            LiveUpdateNotifier.capsuleChannelImportance()
        )
        assertEquals(
            NotificationManager.IMPORTANCE_DEFAULT,
            LiveUpdateNotifier.alertsChannelImportance()
        )
    }

    @Test
    fun everyLegacyHighImportanceRouteIsMigrated() {
        val legacy = LiveUpdateNotifier.LEGACY_HIGH_IMPORTANCE_CHANNEL_IDS
        listOf(
            "livebridge_promoted_updates",
            "livebridge_progress_notifications",
            "livebridge_otp_codes",
            "livebridge_smart_conversions",
            "livebridge_media_playback",
            "livebridge_calls",
            "livebridge_network_connections",
            "livebridge_miscellaneous_conversions",
            "livebridge_notification_capsule",
            "livebridge_charging_info_v3",
            "livebridge_charging_info_v4",
            "livebridge_charging_info_v5",
            "livebridge_buds_nowbar_v1",
            "livebridge_watch_nowbar_v1",
            "livebridge_fit_nowbar_v1",
            "livebridge_headphones_nowbar_v1",
            "livebridge_connected_devices_v3",
            "livebridge_bypass_applications"
        ).forEach { assertTrue("missing $it", legacy.contains(it)) }
        assertEquals(legacy.size, legacy.toSet().size)
        assertFalse(legacy.contains(LiveUpdateNotifier.CHARGING_INFO_CHANNEL_ID))
        assertFalse(legacy.contains(LiveUpdateNotifier.CONNECTED_DEVICES_CHANNEL_ID))
        assertFalse(legacy.contains(LiveUpdateNotifier.BUDS_CAPSULE_CHANNEL_ID))
    }

    @Test
    fun trioIsDefaultSoOtherNowBarsAreNotSwallowed() {
        // Round 652: silent IMPORTANCE_MAX trio swallowed/
        // hid other Now Bars (messages etc.). Fresh DEFAULT
        // channel ids; sortKeys/anchors still order the trio
        // among themselves in the unlocked shade.
        assertEquals(
            "livebridge_headphones_nowbar_v2",
            LiveUpdateNotifier.HEADPHONES_CAPSULE_CHANNEL_ID
        )
        assertEquals(
            "livebridge_watch_nowbar_v2",
            LiveUpdateNotifier.WATCH_CAPSULE_CHANNEL_ID
        )
        assertEquals(
            "livebridge_fit_nowbar_v2",
            LiveUpdateNotifier.FIT_CAPSULE_CHANNEL_ID
        )
        assertEquals(
            NotificationManager.IMPORTANCE_DEFAULT,
            LiveUpdateNotifier.trioCapsuleChannelImportance()
        )
        assertEquals(
            LiveUpdateNotifier.capsuleChannelImportance(),
            LiveUpdateNotifier.trioCapsuleChannelImportance()
        )
        assertTrue(
            LiveUpdateNotifier.trioCapsuleChannelImportance() <
                NotificationManager.IMPORTANCE_HIGH
        )
    }

    @Test
    fun budsCapsuleChannelIsDefaultBlueTier() {
        assertEquals(
            "livebridge_buds_nowbar_v2",
            LiveUpdateNotifier.BUDS_CAPSULE_CHANNEL_ID
        )
        assertEquals(
            NotificationManager.IMPORTANCE_DEFAULT,
            LiveUpdateNotifier.budsCapsuleChannelImportance()
        )
    }
}
