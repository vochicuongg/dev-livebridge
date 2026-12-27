package com.kakao.taxi.liveupdate

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.lang.reflect.InvocationTargetException

/**
 * Round 557: one-tap Watch colour capture.
 *
 * A bonded Watch only emits its Easy Setup deviceCode frame
 * around a disconnect/reconnect (Round 551 log: silent while
 * connected, SDP/GATT carry no code). Telling every owner to
 * toggle Bluetooth on the watch once is needless friction,
 * so the colour row now offers one tap: this object opens
 * the capture window, disconnects only that Watch's classic
 * profiles (HEADSET/A2DP) for a few seconds, lets the
 * passive scan catch the frame, then reconnects the same
 * profiles. The code is persisted by the scanner the moment
 * it is seen, so this runs once per watch, ever.
 *
 * Safety rails:
 * - Only on an explicit user tap, only the tapped Watch.
 * - Never during a call (audio mode / headset audio check).
 * - Reconnect is scheduled even on timeout, and retried.
 * - Profile disconnect/connect are hidden Android APIs
 *   (@UnsupportedAppUsage, BLUETOOTH_CONNECT only). They are
 *   invoked reflectively and every failure is logged and
 *   reported as "unsupported" so the UI can fall back to
 *   manual colour choice instead of pretending.
 */
internal object GalaxyWatchColourCapture {
    private const val TAG = "LiveUpdateListener"
    private const val PROXY_TIMEOUT_MS = 5_000L
    private const val CAPTURE_TIMEOUT_MS = 20_000L
    private const val POLL_MS = 500L

    @Volatile private var activeAddress: String? = null

    fun isCapturing(address: String): Boolean =
        activeAddress == address

    /**
     * Start capture for one bonded Watch address.
     * Returns a status string for the UI:
     * started / busy / in-call / no-permission /
     * not-found / already-known / unsupported.
     */
    fun start(context: Context, address: String): String {
        val appContext = context.applicationContext
        if (activeAddress != null) return "busy"
        if (!ConnectedDeviceScanner
                .hasBluetoothConnectPermission(appContext)
        ) {
            return "no-permission"
        }
        val adapter = (appContext.getSystemService(
            Context.BLUETOOTH_SERVICE
        ) as? BluetoothManager)?.adapter ?: return "unsupported"
        if (!runCatching { adapter.isEnabled }
                .getOrDefault(false)
        ) {
            return "unsupported"
        }
        val device = runCatching {
            adapter.getRemoteDevice(address)
        }.getOrNull() ?: return "not-found"
        val bonded = runCatching {
            device.bondState == BluetoothDevice.BOND_BONDED
        }.getOrDefault(false)
        if (!bonded) return "not-found"
        val info = ConnectedDeviceScanner.infoFor(device)
        if (info.kind != ConnectedDeviceKind.WATCH &&
            info.fitModel?.hasEasySetupDeviceCode != true
        ) {
            return "not-found"
        }
        // A held code with a known colour needs no capture.
        val held = runCatching {
            ConverterPrefs(appContext).getWatchDeviceCodes()[address]
        }.getOrNull()
        if (held != null &&
            GalaxyWatchTheme.deviceCodeColorArgb(held) != null
        ) {
            return "already-known"
        }
        if (isInCall(appContext)) return "in-call"

        activeAddress = address
        val startedAtMs = SystemClock.elapsedRealtime()
        GalaxyBudsBleScanner.boostWatchCapture(
            appContext, "one-tap-colour-capture"
        )
        Log.i(
            TAG,
            "Watch colour capture start " +
                "${address.takeLast(5)} name=${info.name}"
        )
        Session(
            appContext, adapter, device, address, startedAtMs
        ).begin()
        return "started"
    }

    private fun isInCall(context: Context): Boolean {
        val audio = context.getSystemService(
            Context.AUDIO_SERVICE
        ) as? AudioManager ?: return false
        return runCatching {
            audio.mode == AudioManager.MODE_IN_CALL ||
                audio.mode == AudioManager.MODE_IN_COMMUNICATION ||
                audio.mode == AudioManager.MODE_CALL_SCREENING
        }.getOrDefault(false)
    }

