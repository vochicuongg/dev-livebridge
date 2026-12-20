package com.kakao.taxi.liveupdate

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.view.KeyEvent
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Snapshot of a Galaxy Buds pair read over Samsung's proprietary
 * SPP/RFCOMM manager channel (round 151; whole Buds line in 152).
 *
 * The standard Bluetooth stack only exposes one combined battery
 * value (see [DeviceBatteryReader]); the per-earbud and case
 * levels plus the noise-control mode exist only in the buds' own
 * status messages on this channel. The buds accept a single
 * manager connection at a time and Samsung's own settings plugin
 * normally holds it. Round 277: repeated connect/disconnect
 * snapshots stole the channel from Customize and churned its
 * custom EQ (device log 2026-12-20: LiveBridge SPP connect ->
 * jellymgr ACTION_DEVICE_DISCONNECTED -> EQ jump). LiveBridge now
 * holds one long-lived session per pair, parses status frames
 * the buds push, and writes noise-mode commands on the same
 * socket. A short connect-read-disconnect remains only as a
 * fallback when a session cannot be established.
 *
 * Wire format (reverse-engineered protocol, as documented by the
 * GalaxyBudsClient project): frames are
 * `0xFD | header(2, little-endian, low 10 bits = size) | msgId |
 * payload | crc16(2, little-endian) | 0xDD`, where size counts
 * msgId + payload + crc and the CRC is CRC-16/CCITT (poly 0x1021,
 * init 0) over msgId + payload. The original Galaxy Buds uses the
 * legacy variant: `0xFE | type | size | msgId | payload | crc16 |
 * 0xEE`. Which SPP UUID, frame format and noise command a pair
 * speaks comes from its [GalaxyBudsModel].
 */
internal data class GalaxyBudsSnapshot(
    val address: String,
    val model: GalaxyBudsModel,
    val batteryLeft: Int?,
    val batteryRight: Int?,
    val batteryCase: Int?,
    // Current noise-control mode; null = unknown.
    val noiseMode: GalaxyBudsNoiseMode?,
    // Round 169: charging state per component, for the ⚡ icon.
    val chargingLeft: Boolean = false,
    val chargingRight: Boolean = false,
    val chargingCase: Boolean = false,
    val readAtElapsedMs: Long,
    // Round 288: continuous per-component event state. Battery
    // fields above are display levels (an in-case earbud may be
    // hidden); these fields say what actually happened, so Now
    // Bar can drop/show L, R and case the moment SPP/BLE/ACL
    // reports it instead of waiting for a poll.
    val connectedLeft: Boolean = batteryLeft != null,
    val connectedRight: Boolean = batteryRight != null,
    val connectedCase: Boolean = batteryCase != null,
    val wearingLeft: Boolean = false,
    val wearingRight: Boolean = false,
    val inCaseLeft: Boolean = false,
    val inCaseRight: Boolean = false,
    val placementLeft: Int? = null,
    val placementRight: Int? = null,
    val sessionConnected: Boolean = false,
    val detailKnown: Boolean = false,
    // Round 295 REA: extended-status payload[0] is a revision;
    // >=3 unlocks voice boost + loudness (msg 106 pair).
    val extRevision: Int? = null
) {
    fun eventSignature(): String = listOf(
        model.name, batteryLeft, batteryRight, batteryCase,
        noiseMode, chargingLeft, chargingRight, chargingCase,
        connectedLeft, connectedRight, connectedCase,
        wearingLeft, wearingRight, inCaseLeft, inCaseRight,
        placementLeft, placementRight, sessionConnected, detailKnown
    ).joinToString("|")
}

internal data class GalaxyBudsEqState(
    val supported: Boolean,
    val connected: Boolean,
    val bands: List<Int>?,
    val presetBands: List<List<Int>> = emptyList(),
    val savedBands: List<Int>?,
    val preset: Int?,
    val enabled: Boolean,
    val ownership: Boolean,
    val confirmed: Boolean,
    val error: String?
)

internal object GalaxyBudsSppClient {

    // Same tag as the listener so one logcat filter catches both.
    private const val TAG = "LiveUpdateListener"

    private const val SOM = 0xFD
    private const val EOM = 0xDD
    private const val LEGACY_SOM = 0xFE
    private const val LEGACY_EOM = 0xEE

    private const val MSG_STATUS_UPDATED = 96
    private const val MSG_EXTENDED_STATUS_UPDATED = 97
    private const val MSG_NOISE_CONTROLS_UPDATE = 119
    private const val MSG_NOISE_CONTROLS = 120
    private const val MSG_SET_AMBIENT_MODE = 128
    private const val MSG_AMBIENT_MODE_UPDATED = 129
    private const val MSG_MANAGER_INFO = 136
    private const val MSG_SET_NOISE_REDUCTION = 152
    private const val MSG_NOISE_REDUCTION_MODE_UPDATE = 155
    private const val MSG_ACKNOWLEDGEMENT = 66
    private const val MSG_CUSTOM_EQUALIZE_RECV = 105
    private const val MSG_EQUALIZER = 134
    private const val MSG_CUSTOM_EQUALIZE_SEND = 137
    // Round 290 feature commands (GalaxyBudsClient / Budsy IDs):
    private const val MSG_TOUCH_HOLD_NOISE_CYCLE = 121
    private const val MSG_LOCK_TOUCHPAD = 144
    private const val MSG_SET_TOUCHPAD_OPTION = 146
    private const val MSG_FIND_MY_EARBUDS_START = 160
    private const val MSG_FIND_MY_EARBUDS_STOP = 161
    private const val MSG_MUTE_EARBUD = 162
    private const val MSG_VOICE_NOTI_STATUS = 164
    // Round 295 REA jellymgr 8.5.26070351 (Buds3 SM-R530):
    private const val MSG_VOICE_BOOST_PAIR = 106
    private const val MSG_ONE_EARBUD_NOISE = 111
    private const val MSG_VOICE_DETECT = 122
    private const val MSG_VOICE_DETECT_DURATION = 123
    private const val MSG_GAMING_MODE_REA = 133
    private const val MSG_SOUND_BALANCE = 143
    private const val MSG_FIT_TEST = 157
    private const val MSG_SEAMLESS_CONNECTION = 175
    private const val MSG_ADAPTIVE_EQ = 218
    private const val MSG_RESET_EARBUDS = 80
    private const val EQ_CUSTOM_INDEX = 6
    private const val EQ_CUSTOM_WIRE = 7

    // A successful snapshot is reused for this long before the
    // capsule monitoring re-reads it; a failed attempt (usually
    // Samsung's plugin holding the channel) backs off instead of
    // retrying on every 4s snapshot sync.
    // Round 155 (owner request): battery percent on the pill
    // tracks the buds closely, so a successful snapshot is
    // re-read every 30s instead of every 2 minutes. Round 157
    // (owner request): every 5 seconds. The read itself is a
    // short connect-read-disconnect on the insecure socket the
    // buds accepted in round 156; the failure backoff below
    // still protects Samsung's plugin channel when a read is
    // refused.
    // Round 166 (owner report, repeated): even spaced-out
    // periodic reads keep the Buds3 cycling
    // disconnect/connect, because every read seizes the single
    // SPP manager channel from Samsung's customize apps. So
    // periodic re-reads stop: a snapshot is taken on connect,
    // when the Bluetooth stack's combined battery percent
    // changes (forced read in the listener), and after an ANC
    // command — and otherwise at most every 10 minutes as a
    // backstop. The percent still tracks the buds; it just
    // updates when the stack says it changed instead of on a
    // timer.
    private const val SUCCESS_COOLDOWN_MS = 600_000L
    // Round 163 (owner report): reading every 5s while the
    // screen is on steals the single SPP manager channel from
    // the Galaxy Buds / Galaxy Buds3 customize apps, which then
    // cycle disconnect/connect. The Now Bar's home is the
    // lock/standby screen, so the 5s cadence only runs with
    // the screen off; with the screen on (when the owner may
    // be inside the customize app) reads space out to a minute
    // and forced reads on connect/battery change still apply.
    private const val SCREEN_ON_SUCCESS_COOLDOWN_MS = 600_000L
    private const val FAILURE_COOLDOWN_MS = 5_000L
    private const val CONNECT_TIMEOUT_MS = 8_000L
    private const val READ_TIMEOUT_MS = 6_000L
    // Round 180: 3s was too short for the buds to push the
    // confirming status, so a successful ANC switch reverted
    // to Tắt on the card while Customize showed ANC on.
    private const val COMMAND_TIMEOUT_MS = 8_000L

