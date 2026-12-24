package com.locnall.kimgisa.wear

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.Gravity
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var label: TextView

    // Round 509: the screen drew the percent once in
    // onCreate and never again, so it showed a stale level
    // that disagreed with the watch itself (owner report).
    // Refresh on resume and on every battery change while
    // visible; the sticky intent is the system source.
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            render()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WearLiveUpdateListenerService.clearLegacyNotifications(this)
        WearBatteryReporter.schedulePeriodic(this)
        WearBatteryReporter.publish(this, force = true)
        label = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 16f
            setPadding(32, 32, 32, 32)
        }
        setContentView(label)
        render()
    }

    override fun onResume() {
        super.onResume()
        registerReceiver(
            batteryReceiver,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )
        render()
        WearBatteryReporter.publish(this, force = true)
    }

    override fun onPause() {
        runCatching { unregisterReceiver(batteryReceiver) }
        super.onPause()
    }

    private fun render() {
        val battery = WearBatteryReporter.read(this)
        label.text = "LiveBridge" +
            (battery?.let {
                "\nPin đồng hồ: ${it.first}%" +
                    if (it.second) " · Đang sạc" else ""
            } ?: "") +
            "\nChỉ gửi % pin sang điện thoại."
    }
}
