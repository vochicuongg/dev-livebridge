package com.kakao.taxi.liveupdate

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.os.SystemClock
import android.util.Log
import java.util.UUID

/**
 * Round 550: read a connected Watch's Easy Setup deviceCode
 * without disconnecting it.
 *
 * Round 549 only listened for the BLE Easy Setup
 * advertisement, and Cường's bonded Watch FE stayed neutral
 * blue with no code logged: a watch that is already
 * connected to the phone has no reason to emit the
 * setup/auto-connect advertisement (purpose 1/2), so the
 * passive scan can stay silent for as long as the watch
 * stays connected. Hypothesis under test: Samsung may also
 * publish the code in the device-ID service UUID
 * (d908aab5-...-86a553db<code>, proven for Buds, NOT yet
 * proven for Watch), which the Bluetooth stack caches
 * from SDP at pairing time. Three
 * connected-state routes, cheapest first, each logged so
 * one device test settles which route carries the code:
 *
 *  1. sdp-cache: BluetoothDevice.getUuids(), the cached SDP
 *     list, no radio traffic at all. The full UUID list is
 *     logged either way, so a negative result is evidence,
 *     not silence.
 *  2. sdp-fetch: fetchUuidsWithSdp() + ACTION_UUID, a fresh
 *     SDP query over the existing ACL, throttled.
 *  3. gatt: a short LE GATT connection, service discovery,
 *     device-ID UUID among the services, plus Device
 *     Information (0x180A) model/serial/manufacturer reads
 *     logged raw. Throttled hard, closed on completion or
 *     timeout, never held.
 *
 * A captured code only fills a still-neutral theme through
 * the proven-colour table; an unproven code (FE included,
 * until its colour order is pinned) stays neutral and is
 * logged raw. User choice and SKU/name colour still win.
 */
internal object GalaxyWatchCodeProbe {
    private const val TAG = "LiveUpdateListener"
    private const val FETCH_THROTTLE_MS = 10 * 60_000L
    private const val GATT_THROTTLE_MS = 30 * 60_000L
    private const val GATT_TIMEOUT_MS = 20_000L
    private const val ADV_LOG_THROTTLE_MS = 10 * 60_000L
    // Round 551: Cường's Round 550 log had no probe line at
    // all. The probe logged once per process (signature
    // dedupe) and then went silent behind 10/30-minute
    // throttles, while Battery widget spam rotated the
    // logcat buffer, so a later log grab showed nothing.
    // Status/skip lines now repeat at most once a minute:
    // any log grab contains a probe line or its skip reason.
    private const val STATUS_LOG_THROTTLE_MS = 60_000L

    private val DIS_SERVICE: UUID =
        UUID.fromString("0000180a-0000-1000-8000-00805f9b34fb")
    private val DIS_CHARS: List<UUID> = listOf(
        // Model number, serial number, manufacturer name.
        UUID.fromString("00002a24-0000-1000-8000-00805f9b34fb"),
        UUID.fromString("00002a25-0000-1000-8000-00805f9b34fb"),
        UUID.fromString("00002a29-0000-1000-8000-00805f9b34fb")
    )

    private val observations =
        mutableMapOf<String, GalaxyWatchEasySetup.Observation>()
    private val lastLogSignature = mutableMapOf<String, String>()
    private val lastFetchAtMs = mutableMapOf<String, Long>()
    private val lastGattAtMs = mutableMapOf<String, Long>()
    private val lastAdvLogAtMs = mutableMapOf<String, Long>()
    private val lastStatusLogAtMs = mutableMapOf<String, Long>()
    private val lastRecordLogAtMs = mutableMapOf<String, Long>()
    @Volatile private var lastSkipLogAtMs = 0L
    private val gattInFlight = mutableSetOf<String>()
    private var uuidReceiverRegistered = false

    @Volatile var onCodeChanged: (() -> Unit)? = null

    fun observationsSnapshot():
        List<GalaxyWatchEasySetup.Observation> =
        synchronized(observations) { observations.values.toList() }

    /** Round 552: persisted codes as observations. */
    fun persistedObservations(context: Context):
        List<GalaxyWatchEasySetup.Observation> =
        runCatching {
            ConverterPrefs(context).getWatchDeviceCodes()
                .mapNotNull { (address, code) ->
                    GalaxyWatchEasySetup.observationFromCode(
                        deviceCode = code,
                        frame = "persisted",
                        address = address,
                        atElapsedMs = 0L
                    )
                }
        }.getOrDefault(emptyList())

