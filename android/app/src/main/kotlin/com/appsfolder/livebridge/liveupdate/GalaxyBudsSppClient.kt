package com.kakao.taxi.liveupdate

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Snapshot of a Galaxy Buds pair read over Samsung's proprietary
 * SPP/RFCOMM manager channel (round 151, trial).
 *
 * The standard Bluetooth stack only exposes one combined battery
 * value (see [DeviceBatteryReader]); the per-earbud and case
 * levels plus the ANC state exist only in the buds' own status
 * messages on this channel. The buds accept a single manager
 * connection at a time and Samsung's own settings plugin normally
 * holds it, so LiveBridge never keeps the channel: it connects,
 * reads one status snapshot (or sends one ANC command), and
 * disconnects immediately to hand the channel back.
 *
 * Wire format (reverse-engineered protocol, as documented by the
 * GalaxyBudsClient project): frames are
 * `0xFD | header(2, little-endian, low 10 bits = size) | msgId |
 * payload | crc16(2, little-endian) | 0xDD`, where size counts
 * msgId + payload + crc and the CRC is CRC-16/CCITT (poly 0x1021,
 * init 0) over msgId + payload.
 */
internal data class GalaxyBudsSnapshot(
    val address: String,
    val batteryLeft: Int?,
    val batteryRight: Int?,
    val batteryCase: Int?,
    // True = ANC on, false = noise control off, null = unknown
    // (Buds3 has no ambient/adaptive mode, so those never appear).
    val ancEnabled: Boolean?,
    val readAtElapsedMs: Long
)

internal object GalaxyBudsSppClient {

    // Same tag as the listener so one logcat filter catches both.
    private const val TAG = "LiveUpdateListener"

    // Samsung's SPP service for Buds2 and later (incl. Buds3).
    private val SPP_UUID: UUID = UUID.fromString("2e73a4ad-332d-41fc-90e2-16bef06523f2")

    private const val SOM = 0xFD
    private const val EOM = 0xDD

    private const val MSG_STATUS_UPDATED = 96
    private const val MSG_EXTENDED_STATUS_UPDATED = 97
    private const val MSG_NOISE_CONTROLS_UPDATE = 119
    private const val MSG_NOISE_CONTROLS = 120
    private const val MSG_MANAGER_INFO = 136
    private const val MSG_ACKNOWLEDGEMENT = 66

    private const val NOISE_MODE_OFF = 0
    private const val NOISE_MODE_ANC = 1

