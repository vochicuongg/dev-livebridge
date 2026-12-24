package com.kakao.taxi.liveupdate

import android.app.Notification
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.DataMapItem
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

    // Round 487: the wear module declares this capability
    // (res/values/wear.xml), so the phone can tell "watch
    // connected but companion not installed" apart from
    // "companion ready" — the silent failure behind the old
    // standalone toggle doing nothing when switched on.
    const val CAPABILITY = "livebridge_wear_companion"
    const val PATH_BATTERY_REQUEST = "/livebridge/battery-request"
    private const val BATTERY_REQUEST_INTERVAL_MS = 60_000L

    @Volatile
    private var lastBatteryRequestAtMs = 0L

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
            // Round 487 lease: companion sync is embedded in
            // the Watch item — External devices ON and the
            // Watch itself enabled in the Now Bar list.
            val prefs = ConverterPrefs(app)
            if (!prefs.isWearCompanionLeaseActive()) {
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

    /**
     * Round 487: companion status for the Watch item in the
     * device list — is a watch node reachable, and does it
     * carry the companion app (capability)? The old toggle
     * gave no feedback at all; with the companion not yet
     * installed on the watch, Data Layer puts succeed locally
     * and nothing ever appears, which read as "bật lên chẳng
     * có gì xảy ra".
     */
    @Volatile
    private var lastStatusRefreshAtMs = 0L

    /**
     * Round 488: throttled status refresh from the capsule
     * path. Caches reachability for the Watch subtitle and,
     * the moment the companion answers, asks it for the
     * battery so the pill flips from setup to percent
     * without waiting for the next unrelated refresh.
     */
    fun refreshStatus(context: Context, force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastStatusRefreshAtMs < 15_000L) return
        lastStatusRefreshAtMs = now
        status(context) { _, installed ->
            // Only pull when no fresh report is cached; forcing
            // a request on every refresh fed the repost loop.
            if (installed &&
                ConverterPrefs(context).getWatchCompanionBattery() == null
            ) {
                // Round 494: read the battery data item that
                // may already exist on the Data Layer instead
                // of only waiting for onDataChanged — a report
                // published before this phone build/listener
                // existed never re-fires an event while the
                // level is unchanged, so the pill sat in the
                // setup state forever (owner adb evidence:
                // companion installed, capsule 42379 promoted,
                // no percent).
                pullWatchBattery(context)
                requestWatchBattery(context, force = true)
            }
        }
    }

    fun status(context: Context, callback: (Boolean, Boolean) -> Unit) {
        val app = context.applicationContext
        runCatching {
            Wearable.getNodeClient(app).connectedNodes
                .addOnSuccessListener { nodes ->
                    val nodeConnected = nodes.isNotEmpty()
                    Wearable.getCapabilityClient(app)
                        .getCapability(
                            CAPABILITY,
                            CapabilityClient.FILTER_REACHABLE
                        )
                        .addOnSuccessListener { info ->
                            val installed = info.nodes.isNotEmpty()
                            Log.i(
                                TAG,
                                "Watch companion status " +
                                    "nodeConnected=$nodeConnected " +
                                    "installed=$installed " +
                                    "batteryCache=" +
                                    ConverterPrefs(app)
                                        .getWatchCompanionBattery()
                            )
                            // Round 495: ready flip must reach
                            // the capsule path at once; status
                            // polling alone never reposted it.
                            if (ConverterPrefs(app)
                                    .setWearCompanionStatus(
                                        nodeConnected, installed
                                    ) && installed
                            ) {
                                LiveUpdateNotifier
                                    .refreshWatchCapsuleCached(
                                        app, "status-ready"
                                    )
                                LiveUpdateNotificationListenerService
                                    .requestSnapshotSync()
                            }
                            callback(nodeConnected, installed)
                        }
                        .addOnFailureListener { error ->
                            Log.w(
                                TAG,
                                "Watch companion capability failed " +
                                    "nodeConnected=$nodeConnected",
                                error
                            )
                            ConverterPrefs(app).setWearCompanionStatus(
                                nodeConnected, false
                            )
                            callback(nodeConnected, false)
                        }
                }
                .addOnFailureListener { error ->
                    Log.w(TAG, "Watch companion nodes failed", error)
                    ConverterPrefs(app).setWearCompanionStatus(false, false)
                    callback(false, false)
                }
        }.onFailure { error ->
            Log.w(TAG, "Watch companion status error", error)
            callback(false, false)
        }
    }

    /**
     * Round 487: ask the companion to report the watch
     * battery now (it answers on /livebridge/watch/battery).
     * Throttled; best-effort like everything here.
     */
    /**
     * Round 493: right after the companion install the watch
     * app needs a moment to start and join the Data Layer, so
     * poll status + battery a few times instead of waiting for
     * the next capsule refresh (which the 15s throttle could
     * also swallow). Each answer reposts the Watch pill.
     */
    fun pollAfterInstall(context: Context) {
        val app = context.applicationContext
        val handler = Handler(Looper.getMainLooper())
        listOf(1_000L, 3_000L, 6_000L, 12_000L).forEach { delay ->
            handler.postDelayed({
                refreshStatus(app, force = true)
                pullWatchBattery(app)
                requestWatchBattery(app, force = true)
                LiveUpdateNotificationListenerService
                    .requestSnapshotSync()
            }, delay)
        }
    }

    fun requestWatchBattery(context: Context, force: Boolean = false) {
        val app = context.applicationContext
        appContext = app
        if (!ConverterPrefs(app).isWearCompanionLeaseActive()) {
            Log.i(TAG, "Watch battery request skipped: lease inactive")
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastBatteryRequestAtMs < BATTERY_REQUEST_INTERVAL_MS) {
            return
        }
        lastBatteryRequestAtMs = now
        runCatching {
            Wearable.getNodeClient(app).connectedNodes
                .addOnSuccessListener { nodes ->
                    Log.i(
                        TAG,
                        "Watch battery request to ${nodes.size} node(s)"
                    )
                    nodes.forEach { node ->
                        Wearable.getMessageClient(app).sendMessage(
                            node.id, PATH_BATTERY_REQUEST, ByteArray(0)
                        ).addOnFailureListener { error ->
                            Log.w(
                                TAG,
                                "Watch battery request send failed",
                                error
                            )
                        }
                    }
                }
                .addOnFailureListener { error ->
                    Log.w(TAG, "Watch battery request nodes failed", error)
                }
        }.onFailure { error ->
            Log.w(TAG, "Wear battery request failed", error)
        }
    }

    /**
     * Round 494: pull the existing /livebridge/watch/battery
     * data item directly. onDataChanged only fires on change,
     * so a companion report published before this listener
     * existed (install/update order) was invisible until the
     * watch level moved — the pill stayed in setup state with
     * a promoted capsule. Reading the item makes the percent
     * appear on the next refresh regardless of event history.
     */
    fun pullWatchBattery(context: Context) {
        val app = context.applicationContext
        runCatching {
            val uri = Uri.Builder()
                .scheme("wear")
                .authority("*")
                .path(WearDismissListenerService.PATH_WATCH_BATTERY)
                .build()
            Wearable.getDataClient(app).getDataItems(uri)
                .addOnSuccessListener { buffer ->
                    var changed = false
                    var found = false
                    for (item in buffer) {
                        val map = DataMapItem.fromDataItem(item).dataMap
                        val level = map.getInt("level", -1)
                        if (level !in 0..100) continue
                        found = true
                        val prefs = ConverterPrefs(app)
                        if (prefs.setWatchCompanionBattery(
                                level,
                                map.getBoolean("charging", false)
                            )
                        ) {
                            changed = true
                        }
                        if (prefs.setWearCompanionStatus(true, true)) {
                            changed = true
                        }
                        Log.i(
                            TAG,
                            "Watch companion battery pull " +
                                "level=$level charging=" +
                                map.getBoolean("charging", false)
                        )
                    }
                    buffer.release()
                    if (!found) {
                        Log.i(
                            TAG,
                            "Watch companion battery pull: no item yet"
                        )
                    }
                    if (changed) {
                        LiveUpdateNotifier
                            .refreshWatchCapsuleCached(
                                app, "battery-pull"
                            )
                        LiveUpdateNotificationListenerService
                            .requestSnapshotSync()
                    }
                }
                .addOnFailureListener { error ->
                    Log.w(TAG, "Watch companion battery pull failed", error)
                }
        }.onFailure { error ->
            Log.w(TAG, "Watch companion battery pull error", error)
        }
    }
}
