package com.locnall.kimgisa.wear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.google.android.gms.wearable.Wearable
import java.nio.charset.StandardCharsets

/**
 * Fired when the user swipes a LiveBridge update away on the watch.
 * Messages the phone (official Wearable MessageClient, no Shizuku) so the
 * mirrored notification is dismissed there too — two-way dismiss sync.
 */
class WearDismissReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val mirrorKey = intent.getStringExtra(EXTRA_MIRROR_KEY).orEmpty()
        if (mirrorKey.isBlank()) return
        val appContext = context.applicationContext
        val pendingResult = goAsync()
        Wearable.getNodeClient(appContext).connectedNodes
            .addOnSuccessListener { nodes ->
                val payload = mirrorKey.toByteArray(StandardCharsets.UTF_8)
                nodes.forEach { node ->
                    Wearable.getMessageClient(appContext)
                        .sendMessage(node.id, PATH_DISMISS, payload)
                }
                pendingResult.finish()
            }
            .addOnFailureListener { pendingResult.finish() }
    }

    companion object {
        const val EXTRA_NOTIFICATION_ID = "notificationId"
        const val EXTRA_MIRROR_KEY = "mirrorKey"
        const val PATH_DISMISS = "/livebridge/dismiss"
    }
}
