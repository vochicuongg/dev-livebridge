package com.kakao.taxi.liveupdate

import android.Manifest
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.ParcelUuid
import android.util.Log
import androidx.core.content.ContextCompat
import java.util.UUID

/**
 * Round 179 (owner question): can the disconnect/connect churn
 * stop entirely? Yes — by never seizing the SPP manager channel
 * for reads. Galaxy Buds broadcast battery state in BLE
 * advertisements (Fast Pair service data 0xFE2C and Samsung
 * manufacturer data 0x0075), which can be listened to passively
 * with no connection at all, exactly how the system widget
 * stays current. This scanner logs those payloads first so the
 * battery bytes can be verified on the owner's Buds3 before
 * they drive the pill.
 */
internal object GalaxyBudsBleScanner {
    private const val TAG = "LiveUpdateListener"
    private val FAST_PAIR_UUID =
        ParcelUuid(UUID.fromString("0000fe2c-0000-1000-8000-00805f9b34fb"))
    private var scanning = false
    private var callback: ScanCallback? = null
    private val lastLoggedByAddress = mutableMapOf<String, String>()
    private val gattProbed = mutableSetOf<String>()

    // Round 189: decoded from the owner's Buds3 advertisement
    // 42098102...8000315 while L=86 R=88 case=86: the three
    // bytes before the trailing 00 03 15 are 56 56 58, i.e.
    // case, left, right levels. Passive, no channel seizure.
    @Volatile var latestCase: Int? = null
    @Volatile var latestLeft: Int? = null
    @Volatile var latestRight: Int? = null
    @Volatile var latestLeftCharging: Boolean = false
    @Volatile var latestRightCharging: Boolean = false
    @Volatile var latestCaseCharging: Boolean = false
    @Volatile var onLevelsChanged: (() -> Unit)? = null
    // Round 194: advertisement byte 14 tracked the noise mode
    // in device logs (6 = OFF, 5 = ANC), so Customize changes
    // sync to the Now Bar buttons passively.
    @Volatile var latestNoiseModeCode: Int? = null
    @Volatile var latestNoiseModeAtElapsedMs: Long = 0L

    fun ensureScanning(context: Context) {
        if (scanning) return
        if (ContextCompat.checkSelfPermission(
                context, Manifest.permission.BLUETOOTH_SCAN
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.i(TAG, "Buds BLE scan: BLUETOOTH_SCAN not granted")
            return
        }
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE)
            as? BluetoothManager)?.adapter ?: return
        if (ContextCompat.checkSelfPermission(
                context, Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            runCatching {
                adapter.bondedDevices
                    .filter { it.name?.contains("Buds", true) == true }
                    .forEach {
                        if (gattProbed.add(it.address)) {
                            probeGatt(context, it)
                        }
                    }
            }
        }
        val scanner = adapter.bluetoothLeScanner ?: return
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val record = result.scanRecord ?: return
                val fastPair = record.getServiceData(FAST_PAIR_UUID)
                val samsung = record.getManufacturerSpecificData(0x0075)
                if (fastPair == null && samsung == null) return
                val address = result.device.address ?: return
                val payload = "fp=${fastPair?.toHex()} samsung=${samsung?.toHex()}"
                if (samsung != null && record.deviceName
                        ?.contains("Buds", ignoreCase = true) == true &&
                    samsung.size >= 10
                ) {
                    // Round 191: a level byte above 100 carries
                    // a charging flag (+16, seen as 0x65 for an
                    // 85% charging case in device logs).
                    fun advLevel(index: Int): Int {
                        val raw = samsung[index].toInt() and 0xFF
                        return if (raw > 100) raw - 16 else raw
                    }
                    val case = advLevel(samsung.size - 6)
                    val left = advLevel(samsung.size - 5)
                    val right = advLevel(samsung.size - 4)
                    val leftCharging =
                        (samsung[samsung.size - 5].toInt() and 0xFF) > 100
                    val rightCharging =
                        (samsung[samsung.size - 4].toInt() and 0xFF) > 100
                    val caseCharging =
                        (samsung[samsung.size - 6].toInt() and 0xFF) > 100 ||
                            (latestCase != null && case > latestCase!!) ||
                            (latestCaseCharging && case == latestCase)
                    if (case in 1..100 && left in 1..100 && right in 1..100 &&
                        (case != latestCase || left != latestLeft ||
                            right != latestRight ||
                            leftCharging != latestLeftCharging ||
                            rightCharging != latestRightCharging ||
                            caseCharging != latestCaseCharging)
                    ) {
                        latestCase = case
                        latestLeft = left
                        latestRight = right
                        latestLeftCharging = leftCharging
                        latestRightCharging = rightCharging
                        latestCaseCharging = caseCharging
                        onLevelsChanged?.invoke()
                    }
                    if (samsung.size > 14) {
                        val modeByte = samsung[14].toInt() and 0xFF
                        // Round 196: owner device test showed
                        // the segment inverted, so the byte
                        // mapping swaps.
                        val modeCode = when (modeByte) {
                            5 -> 0
                            6 -> 1
                            else -> null
                        }
                        if (modeCode != null &&
                            modeCode != latestNoiseModeCode
                        ) {
                            latestNoiseModeCode = modeCode
                            latestNoiseModeAtElapsedMs =
                                android.os.SystemClock.elapsedRealtime()
                            onLevelsChanged?.invoke()
                        }
                    }
                }
                if (record.deviceName?.contains("Buds", true) == true &&
                    gattProbed.add(address)
                ) {
                    probeGatt(context, result.device)
                }
                if (lastLoggedByAddress[address] == payload) return
                lastLoggedByAddress[address] = payload
                Log.i(
                    TAG,
                    "Buds BLE adv ${address.takeLast(5)} " +
                        "name=${record.deviceName} rssi=${result.rssi} $payload"
                )
            }

