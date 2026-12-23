package com.kakao.taxi.liveupdate

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Noise-mode slider on the connected-devices capsule (round 151;
 * every Galaxy Buds model and mode in round 152; Samsung slider
 * in round 313). Sends the command over the buds' SPP manager
 * channel, then re-posts the capsule with the state the buds
 * reported back.
 *
 * Round 296 confirmation-gated: a tap only starts the pending
 * overlay (thumb + blue track fill); the cached mode is never
 * mutated optimistically or on ACK. The thumb reaches the
 * endpoint only when the buds confirm the mode, and reverts on
 * AckOnly/Timeout/Failed. Round 309 rests switches for 1s after
 * an accepted tap, like Samsung: taps inside the cooldown are
 * ignored, never queued into a rapid reverse switch. Round 314
 * shares that cooldown, the 60-120Hz slide driver and the
 * confirmation finish with Galaxy Buds home, so a switch made
 * on either surface rests and animates both. After the cooldown
 * a tap while a command is still in flight queues behind it
 * (latest wins) and never clears the in-flight overlay; every
 * tap's generation token scopes its animation and cleanup.
 * Segment IDs, order, intents and the SPP write are unchanged.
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
        if (!GalaxyBudsCommandPolicy.allowsNoiseMode(model, mode)) {
            Log.i(TAG, "Buds noise tap refused model=$model mode=$mode")
            return
        }
        val appContext = context.applicationContext
        // Round 433: this device's Now Bar toggle owns SPP.
        // Off means no overlay/animation and no command.
        if (!GalaxyBudsSimulator.isSimulated(address) &&
            !GalaxyBudsSppClient.controlAllowed(
                appContext, address, model
            )
        ) {
            GalaxyBudsSppClient.releaseControl(address, model)
            Log.i(TAG, "Buds noise tap refused: control released")
            return
        }
        // Round 322: tapping the already-confirmed mode (with
        // no switch in flight) is a no-op, exactly like home.
        // The old path started a pointless overlay, resent the
        // SPP command and flooded Now Bar with bitmap posts.
        if (GalaxyBudsSppClient.pendingMode(address, model) == null &&
            GalaxyBudsSppClient.confirmedNoiseMode(address, model) == mode
        ) {
            Log.i(TAG, "Buds noise tap ignored same mode=$mode")
            return
        }
        // Round 309/314: shared rest interval between switches.
        // Ignore taps inside the cooldown so the mode cannot be
        // flipped rapidly back and forth on either surface.
        val cooldownMs =
            GalaxyBudsSppClient.noiseTapCooldownRemainingMs(
                address, model, mode
            )
        if (cooldownMs > 0L) {
            Log.i(
                TAG,
                "Buds noise tap ignored cooldown=${cooldownMs}ms " +
                    "model=$model mode=$mode"
            )
            return
        }
        // Pending overlay only; cache.noiseMode stays confirmed.
        val generation =
            GalaxyBudsSppClient.beginPendingNoiseMode(address, model, mode)
        // Round 322: beginPendingNoiseMode already wakes the
        // listener fast-path, which repaints Now Bar from the
        // last scan. The old synchronous full Bluetooth scan
        // here delayed the effect and added another post to
        // the notification burst before animation/SPP write.
        val pending = goAsync()
        // Round 310/312/314: the slide eases toward the target
        // in either direction at the display refresh rate
        // (60-120Hz), slowing as it nears the end, and stops at
        // 87%: 100% is shown only when the buds confirm the
        // mode, so a completed slide always means the mode is
        // really on. The blue fill transmits through the grey
        // track with the thumb.
        GalaxyBudsSppClient.drivePendingNoiseAnimation(
            appContext, address, model, generation
        )
        // Round 188: the widget-path trial did not switch the
        // mode on device, so the golden buttons return to the
        // SPP command that works. Churn reduction stays with
        // the short channel hold from Round 183.
        GalaxyBudsSppClient.setNoiseModeAsync(
            appContext, address, model, mode, generation
        ) { outcome ->
            // Round 310/314: never clear the overlay into a
            // revert while confirmation may still land; the
            // shared finish watches for late confirmation and
            // only then completes or reverts, both directions.
            GalaxyBudsSppClient.finishPendingNoiseMode(
                appContext, address, model, mode, generation, outcome
            ) {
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
