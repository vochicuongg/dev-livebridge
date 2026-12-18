package com.kakao.taxi.liveupdate

import android.content.BroadcastReceiver
import android.content.Context
import android.content.ComponentName
import android.content.Intent
import android.util.Log

/**
 * Noise-mode buttons on the connected-devices capsule (round 151;
 * every Galaxy Buds model and mode in round 152). Sends the command
 * over the buds' SPP manager channel, then re-posts the capsule
 * with the state the buds reported back.
 */
class GalaxyBudsAncReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_SET_ANC) return
        val address = intent.getStringExtra(EXTRA_ADDRESS)?.trim().orEmpty()
        if (address.isBlank()) return
        val mode = GalaxyBudsNoiseMode.fromCode(
            intent.getIntExtra(EXTRA_NOISE_MODE, -1)
        ) ?: if (intent.getBooleanExtra(EXTRA_ANC_ENABLED, true)) {
            GalaxyBudsNoiseMode.ANC
        } else {
            GalaxyBudsNoiseMode.OFF
        }
        val model = intent.getStringExtra(EXTRA_MODEL)
            ?.let { name -> GalaxyBudsModel.entries.firstOrNull { it.name == name } }
            ?: GalaxyBudsModel.UNKNOWN
        val appContext = context.applicationContext
        // Round 173: move the segment on tap, confirm after.
        GalaxyBudsSppClient.applyOptimisticMode(address, mode)
        runCatching {
            val prefs = ConverterPrefs(appContext)
            val devices = GalaxyBudsSppClient.mergeInto(
                ConnectedDeviceScanner.scan(appContext)
            )
            LiveUpdateNotifier.refreshConnectedDevicesCapsule(
                appContext,
                prefs,
                devices
            )
        }
        val pending = goAsync()
        // Round 177: spread the blue across the segment in
        // steps while the command is in flight.
        Thread {
            for (step in 1..2) {
                Thread.sleep(220)
                if (GalaxyBudsSppClient.pendingMode(address) != mode) break
                GalaxyBudsSppClient.setPendingFillStep(address, step)
                runCatching {
                    val prefs = ConverterPrefs(appContext)
                    val devices = GalaxyBudsSppClient.mergeInto(
                        ConnectedDeviceScanner.scan(appContext)
                    )
                    LiveUpdateNotifier.refreshConnectedDevicesCapsule(
                        appContext, prefs, devices
                    )
                }
            }
        }.apply { isDaemon = true }.start()
        // Round 188: the widget-path trial did not switch the
        // mode on device, so the golden buttons return to the
        // SPP command that works. Churn reduction stays with
        // the short channel hold from Round 183.
        GalaxyBudsSppClient.setNoiseModeAsync(appContext, address, model, mode) { snapshot ->
            // Complete the spread, then solid blue.
            GalaxyBudsSppClient.setPendingFillStep(address, 3)
            GalaxyBudsSppClient.clearPendingMode(address)
            try {
                Log.i(
                    TAG,
                    "Buds noise button: model=$model mode=$mode " +
                        "result mode=${snapshot?.noiseMode}"
                )
                val prefs = ConverterPrefs(appContext)
                val devices = GalaxyBudsSppClient.mergeInto(
                    ConnectedDeviceScanner.scan(appContext)
                )
                LiveUpdateNotifier.refreshConnectedDevicesCapsule(
                    appContext,
                    prefs,
                    devices
                )
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val TAG = "LiveUpdateListener"
        const val ACTION_SET_ANC = "com.kakao.taxi.action.SET_GALAXY_BUDS_ANC"
        const val EXTRA_ADDRESS = "buds_address"
        const val EXTRA_ANC_ENABLED = "anc_enabled"
        const val EXTRA_NOISE_MODE = "noise_mode"
        const val EXTRA_MODEL = "buds_model"
    }
}