    private class Session(
        private val context: Context,
        private val adapter: BluetoothAdapter,
        private val device: BluetoothDevice,
        private val address: String,
        private val startedAtMs: Long
    ) {
        private val handler = Handler(Looper.getMainLooper())
        private val proxies = mutableMapOf<Int, BluetoothProfile>()
        private val disconnectedProfiles = mutableSetOf<Int>()
        private var disconnectAttempted = false
        private var finished = false

        private val listener = object :
            BluetoothProfile.ServiceListener {
            override fun onServiceConnected(
                profile: Int,
                proxy: BluetoothProfile
            ) {
                proxies[profile] = proxy
                maybeDisconnect()
            }

            override fun onServiceDisconnected(profile: Int) {
                proxies.remove(profile)
            }
        }

        fun begin() {
            for (profile in intArrayOf(
                BluetoothProfile.HEADSET,
                BluetoothProfile.A2DP
            )) {
                val requested = runCatching {
                    adapter.getProfileProxy(
                        context, listener, profile
                    )
                }.getOrDefault(false)
                Log.i(
                    TAG,
                    "Watch colour capture proxy profile=$profile " +
                        "requested=$requested"
                )
            }
            // Disconnect with whatever proxies arrived; a
            // missing proxy must not stall the capture.
            handler.postDelayed(
                { maybeDisconnect(force = true) },
                PROXY_TIMEOUT_MS
            )
            handler.postDelayed(
                { poll() }, POLL_MS
            )
        }

        private fun maybeDisconnect(force: Boolean = false) {
            if (finished || disconnectAttempted) return
            if (!force && proxies.size < 2) return
            disconnectAttempted = true
            if (isInCall(context)) {
                Log.i(
                    TAG,
                    "Watch colour capture abort: call started"
                )
                finish(reconnect = false)
                return
            }
            // Buds coexistence: reconnecting Watch HFP/A2DP
            // can steal the single active headset/audio slot
            // from Buds. If another device holds either
            // profile, do not cycle anything for a colour.
            val otherProfileDevice = proxies.values.any { proxy ->
                runCatching { proxy.connectedDevices }
                    .getOrDefault(emptyList())
                    .any { it.address != address }
            }
            if (otherProfileDevice) {
                Log.i(
                    TAG,
                    "Watch colour capture abort: another " +
                        "device holds a classic profile"
                )
                finish(reconnect = false)
                return
            }
            var anyConnected = false
            for ((profile, proxy) in proxies) {
                val state = runCatching {
                    proxy.getConnectionState(device)
                }.getOrDefault(BluetoothProfile.STATE_DISCONNECTED)
                if (state != BluetoothProfile.STATE_CONNECTED) {
                    continue
                }
                anyConnected = true
                // Headset audio up means a call is using the
                // watch; never drop it for a colour.
                if (profile == BluetoothProfile.HEADSET &&
                    isHeadsetAudioConnected(proxy)
                ) {
                    Log.i(
                        TAG,
                        "Watch colour capture abort: " +
                            "headset audio connected"
                    )
                    finish(reconnect = true)
                    return
                }
                val ok = invokeProfileMethod(
                    proxy, "disconnect", device
                )
                Log.i(
                    TAG,
                    "Watch colour capture disconnect " +
                        "profile=$profile ok=$ok"
                )
                if (ok) disconnectedProfiles += profile
            }
            if (!anyConnected) {
                // Nothing to cycle: the watch may already be
                // in its advertisement window. Keep polling
                // until the capture timeout either way.
                Log.i(
                    TAG,
                    "Watch colour capture: no classic profile " +
                        "connected, listening only"
                )
            } else if (disconnectedProfiles.isEmpty()) {
                Log.i(
                    TAG,
                    "Watch colour capture unsupported: " +
                        "profile disconnect refused"
                )
            }
        }

        private fun isHeadsetAudioConnected(
            proxy: BluetoothProfile
        ): Boolean = runCatching {
            val method = proxy.javaClass.getMethod(
                "isAudioConnected", BluetoothDevice::class.java
            )
            method.invoke(proxy, device) as? Boolean ?: false
        }.getOrDefault(false)

        private fun capturedCode(): Int? {
            val held = runCatching {
                ConverterPrefs(context)
                    .getWatchDeviceCodes()[address]
            }.getOrNull()
            if (held != null) return held
            // The advertisement address can differ from the
            // classic address; a fresh in-window frame with
            // a known colour is this watch reconnecting.
            return GalaxyBudsBleScanner
                .watchObservationsSnapshot()
                .filter {
                    it.capturedInWindow &&
                        it.atElapsedMs >= startedAtMs - 1_000L &&
                        GalaxyWatchTheme
                            .deviceCodeColorArgb(it.deviceCode) != null
                }
                .maxByOrNull { it.atElapsedMs }
                ?.deviceCode
        }

        private fun poll() {
            if (finished) return
            val code = capturedCode()
            val elapsed =
                SystemClock.elapsedRealtime() - startedAtMs
            if (code != null) {
                Log.i(
                    TAG,
                    "Watch colour capture captured code=$code " +
                        "after ${elapsed}ms"
                )
                // Give the reconnect frame a beat to finish,
                // then restore the profiles we dropped.
                handler.postDelayed(
                    { finish(reconnect = true) }, 1_000L
                )
                return
            }
            if (elapsed >= CAPTURE_TIMEOUT_MS) {
                Log.i(
                    TAG,
                    "Watch colour capture timeout, " +
                        "reconnecting profiles"
                )
                finish(reconnect = true)
                return
            }
            handler.postDelayed({ poll() }, POLL_MS)
        }

        private fun finish(reconnect: Boolean) {
            if (finished) return
            finished = true
            if (activeAddress == address) {
                activeAddress = null
            }
            if (reconnect) reconnectProfiles(attempt = 0)
            // Keep proxies long enough for reconnect retries,
            // then release and free the capture slot.
            handler.postDelayed(
                {
                    for ((profile, proxy) in proxies) {
                        runCatching {
                            adapter.closeProfileProxy(
                                profile, proxy
                            )
                        }
                    }
                    proxies.clear()
                    Log.i(
                        TAG,
                        "Watch colour capture done " +
                            address.takeLast(5)
                    )
                },
                20_000L
            )
        }

        // A2DP reconnects directly. Headset connect needs
        // MODIFY_PHONE_STATE (signature), so that call is
        // expected to be refused; HFP returns via the
        // stack's PhonePolicy once A2DP is back (~6-10s),
        // provided the user's Calls policy still allows it.
        private fun reconnectProfiles(attempt: Int) {
            var pending = false
            for (profile in disconnectedProfiles.toList()) {
                val proxy = proxies[profile] ?: continue
                val state = runCatching {
                    proxy.getConnectionState(device)
                }.getOrDefault(BluetoothProfile.STATE_DISCONNECTED)
                if (state == BluetoothProfile.STATE_CONNECTED ||
                    state == BluetoothProfile.STATE_CONNECTING
                ) {
                    continue
                }
                pending = true
                val ok = invokeProfileMethod(
                    proxy, "connect", device
                )
                Log.i(
                    TAG,
                    "Watch colour capture reconnect " +
                        "profile=$profile attempt=$attempt ok=$ok"
                )
            }
            if (pending && attempt < 3) {
                handler.postDelayed(
                    { reconnectProfiles(attempt + 1) },
                    4_000L
                )
            }
        }

        private fun invokeProfileMethod(
            proxy: BluetoothProfile,
            name: String,
            device: BluetoothDevice
        ): Boolean {
            return try {
                val method = proxy.javaClass.getDeclaredMethod(
                    name, BluetoothDevice::class.java
                )
                method.isAccessible = true
                method.invoke(proxy, device) as? Boolean ?: false
            } catch (error: InvocationTargetException) {
                Log.i(
                    TAG,
                    "Watch colour capture $name refused: " +
                        "${error.targetException}"
                )
                false
            } catch (error: Exception) {
                Log.i(
                    TAG,
                    "Watch colour capture $name unavailable: " +
                        "$error"
                )
                false
            }
        }
    }
}
