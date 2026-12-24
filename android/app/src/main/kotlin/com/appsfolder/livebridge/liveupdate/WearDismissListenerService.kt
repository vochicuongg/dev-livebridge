package com.kakao.taxi.liveupdate

import android.util.Log
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import java.nio.charset.StandardCharsets

/**
 * Round 484: receives the watch companion's dismiss message
 * (/livebridge/dismiss, payload = mirrorKey) when the user swipes a
 * Live Update away on the Galaxy Watch FE, and dismisses the mirrored
 * notification (and its source) on the phone — two-way dismiss sync
 * over the official Wearable MessageClient, no Shizuku.
 */
class WearDismissListenerService : WearableListenerService() {

    override fun onMessageReceived(messageEvent: MessageEvent) {
        if (messageEvent.path != PATH_DISMISS) {
            super.onMessageReceived(messageEvent)
            return
        }
        val mirrorKey = String(messageEvent.data, StandardCharsets.UTF_8).trim()
        if (mirrorKey.isBlank()) return
        // Round 487 lease: Watch item switched off means
        // watch swipes no longer reach the phone either.
        val prefs = ConverterPrefs(applicationContext)
        if (!prefs.isWearCompanionLeaseActive()) {
            return
        }
        Log.d(TAG, "Wear companion dismiss mirrorKey=$mirrorKey")
        runCatching {
            LiveUpdateNotifier.cancelMirroredForReply(applicationContext, mirrorKey)
        }.onFailure { error ->
            Log.w(TAG, "Wear companion dismiss failed", error)
        }
    }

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
                "Watch companion battery event level=$level " +
                    "charging=${map.getBoolean("charging", false)}"
            )
            val levelChanged = prefs.setWatchCompanionBattery(
                level, map.getBoolean("charging", false)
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

    companion object {
        private const val TAG = "LiveUpdateListener"
        const val PATH_DISMISS = "/livebridge/dismiss"
        const val PATH_WATCH_BATTERY = "/livebridge/watch/battery"
    }
}
