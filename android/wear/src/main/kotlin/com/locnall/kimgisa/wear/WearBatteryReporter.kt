package com.locnall.kimgisa.wear

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.util.Log
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable

/**
 * Round 487: reports this watch's own battery to the phone
 * over the Data Layer (/livebridge/watch/battery). The phone
 * cannot read a Galaxy Watch FE level over Bluetooth (the
 * stack reports unknown for the BR/EDR watch), so the watch
 * itself is the only honest source for the Watch pill percent
 * and charging bolt on the phone Now Bar.
 */
object WearBatteryReporter {

    const val PATH_WATCH_BATTERY = "/livebridge/watch/battery"
    const val PATH_BATTERY_REQUEST = "/livebridge/battery-request"

    /** Current level 0..100 and charging state, or null. */
    fun read(context: Context): Pair<Int, Boolean>? {
        val intent = context.registerReceiver(
            null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        ) ?: return null
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0) return null
        val percent = (level * 100 / scale).coerceIn(0, 100)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return percent to charging
    }

    fun publish(context: Context, force: Boolean = false) {
        val (level, charging) = read(context) ?: return
        val app = context.applicationContext
        // Round 493: identical re-reports (fresh timestamp
        // only) made the phone repost the Watch capsule in a
        // loop — badge blinking "1". Publish on real change,
        // or when the phone explicitly asks / app opens.
        val prefs = app.getSharedPreferences("wear_battery", 0)
        if (!force &&
            prefs.getInt("level", -1) == level &&
            prefs.getBoolean("charging", false) == charging
        ) {
            return
        }
        prefs.edit().putInt("level", level)
            .putBoolean("charging", charging).apply()
        runCatching {
            val request = PutDataMapRequest.create(PATH_WATCH_BATTERY).apply {
                dataMap.putInt("level", level)
                dataMap.putBoolean("charging", charging)
                dataMap.putLong("updatedAt", System.currentTimeMillis())
            }.asPutDataRequest().setUrgent()
            Wearable.getDataClient(app).putDataItem(request)
                .addOnSuccessListener {
                    Log.i(
                        "LiveUpdateListener",
                        "Watch companion battery published " +
                            "level=$level charging=$charging"
                    )
                }
                .addOnFailureListener { error ->
                    Log.w(
                        "LiveUpdateListener",
                        "Watch companion battery publish failed",
                        error
                    )
                }
        }.onFailure { error ->
            Log.w(
                "LiveUpdateListener",
                "Watch companion battery publish error",
                error
            )
        }
    }
}
