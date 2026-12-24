package com.locnall.kimgisa.wear

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters

/** Round 500: periodic level report (15 min, WorkManager floor). */
class WearBatteryWorker(
    context: Context,
    params: WorkerParameters
) : Worker(context, params) {
    override fun doWork(): Result {
        // Round 502: force the 15-minute heartbeat. Dedupe
        // would block an unchanged level, the phone cache
        // would age past its 30-minute freshness window, and
        // the pill would fall back to setup while the watch
        // is alive. Same level on the phone changes nothing
        // visible (capsule signature dedupe), so no repost.
        WearBatteryReporter.publish(applicationContext, force = true)
        return Result.success()
    }
}
