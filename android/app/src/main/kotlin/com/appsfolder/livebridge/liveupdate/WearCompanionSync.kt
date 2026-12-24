package com.kakao.taxi.liveupdate

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable

/**
 * Round 501: phone side of the battery-only Wear companion.
 * The companion reports watch battery/charging; the phone shows
 * the Watch Now Bar pill. No Live Updates are sent to the watch
 * and the companion posts no watch notifications, so nothing
 * competes with Samsung's own phone-to-watch bridging.
 * Data Layer rides Bluetooth while the watch is Connected;
 * Wi-Fi is only needed for first pairing/install.
 */
internal object WearCompanionSync {

    private const val TAG = "LiveUpdateListener"
    private const val PATH_PREFIX = "/livebridge/update/"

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


    /**
     * Round 501: battery-only companion. The phone no longer
     * publishes Live Updates to the watch — Samsung bridging
     * already carries phone notifications there, and the old
     * companion copy competed with them. This only deletes
     * legacy update items from Rounds 484-500.
     */
    fun deleteAll(context: Context) {
        val app = context.applicationContext
        runCatching {
            Wearable.getDataClient(app).dataItems
                .addOnSuccessListener { buffer ->
                    val uris = buffer.mapNotNull { item ->
                        item.uri.takeIf {
                            it.path?.startsWith(PATH_PREFIX) == true
                        }
                    }
                    buffer.release()
                    uris.forEach { uri ->
                        Wearable.getDataClient(app).deleteDataItems(uri)
                    }
                    if (uris.isNotEmpty()) {
                        Log.i(TAG, "Watch legacy update items deleted=${uris.size}")
                    }
                }
        }.onFailure { error ->
            Log.w(TAG, "Watch legacy cleanup error", error)
        }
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
        deleteAll(context)
        status(context) { _, installed ->
            // Only pull when no fresh report is cached; forcing
            // a request on every refresh fed the repost loop.
            // Round 500: also re-ask when the cached level
            // is stale (>5 min), not only when missing —
            // otherwise a once-reported percent froze.
            if (installed &&
                ConverterPrefs(context)
                    .watchCompanionBatteryAgeMs() > 5 * 60 * 1000L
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
                            // Round 509: installed means the
                            // companion exists on a known node;
                            // FILTER_REACHABLE lagged right
                            // after install and read as
                            // "chưa cài" while the watch already
                            // had it. Reachability is the
                            // separate nodeConnected signal.
                            CapabilityClient.FILTER_ALL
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
        listOf(1_000L, 3_000L, 6_000L, 12_000L, 20_000L, 30_000L).forEach { delay ->
            handler.postDelayed({
                refreshStatus(app, force = true)
                pullWatchBattery(app)
                requestWatchBattery(app, force = true)
                LiveUpdateNotifier.refreshWatchCapsuleCached(
                    app, "after-install"
                )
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
                        // Round 506: never revive a stale
                        // Data Layer item (owner: watch 34%,
                        // app still 84%). Older than the
                        // 30-minute freshness window is not
                        // a report, it is history.
                        val reportedAt = map.getLong("updatedAt", 0L)
                        if (reportedAt <= 0L ||
                            System.currentTimeMillis() - reportedAt >
                            30 * 60 * 1000L
                        ) {
                            Log.i(TAG, "Watch companion battery pull stale level=$level ageMs=${System.currentTimeMillis()-reportedAt} companionVersion=${map.getInt("companionVersion", 0)}")
                            continue
                        }
                        found = true
                        val prefs = ConverterPrefs(app)
                        if (prefs.setWatchCompanionBattery(
                                level,
                                map.getBoolean("charging", false),
                                map.getLong(
                                    "updatedAt",
                                    System.currentTimeMillis()
                                )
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
