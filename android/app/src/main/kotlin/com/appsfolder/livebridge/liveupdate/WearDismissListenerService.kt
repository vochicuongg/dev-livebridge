package com.kakao.taxi.liveupdate

import android.util.Log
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
        // Round 485 lease: a dismissed companion toggle means
        // watch swipes no longer reach the phone either.
        val prefs = ConverterPrefs(applicationContext)
        if (!prefs.getSmartExternalDevicesEnabled() ||
            !prefs.getWearCompanionEnabled()
        ) {
            return
        }
        Log.d(TAG, "Wear companion dismiss mirrorKey=$mirrorKey")
        runCatching {
            LiveUpdateNotifier.cancelMirroredForReply(applicationContext, mirrorKey)
        }.onFailure { error ->
            Log.w(TAG, "Wear companion dismiss failed", error)
        }
    }

    companion object {
        private const val TAG = "LiveUpdateListener"
        const val PATH_DISMISS = "/livebridge/dismiss"
    }
}
