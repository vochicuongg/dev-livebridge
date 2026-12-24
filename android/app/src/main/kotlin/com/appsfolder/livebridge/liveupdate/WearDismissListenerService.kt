package com.kakao.taxi.liveupdate

import android.util.Log
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.CapabilityInfo
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.WearableListenerService

/**
 * Round 501: receives ONLY the companion battery report
 * (/livebridge/watch/battery). No dismiss sync: the companion
 * posts no watch notifications to swipe.
 */
class WearDismissListenerService : WearableListenerService() {

    // Round 487: the companion reports the watch battery on
    // /livebridge/watch/battery (the Bluetooth stack has no
    // level for the BR/EDR Watch FE). Store it and refresh
    // the capsule so the Watch pill shows the real percent.
    override fun onDataChanged(dataEvents: DataEventBuffer) {
        var batteryChanged = false
        for (event in dataEvents) {
            val path = event.dataItem.uri.path ?: continue
            if (path != PATH_WATCH_BATTERY) continue
            if (event.type != DataEvent.TYPE_CHANGED) continue
            val map = DataMapItem.fromDataItem(event.dataItem).dataMap
            val level = map.getInt("level", -1)
            if (level !in 0..100) continue
            // Round 506: stale replayed item is history,
            // not a fresh report (watch 34%, app 84%).
            val reportedAt = map.getLong("updatedAt", 0L)
            if (reportedAt <= 0L ||
                System.currentTimeMillis() - reportedAt >
                30 * 60 * 1000L
            ) {
                Log.i(TAG, "Watch companion battery stale ignored level=$level companionVersion=${map.getInt("companionVersion", 0)}")
                continue
            }
            val prefs = ConverterPrefs(applicationContext)
            // Round 493: the companion re-reports on every
            // Data Layer event with a fresh timestamp; only a
            // real level/charging/status change may repost
            // the capsule, otherwise the Watch pill re-notifies
            // in a loop and the app badge blinks "1" (the old
            // Buds flicker). A battery report also proves the
            // companion is alive, flipping the cached status
            // so the subtitle leaves the setup state.
            // Round 494: Info level — the owner's
            // `logcat -s LiveUpdateListener:I` filter showed
            // nothing for the whole Watch path because these
            // lines were debug-only or missing.
            Log.i(
                TAG,
                "Watch companion battery received level=$level " +
                    "charging=${map.getBoolean("charging", false)}"
            )
            val levelChanged = prefs.setWatchCompanionBattery(
                level, map.getBoolean("charging", false),
                map.getLong("updatedAt", System.currentTimeMillis())
            )
            val statusChanged = prefs.setWearCompanionStatus(true, true)
            if (levelChanged || statusChanged) {
                batteryChanged = true
            }
        }
        if (batteryChanged) {
            // Round 496: post the capsule directly; the
            // snapshot sync alone died at the scan-change
            // gate because battery is not part of the scan.
            LiveUpdateNotifier.refreshWatchCapsuleCached(
                applicationContext, "battery-event"
            )
            LiveUpdateNotificationListenerService.requestSnapshotSync()
        } else {
            Log.i(
                TAG,
                "Watch capsule refresh skipped: " +
                    "battery event unchanged"
            )
        }
    }

    // Round 508: standard Wear OS session lifecycle. The
    // Data Layer owns connect/disconnect; there is no manual
    // Disconnect session to tear down. React to peer and
    // capability events instead of polling alone: on connect
    // ask for a fresh battery report, on disconnect mark the
    // companion unreachable so the pill leaves the percent
    // state honestly, on capability change re-check install.
    override fun onPeerConnected(peer: Node) {
        Log.i(TAG, "Watch peer connected nearby=${peer.isNearby}")
        WearCompanionSync.refreshStatus(applicationContext, force = true)
        WearCompanionSync.requestWatchBattery(applicationContext, force = true)
    }

    override fun onPeerDisconnected(peer: Node) {
        Log.i(TAG, "Watch peer disconnected")
        if (ConverterPrefs(applicationContext)
                .setWearCompanionStatus(false, false)
        ) {
            LiveUpdateNotifier.refreshWatchCapsuleCached(
                applicationContext, "peer-disconnected"
            )
        }
    }

    override fun onCapabilityChanged(capabilityInfo: CapabilityInfo) {
        Log.i(
            TAG,
            "Watch capability changed nodes=${capabilityInfo.nodes.size}"
        )
        WearCompanionSync.refreshStatus(applicationContext, force = true)
    }

    companion object {
        private const val TAG = "LiveUpdateListener"
        const val PATH_WATCH_BATTERY = "/livebridge/watch/battery"
    }
}
