package com.kakao.taxi.liveupdate

import android.Manifest
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import java.util.Locale

/** Kinds the connected-devices capsule can tell apart (tier 1). */
internal enum class ConnectedDeviceKind {
    WATCH,
    BUDS,
    BAND,
    RING,
    GLASSES,
    HEADPHONES,
    SPEAKER,
    PHONE,
    GENERIC
}

internal data class ConnectedDeviceInfo(
    val address: String,
    val name: String?,
    val kind: ConnectedDeviceKind,
    // Tier 2 (round 85): the Bluetooth stack's own battery value
    // for this device when it has one (0..100); null when the
    // stack reports nothing (e.g. the owner's BR/EDR Watch FE).
    // Part of the data class on purpose: the listener re-pushes
    // the capsule when the scanned list changes, so a battery
    // change alone refreshes the capsule.
    val batteryLevel: Int? = null,
    // Round 152: which Galaxy Buds model this is, read from the
    // raw Bluetooth name / advertised service UUIDs at scan time.
    // Null for non-Buds devices; UNKNOWN for a buds-shaped device
    // whose exact model could not be read.
    val budsModel: GalaxyBudsModel? = null,
    // Round 300: proven colour from device-ID UUID, else null.
    val budsColorName: String? = null,
    // Round 596/597: exact SPP channel evidence from SDP.
    // An UNKNOWN pair may be read (battery only) on explicit
    // manager open over that channel; a name-only UNKNOWN
    // never gets a guessed channel.
    val budsUnknownProbeChannel:
        GalaxyBudsUnknownProbeChannel? = null,
    // Round 151: Galaxy Buds detail from the SPP snapshot
    // (per-earbud + case battery, noise-control mode). Null when
    // no snapshot has been read yet or the value is unknown.
    val budsBatteryLeft: Int? = null,
    val budsBatteryRight: Int? = null,
    val budsBatteryCase: Int? = null,
    val budsNoiseMode: GalaxyBudsNoiseMode? = null,
    val budsChargingLeft: Boolean = false,
    val budsChargingRight: Boolean = false,
    val budsChargingCase: Boolean = false,
    // Round 342: estimated battery minutes per part (time
    // left discharging, time to full charging; case not
    // charging = extra listening time in the case). Null
    // when no honest estimate exists. Computed once in
    // GalaxyBudsSppClient.mergeInto so Now Bar and Galaxy
    // Buds home always show the same number.
    val budsEtaLeftMinutes: Int? = null,
    val budsEtaRightMinutes: Int? = null,
    val budsEtaCaseMinutes: Int? = null,
    // Round 350/352: 7-day ETA learning window. Non-null
    // day (0..7) means this part's bucket is still learning
    // and the surfaces show "học N/7" instead of a numeric
    // ETA; N is the pair's common displayed day, identical
    // for left/right/case and never dropping on a state
    // switch. Null means ready (numeric ETA above) or no
    // ETA slot.
    val budsEtaLearningLeftDay: Int? = null,
    val budsEtaLearningRightDay: Int? = null,
    val budsEtaLearningCaseDay: Int? = null,
    // Round 288: continuous per-component event state for Now Bar.
    val budsConnectedLeft: Boolean = false,
    val budsConnectedRight: Boolean = false,
    val budsConnectedCase: Boolean = false,
    val budsWearingLeft: Boolean = false,
    val budsWearingRight: Boolean = false,
    val budsInCaseLeft: Boolean = false,
    val budsInCaseRight: Boolean = false,
    val budsSessionConnected: Boolean = false,
    // Round 305/599: SPP session flapped/restarting but the
    // last known detail is still held (15s grace, grace
    // token, or fresh own-pair BLE proving an open case
    // with no total cap); the pill stays up instead of
    // hide/show cycling at Connected.
    val budsSessionGrace: Boolean = false,
    val budsDetailKnown: Boolean = false,
    // Round 296: explicit ACL/SPP disconnect hides the pill at
    // once, even while the scan still lists the pair (proxy lag)
    // and stale L/R levels are still cached.
    val budsExplicitDisconnect: Boolean = false,
    // Round 304: lid closed over an in-case earbud; case %
    // hides at once, pill hides when both earbuds are inside.
    val budsLidClosed: Boolean = false,
    // Round 296 REA fit/find state, folded from the SPP snapshot
    // so Buds home (MainActivity map) can expose it to Dart.
    // Fit values are raw: 1 = good, 2 = too noisy, other = poor;
    // -1 = no result yet.
    val budsFitResultLeft: Int = -1,
    val budsBladeLightsOn: Boolean? = null,
    val budsGyroBiasPresent: Boolean? = null,
    val budsFitResultRight: Int = -1,
    val budsFitResultAtMs: Long = 0L,
    val budsFindRinging: Boolean = false,
    val budsFindMuteLeft: Boolean = false,
    val budsFindMuteRight: Boolean = false,
    val budsEventAtElapsedMs: Long = 0L,
    // Round 510: Watch remaining-time estimate learned from
    // Samsung Battery widget percent drain; null until learned.
    val watchEtaMinutes: Int? = null,
    // Round 518: Watch charging observed from the Samsung
    // Battery widget (keyword or rising level).
    val watchCharging: Boolean = false,
    // Round 548: automatic Watch theme colour, proven data
    // only (full SKU in name/alias, else explicit colour
    // word; no model guessing). Null keeps the neutral
    // capsule blue. User choice overrides in the notifier.
    val watchThemeColorArgb: Int? = null,
    // Round 639: owner-chosen custom Now Bar colour,
    // Galaxy Buds line only. Tai nghe khác always keeps
    // the default blue and has no custom colour. Null
    // keeps the Buds default blue.
    val budsThemeColorArgb: Int? = null,
    // Round 639: Headset/A2DP profile is connected now.
    // A previously paired Galaxy Buds can remain visible
    // through GATT/SPP while another headphone owns the
    // audio profiles; classification of the *current*
    // headphones must follow this signal, not pair history.
    val audioProfileConnected: Boolean = false,
    // Round 635: exact Galaxy Fit/Gear Fit line when the
    // Bluetooth name, proven Fit3 SKU or Easy Setup
    // deviceCode identifies it. Null for a generic band:
    // no Fit island, widget percent or colour is guessed.
    val fitModel: GalaxyFitModel? = null,
    // Round 645: Tai nghe khác charging bolt, only on
    // real evidence (Samsung Battery widget bolt entry
    // or a stack percent rise while continuously
    // connected; see OtherHeadphonesCharging). The stack
    // itself reports no charging flag for other brands.
    val headphonesCharging: Boolean = false
) {
    val hasBudsDetail: Boolean
        get() = budsBatteryLeft != null || budsBatteryRight != null ||
            (budsBatteryCase != null &&
                budsModel?.reportsCaseBattery != false) ||
            budsNoiseMode != null

    private val normalizedName: String?
        get() = name?.trim()?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotEmpty() }

    /**
     * Stable identity for the per-device Now Bar toggle.
     * Round 402: one physical Buds pair appears twice in the
     * scan (LE + classic twins, different addresses, and the
     * twins can disagree on model UNKNOWN vs BUDS3 and on
     * alias vs raw name). The old name+model key therefore
     * produced two different keys for one pair: the owner
     * enabled the Buds3 item in the list, but the capsule
     * filter saw the twin entry's key, filtered the pair out
     * and no pill ever posted (device log 2026-12-22, SPP
     * live L99/R100, scan listing Buds3 twice). A known model
     * now keys by the SPP-resolved address + model, so both
     * twins and the live session share one key; an UNKNOWN
     * twin keys by name and still matches through
     * [capsuleKeyVariants]. Other devices key by address.
     */
    val capsuleKey: String
        get() {
            val model = budsModel
            return when {
                model != null &&
                    model != GalaxyBudsModel.UNKNOWN ->
                    "buds:" +
                        GalaxyBudsSppClient
                            .resolvedAddress(address, model) +
                        ":${model.name}"
                model != null ->
                    "buds:unknown:${normalizedName ?: address}"
                // Round 636: one non-Galaxy pair can scan as
                // LE + classic twins. Key its display-only
                // toggle by name so enabling either twin keeps
                // the one pill; address stays a legacy variant.
                kind == ConnectedDeviceKind.HEADPHONES ->
                    "headphones:${normalizedName ?: address}"
                else -> "addr:$address"
            }
        }

    /**
     * Every key this pair may already be stored under: the
     * canonical key, the pre-402 name+model key, its UNKNOWN
     * twin form, a model-only form and the raw address. The
     * enabled check accepts any of them, so a toggle the
     * owner already switched on keeps working whichever twin
     * entry the scan surfaces next.
     */
    val capsuleKeyVariants: Set<String>
        get() {
            val variants = mutableSetOf(capsuleKey, "addr:$address")
            // Round 637: a non-Galaxy pair that Round 636
            // misread as Galaxy Buds UNKNOWN may already be
            // enabled under the old UNKNOWN key. Carry that
            // choice into Tai nghe khác instead of making
            // the pill vanish on upgrade.
            if (kind == ConnectedDeviceKind.HEADPHONES) {
                normalizedName?.let { name ->
                    variants += "buds:unknown:$name"
                    variants += "buds:$name:UNKNOWN"
                }
            }
            val model = budsModel ?: return variants
            normalizedName?.let { name ->
                variants += "buds:$name:${model.name}"
                variants += "buds:$name:UNKNOWN"
                variants += "buds:unknown:$name"
            }
            if (model != GalaxyBudsModel.UNKNOWN) {
                variants += "buds:model:${model.name}"
            }
            return variants
        }
}

