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
        // Round 187 (owner: the two Now Bar buttons are gold;
        // find a thorough no-churn route): ask Samsung's own
        // Buds widget provider to switch the noise mode, the
        // same path the home-screen widget uses. The command
        // then goes through Customize, the manager channel
        // never changes owner, and EQ is untouched. Trial:
        // widget broadcast only, no SPP fallback, so the test
        // shows cleanly whether Samsung accepts the request.
        val widgetPackages = listOf(
            "com.samsung.accessory.jellymgr",
            "com.samsung.accessory.budsunitemgr"
        )
        for (pkg in widgetPackages) {
            runCatching {
                val widgetIntent = Intent(
                    "com.samsung.accessory.appwidget." +
                        "WIDGET_ACTION_UPDATE_NOISE_CONTROL"
                ).apply {
                    component = ComponentName(
                        pkg,
                        "com.samsung.accessory.hearablemgr.core." +
                            "appwidget.WidgetBudsControllerProvider"
                    )
                    putExtra("noise_control_mode", mode.code)
                    putExtra("noiseControlMode", mode.code)
                    putExtra("mode", mode.code)
                    putExtra("anc_mode", mode.code)
                    putExtra("device_address", address)
                    putExtra("bt_address", address)
                    putExtra("address", address)
                }
                appContext.sendBroadcast(widgetIntent)
                Log.i(TAG, "Buds widget noise request sent to $pkg mode=$mode")
            }.onFailure { error ->
                Log.w(TAG, "Buds widget noise request failed $pkg", error)
            }
        }
        Thread {
            Thread.sleep(2_500)
            GalaxyBudsSppClient.setPendingFillStep(address, 3)
            GalaxyBudsSppClient.clearPendingMode(address)
            runCatching {
                val prefs = ConverterPrefs(appContext)
                val devices = GalaxyBudsSppClient.mergeInto(
                    ConnectedDeviceScanner.scan(appContext)
                )
                LiveUpdateNotifier.refreshConnectedDevicesCapsule(
                    appContext, prefs, devices
                )
            }
            pending.finish()
        }.apply { isDaemon = true }.start()
        if (true) return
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
