package com.locnall.kimgisa.wear

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.TextView

class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WearLiveUpdateListenerService.clearLegacyNotifications(this)
        WearBatteryReporter.schedulePeriodic(this)
        WearBatteryReporter.publish(this, force = true)
        val battery = WearBatteryReporter.read(this)
        setContentView(
            TextView(this).apply {
                text = "LiveBridge" +
                    (battery?.let {
                        "\nPin đồng hồ: ${it.first}%" +
                            if (it.second) " · Đang sạc" else ""
                    } ?: "") +
                    "\nChỉ gửi % pin sang điện thoại."
                gravity = Gravity.CENTER
                textSize = 16f
                setPadding(32, 32, 32, 32)
            }
        )
    }
    override fun onResume() {
        super.onResume()
        // Round 493: every open re-reports battery so the
        // phone pill flips to percent immediately.
        WearBatteryReporter.publish(this, force = true)
    }
}
