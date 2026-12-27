package com.kakao.taxi.liveupdate

import android.Manifest
import android.bluetooth.BluetoothManager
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
    @Volatile var latestAtElapsedMs: Long = 0L
    // Round 304: last Buds advertisement of any payload, valid
    // levels or not. Closing the lid stops the advertisements
    // (and may zero the level bytes first), so silence here is
    // the close-case signal the SPP channel never confirms.
    @Volatile var lastAdvAtElapsedMs: Long = 0L
    // Round 599: per-address advertisement times. The
    // global timestamp above cannot prove which pair is
    // present, so open-case holding reads only the held
    // pair's known addresses from this map.
    private val lastAdvAtByAddress =
        mutableMapOf<String, Long>()

    fun lastAdvAtByAddressSnapshot(): Map<String, Long> =
        synchronized(lastAdvAtByAddress) {
            lastAdvAtByAddress.toMap()
        }

    @Volatile var onLevelsChanged: (() -> Unit)? = null
    // Round 194: advertisement byte 14 tracked the noise mode
    // in device logs (6 = OFF, 5 = ANC), so Customize changes
    // sync to the Now Bar buttons passively.
    @Volatile var latestNoiseModeCode: Int? = null
    @Volatile var latestNoiseModeAtElapsedMs: Long = 0L
    @Volatile private var lastPayloadTriggerAtElapsedMs: Long = 0L

    // Round 549: Watch Easy Setup deviceCode observations
    // from the same passive 0x0075 scan (no extra scan, no
    // connection). Keyed by advertised address; the raw code
    // is logged once per change so a device test can pin
    // codes whose colour order is not proven yet (FE etc).
    private val watchObservations =
        mutableMapOf<String, GalaxyWatchEasySetup.Observation>()
    @Volatile var onWatchCodeChanged: (() -> Unit)? = null

    // Round 595: renamed pair identity from advertisement
    // service UUIDs. Cached SDP (device.uuids) can lack the
    // device-ID UUID, leaving UNKNOWN/no SPP/home --.
    data class BudsIdentityObservation(
        val address: String,
        val advertisedName: String?,
        val identity: GalaxyBudsIdentity,
        val atElapsedMs: Long
    )
    private val budsIdentities =
        mutableMapOf<String, BudsIdentityObservation>()
    @Volatile var onBudsIdentityChanged: (() -> Unit)? = null

    fun budsIdentityFor(
        address: String,
        name: String?,
        addressOnly: Boolean = false
    ): GalaxyBudsIdentity? {
        val nowMs = android.os.SystemClock.elapsedRealtime()
        val fresh = synchronized(budsIdentities) {
            budsIdentities.values.filter {
                nowMs - it.atElapsedMs <= 180_000L
            }
        }
        fresh.firstOrNull { it.address == address }
            ?.let { return it.identity }
        // Round 637: an explicit other-brand pair may
        // only be upgraded by its own address, never by a
        // name match with a different Galaxy pair.
        if (addressOnly) return null
        val normalized = name?.trim()?.lowercase()
        if (!normalized.isNullOrEmpty()) {
            fresh.firstOrNull {
                it.advertisedName?.trim()?.lowercase() ==
                    normalized
            }?.let { return it.identity }
        }
        // Round 596: never assign the only fresh identity to
        // a different address/name. Other renamed pairs work
        // because their own SDP/name still identifies them;
        // a lone advertisement is not proof for this pair.
        return null
    }

    private fun observeBudsIdentity(
        address: String,
        advertisedName: String?,
        serviceUuids: Collection<String>
    ): GalaxyBudsIdentity? {
        val identity = GalaxyBudsModel
            .identityFromServiceUuids(serviceUuids)
            ?: return null
        val observation = BudsIdentityObservation(
            address, advertisedName, identity,
            android.os.SystemClock.elapsedRealtime()
        )
        val changed = synchronized(budsIdentities) {
            val previous = budsIdentities[address]
            budsIdentities[address] = observation
            previous?.identity != identity ||
                previous.advertisedName != advertisedName
        }
        if (changed) {
            Log.i(
                TAG,
                "Buds identity adv ${address.takeLast(5)} " +
                    "name=$advertisedName " +
                    "model=${identity.model} " +
                    "deviceId=${identity.deviceId}"
            )
            onBudsIdentityChanged?.invoke()
        }
        return identity
    }
    @Volatile private var appContext: Context? = null
    @Volatile private var captureWindowUntilMs: Long = 0L
    // Round 557: Android silently downgrades a long-running
    // filtered scan to LOW_POWER (minutes on Samsung), so a
    // scan started long before a disconnect window can miss
    // the short purpose=3 burst. Track scan age and restart
    // once on capture-window open when it is stale.
    @Volatile private var scanStartedAtMs: Long = 0L
    @Volatile private var lastScanRestartAtMs: Long = 0L

    fun watchObservationsSnapshot():
        List<GalaxyWatchEasySetup.Observation> =
        synchronized(watchObservations) {
            watchObservations.values.toList()
        }

    private fun observeWatchCode(
        address: String,
        advertisedName: String?,
        rssi: Int,
        samsung: ByteArray?
    ) {
        val nowMs = android.os.SystemClock.elapsedRealtime()
        val parsed = GalaxyWatchEasySetup.parse(samsung)
        if (parsed == null) {
            // Round 556 diagnostic: a Watch-named frame the
            // parser rejects (older Watch5 frame variant?)
            // must be visible in log, not silent blue.
            if (samsung != null && advertisedName
                    ?.contains("Watch", ignoreCase = true) == true
            ) {
                val signature = "unparsed:${samsung.toHex()}"
                if (lastLoggedByAddress[address] != signature) {
                    lastLoggedByAddress[address] = signature
                    Log.i(
                        TAG,
                        "Watch EasySetup unparsed " +
                            "${address.takeLast(5)} " +
                            "name=$advertisedName rssi=$rssi " +
                            "payload=${samsung.toHex()}"
                    )
                }
            }
            return
        }
        val observation = parsed.copy(
            address = address,
            advertisedName = advertisedName,
            rssi = rssi,
            atElapsedMs = nowMs,
            capturedInWindow = nowMs <= captureWindowUntilMs
        )
        val changed = synchronized(watchObservations) {
            val previous = watchObservations[address]
            watchObservations[address] = observation
            previous?.deviceCode != observation.deviceCode ||
                previous?.purpose != observation.purpose ||
                (observation.capturedInWindow &&
                    previous?.capturedInWindow != true)
        }
        if (changed) {
            // Round 552: persist immediately; the disconnect
            // window may be the only time this code is ever
            // advertised, and process death must not lose it.
            appContext?.let { ctx ->
                runCatching {
                    ConverterPrefs(ctx).setWatchDeviceCode(
                        address, observation.deviceCode
                    )
                }
            }
            val colour = GalaxyWatchTheme
                .deviceCodeColorArgb(observation.deviceCode)
            Log.i(
                TAG,
                "Watch EasySetup adv ${address.takeLast(5)} " +
                    "name=$advertisedName rssi=$rssi " +
                    "frame=${observation.frame} " +
                    "purpose=${observation.purpose} " +
                    "iconIndex=${observation.iconIndex} " +
                    "deviceCode=${observation.deviceCode} " +
                    "(0x${observation.deviceCode.toString(16)}) " +
                    "model=${observation.modelName} " +
                    "colour=${if (colour != null) "known" else "unknown"}"
            )
            onWatchCodeChanged?.invoke()
        }
    }

    /**
     * Round 552: ACL disconnect/reconnect is when a bonded
     * Watch emits the Easy Setup advertisement (Round 551
     * log: SDP cache/fetch carry no device-ID UUID, GATT
     * closes status 147, adv silent while connected). Make
     * sure the passive scan is live for that window; it is
     * already low-latency/all-matches, so no restart (a
     * restart could miss the first frame).
     */
    fun boostWatchCapture(context: Context, reason: String) {
        appContext = context.applicationContext
        captureWindowUntilMs =
            android.os.SystemClock.elapsedRealtime() + 120_000L
        val nowMs = android.os.SystemClock.elapsedRealtime()
        val scanAgeMs = if (scanning && scanStartedAtMs > 0L) {
            nowMs - scanStartedAtMs
        } else {
            -1L
        }
        Log.i(
            TAG,
            "Watch code probe capture window open " +
                "reason=$reason scanning=$scanning " +
                "scanAgeMs=$scanAgeMs"
        )
        // One restart only when stale, respecting the
        // platform 5-starts/30s scan throttle.
        if (scanning && scanAgeMs > 240_000L &&
            nowMs - lastScanRestartAtMs > 30_000L
        ) {
            lastScanRestartAtMs = nowMs
            stopScanOnly(context)
            Log.i(TAG, "Buds BLE scan restart: stale scan age")
        }
        ensureScanning(context)
    }

    private fun stopScanOnly(context: Context) {
        val cb = callback ?: run {
            scanning = false
            return
        }
        val adapter = (context.getSystemService(
            Context.BLUETOOTH_SERVICE
        ) as? BluetoothManager)?.adapter
        runCatching { adapter?.bluetoothLeScanner?.stopScan(cb) }
        callback = null
        scanning = false
        scanStartedAtMs = 0L
    }

    fun ensureScanning(context: Context) {
        appContext = context.applicationContext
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
        val scanner = adapter.bluetoothLeScanner ?: return
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val record = result.scanRecord ?: return
                val fastPair = record.getServiceData(FAST_PAIR_UUID)
                val samsung = record.getManufacturerSpecificData(0x0075)
                if (fastPair == null && samsung == null) return
                val address = result.device.address ?: return
                // Round 549: Watch deviceCode rides the same
                // advertisement stream; parse before the Buds
                // name gate so a nameless Watch frame counts.
                observeWatchCode(
                    address, record.deviceName, result.rssi, samsung
                )
                val advIdentity = observeBudsIdentity(
                    address, record.deviceName,
                    record.serviceUuids.orEmpty().map {
                        it.uuid.toString()
                    }
                )
                val budsAdvertisement =
                    record.deviceName?.contains(
                        "Buds", ignoreCase = true
                    ) == true || advIdentity != null
                val payload = "fp=${fastPair?.toHex()} samsung=${samsung?.toHex()}"
                if (samsung != null && budsAdvertisement &&
                    samsung.size >= 10
                ) {
                    val advNowMs =
                        android.os.SystemClock.elapsedRealtime()
                    val advGapMs = advNowMs - lastAdvAtElapsedMs
                    if (lastAdvAtElapsedMs != 0L && advGapMs > 1_000L) {
                        Log.i(
                            TAG,
                            "Buds BLE adv resumed gap=${advGapMs}ms"
                        )
                    }
                    lastAdvAtElapsedMs = advNowMs
                    synchronized(lastAdvAtByAddress) {
                        lastAdvAtByAddress[address] = advNowMs
                        // Bound the map: an address silent far
                        // past the hold window proves nothing.
                        lastAdvAtByAddress.entries.removeAll {
                            advNowMs - it.value > 180_000L
                        }
                    }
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
                    // Round 293: no inferred/sticky case charging;
                    // that produced false bolt at stale 85%.
                    val caseCharging =
                        (samsung[samsung.size - 6].toInt() and 0xFF) > 100
                    // Round 296: advertisements resuming after a
                    // gap (case reopened / pair reconnecting) must
                    // trigger a re-sync even when the levels are
                    // identical to the last ones seen; otherwise a
                    // hidden pill / dead session never wakes.
                    val resumedAfterGap =
                        android.os.SystemClock.elapsedRealtime() -
                            latestAtElapsedMs > 10_000L
                    if (case in 1..100 && left in 1..100 && right in 1..100 &&
                        (resumedAfterGap ||
                            case != latestCase || left != latestLeft ||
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
                        latestAtElapsedMs =
                            android.os.SystemClock.elapsedRealtime()
                        Log.i(
                            TAG,
                            "Buds event source=ble L=$left chg=$leftCharging " +
                                "R=$right chg=$rightCharging " +
                                "case=$case chg=$caseCharging"
                        )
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
                if (lastLoggedByAddress[address] == payload) return
                lastLoggedByAddress[address] = payload
                // Any Buds advertisement payload change (placement
                // bytes move before charging flag/level does when
                // an earbud drops into the open case) triggers an
                // urgent SPP status read, throttled to 300ms.
                if (samsung != null && budsAdvertisement) {
                    val nowMs =
                        android.os.SystemClock.elapsedRealtime()
                    if (nowMs - lastPayloadTriggerAtElapsedMs >= 300L) {
                        lastPayloadTriggerAtElapsedMs = nowMs
                        onLevelsChanged?.invoke()
                    }
                }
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
            scanStartedAtMs =
                android.os.SystemClock.elapsedRealtime()
            Log.i(TAG, "Buds BLE scan started")
        }.onFailure { Log.i(TAG, "Buds BLE scan start failed: ${it.message}") }
    }

    fun stop(context: Context) {
        // Round 296: forget the last advertisement time so the
        // first advertisement after a restart counts as a
        // resumption and triggers a sync.
        latestAtElapsedMs = 0L
        lastAdvAtElapsedMs = 0L
        synchronized(lastAdvAtByAddress) {
            lastAdvAtByAddress.clear()
        }
        stopScanOnly(context)
    }

    private fun ByteArray.toHex(): String =
        joinToString("") { "%02x".format(it.toInt() and 0xFF) }
}