/**
 * Round 639: Buds vs Tai nghe khác follows the headphones
 * connected on an audio profile now. Pairing history, a
 * GATT-only Galaxy Buds entry, an SPP snapshot or a held
 * open-case entry must not outrank a non-Buds pair that
 * currently owns Headset/A2DP (and vice versa). When both
 * own an audio profile, or neither signal is known yet,
 * both stay: multipoint/proxy lag is not proof either way.
 */
internal object CurrentHeadphonesPolicy {
    fun filter(
        devices: List<ConnectedDeviceInfo>
    ): List<ConnectedDeviceInfo> {
        val budsAudio = devices.any {
            it.budsModel != null && it.audioProfileConnected
        }
        val otherAudio = devices.any {
            it.kind == ConnectedDeviceKind.HEADPHONES &&
                it.budsModel == null &&
                it.audioProfileConnected
        }
        return when {
            otherAudio && !budsAudio -> devices.filter {
                it.budsModel == null
            }
            budsAudio && !otherAudio -> devices.filter {
                it.kind != ConnectedDeviceKind.HEADPHONES
            }
            else -> devices
        }
    }
}

/**
 * Tier 1 of the connected-devices capsule: the connection state
 * comes from the Bluetooth stack itself, not from notifications —
 * several Galaxy accessories (the owner's Watch on One UI 9 among
 * them) never post a notification at all, so the upstream
 * notification-text rule can never see them. Only devices the
 * Bluetooth stack reports as connected are considered, so
 * transient BLE encounters nearby cannot
 * flicker the capsule. Name/class reads need BLUETOOTH_CONNECT on
 * Android 12+; without it the scan degrades to an empty list
 * instead of throwing.
 */
internal object ConnectedDeviceScanner {

    // Same tag as the listener so one logcat filter catches both.
    private const val TAG = "LiveUpdateListener"

    // Classic-profile proxies (round 73). BluetoothManager's
    // getConnectedDevices/getConnectionState only support GATT;
    // HEADSET and A2DP — the profiles a Galaxy Watch (Handsfree)
    // and earbuds actually connect on — are readable only through
    // these asynchronously bound proxies.
    @Volatile
    private var headsetProxy: BluetoothHeadset? = null

