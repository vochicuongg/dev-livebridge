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
    // Round 635: exact Galaxy Fit/Gear Fit line when the
    // Bluetooth name, proven Fit3 SKU or Easy Setup
    // deviceCode identifies it. Null for a generic band:
    // no Fit island, widget percent or colour is guessed.
    val fitModel: GalaxyFitModel? = null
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
    fun infoFor(device: BluetoothDevice): ConnectedDeviceInfo {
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
        val serviceUuids = runCatching {
            device.uuids?.map { it.uuid.toString() }
        }.getOrNull().orEmpty()
        val detected = GalaxyBudsModel.detectIdentity(
            name = rawName,
            serviceUuids = serviceUuids
        )
        // Round 595: renamed pair, cached SDP lacks device-ID
        // UUID -> UNKNOWN/no SPP. BLE advertisement identity
        // upgrades it; SDP fetch below refreshes the cache.
        val identity = if (
            detected == null ||
            detected.model == GalaxyBudsModel.UNKNOWN
        ) {
            GalaxyBudsBleScanner.budsIdentityFor(
                device.address, alias ?: rawName
            ) ?: detected
        } else {
            detected
        }
        val fitModel = GalaxyFitCatalog.detect(alias, rawName)
            ?: GalaxyWatchEasySetup
                .deviceCodeFromServiceUuids(serviceUuids)
                ?.let { GalaxyFitCatalog.fromDeviceCode(it) }
        val kind = if (identity != null) {
            ConnectedDeviceKind.BUDS
        } else if (fitModel != null) {
            ConnectedDeviceKind.BAND
        } else {
            classify(
                name = rawName,
                bluetoothClass = runCatching {
                    device.bluetoothClass
                }.getOrNull()
            )
        }
        return ConnectedDeviceInfo(
            address = device.address,
            name = alias ?: rawName,
            kind = kind,
            batteryLevel = DeviceBatteryReader.read(device),
            budsModel = identity?.model,
            budsColorName = identity?.colorName,
            budsUnknownProbeChannel =
                GalaxyBudsUnknownProbePolicy
                    .channelFor(serviceUuids),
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
            fitModel = fitModel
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
                val info = infoFor(device)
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
                val info = runCatching { infoFor(device) }
                    .getOrNull() ?: continue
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
            val info = infoFor(device)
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
                    runCatching { device.uuids }
                        .getOrNull().isNullOrEmpty() ->
                    ensureBudsSdpFetch(
                        context, device,
                        minIntervalMs = 300_000L
                    )
            }
        }
        val result = byAddress.values
            .map { device -> infoFor(device) }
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
     * Round 636: non-Galaxy headphones/earbuds are display-only
     * Now Bar devices. Their Bluetooth name is a useful signal
     * when the stack reports a generic/wearable class (common
     * for BLE earbuds); Galaxy Buds identity is resolved before
     * classify() in infoFor(), so a name containing "buds" here
     * is another brand and must never enter the Samsung SPP /
     * Tùy chỉnh Galaxy Buds path.
     */
    internal fun isHeadphonesName(name: String?): Boolean {
        val normalized = name?.lowercase(Locale.ROOT).orEmpty()
        if (normalized.isBlank()) return false
        if (normalized.contains("speaker") ||
            normalized.contains("loa ")
        ) {
            return false
        }
        return listOf(
            "airpods",
            "earbuds",
            "earbud",
            "headphones",
            "headphone",
            "headset",
            "soundcore",
            "buds"
        ).any { normalized.contains(it) } ||
            Regex("""\b(wh|wf|mdr)-[a-z0-9]""")
                .containsMatchIn(normalized)
    }

    fun classify(
        name: String?,
        bluetoothClass: BluetoothClass?
    ): ConnectedDeviceKind {
        val normalized = name?.lowercase(Locale.ROOT).orEmpty()
        when {
            normalized.contains("ring") -> return ConnectedDeviceKind.RING
            normalized.contains("glass") -> return ConnectedDeviceKind.GLASSES
            GalaxyFitCatalog.detect(name) != null ->
                return ConnectedDeviceKind.BAND
            normalized.contains("watch") -> return ConnectedDeviceKind.WATCH
            isHeadphonesName(name) ->
                return ConnectedDeviceKind.HEADPHONES
        }
        val deviceClass = bluetoothClass?.deviceClass ?: return ConnectedDeviceKind.GENERIC
        return when (deviceClass) {
            BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES,
            BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET,
            BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE,
            BluetoothClass.Device.AUDIO_VIDEO_PORTABLE_AUDIO -> ConnectedDeviceKind.HEADPHONES
            BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER,
            BluetoothClass.Device.AUDIO_VIDEO_HIFI_AUDIO,
            BluetoothClass.Device.AUDIO_VIDEO_SET_TOP_BOX,
            BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO -> ConnectedDeviceKind.SPEAKER
            else -> when (bluetoothClass.majorDeviceClass) {
                BluetoothClass.Device.Major.WEARABLE -> ConnectedDeviceKind.WATCH
                BluetoothClass.Device.Major.HEALTH -> ConnectedDeviceKind.BAND
                BluetoothClass.Device.Major.AUDIO_VIDEO -> ConnectedDeviceKind.HEADPHONES
                BluetoothClass.Device.Major.PHONE -> ConnectedDeviceKind.PHONE
                else -> ConnectedDeviceKind.GENERIC
            }
        }
    }
}