    private fun record(
        source: String,
        address: String,
        uuidStrings: List<String>,
        context: Context? = null
    ): Int? {
        val code = GalaxyWatchEasySetup
            .deviceCodeFromServiceUuids(uuidStrings)
        val signature = "$source|$code|${uuidStrings.sorted()}"
        val nowMs = SystemClock.elapsedRealtime()
        val logChanged = synchronized(lastLogSignature) {
            val previous = lastLogSignature[address]
            lastLogSignature[address] = signature
            val lastLog = synchronized(lastRecordLogAtMs) {
                lastRecordLogAtMs[address] ?: 0L
            }
            val due = previous != signature ||
                nowMs - lastLog >= STATUS_LOG_THROTTLE_MS
            if (due) {
                synchronized(lastRecordLogAtMs) {
                    lastRecordLogAtMs[address] = nowMs
                }
            }
            due
        }
        if (logChanged) {
            val colour = code?.let {
                GalaxyWatchTheme.deviceCodeColorArgb(it)
            }
            Log.i(
                TAG,
                "Watch code probe $source ${address.takeLast(5)} " +
                    "uuids=$uuidStrings deviceCode=$code " +
                    "model=${code?.let {
                        GalaxyWatchEasySetup.modelName(it)
                    }} colour=" +
                    if (colour != null) "known" else "unknown"
            )
        }
        if (code != null) {
            val observation = GalaxyWatchEasySetup
                .observationFromCode(
                    deviceCode = code,
                    frame = source,
                    address = address,
                    atElapsedMs = SystemClock.elapsedRealtime()
                )
            if (observation != null) {
                val changed = synchronized(observations) {
                    val previous = observations[address]
                    observations[address] = observation
                    previous?.deviceCode != code
                }
                context?.let { ctx ->
                    runCatching {
                        ConverterPrefs(ctx).setWatchDeviceCode(
                            address, code
                        )
                    }
                }
                if (changed) onCodeChanged?.invoke()
            }
        }
        return code
    }

    /**
     * Probe one connected watch. Cheap to call on every
     * scan: cached UUIDs are a map read, fetch/GATT are
     * throttled per address and skipped once a code is held.
     */
    fun ensureProbe(
        context: Context,
        device: BluetoothDevice,
        connected: Boolean = true
    ) {
        val nowMs = SystemClock.elapsedRealtime()
        if (!ConnectedDeviceScanner
                .hasBluetoothConnectPermission(context)
        ) {
            if (nowMs - lastSkipLogAtMs >=
                STATUS_LOG_THROTTLE_MS
            ) {
                lastSkipLogAtMs = nowMs
                Log.i(
                    TAG,
                    "Watch code probe skip: " +
                        "no BLUETOOTH_CONNECT permission"
                )
            }
            return
        }
        val address = runCatching { device.address }
            .getOrNull()
        if (address == null) {
            if (nowMs - lastSkipLogAtMs >=
                STATUS_LOG_THROTTLE_MS
            ) {
                lastSkipLogAtMs = nowMs
                Log.i(
                    TAG,
                    "Watch code probe skip: address unreadable"
                )
            }
            return
        }
        val statusDue = synchronized(lastStatusLogAtMs) {
            val last = lastStatusLogAtMs[address] ?: 0L
            if (nowMs - last >= STATUS_LOG_THROTTLE_MS) {
                lastStatusLogAtMs[address] = nowMs
                true
            } else {
                false
            }
        }
        if (statusDue) {
            val held = synchronized(observations) {
                observations[address]?.deviceCode
            } ?: runCatching {
                ConverterPrefs(context).getWatchDeviceCodes()[address]
            }.getOrNull()
            // Round 552: Bluetooth metadata surface, logged
            // once a minute with status. type/class/alias
            // carry no colour (hidden metadata needs
            // BLUETOOTH_PRIVILEGED, no colour key exists);
            // this line is the on-device evidence.
            val metaType = runCatching { device.type }.getOrNull()
            val metaClass = runCatching {
                device.bluetoothClass?.deviceClass
            }.getOrNull()
            Log.i(
                TAG,
                "Watch code probe status " +
                    "${address.takeLast(5)} " +
                    "connected=$connected heldCode=$held " +
                    "type=$metaType class=$metaClass"
            )
        }

        // Route 0, diagnostic only: is the Round 549 adv
        // route seeing anything at all while connected?
        val advSeen = GalaxyBudsBleScanner
            .watchObservationsSnapshot()
            .any { it.address == address }
        val advLogDue = synchronized(lastAdvLogAtMs) {
            val last = lastAdvLogAtMs[address] ?: 0L
            if (nowMs - last >= ADV_LOG_THROTTLE_MS) {
                lastAdvLogAtMs[address] = nowMs
                true
            } else {
                false
            }
        }
        if (advLogDue && !advSeen) {
            Log.i(
                TAG,
                "Watch code probe adv ${address.takeLast(5)} " +
                    "none while connected (expected: bonded " +
                    "watch need not advertise Easy Setup)"
            )
        }

        // Route 1: cached SDP UUID list.
        val cachedUuids = runCatching {
            device.uuids?.map { it.uuid.toString() }
        }.getOrNull().orEmpty()
        if (record(
                "sdp-cache", address, cachedUuids, context
            ) != null
        ) {
            return
        }

        if (!connected) {
            if (statusDue) {
                Log.i(
                    TAG,
                    "Watch code probe skip " +
                        "${address.takeLast(5)} sdp-fetch/gatt: " +
                        "bonded but not connected, " +
                        "cache route only"
                )
            }
            return
        }
        // Route 2: fresh SDP query over the existing ACL.
        val fetchDue = synchronized(lastFetchAtMs) {
            val last = lastFetchAtMs[address] ?: 0L
            if (nowMs - last >= FETCH_THROTTLE_MS) {
                lastFetchAtMs[address] = nowMs
                true
            } else {
                false
            }
        }
        if (fetchDue) {
            ensureUuidReceiver(context)
            val started = runCatching {
                device.fetchUuidsWithSdp()
            }.getOrDefault(false)
            Log.i(
                TAG,
                "Watch code probe sdp-fetch ${address.takeLast(5)} " +
                    "started=$started"
            )
        } else if (statusDue) {
            Log.i(
                TAG,
                "Watch code probe skip ${address.takeLast(5)} " +
                    "sdp-fetch: throttled"
            )
        }

        // Route 3: short GATT service discovery + DIS reads.
        val gattDue = synchronized(lastGattAtMs) {
            val last = lastGattAtMs[address] ?: 0L
            if (nowMs - last >= GATT_THROTTLE_MS &&
                address !in gattInFlight
            ) {
                lastGattAtMs[address] = nowMs
                gattInFlight += address
                true
            } else {
                false
            }
        }
        if (gattDue) {
            startGattProbe(context, device, address)
        } else if (statusDue) {
            Log.i(
                TAG,
                "Watch code probe skip ${address.takeLast(5)} " +
                    "gatt: throttled or in flight"
            )
        }
    }

    private fun ensureUuidReceiver(context: Context) {
        synchronized(this) {
            if (uuidReceiverRegistered) return
            uuidReceiverRegistered = true
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(
                receiverContext: Context,
                intent: Intent
            ) {
                if (intent.action != BluetoothDevice.ACTION_UUID) {
                    return
                }
                val device = if (
                    Build.VERSION.SDK_INT >=
                    Build.VERSION_CODES.TIRAMISU
                ) {
                    intent.getParcelableExtra(
                        BluetoothDevice.EXTRA_DEVICE,
                        BluetoothDevice::class.java
                    )
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(
                        BluetoothDevice.EXTRA_DEVICE
                    )
                } ?: return
                val address = runCatching { device.address }
                    .getOrNull() ?: return
                val parcelUuids: Array<ParcelUuid> = if (
                    Build.VERSION.SDK_INT >=
                    Build.VERSION_CODES.TIRAMISU
                ) {
                    intent.getParcelableArrayExtra(
                        BluetoothDevice.EXTRA_UUID,
                        ParcelUuid::class.java
                    )?.filterIsInstance<ParcelUuid>()
                        ?.toTypedArray() ?: emptyArray()
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayExtra(
                        BluetoothDevice.EXTRA_UUID
                    )?.filterIsInstance<ParcelUuid>()
                        ?.toTypedArray() ?: emptyArray()
                }
                record(
                    "sdp-fetch",
                    address,
                    parcelUuids.map { it.uuid.toString() }
                )
            }
        }
        runCatching {
            context.applicationContext.registerReceiver(
                receiver,
                IntentFilter(BluetoothDevice.ACTION_UUID)
            )
        }.onFailure {
            synchronized(this) { uuidReceiverRegistered = false }
            Log.i(TAG, "Watch code probe uuid receiver failed: $it")
        }
    }

    private fun startGattProbe(
        context: Context,
        device: BluetoothDevice,
        address: String
    ) {
        val handler = Handler(Looper.getMainLooper())
        var gattRef: BluetoothGatt? = null
        var finished = false
        val disQueue = ArrayDeque<BluetoothGattCharacteristic>()

        fun finish(reason: String) {
            if (finished) return
            finished = true
            synchronized(gattInFlight) { gattInFlight -= address }
            Log.i(
                TAG,
                "Watch code probe gatt ${address.takeLast(5)} " +
                    "done: $reason"
            )
            runCatching { gattRef?.disconnect() }
            runCatching { gattRef?.close() }
        }

        fun readNextDis() {
            val gatt = gattRef ?: return finish("no gatt")
            val next = disQueue.removeFirstOrNull()
                ?: return finish("dis read complete")
            val started = runCatching {
                @Suppress("DEPRECATION")
                gatt.readCharacteristic(next)
            }.getOrDefault(false)
            if (!started) {
                Log.i(
                    TAG,
                    "Watch code probe gatt dis ${next.uuid} " +
                        "read not started"
                )
                readNextDis()
            }
        }

        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(
                gatt: BluetoothGatt,
                status: Int,
                newState: Int
            ) {
                Log.i(
                    TAG,
                    "Watch code probe gatt ${address.takeLast(5)} " +
                        "state=$newState status=$status"
                )
                when (newState) {
                    BluetoothProfile.STATE_CONNECTED -> {
                        val started = runCatching {
                            gatt.discoverServices()
                        }.getOrDefault(false)
                        if (!started) finish("discover not started")
                    }
                    BluetoothProfile.STATE_DISCONNECTED ->
                        finish("disconnected")
                }
            }

            override fun onServicesDiscovered(
                gatt: BluetoothGatt,
                status: Int
            ) {
                val services = runCatching { gatt.services }
                    .getOrNull().orEmpty()
                val serviceUuids = services.map {
                    it.uuid.toString()
                }
                Log.i(
                    TAG,
                    "Watch code probe gatt ${address.takeLast(5)} " +
                        "services status=$status $serviceUuids"
                )
                record("gatt", address, serviceUuids)
                val dis = services.firstOrNull {
                    it.uuid == DIS_SERVICE
                }
                if (dis == null) {
                    finish("no DIS service")
                    return
                }
                for (uuid in DIS_CHARS) {
                    dis.getCharacteristic(uuid)?.let {
                        disQueue.addLast(it)
                    }
                }
                if (disQueue.isEmpty()) {
                    finish("DIS present, no model/serial chars")
                } else {
                    readNextDis()
                }
            }

            private fun onDisValue(
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray?
            ) {
                // Both the pre-33 and 33+ callbacks can fire;
                // only the head-of-queue char advances it.
                if (disQueue.firstOrNull()?.uuid !=
                    characteristic.uuid
                ) {
                    return
                }
                disQueue.removeFirstOrNull()
                val text = value
                    ?.toString(Charsets.UTF_8)
                    ?.trim { it <= ' ' }
                Log.i(
                    TAG,
                    "Watch code probe gatt dis " +
                        "${characteristic.uuid} value=$text"
                )
                readNextDis()
            }

            @Deprecated("pre-33 callback, kept for old stacks")
            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int
            ) {
                @Suppress("DEPRECATION")
                onDisValue(characteristic, characteristic.value)
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
                status: Int
            ) {
                onDisValue(characteristic, value)
            }
        }

        gattRef = runCatching {
            device.connectGatt(
                context.applicationContext,
                false,
                callback,
                BluetoothDevice.TRANSPORT_LE
            )
        }.getOrNull()
        if (gattRef == null) {
            finish("connectGatt returned null")
            return
        }
        handler.postDelayed(
            { finish("timeout") },
            GATT_TIMEOUT_MS
        )
    }
}
