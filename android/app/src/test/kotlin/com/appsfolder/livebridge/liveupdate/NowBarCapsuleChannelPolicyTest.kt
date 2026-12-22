package com.appsfolder.livebridge.liveupdate

import android.app.NotificationManager
import org.junit.Assert.assertEquals
import org.junit.Test

class NowBarCapsuleChannelPolicyTest {
    @Test
    fun capsuleChannelsAreFreshHighImportance() {
        assertEquals(
            "livebridge_charging_info_v3",
            LiveUpdateNotifier.CHARGING_INFO_CHANNEL_ID
        )
        assertEquals(
            "livebridge_connected_devices_v3",
            LiveUpdateNotifier.CONNECTED_DEVICES_CHANNEL_ID
        )
        assertEquals(
            NotificationManager.IMPORTANCE_HIGH,
            LiveUpdateNotifier.capsuleChannelImportance()
        )
    }
}
