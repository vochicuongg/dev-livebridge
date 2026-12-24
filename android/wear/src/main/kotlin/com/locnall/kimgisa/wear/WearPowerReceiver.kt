package com.locnall.kimgisa.wear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Round 500: plug/unplug and low/okay report immediately. */
class WearPowerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        WearBatteryReporter.publish(context, force = true)
        WearBatteryReporter.schedulePeriodic(context)
    }
}
