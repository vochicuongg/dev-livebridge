package com.kakao.taxi.liveupdate

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.view.Choreographer
import android.view.KeyEvent
import android.os.Build
import android.os.Handler
import android.os.Looper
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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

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
    // Round 296: an explicit ACL/SPP disconnect. The pill hides
    // on sessionConnected=false + detailKnown, and this flag
    // covers a disconnect that lands before any SPP detail (and
    // while the scan still lists the pair). Never persisted: a
    // restored snapshot is provisional, not disconnected.
    val explicitDisconnect: Boolean = false,
    // Round 305: when the SPP session last dropped while the
    // pair stayed wanted (flap/restart at Connected). The pill
    // grace window runs from this moment, not from the last
    // status frame, which may be minutes old. Never persisted.
    val sessionLostAtElapsedMs: Long = 0L,
    // Round 304: lid closed over at least one in-case earbud,
    // proven by BLE advertisement silence + an unanswered SPP
    // probe, or by the LE-twin ACL drop while earbuds are in
    // the case. Hides case % at once; both earbuds inside also
    // hides the pill. A fresh SPP status frame (case reopened)
    // parses with this false again. Never persisted.
    val lidClosed: Boolean = false,
    // Round 296 REA fit/find state. Fit result msg 158 payload
    // [left, right], raw values: 1 = good, 2 = too noisy, any
    // other value = poor; -1 = no result. Find state is the
    // Kotlin state machine (start/stop/mute + 180s auto-stop).
    val fitResultLeft: Int = -1,
    val fitResultRight: Int = -1,
    val fitResultAtMs: Long = 0L,
    val findRinging: Boolean = false,
    val findMuteLeft: Boolean = false,
    val findMuteRight: Boolean = false,
    // Round 295 REA: extended-status payload[0] is a revision;
    // >=3 unlocks voice boost + loudness (msg 106 pair).
    val extRevision: Int? = null,
    // Round 579: Blade Lights sync (msg 142), null unknown.
    val bladeLightsOn: Boolean? = null,
    val gyroBiasPresent: Boolean? = null
) {
    fun eventSignature(): String = listOf(
        model.name, batteryLeft, batteryRight, batteryCase,
        noiseMode, chargingLeft, chargingRight, chargingCase,
        connectedLeft, connectedRight, connectedCase,
        wearingLeft, wearingRight, inCaseLeft, inCaseRight,
        placementLeft, placementRight, sessionConnected, detailKnown,
        explicitDisconnect, lidClosed, fitResultLeft, fitResultRight,
        fitResultAtMs, findRinging, findMuteLeft, findMuteRight,
        bladeLightsOn, gyroBiasPresent, extRevision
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

/**
 * Round 296: confirmation-gated noise-mode result. The segment
 * turns solid only on [Confirmed] (a status/noise frame reported
 * the requested mode); an ACK alone is [AckOnly] and never
 * mutates the cached mode, so the segment reverts on
 * AckOnly/Timeout/Failed. [Busy] means a queued tap was replaced
 * by a newer one before it ran.
 */
internal enum class GalaxyBudsNoiseResult {
    Confirmed, AckOnly, Timeout, Failed, Busy
}

internal data class GalaxyBudsNoiseOutcome(
    val snapshot: GalaxyBudsSnapshot?,
    val result: GalaxyBudsNoiseResult,
    val generation: Long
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
    private const val MSG_LOCK_TOUCHPAD = 144
    private const val MSG_SET_TOUCHPAD_OPTION = 146
    private const val MSG_FIND_MY_EARBUDS_START = 160
    // Round 296 REA: Buds3 find start is msg 166 with an empty
    // payload (ring-on-wearing), NOT 160. Stop is 161 empty;
    // inbound 161 is the earbud auto-stop. Mute is 162 [L, R];
    // inbound 163 is mute status [L, R]. Samsung never touches
    // phone volume for find, and ringing auto-stops at 180s.
    private const val MSG_FIND_MY_EARBUDS_START_BUDS3 = 166
    private const val MSG_FIND_MY_EARBUDS_STOP = 161
    private const val MSG_MUTE_EARBUD = 162
    private const val MSG_FIND_MUTE_STATUS = 163
    private const val FIND_AUTO_STOP_MS = 180_000L
    // Round 295 REA jellymgr 8.5.26070351 (Buds3 SM-R530):
    private const val MSG_VOICE_BOOST_PAIR = 106
    private const val MSG_ONE_EARBUD_NOISE = 111
    private const val MSG_VOICE_DETECT = 122
    private const val MSG_VOICE_DETECT_DURATION = 123
    private const val MSG_GAMING_MODE_REA = 133
    private const val MSG_SOUND_BALANCE = 143
    private const val MSG_FIT_TEST = 157
    // Round 296 REA: fit start/stop is 157 [1]/[0]; the result
    // arrives as msg 158 payload [left, right].
    private const val MSG_FIT_RESULT = 158
    private const val MSG_SEAMLESS_CONNECTION = 175
    private const val MSG_ADAPTIVE_EQ = 218
    private const val MSG_RESET_EARBUDS = 80
    // Round 579 REA (paran/gemstone/jelly/unite managers):
    private const val MSG_HOT_COMMAND = 100
    private const val MSG_BIXBY_KEYWORD = 102
    private const val MSG_SPATIAL_AUDIO = 124
    private const val MSG_CUSTOMIZE_SOUND = 130
    private const val MSG_LIGHTING_SYNC = 142
    private const val MSG_BIXBY_WAKE_UP = 151
    private const val MSG_BIXBY_LANGUAGE = 153
    private const val MSG_VOICE_WAKE_EVENT = 154
    private const val MSG_VOICE_NOTI_STATUS = 164
    private const val MSG_VOICE_NOTI_STOP = 165
    private const val MSG_SPATIAL_DATA = 194
    private const val MSG_SPATIAL_CONTROL = 195
    private const val MSG_NECK_DATA = 199
    private const val MSG_NECK_STRETCH = 201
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
    private val mainHandler = Handler(Looper.getMainLooper())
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
    private class Session(
        val address: String,
        val model: GalaxyBudsModel,
        // Round 597: UNKNOWN probe channel proven by SDP;
        // null for every known model (its own sppUuid/frame).
        val unknownProbeChannel:
            GalaxyBudsUnknownProbeChannel? = null
    ) {
        val sppUuid: String
            get() = unknownProbeChannel?.sppUuid ?: model.sppUuid
        val legacyFrame: Boolean
            get() = unknownProbeChannel?.legacyFrame
                ?: model.legacyFrame
        @Volatile var socket: BluetoothSocket? = null
        @Volatile var alive: Boolean = false
        @Volatile var wanted: Boolean = true
        @Volatile var failures: Int = 0
        @Volatile var onSnapshot: ((GalaxyBudsSnapshot?) -> Unit)? = null
        @Volatile var pendingMode: GalaxyBudsNoiseMode? = null
        @Volatile var pendingLatch: CountDownLatch? = null
        @Volatile var pendingAckAtElapsedMs: Long = 0L
        // Round 296: confirmation is generation-scoped, so a
        // frame matching an older tap cannot confirm a newer one.
        @Volatile var pendingGeneration: Long = 0L
        @Volatile var pendingConfirmed: Boolean = false
        // Round 306: mode committed on the noise-command ACK,
        // guarded briefly against stale status frames generated
        // before the buds applied it.
        @Volatile var ackConfirmedMode: GalaxyBudsNoiseMode? = null
        @Volatile var ackConfirmedUntilElapsedMs: Long = 0L
        // Round 384: at most one queued manager-info write
        // and one ACK-guard reconcile callback per session.
        // Repeated switches previously queued urgent status
        // writes and left one sleeping executor thread per
        // ACK for 5.2s; both are replaced/coalesced now.
        val statusRequestQueued = AtomicBoolean(false)
        @Volatile var ackReconcileRunnable: Runnable? = null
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
        @Volatile var eqProfileLoaded: Boolean = false
        @Volatile var eqLastWriteConfirmed: Boolean = false
    }

    private val sessions = ConcurrentHashMap<String, Session>()
    private val sessionGiveUpAtElapsedMs = ConcurrentHashMap<String, Long>()
    // Round 595: explicit Tùy chỉnh use lease.
    private val managerLeaseUntilElapsedMs =
        ConcurrentHashMap<String, Long>()

    fun markManagerLease(address: String, model: GalaxyBudsModel) {
        // Round 596/597: UNKNOWN lease is the explicit
        // read-only battery probe; caller proves the SPP
        // channel first.
        managerLeaseUntilElapsedMs[resolveAddress(address, model)] =
            SystemClock.elapsedRealtime() + 120_000L
    }
    // Round 396: pending ACL/scan disconnect confirmations.
    // A token is cancelled by a live SPP session/status frame
    // or fresh BLE advertisement; expiry alone confirms it.
    private val disconnectGraceTokens = ConcurrentHashMap<String, Long>()
    // Round 598: last detailed open-case entry per model.
    // Scan/profile composition flaps while lid opens even
    // though snapshot grace holds; surfaces need entry too.
    private val lastDetailedOpenCaseDevices =
        ConcurrentHashMap<GalaxyBudsModel, ConnectedDeviceInfo>()
    // Round 599: every address this model has been seen on
    // (classic/LE twins). Advertisements arrive on the LE
    // twin while the SPP snapshot keys the classic address,
    // so presence proof must accept either — but only
    // addresses already tied to this pair, never a global
    // advertisement from another pair nearby.
    private val knownAddressesByModel =
        ConcurrentHashMap<GalaxyBudsModel, MutableSet<String>>()
    private val disconnectGraceSequence = AtomicLong(0L)
    private val lastEventSignature = ConcurrentHashMap<String, String>()
    private val lastPublishAtElapsedMs = ConcurrentHashMap<String, Long>()
    private val eventListeners =
        ConcurrentHashMap.newKeySet<(GalaxyBudsSnapshot?) -> Unit>()
    // Round 623: Buds-home-only listeners, so a prefs-only
    // change (EQ selection) can refresh Tùy chỉnh without
    // waking the Now Bar fast path.
    private val homeEventListeners =
        ConcurrentHashMap.newKeySet<(GalaxyBudsSnapshot?) -> Unit>()
    private val lastWearingAny = ConcurrentHashMap<String, Boolean>()
    private val lastBleStatusRetryElapsedMs =
        ConcurrentHashMap<String, Long>()
    private val pausedByInEar = ConcurrentHashMap.newKeySet<String>()

    // Round 349: ETA discharge learning is gated on audio
    // really playing (music or a call). Sampling at snapshot
    // time alone would let a segment span a pause between
    // status frames, so a playback callback drops every
    // discharge anchor the moment audio goes inactive.
    private val audioCallbackRegistered = AtomicBoolean(false)
    private val audioPlaybackCallback =
        object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(
                configs: MutableList<AudioPlaybackConfiguration>
            ) {
                val context = appContext ?: return
                if (audioActive(context)) return
                cache.keys.forEach { address ->
                    runCatching {
                        GalaxyBudsBatteryHistory
                            .invalidateDischargeAnchors(
                                context, address
                            )
                    }
                }
            }
        }

    private fun audioActive(context: Context): Boolean {
        val audio = context.getSystemService(Context.AUDIO_SERVICE)
            as? AudioManager ?: return false
        return audio.isMusicActive ||
            audio.mode == AudioManager.MODE_IN_CALL ||
            audio.mode == AudioManager.MODE_IN_COMMUNICATION
    }

    private fun ensureAudioCallback(context: Context) {
        if (!audioCallbackRegistered.compareAndSet(false, true)) {
            return
        }
        val audio = context.getSystemService(Context.AUDIO_SERVICE)
            as? AudioManager
        if (audio == null) {
            audioCallbackRegistered.set(false)
            return
        }
        runCatching {
            audio.registerAudioPlaybackCallback(
                audioPlaybackCallback,
                Handler(Looper.getMainLooper())
            )
        }.onFailure {
            audioCallbackRegistered.set(false)
            Log.i(TAG, "Buds ETA audio callback failed: ${it.message}")
        }
    }

    // Round 290: in-ear detection. LiveBridge owns the session,
    // so it pauses media when both earbuds leave the ears and
    // resumes only if it was the one that paused.
    private fun applyInEarDetection(snapshot: GalaxyBudsSnapshot) {
        if (!snapshot.model.hasFeature(
                GalaxyBudsFeature.IN_EAR_DETECTION
            )
        ) return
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

    fun addHomeEventListener(
        listener: (GalaxyBudsSnapshot?) -> Unit
    ) {
        homeEventListeners.add(listener)
    }

    fun removeHomeEventListener(
        listener: (GalaxyBudsSnapshot?) -> Unit
    ) {
        homeEventListeners.remove(listener)
    }

    /**
     * Round 623: EQ selection lives in prefs, not in the
     * SPP snapshot signature, so applying a preset does
     * not by itself wake the Buds home listeners. Wake
     * them explicitly; the home map then carries the new
     * Bộ chỉnh âm subtitle (selected mode) at once.
     */
    fun notifyHomeListeners() {
        homeEventListeners.forEach { runCatching { it(null) } }
    }

    /**
     * Round 623: saved EQ selection for the home menu
     * subtitle, without needing a live session. Null
     * preset = never selected in LiveBridge; Dart must
     * not invent a mode then.
     */
    fun savedEqSelection(
        context: Context,
        model: GalaxyBudsModel
    ): Pair<Int?, Boolean> {
        ensureLoaded(context)
        val probe = Session("", model)
        loadEqProfile(probe)
        return probe.eqSavedPreset to probe.eqSavedEnabled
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
        session: Session? = null,
        forcePublish: Boolean = false
    ): Boolean {
        if (snapshot == null) {
            // Disconnect with no cached snapshot still stops
            // engines owned by that session's pair.
            if (session != null &&
                advancedOwnerKey ==
                advancedKey(session.address, session.model)
            ) {
                stopAdvancedEngines()
            }
            Log.i(TAG, "Buds event source=$source state=unknown")
            session?.onSnapshot?.invoke(null)
            eventListeners.forEach { runCatching { it(null) } }
            homeEventListeners.forEach { runCatching { it(null) } }
            return true
        }
        if (snapshot.sessionConnected && snapshot.detailKnown &&
            !snapshot.explicitDisconnect && !snapshot.lidClosed
        ) {
            cancelDisconnectGrace(snapshot.address)
        }
        val signature = snapshot.eventSignature()
        val now = SystemClock.elapsedRealtime()
        val previousSignature =
            lastEventSignature.put(snapshot.address, signature)
        // Round 599: identical signature never republishes,
        // even with forcePublish. Every surface field rides
        // the signature, so a forced identical publish (the
        // grace/BLE refresh, a session restart landing on the
        // same state) only reposted Now Bar through the fast
        // path and rebuilt Tùy chỉnh — visible flicker with
        // no state change. A cancelled pill is restored by
        // the listener poll/missing-capsule check and a late
        // Dart listener reads current state on attach.
        // Round 583: while the simulator is on, a real pair's
        // snapshots must not drive phone engines (in-ear
        // pause, neck, voice noti, spatial) behind the fake
        // UI. Turning simulation on shuts them down; turning
        // it off lets the next real snapshot restore them.
        if (!GalaxyBudsSimulator.enabled) {
            applyInEarDetection(snapshot)
            GalaxyBudsAdvanced.NeckEngine.onWearingChanged(
                snapshot.wearingLeft || snapshot.wearingRight
            )
            restoreAdvancedEngines(snapshot)
            // Round 613: 360 running is gate-driven;
            // wearing/connected changes must reach
            // ShtCore state even after restore ran once.
            // Round 615: pass extRevision (Live/Pro/Buds2
            // gate AUDIO_360 on it, so the bare check
            // never fed them state), and retry a restore
            // that the phone gate / unknown revision
            // blocked, throttled to once per 5 s.
            if (snapshot.model.hasFeature(
                    GalaxyBudsFeature.AUDIO_360,
                    snapshot.extRevision
                ) && prefBool(snapshot.model, "spatialAudio", false)
            ) {
                appContext?.let { ctx ->
                    val connectedNow =
                        snapshot.sessionConnected &&
                            snapshot.detailKnown &&
                            !snapshot.explicitDisconnect &&
                            !snapshot.lidClosed
                    val wearingNow = snapshot.wearingLeft ||
                        snapshot.wearingRight
                    val key = advancedKey(
                        snapshot.address, snapshot.model
                    )
                    val needsRetry = connectedNow &&
                        (GalaxyBudsAdvanced
                            .spatialNeedsConfigure() ||
                            spatialAssertedFor != key)
                    if (needsRetry &&
                        now - lastSpatialRetryMs >= 5_000L
                    ) {
                        lastSpatialRetryMs = now
                        val configured = GalaxyBudsAdvanced
                            .configureSpatial(
                                ctx, true,
                                prefBool(
                                    snapshot.model,
                                    "headTracking", false
                                ),
                                connected = true,
                                wearing = wearingNow,
                                address = snapshot.address
                            )
                        if (configured &&
                            spatialAssertedFor != key &&
                            sendFeatureCommand(
                                snapshot.address,
                                snapshot.model,
                                "spatialAudio", 1, 0, 0
                            )
                        ) {
                            spatialAssertedFor = key
                            if (prefBool(
                                    snapshot.model,
                                    "headTracking", false
                                )
                            ) {
                                startSensorSession(
                                    snapshot.address,
                                    snapshot.model
                                )
                            }
                            Log.i(
                                TAG,
                                "Buds 360 restore retry " +
                                    "asserted model=" +
                                    snapshot.model
                            )
                        }
                    } else {
                        GalaxyBudsAdvanced.updateSpatialState(
                            ctx, connectedNow, wearingNow,
                            snapshot.address
                        )
                    }
                }
            }
        }
        if (!GalaxyBudsDisconnectPolicy.shouldPublishSnapshot(
                previousSignature, signature, forcePublish
            )
        ) {
            return false
        }
        lastPublishAtElapsedMs[snapshot.address] = now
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
                "chg=${snapshot.chargingCase} mode=${snapshot.noiseMode} " +
                "fit=${snapshot.fitResultLeft}/${snapshot.fitResultRight} " +
                "find=${snapshot.findRinging} " +
                "mute=${snapshot.findMuteLeft}/${snapshot.findMuteRight}"
        )
        // Round 342: feed ETA history learning from live
        // detail only; restored/stale snapshots must never
        // teach it a rate.
        if (snapshot.detailKnown && snapshot.sessionConnected &&
            !snapshot.lidClosed && !snapshot.explicitDisconnect
        ) {
            appContext?.let { context ->
                ensureAudioCallback(context)
                runCatching {
                    GalaxyBudsBatteryHistory.record(
                        context, snapshot, audioActive(context)
                    )
                }
            }
        } else {
            // Round 347: no ETA learning segment may span a
            // disconnect / closed lid / lost session.
            runCatching {
                GalaxyBudsBatteryHistory.invalidateAnchors(
                    appContext, snapshot.address
                )
            }
        }
        if ((snapshot.inCaseLeft || snapshot.inCaseRight) &&
            !snapshot.lidClosed && !snapshot.explicitDisconnect
        ) {
            ensureCaseCloseWatchdog(snapshot.address)
        }
        session?.onSnapshot?.invoke(snapshot)
        eventListeners.forEach { runCatching { it(snapshot) } }
        homeEventListeners.forEach { runCatching { it(snapshot) } }
        return true
    }

    // Round 317: one physical pair can leave several cache
    // entries behind (LE/classic twins, persisted snapshots).
    // Every surface must resolve to the same entry: the live,
    // detailed, newest snapshot for the model. Picking the
    // first map entry let Galaxy Buds home read ANC from the
    // live entry while Now Bar read Off from a stale twin.
    private fun bestSnapshot(
        model: GalaxyBudsModel?,
        address: String? = null
    ): GalaxyBudsSnapshot? {
        val candidates = cache.values.filter {
            // UNKNOWN never borrows another pair's snapshot.
            model != null && it.model == model &&
                (model != GalaxyBudsModel.UNKNOWN ||
                    it.address == address)
        }
        if (candidates.isEmpty()) return address?.let { cache[it] }
        return candidates.maxWithOrNull(
            compareBy<GalaxyBudsSnapshot> { it.sessionConnected }
                .thenBy { it.detailKnown }
                .thenBy { !it.explicitDisconnect }
                .thenBy { it.address == address }
                .thenBy { it.readAtElapsedMs }
        )
    }

    private fun resolveAddress(address: String, model: GalaxyBudsModel): String {
        if (GalaxyBudsSimulator.isSimulated(address)) return address
        if (model == GalaxyBudsModel.UNKNOWN) return address
        // Round 355: a live session for this exact model is
        // the binding every surface must share. The LE/classic
        // twins carry different addresses, and resolving to a
        // snapshot twin with no session left EQ (and only EQ)
        // looking disconnected while home/Now Bar were fine.
        sessions[address]?.takeIf {
            it.alive && it.model == model
        }?.let { return it.address }
        sessions.values.firstOrNull {
            it.alive && it.model == model
        }?.let { return it.address }
        return bestSnapshot(model, address)?.address ?: address
    }

    fun hasLiveSession(): Boolean = sessions.values.any { it.alive }

    /**
     * Round 396/599: last snapshot is being held through a
     * flap. An open case whose own advertisement is fresh
     * is held with no total cap, past grace/sessionLost.
     */
    fun hasHeldSnapshot(
        address: String,
        model: GalaxyBudsModel?
    ): Boolean {
        val snapshot = bestSnapshot(model, address) ?: return false
        return disconnectGraceTokens.containsKey(snapshot.address) ||
            openCaseBleFresh(snapshot, address) ||
            (snapshotCanHold(snapshot) &&
                (snapshot.sessionConnected ||
                    (snapshot.sessionLostAtElapsedMs > 0L &&
                        SystemClock.elapsedRealtime() -
                            snapshot.sessionLostAtElapsedMs <
                            GalaxyBudsDisconnectPolicy.GRACE_MS)))
    }

    /** Cache/session address for a scan entry (LE twin safe). */
    fun resolvedAddress(address: String, model: GalaxyBudsModel): String =
        resolveAddress(address, model)

    fun extRevision(address: String?, model: GalaxyBudsModel?): Int? =
        if (address != null && model != null &&
            model != GalaxyBudsModel.UNKNOWN &&
            !GalaxyBudsSimulator.enabled
        ) {
            cache[resolveAddress(address, model)]?.extRevision
        } else {
            extRevision(model)
        }

    /** Round 295: extended-status revision for a model, if read. */
    fun extRevision(model: GalaxyBudsModel?): Int? =
        if (model == null || model == GalaxyBudsModel.UNKNOWN) {
            null
        } else if (GalaxyBudsSimulator.enabled &&
            GalaxyBudsSimulator.model == model
        ) {
            // Simulator: newest revision so every catalogued
            // per-model feature is testable.
            99
        } else {
            bestSnapshot(model)?.extRevision
        }

    /**
     * Round 286: Buds home refresh. Asks the live session for a
     * fresh status frame without replacing the listener's
     * onSnapshot callback, so Now Bar updates keep flowing.
     */
    fun requestStatus(address: String, model: GalaxyBudsModel) {
        if (GalaxyBudsSimulator.isSimulated(address)) return
        // Explicit Buds-home refresh: force bypasses the 250ms
        // duplicate window (Round 296 same-shape fix).
        liveSession(address, model)?.let {
            requestSessionStatus(it, force = true)
        }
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
        val aliveSessions = sessions.values.filter { it.alive }
        if (aliveSessions.isEmpty()) {
            // Round 296 BLE resumption trigger: advertisements
            // are back but no session is alive (it gave up, or
            // the pair reconnected). Clear the give-up window so
            // the listener sync that follows this callback
            // restarts the session at once instead of waiting
            // out the backoff.
            if (sessionGiveUpAtElapsedMs.isNotEmpty()) {
                Log.i(TAG, "Buds BLE resumption clears session give-up")
                sessionGiveUpAtElapsedMs.clear()
            }
            return
        }
        for (session in aliveSessions) {
            // Round 384: a noise switch already requests its
            // confirming status. BLE payload changes caused
            // by that same switch must not add urgent status
            // writes/retries competing with the command.
            if (pendingOverlay(session.address, session.model) != null) {
                continue
            }
            // Earbud dropped into open case: ask now, retry at
            // 150ms/600ms for placement settling. SPP remains
            // the only source of charging/% shown.
            // Round 385: BLE payload triggers can repeat
            // every 300ms. One retry chain per second is
            // enough; spawning a sleeping executor task and
            // three urgent status writes for every payload
            // kept SPP replies/log/publish work queued
            // beside later noise switches.
            val nowMs = SystemClock.elapsedRealtime()
            val lastRetry =
                lastBleStatusRetryElapsedMs[session.address] ?: 0L
            if (nowMs - lastRetry < 1_000L) continue
            lastBleStatusRetryElapsedMs[session.address] = nowMs
            requestSessionStatus(session, force = true, urgent = true)
            executor.execute {
                Thread.sleep(150L)
                if (session.alive &&
                    pendingOverlay(session.address, session.model) == null
                ) {
                    requestSessionStatus(
                        session, force = true, urgent = true
                    )
                }
                Thread.sleep(450L)
                if (session.alive &&
                    pendingOverlay(session.address, session.model) == null
                ) {
                    requestSessionStatus(
                        session, force = true, urgent = true
                    )
                }
            }
        }
    }

    // Round 304 (owner report): charging updates fast, but
    // closing the lid did not update Now Bar at once. Cause:
    // every fast path waits for a confirming SPP status frame,
    // and a closing lid sends none — advertisements stop, the
    // SPP socket and ACL only die on supervision timeout, and
    // the LE-twin ACL drop was ignored (Round 303 anti-flicker).
    // So the stale charging/case state sat until timeout.
    // Fix: while any earbud is in the case, watch BLE silence.
    // Round 599: only sustained silence of this pair's own
    // advertisements with no live SPP session is a closed
    // lid; fresh advertisements hold the open case with no
    // total cap. The
    // 1s in-case SPP probe also catches the one-worn case,
    // where the worn earbud keeps the session alive and the
    // in-case earbud vanishing from the status frame hides
    // case % in mergeInto. A reopened case proves itself with
    // a fresh status frame, which parses lidClosed=false.
    private val caseCloseWatchTokens = ConcurrentHashMap<String, Long>()
    private val caseCloseWatchSequence = AtomicLong(0L)

    private fun ensureCaseCloseWatchdog(address: String) {
        val token = caseCloseWatchSequence.incrementAndGet()
        if (caseCloseWatchTokens.putIfAbsent(address, token) != null) {
            return
        }
        executor.execute {
            var lastProbeAtMs = 0L
            var silenceProbeAtMs = 0L
            var silenceAdvAtMs = 0L
            try {
                while (caseCloseWatchTokens[address] == token) {
                    Thread.sleep(200L)
                    val snapshot = cache[address] ?: break
                    if (snapshot.lidClosed ||
                        snapshot.explicitDisconnect ||
                        (!snapshot.inCaseLeft && !snapshot.inCaseRight)
                    ) {
                        break
                    }
                    val nowMs = SystemClock.elapsedRealtime()
                    val session = sessions[address]
                        ?.takeIf { it.alive }
                    // In-case SPP probe: lid-close placement /
                    // charging changes reach Now Bar within 1s
                    // even when advertisements keep coming from
                    // a worn earbud. Own session, no churn.
                    if (session != null && nowMs - lastProbeAtMs >= 1_000L) {
                        lastProbeAtMs = nowMs
                        requestSessionStatus(
                            session, force = true, urgent = true
                        )
                    }
                    // Round 599: silence is measured on this
                    // pair's own addresses only. Another
                    // pair's advertisement neither holds nor
                    // closes this case, and sparse open-case
                    // advertisements must reach sustained
                    // silence before BLE may close anything.
                    val bleAgeMs =
                        bleAdvertisementAgeMs(snapshot, nowMs)
                    if (bleAgeMs != null && bleAgeMs < 1_000L) {
                        silenceProbeAtMs = 0L
                        silenceAdvAtMs = 0L
                        continue
                    }
                    // Never heard on a known address: silence
                    // runs from the session loss only. A
                    // provisional/restored snapshot has no
                    // proven open case to close.
                    val silenceMs = bleAgeMs ?: run {
                        val baseMs =
                            snapshot.sessionLostAtElapsedMs
                        if (baseMs > 0L) nowMs - baseMs else 0L
                    }
                    val silenceKeyMs = nowMs - silenceMs
                    if (silenceAdvAtMs != silenceKeyMs) {
                        silenceAdvAtMs = silenceKeyMs
                        silenceProbeAtMs = nowMs
                        Log.i(
                            TAG,
                            "Buds case-close watchdog: BLE silent " +
                                "${silenceMs}ms " +
                                "inCaseL=${snapshot.inCaseLeft} " +
                                "inCaseR=${snapshot.inCaseRight} " +
                                "wornL=${snapshot.wearingLeft} " +
                                "wornR=${snapshot.wearingRight}, probing SPP"
                        )
                        if (session != null) {
                            requestSessionStatus(
                                session, force = true, urgent = true
                            )
                        }
                        continue
                    }
                    if (nowMs - silenceProbeAtMs < 300L) continue
                    // Round 325/599: BLE silence alone is not
                    // a closed lid while SPP is alive (its
                    // placement frame is authoritative), and
                    // short silence is not sustained silence.
                    // Only a dead session plus the full
                    // silence window may close the case; a
                    // fresh advertisement above resets it, so
                    // an open lid is held indefinitely.
                    if (snapshot.detailKnown &&
                        GalaxyBudsChargingPolicy.shouldMarkCaseClosed(
                            sessionAlive = session != null,
                            bleSilenceMs = silenceMs
                        )
                    ) {
                        markCaseClosed(address, "ble-silence")
                        break
                    }
                }
            } finally {
                caseCloseWatchTokens.remove(address, token)
                // A publish that raced this exit could not start
                // a watchdog (token still present); restart if
                // an earbud is still in the open case.
                val snapshot = cache[address]
                if (snapshot != null && !snapshot.lidClosed &&
                    !snapshot.explicitDisconnect &&
                    (snapshot.inCaseLeft || snapshot.inCaseRight)
                ) {
                    ensureCaseCloseWatchdog(address)
                }
            }
        }
    }

    /**
     * Round 304: lid closed over the in-case earbud(s). Case %
     * and the in-case charging bolt hide now; a worn earbud
     * keeps its pill, both inside hides the pill entirely.
     * Noise mode is preserved untouched (ANC sync), and the
     * session is left alone so a reopened case restores from
     * its next status frame.
     */
    private fun markCaseClosed(address: String, source: String) {
        val current = cache[address] ?: return
        if (current.lidClosed) return
        val wearingAny = current.wearingLeft || current.wearingRight
        val closed = current.copy(
            batteryLeft = if (current.wearingLeft) {
                current.batteryLeft
            } else {
                null
            },
            batteryRight = if (current.wearingRight) {
                current.batteryRight
            } else {
                null
            },
            chargingLeft = current.chargingLeft && current.wearingLeft,
            chargingRight = current.chargingRight && current.wearingRight,
            chargingCase = false,
            connectedLeft = current.connectedLeft && current.wearingLeft,
            connectedRight = current.connectedRight && current.wearingRight,
            connectedCase = false,
            lidClosed = true,
            sessionConnected = wearingAny &&
                (sessions[address]?.alive == true),
            detailKnown = true,
            explicitDisconnect = !wearingAny,
            findRinging = false,
            readAtElapsedMs = SystemClock.elapsedRealtime()
        )
        cache[address] = closed
        Log.i(
            TAG,
            "Buds case closed source=$source " +
                "addr=${address.takeLast(5)} wearingAny=$wearingAny"
        )
        publishSnapshot(
            closed, "case-closed-$source",
            sessions[address], forcePublish = true
        )
    }

    // Round 296 REA: Samsung never touches phone volume for
    // find-my-earbuds, so the Round 293 volume ramp/restore is
    // removed. Find is a Kotlin state machine on the snapshot:
    // start (Buds3 msg 166 empty / other models 160 empty),
    // stop 161 empty, mute 162 [L, R], inbound 161 earbud
    // auto-stop, inbound 163 mute status [L, R], and a 180s
    // auto-stop timer mirroring Samsung.
    // Round 331: while a fit test measurement runs (msg 157
    // [1] written, msg 158 not yet in), the SPP channel must
    // stay quiet. Samsung sends nothing else during checking;
    // LiveBridge used to fire manager-info status requests
    // right after 157 and on every BLE advertisement /
    // unknown frame, poking the buds mid-measurement, and
    // each status reply rebuilt Dart state where one flickered
    // wearing=false cancelled the test. Owner report: Start,
    // checking progress, then nothing. Status requests are
    // suppressed until the result, a stop, or 12 s pass.
    private val fitActiveUntilElapsedMs =
        ConcurrentHashMap<String, Long>()

    // Round 332 diagnostics/retry state: ACK proves firmware
    // accepted msg 157; no ACK + no msg 158 means it ignored
    // the start (wrong prerequisite/session), not a UI issue.
    private val fitAckAtElapsedMs = ConcurrentHashMap<String, Long>()
    private val fitRestoreMode =
        ConcurrentHashMap<String, GalaxyBudsNoiseMode>()
    private val fitTokens = ConcurrentHashMap<String, Long>()
    private val fitTokenSequence = AtomicLong(0L)

    private fun fitTestActive(address: String): Boolean {
        val until = fitActiveUntilElapsedMs[address] ?: return false
        if (SystemClock.elapsedRealtime() < until) return true
        fitActiveUntilElapsedMs.remove(address, until)
        return false
    }

    private val findTokens = ConcurrentHashMap<String, Long>()
    private val findTokenSequence = AtomicLong(0L)

    /**
     * Applies a fit/find state transition to the cached snapshot
     * (creating a minimal live one if no status frame has landed
     * yet, so the event still reaches Dart) and publishes it
     * forced: a fit result or ringing change must never be eaten
     * by the publish debounce.
     */
    private fun updateFeatureState(
        session: Session,
        source: String,
        transform: (GalaxyBudsSnapshot) -> GalaxyBudsSnapshot
    ) {
        val base = cache[session.address] ?: GalaxyBudsSnapshot(
            address = session.address,
            model = session.model,
            batteryLeft = null,
            batteryRight = null,
            batteryCase = null,
            noiseMode = null,
            readAtElapsedMs = SystemClock.elapsedRealtime(),
            sessionConnected = true,
            detailKnown = false
        )
        val updated = transform(base).copy(
            sessionConnected = true,
            explicitDisconnect = false,
            readAtElapsedMs = SystemClock.elapsedRealtime()
        )
        cache[session.address] = updated
        publishSnapshot(updated, source, session, forcePublish = true)
    }

    private fun cancelFindTimer(address: String) {
        findTokens.remove(address)
    }

    private fun scheduleFindAutoStop(session: Session) {
        val token = findTokenSequence.incrementAndGet()
        findTokens[session.address] = token
        executor.execute {
            runCatching { Thread.sleep(FIND_AUTO_STOP_MS) }
            // A newer start/stop/disconnect supersedes this timer.
            if (findTokens[session.address] != token) return@execute
            findTokens.remove(session.address, token)
            if (cache[session.address]?.findRinging != true) {
                return@execute
            }
            Log.i(TAG, "Buds find auto-stop after 180s")
            val socket = session.socket
            if (session.alive && socket != null) {
                runCatching {
                    synchronized(session.writeLock) {
                        writeFrame(
                            socket, session.model,
                            MSG_FIND_MY_EARBUDS_STOP, ByteArray(0)
                        )
                    }
                }.onFailure {
                    Log.i(TAG, "Buds find auto-stop write failed: ${it.message}")
                }
            }
            updateFeatureState(session, "find-auto-stop") {
                it.copy(findRinging = false)
            }
        }
    }


    private fun noiseFrame(
        model: GalaxyBudsModel, mode: GalaxyBudsNoiseMode
    ): Pair<Int, ByteArray> = when (model.noiseCommand) {
        GalaxyBudsNoiseCommand.MODERN ->
            MSG_NOISE_CONTROLS to byteArrayOf(mode.code.toByte())
        GalaxyBudsNoiseCommand.LEGACY_AMBIENT ->
            MSG_SET_AMBIENT_MODE to byteArrayOf(
                if (mode == GalaxyBudsNoiseMode.AMBIENT) 1 else 0)
        GalaxyBudsNoiseCommand.LEGACY_ANC ->
            MSG_SET_NOISE_REDUCTION to byteArrayOf(
                if (mode == GalaxyBudsNoiseMode.ANC) 1 else 0)
    }

    private fun writeNoiseModeQuiet(
        session: Session, mode: GalaxyBudsNoiseMode, why: String
    ): Boolean {
        val socket = session.socket ?: return false
        return runCatching {
            val (id, payload) = noiseFrame(session.model, mode)
            synchronized(session.writeLock) {
                writeFrame(socket, session.model, id, payload)
            }
            cache[session.address]?.let { current ->
                val updated = current.copy(noiseMode = mode)
                cache[session.address] = updated
                publishSnapshot(updated, why, session,
                    forcePublish = true)
            }
            Log.i(TAG, "Buds fit noise mode=$mode why=$why")
            true
        }.onFailure {
            Log.i(TAG, "Buds fit noise write failed mode=$mode: ${it.message}")
        }.getOrDefault(false)
    }

    private fun restoreFitNoiseMode(session: Session, why: String) {
        val restore = fitRestoreMode.remove(session.address) ?: return
        if (restore != GalaxyBudsNoiseMode.ANC) {
            writeNoiseModeQuiet(session, restore, why)
        }
    }

    // Round 332 REA re-check: jellymgr FitTestActivity.V sends
    // exactly f8.L(-99, 1) = msg 157 payload [1], no header
    // flag, no ANC/audio-route setup in the activity; U()
    // requires both worn flags and e0() only blocks calls.
    // Owner device still hears nothing, so the remaining
    // prerequisites are firmware-side: ANC state and a quiet
    // channel. Force ANC temporarily (restored on stop /
    // result-stop / watchdog), let it settle 450 ms, then
    // send 157; resend once if neither ACK nor result lands.
    private fun startFitTest(session: Session): Boolean {
        if (!session.alive || session.socket == null) {
            Log.i(TAG, "Buds fit test start refused: no live session " +
                "alive=${session.alive} socket=${session.socket != null}")
            return false
        }
        val token = fitTokenSequence.incrementAndGet()
        fitTokens[session.address] = token
        fitAckAtElapsedMs.remove(session.address)
        fitActiveUntilElapsedMs[session.address] =
            SystemClock.elapsedRealtime() + 12_000L
        val snap = cache[session.address]
        Log.i(TAG, "Buds fit test start queued token=$token " +
            "model=${session.model} mode=${snap?.noiseMode} " +
            "wornL=${snap?.wearingLeft} wornR=${snap?.wearingRight} " +
            "placeL=${snap?.placementLeft} placeR=${snap?.placementRight} " +
            "detail=${snap?.detailKnown} session=${snap?.sessionConnected} " +
            "battL=${snap?.batteryLeft} battR=${snap?.batteryRight}")
        updateFeatureState(session, "fit-start") {
            it.copy(fitResultLeft = -1, fitResultRight = -1,
                fitResultAtMs = 0L)
        }
        executor.execute {
            runCatching {
                val current = cache[session.address]
                if (GalaxyBudsNoiseMode.ANC in session.model.noiseModes &&
                    current?.noiseMode != GalaxyBudsNoiseMode.ANC
                ) {
                    fitRestoreMode[session.address] =
                        current?.noiseMode ?: GalaxyBudsNoiseMode.OFF
                    writeNoiseModeQuiet(session,
                        GalaxyBudsNoiseMode.ANC, "fit-anc-on")
                    Thread.sleep(450L)
                }
                if (fitTokens[session.address] != token ||
                    !fitTestActive(session.address)) return@runCatching
                val socket = session.socket ?: return@runCatching
                synchronized(session.writeLock) {
                    writeFrame(socket, session.model, MSG_FIT_TEST,
                        byteArrayOf(1))
                }
                Log.i(TAG, "Buds fit test start written token=$token " +
                    "msg=$MSG_FIT_TEST payload=1 mode=" +
                    "${cache[session.address]?.noiseMode}")
            }.onFailure {
                Log.i(TAG, "Buds fit test start failed: ${it.message}")
            }
        }
        executor.execute {
            runCatching { Thread.sleep(2_800L) }
            if (fitTokens[session.address] == token &&
                fitTestActive(session.address) &&
                (fitAckAtElapsedMs[session.address] ?: 0L) == 0L
            ) {
                val socket = session.socket
                if (socket != null && session.alive) {
                    runCatching {
                        synchronized(session.writeLock) {
                            writeFrame(socket, session.model,
                                MSG_FIT_TEST, byteArrayOf(1))
                        }
                        Log.i(TAG, "Buds fit test start resent token=$token " +
                            "no ack/result in 2800ms")
                    }.onFailure {
                        Log.i(TAG, "Buds fit test resend failed: ${it.message}")
                    }
                }
            }
        }
        executor.execute {
            runCatching { Thread.sleep(12_000L) }
            if (fitTokens[session.address] == token &&
                fitTestActive(session.address)
            ) {
                Log.i(TAG, "Buds fit test watchdog timeout token=$token " +
                    "ackAt=${fitAckAtElapsedMs[session.address]}")
                fitActiveUntilElapsedMs.remove(session.address)
                restoreFitNoiseMode(session, "fit-timeout-restore")
            }
        }
        return true
    }

    private fun stopFitTest(session: Session): Boolean {
        val socket = session.socket ?: return false
        fitTokens.remove(session.address)
        val wasActive = fitTestActive(session.address)
        fitActiveUntilElapsedMs.remove(session.address)
        val sent = runCatching {
            synchronized(session.writeLock) {
                writeFrame(socket, session.model, MSG_FIT_TEST,
                    byteArrayOf(0))
            }
            Log.i(TAG, "Buds fit test stop written wasActive=$wasActive " +
                "ackAt=${fitAckAtElapsedMs[session.address]}")
            true
        }.onFailure {
            Log.i(TAG, "Buds fit test stop failed: ${it.message}")
        }.getOrDefault(false)
        restoreFitNoiseMode(session, "fit-stop-restore")
        return sent
    }

    private fun featurePrefs() = appContext?.getSharedPreferences(
        "buds_feature_settings", Context.MODE_PRIVATE
    )

    private fun prefBool(
        model: GalaxyBudsModel, key: String, fallback: Boolean
    ): Boolean = featurePrefs()?.getBoolean(
        model.name + "_" + key, fallback
    ) ?: fallback

    private fun prefInt(
        model: GalaxyBudsModel, key: String, fallback: Int
    ): Int = featurePrefs()?.getInt(
        model.name + "_" + key, fallback
    ) ?: fallback

    @Volatile private var advancedRestoredFor: String? = null
    // Pair that currently owns the phone engines, set by
    // restore and by feature commands alike, so disconnect
    // shutdown works even when restore never ran.
    @Volatile private var advancedOwnerKey: String? = null
    // Round 615: pair whose buds-side msg 124 spatial-on
    // we have actually written this connection, plus the
    // last restore-retry time. Restore runs once, so a
    // phone-gate refusal or an unknown ext revision at
    // that moment must retry (throttled) from snapshots
    // instead of leaving 360 dead until reconnect.
    @Volatile private var spatialAssertedFor: String? = null
    @Volatile private var lastSpatialRetryMs = 0L

    private fun advancedKey(address: String, model: GalaxyBudsModel) =
        address + "|" + model.name

    /** Disconnect/simulator: stop every phone engine. */
    fun stopAdvancedEngines(context: Context? = appContext) {
        val ctx = context ?: return
        advancedRestoredFor = null
        advancedOwnerKey = null
        spatialAssertedFor = null
        GalaxyBudsAdvanced.VoiceNoti.shutdown(ctx)
        GalaxyBudsAdvanced.NeckEngine.shutdown(ctx)
        GalaxyBudsAdvanced.shutdownSpatial(ctx)
        sensorAliveFor?.let { address ->
            val model = sessions[address]?.model
                ?: cache[address]?.model
            if (model != null) stopSensorSession(address, model)
        }
        sensorAliveFor = null
        sensorSessionRef = null
        Log.i(TAG, "Buds advanced engines stopped")
    }

    /** Simulator toggled: real engines never leak into sim. */
    fun onSimulatorToggled(context: Context, enabled: Boolean) {
        appContext = context.applicationContext
        stopAdvancedEngines(context)
        Log.i(TAG, "Buds simulator toggled enabled=$enabled engines stopped")
    }

    private fun prefPresent(model: GalaxyBudsModel, key: String): Boolean =
        featurePrefs()?.contains(model.name + "_" + key) == true

    /**
     * Round 583: reapply explicitly persisted feature
     * settings once per connection. A toggle made with no
     * live session is persisted as desired state (with UI
     * feedback); without this, reconnect never applied it
     * and the switch silently reverted. Only keys the user
     * actually set are sent, so Samsung-side changes for
     * never-touched settings are not overwritten.
     */
    private fun reapplyPersistedFeatureSettings(
        snapshot: GalaxyBudsSnapshot
    ) {
        val m = snapshot.model
        val address = snapshot.address
        fun send(command: String, value: Int = 0, left: Int = 0, right: Int = 0) {
            sendFeatureCommand(address, m, command, value, left, right)
        }
        fun boolCmd(key: String, command: String, fallback: Boolean) {
            if (prefPresent(m, key)) {
                send(command, if (prefBool(m, key, fallback)) 1 else 0)
            }
        }
        fun intCmd(key: String, command: String, fallback: Int) {
            if (prefPresent(m, key)) {
                send(command, prefInt(m, key, fallback))
            }
        }
        if (m.hasFeature(GalaxyBudsFeature.TOUCH_LOCK)) {
            boolCmd("touchLocked", "touchLock", false)
        } else if (
            GalaxyBudsCommandPolicy.needsStaleTouchLockMigration(
                m, prefPresent(m, "touchLocked")
            )
        ) {
            // Round 614: pinch models have no official touch
            // lock (Round 613), but a stale touchLocked pref
            // from an older build may have left master=0 on
            // the buds with no lock row left to undo it.
            // Resend the full touch-options payload through
            // mediaControls (master forced to 1, media/call
            // fields from their own persisted switches), and
            // delete the stale pref only after that send
            // lands; a failed send keeps it so the next
            // connection retries the migration.
            val sent = sendFeatureCommand(
                address, m, "mediaControls",
                if (prefBool(m, "mediaControls", true)) 1 else 0,
                0, 0
            )
            if (sent) {
                featurePrefs()?.edit()
                    ?.remove(m.name + "_touchLocked")?.apply()
                Log.i(TAG, "Buds stale touchLocked migrated " +
                    "model=$m master=1 pref removed")
            } else {
                Log.i(TAG, "Buds stale touchLocked migration " +
                    "deferred model=$m send failed, pref kept")
            }
        }
        boolCmd("mediaControls", "mediaControls", true)
        boolCmd("callPinch", "callPinch", true)
        boolCmd("callPinchHold", "callPinchHold", true)
        if (prefPresent(m, "touchHoldLeft") ||
            prefPresent(m, "touchHoldRight")
        ) {
            send(
                "touchHold",
                left = prefInt(m, "touchHoldLeft", 2),
                right = prefInt(m, "touchHoldRight", 2)
            )
        }
        boolCmd("gaming", "gaming", false)
        boolCmd("voiceDetect", "voiceDetect", false)
        intCmd("voiceDetectDuration", "voiceDetectDuration", 1)
        boolCmd("adaptiveEq", "adaptiveEq", false)
        intCmd("soundBalance", "soundBalance", 16)
        boolCmd("oneEarNoise", "oneEarNoise", false)
        if (prefPresent(m, "voiceBoost") ||
            prefPresent(m, "loudnessNormalization")
        ) {
            send(
                "voiceBoostPair",
                left = if (prefBool(m, "voiceBoost", false)) 1 else 0,
                right = if (
                    prefBool(m, "loudnessNormalization", false)
                ) 1 else 0
            )
        }
        boolCmd("seamless", "seamless", false)
        intCmd("bladeLightStyle", "bladeLightStyle", 1)
        if (prefPresent(m, "hearingAmbient") ||
            prefPresent(m, "hearingLeft") ||
            prefPresent(m, "hearingRight")
        ) {
            send(
                "hearingAmbient",
                if (prefBool(m, "hearingAmbient", false)) 1 else 0
            )
        }
        boolCmd("hearingBoost", "hearingBoost", false)
        intCmd("hearingNoiseReduction", "hearingNoiseReduction", 7)
        // Spatial/head/neck/voice-noti engines are restored
        // by restoreAdvancedEngines itself below.
        boolCmd("bixbyWakeUp", "bixbyWakeUp", false)
        intCmd("bixbyLanguage", "bixbyLanguage", 0)
        intCmd("bixbyKeyword", "bixbyKeyword", 0)
        boolCmd("hotCommand", "hotCommand", false)
        intCmd("hotCommandLanguage", "hotCommandLanguage", 0)
    }

    /** Re-arm phone engines from persisted per-model prefs. */
    private fun restoreAdvancedEngines(snapshot: GalaxyBudsSnapshot) {
        if (snapshot.model == GalaxyBudsModel.UNKNOWN) return
        val context = appContext ?: return
        if (GalaxyBudsSimulator.enabled) return
        val key = advancedKey(snapshot.address, snapshot.model)
        if (!snapshot.sessionConnected || !snapshot.detailKnown ||
            snapshot.explicitDisconnect || snapshot.lidClosed
        ) {
            // Round 583: disconnect turns VoiceNoti, neck,
            // spatial and the sensor session off, whoever
            // turned them on. The old branch only stopped
            // spatial+sensor and only after a restore.
            if (advancedOwnerKey == key ||
                advancedRestoredFor == key
            ) {
                stopAdvancedEngines(context)
            }
            return
        }
        if (advancedRestoredFor == key) return
        advancedRestoredFor = key
        advancedOwnerKey = key
        val m = snapshot.model
        GalaxyBudsAdvanced.VoiceNoti.statusSink = { speaking ->
            sendVoiceNotiStatus(snapshot.address, m, speaking)
        }
        GalaxyBudsAdvanced.VoiceNoti.configure(
            context,
            prefBool(m, "voiceNotifications", false),
            prefBool(m, "voiceNotiIgnoreScreen", false)
        )
        val neckOn = prefBool(m, "neckStretch", false)
        GalaxyBudsAdvanced.NeckEngine.setEnabled(
            context, neckOn, prefInt(m, "neckInterval", 20), m
        )
        val spatialDesired = prefBool(m, "spatialAudio", false)
        // Round 615: catalog + ext-revision gate, exactly
        // like a live command. A stale pref on a model /
        // revision without AUDIO_360 must not start the
        // phone engine while msg 124 is refused.
        val spatialOn = spatialDesired && m.hasFeature(
            GalaxyBudsFeature.AUDIO_360, snapshot.extRevision
        )
        if (spatialOn) {
            val head = prefBool(m, "headTracking", false)
            // Re-assert buds-side msg 124 on every reconnect;
            // phone prefs alone do not prove buds state.
            if (sendFeatureCommand(
                    snapshot.address, m, "spatialAudio", 1, 0, 0
                )
            ) {
                spatialAssertedFor = key
            }
            val configured = GalaxyBudsAdvanced.configureSpatial(
                context, true, head,
                connected = true,
                wearing = snapshot.wearingLeft ||
                    snapshot.wearingRight,
                address = snapshot.address
            )
            if (!configured) {
                // Snapshot retry takes over after 5 s;
                // restore itself runs only once.
                lastSpatialRetryMs =
                    SystemClock.elapsedRealtime()
                Log.i(
                    TAG,
                    "Buds 360 restore configure refused " +
                        "model=$m; snapshot retry armed"
                )
            }
        } else {
            spatialAssertedFor = null
            if (spatialDesired) {
                Log.i(
                    TAG,
                    "Buds 360 restore skipped model=$m " +
                        "extRevision=${snapshot.extRevision} " +
                        "feature not allowed"
                )
            } else if (prefPresent(m, "spatialAudio") &&
                m.hasFeature(
                    GalaxyBudsFeature.AUDIO_360,
                    snapshot.extRevision
                )
            ) {
                // Desired-off saved while disconnected
                // lands now, buds side included; a pref
                // the user never set touches nothing.
                sendFeatureCommand(
                    snapshot.address, m, "spatialAudio", 0, 0, 0
                )
            }
            // Undo phone state we own (no-op otherwise),
            // e.g. toggled off while disconnected.
            GalaxyBudsAdvanced.configureSpatial(
                context, false, false,
                connected = true, wearing = false,
                address = snapshot.address
            )
        }
        if ((spatialOn &&
                prefBool(m, "headTracking", false)) || neckOn
        ) {
            startSensorSession(snapshot.address, m)
        } else {
            stopSensorSession(snapshot.address, m)
        }
        // Desired settings saved while disconnected land now.
        reapplyPersistedFeatureSettings(snapshot)
    }

    fun sendVoiceNotiStatus(
        address: String, model: GalaxyBudsModel, speaking: Boolean
    ): Boolean {
        val session = liveSession(address, model) ?: return false
        val socket = session.socket ?: return false
        return runCatching {
            synchronized(session.writeLock) {
                writeFrame(
                    socket, model, MSG_VOICE_NOTI_STATUS,
                    byteArrayOf(if (speaking) 1 else 0)
                )
            }
            Log.i(TAG, "Buds voice noti status speaking=$speaking")
            true
        }.getOrDefault(false)
    }

    @Volatile private var sensorAliveFor: String? = null
    @Volatile private var sensorGeneration = 0L
    // Round 583: the exact session the ADD was sent on. A
    // reconnect creates a new session/socket; ALIVE alone
    // on it never re-adds the GRV stream.
    @Volatile private var sensorSessionRef: Session? = null

    /** ADD once per session, then ALIVE every 2s. */
    private fun startSensorSession(
        address: String, model: GalaxyBudsModel
    ) {
        val current = liveSession(address, model)
        if (sensorAliveFor == address &&
            current != null && sensorSessionRef === current
        ) {
            return
        }
        sensorAliveFor = address
        sensorSessionRef = current
        val generation = ++sensorGeneration
        executor.execute {
            var added = false
            while (sensorAliveFor == address &&
                sensorGeneration == generation
            ) {
                val session = liveSession(address, model)
                val socket = session?.socket
                if (session == null || socket == null) break
                if (sensorSessionRef !== session) {
                    // Reconnected under us: this socket never
                    // got ADD, so send it again before ALIVE.
                    sensorSessionRef = session
                    added = false
                }
                val ok = runCatching {
                    synchronized(session.writeLock) {
                        if (!added) {
                            writeFrame(
                                socket, model, MSG_SPATIAL_CONTROL,
                                byteArrayOf(0)
                            )
                            added = true
                            Log.i(TAG, "Buds sensor ADD sent")
                        }
                        writeFrame(
                            socket, model, MSG_SPATIAL_CONTROL,
                            byteArrayOf(4)
                        )
                    }
                }.isSuccess
                if (!ok) {
                    // Dead socket: force ADD on the next
                    // session instead of ALIVE-only forever.
                    added = false
                    sensorSessionRef = null
                    break
                }
                runCatching { Thread.sleep(2_000L) }
            }
            if (sensorAliveFor == address &&
                sensorGeneration == generation
            ) {
                sensorAliveFor = null
                sensorSessionRef = null
            }
        }
    }

    private fun stopSensorSession(
        address: String, model: GalaxyBudsModel
    ) {
        // Round 583: stopping one pair must not kill another
        // pair's sensor loop (generation was bumped always,
        // leaving sensorAliveFor set with no thread behind).
        if (sensorAliveFor != address) return
        sensorAliveFor = null
        sensorSessionRef = null
        sensorGeneration++
        val session = liveSession(address, model) ?: return
        val socket = session.socket ?: return
        runCatching {
            synchronized(session.writeLock) {
                writeFrame(
                    socket, model, MSG_SPATIAL_CONTROL,
                    byteArrayOf(1)
                )
            }
        }
    }

    /** Round 290: one feature command on the live session. */
    fun sendFeatureCommand(
        address: String, model: GalaxyBudsModel,
        commandIn: String, valueIn: Int, leftIn: Int, rightIn: Int
    ): Boolean {
        var command = commandIn
        var value = valueIn
        var left = leftIn
        var right = rightIn
        if (GalaxyBudsSimulator.isSimulated(address)) return true
        val session = liveSession(address, model) ?: run {
            if (command == "fitTest") {
                Log.i(TAG, "Buds fit test command refused: no live " +
                    "session model=$model value=$value")
            }
            return false
        }
        // Round 353: one catalog/revision guard for every
        // feature command (fit test included; Round 333 proved
        // Buds3 ignores msg 157). UI hiding alone is not a
        // guard against stale pages or model switches.
        val extRevision = cache[session.address]?.extRevision
        if (!GalaxyBudsCommandPolicy.allows(
                session.model, command, value, left, right,
                extRevision
            )
        ) {
            Log.i(TAG, "Buds feature command refused: " +
                "command=$command model=${session.model} " +
                "value=$value left=$left right=$right " +
                "extRevision=$extRevision")
            return false
        }
        // Round 583 stale paired commands: single-side
        // commands merge the untouched side from persisted /
        // live state here, never from a Dart closure captured
        // before the previous tap landed.
        when (command) {
            "touchHoldLeft" -> {
                left = value
                right = prefInt(session.model, "touchHoldRight", 2)
                command = "touchHold"
            }
            "touchHoldRight" -> {
                right = value
                left = prefInt(session.model, "touchHoldLeft", 2)
                command = "touchHold"
            }
            "voiceBoost" -> {
                left = value
                right = if (
                    prefBool(session.model, "loudnessNormalization", false)
                ) 1 else 0
                command = "voiceBoostPair"
            }
            "loudnessNormalization" -> {
                right = value
                left = if (
                    prefBool(session.model, "voiceBoost", false)
                ) 1 else 0
                command = "voiceBoostPair"
            }
            "hearingAmbient" -> {
                left = prefInt(session.model, "hearingLeft", 2)
                right = prefInt(session.model, "hearingRight", 2)
            }
            "hearingLeft" -> {
                left = value
                right = prefInt(session.model, "hearingRight", 2)
                value = if (
                    prefBool(session.model, "hearingAmbient", false)
                ) 1 else 0
                command = "hearingAmbient"
            }
            "hearingRight" -> {
                right = value
                left = prefInt(session.model, "hearingLeft", 2)
                value = if (
                    prefBool(session.model, "hearingAmbient", false)
                ) 1 else 0
                command = "hearingAmbient"
            }
            "findMuteLeft" -> {
                left = value
                right = if (
                    cache[session.address]?.findMuteRight == true
                ) 1 else 0
                command = "findMute"
            }
            "findMuteRight" -> {
                right = value
                left = if (
                    cache[session.address]?.findMuteLeft == true
                ) 1 else 0
                command = "findMute"
            }
        }
        if (command == "fitTest") {
            return if (value != 0) startFitTest(session)
            else stopFitTest(session)
        }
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
                touchOptionsPayload(session, command, value)
            "touchHold" -> MSG_SET_TOUCHPAD_OPTION to
                byteArrayOf(left.toByte(), right.toByte())
            // Gaming: msg 135 legacy, msg 133 Buds3
            // generation (REA jellymgr Labs/GamingMode).
            "gaming" -> GalaxyBudsCommandPolicy
                .gamingMessageId(model) to
                GalaxyBudsCommandPolicy.gamingPayload(
                    model, value != 0
                )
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
            // Reset: msg 80, no payload, every identified
            // model (Samsung manual); caller enforces
            // confirm + connected + battery >= 15%.
            "resetBuds" -> MSG_RESET_EARBUDS to ByteArray(0)
            // REA: Buds3 generation (incl. Pro/FE/Buds4)
            // rings on msg 166 empty; older models msg 160.
            "findStart" -> (if (
                model.touchProfile ==
                    GalaxyBudsTouchProfile.PINCH ||
                model.touchProfile ==
                    GalaxyBudsTouchProfile.PINCH_BUDS4
            ) {
                MSG_FIND_MY_EARBUDS_START_BUDS3
            } else {
                MSG_FIND_MY_EARBUDS_START
            }) to ByteArray(0)
            "findStop" -> MSG_FIND_MY_EARBUDS_STOP to ByteArray(0)
            "findMute" -> MSG_MUTE_EARBUD to
                byteArrayOf(left.toByte(), right.toByte())
            // Round 579 REA commands.
            "bladeLightStyle" -> MSG_LOCK_TOUCHPAD to
                touchOptionsPayload(
                    session, command, value
                )
            "bladeLightsOff" -> MSG_LIGHTING_SYNC to
                byteArrayOf(0)
            "hearingAmbient", "hearingBoost",
            "hearingNoiseReduction" -> MSG_CUSTOMIZE_SOUND to
                hearingPayload(session, command, value, left, right)
            "spatialAudio", "headTracking" ->
                MSG_SPATIAL_AUDIO to spatialPayload(
                    session, command, value
                )
            "gyroCalibration" -> MSG_SPATIAL_CONTROL to
                byteArrayOf(if (value != 0) 10 else 11)
            "neckStretch" -> MSG_NECK_STRETCH to
                byteArrayOf(if (value != 0) 1 else 0)
            "neckCalibration" -> MSG_NECK_DATA to
                byteArrayOf(3, if (value != 0) 1 else 0)
            "neckInterval" -> MSG_NECK_STRETCH to byteArrayOf(
                if (prefBool(session.model, "neckStretch", false)) {
                    1
                } else {
                    0
                }
            )
            "bixbyWakeUp" -> MSG_BIXBY_WAKE_UP to
                byteArrayOf(if (value != 0) 1 else 0)
            "bixbyLanguage" -> MSG_BIXBY_LANGUAGE to
                byteArrayOf(value.toByte())
            "bixbyKeyword" -> MSG_BIXBY_KEYWORD to
                byteArrayOf(value.toByte())
            "hotCommand" -> MSG_HOT_COMMAND to
                byteArrayOf(1, if (value != 0) 1 else 0)
            "hotCommandLanguage" -> MSG_HOT_COMMAND to
                byteArrayOf(2, value.toByte())
            // Phone-side TTS: no SPP enable exists; msg 164 is
            // sent around speech by VoiceNoti.statusSink.
            "voiceNotifications", "voiceNotiIgnoreScreen" ->
                MSG_VOICE_NOTI_STATUS to byteArrayOf(0)
            else -> return false
        }
        return runCatching {
            synchronized(session.writeLock) {
                writeFrame(socket, session.model, id, payload)
            }
            when (command) {
                // A fresh fit test clears the stale result so
                // Dart never shows the previous verdict while
                // the new one runs; msg 158 fills it in.
                "fitTest" -> if (value != 0) {
                    fitActiveUntilElapsedMs[session.address] =
                        SystemClock.elapsedRealtime() + 12_000L
                    Log.i(TAG, "Buds fit test start written " +
                        "msg=$MSG_FIT_TEST payload=1 " +
                        "wornL=${cache[session.address]?.wearingLeft} " +
                        "wornR=${cache[session.address]?.wearingRight} " +
                        "placeL=${cache[session.address]?.placementLeft} " +
                        "placeR=${cache[session.address]?.placementRight}")
                    updateFeatureState(session, "fit-start") {
                        it.copy(
                            fitResultLeft = -1,
                            fitResultRight = -1,
                            fitResultAtMs = 0L
                        )
                    }
                } else {
                    fitActiveUntilElapsedMs.remove(session.address)
                    Log.i(TAG, "Buds fit test stop written " +
                        "msg=$MSG_FIT_TEST payload=0")
                }
                "findStart" -> {
                    updateFeatureState(session, "find-start") {
                        it.copy(
                            findRinging = true,
                            findMuteLeft = false,
                            findMuteRight = false
                        )
                    }
                    scheduleFindAutoStop(session)
                }
                "findStop" -> {
                    cancelFindTimer(session.address)
                    updateFeatureState(session, "find-stop") {
                        it.copy(findRinging = false)
                    }
                }
                "findMute" -> updateFeatureState(session, "find-mute") {
                    it.copy(
                        findMuteLeft = left != 0,
                        findMuteRight = right != 0
                    )
                }
            }
            applyAdvancedCommand(session, command, value)
            Log.i(TAG, "Buds feature command=$command id=$id " +
                "value=$value left=$left right=$right")
            // Round 331: never poke the buds right after a fit
            // start; the measurement owns the channel until
            // msg 158 (see fitActiveUntilElapsedMs).
            if (!(command == "fitTest" && value != 0)) {
                requestSessionStatus(session, force = true)
            }
            true
        }.onFailure {
            Log.i(TAG, "Buds feature command=$command failed: ${it.message}")
        }.getOrDefault(false)
    }

    private fun hearingPayload(
        session: Session, command: String,
        value: Int, left: Int, right: Int
    ): ByteArray {
        val m = session.model
        val on = if (command == "hearingAmbient") {
            value != 0
        } else {
            prefBool(m, "hearingAmbient", false)
        }
        val l = if (command == "hearingAmbient") {
            left
        } else {
            prefInt(m, "hearingLeft", 2)
        }
        val r = if (command == "hearingAmbient") {
            right
        } else {
            prefInt(m, "hearingRight", 2)
        }
        val boost = if (command == "hearingBoost") {
            value != 0
        } else {
            prefBool(m, "hearingBoost", false)
        }
        // Round 583: the NR-on byte must follow this very
        // command. Reading the persisted flag here sent
        // level>0 with NR off on the first slider move,
        // because MainActivity persists only after send.
        val nr = if (command == "hearingNoiseReduction") {
            value > 0
        } else {
            prefBool(m, "hearingNoiseReductionOn", false)
        }
        val level = if (command == "hearingNoiseReduction") {
            value
        } else {
            prefInt(m, "hearingNoiseReduction", 7)
        }
        return byteArrayOf(
            if (on) 1 else 0,
            l.coerceIn(0, 4).toByte(),
            r.coerceIn(0, 4).toByte(),
            if (boost) 1 else 0,
            if (nr) 1 else 0,
            level.coerceIn(0, 14).toByte()
        )
    }

    private fun spatialPayload(
        session: Session, command: String, value: Int
    ): ByteArray {
        val m = session.model
        val spatial = if (command == "spatialAudio") {
            value != 0
        } else {
            prefBool(m, "spatialAudio", false)
        }
        val head = if (command == "headTracking") {
            value != 0
        } else {
            prefBool(m, "headTracking", false)
        }
        // Live/Pro 6.0 managers send the 1-byte form.
        return if (m == GalaxyBudsModel.BUDS_LIVE ||
            m == GalaxyBudsModel.BUDS_PRO
        ) {
            byteArrayOf(if (spatial) 1 else 0)
        } else {
            byteArrayOf(
                if (spatial) 1 else 0,
                if (head && spatial) 1 else 0
            )
        }
    }

    private fun applyAdvancedCommand(
        session: Session, command: String, value: Int
    ) {
        val context = appContext ?: return
        val m = session.model
        if (GalaxyBudsSimulator.enabled) return
        advancedOwnerKey = advancedKey(session.address, m)
        when (command) {
            "spatialAudio", "headTracking" -> {
                val spatial = if (command == "spatialAudio") {
                    value != 0
                } else {
                    prefBool(m, "spatialAudio", false)
                }
                val head = if (command == "headTracking") {
                    value != 0
                } else {
                    prefBool(m, "headTracking", false)
                }
                val snap = cache[session.address]
                // msg 124 was written before this hook, so
                // the buds side is asserted either way.
                spatialAssertedFor = if (spatial) {
                    advancedKey(session.address, m)
                } else {
                    null
                }
                val configured = GalaxyBudsAdvanced
                    .configureSpatial(
                        context, spatial, head,
                        connected = true,
                        wearing = (snap?.wearingLeft == true ||
                            snap?.wearingRight == true),
                        address = session.address,
                        immediateWearing = true
                    )
                if (spatial && !configured) {
                    lastSpatialRetryMs =
                        SystemClock.elapsedRealtime()
                }
                if ((spatial && head) ||
                    prefBool(m, "neckStretch", false)
                ) {
                    startSensorSession(session.address, m)
                } else {
                    stopSensorSession(session.address, m)
                }
            }
            "neckStretch", "neckInterval" -> {
                val on = if (command == "neckStretch") {
                    value != 0
                } else {
                    prefBool(m, "neckStretch", false)
                }
                val interval = if (command == "neckInterval") {
                    value
                } else {
                    prefInt(m, "neckInterval", 20)
                }
                GalaxyBudsAdvanced.NeckEngine.setEnabled(
                    context, on, interval, m
                )
                if (on) {
                    startSensorSession(session.address, m)
                } else if (
                    !(prefBool(m, "spatialAudio", false) &&
                        prefBool(m, "headTracking", false))
                ) {
                    stopSensorSession(session.address, m)
                }
            }
            "neckCalibration" -> {
                if (value != 0) {
                    GalaxyBudsAdvanced.NeckEngine
                        .startCalibration(m)
                    startSensorSession(session.address, m)
                }
            }
            "voiceNotifications", "voiceNotiIgnoreScreen" -> {
                val on = if (command == "voiceNotifications") {
                    value != 0
                } else {
                    prefBool(m, "voiceNotifications", false)
                }
                val ignore =
                    if (command == "voiceNotiIgnoreScreen") {
                        value != 0
                    } else {
                        prefBool(
                            m, "voiceNotiIgnoreScreen", false
                        )
                    }
                GalaxyBudsAdvanced.VoiceNoti.statusSink =
                    { speaking ->
                        sendVoiceNotiStatus(
                            session.address, m, speaking
                        )
                    }
                GalaxyBudsAdvanced.VoiceNoti.configure(
                    context, on, ignore
                )
            }
            "bladeLightsOff" -> updateFeatureState(
                session, "blade-lights-off"
            ) { it.copy(bladeLightsOn = false) }
        }
    }

    private fun touchOptionsPayload(
        session: Session, command: String, value: Int
    ): ByteArray {
        val model = session.model
        val prefs = appContext?.getSharedPreferences(
            "buds_feature_settings", Context.MODE_PRIVATE)
        fun setting(key: String, fallback: Boolean): Boolean {
            val current = prefs?.getBoolean(
                model.name + "_" + key, fallback) ?: fallback
            return if (command == key) value != 0 else current
        }
        val locked = model.hasFeature(
            GalaxyBudsFeature.TOUCH_LOCK
        ) && (if (command == "touchLock") value != 0 else prefs?.getBoolean(model.name + "_touchLocked", false) ?: false)
        val media = setting("mediaControls", true)
        val callPinch = setting("callPinch", true)
        val callHold = setting("callPinchHold", true)
        // Round 353: payload length/fields by generation
        // (5 legacy, 7 standard+call, 9 Buds3 pinch,
        // 10 Buds4); the old 9-byte Buds3 payload was sent
        // to every model.
        val style = if (command == "bladeLightStyle") {
            value
        } else {
            prefInt(model, "bladeLightStyle", 1)
        }
        val payload = GalaxyBudsCommandPolicy.touchOptionsPayload(
            model, locked, media, callPinch, callHold,
            cache[session.address]?.extRevision,
            lightingStyle = style,
            doublePinchAdvanced = prefInt(
                model, "doublePinchAdvanced", 0
            )
        )
        Log.i(TAG, "Buds touch options locked=$locked media=$media " +
            "callPinch=$callPinch callHold=$callHold")
        return payload
    }

    private fun liveSession(address: String, model: GalaxyBudsModel): Session? =
        if (model == GalaxyBudsModel.UNKNOWN) {
            sessions[address]?.takeIf {
                it.alive && it.model == model
            }
        } else {
            sessions[resolveAddress(address, model)]
                ?.takeIf { it.alive && it.model == model }
                ?: sessions.values.firstOrNull {
                    it.alive && it.model == model
                }
        }

    private fun snapshotCanHold(snapshot: GalaxyBudsSnapshot?): Boolean =
        snapshot != null && GalaxyBudsDisconnectPolicy.shouldHoldSnapshot(
            detailKnown = snapshot.detailKnown,
            lidClosed = snapshot.lidClosed,
            explicitDisconnect = snapshot.explicitDisconnect,
            hasLevel = snapshot.batteryLeft != null ||
                snapshot.batteryRight != null ||
                snapshot.batteryCase != null,
            anyConnected = snapshot.connectedLeft ||
                snapshot.connectedRight || snapshot.connectedCase,
            anyInCase = snapshot.inCaseLeft || snapshot.inCaseRight,
            anyWearing = snapshot.wearingLeft || snapshot.wearingRight
        )

    /**
     * Round 599: age of this pair's newest advertisement,
     * on any address already tied to it (snapshot/session/
     * cache twins, held entry, scan-seen twins). Null when
     * it has never advertised on a known address; another
     * pair's advertisement never counts.
     */
    private fun bleAdvertisementAgeMs(
        snapshot: GalaxyBudsSnapshot,
        nowMs: Long = SystemClock.elapsedRealtime(),
        extraAddress: String? = null
    ): Long? {
        val candidates = mutableSetOf(snapshot.address)
        extraAddress?.let { candidates += it }
        lastDetailedOpenCaseDevices[snapshot.model]?.let {
            candidates += it.address
        }
        knownAddressesByModel[snapshot.model]?.let {
            candidates += it
        }
        cache.values.filter { it.model == snapshot.model }
            .forEach { candidates += it.address }
        sessions.values.filter { it.model == snapshot.model }
            .forEach { candidates += it.address }
        return GalaxyBudsDisconnectPolicy.advertisementAgeMs(
            nowMs, candidates,
            GalaxyBudsBleScanner.lastAdvAtByAddressSnapshot()
        )
    }

    /** Fresh own-pair BLE proves the open case is present. */
    private fun openCaseBleFresh(
        snapshot: GalaxyBudsSnapshot,
        extraAddress: String? = null
    ): Boolean = snapshot.model != GalaxyBudsModel.UNKNOWN &&
        snapshot.detailKnown && !snapshot.lidClosed &&
        !snapshot.explicitDisconnect &&
        (snapshot.inCaseLeft || snapshot.inCaseRight) &&
        (snapshot.batteryLeft != null ||
            snapshot.batteryRight != null ||
            snapshot.batteryCase != null) &&
        GalaxyBudsDisconnectPolicy.isBleFresh(
            bleAdvertisementAgeMs(
                snapshot, extraAddress = extraAddress
            )
        )

    private fun cancelDisconnectGrace(address: String) {
        disconnectGraceTokens.remove(address)
    }

    /**
     * Round 396: hold the last known snapshot through an
     * ACL/scan/SPP flap instead of blanking Galaxy Buds home
     * and Now Bar. The session stays wanted so its loop can
     * reconnect; BLE advertisements extend the hold. Only a
     * full grace window with neither SPP nor BLE confirms a
     * real disconnect, and an in-case pair is then marked as
     * a closed lid rather than a generic disappearance.
     */
    private fun holdSnapshotThroughDisconnectGrace(
        address: String,
        source: String
    ): Boolean {
        val current = cache[address] ?: return false
        // UNKNOWN is an explicit read-only probe under a
        // manager lease; lease expiry must yield the channel,
        // never BLE/grace-hold its session indefinitely.
        if (current.model == GalaxyBudsModel.UNKNOWN) {
            return false
        }
        if (!snapshotCanHold(current)) return false
        if (disconnectGraceTokens.containsKey(address)) return true
        val nowMs = SystemClock.elapsedRealtime()
        val held = current.copy(
            sessionConnected = false,
            explicitDisconnect = false,
            // Grace and mergeInto detail retention both run
            // from this flap, not an older session-loss stamp.
            sessionLostAtElapsedMs = nowMs,
            findRinging = false
        )
        cache[address] = held
        val token = disconnectGraceSequence.incrementAndGet()
        disconnectGraceTokens[address] = token
        Log.i(
            TAG,
            "Buds disconnect grace hold source=$source " +
                "addr=${address.takeLast(5)} " +
                "L=${held.batteryLeft} R=${held.batteryRight} " +
                "case=${held.batteryCase}"
        )
        publishSnapshot(
            held, "disconnect-grace-$source",
            sessions[address], forcePublish = true
        )
        executor.execute {
            val startedAtMs = nowMs
            while (disconnectGraceTokens[address] == token) {
                runCatching { Thread.sleep(500L) }
                if (disconnectGraceTokens[address] != token) {
                    return@execute
                }
                val snapshot = cache[address]
                if (snapshot == null || snapshot.lidClosed ||
                    snapshot.explicitDisconnect
                ) {
                    disconnectGraceTokens.remove(address, token)
                    return@execute
                }
                if (sessions[address]?.alive == true) {
                    disconnectGraceTokens.remove(address, token)
                    return@execute
                }
                val checkNowMs = SystemClock.elapsedRealtime()
                // Round 599: this pair's own advertisement
                // only. Fresh BLE holds the open case with
                // no total cap and no identical republish;
                // sustained silence (or never hearing this
                // pair for the full window) confirms.
                val bleAgeMs =
                    bleAdvertisementAgeMs(snapshot, checkNowMs)
                if (!GalaxyBudsDisconnectPolicy
                        .shouldConfirmDisconnect(
                            elapsedMs = checkNowMs - startedAtMs,
                            sessionAlive = false,
                            bleAdvertisementAgeMs = bleAgeMs,
                            openCase = snapshot.inCaseLeft ||
                                snapshot.inCaseRight
                        )
                ) {
                    // Keep mergeInto's detail grace stamp
                    // from ageing out under a BLE-held pair.
                    // Silent cache refresh only: the surface
                    // state is identical, publishing it was
                    // the flicker.
                    if (GalaxyBudsDisconnectPolicy
                            .isBleFresh(bleAgeMs) &&
                        checkNowMs -
                        snapshot.sessionLostAtElapsedMs > 10_000L &&
                        cache[address] === snapshot
                    ) {
                        cache[address] = snapshot.copy(
                            sessionConnected = false,
                            explicitDisconnect = false,
                            sessionLostAtElapsedMs = checkNowMs
                        )
                    }
                    continue
                }
                disconnectGraceTokens.remove(address, token)
                Log.i(
                    TAG,
                    "Buds disconnect grace expired source=$source " +
                        "addr=${address.takeLast(5)} bleAge=$bleAgeMs"
                )
                if ((snapshot.inCaseLeft || snapshot.inCaseRight) &&
                    !snapshot.wearingLeft && !snapshot.wearingRight
                ) {
                    markCaseClosed(address, "disconnect-grace")
                }
                stopSessionNow(address)
                return@execute
            }
        }
        return true
    }

    /**
     * Starts (or reuses) the persistent session for a pair.
     * Returns false when a recent session gave up after repeated
     * connect failures, so callers may use the short fallback.
     */
    fun ensureSession(
        context: Context,
        address: String,
        model: GalaxyBudsModel,
        onSnapshot: ((GalaxyBudsSnapshot?) -> Unit)? = null,
        unknownProbeChannel:
            GalaxyBudsUnknownProbeChannel? = null
    ): Boolean {
        // Probe channel is UNKNOWN-only; a known model
        // always uses its own UUID/frame.
        val unknownProbeChannel =
            unknownProbeChannel.takeIf {
                model == GalaxyBudsModel.UNKNOWN
            }
        if (GalaxyBudsSimulator.isSimulated(address)) return false
        // UNKNOWN reaches here only from the explicit
        // SDP-proven manager probe (MainActivity) or a
        // refresh of that same session; listener sync still
        // filters UNKNOWN out of automatic sessions.
        appContext = context.applicationContext
        val target = resolveAddress(address, model)
        // Round 355: never start a second session for the
        // same model on the twin address; reuse the wanted
        // one so EQ/home/Now Bar share one SPP channel.
        sessions.values.firstOrNull {
            it.model == model && it.wanted &&
                it.unknownProbeChannel == unknownProbeChannel &&
                // UNKNOWN never borrows another pair's
                // session; known twins share by model.
                (model != GalaxyBudsModel.UNKNOWN ||
                    it.address == target)
        }?.let { existing ->
            if (onSnapshot != null) existing.onSnapshot = onSnapshot
            return true
        }
        sessions[target]?.let { existing ->
            if (existing.model != model ||
                existing.unknownProbeChannel !=
                    unknownProbeChannel
            ) {
                // Round 597: SDP evidence changed the probe
                // channel; the old-channel session must not
                // keep reading on a guessed/wrong UUID.
                if (existing.model == model &&
                    model == GalaxyBudsModel.UNKNOWN
                ) {
                    stopSessionNow(target)
                } else {
                    if (existing.alive || existing.wanted) {
                        return false
                    }
                    sessions.remove(target, existing)
                }
            }
        }
        val giveUpAt = sessionGiveUpAtElapsedMs[target]
        if (giveUpAt != null &&
            SystemClock.elapsedRealtime() - giveUpAt < 60_000L
        ) {
            return false
        }
        val session = Session(
            target, model, unknownProbeChannel
        )
        session.onSnapshot = onSnapshot
        if (sessions.putIfAbsent(target, session) != null) return true
        // Round 296: a (re)starting session has no live detail
        // yet. Mark the cache provisional (detailKnown=false,
        // explicitDisconnect cleared) so the pill shows name +
        // stack battery at once on scan/ACL, with no stale L/R
        // presented as current, until the first status frame.
        cache[target]?.let { current ->
            val provisional = current.copy(
                sessionConnected = false,
                // Keep last confirmed detail through a restart;
                // provisional only when none was ever read.
                detailKnown = current.detailKnown,
                explicitDisconnect = false,
                // Round 305: grace runs from the restart, so a
                // known-detail pill survives the reconnect gap
                // instead of hiding at once.
                sessionLostAtElapsedMs =
                    if (current.sessionLostAtElapsedMs > 0L) {
                        current.sessionLostAtElapsedMs
                    } else {
                        SystemClock.elapsedRealtime()
                    },
                findRinging = false,
                readAtElapsedMs = SystemClock.elapsedRealtime()
            )
            cache[target] = provisional
            publishSnapshot(
                provisional, "spp-session-start", session,
                forcePublish = true
            )
        }
        cancelFindTimer(target)
        val appContext = context.applicationContext
        executor.execute { sessionLoop(appContext, session) }
        return true
    }

    private fun stopSessionNow(address: String) {
        cancelDisconnectGrace(address)
        cancelFindTimer(address)
        val session = sessions.remove(address)
        if (session != null) {
            session.wanted = false
            session.alive = false
            runCatching { session.socket?.close() }
            session.pendingLatch?.countDown()
        }
        val current = cache[address]
        if (current == null) {
            if (session != null) {
                publishSnapshot(null, "session-stop", session)
            }
            return
        }
        // Round 296/396: a confirmed disconnect hides the
        // pill (sessionConnected=false + detailKnown=true +
        // explicitDisconnect), even if the session object
        // already vanished during the grace window. Stale
        // levels stay cached but mergeInto no longer shows
        // them as live detail.
        val disconnected = current.copy(
            sessionConnected = false,
            detailKnown = true,
            explicitDisconnect = true,
            sessionLostAtElapsedMs = 0L,
            connectedLeft = false,
            connectedRight = false,
            connectedCase = false,
            wearingLeft = false,
            wearingRight = false,
            inCaseLeft = false,
            inCaseRight = false,
            chargingLeft = false,
            chargingRight = false,
            chargingCase = false,
            findRinging = false,
            readAtElapsedMs = SystemClock.elapsedRealtime()
        )
        cache[address] = disconnected
        publishSnapshot(
            disconnected, "session-stop", session,
            forcePublish = true
        )
    }

    /**
     * Round 296/396: ACL disconnect for a pair, resolved to
     * the cache/session address (LE twin safe). A known
     * snapshot is held through disconnect grace first; only
     * expiry or an unknown snapshot marks it disconnected.
     */
    fun markDisconnected(address: String, model: GalaxyBudsModel) {
        val target = resolveAddress(address, model)
        // LE-twin ACL drop must not kill the classic session.
        if (address != target && sessions.containsKey(target)) {
            // Round 325: the LE twin ACL also drops while an
            // earbud charges in the open case, so it must not
            // mark the lid closed (flicker, then charging
            // earbud + case hidden with the lid open). Probe
            // SPP instead; its status frame decides.
            Log.i(TAG, "Buds ACL twin disconnect ignored, probing SPP")
            sessions[target]?.takeIf { it.alive }?.let {
                requestSessionStatus(it, force = true, urgent = true)
            }
            return
        }
        // Round 396: an ACL flap while opening the lid is
        // not proof of disconnect. Hold the last snapshot
        // and let the wanted session reconnect; expiry with
        // no SPP/BLE confirms the real disconnect.
        if (holdSnapshotThroughDisconnectGrace(target, "acl")) {
            return
        }
        cancelFindTimer(target)
        cancelFindTimer(address)
        if (sessions.containsKey(target)) {
            stopSessionNow(target)
            return
        }
        val base = cache[target] ?: GalaxyBudsSnapshot(
            address = target,
            model = model,
            batteryLeft = null,
            batteryRight = null,
            batteryCase = null,
            noiseMode = null,
            readAtElapsedMs = SystemClock.elapsedRealtime()
        )
        val disconnected = base.copy(
            sessionConnected = false,
            detailKnown = true,
            explicitDisconnect = true,
            sessionLostAtElapsedMs = 0L,
            connectedLeft = false,
            connectedRight = false,
            connectedCase = false,
            wearingLeft = false,
            wearingRight = false,
            inCaseLeft = false,
            inCaseRight = false,
            chargingLeft = false,
            chargingRight = false,
            chargingCase = false,
            findRinging = false,
            readAtElapsedMs = SystemClock.elapsedRealtime()
        )
        cache[target] = disconnected
        publishSnapshot(
            disconnected, "acl-disconnected", forcePublish = true
        )
    }

    /** Stops sessions for pairs no longer connected/enabled. */
    fun retainSessions(
        desired: List<Pair<String, GalaxyBudsModel>>,
        explicitlyDisabled:
            List<Pair<String, GalaxyBudsModel>> = emptyList()
    ) {
        val keep = desired.mapTo(mutableSetOf()) { (address, model) ->
            resolveAddress(address, model)
        }
        val nowMs = SystemClock.elapsedRealtime()
        managerLeaseUntilElapsedMs.entries.removeIf {
            it.value <= nowMs
        }
        keep += managerLeaseUntilElapsedMs.keys
        // Round 599: switching this pair's Now Bar off is an
        // explicit yield of the SPP channel back to Samsung
        // Customize, not a flap. Fresh BLE must not hold the
        // session/snapshot past it. An active Tùy chỉnh
        // manager lease (in keep) still wins.
        val disabled = explicitlyDisabled
            .mapTo(mutableSetOf()) { (address, model) ->
                resolveAddress(address, model)
            } - keep
        disabled.forEach { address ->
            if (sessions.containsKey(address) ||
                disconnectGraceTokens.containsKey(address) ||
                cache[address]?.explicitDisconnect == false
            ) {
                stopSessionNow(address)
            }
        }
        // Round 396: a scan/profile flap can briefly make a
        // wanted pair vanish from desired. That must not stop
        // the session and blank the snapshot at once; the
        // disconnect grace confirms only a sustained absence.
        sessions.keys.filter { it !in keep && it !in disabled }
            .forEach { address ->
                if (!holdSnapshotThroughDisconnectGrace(
                        address, "scan-absent"
                    )
                ) {
                    stopSessionNow(address)
                }
            }
    }

    fun stopAllSessions() {
        // Bluetooth off / feature toggle is an explicit stop,
        // not a flap, so it does not wait out the grace.
        disconnectGraceTokens.clear()
        sessions.keys.toList().forEach { stopSessionNow(it) }
    }

    private fun sessionLoop(context: Context, session: Session) {
        while (session.wanted) {
            try {
                val socket = connectSocket(
                    context, session.address, session.model,
                    session.sppUuid
                )
                session.socket = socket
                // Profile first: an EQ read racing the socket
                // must never see preset=null and erase the
                // selection the screen already shows.
                loadEqProfile(session)
                session.alive = true
                session.failures = 0
                sessionGiveUpAtElapsedMs.remove(session.address)
                Log.i(
                    TAG,
                    "Buds SPP session connected to " +
                        "${session.address.takeLast(5)} model=${session.model}"
                )
                cache[session.address]?.let { current ->
                    // Round 296: socket up, detail not yet read
                    // on this connection. Provisional pill
                    // (name + stack battery) until the first
                    // status frame sets detailKnown.
                    val connected = current.copy(
                        sessionConnected = true,
                        detailKnown = current.detailKnown,
                        explicitDisconnect = false,
                        sessionLostAtElapsedMs = 0L,
                        findRinging = false,
                        readAtElapsedMs = SystemClock.elapsedRealtime()
                    )
                    cache[session.address] = connected
                    publishSnapshot(
                        connected, "spp-connected", session,
                        forcePublish = true
                    )
                } ?: publishSnapshot(null, "spp-connected", session)
                session.eqReadDone = false
                session.eqReapplied = false
                synchronized(session.writeLock) {
                    sendManagerInfo(
                        socket, session.model,
                        session.legacyFrame
                    )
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
                        socket, session.model, 0L,
                        session.buffer, session.legacyFrame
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
                cancelFindTimer(session.address)
                cache[session.address]?.let { current ->
                    // Round 296: session loss hides the pill
                    // (sessionConnected=false + detailKnown)
                    // while the reconnect backoff runs; it
                    // returns provisional on reconnect, then
                    // with fresh detail on the first status.
                    // Transient flap while wanted: keep last
                    // detail/mode for the grace window in
                    // mergeInto instead of hide/show cycling.
                    val disconnected = current.copy(
                        sessionConnected = false,
                        explicitDisconnect = false,
                        // Round 305: stamp the flap moment; the
                        // 15s grace in mergeInto runs from here.
                        // readAtElapsedMs is the last status frame
                        // and can already be older than the grace.
                        sessionLostAtElapsedMs =
                            SystemClock.elapsedRealtime(),
                        findRinging = false
                    )
                    cache[session.address] = disconnected
                    publishSnapshot(
                        disconnected, "spp-disconnected", session,
                        forcePublish = true
                    )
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
        // Round 597: UNKNOWN probe is battery-only. Any
        // other inbound frame (noise/EQ/voice/spatial) is
        // ignored, never echoed or acted on.
        if (session.model == GalaxyBudsModel.UNKNOWN &&
            frame.id != MSG_EXTENDED_STATUS_UPDATED &&
            frame.id != MSG_STATUS_UPDATED
        ) {
            return
        }
        if (fitTestActive(session.address)) {
            Log.i(TAG, "Buds fit frame id=${frame.id} payload=" +
                frame.payload.take(16).joinToString("") {
                    "%02x".format(it.toInt() and 0xFF)
                })
        }
        when (frame.id) {
            MSG_EXTENDED_STATUS_UPDATED, MSG_STATUS_UPDATED -> {
                val parsed = parseStatus(
                    session.address, session.model, frame,
                    previous = cache[session.address],
                    unknownProbeChannel =
                        session.unknownProbeChannel
                ) ?: return
                // A status reply generated before a pending ANC
                // command must not rewrite the confirmed mode.
                val ackGuardMode = session.ackConfirmedMode?.takeIf {
                    SystemClock.elapsedRealtime() <
                        session.ackConfirmedUntilElapsedMs
                }
                val snapshot = if (parsed.noiseMode != null &&
                    GalaxyBudsNoiseFramePolicy.isStale(
                        parsed.noiseMode,
                        session.pendingMode,
                        ackGuardMode
                    )
                ) {
                    // Round 306: stale frame generated before the
                    // ACK-confirmed mode applied; keep cache mode.
                    // Round 319: a frame matching the in-flight
                    // command is never stale, even against the
                    // previous command's ACK guard.
                    parsed.copy(
                        noiseMode = cache[session.address]?.noiseMode
                    )
                } else {
                    // Only a frame that actually carries a mode
                    // clears the guard; plain status (96) carries
                    // the cache mode forward and would clear it
                    // within a second (Round 306 REA review).
                    if (frame.id == MSG_EXTENDED_STATUS_UPDATED &&
                        parsed.noiseMode != null &&
                        (parsed.noiseMode == ackGuardMode ||
                            parsed.noiseMode == session.pendingMode)
                    ) {
                        session.ackConfirmedMode = null
                    }
                    parsed
                }
                val previousSnapshot = cache[session.address]
                cache[session.address] = snapshot
                // Round 384: repeated status replies during
                // confirmation retries carry identical state;
                // do not queue a SharedPreferences write for
                // every one. A real state change persists.
                if (previousSnapshot?.eventSignature() !=
                    snapshot.eventSignature()
                ) {
                    persist(snapshot)
                    recordAttempt(session.address, snapshot)
                }
                if (snapshot.noiseMode != null &&
                    snapshot.noiseMode == session.pendingMode
                ) {
                    session.pendingConfirmed = true
                    session.pendingLatch?.countDown()
                }
                publishSnapshot(snapshot, "spp-status", session)
                if (!session.model.supportsCustomEq) {
                    maybeReapplyEq(session)
                }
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
                // Round 296: an undecodable report never wipes
                // the confirmed mode.
                if (reported == null) {
                    Log.i(TAG, "Buds SPP noise frame undecodable, keeping mode")
                    return
                }
                val ackGuardMode = session.ackConfirmedMode?.takeIf {
                    SystemClock.elapsedRealtime() <
                        session.ackConfirmedUntilElapsedMs
                }
                if (GalaxyBudsNoiseFramePolicy.isStale(
                        reported,
                        session.pendingMode,
                        ackGuardMode
                    )
                ) {
                    Log.i(TAG, "Buds SPP stale noise frame ignored")
                    return
                }
                if (reported == ackGuardMode ||
                    reported == session.pendingMode
                ) {
                    session.ackConfirmedMode = null
                }
                val updated = cache[session.address]?.copy(
                    noiseMode = reported,
                    readAtElapsedMs = SystemClock.elapsedRealtime()
                ) ?: return
                cache[session.address] = updated
                persist(updated)
                if (reported == session.pendingMode) {
                    session.pendingConfirmed = true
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
                Log.i(TAG, "Buds feature ack msg=$ackedId " +
                    "model=${session.model}")
                if (ackedId == MSG_FIT_TEST) {
                    fitAckAtElapsedMs[session.address] =
                        SystemClock.elapsedRealtime()
                    Log.i(TAG, "Buds fit test ack msg=$ackedId " +
                        "active=${fitTestActive(session.address)}")
                }
                if (ackedId == MSG_EQUALIZER ||
                    ackedId == MSG_CUSTOM_EQUALIZE_SEND
                ) {
                    session.eqAckAtElapsedMs =
                        SystemClock.elapsedRealtime()
                    Log.i(TAG, "Buds EQ ack for msg=$ackedId")
                }
                // Round 306 (owner-confirmed on Buds3): the
                // noise command works and ANC really turns on,
                // but the buds answer status requests with plain
                // status (96, no mode) or a stale extended frame,
                // so waiting for a mode frame left cache OFF and
                // both Now Bar and Buds home showed Off. An ACK
                // echoing the exact noise-command id is the buds
                // confirming that command: commit it to the one
                // cache both surfaces read, publish at once
                // (segment solid only now, after the fill), guard
                // 5s against stale frames, then reconcile with a
                // fresh status once the guard expires so a later
                // real change still wins.
                if ((ackedId == MSG_NOISE_CONTROLS ||
                        ackedId == MSG_SET_AMBIENT_MODE ||
                        ackedId == MSG_SET_NOISE_REDUCTION) &&
                    session.pendingMode != null
                ) {
                    val ackMode = session.pendingMode!!
                    Log.i(TAG, "Buds SPP noise command ack confirms $ackMode")
                    session.pendingAckAtElapsedMs =
                        SystemClock.elapsedRealtime()
                    session.ackConfirmedMode = ackMode
                    session.ackConfirmedUntilElapsedMs =
                        SystemClock.elapsedRealtime() + 5_000L
                    val ackSnapshot =
                        cache[session.address]?.let { current ->
                            val updated = current.copy(
                                noiseMode = ackMode,
                                readAtElapsedMs =
                                    SystemClock.elapsedRealtime()
                            )
                            cache[session.address] = updated
                            persist(updated)
                            updated
                        }
                    // Round 384: confirm before publishing.
                    // Publishing wakes the Now Bar fast path,
                    // which can wait on sync/capsule locks;
                    // the SPP reader must not hold the
                    // confirmation latch behind that work or
                    // arrival starts late after repeated use.
                    session.pendingConfirmed = true
                    session.pendingLatch?.countDown()
                    ackSnapshot?.let { updated ->
                        publishSnapshot(
                            updated, "spp-noise-ack", session,
                            forcePublish = true
                        )
                    }
                    val guardUntilMs =
                        session.ackConfirmedUntilElapsedMs
                    val reconcile = Runnable {
                        // Deadline token: a newer tap same mode
                        // extends the guard; this timer must not
                        // clear the newer tap's guard early.
                        if (session.alive &&
                            session.ackConfirmedMode == ackMode &&
                            session.ackConfirmedUntilElapsedMs ==
                                guardUntilMs
                        ) {
                            session.ackConfirmedMode = null
                            session.ackReconcileRunnable = null
                            requestSessionStatus(
                                session, force = true, urgent = true
                            )
                        }
                    }
                    session.ackReconcileRunnable?.let {
                        mainHandler.removeCallbacks(it)
                    }
                    session.ackReconcileRunnable = reconcile
                    mainHandler.postDelayed(reconcile, 5_200L)
                }
            }
            // Round 296 REA fit result: payload [left, right],
            // 1 = good, 2 = too noisy, other = poor. Raw values
            // go to Dart via the BudsHomeState map.
            MSG_FIT_RESULT -> {
                // Malformed short frame: no fake result event.
                if (frame.payload.size < 2) return
                val left = frame.payload.getOrNull(0)
                    ?.toInt()?.and(0xFF) ?: -1
                val right = frame.payload.getOrNull(1)
                    ?.toInt()?.and(0xFF) ?: -1
                fitActiveUntilElapsedMs.remove(session.address)
                Log.i(TAG, "Buds fit result L=$left R=$right")
                updateFeatureState(session, "fit-result") {
                    it.copy(
                        fitResultLeft = left,
                        fitResultRight = right,
                        fitResultAtMs = System.currentTimeMillis()
                    )
                }
            }
            // Round 296 REA: inbound 161 is the earbud
            // auto-stop (also echoes our own stop; idempotent).
            MSG_FIND_MY_EARBUDS_STOP -> {
                Log.i(TAG, "Buds find inbound auto-stop")
                cancelFindTimer(session.address)
                updateFeatureState(session, "find-auto-stop-inbound") {
                    it.copy(findRinging = false)
                }
            }
            // Round 296 REA: inbound 163 mute status [L, R].
            MSG_FIND_MUTE_STATUS -> {
                if (frame.payload.size < 2) return
                val muteLeft =
                    (frame.payload.getOrNull(0)?.toInt()?.and(0xFF) ?: 0) != 0
                val muteRight =
                    (frame.payload.getOrNull(1)?.toInt()?.and(0xFF) ?: 0) != 0
                Log.i(TAG, "Buds find mute status L=$muteLeft R=$muteRight")
                updateFeatureState(session, "find-mute-status") {
                    it.copy(
                        findMuteLeft = muteLeft,
                        findMuteRight = muteRight
                    )
                }
            }
            MSG_LIGHTING_SYNC -> {
                if (frame.payload.isEmpty()) return
                val v = frame.payload.firstOrNull()
                    ?.toInt()?.and(0xFF) ?: 0
                if (v !in 0..1) return
                Log.i(TAG, "Buds blade lights sync value=$v")
                updateFeatureState(session, "blade-lights-sync") {
                    it.copy(bladeLightsOn = v == 1)
                }
            }
            MSG_VOICE_WAKE_EVENT -> {
                if (frame.payload.isEmpty()) return
                Log.i(TAG, "Buds Bixby wake event")
                val socket = session.socket
                if (socket != null) {
                    runCatching {
                        synchronized(session.writeLock) {
                            writeFrame(
                                socket, session.model,
                                MSG_VOICE_WAKE_EVENT,
                                frame.payload
                            )
                        }
                    }
                }
                appContext?.let {
                    GalaxyBudsAdvanced.launchBixby(it)
                }
            }
            MSG_VOICE_NOTI_STOP -> {
                Log.i(TAG, "Buds voice noti stop from buds")
                GalaxyBudsAdvanced.VoiceNoti.stop()
            }
            MSG_SPATIAL_DATA -> handleSpatialData(session, frame)
            MSG_SPATIAL_CONTROL -> {
                Log.i(
                    TAG,
                    "Buds spatial control ack payload=" +
                        frame.payload.joinToString(",") {
                            (it.toInt() and 0xFF).toString()
                        }
                )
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

    private fun handleSpatialData(
        session: Session, frame: SppFrame
    ) {
        val sub = frame.payload.firstOrNull()
            ?.toInt()?.and(0xFF) ?: return
        when (sub) {
            32 -> {
                // GRV: 4 x int16 LE / 10000 quaternion;
                // longer frames carry accel/gyro/throughput
                // and a final role byte (role = byte==0),
                // which selects the head-to-buds constant.
                if (frame.payload.size < 9) return
                fun f16(off: Int): Float {
                    val raw = (frame.payload[off].toInt() and 0xFF) or
                        ((frame.payload[off + 1].toInt() and 0xFF)
                            shl 8)
                    val signed = if (raw > 32767) raw - 65536 else raw
                    return signed / 10000f
                }
                val q = floatArrayOf(
                    f16(1), f16(3), f16(5), f16(7)
                )
                val wasCalibrating =
                    GalaxyBudsAdvanced.NeckEngine.calibrating
                val role = frame.payload.size > 9 &&
                    frame.payload.last().toInt() == 0
                appContext?.let {
                    GalaxyBudsAdvanced.onHeadPose(it, q, role)
                }
                if (wasCalibrating) {
                    val done =
                        !GalaxyBudsAdvanced.NeckEngine.calibrating
                    if (done) {
                        featurePrefs()?.edit()?.putBoolean(
                            session.model.name +
                                "_neckCalibrated", true
                        )?.apply()
                        publishSnapshot(
                            cache[session.address],
                            "neck-calibrated", session,
                            forcePublish = true
                        )
                    }
                }
            }
            33, 34 -> {
                // REA ShtCore wear on/off frames; wear-on
                // is delayed 3 s inside the 360 engine.
                Log.i(
                    TAG,
                    "Buds spatial wear frame sub=$sub " +
                        "payload=${frame.payload.size}B"
                )
                appContext?.let {
                    GalaxyBudsAdvanced.updateSpatialWearing(
                        it, sub == 33
                    )
                }
            }
            35, 38 -> {
                if (frame.payload.size < 3) return
                val present = frame.payload.getOrNull(1)
                    ?.toInt()?.and(0xFF) == 1 &&
                    frame.payload.getOrNull(2)
                        ?.toInt()?.and(0xFF) == 1
                Log.i(TAG, "Buds gyro bias present=$present")
                updateFeatureState(session, "gyro-bias") {
                    it.copy(gyroBiasPresent = present)
                }
            }
            39 -> Log.i(TAG, "Buds gyro calibration ready")
            40 -> Log.i(TAG, "Buds gyro calibration not ready")
            41 -> Log.i(TAG, "Buds gyro calibration failed")
            else -> Log.i(TAG, "Buds spatial data sub=$sub")
        }
    }

    private val lastStatusRequestElapsedMs =
        ConcurrentHashMap<String, Long>()

    private fun requestSessionStatus(
        session: Session, force: Boolean = false,
        urgent: Boolean = false
    ) {
        // Round 331: quiet channel during fit measurement;
        // BLE triggers, unknown-frame probes and watchdog
        // probes all funnel through here.
        if (fitTestActive(session.address)) return
        val now = SystemClock.elapsedRealtime()
        val last = lastStatusRequestElapsedMs[session.address] ?: 0L
        // Round 290: a placement/charging event must never be
        // swallowed by the duplicate window; force bypasses it.
        if (!urgent && now - last < if (force) 500L else 250L) return
        // Round 384: urgent callers bypass the time window,
        // not coalescing. One queued manager-info write is
        // enough; extra BLE/noise/unknown-frame triggers
        // while it waits must not stack executor work and
        // status replies behind the next switch.
        if (!session.statusRequestQueued.compareAndSet(false, true)) {
            return
        }
        lastStatusRequestElapsedMs[session.address] = now
        val socket = session.socket ?: run {
            session.statusRequestQueued.set(false)
            return
        }
        executor.execute {
            session.statusRequestQueued.set(false)
            // Round 332: a status request queued before the fit
            // start must not land mid-measurement; re-check at
            // write time, not only at queue time (Round 331).
            if (fitTestActive(session.address)) {
                Log.i(TAG, "Buds fit suppressed queued manager-info")
                return@execute
            }
            runCatching {
                synchronized(session.writeLock) {
                    if (fitTestActive(session.address)) {
                        Log.i(TAG, "Buds fit suppressed manager-info " +
                            "under write lock")
                        return@runCatching
                    }
                    sendManagerInfo(
                        socket, session.model,
                        session.legacyFrame
                    )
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

    /**
     * Round 296 confirmation-gated: the SPP write itself is the
     * golden one, unchanged. The result is Confirmed only when a
     * status/noise frame reports [mode] for this [generation];
     * ACK alone yields AckOnly after the short grace wait and
     * leaves cache.noiseMode untouched, so the segment reverts.
     */
    private fun setNoiseModeViaSession(
        session: Session,
        mode: GalaxyBudsNoiseMode,
        generation: Long
    ): GalaxyBudsNoiseOutcome {
        val socket = session.socket ?: return GalaxyBudsNoiseOutcome(
            cache[session.address], GalaxyBudsNoiseResult.Failed, generation
        )
        val latch = CountDownLatch(1)
        try {
            synchronized(session.writeLock) {
                session.pendingMode = mode
                session.pendingGeneration = generation
                session.pendingConfirmed = false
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
        } catch (error: Exception) {
            Log.i(TAG, "Buds SPP noise write failed: ${error.message}")
            synchronized(session.writeLock) {
                if (session.pendingLatch === latch) {
                    session.pendingLatch = null
                    session.pendingMode = null
                    session.pendingGeneration = 0L
                }
            }
            return GalaxyBudsNoiseOutcome(
                cache[session.address],
                GalaxyBudsNoiseResult.Failed,
                generation
            )
        }
        // Buds3 may ACK+apply without pushing a noise frame;
        // actively request the confirming status.
        requestSessionStatus(session, force = true, urgent = true)
        Log.i(
            TAG,
            "Buds SPP noise command sent via session: " +
                "model=${session.model} mode=$mode gen=$generation"
        )
        var deadline = SystemClock.elapsedRealtime() + COMMAND_TIMEOUT_MS
        // Round 305: the status requested immediately after the
        // write (and on ACK) can be generated before the buds
        // apply the mode; that stale reply is swallowed by the
        // pending guard and nothing asked again, so ANC applied
        // audibly but the segment reverted to Off. Keep asking
        // while pending until a frame confirms or we time out.
        // Round 383: first retry at 150ms, then every
        // 200ms. The old 350+400ms cadence could leave the
        // bar waiting at the hold for ~750ms after the mode
        // had already applied (stale first status reply).
        var nextStatusRetryAtMs =
            SystemClock.elapsedRealtime() + 150L
        try {
            while (SystemClock.elapsedRealtime() < deadline) {
                if (latch.await(100L, TimeUnit.MILLISECONDS)) break
                val ackAt = session.pendingAckAtElapsedMs
                if (ackAt > 0L) {
                    deadline = minOf(deadline, ackAt + 2_000L)
                }
                if (!session.alive) break
                val nowMs = SystemClock.elapsedRealtime()
                if (!session.pendingConfirmed &&
                    nowMs >= nextStatusRetryAtMs
                ) {
                    nextStatusRetryAtMs = nowMs + 200L
                    requestSessionStatus(
                        session, force = true, urgent = true
                    )
                }
            }
        } finally {
            synchronized(session.writeLock) {
                if (session.pendingLatch === latch) {
                    session.pendingLatch = null
                    session.pendingMode = null
                    session.pendingGeneration = 0L
                }
            }
        }
        val result = when {
            session.pendingConfirmed &&
                cache[session.address]?.noiseMode == mode ->
                GalaxyBudsNoiseResult.Confirmed
            session.pendingAckAtElapsedMs > 0L ->
                GalaxyBudsNoiseResult.AckOnly
            !session.alive -> GalaxyBudsNoiseResult.Failed
            else -> GalaxyBudsNoiseResult.Timeout
        }
        Log.i(TAG, "Buds SPP noise result=$result mode=$mode gen=$generation")
        return GalaxyBudsNoiseOutcome(
            cache[session.address], result, generation
        )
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

    // Round 355: profile key is the model, not the twin
    // address. LE/classic twins resolve to different
    // addresses across restarts, and keying Custom EQ by
    // address could "forget" the owner's profile. Legacy
    // address keys are read as a migration fallback.
    private fun eqKey(session: Session) = session.model.name

    private fun loadEqProfile(session: Session) {
        if (session.eqProfileLoaded) return
        val prefs = eqPrefs() ?: return
        val key = eqKey(session)
        val legacyKeys = prefs.all.keys
            .filter { it.endsWith("|${session.model.name}|bands") }
            .map { it.removeSuffix("|bands") }
        fun string(field: String): String? =
            prefs.getString("$key|$field", null)
                ?.takeIf { it.isNotEmpty() }
                ?: legacyKeys.firstNotNullOfOrNull {
                    prefs.getString("$it|$field", null)
                        ?.takeIf { value -> value.isNotEmpty() }
                }
        fun int(field: String, fallback: Int): Int {
            if (prefs.contains("$key|$field")) {
                return prefs.getInt("$key|$field", fallback)
            }
            return legacyKeys.firstOrNull {
                prefs.contains("$it|$field")
            }?.let { prefs.getInt("$it|$field", fallback) }
                ?: fallback
        }
        fun bool(field: String, fallback: Boolean): Boolean {
            if (prefs.contains("$key|$field")) {
                return prefs.getBoolean("$key|$field", fallback)
            }
            return legacyKeys.firstOrNull {
                prefs.contains("$it|$field")
            }?.let { prefs.getBoolean("$it|$field", fallback) }
                ?: fallback
        }
        session.eqOwnership = bool("ownership", true)
        session.eqSavedBands = string("bands")
            ?.split(",")?.mapNotNull { it.trim().toIntOrNull() }
            ?.takeIf { it.size == 9 }
        session.eqSavedPreset = int("preset", -1)
            .takeIf { it >= 0 }
        session.eqSavedEnabled = bool("enabled", true)
        if (session.eqPresetTable.isEmpty()) {
            session.eqPresetTable = string("presetTable")
                ?.split(";")
                ?.mapNotNull { row ->
                    row.split(",")
                        .mapNotNull { it.trim().toIntOrNull() }
                        .takeIf { it.size == 9 }
                }
                ?: emptyList()
        }
        session.eqProfileLoaded = true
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
            .putString(
                "$key|presetTable",
                session.eqPresetTable.joinToString(";") { row ->
                    row.joinToString(",")
                }
            )
            .commit()
        session.eqProfileLoaded = true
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
        // Persist the preset table so sliders can move on
        // tap even before this connection's RECV lands.
        loadEqProfile(session)
        saveEqProfile(session)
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

    /**
     * Returns true when both frames reached the socket.
     * Readback confirmation is recorded separately in
     * [Session.eqLastWriteConfirmed]: Samsung's manager
     * saves state/UI on send and never gates the selection
     * on an ACK, and a socket exception must never leave
     * the Dart future (and the screen) hanging.
     */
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
        val written = runCatching {
            synchronized(session.writeLock) {
                writeFrame(
                    socket, session.model,
                    MSG_CUSTOM_EQUALIZE_SEND, payload
                )
                writeFrame(
                    socket, session.model,
                    MSG_EQUALIZER,
                    GalaxyBudsCommandPolicy.eqWirePayload(
                        session.model, EQ_CUSTOM_INDEX, true
                    ) ?: error("custom EQ unsupported")
                )
            }
        }.onFailure {
            Log.i(TAG, "Buds EQ custom write failed: ${it.message}")
        }.isSuccess
        if (!written) {
            session.eqLastWriteConfirmed = false
            return false
        }
        Log.i(TAG, "Buds EQ send bands=$gains + EQUALIZER custom")
        // Confirm by reading the table back; ACK alone is
        // not proof, but a slow readback must not un-save
        // the owner's Custom profile either.
        session.eqReadDone = false
        val readBack = readCustomEqBlocking(session)
        session.eqLastWriteConfirmed = readBack == gains
        Log.i(
            TAG,
            "Buds EQ write confirmed=${session.eqLastWriteConfirmed} " +
                "readBack=$readBack"
        )
        return true
    }

    /**
     * Returns true when the EQUALIZER frame reached the
     * socket. REA jellymgr EqualizerActivity.S -> c.d0:
     * Samsung sets shared state + preference, sends msg 134
     * with the one-byte preset, then repaints immediately;
     * it does not wait for ACK/readback to move the button.
     * ACK is logged/confirmed separately.
     */
    private fun writeEqPresetBlocking(
        session: Session,
        presetIndex: Int?,
        enabled: Boolean
    ): Boolean {
        val socket = session.socket ?: return false
        val payload = GalaxyBudsCommandPolicy.eqWirePayload(
            session.model, presetIndex, enabled
        ) ?: return false
        session.eqAckAtElapsedMs = 0L
        val written = runCatching {
            synchronized(session.writeLock) {
                writeFrame(
                    socket, session.model, MSG_EQUALIZER, payload
                )
            }
        }.onFailure {
            Log.i(TAG, "Buds EQ preset write failed: ${it.message}")
        }.isSuccess
        if (!written) {
            session.eqLastWriteConfirmed = false
            return false
        }
        Log.i(
            TAG,
            "Buds EQ preset sent model=${session.model} " +
                "enabled=$enabled preset=$presetIndex " +
                "payload=${payload.joinToString()}"
        )
        val deadline = SystemClock.elapsedRealtime() + 300L
        while (SystemClock.elapsedRealtime() < deadline) {
            if (session.eqAckAtElapsedMs > 0L) break
            if (!session.alive) break
            runCatching { Thread.sleep(25L) }
        }
        session.eqLastWriteConfirmed =
            session.eqAckAtElapsedMs > 0L
        Log.i(
            TAG,
            "Buds EQ preset ack=${session.eqLastWriteConfirmed}"
        )
        return true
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
        if (session.model == GalaxyBudsModel.UNKNOWN) return
        // Round 583: preset-only models have no
        // CUSTOM_EQUALIZE_RECV, so eqReadDone never became
        // true and their saved preset was never reapplied.
        // They reapply on the first status frame instead
        // (caller below); custom models still wait for the
        // RECV read so a Customize change is logged first.
        if (session.eqReapplied) return
        if (session.model.supportsCustomEq && !session.eqReadDone) {
            return
        }
        session.eqReapplied = true
        loadEqProfile(session)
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
                                "enabled=${session.eqSavedEnabled} " +
                                "readBands=${session.eqBands}"
                        )
                        writeEqPresetBlocking(
                            session, preset, session.eqSavedEnabled
                        )
                    }
                    preset == EQ_CUSTOM_INDEX &&
                        session.model.supportsCustomEq &&
                        saved != null -> {
                        // Round 583: reselect Custom even when
                        // the table already matches. Matching
                        // bands do not prove EQUALIZER still
                        // selects Custom after a power cycle;
                        // the old skip left a preset sounding
                        // while the UI showed Tùy chỉnh.
                        Log.i(
                            TAG,
                            "Buds EQ reapply custom saved=$saved " +
                                "readBands=${session.eqBands}"
                        )
                        writeCustomEqBlocking(session, saved)
                    }
                    !session.eqSavedEnabled &&
                        !session.model.supportsCustomEq -> {
                        // Legacy EQ off is a saved selection too.
                        writeEqPresetBlocking(session, null, false)
                    }
                    else -> Log.i(
                        TAG,
                        "Buds EQ reapply skipped, nothing saved"
                    )
                }
            }
        }
    }

    private fun eqSession(
        address: String,
        model: GalaxyBudsModel
    ): Session? = liveSession(address, model)
        ?.takeIf {
            model.hasFeature(GalaxyBudsFeature.EQUALIZER)
        }?.also { loadEqProfile(it) }

    /**
     * Round 355: a preset tap must not die because the SPP
     * session is mid-reconnect or bound to the twin address.
     * Start/reuse the session and wait briefly for it; the
     * Dart side coalesces rapid taps to the latest preset,
     * so this wait cannot queue a stale sequence.
     */
    private fun awaitEqSession(
        context: Context,
        address: String,
        model: GalaxyBudsModel,
        timeoutMs: Long = 4_000L
    ): Session? {
        eqSession(address, model)?.let { return it }
        ensureSession(context, address, model)
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            eqSession(address, model)?.let { return it }
            runCatching { Thread.sleep(100L) }
        }
        return eqSession(address, model)
    }

    /** Saved EQ profile without a live session, so a
     * reconnecting read never reports preset=null and
     * erases the selection already on screen. */
    private fun prefsEqState(
        model: GalaxyBudsModel,
        error: String?
    ): GalaxyBudsEqState {
        val probe = Session("", model)
        loadEqProfile(probe)
        return GalaxyBudsEqState(
            supported = model.hasFeature(
                GalaxyBudsFeature.EQUALIZER
            ),
            connected = false,
            bands = probe.eqSavedBands,
            presetBands = if (probe.eqPresetTable.isEmpty()) {
                emptyList()
            } else {
                listOf(List(9) { 0 }) + probe.eqPresetTable
            },
            savedBands = probe.eqSavedBands,
            preset = probe.eqSavedPreset,
            enabled = probe.eqSavedEnabled,
            ownership = probe.eqOwnership,
            confirmed = false,
            error = error
        )
    }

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
            if (!model.hasFeature(GalaxyBudsFeature.EQUALIZER)) {
                onDone(prefsEqState(model, "unsupported_model"))
                return
            }
            ensureSession(context, address, model)
            if (!refresh) {
                onDone(prefsEqState(model, "no_session"))
                return
            }
            executor.execute {
                val awaited = awaitEqSession(
                    context, address, model, timeoutMs = 2_500L
                )
                if (awaited == null) {
                    onDone(prefsEqState(model, "no_session"))
                } else if (!model.supportsCustomEq ||
                    awaited.eqReadDone
                ) {
                    onDone(
                        sessionEqState(
                            awaited,
                            confirmed = awaited.eqReadDone
                        )
                    )
                } else {
                    synchronized(awaited.eqLock) {
                        if (!awaited.eqReadDone) {
                            readCustomEqBlocking(awaited)
                        }
                        onDone(
                            sessionEqState(
                                awaited,
                                confirmed = awaited.eqReadDone
                            )
                        )
                    }
                }
            }
            return
        }
        // Round 287: entering Equalizer must not queue behind a
        // fresh CUSTOM_EQUALIZE_RECV every time. The persistent
        // session already read EQ on connect and owns every
        // later change, so cached state is authoritative until
        // reconnect. Only a session that has never read EQ
        // performs the blocking read, on the executor.
        if (!model.supportsCustomEq) {
            // Preset-only: no CUSTOM_EQUALIZE_RECV exists;
            // saved preset selection is the honest state.
            onDone(sessionEqState(session, confirmed = false))
            return
        }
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

    internal fun canEditCustomEq(
        preset: Int?,
        enabled: Boolean,
        explicitCustomSelection: Boolean
    ): Boolean = explicitCustomSelection ||
        (enabled && preset == EQ_CUSTOM_INDEX)

    fun applyCustomEq(
        context: Context,
        address: String,
        model: GalaxyBudsModel,
        bands: List<Int>,
        explicitCustomSelection: Boolean = false,
        onDone: (GalaxyBudsEqState) -> Unit
    ) {
        ensureLoaded(context)
        if (!model.supportsCustomEq || bands.size != 9) {
            onDone(
                prefsEqState(
                    model,
                    if (bands.size != 9) "bad_bands"
                    else "unsupported_model"
                )
            )
            return
        }
        executor.execute {
            val session = awaitEqSession(context, address, model)
            if (session == null) {
                // Round 583: persist the desired Custom
                // profile even with no session, like preset
                // taps already did. Returning prefs without
                // saving forgot the edit on reconnect.
                val probe = Session(address, model)
                loadEqProfile(probe)
                if (canEditCustomEq(
                        probe.eqSavedPreset,
                        probe.eqSavedEnabled,
                        explicitCustomSelection
                    )
                ) {
                    probe.eqSavedBands = bands.map {
                        it.coerceIn(-10, 10)
                    }
                    probe.eqSavedPreset = EQ_CUSTOM_INDEX
                    probe.eqSavedEnabled = true
                    probe.eqOwnership = true
                    saveEqProfile(probe)
                }
                ensureSession(context, address, model)
                onDone(prefsEqState(model, "no_session"))
                return@execute
            }
            synchronized(session.eqLock) {
                loadEqProfile(session)
                // Round 577: slider edits in another mode must
                // keep that mode and never write Custom. Only
                // explicitly tapping Tùy chỉnh may switch here.
                if (!canEditCustomEq(
                        session.eqSavedPreset,
                        session.eqSavedEnabled,
                        explicitCustomSelection
                    )
                ) {
                    onDone(
                        sessionEqState(session, confirmed = false)
                            .copy(error = "custom_not_selected")
                    )
                    return@synchronized
                }
                // Never overwrite blindly: read current first.
                if (!session.eqReadDone &&
                    readCustomEqBlocking(session) == null
                ) {
                    // Persist desired bands for reapply after
                    // a successful read on reconnect; never
                    // write blindly, never forget the edit.
                    session.eqSavedBands = bands.map {
                        it.coerceIn(-10, 10)
                    }
                    session.eqSavedPreset = EQ_CUSTOM_INDEX
                    session.eqSavedEnabled = true
                    session.eqOwnership = true
                    saveEqProfile(session)
                    onDone(
                        sessionEqState(session, confirmed = false)
                            .copy(error = "read_failed")
                    )
                    return@synchronized
                }
                val written = writeCustomEqBlocking(session, bands)
                // Save on send intent (Samsung order), even
                // when the socket write fails transiently:
                // maybeReapplyEq lands it on reconnect and
                // Custom is never forgotten. Readback
                // confirmation travels in `confirmed`.
                session.eqSavedBands = bands.map {
                    it.coerceIn(-10, 10)
                }
                session.eqSavedPreset = EQ_CUSTOM_INDEX
                session.eqSavedEnabled = true
                session.eqOwnership = true
                saveEqProfile(session)
                onDone(
                    sessionEqState(
                        session,
                        confirmed = written &&
                            session.eqLastWriteConfirmed
                    ).copy(
                        error = if (written) null
                        else "write_failed"
                    )
                )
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
        if (!model.hasFeature(GalaxyBudsFeature.EQUALIZER) ||
            GalaxyBudsCommandPolicy.eqWirePayload(
                model, presetIndex, enabled
            ) == null
        ) {
            onDone(prefsEqState(model, "unsupported_preset"))
            return
        }
        executor.execute {
            val session = awaitEqSession(context, address, model)
            if (session == null) {
                // Round 581: a preset tap is a saved selection
                // even while SPP reconnects. Persist it (Custom
                // bands untouched) and reapply on reconnect;
                // reporting no_session used to bounce the pill
                // back to Custom and look unselectable.
                val probe = Session(address, model)
                loadEqProfile(probe)
                probe.eqSavedPreset = presetIndex
                probe.eqSavedEnabled = enabled
                probe.eqOwnership = true
                saveEqProfile(probe)
                ensureSession(context, address, model)
                onDone(prefsEqState(model, "no_session"))
                return@execute
            }
            synchronized(session.eqLock) {
                loadEqProfile(session)
                // Save the selection first, like Samsung's
                // preference order. A failed socket write must
                // not erase the tap: maybeReapplyEq sends the
                // saved preset on the next connection. Custom
                // bands are never touched here.
                session.eqSavedPreset = presetIndex
                session.eqSavedEnabled = enabled
                session.eqOwnership = true
                saveEqProfile(session)
                // REA jellymgr: preset selection sends msg
                // 134 directly. It must not queue behind a
                // CUSTOM_EQUALIZE_RECV read (4s, and a failed
                // read used to swallow the tap entirely).
                val written = writeEqPresetBlocking(
                    session, presetIndex, enabled
                )
                onDone(
                    sessionEqState(
                        session,
                        confirmed = written &&
                            session.eqLastWriteConfirmed
                    ).copy(
                        error = if (written) null
                        else "write_failed"
                    )
                )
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
            ?.takeIf { model.supportsCustomEq }
        if (session == null) {
            onDone(
                GalaxyBudsEqState(
                    supported = model.hasFeature(GalaxyBudsFeature.CUSTOM_EQUALIZER),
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
    ): GalaxyBudsEqState {
        loadEqProfile(session)
        return GalaxyBudsEqState(
            supported = true,
            connected = session.alive,
            bands = session.eqBands,
            // RECV omits flat Balanced; prepend it so index
            // matches Samsung preset order
            // 0=Balanced..5=Treble boost.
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
    }

    @Volatile private var appContext: Context? = null
    private var loadedPersisted = false
    @Volatile private var socketMethodsLoaded = false

    /**
     * Round 296: the preferred socket method survives process
     * restarts, so the first connect after a restart does not
     * retry the refused secure socket on the owner's Buds3.
     */
    private fun loadPreferredSocketMethods(context: Context) {
        if (socketMethodsLoaded) return
        synchronized(preferredSocketMethod) {
            if (socketMethodsLoaded) return
            socketMethodsLoaded = true
            runCatching {
                context.getSharedPreferences(
                    "buds_socket", Context.MODE_PRIVATE
                ).all.forEach { (address, value) ->
                    (value as? String)?.let { method ->
                        preferredSocketMethod.putIfAbsent(address, method)
                    }
                }
            }
            Log.i(
                TAG,
                "Buds preferred socket methods loaded: " +
                    preferredSocketMethod.keys.map { it.takeLast(5) }
            )
        }
    }

    private fun persistPreferredSocketMethod(
        context: Context,
        address: String,
        method: String
    ) {
        runCatching {
            context.getSharedPreferences(
                "buds_socket", Context.MODE_PRIVATE
            ).edit().putString(address, method).apply()
        }
    }

    @Synchronized
    fun ensureLoaded(context: Context) {
        Log.i(TAG, "Buds snapshot ensureLoaded loaded=$loadedPersisted cache=${cache.keys}")
        appContext = context.applicationContext
        loadPreferredSocketMethods(context)
        if (loadedPersisted) return
        loadedPersisted = true
        val prefs = context.getSharedPreferences(
            "buds_snapshot", Context.MODE_PRIVATE
        )
        prefs.all.forEach { (address, value) ->
            val parts = (value as? String)?.split("|") ?: return@forEach
            if (parts.size < 6) return@forEach
            runCatching {
                val persistedModel =
                    GalaxyBudsModel.valueOf(parts[0])
                cache[address] = GalaxyBudsSnapshot(
                    address = address,
                    model = persistedModel,
                    batteryLeft = parts[1].toIntOrNull(),
                    batteryRight = parts[2].toIntOrNull(),
                    // A model that never reports case battery
                    // (original Buds) must not resurrect a
                    // stale persisted case percent.
                    batteryCase = if (persistedModel.reportsCaseBattery) {
                        parts[3].toIntOrNull()
                    } else {
                        null
                    },
                    noiseMode = parts[4].takeIf { it.isNotEmpty() }
                        ?.let { GalaxyBudsNoiseMode.valueOf(it) },
                    readAtElapsedMs = parts[5].toLongOrNull() ?: 0L,
                    chargingLeft = parts.getOrNull(6)?.toBoolean() ?: false,
                    chargingRight = parts.getOrNull(7)?.toBoolean() ?: false,
                    chargingCase = persistedModel.reportsCaseBattery &&
                        (parts.getOrNull(8)?.toBoolean() ?: false),
                    connectedLeft = parts.getOrNull(9)?.toBoolean()
                        ?: (parts[1].toIntOrNull() != null),
                    connectedRight = parts.getOrNull(10)?.toBoolean()
                        ?: (parts[2].toIntOrNull() != null),
                    connectedCase = persistedModel.reportsCaseBattery &&
                        (parts.getOrNull(11)?.toBoolean()
                            ?: (parts[3].toIntOrNull() != null)),
                    wearingLeft = parts.getOrNull(12)?.toBoolean() ?: false,
                    wearingRight = parts.getOrNull(13)?.toBoolean() ?: false,
                    inCaseLeft = parts.getOrNull(14)?.toBoolean() ?: false,
                    inCaseRight = parts.getOrNull(15)?.toBoolean() ?: false,
                    placementLeft = parts.getOrNull(16)?.toIntOrNull(),
                    placementRight = parts.getOrNull(17)?.toIntOrNull(),
                    // A persisted snapshot is never a live session
                    // and never live detail (Round 296): on scan /
                    // ACL the pill is provisional (name + stack
                    // battery) until this connection's first
                    // status frame, so stale L/R never poses as
                    // current. parts[18] (old detailKnown) is
                    // intentionally not restored.
                    sessionConnected = false,
                    detailKnown = false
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
        // Round 396: scan address churn during an open-lid
        // flap must not erase the snapshot being held through
        // disconnect grace.
        val snapshot = cache[address]
        if (disconnectGraceTokens.containsKey(address) ||
            (snapshot != null &&
                openCaseBleFresh(snapshot, address)) ||
            (snapshotCanHold(snapshot) &&
                snapshot?.sessionLostAtElapsedMs?.let {
                    it > 0L && SystemClock.elapsedRealtime() - it <
                        GalaxyBudsDisconnectPolicy.GRACE_MS
                } == true)
        ) {
            return
        }
        cache.remove(address)
    }

    /**
     * Round 296 confirmation-gated pending overlay. A tap only
     * records the pending target (segment fill animation); it
     * never mutates cache.noiseMode. The cached mode changes
     * only when the buds report it, so the segment turns solid
     * only on Confirmed and reverts on AckOnly/Timeout/Failed.
     * Every tap carries a generation token, keyed by the
     * resolved (classic) address: a stale callback clearing its
     * own generation can never clear a newer tap's overlay, and
     * a busy/queued tap never clears the in-flight one.
     */
    private data class PendingNoiseOverlay(
        val model: GalaxyBudsModel,
        val mode: GalaxyBudsNoiseMode,
        // Round 307: confirmed mode the blue thumb slides away
        // from, captured at tap time before any confirmation.
        val fromMode: GalaxyBudsNoiseMode?,
        val generation: Long,
        // Round 314: when a reverse tap is accepted after the
        // cooldown while the previous switch is still holding
        // at 87%, the new slide starts from the thumb's actual
        // position instead of jumping to the previous target.
        val startProgress: Float = 0f,
        @Volatile var progress: Float = startProgress,
        // Round 376: once Buds confirm, the arrival driver
        // owns progress; the travel driver must not write
        // it back toward the 87% hold and make the bar jump.
        @Volatile var arriving: Boolean = false,
        // Round 430: four-mode two-step Now Bar swaps
        // to the a75 arrival AVD 100ms before the hold,
        // before the home arrival edge (arriving) fires
        // at the normal lead, so home timing is
        // unchanged and no drawable restart lands at
        // station entry. The variant is sticky so a
        // later capsule refresh cannot re-pick a87 and
        // restart the slot mid-arrival.
        @Volatile var nowBarArriving: Boolean = false,
        @Volatile var nowBarArrivalVariant: Float? = null,
        // Round 380: travel velocity at confirmation, so
        // the arrival leg continues at the same speed
        // instead of dropping to zero and stuttering.
        @Volatile var progressVelocityPerSec: Float = 0f,
        // Round 383: tap time, so an early confirmation
        // waits for the bar to reach the destination edge
        // hold before the arrival/button-blue post.
        val startedAtElapsedMs: Long =
            SystemClock.elapsedRealtime(),
        // Round 417: display-order stop indices, so the
        // travel/arrival durations scale by travelled
        // steps exactly like home and the Now Bar AVDs.
        val modeCount: Int = 2,
        val fromIndex: Int = 0,
        val targetIndex: Int = 1
    ) {
        val steps: Int
            get() = kotlin.math.abs(targetIndex - fromIndex)
                .coerceAtLeast(1)
    }

    private val pendingNoiseOverlays =
        ConcurrentHashMap<String, PendingNoiseOverlay>()
    private val pendingNoiseGeneration = AtomicLong(0L)

    // Round 309: rest interval between mode switches, like
    // Samsung. The 0..100% slide takes 400ms (REA One UI 8
    // slider); taps are then rested for the remainder of a
    // 1s cooldown from the accepted tap, so Tắt/ANC cannot
    // be switched rapidly back and forth. Taps inside the
    // cooldown are ignored, never queued into a later switch.
    const val NOISE_SWITCH_COOLDOWN_MS = 1_000L
    private val lastNoiseTapAtElapsedMs =
        ConcurrentHashMap<String, Long>()

    private fun pendingKey(
        address: String,
        model: GalaxyBudsModel?
    ): String = when {
        model != null -> resolveAddress(address, model)
        cache[address] != null -> resolveAddress(
            address, cache[address]!!.model
        )
        else -> address
    }

    // Round 317: overlay lookup is twin-proof. Home and Now
    // Bar may hold different scan addresses for one pair; if
    // the resolved key misses, the model's in-flight overlay
    // is still the one both surfaces must animate.
    private fun pendingOverlay(
        address: String,
        model: GalaxyBudsModel?
    ): PendingNoiseOverlay? =
        pendingNoiseOverlays[pendingKey(address, model)]
            ?: pendingNoiseOverlays[address]
            ?: pendingNoiseOverlays.values.firstOrNull {
                model == null || model == GalaxyBudsModel.UNKNOWN ||
                    it.model == model
            }

    /** Starts the pending overlay; returns its generation. */
    fun beginPendingNoiseMode(
        address: String,
        model: GalaxyBudsModel,
        mode: GalaxyBudsNoiseMode
    ): Long {
        val generation = pendingNoiseGeneration.incrementAndGet()
        val key = pendingKey(address, model)
        // Round 312 (owner report): ANC->Tắt stuck while
        // Tắt->ANC was fine. Tapping Tắt while the ANC switch
        // was still pending captured fromMode from the cache
        // (still Tắt), so target == from and the thumb never
        // slid. The thumb's visual start is the previous
        // overlay's target when one is in flight.
        val previous = pendingOverlay(address, model)
        val fromMode = previous?.mode
            ?: if (GalaxyBudsSimulator.isSimulated(address)) {
                GalaxyBudsSimulator.noiseMode
            } else {
                bestSnapshot(model, address)?.noiseMode
            }
        // Round 417: stop indices in display order (the
        // old OFF/ANC/AMBIENT/ADAPTIVE code order is not
        // the 3/4-mode slider order, so a reverse tap
        // computed its start position in the wrong space
        // and the bar jumped). Unknown modes fall back to
        // a one-step switch for timing only.
        val ordered = GalaxyBudsNoiseSliderGeometry
            .orderedModes(model.noiseModes)
        val targetIndex = ordered.indexOf(mode)
            .takeIf { it >= 0 } ?: 1
        val fromIndex = fromMode?.let { ordered.indexOf(it) }
            ?.takeIf { it >= 0 } ?: (targetIndex - 1)
            .coerceAtLeast(0)
        val startProgress = if (previous != null &&
            mode != fromMode && targetIndex != fromIndex
        ) {
            val thumbPosition = previous.fromIndex +
                (previous.targetIndex - previous.fromIndex) *
                previous.progress
            ((thumbPosition - fromIndex) /
                (targetIndex - fromIndex).toFloat())
                .coerceIn(0f, 0.87f)
        } else {
            0f
        }
        // Round 384: previous switch deferred posts are
        // obsolete the moment this tap is accepted.
        LiveUpdateNotifier.cancelBudsCapsuleDeferredPosts()
        pendingNoiseOverlays[key] = PendingNoiseOverlay(
            model, mode, fromMode, generation, startProgress,
            modeCount = ordered.size.coerceIn(2, 4),
            fromIndex = fromIndex,
            targetIndex = targetIndex
        )
        lastNoiseTapAtElapsedMs[key] =
            SystemClock.elapsedRealtime()
        notifyNoiseOverlayChanged(key, address)
        return generation
    }

    /**
     * Milliseconds of switch cooldown left for a new tap, or
     * 0 when the tap may proceed. A duplicate tap on the mode
     * already switching is also rested.
     */
    fun noiseTapCooldownRemainingMs(
        address: String,
        model: GalaxyBudsModel,
        mode: GalaxyBudsNoiseMode
    ): Long {
        val key = pendingKey(address, model)
        return GalaxyBudsNoiseFramePolicy.cooldownRemainingMs(
            lastNoiseTapAtElapsedMs[key]
                ?: lastNoiseTapAtElapsedMs[address],
            SystemClock.elapsedRealtime(),
            NOISE_SWITCH_COOLDOWN_MS,
            duplicateTarget =
                pendingOverlay(address, model)?.mode == mode
        )
    }

    /**
     * Round 314: cooldown left before either surface (Galaxy
     * Buds home or Now Bar) may accept another switch. Both
     * surfaces share this one rest interval, so a switch made
     * in the app also rests the Now Bar and vice versa.
     */
    fun noiseCooldownRemainingMs(
        address: String,
        model: GalaxyBudsModel? = null
    ): Long {
        val key = pendingKey(address, model)
        return GalaxyBudsNoiseFramePolicy.cooldownRemainingMs(
            lastNoiseTapAtElapsedMs[key]
                ?: lastNoiseTapAtElapsedMs[address],
            SystemClock.elapsedRealtime(),
            NOISE_SWITCH_COOLDOWN_MS,
            duplicateTarget = false
        )
    }

    fun pendingGeneration(
        address: String,
        model: GalaxyBudsModel? = null
    ): Long = pendingOverlay(address, model)?.generation ?: 0L

    /**
     * Round 314: home listeners only receive snapshot events,
     * so an overlay beginning/clearing (from either surface)
     * explicitly wakes them; the home map then carries the
     * pending target/from/progress and shared cooldown.
     */
    private fun notifyNoiseOverlayChanged(
        key: String,
        address: String
    ) {
        val snapshot = cache[key] ?: cache[address]
        eventListeners.forEach { listener ->
            runCatching { listener(snapshot) }
        }
        homeEventListeners.forEach { listener ->
            runCatching { listener(snapshot) }
        }
    }

    private fun refreshNoiseCapsule(context: Context) {
        runCatching {
            val devices = mergeInto(
                ConnectedDeviceScanner.scan(context)
            )
            LiveUpdateNotifier.refreshConnectedDevicesCapsule(
                context, ConverterPrefs(context), devices
            )
        }
    }

    // Round 380: animation frames arrive on vsync (main
    // thread); capsule bitmap/notify work runs on one
    // background thread, coalesced so a slow frame can
    // never queue stale frames behind it. The refresh
    // re-reads live pending progress at execution time.
    private val capsuleFrameExecutor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "buds-capsule-frame").apply {
                isDaemon = true
            }
        }
    private val capsuleFrameRunning = AtomicBoolean(false)
    private val capsuleFrameDirty = AtomicBoolean(false)

    // Round 386: urgent travel/arrival posts get their
    // own single thread so they never queue behind an
    // ordinary coalesced refresh (scan fallback, battery
    // update) that happens to be building when the bar
    // reaches the station.
    private val capsuleUrgentExecutor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "buds-capsule-urgent").apply {
                isDaemon = true
            }
        }

    private fun refreshNoiseCapsuleFrameNow(context: Context) {
        runCatching {
            if (!LiveUpdateNotifier
                    .refreshConnectedDevicesCapsuleCached(context)
            ) {
                refreshNoiseCapsule(context)
            }
        }
    }

    private fun refreshNoiseCapsuleFrame(
        context: Context,
        urgent: Boolean = false
    ) {
        if (urgent) {
            capsuleUrgentExecutor.execute {
                refreshNoiseCapsuleFrameNow(context)
            }
            return
        }
        // Round 385: urgent travel/arrival/settled posts
        // use the same latest-wins coalescer as ordinary
        // frames. The old urgent path submitted to the
        // cached SPP pool; when capsulePostLock was busy,
        // repeated switches created/blocked more threads
        // behind stale refreshes. One running refresh plus
        // one dirty rerun is enough because every pass
        // re-reads live pending/confirmed state, and the
        // rerun therefore carries arrival/settled if it
        // landed while travel was building.
        capsuleFrameDirty.set(true)
        if (!capsuleFrameRunning.compareAndSet(false, true)) return
        capsuleFrameExecutor.execute {
            try {
                while (capsuleFrameDirty.getAndSet(false)) {
                    runCatching {
                        if (!LiveUpdateNotifier
                                .refreshConnectedDevicesCapsuleCached(
                                    context
                                )
                        ) {
                            refreshNoiseCapsule(context)
                        }
                    }
                }
            } finally {
                capsuleFrameRunning.set(false)
                if (capsuleFrameDirty.get()) {
                    refreshNoiseCapsuleFrame(context, urgent)
                }
            }
        }
    }

    /**
     * Round 314/380: one vsync animation driver for both
     * surfaces. Choreographer frame callbacks run on the
     * display's real refresh cadence (60/90/120Hz) with
     * frame timestamps, instead of Thread.sleep(frameMs)
     * drifting off vsync. The bar eases to the 87%
     * confirmation hold; 100% is set only by
     * [finishPendingNoiseMode] on real confirmation.
     * Now Bar capsule frames refresh at the 50ms animation
     * post cadence (Round 380) so the blue bar is visible
     * without flooding notify().
     */
    fun drivePendingNoiseAnimation(
        context: Context,
        address: String,
        model: GalaxyBudsModel,
        generation: Long
    ) {
        val appContext = context.applicationContext
        val overlay = pendingOverlay(address, model)
        if (overlay?.generation != generation) return
        val startProgress = overlay.startProgress.coerceIn(0f, 0.87f)
        val refreshRate = runCatching {
            appContext.getSystemService(DisplayManager::class.java)
                ?.displays?.firstOrNull()?.refreshRate
        }.getOrNull() ?: 60f
        // Round 417: travel duration scales by travelled
        // steps, matching home and the Now Bar AVD.
        val durationMs = (GalaxyBudsNoiseSliderGeometry
            .noiseTravelDurationMs(
                overlay.modeCount, overlay.steps
            ).toFloat() *
            (0.87f - startProgress) / 0.87f)
            .toLong().coerceAtLeast(16L)
        Log.i(
            TAG,
            "Buds noise slide fps=$refreshRate vsync " +
                "postInterval=" +
                "${GalaxyBudsCapsulePostPolicy.NOISE_ANIMATION_POST_INTERVAL_MS}ms " +
                "start=$startProgress"
        )
        // Round 383: post the travel drawable now, not on
        // the first vsync/background frame. If the begin
        // listener already posted it, host-train suppression
        // dedupes this refresh without restarting the AVD.
        refreshNoiseCapsuleFrame(appContext, urgent = true)
        // Round 414: 3/4 modes host-animate like two modes.
        val hostTrain = model.noiseModes.size in 2..4
        Handler(Looper.getMainLooper()).post {
            var startFrameNs = 0L
            var lastCapsuleFrameNs = 0L
            var lastProgress = startProgress
            var lastFrameNs = 0L
            lateinit var callback: Choreographer.FrameCallback
            callback = Choreographer.FrameCallback { frameTimeNs ->
                if (!isPendingNoiseGeneration(
                        address, model, generation
                    ) || overlay.arriving
                ) {
                    return@FrameCallback
                }
                if (startFrameNs == 0L) {
                    // Round 409: anchor to the tap, not the
                    // first frame. A busy first-connect main
                    // thread delays Choreographer; anchoring
                    // to that late frame replayed the whole
                    // travel in slow motion (stuck bar).
                    val lateMs = (SystemClock.elapsedRealtime() -
                        overlay.startedAtElapsedMs).coerceAtLeast(0L)
                    startFrameNs = frameTimeNs - lateMs * 1_000_000L
                    lastFrameNs = frameTimeNs
                }
                val elapsedMs =
                    (frameTimeNs - startFrameNs) / 1_000_000L
                val t = (elapsedMs.toFloat() / durationMs)
                    .coerceIn(0f, 1f)
                // Round 421: braked travel curve, exactly
                // like the home controller and host AVD,
                // so the arriving edge cannot snap the
                // home bar to a different position/speed.
                val segmentStart = startProgress / 0.87f
                val progress = startProgress +
                    (0.87f - startProgress) *
                    GalaxyBudsNoiseSliderGeometry
                        .travelSegmentFraction(segmentStart, t)
                val dtSec =
                    (frameTimeNs - lastFrameNs) / 1_000_000_000f
                if (dtSec > 0f) {
                    overlay.progressVelocityPerSec =
                        (progress - lastProgress) / dtSec
                }
                lastProgress = progress
                lastFrameNs = frameTimeNs
                setPendingProgress(
                    address, model, generation, progress
                )
                val capsuleDue = lastCapsuleFrameNs == 0L ||
                    frameTimeNs - lastCapsuleFrameNs >=
                    GalaxyBudsCapsulePostPolicy
                        .NOISE_ANIMATION_POST_INTERVAL_MS * 1_000_000L
                // Round 384: two-mode Now Bar animates in
                // SystemUI. Intermediate capsule refreshes
                // were suppressed only after lock/IPC/log
                // work and could starve arrival; progress
                // still updates for Galaxy Buds home.
                if (!hostTrain && (t >= 1f || capsuleDue)) {
                    lastCapsuleFrameNs = frameTimeNs
                    refreshNoiseCapsuleFrame(appContext)
                }
                if (t < 1f) {
                    Choreographer.getInstance()
                        .postFrameCallback(callback)
                }
            }
            Choreographer.getInstance().postFrameCallback(callback)
        }
    }

    /**
     * Round 314: one confirmation finish for both surfaces.
     * If the command outcome did not confirm, keep the bar
     * at the 87% hold, ask for fresh status and watch the
     * shared cache for up to 3s; the arrival leg runs only
     * once the confirmed mode equals the target, in both
     * directions. Only a genuine failure after that window
     * reverts to the confirmed mode. [onFinished] receives
     * whether the target mode is really on.
     */
    fun finishPendingNoiseMode(
        context: Context,
        address: String,
        model: GalaxyBudsModel,
        mode: GalaxyBudsNoiseMode,
        generation: Long,
        outcome: GalaxyBudsNoiseOutcome,
        onFinished: (Boolean) -> Unit = {}
    ) {
        val appContext = context.applicationContext
        Thread {
            var confirmed = false
            try {
                confirmed =
                    outcome.result ==
                        GalaxyBudsNoiseResult.Confirmed ||
                        outcome.snapshot?.noiseMode == mode ||
                        confirmedNoiseMode(address, model) == mode
                if (!confirmed &&
                    outcome.result != GalaxyBudsNoiseResult.Busy
                ) {
                    refreshAsync(
                        appContext, address, model, force = true
                    )
                    var waitedMs = 0L
                    while (!confirmed && waitedMs < 3_000L &&
                        isPendingNoiseGeneration(
                            address, model, generation
                        )
                    ) {
                        // Round 383: 50ms poll so a late
                        // confirmation starts arrival promptly
                        // instead of up to 200ms after it lands.
                        Thread.sleep(50)
                        waitedMs += 50
                        confirmed =
                            confirmedNoiseMode(address, model) == mode
                    }
                }
                // Round 381: arrival rendering must never
                // strand the pending overlay. Any failure or
                // a Choreographer that never fires still
                // clears this generation and posts settled.
                runCatching {
                if (confirmed && isPendingNoiseGeneration(
                        address, model, generation
                    )
                ) {
                    val overlay = pendingOverlay(address, model)
                    if (overlay != null &&
                        overlay.generation == generation
                    ) {
                        // Round 380: arrival leg on vsync from
                        // the bar's actual position, carrying
                        // its travel velocity into the station
                        // (no velocity drop to zero at
                        // confirmation). Home is woken once on
                        // the arriving edge and interpolates
                        // locally; Now Bar refreshes at the
                        // 50ms animation cadence.
                        // Round 386: if Buds confirm before
                        // the travel leg reaches the edge hold,
                        // start the arrival post one lead
                        // before the hold, anchored at when
                        // the travel drawable was actually
                        // notified (the host bar runs from
                        // then, not from the tap). Waiting
                        // out the full travel and only then
                        // building/posting parked the head at
                        // the hold for the whole build +
                        // notify + apply latency. Late
                        // confirmation waits nothing and swaps
                        // immediately from the hold.
                        val travelTotalMs =
                            (GalaxyBudsNoiseSliderGeometry
                                .noiseTravelDurationMs(
                                    overlay.modeCount,
                                    overlay.steps
                                ).toFloat() *
                                (0.87f - overlay.startProgress
                                    .coerceIn(0f, 0.87f)) / 0.87f)
                                .toLong()
                        val travelPostedAtMs = LiveUpdateNotifier
                            .budsTrainTravelPostedAtElapsedMs()
                            ?.takeIf {
                                it >= overlay.startedAtElapsedMs
                            }
                        val travelStartMs = travelPostedAtMs
                            ?: overlay.startedAtElapsedMs
                        // Round 430: four-mode two-step
                        // jumps post the Now Bar a75 swap
                        // 100ms before the hold (only when
                        // confirmation landed early enough
                        // to wait for that moment; a late
                        // confirmation keeps the normal
                        // hold swap, never jumps back).
                        val twoStepEarlySwap =
                            overlay.modeCount == 4 &&
                                overlay.steps == 2 &&
                                overlay.startProgress <= 0f &&
                                travelStartMs + travelTotalMs -
                                GalaxyBudsNoiseSliderGeometry
                                    .TWO_STEP_ARRIVAL_POST_LEAD_MS >
                                SystemClock.elapsedRealtime()
                        val arrivalPostAtMs = travelStartMs +
                            travelTotalMs -
                            GalaxyBudsNoiseSliderGeometry
                                .ARRIVAL_POST_LEAD_MS
                        val firstPostAtMs = if (twoStepEarlySwap) {
                            travelStartMs + travelTotalMs -
                                GalaxyBudsNoiseSliderGeometry
                                    .TWO_STEP_ARRIVAL_POST_LEAD_MS
                        } else {
                            arrivalPostAtMs
                        }
                        val travelWaitMs = firstPostAtMs -
                            SystemClock.elapsedRealtime()
                        Log.i(
                            TAG,
                            "Buds noise arrival schedule " +
                                "travelPostedAgeMs=" +
                                "${travelPostedAtMs?.let { SystemClock.elapsedRealtime() - it }} " +
                                "waitMs=$travelWaitMs " +
                                "earlySwap=$twoStepEarlySwap " +
                                "leadMs=${GalaxyBudsNoiseSliderGeometry.ARRIVAL_POST_LEAD_MS}"
                        )
                        if (travelWaitMs > 0L) {
                            Thread.sleep(travelWaitMs)
                        }
                        if (!isPendingNoiseGeneration(
                                address, model, generation
                            )
                        ) {
                            return@runCatching
                        }
                        if (twoStepEarlySwap) {
                            overlay.nowBarArrivalVariant = 0.75f
                            overlay.nowBarArriving = true
                            refreshNoiseCapsuleFrameNow(appContext)
                            val homeWaitMs = arrivalPostAtMs -
                                SystemClock.elapsedRealtime()
                            if (homeWaitMs > 0L) {
                                Thread.sleep(homeWaitMs)
                            }
                            if (!isPendingNoiseGeneration(
                                    address, model, generation
                                )
                            ) {
                                return@runCatching
                            }
                        }
                        overlay.arriving = true
                        notifyNoiseOverlayChanged(
                            pendingKey(address, model), address
                        )
                        // Round 386: swap travel->arrival AVD
                        // and flip button colours right here
                        // on the finish thread, inside the
                        // lead window. Queueing behind the
                        // coalesced capsule executor was part
                        // of the parked-at-the-hold delay.
                        // Round 430: the two-step early swap
                        // already posted its AVD; reposting
                        // here would restart it at the hold,
                        // exactly the hitch being removed.
                        if (!twoStepEarlySwap) {
                            refreshNoiseCapsuleFrameNow(appContext)
                        }
                        val startProgress = overlay.progress
                            .coerceIn(0f, 1f)
                        // Round 421: arrival starts at the
                        // travel leg's braked head speed.
                        // The raw travel progress velocity
                        // is far too high here because head
                        // distance per progress jumps at
                        // the hold; it made arrival surge
                        // then crawl.
                        val initialVelocity =
                            GalaxyBudsNoiseSliderGeometry
                                .arrivalInitialProgressVelocity(
                                    overlay.modeCount,
                                    overlay.steps,
                                    startProgress
                                )
                        // Round 417: arrival driver ends
                        // with the home/Now Bar arrival leg,
                        // so pending clears exactly as the
                        // tail enters and post-fill starts
                        // with no cap freeze.
                        val durationMs =
                            GalaxyBudsNoiseSliderGeometry
                                .noiseArrivalDurationMs(
                                    overlay.modeCount,
                                    overlay.steps
                                )
                        val done = CountDownLatch(1)
                        Handler(Looper.getMainLooper()).post {
                            var startFrameNs = 0L
                            var lastCapsuleFrameNs = 0L
                            lateinit var callback:
                                Choreographer.FrameCallback
                            callback =
                                Choreographer.FrameCallback { frameTimeNs ->
                                    if (!isPendingNoiseGeneration(
                                            address, model, generation
                                        )
                                    ) {
                                        done.countDown()
                                        return@FrameCallback
                                    }
                                    if (startFrameNs == 0L) {
                                        startFrameNs = frameTimeNs
                                    }
                                    val elapsedMs =
                                        (frameTimeNs - startFrameNs) /
                                            1_000_000L
                                    val t = (elapsedMs.toFloat() /
                                        durationMs).coerceIn(0f, 1f)
                                    setPendingProgress(
                                        address, model, generation,
                                        GalaxyBudsNoiseSliderGeometry
                                            .arrivalProgress(
                                                startProgress, t,
                                                initialVelocity,
                                                durationMs
                                            )
                                    )
                                    val capsuleDue =
                                        lastCapsuleFrameNs == 0L ||
                                            frameTimeNs -
                                            lastCapsuleFrameNs >=
                                            GalaxyBudsCapsulePostPolicy
                                                .NOISE_ANIMATION_POST_INTERVAL_MS *
                                                1_000_000L
                                    // Round 414: host AVD runs
                                    // arrival; no bitmap frames.
                                    if (model.noiseModes.size !in 2..4 &&
                                        (t >= 1f || capsuleDue)
                                    ) {
                                        lastCapsuleFrameNs =
                                            frameTimeNs
                                        refreshNoiseCapsuleFrame(
                                            appContext
                                        )
                                    }
                                    if (t >= 1f) {
                                        done.countDown()
                                    } else {
                                        Choreographer.getInstance()
                                            .postFrameCallback(callback)
                                    }
                                }
                            Choreographer.getInstance()
                                .postFrameCallback(callback)
                        }
                        done.await(2, TimeUnit.SECONDS)
                    }
                }
                }
                clearPendingNoiseMode(address, model, generation)
                Log.i(
                    TAG,
                    "Buds noise finish: model=$model mode=$mode " +
                        "result=${outcome.result} " +
                        "confirmed=$confirmed gen=$generation"
                )
                if (confirmed &&
                    model.noiseModes.size in 2..4
                ) {
                    // Round 385: arrival already posted the
                    // final colours and the finite host bar
                    // ends invisible. Do not spend a third
                    // notify inside the switch burst; delayed
                    // settled cleanup/verification is
                    // cancelled by the next tap.
                    LiveUpdateNotifier
                        .scheduleBudsCapsuleSettledVerification(
                            appContext, model.noiseModes.size
                        )
                } else {
                    // Round 383: settled/revert frame from
                    // the cached scan; a full Bluetooth
                    // re-scan here delayed the final state.
                    refreshNoiseCapsuleFrame(
                        appContext, urgent = true
                    )
                    if (GalaxyBudsCapsulePostPolicy
                            .needsSettledVerification(
                                model.noiseModes.size
                            )
                    ) {
                        LiveUpdateNotifier
                            .scheduleBudsCapsuleSettledVerification(
                                appContext, model.noiseModes.size
                            )
                    }
                }
            } finally {
                onFinished(confirmed)
            }
        }.apply { isDaemon = true }.start()
    }

    fun pendingMode(
        address: String,
        model: GalaxyBudsModel? = null
    ): GalaxyBudsNoiseMode? =
        pendingOverlay(address, model)?.mode

    fun hasPendingNoiseMode(): Boolean =
        pendingNoiseOverlays.isNotEmpty()

    /** Round 380: real confirmation landed, arrival leg running. */
    fun pendingArriving(
        address: String,
        model: GalaxyBudsModel? = null
    ): Boolean = pendingOverlay(address, model)?.arriving ?: false

    /** Round 430: Now Bar early a75 swap already posted. */
    fun pendingNowBarArriving(
        address: String,
        model: GalaxyBudsModel? = null
    ): Boolean =
        pendingOverlay(address, model)?.nowBarArriving ?: false

    /** Round 430: sticky Now Bar arrival variant, if pinned. */
    fun pendingNowBarArrivalVariant(
        address: String,
        model: GalaxyBudsModel? = null
    ): Float? =
        pendingOverlay(address, model)?.nowBarArrivalVariant

    fun isPendingNoiseGeneration(
        address: String,
        model: GalaxyBudsModel?,
        generation: Long
    ): Boolean =
        pendingOverlay(address, model)?.generation == generation

    /** Confirmed mode the pending blue thumb slides away from. */
    fun pendingFromMode(
        address: String,
        model: GalaxyBudsModel? = null
    ): GalaxyBudsNoiseMode? =
        pendingOverlay(address, model)?.fromMode

    // Round 312: continuous thumb progress 0..1, driven at
    // the display refresh rate (60-120Hz) by the receiver;
    // 0.87 is the confirmation hold, 1f renders exactly like
    // the confirmed solid segment.
    fun pendingProgress(
        address: String,
        model: GalaxyBudsModel? = null
    ): Float =
        pendingOverlay(address, model)?.progress ?: 0f

    fun setPendingProgress(
        address: String,
        model: GalaxyBudsModel?,
        generation: Long,
        progress: Float
    ) {
        val overlay = pendingOverlay(address, model) ?: return
        if (overlay.generation != generation) return
        // Round 376: progress never moves backwards within
        // one switch, so a late travel frame cannot pull
        // the bar back after confirmation arrival begins.
        overlay.progress = maxOf(
            overlay.progress, progress.coerceIn(0f, 1f)
        )
    }

    /** Confirmed cache mode for [address]/[model], twin-aware. */
    fun confirmedNoiseMode(
        address: String,
        model: GalaxyBudsModel? = null
    ): GalaxyBudsNoiseMode? =
        if (GalaxyBudsSimulator.isSimulated(address)) {
            GalaxyBudsSimulator.noiseMode
        } else {
            bestSnapshot(model, address)?.noiseMode
        }

    /** Clears only the overlay of [generation], never a newer tap. */
    fun clearPendingNoiseMode(
        address: String,
        model: GalaxyBudsModel?,
        generation: Long
    ) {
        val key = pendingKey(address, model)
        val overlay = pendingOverlay(address, model) ?: return
        if (overlay.generation != generation) return
        pendingNoiseOverlays.entries.removeAll { it.value === overlay }
        notifyNoiseOverlayChanged(key, address)
    }

    fun mergeInto(
        devices: List<ConnectedDeviceInfo>
    ): List<ConnectedDeviceInfo> {
        if (!GalaxyBudsSimulator.enabled) {
            // Round 599: tie every scan-seen twin address to
            // its model before merging, so an advertisement
            // on the LE twin proves this pair even after the
            // scan later loses both twins. An UNKNOWN twin
            // beside exactly one known pair is that pair's.
            val knownModels = devices.mapNotNull { it.budsModel }
                .filter { it != GalaxyBudsModel.UNKNOWN }
                .distinct()
            for (device in devices) {
                val model = device.budsModel ?: continue
                val tiedModel = when {
                    model != GalaxyBudsModel.UNKNOWN -> model
                    knownModels.size == 1 -> knownModels.single()
                    else -> continue
                }
                knownAddressesByModel.getOrPut(tiedModel) {
                    ConcurrentHashMap.newKeySet()
                } += device.address
            }
        }
        val merged = devices.map { mergeDevice(it) }
        if (GalaxyBudsSimulator.enabled) return merged
        // Round 639: current audio headphones win over a
        // previously paired/held Galaxy Buds entry.
        val current = CurrentHeadphonesPolicy.filter(merged)
        // Round 598/599: remember detailed open-case entry,
        // then re-add it while scan/profile flap loses pair
        // or leaves only stale/provisional twin. Closed lid /
        // explicit disconnect / sustained BLE silence never
        // resurrects; fresh own-pair BLE holds indefinitely.
        for (device in current) {
            val model = device.budsModel ?: continue
            if (model == GalaxyBudsModel.UNKNOWN) continue
            if (device.hasBudsDetail &&
                (device.budsInCaseLeft ||
                    device.budsInCaseRight) &&
                !device.budsExplicitDisconnect &&
                !device.budsLidClosed &&
                (device.budsSessionConnected ||
                    device.budsSessionGrace)
            ) {
                lastDetailedOpenCaseDevices[model] = device
            }
        }
        val result = current.toMutableList()
        for ((model, held) in lastDetailedOpenCaseDevices) {
            val snapshot = bestSnapshot(model, held.address)
                ?: continue
            val nowMs = SystemClock.elapsedRealtime()
            val sessionAlive = sessions.values.any {
                it.alive && it.model == model
            }
            val bleAgeMs = bleAdvertisementAgeMs(
                snapshot, nowMs, held.address
            )
            val shouldHold =
                GalaxyBudsDisconnectPolicy
                    .shouldHoldOpenCaseDevice(
                        detailKnown = snapshot.detailKnown,
                        lidClosed = snapshot.lidClosed,
                        explicitDisconnect =
                            snapshot.explicitDisconnect,
                        hasLevel = snapshot.batteryLeft != null ||
                            snapshot.batteryRight != null ||
                            snapshot.batteryCase != null,
                        anyInCase = snapshot.inCaseLeft ||
                            snapshot.inCaseRight,
                        sessionAlive = sessionAlive,
                        graceActive =
                            disconnectGraceTokens.containsKey(
                                snapshot.address
                            ),
                        sessionLostAgeMs =
                            snapshot.sessionLostAtElapsedMs
                                .takeIf { it > 0L }
                                ?.let { nowMs - it },
                        bleAdvertisementAgeMs = bleAgeMs
                    )
            if (!shouldHold) {
                if (snapshot.lidClosed ||
                    snapshot.explicitDisconnect ||
                    (bleAgeMs != null && bleAgeMs >=
                        GalaxyBudsDisconnectPolicy
                            .BLE_SILENCE_CONFIRM_MS)
                ) {
                    lastDetailedOpenCaseDevices.remove(
                        model, held
                    )
                }
                continue
            }
            val hasVisibleDetail = result.any { device ->
                device.budsModel == model &&
                    device.hasBudsDetail &&
                    GalaxyBudsCapsuleVisibilityPolicy
                        .isVisible(device)
            }
            if (!hasVisibleDetail) {
                result += mergeDevice(held)
            }
        }
        // Held Buds re-added above has no audio profile;
        // if Tai nghe khác owns it now, it is filtered
        // back out instead of resurrecting the old pair.
        return CurrentHeadphonesPolicy.filter(result)
    }

    private fun mergeDevice(
        device: ConnectedDeviceInfo
    ): ConnectedDeviceInfo {
            // Simulator entry is already complete; never fold
            // a real pair's snapshot into it.
            if (GalaxyBudsSimulator.isSimulated(device.address)) {
                return device
            }
            // Round 637: display-only other headphones never
            // inherit a Buds snapshot. A pair misread as
            // Galaxy Buds UNKNOWN before this round may
            // still have a cached snapshot/session at this
            // address; folding it would resurrect L/R/case
            // detail on a soundcore/JBL/Sony pill.
            if (device.kind ==
                    ConnectedDeviceKind.HEADPHONES &&
                device.budsModel == null
            ) {
                return device
            }
            val snapshot = if (device.budsModel != null) {
                bestSnapshot(device.budsModel, device.address)
            } else {
                cache[device.address]
            } ?: return device
            // Round 296: only live detail (this connection's
            // status frame) folds battery/noise/charging into
            // the scan entry. Before that the pill is
            // provisional — name + stack battery, no invented
            // or stale L/R — and after a disconnect the stale
            // detail no longer poses as current. Fit/find and
            // the lifecycle flags always fold, so Buds home
            // still receives them.
            // Round 305: grace is measured from the session
            // flap/restart moment. Falling back to the last
            // status time made the window already expired for
            // any pair connected longer than 15s.
            val graceBaseMs = if (snapshot.sessionLostAtElapsedMs > 0L) {
                snapshot.sessionLostAtElapsedMs
            } else {
                snapshot.readAtElapsedMs
            }
            // Round 599: detail retention follows the same
            // hold as the entry — grace token, or fresh
            // own-pair BLE for an open case with no total
            // cap — not only 15s from the session loss.
            // Otherwise the held entry re-added by mergeInto
            // merged back to --/--/-- after 15s.
            val sessionGrace = snapshot.detailKnown &&
                !snapshot.explicitDisconnect &&
                !snapshot.sessionConnected &&
                (SystemClock.elapsedRealtime() - graceBaseMs <
                    15_000L ||
                    disconnectGraceTokens.containsKey(
                        snapshot.address
                    ) ||
                    openCaseBleFresh(snapshot, device.address))
            val liveDetail = snapshot.detailKnown &&
                !snapshot.explicitDisconnect &&
                (snapshot.sessionConnected || sessionGrace)
            // Round 342: shown levels/charging first, so the
            // ETA below follows exactly the same visibility
            // rules as the percent it sits beside.
            val shownLeft =
                if (!liveDetail || snapshot.batteryLeft == null ||
                    (snapshot.lidClosed && !snapshot.wearingLeft)
                ) null
                else snapshot.batteryLeft?.takeIf { it > 0 }
            val shownRight =
                if (!liveDetail || snapshot.batteryRight == null ||
                    (snapshot.lidClosed && !snapshot.wearingRight)
                ) null
                else snapshot.batteryRight?.takeIf { it > 0 }
            // Original Buds (2019) never reports a case
            // battery (fridaymgr has no case gauge; manual
            // SM-R170 shows each earbud only, case level is
            // the front LED bands). Gate here too so a stale
            // persisted/mis-identified value can never pose
            // as a real case percent on any surface.
            val shownCase =
                if (!liveDetail || snapshot.lidClosed ||
                    !snapshot.model.reportsCaseBattery
                ) null
                else if (!GalaxyBudsChargingPolicy.showsCaseLevel(
                        snapshot.inCaseLeft,
                        snapshot.inCaseRight,
                        snapshot.batteryLeft,
                        snapshot.batteryRight
                    )
                ) null
                else snapshot.batteryCase?.takeIf { it > 0 }
            val chargingLeft = liveDetail && snapshot.chargingLeft &&
                !(snapshot.lidClosed && !snapshot.wearingLeft)
            val chargingRight = liveDetail && snapshot.chargingRight &&
                !(snapshot.lidClosed && !snapshot.wearingRight)
            val chargingCase = liveDetail && snapshot.chargingCase &&
                !snapshot.lidClosed &&
                snapshot.model.reportsCaseBattery
            // Round 350/352: numeric ETA only after the
            // pair's common 7-day learning clock and 20 clean
            // percent-points in this bucket; before that the
            // part carries the common learning day (same for
            // left/right/case, never dropping when charging,
            // mode or part changes) and both surfaces show
            // "học N/7" in the ETA slot instead of a number
            // nobody has earned yet. A full charging part has
            // no ETA slot, so it shows neither.
            fun eta(
                part: GalaxyBudsBatteryEta.Part,
                level: Int?,
                charging: Boolean,
                active: Boolean
            ): Pair<Int?, Int?> {
                if (!active || level == null ||
                    (charging && level >= 100)
                ) {
                    return null to null
                }
                val bucket = GalaxyBudsBatteryEta.learningBucket(
                    part, charging, snapshot.noiseMode
                )
                val learning = GalaxyBudsBatteryHistory.learningState(
                    appContext, snapshot.model, snapshot.address,
                    GalaxyBudsBatteryEta.learningPart(part, charging),
                    bucket
                )
                if (!learning.ready) return null to learning.day
                val learned = if (
                    GalaxyBudsBatteryEta.estimateUsesLearned(
                        part, charging
                    )
                ) {
                    GalaxyBudsBatteryHistory.learned(
                        appContext, snapshot.model, snapshot.address,
                        GalaxyBudsBatteryEta.learningPart(
                            part, charging
                        ),
                        bucket
                    )
                } else {
                    null
                }
                val minutes = GalaxyBudsBatteryEta.estimateMinutes(
                    snapshot.model, part, level, charging,
                    snapshot.noiseMode, learned?.first,
                    learned?.second ?: 0.0
                )
                return minutes to null
            }
            val etaLeft = eta(
                GalaxyBudsBatteryEta.Part.LEFT, shownLeft,
                chargingLeft, chargingLeft || !snapshot.inCaseLeft
            )
            val etaRight = eta(
                GalaxyBudsBatteryEta.Part.RIGHT, shownRight,
                chargingRight, chargingRight || !snapshot.inCaseRight
            )
            val etaCase = eta(
                GalaxyBudsBatteryEta.Part.CASE, shownCase,
                chargingCase, true
            )
            // Round 167 (owner report): putting the R earbud
            // away still showed R 0% and case 0% instead of
            // hiding them. Round 164 filtered 0 at parse time,
            // but a snapshot cached before that (or any future
            // 0 source) must never reach the pill either, so
            // the merge drops non-positive levels too.
            return device.copy(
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
                budsBatteryLeft = shownLeft,
                budsBatteryRight = shownRight,
                // Round 215: both earbuds charging means the
                // case is closed; hide case percent and pill.
                // Round 272: one earbud charging in the open
                // case keeps its last SPP level (Round 270), so
                // both levels are non-null while the case must
                // still show. The SPP charging flags, not BLE,
                // decide: hide the case only when both earbuds
                // are worn (neither charging) or both are in
                // the closed case (both charging, levels null).
                // Round 304/320/321: case % shows only for
                // an open case holding an earbud with a
                // shown level (shownCase above). Neither
                // earbud in the case (both worn, or the
                // in-case earbud vanished from the status
                // frame when the lid closed over it) hides
                // it at once; a full in-case earbud keeps
                // case % even though it derives no bolt.
                budsBatteryCase = shownCase,
                // Round 197: advertisement mode byte proved
                // unreliable on device (segment stuck on ANC
                // after switching off), so the confirmed
                // snapshot mode owns the segment; the pending
                // overlay (Round 296) only animates the fill.
                budsNoiseMode = snapshot.noiseMode,
                budsChargingLeft = chargingLeft,
                budsChargingRight = chargingRight,
                budsChargingCase = chargingCase,
                // Round 342: ETA beside each shown percent.
                // An earbud sitting in the case not charging
                // (full/idle) gets none; the case estimate is
                // time-to-full while plugged in, else extra
                // listening time it still holds.
                budsEtaLeftMinutes = etaLeft.first,
                budsEtaRightMinutes = etaRight.first,
                budsEtaCaseMinutes = etaCase.first,
                budsEtaLearningLeftDay = etaLeft.second,
                budsEtaLearningRightDay = etaRight.second,
                budsEtaLearningCaseDay = etaCase.second,
                budsConnectedLeft = liveDetail && snapshot.connectedLeft,
                budsConnectedRight = liveDetail && snapshot.connectedRight,
                budsConnectedCase = liveDetail && snapshot.connectedCase &&
                    snapshot.model.reportsCaseBattery,
                budsWearingLeft = (liveDetail || snapshot.lidClosed) &&
                    snapshot.wearingLeft,
                budsWearingRight = (liveDetail || snapshot.lidClosed) &&
                    snapshot.wearingRight,
                budsInCaseLeft = (liveDetail || snapshot.lidClosed) &&
                    snapshot.inCaseLeft,
                budsInCaseRight = (liveDetail || snapshot.lidClosed) &&
                    snapshot.inCaseRight,
                budsSessionConnected = snapshot.sessionConnected,
                budsSessionGrace = sessionGrace,
                budsDetailKnown = snapshot.detailKnown,
                budsExplicitDisconnect = snapshot.explicitDisconnect,
                budsLidClosed = snapshot.lidClosed,
                budsFitResultLeft = snapshot.fitResultLeft,
                budsBladeLightsOn = snapshot.bladeLightsOn,
                budsGyroBiasPresent = snapshot.gyroBiasPresent,
                budsFitResultRight = snapshot.fitResultRight,
                budsFitResultAtMs = snapshot.fitResultAtMs,
                budsFindRinging = snapshot.findRinging,
                budsFindMuteLeft = snapshot.findMuteLeft,
                budsFindMuteRight = snapshot.findMuteRight,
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
    // Round 296 fallback backoff: the short-read fallback is
    // throttled from its own last attempt (not the session's
    // status timestamps, which used to delay the first fallback
    // after a session give-up), spacing out exponentially while
    // it keeps failing so Customize is not churned.
    private val lastFallbackAttemptElapsedMs =
        ConcurrentHashMap<String, Long>()
    private val fallbackFailures = ConcurrentHashMap<String, Int>()

    fun refreshAsync(
        context: Context,
        address: String,
        model: GalaxyBudsModel,
        force: Boolean = false,
        unknownProbeChannel:
            GalaxyBudsUnknownProbeChannel? = null,
        onDone: (GalaxyBudsSnapshot?) -> Unit = {}
    ) {
        val unknownProbeChannel =
            unknownProbeChannel.takeIf {
                model == GalaxyBudsModel.UNKNOWN
            }
        if (GalaxyBudsSimulator.isSimulated(address)) {
            onDone(null)
            return
        }
        val targetAddress = resolveAddress(address, model)
        // Round 277: a live session already receives every
        // status push; never reconnect for a snapshot. Starting
        // the session replaces the short read. Only when the
        // session recently gave up does the short fallback run.
        liveSession(address, model)?.takeIf {
            it.unknownProbeChannel == unknownProbeChannel
        }?.let { session ->
            session.onSnapshot = onDone
            // A forced refresh (BLE charging/case change, scan
            // change) re-asks for status on the same socket:
            // no reconnect, no channel seizure. Round 296:
            // force=true bypasses the 250ms duplicate window —
            // this call previously dropped the flag, so a real
            // BLE/ACL event could be swallowed by it.
            if (force) requestSessionStatus(session, force = true)
            return
        }
        if (ensureSession(
                context, targetAddress, model, onDone,
                unknownProbeChannel
            )
        ) {
            return
        }
        // Round 174 (owner report): putting one earbud in the
        // case must update the card (hide that earbud, show
        // charging). The stack battery change is the trigger,
        // forced reads are throttled so the customize apps are
        // not churned; Round 296 backs the throttle off while
        // the fallback keeps failing (5s, 10s, 20s, 30s cap).
        if (force) {
            val failures = fallbackFailures[targetAddress] ?: 0
            val throttleMs = if (failures == 0) {
                10_000L
            } else {
                minOf(30_000L, 5_000L shl minOf(failures - 1, 3))
            }
            val last = lastFallbackAttemptElapsedMs[targetAddress]
            if (last != null &&
                SystemClock.elapsedRealtime() - last < throttleMs
            ) {
                return
            }
        } else if (!isStale(context, targetAddress)) {
            return
        }
        if (!inFlight.add(targetAddress)) {
            return
        }
        lastFallbackAttemptElapsedMs[targetAddress] =
            SystemClock.elapsedRealtime()
        val appContext = context.applicationContext
        executor.execute {
            val snapshot = runCatching {
                readSnapshotBlocking(
                    appContext, targetAddress, model,
                    unknownProbeChannel
                )
            }.onFailure { error ->
                Log.i(TAG, "Buds SPP snapshot failed for ${targetAddress.takeLast(5)}: ${error.message}")
            }.getOrNull()
            recordAttempt(targetAddress, snapshot)
            if (snapshot != null) {
                fallbackFailures.remove(targetAddress)
            } else {
                fallbackFailures[targetAddress] =
                    (fallbackFailures[targetAddress] ?: 0) + 1
            }
            inFlight.remove(targetAddress)
            // A noise tap queued behind this read runs next;
            // it was never cleared by the busy state.
            drainQueuedNoiseRequest(targetAddress)
            val result = snapshot ?: cache[targetAddress]
            if (result != null) {
                publishSnapshot(
                    result, "spp-fallback", forcePublish = true
                )
            }
            onDone(result)
        }
    }

    /**
     * Round 296: one queued noise tap. While a command (or a
     * fallback read) is in flight, the latest tap queues instead
     * of being dropped or clearing the in-flight overlay; a
     * replaced queued tap completes as Busy with its own
     * generation, which cannot clear the newer overlay.
     */
    private data class QueuedNoiseRequest(
        val context: Context,
        val address: String,
        val model: GalaxyBudsModel,
        val mode: GalaxyBudsNoiseMode,
        val generation: Long,
        val onDone: (GalaxyBudsNoiseOutcome) -> Unit
    )

    private val queuedNoiseRequests =
        ConcurrentHashMap<String, QueuedNoiseRequest>()

    /**
     * Sends one noise-mode command and reports the typed,
     * confirmation-gated result. [generation] is the pending
     * overlay generation from [beginPendingNoiseMode]; pass 0 to
     * begin the overlay here. [onDone] runs on the SPP thread
     * (or the caller thread for a replaced queued tap).
     */
    fun setNoiseModeAsync(
        context: Context,
        address: String,
        model: GalaxyBudsModel,
        mode: GalaxyBudsNoiseMode,
        generation: Long = 0L,
        onDone: (GalaxyBudsNoiseOutcome) -> Unit = {}
    ) {
        // Round 353: never send a noise mode the model does
        // not offer (UNKNOWN offers none).
        if (GalaxyBudsSimulator.isSimulated(address) &&
            GalaxyBudsCommandPolicy.allowsNoiseMode(model, mode)
        ) {
            // Fake confirmation after a realistic delay; the
            // pending overlay/arrival animation runs exactly
            // like a real switch, no SPP is touched.
            // Round 417: confirm shortly after the travel
            // leg for this span (golden two-mode keeps the
            // old 650ms = 520 travel + 130); a fixed 650ms
            // parked short 3/4-mode hops at the hold far
            // longer than the golden pair ever parks.
            val ordered = GalaxyBudsNoiseSliderGeometry
                .orderedModes(model.noiseModes)
            val simSteps = kotlin.math.abs(
                ordered.indexOf(mode) -
                    ordered.indexOf(
                        GalaxyBudsSimulator.noiseMode
                    )
            ).coerceAtLeast(1)
            // Round 428: 3/4-mode simulation confirms
            // before the arrival-post deadline
            // (travelEnd - 50ms). Confirming at
            // travel + 130ms parked every simulated
            // switch at the 87% hold for 130ms with the
            // destination frozen mid-climb, then
            // restarting from rest. Two-mode keeps the
            // golden travel + 130ms timing.
            val simTravelMs = GalaxyBudsNoiseSliderGeometry
                .noiseTravelDurationMs(
                    ordered.size.coerceIn(2, 4), simSteps
                )
            val simDelayMs = if (ordered.size >= 3) {
                (simTravelMs - 100L).coerceAtLeast(50L)
            } else {
                simTravelMs + 130L
            }
            Thread {
                Thread.sleep(simDelayMs)
                GalaxyBudsSimulator.setNoiseMode(context, mode)
                onDone(GalaxyBudsNoiseOutcome(
                    null, GalaxyBudsNoiseResult.Confirmed, generation
                ))
            }.apply { isDaemon = true }.start()
            return
        }
        if (!GalaxyBudsCommandPolicy.allowsNoiseMode(model, mode)) {
            Log.i(TAG, "Buds noise command refused: " +
                "model=$model mode=$mode")
            onDone(GalaxyBudsNoiseOutcome(
                cache[resolveAddress(address, model)],
                GalaxyBudsNoiseResult.Failed, generation
            ))
            return
        }
        val targetAddress = resolveAddress(address, model)
        val effectiveGeneration = if (generation != 0L) {
            generation
        } else {
            beginPendingNoiseMode(targetAddress, model, mode)
        }
        val request = QueuedNoiseRequest(
            context.applicationContext,
            targetAddress,
            model,
            mode,
            effectiveGeneration,
            onDone
        )
        if (!inFlight.add(targetAddress)) {
            val replaced = queuedNoiseRequests.put(targetAddress, request)
            Log.i(
                TAG,
                "Buds SPP noise busy: queued mode=$mode " +
                    "gen=$effectiveGeneration"
            )
            replaced?.let { old ->
                old.onDone(
                    GalaxyBudsNoiseOutcome(
                        cache[targetAddress],
                        GalaxyBudsNoiseResult.Busy,
                        old.generation
                    )
                )
            }
            return
        }
        executeNoiseRequest(request)
    }

    /** Runs [request]; the caller holds its inFlight slot. */
    private fun executeNoiseRequest(request: QueuedNoiseRequest) {
        executor.execute {
            val outcome = runCatching {
                val session = liveSession(request.address, request.model)
                if (session != null) {
                    setNoiseModeViaSession(
                        session, request.mode, request.generation
                    )
                } else {
                    val blocking = setNoiseModeBlocking(
                        request.context,
                        request.address,
                        request.model,
                        request.mode,
                        request.generation
                    )
                    recordAttempt(request.address, blocking.snapshot)
                    blocking
                }
            }.onFailure { error ->
                Log.i(
                    TAG,
                    "Buds SPP noise mode ${request.mode} failed " +
                        "for ${request.address.takeLast(5)}: " +
                        error.message
                )
            }.getOrElse {
                GalaxyBudsNoiseOutcome(
                    cache[request.address],
                    GalaxyBudsNoiseResult.Failed,
                    request.generation
                )
            }
            inFlight.remove(request.address)
            // Start the queued tap before completing this one,
            // so its overlay (already the latest) is never
            // cleared by this generation's callback.
            drainQueuedNoiseRequest(request.address)
            request.onDone(outcome)
        }
    }

    private fun drainQueuedNoiseRequest(targetAddress: String) {
        val queued = queuedNoiseRequests.remove(targetAddress) ?: return
        if (!inFlight.add(targetAddress)) {
            // Another path grabbed the slot first; re-queue
            // unless a newer tap already replaced this one.
            val existing =
                queuedNoiseRequests.putIfAbsent(targetAddress, queued)
            if (existing != null) {
                queued.onDone(
                    GalaxyBudsNoiseOutcome(
                        cache[targetAddress],
                        GalaxyBudsNoiseResult.Busy,
                        queued.generation
                    )
                )
            }
            return
        }
        executeNoiseRequest(queued)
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
        model: GalaxyBudsModel,
        unknownProbeChannel:
            GalaxyBudsUnknownProbeChannel? = null
    ): GalaxyBudsSnapshot? {
        return withSocket(
            context, address, model, unknownProbeChannel
        ) { socket ->
            sendManagerInfo(
                socket, model,
                unknownProbeChannel?.legacyFrame
                    ?: model.legacyFrame
            )
            val status = readUntil(
                socket, model, READ_TIMEOUT_MS,
                unknownProbeChannel?.legacyFrame
                    ?: model.legacyFrame
            ) { message ->
                message.id == MSG_EXTENDED_STATUS_UPDATED ||
                    message.id == MSG_STATUS_UPDATED
            }
            status?.let {
                parseStatus(
                    address, model, it,
                    previous = cache[address],
                    unknownProbeChannel = unknownProbeChannel
                )
            }
        }
    }

    /**
     * Round 296: short-fallback twin of [setNoiseModeViaSession]
     * with the same confirmation gating — Confirmed only when a
     * status/noise frame reports [mode]; an ACK alone is AckOnly
     * and never writes the requested mode into the snapshot.
     * The SPP write is the golden one, unchanged.
     */
    private fun setNoiseModeBlocking(
        context: Context,
        address: String,
        model: GalaxyBudsModel,
        mode: GalaxyBudsNoiseMode,
        generation: Long
    ): GalaxyBudsNoiseOutcome {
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

            var confirmed = false
            var ackSeen = false
            var deadline = SystemClock.elapsedRealtime() + COMMAND_TIMEOUT_MS
            while (SystemClock.elapsedRealtime() < deadline) {
                val remaining = deadline - SystemClock.elapsedRealtime()
                val message = readFrame(socket, model, remaining, readBuffer) ?: break
                when (message.id) {
                    MSG_EXTENDED_STATUS_UPDATED, MSG_STATUS_UPDATED -> {
                        latest = parseStatus(address, model, message, previous = latest)
                        if (latest?.noiseMode == mode) {
                            confirmed = true
                            break
                        }
                    }
                    MSG_NOISE_CONTROLS_UPDATE -> {
                        val reported = GalaxyBudsNoiseMode.fromCode(
                            message.payload.firstOrNull()?.toInt()?.and(0xFF)
                        )
                        // An undecodable report never wipes the
                        // confirmed mode (Round 296).
                        if (reported != null) {
                            latest = (latest ?: cache[address])?.copy(
                                noiseMode = reported,
                                readAtElapsedMs = SystemClock.elapsedRealtime()
                            )
                            if (reported == mode) {
                                confirmed = true
                                break
                            }
                        }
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
                        if (reported == mode) {
                            confirmed = true
                            break
                        }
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
                        if (reported == mode) {
                            confirmed = true
                            break
                        }
                    }
                    MSG_ACKNOWLEDGEMENT -> {
                        // Round 178 (owner report): the segment
                        // turned solid blue while ANC never
                        // actually turned on. An ACK alone is not
                        // proof; keep waiting for a status push
                        // reporting the requested mode. Round 296:
                        // only a noise-command ACK counts, and it
                        // never writes the requested mode into
                        // the snapshot — AckOnly reverts.
                        val ackedId = message.payload.firstOrNull()
                            ?.toInt()?.and(0xFF)
                        if (ackedId == MSG_NOISE_CONTROLS ||
                            ackedId == MSG_SET_AMBIENT_MODE ||
                            ackedId == MSG_SET_NOISE_REDUCTION
                        ) {
                            // Round 306 parity with the session
                            // path: exact noise-command ACK
                            // confirms the mode; plain status
                            // replies carry no mode to wait for.
                            ackSeen = true
                            confirmed = true
                            latest = (latest ?: cache[address])?.copy(
                                noiseMode = mode,
                                readAtElapsedMs =
                                    SystemClock.elapsedRealtime()
                            )
                            Log.i(TAG, "Buds SPP noise ack confirms $mode")
                            break
                        }
                    }
                }
            }
            val result = when {
                confirmed -> GalaxyBudsNoiseResult.Confirmed
                ackSeen -> GalaxyBudsNoiseResult.AckOnly
                else -> GalaxyBudsNoiseResult.Timeout
            }
            Log.i(TAG, "Buds SPP noise fallback result=$result mode=$mode")
            GalaxyBudsNoiseOutcome(
                latest ?: cache[address], result, generation
            )
        } ?: GalaxyBudsNoiseOutcome(
            cache[address], GalaxyBudsNoiseResult.Failed, generation
        )
    }

    private fun parseStatus(
        address: String,
        model: GalaxyBudsModel,
        message: SppFrame,
        previous: GalaxyBudsSnapshot?,
        unknownProbeChannel:
            GalaxyBudsUnknownProbeChannel? = null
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
        // Round 601: a 0/absent case byte in one status frame
        // must not wipe the last reported case percent while
        // placement still proves an earbud is in the open
        // case (L/R already retain their previous levels).
        fun caseLevel(index: Int): Int? =
            GalaxyBudsChargingPolicy.retainedCaseLevel(
                reported = level(index),
                previous = previous?.batteryCase,
                placementLeft = wearing?.let { it shr 4 },
                placementRight = wearing?.let { it and 0x0F },
                previousInCase = previous?.let {
                    it.inCaseLeft || it.inCaseRight
                } ?: false
            )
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
        val chargingByte = if (
            message.id == MSG_EXTENDED_STATUS_UPDATED
        ) {
            GalaxyBudsUnknownProbePolicy.chargingByteIndex(
                model, payload.size
            )?.let { byteAt(it) }
        } else {
            null
        }
        // Round 579 REA readback: ext [47] lighting style
        // (3 Pro only), [48] double pinch-hold advanced
        // (3 Pro/3 FE);
        // [25] customize-ambient on, [26] L/R nibbles.
        // Round 583: readback side effects only from a
        // plausible extended payload, and not on the first
        // frame of a connection: that frame would overwrite
        // desired settings saved while disconnected before
        // restoreAdvancedEngines can reapply them.
        if (message.id == MSG_EXTENDED_STATUS_UPDATED &&
            payload.size >= 13 &&
            advancedRestoredFor ==
            advancedKey(address, model)
        ) {
            val e = featurePrefs()?.edit()
            if (model.hasFeature(
                    GalaxyBudsFeature.EARBUD_LIGHTS
                )
            ) {
                byteAt(47)?.takeIf { it in 1..3 }?.let {
                    e?.putInt(model.name + "_bladeLightStyle", it)
                }
            }
            if (model == GalaxyBudsModel.BUDS3_PRO ||
                model == GalaxyBudsModel.BUDS3_FE
            ) {
                byteAt(48)?.let {
                    e?.putInt(
                        model.name + "_doublePinchAdvanced",
                        if (it != 0) 1 else 0
                    )
                }
            }
            if (model.hasFeature(
                    GalaxyBudsFeature.HEARING_ENHANCEMENTS
                )
            ) {
                byteAt(25)?.let {
                    e?.putBoolean(
                        model.name + "_hearingAmbient", it != 0
                    )
                }
                byteAt(26)?.let {
                    val hl = it shr 4
                    val hr = it and 0x0F
                    if (hl in 0..4 && hr in 0..4) {
                        e?.putInt(model.name + "_hearingLeft", hl)
                        e?.putInt(model.name + "_hearingRight", hr)
                    }
                }
            }
            e?.apply()
        }
        val placeL = wearing?.let { it shr 4 }
        val placeR = wearing?.let { it and 0x0F }
        // Round 293: charging must agree with placement; a worn
        // earbud (1/2) cannot be charging in the case.
        // Round 320: placement in-case derives charging at
        // once (see GalaxyBudsChargingPolicy); a worn earbud
        // still can never be charging.
        val chargingLeft = placeL !in 1..2 &&
            GalaxyBudsChargingPolicy.isCharging(
                chargingByte?.let { it and 0x10 != 0 } ?: false,
                placeL, level(2)
            )
        val chargingRight = placeR !in 1..2 &&
            GalaxyBudsChargingPolicy.isCharging(
                chargingByte?.let { it and 0x04 != 0 } ?: false,
                placeR, level(3)
            )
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
                        batteryLeft = wornLevel(2, wearing, isLeft = true) ?: if (GalaxyBudsChargingPolicy.showsLevel(null, chargingLeft, placeL)) level(2) ?: previous?.batteryLeft else null,
                        batteryRight = wornLevel(3, wearing, isLeft = false) ?: if (GalaxyBudsChargingPolicy.showsLevel(null, chargingRight, placeR)) level(3) ?: previous?.batteryRight else null,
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
                        batteryLeft = wornLevel(2, wearing, isLeft = true) ?: if (GalaxyBudsChargingPolicy.showsLevel(null, chargingLeft, placeL)) level(2) ?: previous?.batteryLeft else null,
                        batteryRight = wornLevel(3, wearing, isLeft = false) ?: if (GalaxyBudsChargingPolicy.showsLevel(null, chargingRight, placeR)) level(3) ?: previous?.batteryRight else null,
                        batteryCase = caseLevel(7),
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
                        batteryLeft = wornLevel(2, wearing, isLeft = true) ?: if (GalaxyBudsChargingPolicy.showsLevel(null, chargingLeft, placeL)) level(2) ?: previous?.batteryLeft else null,
                        batteryRight = wornLevel(3, wearing, isLeft = false) ?: if (GalaxyBudsChargingPolicy.showsLevel(null, chargingRight, placeR)) level(3) ?: previous?.batteryRight else null,
                        batteryCase = caseLevel(7),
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
                // Round 597 UNKNOWN probe (any generation):
                // battery offsets [2]/[3]/[7] are shared, but
                // the noise byte differs by generation
                // (Plus [8], Live/Pro [12]) and the legacy
                // channel has no case percent at all. Read
                // battery only; never decode a guessed mode.
                // Short Plus payloads (<13) must still read.
                GalaxyBudsModel.UNKNOWN -> {
                    if (payload.size < 8) return previous
                    GalaxyBudsSnapshot(
                        address = address,
                        model = model,
                        batteryLeft = wornLevel(2, wearing, isLeft = true) ?: if (GalaxyBudsChargingPolicy.showsLevel(null, chargingLeft, placeL)) level(2) ?: previous?.batteryLeft else null,
                        batteryRight = wornLevel(3, wearing, isLeft = false) ?: if (GalaxyBudsChargingPolicy.showsLevel(null, chargingRight, placeR)) level(3) ?: previous?.batteryRight else null,
                        batteryCase = if (
                            unknownProbeChannel
                                ?.reportsCaseBattery == false
                        ) {
                            null
                        } else {
                            caseLevel(7)
                        },
                        noiseMode = null,
                        readAtElapsedMs = SystemClock.elapsedRealtime(),
                        chargingLeft = chargingLeft,
                        chargingRight = chargingRight,
                        chargingCase = chargingCase &&
                            unknownProbeChannel
                                ?.reportsCaseBattery != false
                    )
                }
                // Buds Pro and later: [2]=battery L, [3]=battery R,
                // [7]=battery case, [12]=noise control mode code.
                else -> {
                    if (payload.size < 13) return previous
                    GalaxyBudsSnapshot(
                        address = address,
                        model = model,
                        batteryLeft = wornLevel(2, wearing, isLeft = true) ?: if (GalaxyBudsChargingPolicy.showsLevel(null, chargingLeft, placeL)) level(2) ?: previous?.batteryLeft else null,
                        batteryRight = wornLevel(3, wearing, isLeft = false) ?: if (GalaxyBudsChargingPolicy.showsLevel(null, chargingRight, placeR)) level(3) ?: previous?.batteryRight else null,
                        batteryCase = caseLevel(7),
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
            // Round 296 msg96 charging fallback parity: plain
            // status carries no charging byte, so charging is
            // carried from the previous snapshot (placement
            // permitting) exactly as extended status derives it,
            // and a single in-case charging earbud keeps its
            // level the same way — previously msg96 hid that
            // earbud and dropped its in-case/connected state.
            MSG_STATUS_UPDATED -> {
                if (payload.size < 3) return previous
                val carriedChargingLeft = placeL !in 1..2 &&
                    GalaxyBudsChargingPolicy.isCharging(
                        previous?.chargingLeft ?: false,
                        placeL, level(1)
                    )
                val carriedChargingRight = placeR !in 1..2 &&
                    GalaxyBudsChargingPolicy.isCharging(
                        previous?.chargingRight ?: false,
                        placeR, level(2)
                    )
                GalaxyBudsSnapshot(
                    address = address,
                    model = model,
                    batteryLeft = wornLevel(1, wearing, isLeft = true)
                        ?: if (GalaxyBudsChargingPolicy.showsLevel(null, carriedChargingLeft, placeL)) {
                            level(1) ?: previous?.batteryLeft
                        } else {
                            null
                        },
                    batteryRight = wornLevel(2, wearing, isLeft = false)
                        ?: if (GalaxyBudsChargingPolicy.showsLevel(null, carriedChargingRight, placeR)) {
                            level(2) ?: previous?.batteryRight
                        } else {
                            null
                        },
                    batteryCase = if (
                        model.reportsCaseBattery &&
                        unknownProbeChannel
                            ?.reportsCaseBattery != false
                    ) {
                        caseLevel(6)
                    } else {
                        null
                    },
                    noiseMode = previous?.noiseMode,
                    readAtElapsedMs = SystemClock.elapsedRealtime(),
                    chargingLeft = carriedChargingLeft,
                    chargingRight = carriedChargingRight,
                    chargingCase = (previous?.chargingCase
                        ?: false) &&
                        unknownProbeChannel
                            ?.reportsCaseBattery != false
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
        // Round 296: connected/in-case follow the snapshot's
        // effective charging flags, so msg96's carried charging
        // counts the same as extended status's charging byte
        // (the raw byte locals are extended-only and read false
        // on msg96).
        val enriched = snapshot.copy(
            // An undecodable mode byte never wipes the
            // confirmed mode (Round 296).
            noiseMode = if (
                model == GalaxyBudsModel.UNKNOWN
            ) {
                null
            } else {
                snapshot.noiseMode ?: previous?.noiseMode
            },
            connectedLeft = rawLeft != null ||
                placementLeft?.let { it in 1..4 } == true ||
                snapshot.chargingLeft,
            connectedRight = rawRight != null ||
                placementRight?.let { it in 1..4 } == true ||
                snapshot.chargingRight,
            connectedCase = snapshot.batteryCase != null ||
                snapshot.chargingCase ||
                placementLeft?.let { it in 3..4 } == true ||
                placementRight?.let { it in 3..4 } == true,
            wearingLeft = placementLeft == 1 || placementLeft == 2,
            wearingRight = placementRight == 1 || placementRight == 2,
            inCaseLeft = placementLeft == 3 || placementLeft == 4 ||
                snapshot.chargingLeft,
            inCaseRight = placementRight == 3 || placementRight == 4 ||
                snapshot.chargingRight,
            placementLeft = placementLeft,
            placementRight = placementRight,
            sessionConnected = true,
            detailKnown = true,
            explicitDisconnect = false,
            // Fit/find state survives status frames (Round 296);
            // only fit/find frames and commands change it.
            fitResultLeft = previous?.fitResultLeft ?: -1,
            fitResultRight = previous?.fitResultRight ?: -1,
            fitResultAtMs = previous?.fitResultAtMs ?: 0L,
            findRinging = previous?.findRinging ?: false,
            findMuteLeft = previous?.findMuteLeft ?: false,
            findMuteRight = previous?.findMuteRight ?: false,
            extRevision = if (
                message.id == MSG_EXTENDED_STATUS_UPDATED
            ) byteAt(0) else previous?.extRevision,
            bladeLightsOn = previous?.bladeLightsOn,
            gyroBiasPresent = previous?.gyroBiasPresent
        )
        // Round 385: identical status replies are common
        // after BLE/status triggers. Logging every parse
        // (including payload tail formatting) added I/O on
        // the SPP reader beside noise confirmation.
        if (previous?.eventSignature() != enriched.eventSignature()) {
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
        }
        return enriched
    }

    private data class SppFrame(val id: Int, val payload: ByteArray)

    private fun sendManagerInfo(
        socket: BluetoothSocket,
        model: GalaxyBudsModel,
        legacyFrame: Boolean = model.legacyFrame
    ) {
        // [1, clientType=Samsung, Android SDK] — the same hello the
        // official manager sends; some firmware only pushes the
        // extended status after it.
        writeFrame(
            socket,
            model,
            MSG_MANAGER_INFO,
            byteArrayOf(1, 1, Build.VERSION.SDK_INT.coerceAtMost(255).toByte()),
            legacyFrame
        )
    }

    private fun writeFrame(
        socket: BluetoothSocket,
        model: GalaxyBudsModel,
        id: Int,
        payload: ByteArray,
        legacyFrame: Boolean = model.legacyFrame
    ) {
        val size = 1 + payload.size + 2
        val crc = crc16(byteArrayOf(id.toByte()) + payload)
        val frame = ByteArray(1 + 2 + size + 1)
        if (legacyFrame) {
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
            (if (legacyFrame) LEGACY_EOM else EOM).toByte()
        socket.outputStream.write(frame)
        socket.outputStream.flush()
    }

    /** Reads frames until [accept] matches or the deadline passes. */
    private fun readUntil(
        socket: BluetoothSocket,
        model: GalaxyBudsModel,
        timeoutMs: Long,
        legacyFrame: Boolean = model.legacyFrame,
        accept: (SppFrame) -> Boolean
    ): SppFrame? {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (true) {
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining <= 0) return null
            val frame = readFrame(
                socket, model, remaining, readBuffer,
                legacyFrame
            ) ?: return null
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
        buffer: MutableList<Byte>,
        legacyFrame: Boolean = model.legacyFrame
    ): SppFrame? {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        val chunk = ByteArray(512)
        while (true) {
            extractFrame(model, buffer, legacyFrame)
                ?.let { return it }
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
        readBuffer: MutableList<Byte>,
        legacyFrame: Boolean = model.legacyFrame
    ): SppFrame? {
        val som = if (legacyFrame) LEGACY_SOM else SOM
        val eom = if (legacyFrame) LEGACY_EOM else EOM
        // Round 583: iterative resync with a bounded buffer.
        // The recursive version could stack-overflow on a
        // garbage flood and the buffer grew without limit
        // on incomplete frames.
        if (readBuffer.size > 4096) {
            val drop = readBuffer.size - 4096
            repeat(drop) { readBuffer.removeAt(0) }
            Log.i(TAG, "Buds SPP buffer capped, dropped $drop")
        }
        while (true) {
            while (readBuffer.isNotEmpty() &&
                readBuffer[0].toInt() and 0xFF != som
            ) {
                readBuffer.removeAt(0)
            }
            if (readBuffer.size < 4) return null
            val size = if (legacyFrame) {
                readBuffer[2].toInt() and 0xFF
            } else {
                val header = (readBuffer[1].toInt() and 0xFF) or
                    ((readBuffer[2].toInt() and 0xFF) shl 8)
                header and 0x3FF
            }
            if (size < 3) {
                readBuffer.removeAt(0)
                continue
            }
            val total = 1 + 2 + size + 1
            if (readBuffer.size < total) return null
            val raw = ByteArray(total) { readBuffer[it] }
            repeat(total) { readBuffer.removeAt(0) }
            if (raw[raw.lastIndex].toInt() and 0xFF != eom) {
                continue
            }
            val id = raw[3].toInt() and 0xFF
            val payload = raw.copyOfRange(4, 4 + size - 3)
            val crcReceived =
                (raw[4 + payload.size].toInt() and 0xFF) or
                    ((raw[5 + payload.size].toInt() and 0xFF) shl 8)
            if (crc16(byteArrayOf(id.toByte()) + payload) !=
                crcReceived
            ) {
                Log.i(TAG, "Buds SPP frame id=$id dropped: CRC mismatch")
                continue
            }
            return SppFrame(id, payload)
        }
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
        model: GalaxyBudsModel,
        sppUuidOverride: String? = null
    ): BluetoothSocket {
        loadPreferredSocketMethods(context)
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
        val sppUuid = UUID.fromString(
            sppUuidOverride ?: model.sppUuid
        )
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
            persistPreferredSocketMethod(context, address, method)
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
        unknownProbeChannel:
            GalaxyBudsUnknownProbeChannel? = null,
        block: (BluetoothSocket) -> T
    ): T? {
        readBuffer.clear()
        val socket = connectSocket(
            context, address, model,
            unknownProbeChannel?.sppUuid
        )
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
