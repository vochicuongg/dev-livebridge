package com.kakao.taxi.liveupdate

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * ANC / Tắt buttons on the connected-devices capsule (round 151).
 * Sends the command over the buds' SPP manager channel, then
 * re-posts the capsule with the state the buds reported back.
 */
class GalaxyBudsAncReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_SET_ANC) return
        val address = intent.getStringExtra(EXTRA_ADDRESS)?.trim().orEmpty()
        if (address.isBlank()) return
        val enabled = intent.getBooleanExtra(EXTRA_ANC_ENABLED, true)
        val appContext = context.applicationContext
        val pending = goAsync()
        GalaxyBudsSppClient.setAncAsync(appContext, address, enabled) { snapshot ->
            try {
                Log.i(
                    TAG,
                    "Buds ANC button: enabled=$enabled result anc=${snapshot?.ancEnabled}"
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
    }
}
