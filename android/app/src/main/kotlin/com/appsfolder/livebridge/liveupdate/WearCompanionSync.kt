package com.kakao.taxi.liveupdate

import android.app.Notification
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import java.util.concurrent.ConcurrentHashMap

/**
 * Round 484: phone side of the Wear OS companion (Galaxy Watch FE).
 *
 * Publishes each mirrored Live Update as a Data Layer item
 * (/livebridge/update/<notificationId>) over the official Wearable API —
 * no Shizuku, no Accessibility, no root. The watch companion app
 * (android/wear, same applicationId) renders it as an ongoing
 * notification; deleting the item removes it on the watch, and a swipe
 * on the watch messages back through [WearDismissListenerService].
 *
 * Galaxy Fit/Band devices run RTOS and cannot install a companion app,
 * so they keep the existing phone-side display only — nothing here
 * pretends otherwise.
 *
 * Safety: every call is best-effort and wrapped so a Data Layer failure
 * can never break the phone Now Bar, Buds capsule, or Tắt/ANC paths.
 * Publishes are throttled per notification id and skipped when the
 * visible content is unchanged, so progress bursts cannot flood the
 * Data Layer.
 */
internal object WearCompanionSync {

    private const val TAG = "LiveUpdateListener"
    private const val PATH_PREFIX = "/livebridge/update/"
    private const val MIN_PUBLISH_INTERVAL_MS = 1_000L

    @Volatile
    private var appContext: Context? = null

    private data class Published(
        val signature: String,
        val atMs: Long
    )

    private val published = ConcurrentHashMap<Int, Published>()

    fun publish(
        context: Context,
        notificationId: Int,
        mirrorKey: String,
        notification: Notification
    ) {
        runCatching {
            val app = context.applicationContext
            appContext = app
            // Round 485 lease: companion sync runs only while
            // External devices AND the Watch FE companion toggle
            // under it are both on (default OFF).
            val prefs = ConverterPrefs(app)
            if (!prefs.getSmartExternalDevicesEnabled() ||
                !prefs.getWearCompanionEnabled()
            ) {
                return
            }
            val extras = notification.extras
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            val progress = extras.getInt(Notification.EXTRA_PROGRESS, -1)
            val progressMax = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
            val indeterminate = extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false)
            val signature = "$mirrorKey|$title|$text|$progress/$progressMax|$indeterminate"
            val now = SystemClock.elapsedRealtime()
            val previous = published[notificationId]
            if (previous != null && previous.signature == signature) return
            if (previous != null && now - previous.atMs < MIN_PUBLISH_INTERVAL_MS) return
            published[notificationId] = Published(signature, now)

            val request = PutDataMapRequest.create(PATH_PREFIX + notificationId).apply {
                dataMap.putString("mirrorKey", mirrorKey)
                dataMap.putString("title", title)
                dataMap.putString("text", text)
                dataMap.putInt("progress", progress)
                dataMap.putInt("progressMax", progressMax)
                dataMap.putBoolean("indeterminate", indeterminate)
                // Data Layer only syncs changed items; the timestamp makes
                // a re-post after dismissal count as a change.
                dataMap.putLong("updatedAt", System.currentTimeMillis())
            }.asPutDataRequest().setUrgent()
            Wearable.getDataClient(app).putDataItem(request)
                .addOnFailureListener { error ->
                    Log.w(TAG, "Wear companion publish failed id=$notificationId", error)
                }
        }.onFailure { error ->
            Log.w(TAG, "Wear companion publish error id=$notificationId", error)
        }
    }

    fun delete(notificationId: Int) {
        published.remove(notificationId)
        val app = appContext ?: return
        delete(app, notificationId)
    }

    fun delete(context: Context, notificationId: Int) {
        published.remove(notificationId)
        runCatching {
            val uri = Uri.Builder()
                .scheme("wear")
                .authority("*")
                .path(PATH_PREFIX + notificationId)
                .build()
            Wearable.getDataClient(context.applicationContext).deleteDataItems(uri)
        }.onFailure { error ->
            Log.w(TAG, "Wear companion delete error id=$notificationId", error)
        }
    }

    fun deleteAll(context: Context) {
        val ids = published.keys.toList()
        published.clear()
        ids.forEach { delete(context, it) }
    }
}
