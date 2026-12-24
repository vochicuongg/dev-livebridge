package com.locnall.kimgisa.wear

import android.app.NotificationManager
import android.content.Context
import android.util.Log
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.WearableListenerService

/**
 * Round 501: battery-only companion. It ONLY reports the watch
 * battery level/charging to the phone over the official Wearable
 * Data Layer, so the phone shows the Watch Now Bar pill. It never
 * posts notifications on the watch: phone notifications already
 * reach the watch through Samsung's own bridging, and a second
 * LiveBridge copy only competed with them (owner report).
 * Legacy notifications/channel from Rounds 484-500 are cleared.
 */
class WearLiveUpdateListenerService : WearableListenerService() {

    override fun onCreate() {
        super.onCreate()
        clearLegacyNotifications(this)
        WearBatteryReporter.schedulePeriodic(this)
    }

    override fun onMessageReceived(messageEvent: MessageEvent) {
        if (messageEvent.path == WearBatteryReporter.PATH_BATTERY_REQUEST) {
            Log.i("LiveUpdateListener", "Watch companion battery request received")
            WearBatteryReporter.schedulePeriodic(this)
            WearBatteryReporter.publish(this, force = true)
            return
        }
        super.onMessageReceived(messageEvent)
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        // Battery only: ignore every data item, just refresh
        // the percent the phone pill shows.
        WearBatteryReporter.schedulePeriodic(this)
        WearBatteryReporter.publish(this)
    }

    // Round 508: standard session lifecycle — reconnect is
    // the moment to publish a fresh battery DataItem; the
    // Data Layer persists and syncs it, no manual session.
    override fun onPeerConnected(peer: Node) {
        Log.i("LiveUpdateListener", "Watch companion peer connected")
        WearBatteryReporter.schedulePeriodic(this)
        WearBatteryReporter.publish(this, force = true)
    }

    override fun onPeerDisconnected(peer: Node) {
        Log.i("LiveUpdateListener", "Watch companion peer disconnected")
    }

    companion object {
        private const val LEGACY_CHANNEL_ID = "livebridge_wear_live_updates"

        fun clearLegacyNotifications(context: Context) {
            runCatching {
                val manager = context.getSystemService(
                    Context.NOTIFICATION_SERVICE
                ) as? NotificationManager ?: return
                manager.cancelAll()
                manager.deleteNotificationChannel(LEGACY_CHANNEL_ID)
            }
        }
    }
}
