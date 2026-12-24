package com.locnall.kimgisa.wear

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.TextView

class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WearLiveUpdateListenerService.ensureChannel(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 484)
        }
        WearBatteryReporter.publish(this, force = true)
        val battery = WearBatteryReporter.read(this)
        setContentView(
            TextView(this).apply {
                text = "LiveBridge" +
                    (battery?.let {
                        "\nPin đồng hồ: ${it.first}%" +
                            if (it.second) " · Đang sạc" else ""
                    } ?: "") +
                    "\nLive Updates từ điện thoại sẽ hiện tại đây."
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
