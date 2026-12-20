package com.kakao.taxi.liveupdate

import android.content.BroadcastReceiver
import android.content.Context
import android.content.ComponentName
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.SystemClock
import android.util.Log

/**
 * Noise-mode buttons on the connected-devices capsule (round 151;
 * every Galaxy Buds model and mode in round 152). Sends the command
 * over the buds' SPP manager channel, then re-posts the capsule
 * with the state the buds reported back.
 *
 * Round 296 confirmation-gated: a tap only starts the pending
 * overlay (fill animation); the cached mode is never mutated
 * optimistically or on ACK. The segment turns solid only when
 * the buds confirm the mode, and reverts on AckOnly/Timeout/
 * Failed. Round 309 rests the buttons for 1s after an accepted
 * switch (400ms slide plus rest, like Samsung): taps inside
 * the cooldown are ignored, never queued into a rapid reverse
 * switch. After the cooldown a tap while a command is still
 * in flight queues behind it (latest wins) and never clears
 * the in-flight overlay; every tap's generation token scopes
 * its fill animation and cleanup.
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
        val appContext = context.applicationContext
        // Round 309: rest interval between switches. Ignore
        // taps inside the cooldown so the mode cannot be
        // flipped rapidly back and forth.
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
        refreshCapsule(appContext)
        val pending = goAsync()
        // Round 310 (owner report): the fixed 400ms slide
        // finished before the buds really applied ANC, the
        // overlay cleared, and the thumb fell back to Tắt
        // while ANC was actually on. The slide now eases
        // toward the target in either direction (Tắt->ANC
        // and ANC->Tắt alike), slowing as it nears the end,
        // and stops at 87%: 100% is shown only when the
        // buds confirm the mode (ACK commit / status frame),
        // so a completed slide always means the mode is
        // really on. Cooldown rest is unchanged.
        Thread {
            // Round 312: frame loop at the display refresh
            // rate, clamped 60-120Hz, easing to the 87%
            // confirmation hold over ~740ms in either
            // direction. Frames reuse the last scan (no
            // Bluetooth rescan per frame) and the capsule
            // signature only changes when the thumb cell
            // moves, so identical frames never repost.
            val refreshRate = runCatching {
                appContext.getSystemService(DisplayManager::class.java)
                    ?.displays?.firstOrNull()?.refreshRate
            }.getOrNull() ?: 60f
            val fps = refreshRate.coerceIn(60f, 120f)
            val frameMs = (1000f / fps).toLong().coerceAtLeast(1L)
            Log.i(TAG, "Buds noise slide fps=$fps frame=${frameMs}ms")
            val startMs = SystemClock.elapsedRealtime()
            while (true) {
                Thread.sleep(frameMs)
                if (!GalaxyBudsSppClient.isPendingNoiseGeneration(
                        address, model, generation
                    )
                ) break
                val elapsedMs =
                    SystemClock.elapsedRealtime() - startMs
                val t = (elapsedMs / 740f).coerceIn(0f, 1f)
                val eased = 1f - Math.pow(
                    (1f - t).toDouble(), 1.6
                ).toFloat()
                GalaxyBudsSppClient.setPendingProgress(
                    address, model, generation, 0.87f * eased
                )
                refreshCapsuleFrame(appContext)
                if (t >= 1f) break
            }
        }.apply { isDaemon = true }.start()
        // Round 188: the widget-path trial did not switch the
        // mode on device, so the golden buttons return to the
        // SPP command that works. Churn reduction stays with
        // the short channel hold from Round 183.
        GalaxyBudsSppClient.setNoiseModeAsync(
            appContext, address, model, mode, generation
        ) { outcome ->
            // Round 310: never clear the overlay into a
            // revert while confirmation may still land. If
            // the outcome did not confirm, keep the thumb at
            // 87%, ask for fresh status and watch the shared
            // cache briefly; the final 100% frame runs only
            // once the confirmed mode equals the target, in
            // both directions. Only a genuine failure after
            // that window reverts to the confirmed segment.
            Thread {
                try {
                    var confirmed =
                        outcome.result ==
                            GalaxyBudsNoiseResult.Confirmed ||
                            outcome.snapshot?.noiseMode == mode ||
                            GalaxyBudsSppClient.confirmedNoiseMode(
                                address, model
                            ) == mode
                    if (!confirmed &&
                        outcome.result != GalaxyBudsNoiseResult.Busy
                    ) {
                        GalaxyBudsSppClient.refreshAsync(
                            appContext, address, model, force = true
                        )
                        var waitedMs = 0L
                        while (!confirmed && waitedMs < 3_000L &&
                            GalaxyBudsSppClient
                                .isPendingNoiseGeneration(
                                    address, model, generation
                                )
                        ) {
                            Thread.sleep(200)
                            waitedMs += 200
                            confirmed =
                                GalaxyBudsSppClient
                                    .confirmedNoiseMode(
                                        address, model
                                    ) == mode
                        }
                    }
                    if (confirmed &&
                        GalaxyBudsSppClient.isPendingNoiseGeneration(
                            address, model, generation
                        )
                    ) {
                        GalaxyBudsSppClient.setPendingProgress(
                            address, model, generation, 1f
                        )
                        refreshCapsule(appContext)
                        Thread.sleep(90)
                    }
                    // Clear only this tap's overlay; a queued
                    // newer tap keeps its own. On Confirmed
                    // the cache already holds the mode, so
                    // clearing lands on the identical solid
                    // segment with no revert.
                    GalaxyBudsSppClient.clearPendingNoiseMode(
                        address, model, generation
                    )
                    Log.i(
                        TAG,
                        "Buds noise button: model=$model mode=$mode " +
                            "result=${outcome.result} " +
                            "confirmed=$confirmed " +
                            "result mode=" +
                            "${outcome.snapshot?.noiseMode} " +
                            "gen=$generation"
                    )
                    refreshCapsule(appContext)
                } finally {
                    pending.finish()
                }
            }.apply { isDaemon = true }.start()
        }
    }

    private fun refreshCapsuleFrame(appContext: Context) {
        runCatching {
            if (!LiveUpdateNotifier
                    .refreshConnectedDevicesCapsuleCached(appContext)
            ) {
                refreshCapsule(appContext)
            }
        }
    }

    private fun refreshCapsule(appContext: Context) {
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