            override fun onScanFailed(errorCode: Int) {
                Log.i(TAG, "Buds BLE scan failed: $errorCode")
                scanning = false
            }
        }
        val filters = listOf(
            ScanFilter.Builder().setServiceData(FAST_PAIR_UUID, byteArrayOf()).build(),
            ScanFilter.Builder().setManufacturerData(0x0075, byteArrayOf()).build()
        )
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
            .setNumOfMatches(ScanSettings.MATCH_NUM_MAX_ADVERTISEMENT)
            .setReportDelay(0L)
            .build()
        runCatching {
            scanner.startScan(filters, settings, cb)
            callback = cb
            scanning = true
            Log.i(TAG, "Buds BLE scan started")
        }.onFailure { Log.i(TAG, "Buds BLE scan start failed: ${it.message}") }
    }

    private fun probeGatt(
        context: Context,
        device: android.bluetooth.BluetoothDevice
    ) {
        if (ContextCompat.checkSelfPermission(
                context, Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED
        ) return
        Log.i(TAG, "Buds GATT probe start ${device.address.takeLast(5)}")
        runCatching {
            device.connectGatt(
                context, false, object : BluetoothGattCallback() {
                    override fun onConnectionStateChange(
                        gatt: BluetoothGatt, status: Int, newState: Int
                    ) {
                        Log.i(TAG, "Buds GATT state status=$status state=$newState")
                        if (newState == BluetoothProfile.STATE_CONNECTED) {
                            gatt.discoverServices()
                        } else if (newState ==
                            BluetoothProfile.STATE_DISCONNECTED
                        ) {
                            gatt.close()
                        }
                    }
                    override fun onServicesDiscovered(
                        gatt: BluetoothGatt, status: Int
                    ) {
                        Log.i(TAG, "Buds GATT discovered status=$status")
                        for (service in gatt.services) {
                            Log.i(TAG, "Buds GATT service ${service.uuid}")
                            for (ch in service.characteristics) {
                                Log.i(
                                    TAG,
                                    "Buds GATT char ${ch.uuid} " +
                                        "props=${ch.properties}"
                                )
                            }
                        }
                        gatt.disconnect()
                    }
                }, android.bluetooth.BluetoothDevice.TRANSPORT_AUTO
            )
        }.onFailure {
            Log.i(TAG, "Buds GATT probe failed: ${it.message}")
        }
    }

    fun stop(context: Context) {
        val cb = callback ?: return
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE)
            as? BluetoothManager)?.adapter
        runCatching { adapter?.bluetoothLeScanner?.stopScan(cb) }
        callback = null
        scanning = false
    }

    private fun ByteArray.toHex(): String =
        joinToString("") { "%02x".format(it.toInt() and 0xFF) }
}