    // A successful snapshot is reused for this long before the
    // capsule monitoring re-reads it; a failed attempt (usually
    // Samsung's plugin holding the channel) backs off instead of
    // retrying on every 4s snapshot sync.
    private const val SUCCESS_COOLDOWN_MS = 120_000L
    private const val FAILURE_COOLDOWN_MS = 60_000L
    private const val CONNECT_TIMEOUT_MS = 8_000L
    private const val READ_TIMEOUT_MS = 6_000L
    private const val COMMAND_TIMEOUT_MS = 3_000L

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "galaxy-buds-spp").apply { isDaemon = true }
    }
    private val cache = ConcurrentHashMap<String, GalaxyBudsSnapshot>()
    private val lastAttemptElapsedMs = ConcurrentHashMap<String, Long>()
    private val lastAttemptSucceeded = ConcurrentHashMap<String, Boolean>()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()

    fun cached(address: String): GalaxyBudsSnapshot? = cache[address]

    /** Folds any cached Buds snapshot into the scanned device list. */
    fun mergeInto(devices: List<ConnectedDeviceInfo>): List<ConnectedDeviceInfo> =
        devices.map { device ->
            val snapshot = cache[device.address] ?: return@map device
            device.copy(
                budsBatteryLeft = snapshot.batteryLeft,
                budsBatteryRight = snapshot.batteryRight,
                budsBatteryCase = snapshot.batteryCase,
                budsAncEnabled = snapshot.ancEnabled
            )
        }

    /**
     * Reads a fresh snapshot in the background when the cached one
     * is stale (or [force] is set, e.g. the buds just connected).
     * [onDone] runs on the SPP thread after an actual attempt;
     * when the cache is still fresh or a read is already running
     * it is not called at all, so callers can safely re-sync from
     * the callback without looping.
     */
    fun refreshAsync(
        context: Context,
        address: String,
        force: Boolean = false,
        onDone: (GalaxyBudsSnapshot?) -> Unit = {}
    ) {
        if (!force && !isStale(address)) {
            return
        }
        if (!inFlight.add(address)) {
            return
        }
        val appContext = context.applicationContext
        executor.execute {
            val snapshot = runCatching {
                readSnapshotBlocking(appContext, address)
            }.onFailure { error ->
                Log.i(TAG, "Buds SPP snapshot failed for ${address.takeLast(5)}: ${error.message}")
            }.getOrNull()
            recordAttempt(address, snapshot)
            inFlight.remove(address)
            onDone(snapshot ?: cache[address])
        }
    }

    /**
     * Sends one ANC on/off command, then re-reads the status on the
     * same short-lived connection so the capsule reflects what the
     * buds actually applied. [onDone] runs on the SPP thread.
     */
    fun setAncAsync(
        context: Context,
        address: String,
        enabled: Boolean,
        onDone: (GalaxyBudsSnapshot?) -> Unit = {}
    ) {
        if (!inFlight.add(address)) {
            onDone(cache[address])
            return
        }
        val appContext = context.applicationContext
        executor.execute {
            val snapshot = runCatching {
                setAncBlocking(appContext, address, enabled)
            }.onFailure { error ->
                Log.i(
                    TAG,
                    "Buds SPP ANC ${if (enabled) "on" else "off"} failed " +
                        "for ${address.takeLast(5)}: ${error.message}"
                )
            }.getOrNull()
            recordAttempt(address, snapshot)
            inFlight.remove(address)
            onDone(snapshot ?: cache[address])
        }
    }

    private fun isStale(address: String): Boolean {
        val lastAttempt = lastAttemptElapsedMs[address] ?: return true
        val cooldown = if (lastAttemptSucceeded[address] == true) {
            SUCCESS_COOLDOWN_MS
        } else {
            FAILURE_COOLDOWN_MS
        }
        return SystemClock.elapsedRealtime() - lastAttempt >= cooldown
    }

    private fun recordAttempt(address: String, snapshot: GalaxyBudsSnapshot?) {
        lastAttemptElapsedMs[address] = SystemClock.elapsedRealtime()
        lastAttemptSucceeded[address] = snapshot != null
        if (snapshot != null) {
            cache[address] = snapshot
        }
    }

    private fun readSnapshotBlocking(context: Context, address: String): GalaxyBudsSnapshot? {
        return withSocket(context, address) { socket ->
            sendManagerInfo(socket)
            val status = readUntil(socket, READ_TIMEOUT_MS) { message ->
                message.id == MSG_EXTENDED_STATUS_UPDATED ||
                    message.id == MSG_STATUS_UPDATED
            }
            status?.let { parseStatus(address, it, previous = cache[address]) }
        }
    }

    private fun setAncBlocking(
        context: Context,
        address: String,
        enabled: Boolean
    ): GalaxyBudsSnapshot? {
        return withSocket(context, address) { socket ->
            sendManagerInfo(socket)
            // Let the buds push their current status first so the
            // command lands on a settled manager session; a missing
            // status push is not fatal, the command still goes out.
            var latest = readUntil(socket, COMMAND_TIMEOUT_MS) { message ->
                message.id == MSG_EXTENDED_STATUS_UPDATED ||
                    message.id == MSG_STATUS_UPDATED
            }?.let { parseStatus(address, it, previous = cache[address]) }

            writeFrame(
                socket,
                MSG_NOISE_CONTROLS,
                byteArrayOf((if (enabled) NOISE_MODE_ANC else NOISE_MODE_OFF).toByte())
            )
            Log.i(TAG, "Buds SPP ANC command sent: enabled=$enabled")

            val deadline = SystemClock.elapsedRealtime() + COMMAND_TIMEOUT_MS
            while (SystemClock.elapsedRealtime() < deadline) {
                val remaining = deadline - SystemClock.elapsedRealtime()
                val message = readFrame(socket, remaining) ?: break
                when (message.id) {
                    MSG_EXTENDED_STATUS_UPDATED, MSG_STATUS_UPDATED -> {
                        latest = parseStatus(address, message, previous = latest)
                        if (latest?.ancEnabled == enabled) break
                    }
                    MSG_NOISE_CONTROLS_UPDATE -> {
                        val mode = message.payload.firstOrNull()?.toInt()?.and(0xFF)
                        latest = (latest ?: cache[address])?.copy(
                            ancEnabled = ancFromMode(mode),
                            readAtElapsedMs = SystemClock.elapsedRealtime()
                        )
                        if (latest?.ancEnabled == enabled) break
                    }
                    MSG_ACKNOWLEDGEMENT -> {
                        // Command acknowledged without a status push:
                        // trust the requested state for the capsule.
                        latest = (latest ?: cache[address])?.copy(
                            ancEnabled = enabled,
                            readAtElapsedMs = SystemClock.elapsedRealtime()
                        )
                        break
                    }
                }
            }
            latest
        }
    }

    private fun ancFromMode(mode: Int?): Boolean? = when (mode) {
        NOISE_MODE_ANC -> true
        NOISE_MODE_OFF -> false
        else -> null
    }

    private fun parseStatus(
        address: String,
        message: SppFrame,
        previous: GalaxyBudsSnapshot?
    ): GalaxyBudsSnapshot? {
        val payload = message.payload
        fun level(index: Int): Int? =
            payload.getOrNull(index)?.toInt()?.and(0xFF)?.takeIf { it in 0..100 }
        val snapshot = when (message.id) {
            // Extended status: [2]=battery L, [3]=battery R,
            // [7]=battery case, [12]=noise control mode.
            MSG_EXTENDED_STATUS_UPDATED -> {
                if (payload.size < 13) return previous
                GalaxyBudsSnapshot(
                    address = address,
                    batteryLeft = level(2),
                    batteryRight = level(3),
                    batteryCase = level(7),
                    ancEnabled = ancFromMode(payload[12].toInt() and 0xFF),
                    readAtElapsedMs = SystemClock.elapsedRealtime()
                )
            }
            // Plain status: [1]=battery L, [2]=battery R,
            // [6]=battery case; no noise mode, keep the previous one.
            MSG_STATUS_UPDATED -> {
                if (payload.size < 7) return previous
                GalaxyBudsSnapshot(
                    address = address,
                    batteryLeft = level(1),
                    batteryRight = level(2),
                    batteryCase = level(6),
                    ancEnabled = previous?.ancEnabled,
                    readAtElapsedMs = SystemClock.elapsedRealtime()
                )
            }
            else -> return previous
        }
        Log.i(
            TAG,
            "Buds SPP snapshot ${address.takeLast(5)}: " +
                "L=${snapshot.batteryLeft} R=${snapshot.batteryRight} " +
                "case=${snapshot.batteryCase} anc=${snapshot.ancEnabled}"
        )
        return snapshot
    }

    private data class SppFrame(val id: Int, val payload: ByteArray)

    private fun sendManagerInfo(socket: BluetoothSocket) {
        // [1, clientType=Samsung, Android SDK] — the same hello the
        // official manager sends; some firmware only pushes the
        // extended status after it.
        writeFrame(
            socket,
            MSG_MANAGER_INFO,
            byteArrayOf(1, 1, Build.VERSION.SDK_INT.coerceAtMost(255).toByte())
        )
    }

    private fun writeFrame(socket: BluetoothSocket, id: Int, payload: ByteArray) {
        val size = 1 + payload.size + 2
        val crc = crc16(byteArrayOf(id.toByte()) + payload)
        val frame = ByteArray(1 + 2 + size + 1)
        frame[0] = SOM.toByte()
        frame[1] = (size and 0xFF).toByte()
        frame[2] = ((size shr 8) and 0xFF).toByte()
        frame[3] = id.toByte()
        payload.copyInto(frame, destinationOffset = 4)
        frame[4 + payload.size] = (crc and 0xFF).toByte()
        frame[5 + payload.size] = ((crc shr 8) and 0xFF).toByte()
        frame[frame.lastIndex] = EOM.toByte()
        socket.outputStream.write(frame)
        socket.outputStream.flush()
    }

    /** Reads frames until [accept] matches or the deadline passes. */
    private fun readUntil(
        socket: BluetoothSocket,
        timeoutMs: Long,
        accept: (SppFrame) -> Boolean
    ): SppFrame? {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (true) {
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining <= 0) return null
            val frame = readFrame(socket, remaining) ?: return null
            Log.i(TAG, "Buds SPP frame id=${frame.id} payload=${frame.payload.size}B")
            if (accept(frame)) return frame
        }
    }

    // Stream reassembly buffer, only touched on the SPP thread.
    private val readBuffer = mutableListOf<Byte>()

    private fun readFrame(socket: BluetoothSocket, timeoutMs: Long): SppFrame? {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        val chunk = ByteArray(512)
        while (true) {
            extractFrame()?.let { return it }
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining <= 0) return null
            // BluetoothSocket streams have no read timeout; the
            // watchdog in withSocket closes the socket at the
            // session deadline, which unblocks this read.
            val read = try {
                socket.inputStream.read(chunk)
            } catch (error: IOException) {
                return null
            }
            if (read < 0) return null
            for (index in 0 until read) {
                readBuffer.add(chunk[index])
            }
        }
    }

    private fun extractFrame(): SppFrame? {
        while (readBuffer.isNotEmpty() && readBuffer[0].toInt() and 0xFF != SOM) {
            readBuffer.removeAt(0)
        }
        if (readBuffer.size < 4) return null
        val header = (readBuffer[1].toInt() and 0xFF) or
            ((readBuffer[2].toInt() and 0xFF) shl 8)
        val size = header and 0x3FF
        if (size < 3) {
            readBuffer.removeAt(0)
            return extractFrame()
        }
        val total = 1 + 2 + size + 1
        if (readBuffer.size < total) return null
        val raw = ByteArray(total) { readBuffer[it] }
        repeat(total) { readBuffer.removeAt(0) }
        if (raw[raw.lastIndex].toInt() and 0xFF != EOM) {
            return extractFrame()
        }
        val id = raw[3].toInt() and 0xFF
        val payload = raw.copyOfRange(4, 4 + size - 3)
        val crcReceived = (raw[4 + payload.size].toInt() and 0xFF) or
            ((raw[5 + payload.size].toInt() and 0xFF) shl 8)
        if (crc16(byteArrayOf(id.toByte()) + payload) != crcReceived) {
            Log.i(TAG, "Buds SPP frame id=$id dropped: CRC mismatch")
            return extractFrame()
        }
        return SppFrame(id, payload)
    }

    private fun crc16(data: ByteArray): Int {
        var crc = 0
        for (byte in data) {
            crc = crc xor ((byte.toInt() and 0xFF) shl 8)
            repeat(8) {
                crc = if (crc and 0x8000 != 0) {
                    (crc shl 1) xor 0x1021
                } else {
                    crc shl 1
                }
                crc = crc and 0xFFFF
            }
        }
        return crc
    }

    private fun <T> withSocket(
        context: Context,
        address: String,
        block: (BluetoothSocket) -> T
    ): T? {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.i(TAG, "Buds SPP skipped: BLUETOOTH_CONNECT not granted")
            return null
        }
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)
            ?.adapter
            ?: return null
        if (!adapter.isEnabled) return null
        val device = runCatching { adapter.getRemoteDevice(address) }.getOrNull()
            ?: return null
        runCatching { adapter.cancelDiscovery() }
        val socket = runCatching {
            device.createRfcommSocketToServiceRecord(SPP_UUID)
        }.getOrNull() ?: return null

        readBuffer.clear()
        // Watchdog: connect() and stream reads block without a
        // timeout API, so close the socket from another thread if
        // the whole session overruns.
        val sessionDeadlineMs = CONNECT_TIMEOUT_MS + READ_TIMEOUT_MS + COMMAND_TIMEOUT_MS
        val watchdog = Thread {
            try {
                Thread.sleep(sessionDeadlineMs)
                runCatching { socket.close() }
            } catch (_: InterruptedException) {
                // Session finished in time.
            }
        }.apply { isDaemon = true; start() }

        try {
            socket.connect()
            Log.i(TAG, "Buds SPP connected to ${address.takeLast(5)}")
            return block(socket)
        } finally {
            watchdog.interrupt()
            runCatching { socket.close() }
            Log.i(TAG, "Buds SPP disconnected from ${address.takeLast(5)}")
        }
    }
}