    private val executor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "galaxy-buds-spp").apply { isDaemon = true }
    }
    private val cache = ConcurrentHashMap<String, GalaxyBudsSnapshot>()
    private val lastAttemptElapsedMs = ConcurrentHashMap<String, Long>()
    private val lastAttemptSucceeded = ConcurrentHashMap<String, Boolean>()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()

    // Round 159: the socket method ("secure"/"insecure") that
    // last connected per address. The owner's Buds3 refuses the
    // secure socket, so retrying it before every 5s read was a
    // refused connection attempt plus a teardown each cycle —
    // part of the disconnect/connect churn he reported. Once a
    // method works, it goes first.
    private val preferredSocketMethod = ConcurrentHashMap<String, String>()

    // Round 277: persistent session per pair. The reader thread
    // owns the socket; commands write under writeLock and wait
    // for the confirming frame the reader parses.
    private class Session(val address: String, val model: GalaxyBudsModel) {
        @Volatile var socket: BluetoothSocket? = null
        @Volatile var alive: Boolean = false
        @Volatile var wanted: Boolean = true
        @Volatile var failures: Int = 0
        @Volatile var onSnapshot: ((GalaxyBudsSnapshot?) -> Unit)? = null
        @Volatile var pendingMode: GalaxyBudsNoiseMode? = null
        @Volatile var pendingLatch: CountDownLatch? = null
        @Volatile var pendingAckAtElapsedMs: Long = 0L
        val buffer = mutableListOf<Byte>()
        val writeLock = Any()
        // Round 278 EQ state, only touched under eqLock / reader.
        val eqLock = Any()
        @Volatile var eqBands: List<Int>? = null
        @Volatile var eqPresetTable: List<List<Int>> = emptyList()
        @Volatile var eqReadDone: Boolean = false
        @Volatile var eqReadAtElapsedMs: Long = 0L
        @Volatile var eqLatch: CountDownLatch? = null
        @Volatile var eqAckAtElapsedMs: Long = 0L
        // Ownership is internal/default-on; the EQ screen no
        // longer exposes a switch for it.
        @Volatile var eqOwnership: Boolean = true
        @Volatile var eqSavedBands: List<Int>? = null
        @Volatile var eqSavedPreset: Int? = null
        @Volatile var eqSavedEnabled: Boolean = true
        @Volatile var eqReapplied: Boolean = false
    }

    private val sessions = ConcurrentHashMap<String, Session>()
    private val sessionGiveUpAtElapsedMs = ConcurrentHashMap<String, Long>()
    private val lastEventSignature = ConcurrentHashMap<String, String>()
    private val eventListeners =
        ConcurrentHashMap.newKeySet<(GalaxyBudsSnapshot?) -> Unit>()
    private val lastWearingAny = ConcurrentHashMap<String, Boolean>()
    private val pausedByInEar = ConcurrentHashMap.newKeySet<String>()

    // Round 290: in-ear detection. LiveBridge owns the session,
    // so it pauses media when both earbuds leave the ears and
    // resumes only if it was the one that paused.
    private fun applyInEarDetection(snapshot: GalaxyBudsSnapshot) {
        val context = appContext ?: return
        val enabled = context.getSharedPreferences(
            "buds_feature_settings", Context.MODE_PRIVATE
        ).getBoolean(snapshot.model.name + "_inEar", true)
        val wearingAny = snapshot.wearingLeft || snapshot.wearingRight
        val previous = lastWearingAny.put(snapshot.address, wearingAny)
        if (!enabled || previous == null || previous == wearingAny) return
        val audio = context.getSystemService(Context.AUDIO_SERVICE)
            as? AudioManager ?: return
        fun key(code: Int) {
            audio.dispatchMediaKeyEvent(
                KeyEvent(KeyEvent.ACTION_DOWN, code))
            audio.dispatchMediaKeyEvent(
                KeyEvent(KeyEvent.ACTION_UP, code))
        }
        if (!wearingAny && audio.isMusicActive) {
            key(KeyEvent.KEYCODE_MEDIA_PAUSE)
            pausedByInEar.add(snapshot.address)
            Log.i(TAG, "Buds in-ear: paused media")
        } else if (wearingAny &&
            pausedByInEar.remove(snapshot.address)) {
            key(KeyEvent.KEYCODE_MEDIA_PLAY)
            Log.i(TAG, "Buds in-ear: resumed media")
        }
    }

    fun addEventListener(listener: (GalaxyBudsSnapshot?) -> Unit) {
        eventListeners.add(listener)
    }

    fun removeEventListener(listener: (GalaxyBudsSnapshot?) -> Unit) {
        eventListeners.remove(listener)
    }

    /**
     * Round 288: one event gate for SPP pushes, session
     * connect/disconnect and fallback reads. Identical state is
     * debounced; any L/R/case connected, wearing, in-case,
     * charging, battery or ANC change logs and reaches Now Bar
     * (session callback) and Buds home (event listeners) at once.
     */
    private fun publishSnapshot(
        snapshot: GalaxyBudsSnapshot?,
        source: String,
        session: Session? = null
    ): Boolean {
        if (snapshot == null) {
            Log.i(TAG, "Buds event source=$source state=unknown")
            session?.onSnapshot?.invoke(null)
            eventListeners.forEach { runCatching { it(null) } }
            return true
        }
        val signature = snapshot.eventSignature()
        if (lastEventSignature.put(snapshot.address, signature) == signature) {
            return false
        }
        Log.i(
            TAG,
            "Buds event source=$source addr=${snapshot.address.takeLast(5)} " +
                "model=${snapshot.model} session=${snapshot.sessionConnected} " +
                "L=${snapshot.batteryLeft} conn=${snapshot.connectedLeft} " +
                "worn=${snapshot.wearingLeft} inCase=${snapshot.inCaseLeft} " +
                "chg=${snapshot.chargingLeft} place=${snapshot.placementLeft} | " +
                "R=${snapshot.batteryRight} conn=${snapshot.connectedRight} " +
                "worn=${snapshot.wearingRight} inCase=${snapshot.inCaseRight} " +
                "chg=${snapshot.chargingRight} place=${snapshot.placementRight} | " +
                "case=${snapshot.batteryCase} conn=${snapshot.connectedCase} " +
                "chg=${snapshot.chargingCase} mode=${snapshot.noiseMode}"
        )
        applyInEarDetection(snapshot)
        session?.onSnapshot?.invoke(snapshot)
        eventListeners.forEach { runCatching { it(snapshot) } }
        return true
    }

    private fun resolveAddress(address: String, model: GalaxyBudsModel): String =
        cache.values.firstOrNull { it.model == model }?.address ?: address

    fun hasLiveSession(): Boolean = sessions.values.any { it.alive }

    /** Cache/session address for a scan entry (LE twin safe). */
    fun resolvedAddress(address: String, model: GalaxyBudsModel): String =
        resolveAddress(address, model)

    /** Round 295: extended-status revision for a model, if read. */
    fun extRevision(model: GalaxyBudsModel?): Int? =
        cache.values.firstOrNull { it.model == model }?.extRevision

    /**
     * Round 286: Buds home refresh. Asks the live session for a
     * fresh status frame without replacing the listener's
     * onSnapshot callback, so Now Bar updates keep flowing.
     */
    fun requestStatus(address: String, model: GalaxyBudsModel) {
        liveSession(address, model)?.let { requestSessionStatus(it) }
    }

    /**
     * Round 293 (owner report): false charging 85% returned.
     * BLE advertisements are stale-prone and case charging was
     * inferred/sticky, so BLE must never write battery or
     * charging into the snapshot. It is only an immediate
     * trigger: force SPP status on the live session (plus one
     * short retry for placement settling); SPP snapshot wins.
     */
    fun applyBleAdvertisement(
        left: Int?, right: Int?, case: Int?,
        chargingLeft: Boolean, chargingRight: Boolean,
        chargingCase: Boolean
    ) {
        Log.i(TAG, "Buds BLE trigger only L=$left chg=$chargingLeft " +
            "R=$right chg=$chargingRight case=$case chg=$chargingCase")
        for (session in sessions.values.filter { it.alive }) {
            requestSessionStatus(session, force = true)
            executor.execute {
                Thread.sleep(350L)
                if (session.alive) requestSessionStatus(session, force = true)
            }
        }
    }

    // Round 293: FIND_MY_EARBUDS_START is parameter-less in
    // GalaxyBudsClient/jellymgr evidence; beep loudness follows
    // phone media (absolute) volume. Samsung ramps to loud;
    // mirror that: ramp STREAM_MUSIC to max, restore on stop.
    private fun rampFindVolume() {
        val audio = appContext?.getSystemService(Context.AUDIO_SERVICE)
            as? AudioManager ?: return
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (findVolumeBefore == null) {
            findVolumeBefore =
                audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        }
        val token = ++findVolumeToken
        executor.execute {
            var level = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            while (level < max && token == findVolumeToken) {
                level++
                audio.setStreamVolume(
                    AudioManager.STREAM_MUSIC, level, 0)
                Log.i(TAG, "Buds find volume $level/$max")
                Thread.sleep(250L)
            }
        }
    }

    private fun restoreFindVolume() {
        findVolumeToken++
        val before = findVolumeBefore ?: return
        findVolumeBefore = null
        val audio = appContext?.getSystemService(Context.AUDIO_SERVICE)
            as? AudioManager ?: return
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, before, 0)
        Log.i(TAG, "Buds find volume restored $before")
    }

    /** Round 290: one feature command on the live session. */
    fun sendFeatureCommand(
        address: String, model: GalaxyBudsModel,
        command: String, value: Int, left: Int, right: Int
    ): Boolean {
        val session = liveSession(address, model) ?: return false
        val socket = session.socket ?: return false
        val (id, payload) = when (command) {
            // REA TouchControlsActivity.T(): MSG 144 payload is
            // touchControls, tap, doubleTap, tripleTap,
            // touchAndHold, callDoubleTap, callTouchAndHold,
            // swipe, doublePinchAndHoldAdvanced. Media switch
            // drives tap/double/triple/swipe together; call
            // switches are independent. Full state is resent
            // from persisted per-model settings every time.
            "touchLock", "mediaControls", "callPinch",
            "callPinchHold" -> MSG_LOCK_TOUCHPAD to
                touchOptionsPayload(model, command, value)
            "touchHold" -> MSG_SET_TOUCHPAD_OPTION to
                byteArrayOf(left.toByte(), right.toByte())
            "touchNoiseCycle" -> MSG_TOUCH_HOLD_NOISE_CYCLE to
                byteArrayOf(value.toByte())
            // REA LabsActivity/GamingModeActivity: msg 133 [1/0]
            // (old 135/[2,0] was unproven for Buds3).
            "gaming" -> MSG_GAMING_MODE_REA to
                byteArrayOf(if (value != 0) 1 else 0)
            "voiceDetect" -> MSG_VOICE_DETECT to
                byteArrayOf(if (value != 0) 1 else 0)
            "voiceDetectDuration" -> MSG_VOICE_DETECT_DURATION to
                byteArrayOf(value.coerceIn(0, 2).toByte())
            "adaptiveEq" -> MSG_ADAPTIVE_EQ to
                byteArrayOf(if (value != 0) 1 else 0)
            "soundBalance" -> MSG_SOUND_BALANCE to
                byteArrayOf(value.coerceIn(0, 32).toByte())
            "oneEarNoise" -> MSG_ONE_EARBUD_NOISE to
                byteArrayOf(if (value != 0) 1 else 0)
            // REA: voice boost + loudness always sent as pair.
            "voiceBoostPair" -> MSG_VOICE_BOOST_PAIR to
                byteArrayOf(
                    if (left != 0) 1 else 0,
                    if (right != 0) 1 else 0
                )
            "fitTest" -> MSG_FIT_TEST to
                byteArrayOf(if (value != 0) 1 else 0)
            // REA SeamlessConnectionActivity: payload inverted.
            "seamless" -> MSG_SEAMLESS_CONNECTION to
                byteArrayOf(if (value != 0) 0 else 1)
            // REA reset: msg 80, no payload, Buds3 only; the
            // caller enforces confirm + battery >= 15%.
            "resetBuds" -> if (model == GalaxyBudsModel.BUDS3) {
                MSG_RESET_EARBUDS to ByteArray(0)
            } else {
                return false
            }
            "findStart" -> MSG_FIND_MY_EARBUDS_START to ByteArray(0)
            "findStop" -> MSG_FIND_MY_EARBUDS_STOP to ByteArray(0)
            "findMute" -> MSG_MUTE_EARBUD to
                byteArrayOf(left.toByte(), right.toByte())
            "voiceNoti" -> MSG_VOICE_NOTI_STATUS to
                byteArrayOf(if (value != 0) 1 else 0)
            else -> return false
        }
        return runCatching {
            synchronized(session.writeLock) {
                writeFrame(socket, session.model, id, payload)
            }
            if (command == "findStart") rampFindVolume()
            if (command == "findStop") restoreFindVolume()
            Log.i(TAG, "Buds feature command=$command id=$id " +
                "value=$value left=$left right=$right")
            requestSessionStatus(session, force = true)
            true
        }.onFailure {
            Log.i(TAG, "Buds feature command=$command failed: ${it.message}")
        }.getOrDefault(false)
    }

    private fun touchOptionsPayload(
        model: GalaxyBudsModel, command: String, value: Int
    ): ByteArray {
        val prefs = appContext?.getSharedPreferences(
            "buds_feature_settings", Context.MODE_PRIVATE)
        fun setting(key: String, fallback: Boolean): Boolean {
            val current = prefs?.getBoolean(
                model.name + "_" + key, fallback) ?: fallback
            return if (command == key) value != 0 else current
        }
        val locked = if (command == "touchLock") value != 0 else prefs?.getBoolean(model.name + "_touchLocked", false) ?: false
        val media = setting("mediaControls", true)
        val callPinch = setting("callPinch", true)
        val callHold = setting("callPinchHold", true)
        fun b(v: Boolean) = (if (v) 1 else 0).toByte()
        val payload = byteArrayOf(
            b(!locked), b(media), b(media), b(media), b(true),
            b(callPinch), b(callHold), b(media), 0
        )
        Log.i(TAG, "Buds touch options locked=$locked media=$media " +
            "callPinch=$callPinch callHold=$callHold")
        return payload
    }

    private fun liveSession(address: String, model: GalaxyBudsModel): Session? =
        sessions[resolveAddress(address, model)]?.takeIf { it.alive }

    /**
     * Starts (or reuses) the persistent session for a pair.
     * Returns false when a recent session gave up after repeated
     * connect failures, so callers may use the short fallback.
     */
    fun ensureSession(
        context: Context,
        address: String,
        model: GalaxyBudsModel,
        onSnapshot: (GalaxyBudsSnapshot?) -> Unit = {}
    ): Boolean {
        appContext = context.applicationContext
        val target = resolveAddress(address, model)
        sessions[target]?.let { existing ->
            if (existing.wanted) {
                existing.onSnapshot = onSnapshot
                return true
            }
        }
        val giveUpAt = sessionGiveUpAtElapsedMs[target]
        if (giveUpAt != null &&
            SystemClock.elapsedRealtime() - giveUpAt < 60_000L
        ) {
            return false
        }
        val session = Session(target, model)
        session.onSnapshot = onSnapshot
        if (sessions.putIfAbsent(target, session) != null) return true
        val appContext = context.applicationContext
        executor.execute { sessionLoop(appContext, session) }
        return true
    }

    fun stopSession(address: String) {
        sessions.remove(address)?.let { session ->
            session.wanted = false
            session.alive = false
            runCatching { session.socket?.close() }
            session.pendingLatch?.countDown()
            cache[address]?.let { current ->
                val disconnected = current.copy(
                    sessionConnected = false,
                    connectedLeft = false,
                    connectedRight = false,
                    connectedCase = false,
                    wearingLeft = false,
                    wearingRight = false,
                    readAtElapsedMs = SystemClock.elapsedRealtime()
                )
                cache[address] = disconnected
                publishSnapshot(disconnected, "session-stop", session)
            } ?: publishSnapshot(null, "session-stop", session)
        }
    }

    /** Stops sessions for pairs no longer connected/enabled. */
    fun retainSessions(desired: List<Pair<String, GalaxyBudsModel>>) {
        val keep = desired.mapTo(mutableSetOf()) { (address, model) ->
            resolveAddress(address, model)
        }
        sessions.keys.filter { it !in keep }.forEach { stopSession(it) }
    }

    fun stopAllSessions() {
        sessions.keys.toList().forEach { stopSession(it) }
    }

    private fun sessionLoop(context: Context, session: Session) {
        while (session.wanted) {
            try {
                val socket = connectSocket(context, session.address, session.model)
                session.socket = socket
                session.alive = true
                session.failures = 0
                sessionGiveUpAtElapsedMs.remove(session.address)
                Log.i(
                    TAG,
                    "Buds SPP session connected to " +
                        "${session.address.takeLast(5)} model=${session.model}"
                )
                cache[session.address]?.let { current ->
                    val connected = current.copy(
                        sessionConnected = true,
                        readAtElapsedMs = SystemClock.elapsedRealtime()
                    )
                    cache[session.address] = connected
                    publishSnapshot(connected, "spp-connected", session)
                } ?: publishSnapshot(null, "spp-connected", session)
                loadEqProfile(session)
                session.eqReadDone = false
                session.eqReapplied = false
                synchronized(session.writeLock) {
                    sendManagerInfo(socket, session.model)
                    if (session.model.supportsCustomEq) {
                        writeFrame(
                            socket, session.model,
                            MSG_CUSTOM_EQUALIZE_RECV, ByteArray(0)
                        )
                        Log.i(TAG, "Buds EQ recv request sent on connect")
                    }
                }
                while (session.wanted) {
                    val frame = readFrame(
                        socket, session.model, 0L, session.buffer
                    ) ?: break
                    handleSessionFrame(session, frame)
                }
            } catch (error: Exception) {
                Log.i(
                    TAG,
                    "Buds SPP session ended for " +
                        "${session.address.takeLast(5)}: ${error.message}"
                )
            } finally {
                session.alive = false
                runCatching { session.socket?.close() }
                session.socket = null
                session.buffer.clear()
                session.pendingLatch?.countDown()
            }
            if (session.wanted) {
                cache[session.address]?.let { current ->
                    val disconnected = current.copy(
                        sessionConnected = false,
                        connectedLeft = false,
                        connectedRight = false,
                        connectedCase = false,
                        wearingLeft = false,
                        wearingRight = false,
                        readAtElapsedMs = SystemClock.elapsedRealtime()
                    )
                    cache[session.address] = disconnected
                    publishSnapshot(disconnected, "spp-disconnected", session)
                } ?: publishSnapshot(null, "spp-disconnected", session)
            }
            if (!session.wanted) break
            session.failures += 1
            if (session.failures >= 3) {
                // Wrong scan entry (LE twin) or channel held
                // elsewhere: stop hammering it. refreshAsync may
                // use the short fallback; a later sync retries
                // the session after the give-up window.
                sessionGiveUpAtElapsedMs[session.address] =
                    SystemClock.elapsedRealtime()
                sessions.remove(session.address, session)
                Log.i(
                    TAG,
                    "Buds SPP session gave up for " +
                        "${session.address.takeLast(5)} after " +
                        "${session.failures} failures"
                )
                break
            }
            val backoffMs = minOf(30_000L, 2_000L shl (session.failures - 1))
            runCatching { Thread.sleep(backoffMs) }
        }
        sessions.remove(session.address, session)
    }

    private fun handleSessionFrame(session: Session, frame: SppFrame) {
        when (frame.id) {
            MSG_EXTENDED_STATUS_UPDATED, MSG_STATUS_UPDATED -> {
                val snapshot = parseStatus(
                    session.address, session.model, frame,
                    previous = cache[session.address]
                ) ?: return
                cache[session.address] = snapshot
                persist(snapshot)
                recordAttempt(session.address, snapshot)
                if (snapshot.noiseMode != null &&
                    snapshot.noiseMode == session.pendingMode
                ) {
                    session.pendingLatch?.countDown()
                }
                publishSnapshot(snapshot, "spp-status", session)
            }
            MSG_NOISE_CONTROLS_UPDATE,
            MSG_AMBIENT_MODE_UPDATED,
            MSG_NOISE_REDUCTION_MODE_UPDATE -> {
                val reported = when (frame.id) {
                    MSG_NOISE_CONTROLS_UPDATE -> GalaxyBudsNoiseMode.fromCode(
                        frame.payload.firstOrNull()?.toInt()?.and(0xFF)
                    )
                    MSG_AMBIENT_MODE_UPDATED ->
                        if (frame.payload.firstOrNull()?.toInt() == 1) {
                            GalaxyBudsNoiseMode.AMBIENT
                        } else {
                            GalaxyBudsNoiseMode.OFF
                        }
                    else ->
                        if (frame.payload.firstOrNull()?.toInt() == 1) {
                            GalaxyBudsNoiseMode.ANC
                        } else {
                            GalaxyBudsNoiseMode.OFF
                        }
                }
                val updated = cache[session.address]?.copy(
                    noiseMode = reported,
                    readAtElapsedMs = SystemClock.elapsedRealtime()
                ) ?: return
                cache[session.address] = updated
                persist(updated)
                if (reported != null && reported == session.pendingMode) {
                    session.pendingLatch?.countDown()
                }
                publishSnapshot(updated, "spp-noise", session)
            }
            MSG_CUSTOM_EQUALIZE_RECV -> {
                if (parseCustomEqFrame(session, frame) != null) {
                    maybeReapplyEq(session)
                }
            }
            MSG_ACKNOWLEDGEMENT -> {
                // ACK payload[0] echoes the acknowledged msg id.
                // Only EQUALIZER/CUSTOM_EQUALIZE_SEND ACKs prove
                // an EQ command; generic ACKs do not.
                val ackedId = frame.payload.firstOrNull()
                    ?.toInt()?.and(0xFF)
                if (ackedId == MSG_EQUALIZER ||
                    ackedId == MSG_CUSTOM_EQUALIZE_SEND
                ) {
                    session.eqAckAtElapsedMs =
                        SystemClock.elapsedRealtime()
                    Log.i(TAG, "Buds EQ ack for msg=$ackedId")
                }
                // Same rule as the short path (Round 178/183):
                // ACK alone is not proof; it only shortens the
                // wait for the confirming status frame.
                Log.i(TAG, "Buds SPP noise command ack, awaiting status")
                session.pendingAckAtElapsedMs = SystemClock.elapsedRealtime()
                session.pendingMode?.let { mode ->
                    cache[session.address]?.let { current ->
                        cache[session.address] = current.copy(noiseMode = mode)
                    }
                }
            }
            else -> {
                Log.i(
                    TAG,
                    "Buds SPP session frame id=${frame.id} " +
                        "payload=${frame.payload.size}B"
                )
                // Round 290: placement/charging changes can
                // arrive as frames we do not decode; ask for a
                // fresh status immediately instead of waiting
                // for the next push or scan sync.
                requestSessionStatus(session, force = true)
            }
        }
    }

    private val lastStatusRequestElapsedMs =
        ConcurrentHashMap<String, Long>()

    private fun requestSessionStatus(
        session: Session, force: Boolean = false
    ) {
        val now = SystemClock.elapsedRealtime()
        val last = lastStatusRequestElapsedMs[session.address] ?: 0L
        // Round 290: a placement/charging event must never be
        // swallowed by the duplicate window; force bypasses it.
        if (!force && now - last < 250L) return
        lastStatusRequestElapsedMs[session.address] = now
        val socket = session.socket ?: return
        executor.execute {
            runCatching {
                synchronized(session.writeLock) {
                    sendManagerInfo(socket, session.model)
                }
            }.onFailure { error ->
                Log.i(
                    TAG,
                    "Buds SPP session status request failed for " +
                        "${session.address.takeLast(5)}: ${error.message}"
                )
            }
        }
    }

    private fun setNoiseModeViaSession(
        session: Session,
        mode: GalaxyBudsNoiseMode
    ): GalaxyBudsSnapshot? {
        val socket = session.socket ?: return cache[session.address]
        val latch = CountDownLatch(1)
        synchronized(session.writeLock) {
            session.pendingMode = mode
            session.pendingAckAtElapsedMs = 0L
            session.pendingLatch = latch
            val (commandId, commandPayload) = when (session.model.noiseCommand) {
                GalaxyBudsNoiseCommand.MODERN ->
                    MSG_NOISE_CONTROLS to byteArrayOf(mode.code.toByte())
                GalaxyBudsNoiseCommand.LEGACY_AMBIENT ->
                    MSG_SET_AMBIENT_MODE to byteArrayOf(
                        if (mode == GalaxyBudsNoiseMode.AMBIENT) 1 else 0
                    )
                GalaxyBudsNoiseCommand.LEGACY_ANC ->
                    MSG_SET_NOISE_REDUCTION to byteArrayOf(
                        if (mode == GalaxyBudsNoiseMode.ANC) 1 else 0
                    )
            }
            writeFrame(socket, session.model, commandId, commandPayload)
        }
        Log.i(
            TAG,
            "Buds SPP noise command sent via session: " +
                "model=${session.model} mode=$mode"
        )
        var deadline = SystemClock.elapsedRealtime() + COMMAND_TIMEOUT_MS
        try {
            while (SystemClock.elapsedRealtime() < deadline) {
                if (latch.await(100L, TimeUnit.MILLISECONDS)) break
                val ackAt = session.pendingAckAtElapsedMs
                if (ackAt > 0L) {
                    deadline = minOf(deadline, ackAt + 2_000L)
                }
                if (!session.alive) break
            }
        } finally {
            synchronized(session.writeLock) {
                if (session.pendingLatch === latch) {
                    session.pendingLatch = null
                    session.pendingMode = null
                }
            }
        }
        return cache[session.address]
    }

    // ---- Round 278: LiveBridge EQ (Buds3 generation) ----
    // Protocol (GalaxyBudsClient PR #722, hardware-verified on
    // Buds4 Pro; Buds3 generation shares it, not yet bench-tested
    // here): CUSTOM_EQUALIZE_RECV (105) request with empty payload
    // returns [presetCount][bandCount][(presetCount-1)*bandCount
    // preset table][bandCount signed custom gains -10..+10].
    // CUSTOM_EQUALIZE_SEND (137) payload is [bandCount][signed
    // gains]. The custom table only sounds while EQUALIZER (134)
    // selects it. GalaxyBudsClient SetEqualizerEncoder (verified
    // 2026-12-20): modern Buds payload is ONE mode byte, not
    // [enabled][wire]. Wire 0=flat/Balanced, 1=Bass boost,
    // 2=Smooth, 3=Dynamic, 4=Clear, 5=Treble boost, 7=Custom
    // on Buds3/4. Round 278-283 sent [1][wire], which the buds
    // ACKed generically but did not apply audibly, and shifted
    // every preset by one. Samsung
    // jellymgr 8.5 EqualizerActivity order (APK-verified
    // 2026-12-20, btn_balanced..btn_custom): 0=Balanced
    // 1=Bass boost 2=Smooth 3=Dynamic 4=Clear 5=Treble boost
    // 6=Custom. Custom SEND is msg 137 (byte -119 in jellymgr),
    // payload [9][9 signed gains], seekbar progress - 10 gives
    // -10..+10 step 1, matching the UI sliders.
    // Safety rules: never write before a successful RECV read on
    // this connection; confirm a band write by re-reading RECV;
    // EQ failure never touches noise mode, pill or battery.

    private fun eqPrefs() = appContext?.getSharedPreferences(
        "buds_eq", Context.MODE_PRIVATE
    )

    private fun eqKey(session: Session) =
        "${session.address}|${session.model.name}"

    private fun loadEqProfile(session: Session) {
        val prefs = eqPrefs() ?: return
        val key = eqKey(session)
        session.eqOwnership = prefs.getBoolean("$key|ownership", true)
        session.eqSavedBands = prefs.getString("$key|bands", null)
            ?.split(",")?.mapNotNull { it.trim().toIntOrNull() }
            ?.takeIf { it.size == 9 }
        session.eqSavedPreset = prefs.getInt("$key|preset", -1)
            .takeIf { it >= 0 }
        session.eqSavedEnabled = prefs.getBoolean("$key|enabled", true)
    }

    private fun saveEqProfile(session: Session) {
        val prefs = eqPrefs() ?: return
        val key = eqKey(session)
        prefs.edit()
            .putBoolean("$key|ownership", session.eqOwnership)
            .putString(
                "$key|bands",
                session.eqSavedBands?.joinToString(",") ?: ""
            )
            .putInt("$key|preset", session.eqSavedPreset ?: -1)
            .putBoolean("$key|enabled", session.eqSavedEnabled)
            .commit()
    }

    private fun parseCustomEqFrame(
        session: Session,
        frame: SppFrame
    ): List<Int>? {
        val payload = frame.payload
        if (payload.size < 2) return null
        val presetCount = payload[0].toInt() and 0xFF
        val bandCount = payload[1].toInt() and 0xFF
        if (bandCount != 9 || presetCount < 1) {
            Log.i(
                TAG,
                "Buds EQ recv unexpected presetCount=$presetCount " +
                    "bandCount=$bandCount payload=${payload.size}B"
            )
            return null
        }
        val offset = 2 + (presetCount - 1) * bandCount
        if (offset < 2 || offset + bandCount > payload.size) {
            Log.i(
                TAG,
                "Buds EQ recv malformed offset=$offset " +
                    "payload=${payload.size}B"
            )
            return null
        }
        // Preset table (flat first preset omitted on the wire).
        session.eqPresetTable = (0 until presetCount - 1).map { row ->
            (0 until bandCount).map { col ->
                payload[2 + row * bandCount + col].toInt()
                    .coerceIn(-10, 10)
            }
        }
        val bands = (0 until bandCount).map { index ->
            payload[offset + index].toInt().coerceIn(-10, 10)
        }
        session.eqBands = bands
        session.eqReadDone = true
        session.eqReadAtElapsedMs = SystemClock.elapsedRealtime()
        Log.i(
            TAG,
            "Buds EQ recv bands=$bands presets=${session.eqPresetTable} " +
                "presetCount=$presetCount " +
                "for ${session.address.takeLast(5)}"
        )
        session.eqLatch?.countDown()
        return bands
    }

    /** Sends CUSTOM_EQUALIZE_RECV and waits for the reply. */
    private fun readCustomEqBlocking(
        session: Session,
        timeoutMs: Long = 4_000L
    ): List<Int>? {
        val socket = session.socket ?: return null
        val latch = CountDownLatch(1)
        session.eqLatch = latch
        try {
            synchronized(session.writeLock) {
                writeFrame(
                    socket, session.model,
                    MSG_CUSTOM_EQUALIZE_RECV, ByteArray(0)
                )
            }
            Log.i(TAG, "Buds EQ recv request sent")
            val deadline = SystemClock.elapsedRealtime() + timeoutMs
            while (SystemClock.elapsedRealtime() < deadline) {
                if (latch.await(100L, TimeUnit.MILLISECONDS)) break
                if (!session.alive) break
            }
        } catch (error: Exception) {
            Log.i(TAG, "Buds EQ recv request failed: ${error.message}")
            return null
        } finally {
            if (session.eqLatch === latch) session.eqLatch = null
        }
        return if (session.eqReadDone) session.eqBands else null
    }

    private fun writeCustomEqBlocking(
        session: Session,
        bands: List<Int>
    ): Boolean {
        val socket = session.socket ?: return false
        val gains = bands.map { it.coerceIn(-10, 10) }
        val payload = ByteArray(1 + gains.size)
        payload[0] = gains.size.toByte()
        gains.forEachIndexed { index, gain ->
            payload[index + 1] = gain.toByte()
        }
        synchronized(session.writeLock) {
            writeFrame(
                socket, session.model,
                MSG_CUSTOM_EQUALIZE_SEND, payload
            )
            writeFrame(
                socket, session.model,
                MSG_EQUALIZER, byteArrayOf(EQ_CUSTOM_WIRE.toByte())
            )
        }
        Log.i(TAG, "Buds EQ send bands=$gains + EQUALIZER custom")
        // Confirm by reading the table back; ACK alone is not proof.
        session.eqReadDone = false
        val readBack = readCustomEqBlocking(session)
        val confirmed = readBack == gains
        Log.i(
            TAG,
            "Buds EQ write confirmed=$confirmed readBack=$readBack"
        )
        return confirmed
    }

    private fun writeEqPresetBlocking(
        session: Session,
        presetIndex: Int?,
        enabled: Boolean
    ): Boolean {
        val socket = session.socket ?: return false
        val wire = if (!enabled || presetIndex == null) {
            0
        } else if (presetIndex == EQ_CUSTOM_INDEX) {
            EQ_CUSTOM_WIRE
        } else {
            // UI 0=Balanced(flat wire 0), 1..5 = Bass..Treble
            // wire 1..5. Do not add 1: that shifted presets.
            presetIndex.coerceIn(0, 5)
        }
        session.eqAckAtElapsedMs = 0L
        synchronized(session.writeLock) {
            writeFrame(
                socket, session.model,
                MSG_EQUALIZER,
                byteArrayOf(wire.toByte())
            )
        }
        Log.i(
            TAG,
            "Buds EQ preset sent enabled=$enabled preset=$presetIndex wire=$wire"
        )
        val deadline = SystemClock.elapsedRealtime() + 2_000L
        while (SystemClock.elapsedRealtime() < deadline) {
            if (session.eqAckAtElapsedMs > 0L) break
            if (!session.alive) break
            runCatching { Thread.sleep(50L) }
        }
        val acked = session.eqAckAtElapsedMs > 0L
        Log.i(TAG, "Buds EQ preset ack=$acked")
        return acked
    }

    /**
     * Once per connection, after the first successful EQ read:
     * if LiveBridge owns the EQ (user applied from the app),
     * re-push the saved profile because Buds3-generation firmware
     * drops the custom table on power-cycle. The just-read values
     * are logged first, so a Customize change is never silently
     * lost from the record; turning ownership off in the app
     * adopts whatever the buds report.
     */
    private fun maybeReapplyEq(session: Session) {
        if (!session.model.supportsCustomEq) return
        if (session.eqReapplied || !session.eqReadDone) return
        session.eqReapplied = true
        if (!session.eqOwnership) return
        executor.execute {
            synchronized(session.eqLock) {
                val saved = session.eqSavedBands
                val preset = session.eqSavedPreset
                when {
                    preset != null && preset != EQ_CUSTOM_INDEX -> {
                        Log.i(
                            TAG,
                            "Buds EQ reapply preset=$preset " +
                                "readBands=${session.eqBands}"
                        )
                        writeEqPresetBlocking(
                            session, preset, session.eqSavedEnabled
                        )
                    }
                    saved != null && saved != session.eqBands -> {
                        Log.i(
                            TAG,
                            "Buds EQ reapply saved=$saved " +
                                "readBands=${session.eqBands}"
                        )
                        writeCustomEqBlocking(session, saved)
                    }
                    else -> Log.i(
                        TAG,
                        "Buds EQ reapply skipped, buds already match saved"
                    )
                }
            }
        }
    }

    private fun eqSession(
        address: String,
        model: GalaxyBudsModel
    ): Session? = liveSession(address, model)
        ?.takeIf { model.supportsCustomEq }

    /** Current EQ state for the app UI; refresh re-reads RECV. */
    fun eqState(
        context: Context,
        address: String,
        model: GalaxyBudsModel,
        refresh: Boolean,
        onDone: (GalaxyBudsEqState) -> Unit
    ) {
        ensureLoaded(context)
        val session = eqSession(address, model)
        if (session == null) {
            onDone(
                GalaxyBudsEqState(
                    supported = model.supportsCustomEq,
                    connected = false,
                    bands = null,
                    savedBands = null,
                    preset = null,
                    enabled = true,
                    ownership = false,
                    confirmed = false,
                    error = if (model.supportsCustomEq) {
                        "no_session"
                    } else {
                        "unsupported_model"
                    }
                )
            )
            return
        }
        // Round 287: entering Equalizer must not queue behind a
        // fresh CUSTOM_EQUALIZE_RECV every time. The persistent
        // session already read EQ on connect and owns every
        // later change, so cached state is authoritative until
        // reconnect. Only a session that has never read EQ
        // performs the blocking read, on the executor.
        if (!refresh || session.eqReadDone) {
            onDone(sessionEqState(session, confirmed = session.eqReadDone))
            return
        }
        executor.execute {
            synchronized(session.eqLock) {
                if (!session.eqReadDone) {
                    readCustomEqBlocking(session)
                }
                onDone(sessionEqState(session, confirmed = session.eqReadDone))
            }
        }
    }

    fun applyCustomEq(
        context: Context,
        address: String,
        model: GalaxyBudsModel,
        bands: List<Int>,
        onDone: (GalaxyBudsEqState) -> Unit
    ) {
        ensureLoaded(context)
        val session = eqSession(address, model)
        if (session == null || bands.size != 9) {
            onDone(
                GalaxyBudsEqState(
                    supported = model.supportsCustomEq,
                    connected = session != null,
                    bands = session?.eqBands,
                    savedBands = session?.eqSavedBands,
                    preset = session?.eqSavedPreset,
                    enabled = true,
                    ownership = session?.eqOwnership ?: false,
                    confirmed = false,
                    error = if (session == null) {
                        "no_session"
                    } else {
                        "bad_bands"
                    }
                )
            )
            return
        }
        executor.execute {
            synchronized(session.eqLock) {
                // Never overwrite blindly: read current first.
                if (!session.eqReadDone &&
                    readCustomEqBlocking(session) == null
                ) {
                    onDone(
                        sessionEqState(session, confirmed = false)
                            .copy(error = "read_failed")
                    )
                    return@synchronized
                }
                val confirmed = writeCustomEqBlocking(session, bands)
                if (confirmed) {
                    session.eqSavedBands = bands.map {
                        it.coerceIn(-10, 10)
                    }
                    session.eqSavedPreset = EQ_CUSTOM_INDEX
                    session.eqSavedEnabled = true
                    session.eqOwnership = true
                    saveEqProfile(session)
                }
                onDone(sessionEqState(session, confirmed = confirmed))
            }
        }
    }

    fun applyEqPreset(
        context: Context,
        address: String,
        model: GalaxyBudsModel,
        presetIndex: Int?,
        enabled: Boolean,
        onDone: (GalaxyBudsEqState) -> Unit
    ) {
        ensureLoaded(context)
        val session = eqSession(address, model)
        if (session == null) {
            onDone(
                GalaxyBudsEqState(
                    supported = model.supportsCustomEq,
                    connected = false,
                    bands = null,
                    savedBands = null,
                    preset = null,
                    enabled = enabled,
                    ownership = false,
                    confirmed = false,
                    error = "no_session"
                )
            )
            return
        }
        executor.execute {
            synchronized(session.eqLock) {
                if (!session.eqReadDone &&
                    readCustomEqBlocking(session) == null
                ) {
                    onDone(
                        sessionEqState(session, confirmed = false)
                            .copy(error = "read_failed")
                    )
                    return@synchronized
                }
                val acked = writeEqPresetBlocking(
                    session, presetIndex, enabled
                )
                if (acked) {
                    // Preset selection is current mode only. It
                    // must never overwrite the saved Custom
                    // profile; tapping Custom restores it.
                    session.eqSavedPreset = presetIndex
                    session.eqSavedEnabled = enabled
                    session.eqOwnership = true
                    saveEqProfile(session)
                }
                onDone(sessionEqState(session, confirmed = acked))
            }
        }
    }

    fun setEqOwnership(
        context: Context,
        address: String,
        model: GalaxyBudsModel,
        ownership: Boolean,
        onDone: (GalaxyBudsEqState) -> Unit
    ) {
        ensureLoaded(context)
        val session = eqSession(address, model)
        if (session == null) {
            onDone(
                GalaxyBudsEqState(
                    supported = model.supportsCustomEq,
                    connected = false,
                    bands = null,
                    savedBands = null,
                    preset = null,
                    enabled = true,
                    ownership = false,
                    confirmed = false,
                    error = "no_session"
                )
            )
            return
        }
        executor.execute {
            synchronized(session.eqLock) {
                if (!ownership) {
                    // Read current state for display, but keep
                    // the saved Custom profile untouched.
                    readCustomEqBlocking(session)
                }
                session.eqOwnership = ownership
                saveEqProfile(session)
                onDone(sessionEqState(session, confirmed = true))
            }
        }
    }

    private fun sessionEqState(
        session: Session,
        confirmed: Boolean
    ): GalaxyBudsEqState = GalaxyBudsEqState(
        supported = true,
        connected = session.alive,
        bands = session.eqBands,
        // RECV omits flat Balanced; prepend it so index matches
        // Samsung preset order 0=Balanced..5=Treble boost.
        presetBands = if (session.eqPresetTable.isEmpty()) {
            emptyList()
        } else {
            listOf(List(9) { 0 }) + session.eqPresetTable
        },
        savedBands = session.eqSavedBands,
        preset = session.eqSavedPreset,
        enabled = session.eqSavedEnabled,
        ownership = session.eqOwnership,
        confirmed = confirmed,
        error = null
    )

    @Volatile private var appContext: Context? = null
    @Volatile private var findVolumeBefore: Int? = null
    @Volatile private var findVolumeToken = 0
    private var loadedPersisted = false

    fun ensureLoaded(context: Context) {
        Log.i(TAG, "Buds snapshot ensureLoaded loaded=$loadedPersisted cache=${cache.keys}")
        appContext = context.applicationContext
        if (loadedPersisted) return
        loadedPersisted = true
        val prefs = context.getSharedPreferences(
            "buds_snapshot", Context.MODE_PRIVATE
        )
        prefs.all.forEach { (address, value) ->
            val parts = (value as? String)?.split("|") ?: return@forEach
            if (parts.size < 6) return@forEach
            runCatching {
                cache[address] = GalaxyBudsSnapshot(
                    address = address,
                    model = GalaxyBudsModel.valueOf(parts[0]),
                    batteryLeft = parts[1].toIntOrNull(),
                    batteryRight = parts[2].toIntOrNull(),
                    batteryCase = parts[3].toIntOrNull(),
                    noiseMode = parts[4].takeIf { it.isNotEmpty() }
                        ?.let { GalaxyBudsNoiseMode.valueOf(it) },
                    readAtElapsedMs = parts[5].toLongOrNull() ?: 0L,
                    chargingLeft = parts.getOrNull(6)?.toBoolean() ?: false,
                    chargingRight = parts.getOrNull(7)?.toBoolean() ?: false,
                    chargingCase = parts.getOrNull(8)?.toBoolean() ?: false,
                    connectedLeft = parts.getOrNull(9)?.toBoolean()
                        ?: (parts[1].toIntOrNull() != null),
                    connectedRight = parts.getOrNull(10)?.toBoolean()
                        ?: (parts[2].toIntOrNull() != null),
                    connectedCase = parts.getOrNull(11)?.toBoolean()
                        ?: (parts[3].toIntOrNull() != null),
                    wearingLeft = parts.getOrNull(12)?.toBoolean() ?: false,
                    wearingRight = parts.getOrNull(13)?.toBoolean() ?: false,
                    inCaseLeft = parts.getOrNull(14)?.toBoolean() ?: false,
                    inCaseRight = parts.getOrNull(15)?.toBoolean() ?: false,
                    placementLeft = parts.getOrNull(16)?.toIntOrNull(),
                    placementRight = parts.getOrNull(17)?.toIntOrNull(),
                    // A persisted snapshot is never a live session.
                    sessionConnected = false,
                    detailKnown = parts.getOrNull(18)?.toBoolean() ?: false
                )
            }
        }
    }

    private fun persist(snapshot: GalaxyBudsSnapshot) {
        val context = appContext ?: return
        context.getSharedPreferences(
            "buds_snapshot", Context.MODE_PRIVATE
        ).edit().putString(
            snapshot.address,
            listOf(
                snapshot.model.name,
                snapshot.batteryLeft?.toString() ?: "",
                snapshot.batteryRight?.toString() ?: "",
                snapshot.batteryCase?.toString() ?: "",
                snapshot.noiseMode?.name ?: "",
                snapshot.readAtElapsedMs.toString(),
                snapshot.chargingLeft.toString(),
                snapshot.chargingRight.toString(),
                snapshot.chargingCase.toString(),
                snapshot.connectedLeft.toString(),
                snapshot.connectedRight.toString(),
                snapshot.connectedCase.toString(),
                snapshot.wearingLeft.toString(),
                snapshot.wearingRight.toString(),
                snapshot.inCaseLeft.toString(),
                snapshot.inCaseRight.toString(),
                snapshot.placementLeft?.toString() ?: "",
                snapshot.placementRight?.toString() ?: "",
                snapshot.detailKnown.toString()
            ).joinToString("|")
        ).apply()
    }

    fun cached(address: String): GalaxyBudsSnapshot? = cache[address]

    fun invalidate(address: String) {
        cache.remove(address)
    }

    /** Folds any cached Buds snapshot into the scanned device list. */
    /**
     * Round 173 (owner report): the Tắt/ANC buttons felt
     * delayed because the segment only moved after the SPP
     * command round-trip. Apply the tapped mode to the cached
     * snapshot immediately so the card responds on tap; the
     * command result then confirms or corrects it.
     */
    // Round 176: mode tapped but not yet confirmed by the
    // buds; the segment shows it in translucent loading blue
    // and only turns solid blue on confirmation.
    private val pendingModes = ConcurrentHashMap<String, GalaxyBudsNoiseMode>()

    fun pendingMode(address: String): GalaxyBudsNoiseMode? = pendingModes[address]

    // Round 177 (owner request): blue spreads gradually
    // across the tapped segment while waiting, and completes
    // the spread when the buds confirm. Fill step 0..3 maps
    // to 25/50/75/100 percent backgrounds.
    private val pendingFillSteps = ConcurrentHashMap<String, Int>()

    fun pendingFillStep(address: String): Int = pendingFillSteps[address] ?: 0

    fun setPendingFillStep(address: String, step: Int) {
        pendingFillSteps[address] = step
    }

    fun clearPendingMode(address: String) {
        pendingModes.remove(address)
        pendingFillSteps.remove(address)
    }

    fun applyOptimisticMode(address: String, mode: GalaxyBudsNoiseMode) {
        pendingModes[address] = mode
        pendingFillSteps[address] = 0
        cache.computeIfPresent(address) { _, snapshot ->
            snapshot.copy(noiseMode = mode)
        }
    }

    fun mergeInto(devices: List<ConnectedDeviceInfo>): List<ConnectedDeviceInfo> =
        devices.map { device ->
            val snapshot = cache[device.address]
                ?: cache.values.firstOrNull {
                    it.model == device.budsModel
                } ?: return@map device
            // Round 167 (owner report): putting the R earbud
            // away still showed R 0% and case 0% instead of
            // hiding them. Round 164 filtered 0 at parse time,
            // but a snapshot cached before that (or any future
            // 0 source) must never reach the pill either, so
            // the merge drops non-positive levels too.
            device.copy(
                // Round 189: passive BLE advertisement levels
                // override the SPP snapshot so percent stays
                // continuous without seizing the channel.
                // Round 190: a null snapshot level means that
                // earbud is in the case and must stay hidden;
                // the advertisement level must not resurrect it.
                // Round 193: in-case hiding stands until the
                // scan address set changes (case opened or
                // closed), which invalidates the snapshot in
                // the listener. A timed expiry made the pill
                // return while the case stayed closed.
                // Round 214: advertisement charging flag means
                // that earbud sits in the case; hide it passively
                // within seconds, no channel seizure, EQ intact.
                budsBatteryLeft =
                    if (snapshot.batteryLeft == null) null
                    else snapshot.batteryLeft?.takeIf { it > 0 },
                budsBatteryRight =
                    if (snapshot.batteryRight == null) null
                    else snapshot.batteryRight?.takeIf { it > 0 },
                // Round 215: both earbuds charging means the
                // case is closed; hide case percent and pill.
                // Round 272: one earbud charging in the open
                // case keeps its last SPP level (Round 270), so
                // both levels are non-null while the case must
                // still show. The SPP charging flags, not BLE,
                // decide: hide the case only when both earbuds
                // are worn (neither charging) or both are in
                // the closed case (both charging, levels null).
                budsBatteryCase =
                    if (snapshot.batteryLeft == null &&
                        snapshot.batteryRight == null
                    ) null
                    else if (snapshot.batteryLeft != null &&
                        snapshot.batteryRight != null &&
                        !snapshot.chargingLeft &&
                        !snapshot.chargingRight
                    ) null
                    else snapshot.batteryCase?.takeIf { it > 0 },
                // Round 197: advertisement mode byte proved
                // unreliable on device (segment stuck on ANC
                // after switching off), so the snapshot and
                // optimistic button state own the segment.
                budsNoiseMode = snapshot.noiseMode,
                budsChargingLeft = snapshot.chargingLeft,
                budsChargingRight = snapshot.chargingRight,
                budsChargingCase = snapshot.chargingCase,
                budsConnectedLeft = snapshot.connectedLeft,
                budsConnectedRight = snapshot.connectedRight,
                budsConnectedCase = snapshot.connectedCase,
                budsWearingLeft = snapshot.wearingLeft,
                budsWearingRight = snapshot.wearingRight,
                budsInCaseLeft = snapshot.inCaseLeft,
                budsInCaseRight = snapshot.inCaseRight,
                budsSessionConnected = snapshot.sessionConnected,
                budsDetailKnown = snapshot.detailKnown,
                budsEventAtElapsedMs = snapshot.readAtElapsedMs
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
        model: GalaxyBudsModel,
        force: Boolean = false,
        onDone: (GalaxyBudsSnapshot?) -> Unit = {}
    ) {
        // Round 277: a live session already receives every
        // status push; never reconnect for a snapshot. Starting
        // the session replaces the short read. Only when the
        // session recently gave up does the short fallback run.
        liveSession(address, model)?.let { session ->
            session.onSnapshot = onDone
            // A forced refresh (BLE charging/case change, scan
            // change) re-asks for status on the same socket:
            // no reconnect, no channel seizure. Round 288:
            // only a 250ms duplicate window remains; a real
            // BLE/ACL event is never held back for seconds.
            if (force) requestSessionStatus(session)
            return
        }
        if (ensureSession(context, address, model, onDone)) {
            return
        }
        // Round 174 (owner report): putting one earbud in the
        // case must update the card (hide that earbud, show
        // charging). The stack battery change is the trigger,
        // forced reads are throttled to one per 10s so the
        // customize apps are not churned.
        if (force) {
            val last = lastAttemptElapsedMs[address]
            if (last != null &&
                SystemClock.elapsedRealtime() - last < 10_000L
            ) {
                return
            }
        } else if (!isStale(context, address)) {
            return
        }
        if (!inFlight.add(address)) {
            return
        }
        val appContext = context.applicationContext
        executor.execute {
            val snapshot = runCatching {
                readSnapshotBlocking(appContext, address, model)
            }.onFailure { error ->
                Log.i(TAG, "Buds SPP snapshot failed for ${address.takeLast(5)}: ${error.message}")
            }.getOrNull()
            recordAttempt(address, snapshot)
            inFlight.remove(address)
            val result = snapshot ?: cache[address]
            if (result != null) publishSnapshot(result, "spp-fallback")
            onDone(result)
        }
    }

    /**
     * Sends one noise-mode command, then re-reads the status on the
     * same short-lived connection so the capsule reflects what the
     * buds actually applied. [onDone] runs on the SPP thread.
     */
    fun setNoiseModeAsync(
        context: Context,
        address: String,
        model: GalaxyBudsModel,
        mode: GalaxyBudsNoiseMode,
        onDone: (GalaxyBudsSnapshot?) -> Unit = {}
    ) {
        val targetAddress = resolveAddress(address, model)
        liveSession(address, model)?.let { session ->
            if (!inFlight.add(targetAddress)) {
                onDone(cache[targetAddress])
                return
            }
            executor.execute {
                val snapshot = runCatching {
                    setNoiseModeViaSession(session, mode)
                }.onFailure { error ->
                    Log.i(
                        TAG,
                        "Buds SPP session noise mode $mode failed " +
                            "for ${targetAddress.takeLast(5)}: ${error.message}"
                    )
                }.getOrNull()
                inFlight.remove(targetAddress)
                onDone(snapshot ?: cache[targetAddress])
            }
            return
        }
        if (!inFlight.add(targetAddress)) {
            onDone(cache[targetAddress])
            return
        }
        val appContext = context.applicationContext
        executor.execute {
            val snapshot = runCatching {
                setNoiseModeBlocking(appContext, targetAddress, model, mode)
            }.onFailure { error ->
                Log.i(
                    TAG,
                    "Buds SPP noise mode $mode failed " +
                        "for ${targetAddress.takeLast(5)}: ${error.message}"
                )
            }.getOrNull()
            recordAttempt(targetAddress, snapshot)
            inFlight.remove(targetAddress)
            onDone(snapshot ?: cache[targetAddress])
        }
    }

    private fun isStale(context: Context, address: String): Boolean {
        val lastAttempt = lastAttemptElapsedMs[address] ?: return true
        val screenOn = runCatching {
            (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)
                ?.isInteractive == true
        }.getOrDefault(false)
        val cooldown = if (lastAttemptSucceeded[address] == true) {
            if (screenOn) SCREEN_ON_SUCCESS_COOLDOWN_MS else SUCCESS_COOLDOWN_MS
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
            persist(snapshot)
        }
    }

    private fun readSnapshotBlocking(
        context: Context,
        address: String,
        model: GalaxyBudsModel
    ): GalaxyBudsSnapshot? {
        return withSocket(context, address, model) { socket ->
            sendManagerInfo(socket, model)
            val status = readUntil(socket, model, READ_TIMEOUT_MS) { message ->
                message.id == MSG_EXTENDED_STATUS_UPDATED ||
                    message.id == MSG_STATUS_UPDATED
            }
            status?.let { parseStatus(address, model, it, previous = cache[address]) }
        }
    }

    private fun setNoiseModeBlocking(
        context: Context,
        address: String,
        model: GalaxyBudsModel,
        mode: GalaxyBudsNoiseMode
    ): GalaxyBudsSnapshot? {
        return withSocket(context, address, model) { socket ->
            sendManagerInfo(socket, model)
            // Let the buds push their current status first so the
            // command lands on a settled manager session; a missing
            // status push is not fatal, the command still goes out.
            var latest = readUntil(socket, model, 1_500L) { message ->
                message.id == MSG_EXTENDED_STATUS_UPDATED ||
                    message.id == MSG_STATUS_UPDATED
            }?.let { parseStatus(address, model, it, previous = cache[address]) }

            val (commandId, commandPayload) = when (model.noiseCommand) {
                GalaxyBudsNoiseCommand.MODERN ->
                    MSG_NOISE_CONTROLS to byteArrayOf(mode.code.toByte())
                GalaxyBudsNoiseCommand.LEGACY_AMBIENT ->
                    MSG_SET_AMBIENT_MODE to byteArrayOf(
                        if (mode == GalaxyBudsNoiseMode.AMBIENT) 1 else 0
                    )
                GalaxyBudsNoiseCommand.LEGACY_ANC ->
                    MSG_SET_NOISE_REDUCTION to byteArrayOf(
                        if (mode == GalaxyBudsNoiseMode.ANC) 1 else 0
                    )
            }
            writeFrame(socket, model, commandId, commandPayload)
            Log.i(TAG, "Buds SPP noise command sent: model=$model mode=$mode")

            var deadline = SystemClock.elapsedRealtime() + COMMAND_TIMEOUT_MS
            while (SystemClock.elapsedRealtime() < deadline) {
                val remaining = deadline - SystemClock.elapsedRealtime()
                val message = readFrame(socket, model, remaining, readBuffer) ?: break
                when (message.id) {
                    MSG_EXTENDED_STATUS_UPDATED, MSG_STATUS_UPDATED -> {
                        latest = parseStatus(address, model, message, previous = latest)
                        if (latest?.noiseMode == mode) break
                    }
                    MSG_NOISE_CONTROLS_UPDATE -> {
                        val reported = GalaxyBudsNoiseMode.fromCode(
                            message.payload.firstOrNull()?.toInt()?.and(0xFF)
                        )
                        latest = (latest ?: cache[address])?.copy(
                            noiseMode = reported,
                            readAtElapsedMs = SystemClock.elapsedRealtime()
                        )
                        if (latest?.noiseMode == mode) break
                    }
                    MSG_AMBIENT_MODE_UPDATED -> {
                        val reported = if (message.payload.firstOrNull()?.toInt() == 1) {
                            GalaxyBudsNoiseMode.AMBIENT
                        } else {
                            GalaxyBudsNoiseMode.OFF
                        }
                        latest = (latest ?: cache[address])?.copy(
                            noiseMode = reported,
                            readAtElapsedMs = SystemClock.elapsedRealtime()
                        )
                        if (latest?.noiseMode == mode) break
                    }
                    MSG_NOISE_REDUCTION_MODE_UPDATE -> {
                        val reported = if (message.payload.firstOrNull()?.toInt() == 1) {
                            GalaxyBudsNoiseMode.ANC
                        } else {
                            GalaxyBudsNoiseMode.OFF
                        }
                        latest = (latest ?: cache[address])?.copy(
                            noiseMode = reported,
                            readAtElapsedMs = SystemClock.elapsedRealtime()
                        )
                        if (latest?.noiseMode == mode) break
                    }
                    MSG_ACKNOWLEDGEMENT -> {
                        // Round 178 (owner report): the segment
                        // turned solid blue while ANC never
                        // actually turned on. An ACK alone is not
                        // proof; keep waiting for a status push
                        // reporting the requested mode. On timeout
                        // the old mode stands and the segment
                        // reverts.
                        Log.i(TAG, "Buds SPP noise command ack, awaiting status")
                        latest = (latest ?: cache[address])?.copy(
                            noiseMode = mode
                        )
                        // Round 183: holding the channel the
                        // full wait churns Customize and desyncs
                        // the buttons. After ACK, give the
                        // confirming status 2s, then release.
                        deadline = minOf(
                            deadline,
                            SystemClock.elapsedRealtime() + 2_000L
                        )
                    }
                }
            }
            latest
        }
    }

    private fun parseStatus(
        address: String,
        model: GalaxyBudsModel,
        message: SppFrame,
        previous: GalaxyBudsSnapshot?
    ): GalaxyBudsSnapshot? {
        val payload = message.payload
        // Round 164 (owner request): a 0% level means that
        // earbud/case is not reporting (in the closed case or
        // disconnected), so it is hidden entirely instead of
        // shown as 0%; when it connects and reports a real
        // level again it reappears on the pill.
        fun level(index: Int): Int? =
            payload.getOrNull(index)?.toInt()?.and(0xFF)?.takeIf { it in 1..100 }
        fun byteAt(index: Int): Int? = payload.getOrNull(index)?.toInt()?.and(0xFF)
        // Round 160 (owner report): wearing one earbud, the pill
        // still showed the in-case earbud's percent. The status
        // payload carries WearingStatus (0 = none, 1 = L worn,
        // 16 = R worn, 17 = both) at [6] in extended status and
        // [5] in plain status; an earbud that is not worn is in
        // the case, so its level is hidden instead of shown as
        // if it were in use. Unknown wearing values keep both
        // levels (never hide on a guess).
        fun wornLevel(index: Int, wearing: Int?, isLeft: Boolean): Int? {
            // Round 175: extended status byte 6 is two placement
            // nibbles (GalaxyBudsClient decoder): high nibble =
            // left placement, low = right; 1 = wearing. So byte
            // 16 means LEFT worn, byte 1 means RIGHT worn — the
            // reverse of the legacy wear byte. Hide an earbud
            // only when exactly the other one is worn; both in
            // the open case keeps both levels.
            // Round 191: placement nibbles from device logs:
            // 1 = wearing, other values (2/3/4) = in case or
            // charging. Hide an earbud whose placement is not
            // wearing whenever the byte is known, including
            // both in the closed case (pill then disappears).
            val worn = if (wearing == null) true else {
                val placement = if (isLeft) wearing shr 4
                    else wearing and 0x0F
                placement == 1 || placement == 2
            }
            return if (worn) level(index) else null
        }
        val wearing = when (message.id) {
            MSG_EXTENDED_STATUS_UPDATED -> byteAt(6)
            MSG_STATUS_UPDATED -> byteAt(5)
            else -> null
        }
        // Round 169: charging status byte in extended status,
        // offset by model generation (GalaxyBudsClient decoder):
        // Buds2 [36], Buds2 Pro/Buds3 Pro [42],
        // Buds FE/Core/Buds3 FE/Buds4/Buds4 Pro [43]. Bits:
        // 0x10 left, 0x04 right, 0x01 case.
        // Round 269: Buds3 moves to [43] on device evidence.
        // Byte [42] was 0 in every logged Buds3 snapshot, while
        // [43] read 0x04 with only R in the case, 0x14 with both
        // earbuds in the closed case, and 0x01 while the case
        // itself was charging. Other models keep their offsets;
        // only Buds3 has device logs proving the shift.
        val chargingByte = if (message.id == MSG_EXTENDED_STATUS_UPDATED) {
            when (model) {
                GalaxyBudsModel.BUDS2 -> byteAt(36)
                GalaxyBudsModel.BUDS2_PRO,
                GalaxyBudsModel.BUDS3_PRO -> byteAt(42)
                GalaxyBudsModel.BUDS3,
                GalaxyBudsModel.BUDS_FE, GalaxyBudsModel.BUDS_CORE,
                GalaxyBudsModel.BUDS3_FE, GalaxyBudsModel.BUDS4,
                GalaxyBudsModel.BUDS4_PRO -> byteAt(43)
                else -> null
            }
        } else {
            null
        }
        val placeL = wearing?.let { it shr 4 }
        val placeR = wearing?.let { it and 0x0F }
        // Round 293: charging must agree with placement; a worn
        // earbud (1/2) cannot be charging in the case.
        val chargingLeft = (chargingByte?.let { it and 0x10 != 0 }
            ?: false) && placeL !in 1..2
        val chargingRight = (chargingByte?.let { it and 0x04 != 0 }
            ?: false) && placeR !in 1..2
        val chargingCase = chargingByte?.let { it and 0x01 != 0 } ?: false
        val snapshot = when (message.id) {
            MSG_EXTENDED_STATUS_UPDATED -> when (model) {
                // Original Buds: [2]=battery L, [3]=battery R,
                // [7]=ambient on/off; no case battery is reported.
                GalaxyBudsModel.BUDS -> {
                    if (payload.size < 8) return previous
                    GalaxyBudsSnapshot(
                        address = address,
                        model = model,
                        batteryLeft = wornLevel(2, wearing, isLeft = true) ?: if (chargingLeft && !chargingRight) level(2) ?: previous?.batteryLeft else null,
                        batteryRight = wornLevel(3, wearing, isLeft = false) ?: if (chargingRight && !chargingLeft) level(3) ?: previous?.batteryRight else null,
                        batteryCase = null,
                        noiseMode = if (byteAt(7) == 1) {
                            GalaxyBudsNoiseMode.AMBIENT
                        } else {
                            GalaxyBudsNoiseMode.OFF
                        },
                        readAtElapsedMs = SystemClock.elapsedRealtime(),
                        chargingLeft = chargingLeft,
                        chargingRight = chargingRight,
                        chargingCase = chargingCase
                    )
                }
                // Buds+: [2]=battery L, [3]=battery R, [7]=battery
                // case, [8]=ambient on/off.
                GalaxyBudsModel.BUDS_PLUS -> {
                    if (payload.size < 9) return previous
                    GalaxyBudsSnapshot(
                        address = address,
                        model = model,
                        batteryLeft = wornLevel(2, wearing, isLeft = true) ?: if (chargingLeft && !chargingRight) level(2) ?: previous?.batteryLeft else null,
                        batteryRight = wornLevel(3, wearing, isLeft = false) ?: if (chargingRight && !chargingLeft) level(3) ?: previous?.batteryRight else null,
                        batteryCase = level(7),
                        noiseMode = if (byteAt(8) == 1) {
                            GalaxyBudsNoiseMode.AMBIENT
                        } else {
                            GalaxyBudsNoiseMode.OFF
                        },
                        readAtElapsedMs = SystemClock.elapsedRealtime(),
                        chargingLeft = chargingLeft,
                        chargingRight = chargingRight,
                        chargingCase = chargingCase
                    )
                }
                // Buds Live: [12] is a plain ANC on/off flag.
                GalaxyBudsModel.BUDS_LIVE -> {
                    if (payload.size < 13) return previous
                    GalaxyBudsSnapshot(
                        address = address,
                        model = model,
                        batteryLeft = wornLevel(2, wearing, isLeft = true) ?: if (chargingLeft && !chargingRight) level(2) ?: previous?.batteryLeft else null,
                        batteryRight = wornLevel(3, wearing, isLeft = false) ?: if (chargingRight && !chargingLeft) level(3) ?: previous?.batteryRight else null,
                        batteryCase = level(7),
                        noiseMode = if (byteAt(12) == 1) {
                            GalaxyBudsNoiseMode.ANC
                        } else {
                            GalaxyBudsNoiseMode.OFF
                        },
                        readAtElapsedMs = SystemClock.elapsedRealtime(),
                        chargingLeft = chargingLeft,
                        chargingRight = chargingRight,
                        chargingCase = chargingCase
                    )
                }
                // Buds Pro and later: [2]=battery L, [3]=battery R,
                // [7]=battery case, [12]=noise control mode code.
                else -> {
                    if (payload.size < 13) return previous
                    GalaxyBudsSnapshot(
                        address = address,
                        model = model,
                        batteryLeft = wornLevel(2, wearing, isLeft = true) ?: if (chargingLeft && !chargingRight) level(2) ?: previous?.batteryLeft else null,
                        batteryRight = wornLevel(3, wearing, isLeft = false) ?: if (chargingRight && !chargingLeft) level(3) ?: previous?.batteryRight else null,
                        batteryCase = level(7),
                        noiseMode = GalaxyBudsNoiseMode.fromCode(byteAt(12)),
                        readAtElapsedMs = SystemClock.elapsedRealtime(),
                        chargingLeft = chargingLeft,
                        chargingRight = chargingRight,
                        chargingCase = chargingCase
                    )
                }
            }
            // Plain status: [1]=battery L, [2]=battery R,
            // [6]=battery case (absent on the original Buds); no
            // noise mode, keep the previous one.
            MSG_STATUS_UPDATED -> {
                if (payload.size < 3) return previous
                GalaxyBudsSnapshot(
                    address = address,
                    model = model,
                    batteryLeft = wornLevel(1, wearing, isLeft = true),
                    batteryRight = wornLevel(2, wearing, isLeft = false),
                    batteryCase = if (model.reportsCaseBattery) level(6) else null,
                    noiseMode = previous?.noiseMode,
                    readAtElapsedMs = SystemClock.elapsedRealtime(),
                    chargingLeft = (previous?.chargingLeft ?: false) &&
                        placeL !in 1..2,
                    chargingRight = (previous?.chargingRight ?: false) &&
                        placeR !in 1..2,
                    chargingCase = previous?.chargingCase ?: false
                )
            }
            else -> return previous
        }
        val placementLeft = wearing?.let { it shr 4 }
        val placementRight = wearing?.let { it and 0x0F }
        val rawLeft = when (message.id) {
            MSG_EXTENDED_STATUS_UPDATED -> level(2)
            MSG_STATUS_UPDATED -> level(1)
            else -> null
        }
        val rawRight = when (message.id) {
            MSG_EXTENDED_STATUS_UPDATED -> level(3)
            MSG_STATUS_UPDATED -> level(2)
            else -> null
        }
        val enriched = snapshot.copy(
            connectedLeft = rawLeft != null ||
                placementLeft?.let { it in 1..4 } == true || chargingLeft,
            connectedRight = rawRight != null ||
                placementRight?.let { it in 1..4 } == true || chargingRight,
            connectedCase = snapshot.batteryCase != null ||
                chargingCase || placementLeft?.let { it in 3..4 } == true ||
                placementRight?.let { it in 3..4 } == true,
            wearingLeft = placementLeft == 1 || placementLeft == 2,
            wearingRight = placementRight == 1 || placementRight == 2,
            inCaseLeft = placementLeft == 3 || placementLeft == 4 ||
                chargingLeft,
            inCaseRight = placementRight == 3 || placementRight == 4 ||
                chargingRight,
            placementLeft = placementLeft,
            placementRight = placementRight,
            sessionConnected = true,
            detailKnown = true,
            extRevision = if (
                message.id == MSG_EXTENDED_STATUS_UPDATED
            ) byteAt(0) else previous?.extRevision
        )
        Log.i(
            TAG,
            "Buds SPP snapshot ${address.takeLast(5)}: model=$model " +
                "L=${snapshot.batteryLeft} R=${snapshot.batteryRight} " +
                "case=${snapshot.batteryCase} mode=${snapshot.noiseMode} " +
                "wearing=$wearing chargingByte=$chargingByte " +
                "chgL=${snapshot.chargingLeft} chgR=${snapshot.chargingRight} " +
                "chgCase=${snapshot.chargingCase} " +
                "payloadSize=${message.payload.size} " +
                "tail=" + message.payload.drop(34)
                    .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        )
        return enriched
    }

    private data class SppFrame(val id: Int, val payload: ByteArray)

    private fun sendManagerInfo(socket: BluetoothSocket, model: GalaxyBudsModel) {
        // [1, clientType=Samsung, Android SDK] — the same hello the
        // official manager sends; some firmware only pushes the
        // extended status after it.
        writeFrame(
            socket,
            model,
            MSG_MANAGER_INFO,
            byteArrayOf(1, 1, Build.VERSION.SDK_INT.coerceAtMost(255).toByte())
        )
    }

    private fun writeFrame(
        socket: BluetoothSocket,
        model: GalaxyBudsModel,
        id: Int,
        payload: ByteArray
    ) {
        val size = 1 + payload.size + 2
        val crc = crc16(byteArrayOf(id.toByte()) + payload)
        val frame = ByteArray(1 + 2 + size + 1)
        if (model.legacyFrame) {
            // Original Buds: 0xFE | type(0=request) | size | ...
            frame[0] = LEGACY_SOM.toByte()
            frame[1] = 0
            frame[2] = (size and 0xFF).toByte()
        } else {
            frame[0] = SOM.toByte()
            frame[1] = (size and 0xFF).toByte()
            frame[2] = ((size shr 8) and 0xFF).toByte()
        }
        frame[3] = id.toByte()
        payload.copyInto(frame, destinationOffset = 4)
        frame[4 + payload.size] = (crc and 0xFF).toByte()
        frame[5 + payload.size] = ((crc shr 8) and 0xFF).toByte()
        frame[frame.lastIndex] =
            (if (model.legacyFrame) LEGACY_EOM else EOM).toByte()
        socket.outputStream.write(frame)
        socket.outputStream.flush()
    }

    /** Reads frames until [accept] matches or the deadline passes. */
    private fun readUntil(
        socket: BluetoothSocket,
        model: GalaxyBudsModel,
        timeoutMs: Long,
        accept: (SppFrame) -> Boolean
    ): SppFrame? {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (true) {
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining <= 0) return null
            val frame = readFrame(socket, model, remaining, readBuffer) ?: return null
            Log.i(TAG, "Buds SPP frame id=${frame.id} payload=${frame.payload.size}B")
            if (accept(frame)) return frame
        }
    }

    // Stream reassembly buffer, only touched on the SPP thread.
    private val readBuffer = mutableListOf<Byte>()

    /**
     * [timeoutMs] <= 0 blocks until a frame arrives or the
     * socket closes (persistent session reader). Each caller
     * owns its [buffer]; the session and the short fallback
     * never share reassembly state.
     */
    private fun readFrame(
        socket: BluetoothSocket,
        model: GalaxyBudsModel,
        timeoutMs: Long,
        buffer: MutableList<Byte>
    ): SppFrame? {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        val chunk = ByteArray(512)
        while (true) {
            extractFrame(model, buffer)?.let { return it }
            if (timeoutMs > 0 &&
                SystemClock.elapsedRealtime() >= deadline
            ) {
                return null
            }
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
                buffer.add(chunk[index])
            }
        }
    }

    private fun extractFrame(
        model: GalaxyBudsModel,
        readBuffer: MutableList<Byte>
    ): SppFrame? {
        val som = if (model.legacyFrame) LEGACY_SOM else SOM
        val eom = if (model.legacyFrame) LEGACY_EOM else EOM
        while (readBuffer.isNotEmpty() && readBuffer[0].toInt() and 0xFF != som) {
            readBuffer.removeAt(0)
        }
        if (readBuffer.size < 4) return null
        val size = if (model.legacyFrame) {
            // Legacy header: type byte, then the size byte.
            readBuffer[2].toInt() and 0xFF
        } else {
            val header = (readBuffer[1].toInt() and 0xFF) or
                ((readBuffer[2].toInt() and 0xFF) shl 8)
            header and 0x3FF
        }
        if (size < 3) {
            readBuffer.removeAt(0)
            return extractFrame(model, readBuffer)
        }
        val total = 1 + 2 + size + 1
        if (readBuffer.size < total) return null
        val raw = ByteArray(total) { readBuffer[it] }
        repeat(total) { readBuffer.removeAt(0) }
        if (raw[raw.lastIndex].toInt() and 0xFF != eom) {
            return extractFrame(model, readBuffer)
        }
        val id = raw[3].toInt() and 0xFF
        val payload = raw.copyOfRange(4, 4 + size - 3)
        val crcReceived = (raw[4 + payload.size].toInt() and 0xFF) or
            ((raw[5 + payload.size].toInt() and 0xFF) shl 8)
        if (crc16(byteArrayOf(id.toByte()) + payload) != crcReceived) {
            Log.i(TAG, "Buds SPP frame id=$id dropped: CRC mismatch")
            return extractFrame(model, readBuffer)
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

    /**
     * Connects one SPP socket, preferred method first (Round
     * 156/159). Shared by the persistent session and the short
     * fallback. Throws when every method is refused.
     */
    private fun connectSocket(
        context: Context,
        address: String,
        model: GalaxyBudsModel
    ): BluetoothSocket {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            throw IOException("BLUETOOTH_CONNECT not granted")
        }
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)
            ?.adapter
            ?: throw IOException("Bluetooth adapter unavailable")
        if (!adapter.isEnabled) throw IOException("Bluetooth disabled")
        val device = runCatching { adapter.getRemoteDevice(address) }.getOrNull()
            ?: throw IOException("Unknown Bluetooth address")
        runCatching { adapter.cancelDiscovery() }
        val sppUuid = UUID.fromString(model.sppUuid)
        val allFactories: List<Pair<String, () -> BluetoothSocket>> = listOf(
            "secure" to { device.createRfcommSocketToServiceRecord(sppUuid) },
            "insecure" to {
                device.createInsecureRfcommSocketToServiceRecord(sppUuid)
            }
        )
        val preferred = preferredSocketMethod[address]
        val socketFactories = if (preferred == null) {
            allFactories
        } else {
            allFactories.sortedByDescending { it.first == preferred }
        }
        var lastConnectError: Exception? = null
        for ((method, factory) in socketFactories) {
            val socket = runCatching(factory).getOrNull() ?: continue
            // Watchdog only around connect(), which blocks
            // without a timeout API.
            val watchdog = Thread {
                try {
                    Thread.sleep(CONNECT_TIMEOUT_MS)
                    runCatching { socket.close() }
                } catch (_: InterruptedException) {
                    // Connected in time.
                }
            }.apply { isDaemon = true; start() }
            try {
                socket.connect()
            } catch (error: IOException) {
                watchdog.interrupt()
                runCatching { socket.close() }
                lastConnectError = error
                Log.i(
                    TAG,
                    "Buds SPP $method connect refused for " +
                        "${address.takeLast(5)}: ${error.message}"
                )
                runCatching { Thread.sleep(500) }
                continue
            }
            watchdog.interrupt()
            preferredSocketMethod[address] = method
            Log.i(
                TAG,
                "Buds SPP connected to ${address.takeLast(5)} " +
                    "model=$model via $method"
            )
            return socket
        }
        throw lastConnectError
            ?: IOException("Buds SPP socket could not be created")
    }

    /** Short connect-read-disconnect fallback (pre-Round 277). */
    private fun <T> withSocket(
        context: Context,
        address: String,
        model: GalaxyBudsModel,
        block: (BluetoothSocket) -> T
    ): T? {
        readBuffer.clear()
        val socket = connectSocket(context, address, model)
        // Watchdog: stream reads block without a timeout API,
        // so close the socket if the short session overruns.
        val watchdog = Thread {
            try {
                Thread.sleep(READ_TIMEOUT_MS + COMMAND_TIMEOUT_MS)
                runCatching { socket.close() }
            } catch (_: InterruptedException) {
                // Session finished in time.
            }
        }.apply { isDaemon = true; start() }
        try {
            return block(socket)
        } finally {
            watchdog.interrupt()
            runCatching { socket.close() }
            Log.i(TAG, "Buds SPP disconnected from ${address.takeLast(5)}")
        }
    }
}