    @Volatile
    private var a2dpProxy: BluetoothA2dp? = null

    @Volatile
    private var profileProxiesRequested = false

    // Round 296: the profile proxies bind asynchronously and lag
    // the ACL broadcast; the listener re-syncs the moment a proxy
    // lands (or drops) instead of waiting for the next poll, so
    // the provisional pill appears as early as the stack allows.
    @Volatile
    var onProfileProxyChanged: (() -> Unit)? = null

    private var lastScanLogSignature: String? = null
    @Volatile private var lastProbeSkipLogMs = 0L
    private val lastBudsSdpFetchAtMs = mutableMapOf<String, Long>()
    @Volatile private var budsUuidReceiverRegistered = false
    @Volatile var onBudsIdentityChanged: (() -> Unit)? = null

    private fun ensureBudsSdpFetch(
        context: Context,
        device: BluetoothDevice,
        minIntervalMs: Long = 30_000L
    ) {
        val nowMs = android.os.SystemClock.elapsedRealtime()
        val due = synchronized(lastBudsSdpFetchAtMs) {
            val last = lastBudsSdpFetchAtMs[device.address] ?: 0L
            if (nowMs - last >= minIntervalMs) {
                lastBudsSdpFetchAtMs[device.address] = nowMs
                true
            } else {
                false
            }
        }
        if (!due) return
        synchronized(this) {
            if (!budsUuidReceiverRegistered) {
                budsUuidReceiverRegistered = true
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(
                        receiverContext: Context,
                        intent: Intent
                    ) {
                        if (intent.action !=
                            BluetoothDevice.ACTION_UUID
                        ) {
                            return
                        }
                        val found = runCatching {
                            @Suppress("DEPRECATION")
                            intent.getParcelableExtra<BluetoothDevice>(
                                BluetoothDevice.EXTRA_DEVICE
                            )
                        }.getOrNull()
                        val uuids = runCatching {
                            found?.uuids?.map {
                                it.uuid.toString()
                            }
                        }.getOrNull().orEmpty()
                        val identity = GalaxyBudsModel
                            .identityFromServiceUuids(uuids)
                        Log.i(
                            TAG,
                            "Buds SDP uuids " +
                                "${found?.address?.takeLast(5)} " +
                                "model=${identity?.model} " +
                                "count=${uuids.size}"
                        )
                        // Round 597: SDP may prove only the
                        // probe channel (no device-ID UUID);
                        // that still changes the scan entry,
                        // so resync either way.
                        if (identity != null ||
                            GalaxyBudsUnknownProbePolicy
                                .channelFor(uuids) != null
                        ) {
                            onBudsIdentityChanged?.invoke()
                        }
                    }
                }
                runCatching {
                    context.applicationContext.registerReceiver(
                        receiver,
                        IntentFilter(BluetoothDevice.ACTION_UUID)
                    )
                }
            }
        }
        val started = runCatching {
            device.fetchUuidsWithSdp()
        }.getOrDefault(false)
        Log.i(
            TAG,
            "Buds SDP fetch ${device.address.takeLast(5)} " +
                "started=$started"
        )
    }

    private val profileServiceListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            when (profile) {
                BluetoothProfile.HEADSET -> headsetProxy = proxy as? BluetoothHeadset
                BluetoothProfile.A2DP -> a2dpProxy = proxy as? BluetoothA2dp
            }
            Log.i(TAG, "Device profile proxy connected: $profile")
            onProfileProxyChanged?.invoke()
        }

        override fun onServiceDisconnected(profile: Int) {
            when (profile) {
                BluetoothProfile.HEADSET -> headsetProxy = null
                BluetoothProfile.A2DP -> a2dpProxy = null
            }
            profileProxiesRequested = false
            onProfileProxyChanged?.invoke()
        }
    }

    /**
     * Round 296: build the scan entry for one device straight
     * from a broadcast payload, so an ACL-connected pair can show
     * its provisional pill (name + stack battery, no invented
     * L/R) before the profile proxies settle. Same construction
     * the scan uses, so both paths agree.
     */
    fun infoFor(
        device: BluetoothDevice,
        audioProfileConnected: Boolean? = null
    ): ConnectedDeviceInfo {
        val rawName = runCatching { device.name }
            .getOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        // Display prefers the user-set alias ("Watch FE
        // của Chí Cường") over the raw Bluetooth name
        // ("Galaxy Watch FE (G0RV)"); classification keeps
        // using the raw name, whose keywords are the
        // reliable signal (round 74).
        val alias = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { device.alias }
                .getOrNull()
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        } else {
            null
        }
        // Round 354: "buds" in a name is not Samsung
        // identity. Only a known Galaxy Buds model, a
        // Galaxy Buds name (future model = UNKNOWN), a
        // Samsung device-ID UUID or a Samsung SPP UUID
        // makes this a Buds entry; Pixel/Redmi Buds stay
        // generic headphones and get no Samsung session.
        // Round 637: the standard Serial Port UUID
        // (0x1101) is NOT Samsung proof — soundcore and
        // most other brands expose it for their own app,
        // and Round 636 therefore misread a soundcore
        // R50i as Galaxy Buds UNKNOWN (L/R/case --, setup
        // pill). Explicit other-brand/product evidence
        // wins over that weak generic-SPP UNKNOWN and
        // over a name-only model token ("Xiaomi Buds3"),
        // while a proven Samsung device-ID / proprietary
        // SPP channel and a Galaxy Buds name still win.
        // A fully renamed Galaxy pair with no other-brand
        // evidence keeps the UNKNOWN probe path.
        val serviceUuids = runCatching {
            device.uuids?.map { it.uuid.toString() }
        }.getOrNull().orEmpty()
        val bluetoothClass = runCatching {
            device.bluetoothClass
        }.getOrNull()
        val acceptedDetected = acceptedBudsIdentity(
            rawName = rawName,
            alias = alias,
            serviceUuids = serviceUuids,
            deviceClass = bluetoothClass?.deviceClass,
            majorDeviceClass = bluetoothClass?.majorDeviceClass
        )
        // Round 595: renamed pair, cached SDP lacks device-ID
        // UUID -> UNKNOWN/no SPP. BLE advertisement identity
        // upgrades it; SDP fetch below refreshes the cache.
        // That BLE identity is device-ID proven, so it is
        // never suppressed by an other-brand alias.
        val identity = if (
            acceptedDetected == null ||
            acceptedDetected.model == GalaxyBudsModel.UNKNOWN
        ) {
            GalaxyBudsBleScanner.budsIdentityFor(
                device.address, alias ?: rawName,
                addressOnly = isExplicitOtherHeadphones(
                    rawName = rawName,
                    alias = alias,
                    deviceClass = bluetoothClass?.deviceClass,
                    majorDeviceClass =
                        bluetoothClass?.majorDeviceClass
                )
            ) ?: acceptedDetected
        } else {
            acceptedDetected
        }
        val fitModel = GalaxyFitCatalog.detect(alias, rawName)
            ?: GalaxyWatchEasySetup
                .deviceCodeFromServiceUuids(serviceUuids)
                ?.let { GalaxyFitCatalog.fromDeviceCode(it) }
        val audioConnected = audioProfileConnected
            ?: runCatching {
                headsetProxy?.connectedDevices
                    ?.any { it.address == device.address } == true ||
                    a2dpProxy?.connectedDevices
                        ?.any { it.address == device.address } == true
            }.getOrDefault(false)
        val kind = if (identity != null) {
            ConnectedDeviceKind.BUDS
        } else if (fitModel != null) {
            ConnectedDeviceKind.BAND
        } else {
            classify(
                name = rawName,
                bluetoothClass = bluetoothClass,
                alias = alias,
                audioProfileConnected = audioConnected
            )
        }
        return ConnectedDeviceInfo(
            address = device.address,
            name = alias ?: rawName,
            kind = kind,
            batteryLevel = DeviceBatteryReader.read(device),
            budsModel = identity?.model,
            budsColorName = identity?.colorName,
            // Display-only headphones never carry a Buds
            // probe channel, even when their SDP lists the
            // generic Serial Port UUID.
            budsUnknownProbeChannel = if (
                kind == ConnectedDeviceKind.BUDS
            ) {
                GalaxyBudsUnknownProbePolicy
                    .channelFor(serviceUuids)
            } else {
                null
            },
            watchThemeColorArgb =
                if (kind == ConnectedDeviceKind.WATCH ||
                    fitModel != null
                ) {
                    GalaxyWatchTheme.automaticColorArgb(
                        alias, rawName
                    )
                } else {
                    null
                },
            fitModel = fitModel,
            audioProfileConnected = audioConnected
        )
    }

    private fun ensureProfileProxies(context: Context, adapter: BluetoothAdapter) {
        if (profileProxiesRequested) {
            return
        }
        val appContext = context.applicationContext
        val headsetOk = runCatching {
            adapter.getProfileProxy(appContext, profileServiceListener, BluetoothProfile.HEADSET)
        }.getOrDefault(false)
        val a2dpOk = runCatching {
            adapter.getProfileProxy(appContext, profileServiceListener, BluetoothProfile.A2DP)
        }.getOrDefault(false)
        profileProxiesRequested = headsetOk || a2dpOk
    }

    fun releaseProfileProxies(context: Context) {
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)
            ?.adapter
            ?: return
        headsetProxy?.let { proxy ->
            runCatching { adapter.closeProfileProxy(BluetoothProfile.HEADSET, proxy) }
        }
        a2dpProxy?.let { proxy ->
            runCatching { adapter.closeProfileProxy(BluetoothProfile.A2DP, proxy) }
        }
        headsetProxy = null
        a2dpProxy = null
        profileProxiesRequested = false
    }

    fun hasBluetoothConnectPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return true
        }
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.BLUETOOTH_CONNECT
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun scan(context: Context): List<ConnectedDeviceInfo> {
        val manager =
            context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                ?: return GalaxyBudsSimulator.inject(context, emptyList())
        val adapter = manager.adapter
            ?: return GalaxyBudsSimulator.inject(context, emptyList())
        val bluetoothOn = runCatching { adapter.isEnabled }.getOrDefault(false)
        val permission = hasBluetoothConnectPermission(context)
        if (!bluetoothOn || !permission) {
            Log.i(
                TAG,
                "Device scan unavailable: btOn=$bluetoothOn bluetoothConnectPermission=$permission"
            )
            return GalaxyBudsSimulator.inject(context, emptyList())
        }
        ensureProfileProxies(context, adapter)
        val gattDevices = runCatching {
            manager.getConnectedDevices(BluetoothProfile.GATT)
        }.getOrDefault(emptyList())
        val headsetDevices = headsetProxy?.let { proxy ->
            runCatching { proxy.connectedDevices }.getOrDefault(emptyList())
        }.orEmpty()
        val a2dpDevices = a2dpProxy?.let { proxy ->
            runCatching { proxy.connectedDevices }.getOrDefault(emptyList())
        }.orEmpty()
        val byAddress = linkedMapOf<String, BluetoothDevice>()
        for (device in gattDevices + headsetDevices + a2dpDevices) {
            byAddress[device.address] = device
        }
        // Round 637: a live Headset/A2DP profile is the
        // brand-independent signal for every other
        // headphone line, including models whose name and
        // Bluetooth class are both generic. Watch/Fit,
        // speaker, car, video and peripheral classes are
        // still excluded in classify().
        val audioProfileAddresses =
            (headsetDevices + a2dpDevices)
                .mapTo(mutableSetOf()) { it.address }
        fun scannedInfo(device: BluetoothDevice) = infoFor(
            device,
            audioProfileConnected =
                device.address in audioProfileAddresses
        )
        // Round 550: a bonded watch may never emit the BLE
        // Easy Setup advertisement while connected, so read
        // its deviceCode off the SDP/GATT routes instead.
        // Probe is throttled and log-only until a proven
        // colour exists; it never touches the scan result.
        // Round 551: probe must not depend on the classic
        // profile proxies having bound. A bonded Watch that
        // the connected sources miss still gets the cached
        // SDP route (getUuids works while bonded), and every
        // skip is logged with its reason at most once a
        // minute instead of silence.
        val externalEnabled = runCatching {
            ConverterPrefs(context)
                .getSmartExternalDevicesEnabled()
        }.getOrDefault(false)
        if (!externalEnabled) {
            val nowMs = android.os.SystemClock.elapsedRealtime()
            if (nowMs - lastProbeSkipLogMs >= 60_000L) {
                lastProbeSkipLogMs = nowMs
                Log.i(
                    TAG,
                    "Watch code probe skip: " +
                        "external devices toggle off"
                )
            }
        } else {
            for (device in byAddress.values) {
                val info = scannedInfo(device)
                if (info.kind == ConnectedDeviceKind.WATCH ||
                    info.fitModel?.hasEasySetupDeviceCode == true
                ) {
                    GalaxyWatchCodeProbe.ensureProbe(
                        context, device, connected = true
                    )
                }
            }
            val bonded = runCatching {
                adapter.bondedDevices
            }.getOrNull().orEmpty()
            for (device in bonded) {
                if (device.address in byAddress) continue
                val info = runCatching {
                    infoFor(
                        device,
                        audioProfileConnected = false
                    )
                }.getOrNull() ?: continue
                if (info.kind == ConnectedDeviceKind.WATCH ||
                    info.fitModel?.hasEasySetupDeviceCode == true
                ) {
                    GalaxyWatchCodeProbe.ensureProbe(
                        context, device, connected = false
                    )
                }
            }
        }
        for (device in byAddress.values) {
            val info = scannedInfo(device)
            when {
                info.budsModel == GalaxyBudsModel.UNKNOWN ->
                    ensureBudsSdpFetch(context, device)
                // Round 597: fully renamed pair + empty SDP
                // cache scans as plain headphones, so it
                // never reached the UNKNOWN fetch above and
                // could never identify. Fetch (slowly) while
                // the cache is empty; once UUIDs land this
                // stops, and generic headphones with a
                // populated cache are never fetched.
                info.kind == ConnectedDeviceKind.HEADPHONES &&
                    info.budsModel == null &&
                    !isExplicitOtherHeadphones(
                        rawName = runCatching { device.name }
                            .getOrNull(),
                        alias = if (
                            Build.VERSION.SDK_INT >=
                            Build.VERSION_CODES.R
                        ) {
                            runCatching { device.alias }
                                .getOrNull()
                        } else {
                            null
                        },
                        deviceClass = runCatching {
                            device.bluetoothClass?.deviceClass
                        }.getOrNull(),
                        majorDeviceClass = runCatching {
                            device.bluetoothClass
                                ?.majorDeviceClass
                        }.getOrNull()
                    ) &&
                    runCatching { device.uuids }
                        .getOrNull().isNullOrEmpty() ->
                    ensureBudsSdpFetch(
                        context, device,
                        minIntervalMs = 300_000L
                    )
            }
        }
        val result = byAddress.values
            .map { device -> scannedInfo(device) }
            .map { info ->
                // Round 645: fold the Tai nghe khác
                // charging evidence in at scan time so
                // Now Bar, island and recovery all read
                // the same bolt state.
                if (info.kind ==
                    ConnectedDeviceKind.HEADPHONES &&
                    info.budsModel == null
                ) {
                    info.copy(
                        headphonesCharging =
                            OtherHeadphonesCharging.observe(
                                key = OtherHeadphonesCharging
                                    .keyFor(
                                        info.name,
                                        info.address
                                    ),
                                level = info.batteryLevel,
                                nowMs = android.os
                                    .SystemClock
                                    .elapsedRealtime(),
                                widgetCharging =
                                    SamsungBatteryWidgetHost
                                        .headphonesCharging(
                                            context,
                                            info.name,
                                            info.batteryLevel
                                        )
                            )
                    )
                } else {
                    info
                }
            }
            .sortedWith(
                compareBy<ConnectedDeviceInfo> { it.kind.ordinal }
                    .thenBy { it.name.orEmpty() }
            )
        // Diagnostics: a found set on change; when empty, the
        // per-source counts and proxy binding state, so a blind
        // source is visible at a glance.
        val scanLogSignature = result.joinToString {
            "${it.address}|${it.name}|${it.kind}|${it.batteryLevel}"
        }
        if (result.isNotEmpty()) {
            // Round 385: sync can run every second/BLE
            // trigger; identical scan logs are pure I/O.
            if (scanLogSignature != lastScanLogSignature) {
                lastScanLogSignature = scanLogSignature
                Log.i(
                    TAG,
                    "Device scan found: " + result.joinToString { info ->
                        "${info.name ?: "?"}(${info.kind}" +
                            (info.batteryLevel?.let { ", $it%" } ?: "") + ")"
                    }
                )
            }
        } else {
            Log.i(
                TAG,
                "Device scan empty; sources: gatt=${gattDevices.size} " +
                    "headset=${headsetDevices.size} " +
                    "(proxy ${if (headsetProxy != null) "bound" else "pending"}) " +
                    "a2dp=${a2dpDevices.size} " +
                    "(proxy ${if (a2dpProxy != null) "bound" else "pending"})"
            )
        }
        return GalaxyBudsSimulator.inject(context, result)
    }

    /**
     * Round 636/637: non-Galaxy headphones/earbuds are
     * display-only Now Bar devices, across every brand and
     * form factor. No single signal covers all lines:
     * factory names carry brand/product words, the
     * Bluetooth class carries headphones/headset, and a
     * live Headset/A2DP profile covers generic-name /
     * generic-class models. Galaxy Buds identity is
     * resolved in infoFor() first; explicit other-brand
     * evidence there also defeats the weak generic-SPP
     * UNKNOWN (see infoFor), so another brand must never
     * enter the Samsung SPP / Tùy chỉnh Galaxy Buds path.
     */
    private fun normalizedDeviceName(name: String?): String =
        name?.lowercase(Locale.ROOT)?.trim().orEmpty()

    private fun isSpeakerName(name: String?): Boolean {
        val normalized = normalizedDeviceName(name)
        if (normalized.isBlank()) return false
        // Echo Buds are earbuds; Echo Dot/Show/Studio are
        // speakers. The generic speaker words win first.
        if (listOf(
                "speaker", "soundbar", "boombox", "homepod",
                "nest audio", "nest mini", "echo dot",
                "echo show", "echo studio", "soundlink",
                "partybox", "emberton", "stanmore",
                "acton", "woburn", "motion+", "motion boom",
                "srs-", "loa "
            ).any { normalized.contains(it) } ||
            normalized.startsWith("loa")
        ) {
            return true
        }
        // Well-known portable-speaker lines whose factory
        // name carries no "speaker" word. A speaker
        // Bluetooth class also excludes these in classify.
        return Regex(
            """\b(jbl\s+(flip|charge|pulse|xtreme|go|clip)|""" +
                """ue\s+(boom|megaboom|wonderboom)|""" +
                """soundcore\s+(motion|boom|flare|select))\b"""
        ).containsMatchIn(normalized)
    }

    private fun hasHeadphonesProductWord(
        name: String?,
        genericWords: Boolean
    ): Boolean {
        val normalized = normalizedDeviceName(name)
        if (normalized.isBlank() || isSpeakerName(name)) {
            return false
        }
        val specific = listOf(
            "airpods", "freebuds", "freeclip", "enco",
            "pixel buds", "redmi buds", "echo buds",
            "nothing ear", "powerbeats", "quietcomfort",
            "level u", "tone free", "vervebuds"
        ).any { normalized.contains(it) } ||
            Regex(
                """\b(wh|wf|mdr|qc|jbl\s+(tune|live|wave|quantum)|""" +
                    """beats\s+(solo|studio|fit\s+pro))\b"""
            ).containsMatchIn(normalized) ||
            Regex("""\b(wh|wf|mdr)-[a-z0-9]""")
                .containsMatchIn(normalized)
        if (specific) return true
        if (!genericWords) return false
        return listOf(
            "earbuds", "earbud", "headphones", "headphone",
            "headset", "earphones", "earphone", "tai nghe",
            "true wireless", "in-ear", "on-ear", "over-ear",
            "buds"
        ).any { normalized.contains(it) } ||
            Regex("""\btws\b""").containsMatchIn(normalized)
    }

    private fun hasOtherHeadphonesBrand(name: String?): Boolean {
        val normalized = normalizedDeviceName(name)
        if (normalized.isBlank() || isSpeakerName(name)) {
            return false
        }
        if (listOf(
                "bang & olufsen", "bowers & wilkins",
                "audio-technica", "house of marley",
                "ultimate ears", "google pixel", "echo buds",
                "nothing ear", "tin hifi", "campfire audio"
            ).any { normalized.contains(it) }
        ) {
            return true
        }
        return Regex(
            """\b(soundcore|soundpeats|anker|apple|sony|bose|beats|""" +
                """sennheiser|jabra|jbl|akg|marshall|beoplay|""" +
                """technics|panasonic|philips|xiaomi|redmi|""" +
                """huawei|honor|oppo|oneplus|realme|vivo|iqoo|""" +
                """nothing|skullcandy|jaybird|poly|plantronics|""" +
                """logitech|razer|steelseries|hyperx|corsair|""" +
                """lenovo|baseus|edifier|earfun|tozo|qcy|haylou|""" +
                """creative|beyerdynamic|focal|denon|grado|koss|""" +
                """shure|westone|fiio|moondrop|truthear|1more|""" +
                """blon|jlab|mpow|avantree|taotronics|tranya|""" +
                """aukey|ugreen|remax|hoco|borofone|joyroom|havit|""" +
                """rapoo|monster|urbanears|adidas|motorola|nokia|""" +
                """lg|asus|rog|kz|harman|tribit|awei|tcl|sharp|""" +
                """hisense|blaupunkt|samsung\s+level)\b"""
        ).containsMatchIn(normalized)
    }

    /**
     * Round 641: brand lists can never cover every other
     * headphone line. SOUNDPEATS Air3 Deluxe HS proved the
     * gap: its generic Serial Port UUID created Galaxy
     * Buds UNKNOWN, so the island kept Màu/Tùy chỉnh
     * Galaxy Buds and the pill stayed on Đang thiết lập
     * Now Bar instead of showing the 70% stack battery.
     * A factory product name is itself other-brand
     * evidence: a model code (Air3/R50i/X9), a product
     * word plus a model number (Elite 10), an all-caps
     * brand plus a model suffix, or a wireless/ANC/TWS
     * product phrase. A human rename ("văn thái", "Tai
     * nghe của tôi") has none of that structure and keeps
     * the renamed-Galaxy UNKNOWN probe path. Proven
     * Samsung UUIDs and a Galaxy Buds name still win in
     * acceptedBudsIdentity(), before this is consulted.
     */
    private fun hasFactoryHeadphonesName(name: String?): Boolean {
        val original = name?.trim().orEmpty()
        if (original.isBlank() || isSpeakerName(original)) {
            return false
        }
        // Judge the factory part before a Vietnamese
        // possessive suffix ("Acme Air3 của tôi"); the
        // suffix alone is a human rename, not a product.
        val factoryPart = original
            .substringBefore(" của ", original)
            .substringBefore(" Của ", original)
            .trim()
        val normalized = normalizedDeviceName(factoryPart)
        if (normalized.contains("galaxy buds")) return false
        val tokens = factoryPart
            .split(Regex("""[^A-Za-z0-9+]+"""))
            .filter { it.isNotBlank() }
        if (tokens.isEmpty()) return false
        val lowerTokens = tokens.map {
            it.lowercase(Locale.ROOT)
        }
        // Model code carrying both letters and digits:
        // Air3, R50i, X9, T13, WH1000, M50xBT2.
        if (tokens.any { token ->
                token.any { it.isLetter() } &&
                    token.any { it.isDigit() }
            }
        ) {
            return true
        }
        // Product word plus a separate model number:
        // Elite 10, Momentum 4, Tune 770 (770NC above).
        if (tokens.size >= 2 &&
            lowerTokens.zipWithNext().any { (word, number) ->
                word.length >= 3 &&
                    word.all { it.isLetter() } &&
                    number.all { it.isDigit() }
            }
        ) {
            return true
        }
        val productWords = setOf(
            "air", "pro", "max", "ultra", "plus", "lite",
            "mini", "neo", "prime", "elite", "studio",
            "sport", "anc", "enc", "hs", "nc", "se", "fe",
            "wireless", "bluetooth", "stereo", "tws",
            "openfit", "clip", "deluxe"
        )
        val hasProductWord = lowerTokens.any {
            it in productWords
        }
        // All-caps brand plus a model suffix:
        // SOUNDPEATS Air3 Deluxe HS, NOVA X9 Pro.
        val hasAllCapsBrand = tokens.first().length >= 3 &&
            tokens.first().any { it.isLetter() } &&
            tokens.first() == tokens.first()
                .uppercase(Locale.ROOT)
        if (tokens.size >= 2 && hasAllCapsBrand &&
            hasProductWord
        ) {
            return true
        }
        // Title-case factory phrase ending in a product
        // suffix, or carrying a wireless/ANC product word:
        // Acme Air Deluxe, Zeta Wireless, Foobar ANC.
        val titleCaseBrand = tokens.first().firstOrNull()
            ?.isUpperCase() == true &&
            tokens.first().drop(1).any { it.isLowerCase() }
        return tokens.size >= 2 && titleCaseBrand &&
            hasProductWord
    }

    internal fun isHeadphonesName(name: String?): Boolean =
        hasHeadphonesProductWord(name, genericWords = true) ||
            hasOtherHeadphonesBrand(name)

    private fun isSpeakerClass(deviceClass: Int?): Boolean =
        deviceClass in setOf(
            BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER,
            BluetoothClass.Device.AUDIO_VIDEO_HIFI_AUDIO,
            BluetoothClass.Device.AUDIO_VIDEO_SET_TOP_BOX,
            BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO,
            BluetoothClass.Device.AUDIO_VIDEO_VIDEO_DISPLAY_AND_LOUDSPEAKER
        )

    private fun isNonAudioClass(
        deviceClass: Int?,
        majorDeviceClass: Int?
    ): Boolean {
        if (isSpeakerClass(deviceClass)) return true
        if (deviceClass in setOf(
                BluetoothClass.Device.AUDIO_VIDEO_MICROPHONE,
                BluetoothClass.Device.AUDIO_VIDEO_VCR,
                BluetoothClass.Device.AUDIO_VIDEO_VIDEO_CAMERA,
                BluetoothClass.Device.AUDIO_VIDEO_CAMCORDER,
                BluetoothClass.Device.AUDIO_VIDEO_VIDEO_MONITOR,
                BluetoothClass.Device.AUDIO_VIDEO_VIDEO_CONFERENCING,
                BluetoothClass.Device.AUDIO_VIDEO_VIDEO_GAMING_TOY,
                BluetoothClass.Device.WEARABLE_WRIST_WATCH,
                BluetoothClass.Device.WEARABLE_GLASSES
            )
        ) {
            return true
        }
        return majorDeviceClass in setOf(
            BluetoothClass.Device.Major.COMPUTER,
            BluetoothClass.Device.Major.PHONE,
            BluetoothClass.Device.Major.NETWORKING,
            BluetoothClass.Device.Major.IMAGING,
            BluetoothClass.Device.Major.PERIPHERAL,
            BluetoothClass.Device.Major.HEALTH,
            BluetoothClass.Device.Major.TOY
            // WEARABLE major alone does not block: BLE
            // earbuds commonly report it. Wrist-watch and
            // glasses minor classes above still block.
        )
    }

    /**
     * Round 637 identity gate, pure for tests: explicit
     * other-brand evidence defeats a weak generic-SPP
     * UNKNOWN and a name-only model token, never a proven
     * Samsung channel/device-ID or a Galaxy Buds name.
     * No other-brand evidence keeps renamed Galaxy Buds
     * on the UNKNOWN probe path.
     */
    internal fun acceptedBudsIdentity(
        rawName: String?,
        alias: String?,
        serviceUuids: Collection<String>,
        deviceClass: Int? = null,
        majorDeviceClass: Int? = null
    ): GalaxyBudsIdentity? {
        val detected = GalaxyBudsModel.detectIdentity(
            name = rawName,
            serviceUuids = serviceUuids
        ) ?: return null
        val provenSamsungChannel =
            GalaxyBudsModel.hasProvenSamsungServiceUuid(
                serviceUuids
            )
        val galaxyBudsName = rawName
            ?.lowercase(Locale.ROOT)
            ?.contains("galaxy buds") == true
        if (provenSamsungChannel || galaxyBudsName) {
            return detected
        }
        return if (
            isExplicitOtherHeadphones(
                rawName = rawName,
                alias = alias,
                deviceClass = deviceClass,
                majorDeviceClass = majorDeviceClass
            ) ||
            hasOtherProprietaryServiceUuid(serviceUuids)
        ) {
            null
        } else {
            detected
        }
    }

    /**
     * Round 641: a non-standard proprietary service UUID
     * beside the generic Serial Port UUID is another
     * brand's app channel, even when that pair was fully
     * renamed. Standard Bluetooth base UUIDs (A2DP, HFP,
     * AVRCP, PnP, Fast Pair, generic SPP) do not count,
     * so a renamed Galaxy pair whose SDP cache holds
     * only standard UUIDs keeps its UNKNOWN probe path.
     * Proven Samsung channels return earlier above.
     */
    private fun hasOtherProprietaryServiceUuid(
        serviceUuids: Collection<String>
    ): Boolean = serviceUuids.any { raw ->
        val uuid = raw.lowercase(Locale.ROOT)
        Regex(
            """^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-""" +
                """[0-9a-f]{4}-[0-9a-f]{12}$"""
        ).matches(uuid) &&
            !uuid.endsWith(
                "-0000-1000-8000-00805f9b34fb"
            ) &&
            !uuid.endsWith(
                "-0000-1000-8000-00805f9b34fd"
            )
    }

    /**
     * Explicit evidence this is another brand's headphones,
     * strong enough to defeat a weak Galaxy Buds guess.
     * The factory/raw name may use generic product words;
     * a user alias needs a brand or a specific product, so
     * renaming Galaxy Buds to "Tai nghe của tôi" does not
     * throw away its UNKNOWN probe path. Speaker and
     * clearly non-audio classes never count.
     */
    internal fun isExplicitOtherHeadphones(
        rawName: String?,
        alias: String?,
        deviceClass: Int? = null,
        majorDeviceClass: Int? = null
    ): Boolean {
        if (isSpeakerName(rawName) || isSpeakerName(alias) ||
            isSpeakerClass(deviceClass)
        ) {
            return false
        }
        val rawProduct = hasHeadphonesProductWord(
            rawName, genericWords = true
        )
        val aliasProduct = hasHeadphonesProductWord(
            alias, genericWords = false
        )
        // Round 641: a factory product name from any
        // brand, known or not, defeats the weak generic
        // Serial Port UNKNOWN. Raw name only: an alias is
        // user text and needs brand/specific evidence
        // above, so renaming Galaxy Buds cannot throw
        // away its UNKNOWN probe path by itself.
        if (rawProduct || aliasProduct ||
            (hasFactoryHeadphonesName(rawName) &&
                !isNonAudioClass(
                    deviceClass, majorDeviceClass
                ))
        ) {
            return true
        }
        val brand = hasOtherHeadphonesBrand(rawName) ||
            hasOtherHeadphonesBrand(alias)
        return brand &&
            !isNonAudioClass(deviceClass, majorDeviceClass)
    }

    fun classify(
        name: String?,
        bluetoothClass: BluetoothClass?,
        alias: String? = null,
        audioProfileConnected: Boolean = false
    ): ConnectedDeviceKind = classify(
        name = name,
        deviceClass = bluetoothClass?.deviceClass,
        majorDeviceClass = bluetoothClass?.majorDeviceClass,
        alias = alias,
        audioProfileConnected = audioProfileConnected
    )

    internal fun classify(
        name: String?,
        deviceClass: Int?,
        majorDeviceClass: Int?,
        alias: String? = null,
        audioProfileConnected: Boolean = false
    ): ConnectedDeviceKind {
        val normalized = normalizedDeviceName(name)
        when {
            normalized.contains("ring") ->
                return ConnectedDeviceKind.RING
            normalized.contains("glass") ->
                return ConnectedDeviceKind.GLASSES
            GalaxyFitCatalog.detect(name) != null ->
                return ConnectedDeviceKind.BAND
            normalized.contains("watch") ->
                return ConnectedDeviceKind.WATCH
            Regex("""\b(smart\s+band|fitness\s+tracker|band\s*\d)""")
                .containsMatchIn(normalized) ->
                return ConnectedDeviceKind.BAND
            isSpeakerName(name) || isSpeakerClass(deviceClass) ->
                return ConnectedDeviceKind.SPEAKER
            isExplicitOtherHeadphones(
                rawName = name,
                alias = alias,
                deviceClass = deviceClass,
                majorDeviceClass = majorDeviceClass
            ) -> return ConnectedDeviceKind.HEADPHONES
        }
        when (deviceClass) {
            BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES,
            BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET,
            BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE,
            BluetoothClass.Device.AUDIO_VIDEO_PORTABLE_AUDIO ->
                return ConnectedDeviceKind.HEADPHONES
        }
        // Brand-independent route for every remaining
        // line: it is connected on Headset/A2DP and no
        // signal says watch/Fit/speaker/car/video/phone/
        // peripheral, so it is display-only headphones
        // even with a generic name and generic class.
        if (audioProfileConnected &&
            !isNonAudioClass(deviceClass, majorDeviceClass)
        ) {
            return ConnectedDeviceKind.HEADPHONES
        }
        if (majorDeviceClass ==
                BluetoothClass.Device.Major.AUDIO_VIDEO &&
            !isNonAudioClass(deviceClass, majorDeviceClass)
        ) {
            return ConnectedDeviceKind.HEADPHONES
        }
        return when (majorDeviceClass) {
            BluetoothClass.Device.Major.WEARABLE ->
                ConnectedDeviceKind.WATCH
            BluetoothClass.Device.Major.HEALTH ->
                ConnectedDeviceKind.BAND
            BluetoothClass.Device.Major.PHONE ->
                ConnectedDeviceKind.PHONE
            else -> ConnectedDeviceKind.GENERIC
        }
    }
}
