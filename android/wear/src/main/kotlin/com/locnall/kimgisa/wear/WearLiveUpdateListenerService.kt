package com.locnall.kimgisa.wear

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService

/**
 * Round 484: receives Live Updates from the phone app over the official
 * Wearable Data Layer (no Shizuku / Accessibility / root) and shows each
 * one as an ongoing notification on the watch, so it lands in the watch
 * Now Bar / ongoing-activity area. Swiping it away on the watch fires
 * [WearDismissReceiver], which messages the phone to dismiss there too.
 */
class WearLiveUpdateListenerService : WearableListenerService() {

    // Round 487: phone asks for the watch battery when the
    // Watch item is enabled / the capsule refreshes.
    override fun onMessageReceived(messageEvent: MessageEvent) {
        if (messageEvent.path == WearBatteryReporter.PATH_BATTERY_REQUEST) {
            Log.i(
                "LiveUpdateListener",
                "Watch companion battery request received"
            )
            WearBatteryReporter.publish(this, force = true)
            return
        }
        super.onMessageReceived(messageEvent)
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        // Any phone update is a good moment to refresh the
        // battery the phone pill shows.
        WearBatteryReporter.publish(this)
        for (event in dataEvents) {
            val uri = event.dataItem.uri
            val path = uri.path ?: continue
            if (!path.startsWith(PATH_PREFIX)) continue
            val id = path.removePrefix(PATH_PREFIX).toIntOrNull() ?: continue
            when (event.type) {
                DataEvent.TYPE_CHANGED -> {
                    val map = DataMapItem.fromDataItem(event.dataItem).dataMap
                    showUpdate(
                        id = id,
                        mirrorKey = map.getString(KEY_MIRROR_KEY).orEmpty(),
                        title = map.getString(KEY_TITLE).orEmpty(),
                        text = map.getString(KEY_TEXT).orEmpty(),
                        progress = map.getInt(KEY_PROGRESS, -1),
                        progressMax = map.getInt(KEY_PROGRESS_MAX, 0),
                        indeterminate = map.getBoolean(KEY_INDETERMINATE, false)
                    )
                }
                DataEvent.TYPE_DELETED -> {
                    NotificationManagerCompat.from(this).cancel(id)
                }
            }
        }
    }

    private fun showUpdate(
        id: Int,
        mirrorKey: String,
        title: String,
        text: String,
        progress: Int,
        progressMax: Int,
        indeterminate: Boolean
    ) {
        ensureChannel(this)
        val dismissIntent = Intent(this, WearDismissReceiver::class.java).apply {
            putExtra(WearDismissReceiver.EXTRA_NOTIFICATION_ID, id)
            putExtra(WearDismissReceiver.EXTRA_MIRROR_KEY, mirrorKey)
        }
        val dismissPendingIntent = PendingIntent.getBroadcast(
            this,
            id,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_livebridge)
            .setContentTitle(title.ifBlank { "LiveBridge" })
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setDeleteIntent(dismissPendingIntent)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        if (indeterminate) {
            builder.setProgress(0, 0, true)
        } else if (progressMax > 0 && progress >= 0) {
            builder.setProgress(progressMax, progress.coerceAtMost(progressMax), false)
        }
        runCatching {
            NotificationManagerCompat.from(this).notify(id, builder.build())
        }
    }

    companion object {
        const val CHANNEL_ID = "livebridge_wear_live_updates"
        const val PATH_PREFIX = "/livebridge/update/"
        const val KEY_MIRROR_KEY = "mirrorKey"
        const val KEY_TITLE = "title"
        const val KEY_TEXT = "text"
        const val KEY_PROGRESS = "progress"
        const val KEY_PROGRESS_MAX = "progressMax"
        const val KEY_INDETERMINATE = "indeterminate"

        fun ensureChannel(context: Context) {
            val manager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "LiveBridge",
                        NotificationManager.IMPORTANCE_DEFAULT
                    )
                )
            }
        }
    }
}
