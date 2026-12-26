package com.kakao.taxi.liveupdate

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.core.app.NotificationCompat
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

/**
 * Round 579 phone-side engines for the six formerly hidden
 * Galaxy Buds features. SPP settings live in GalaxyBudsSppClient;
 * this file owns what Samsung's manager does on the phone:
 * 360-audio rendering parameters + head pose, neck-posture
 * reminders from the GRV stream, Bixby availability/wake launch,
 * and voice-notification TTS. Nothing here opens Samsung's app.
 */
internal object GalaxyBudsAdvanced {
    private const val TAG = "LiveUpdateListener"
    private val handler = Handler(Looper.getMainLooper())

    // ---- availability probes (REA Samsung gates) ----

    @Volatile private var spatialGateCache: Boolean? = null
    // Round 615: the floating feature is a static device
    // property, so a proven true/false is cached; only an
    // unknown (reflection denied) is re-probed. The gate
    // log is deduped because budsHomeMap probes this on
    // every UI state build.
    @Volatile private var spatialFloatingCache: Boolean? = null
    @Volatile private var spatialGateLogSignature: String? = null

    /**
     * ShtCore gate. The floating-feature probe is fail-open on
     * Samsung hardware when reflection is unavailable: hidden-API
     * denial must not lock a Flip-class phone that Samsung itself
     * enables. An explicit false still locks, unless Android's
     * public Spatializer says the current route can spatialize.
     * Fail-open is not a promise: every hidden call below is
     * best-effort and a Samsung permission denial is logged,
     * never reported as working.
     */
    fun spatialSupported(context: Context): Boolean {
        spatialGateCache?.let { return it }
        if (!Build.MANUFACTURER.equals("samsung", true)) {
            spatialGateCache = false
            return false
        }
        if (Build.VERSION.SDK_INT < 30) {
            spatialGateCache = false
            return false
        }
        val floating = spatialFloatingCache ?: runCatching {
            val cls = Class.forName(
                "com.samsung.android.feature.SemFloatingFeature"
            )
            val inst = cls.getMethod("getInstance").invoke(null)
            cls.getMethod(
                "getBoolean", String::class.java
            ).invoke(
                inst,
                "SEC_FLOATING_FEATURE_AUDIO_SUPPORT_HEADTRACKING_EFFECT"
            ) as Boolean
        }.onFailure {
            Log.i(
                TAG,
                "Buds 360 floating gate unknown: " +
                    "${it.javaClass.simpleName} ${it.message}"
            )
        }.getOrNull()?.also { spatialFloatingCache = it }
        val spatializerAvailable = runCatching {
            val am = context.getSystemService(
                Context.AUDIO_SERVICE
            ) as AudioManager
            am.spatializer.isAvailable
        }.getOrDefault(false)
        val supported = floating == true ||
            spatializerAvailable || floating == null
        val signature = "floating=$floating " +
            "spatializer=$spatializerAvailable " +
            "supported=$supported"
        if (signature != spatialGateLogSignature) {
            spatialGateLogSignature = signature
            Log.i(TAG, "Buds 360 gate $signature")
        }
        // Route availability can change when Buds connect;
        // only cache a positive gate.
        if (supported) spatialGateCache = true
        return supported
    }

    /** Bixby AOM gate: agent + wakeup service + provisioned. */
    fun bixbySupported(context: Context): Boolean {
        val pm = context.packageManager
        val agent = runCatching {
            pm.getPackageInfo("com.samsung.android.bixby.agent", 0)
        }.isSuccess || runCatching {
            pm.getPackageInfo("com.samsung.android.bixby.wakeup", 0)
        }.isSuccess
        if (!agent) return false
        val provisioned = runCatching {
            context.contentResolver.query(
                Uri.parse(
                    "content://com.samsung.android.bixby.agent" +
                        ".common.settings/bixby_provision_completed"
                ), null, null, null, null
            )?.use { c ->
                c.moveToFirst() && c.columnCount > 0 &&
                    c.getString(0) == "true"
            } ?: false
        }.getOrDefault(false)
        // Provider may be signature-gated for third parties;
        // package presence still lets the buds-side wake-up be
        // configured, and the wake event launch is attempted
        // for real. Report provisioned separately in logs.
        Log.i(TAG, "Buds Bixby provisioned=$provisioned")
        return true
    }

    fun bixbyLocaleIndex(context: Context): Int {
        val locales = listOf(
            "de-DE", "en-GB", "en-US", "es-ES", "fr-FR",
            "it-IT", "ko-KR", "pt-BR", "zh-CN", "es-MX"
        )
        val tag = runCatching {
            context.contentResolver.query(
                Uri.parse(
                    "content://com.samsung.android.bixby.agent" +
                        ".common.settings/bixby_locale"
                ), null, null, null, null
            )?.use { c ->
                if (c.moveToFirst() && c.columnCount > 0) {
                    c.getString(0)
                } else null
            }
        }.getOrNull() ?: Locale.getDefault().toLanguageTag()
        val idx = locales.indexOfFirst {
            it.equals(tag, true) ||
                it.substringBefore('-') ==
                tag.substringBefore('-')
        }
        return if (idx < 0) 0 else idx + 1
    }

    fun launchBixby(context: Context) {
        val intents = listOf(
            Intent(
                Intent.ACTION_VIEW,
                Uri.parse("bixbyvoice://AssistantHome")
            ),
            context.packageManager.getLaunchIntentForPackage(
                "com.samsung.android.bixby.agent"
            ),
            Intent("samsung.intent.action.WAKEUP_COMMAND")
                .setPackage("com.samsung.android.bixby.wakeup")
        )
        for (intent in intents) {
            if (intent == null) continue
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching {
                    context.startActivity(intent)
                }.isSuccess
            ) {
                Log.i(TAG, "Buds Bixby launched")
                return
            }
        }
        Log.i(TAG, "Buds Bixby launch failed: no route")
    }

    // ---- 360 audio rendering (phone side) ----
    // Round 613 REA (jellymgr ShtCoreImpl): setting-on is
    // feature=true + SoundAlive switch + semSetEnabled;
    // running additionally needs connected + media +
    // wearing + proper A2DP route + (screen or phone
    // GRV), then Dolby profile 8 + SoundAlive running +
    // enable/ht_enable, and position Euler x128 polled
    // every 10 ms. Hidden Samsung APIs and the SoundAlive
    // provider are reflection/best-effort only: a denied
    // call is logged, never faked as success.

    private val spatialLock = Any()
    @Volatile private var spatialSettingOn = false
    @Volatile private var spatialHeadDesired = false
    @Volatile private var spatialConnected = false
    @Volatile private var spatialWearingRaw = false
    @Volatile private var spatialWearingGate = false
    @Volatile private var spatialRunning = false
    @Volatile private var spatialSuspended = false
    @Volatile private var spatialAddress: String? = null
    @Volatile private var spatialAppContext: Context? = null
    @Volatile private var spatialGateSignature: String? = null
    @Volatile private var headtrackerAvailableSent: Boolean? = null
    @Volatile private var deviceConnectedSent: Boolean? = null
    // Round 615: true between our feature=true and the
    // matching feature=false, across shutdown, so a later
    // setting-off/restore still cleans phone state we own
    // (and never touches state we never turned on).
    @Volatile private var spatialCleanupNeeded = false
    private var wearingDelayRunnable: Runnable? = null
    private var gatePollRunnable: Runnable? = null
    private var playbackCallbackReady = false
    private var broadcastReceiverReady = false

    @Volatile private var phoneGrv: FloatArray? = null
    @Volatile private var phoneGrvAtMs = 0L
    // Fusion source of the last pose: true = phone GRV,
    // false = buds-only, null = no pose yet this head run.
    @Volatile private var fusionUsedPhone: Boolean? = null
    @Volatile private var phoneGrvAvailable: Boolean? = null
    private var phoneSensorRegistered = false
    @Volatile private var latestBudsQ: FloatArray? = null
    @Volatile private var initialBudsQ: FloatArray? = null
    @Volatile private var latestBudsRole = false
    @Volatile private var lastEuler: GalaxyBudsSpatialEuler? = null
    @Volatile private var headStartedAtMs = 0L
    @Volatile private var lastPoseLogMs = 0L
    private val poseSmoother = GalaxyBudsSpatialPose.Smoother()
    private var positionPolling = false
    @Volatile private var positionPollGeneration = 0L
    private var spatialThread: HandlerThread? = null
    private var spatialHandler: Handler? = null

    private var dolbyInstance: Any? = null
    private var dolbyPrevProfile: Int? = null
    @Volatile private var dolbyActive = false
    // Reflection surface proven absent: stop retrying it
    // every gate poll and spamming the log.
    @Volatile private var dolbyUnsupported = false
    @Volatile private var lastDolbyRecoverMs = 0L
    private val soundAliveFailLogged = mutableSetOf<String>()

    private val phoneSensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent?) {
            val v = event?.values ?: return
            if (v.size < 3) return
            val w = if (v.size >= 4) {
                v[3]
            } else {
                kotlin.math.sqrt(
                    (1f - v[0] * v[0] - v[1] * v[1] -
                        v[2] * v[2]).coerceAtLeast(0f)
                )
            }
            phoneGrv = floatArrayOf(v[0], v[1], v[2], w)
            phoneGrvAtMs = SystemClock.elapsedRealtime()
        }

        override fun onAccuracyChanged(
            sensor: Sensor?, accuracy: Int
        ) = Unit
    }

    private val spatialBroadcastReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context?, intent: Intent?
            ) {
                if (intent?.action !=
                    "com.sec.android.app.soundalive." +
                    "SPATIAL_AUDIO_SETTINGS"
                ) return
                val profile = intent.getIntExtra(
                    "dolby_atmos_profile", 5
                )
                val head = intent.getBooleanExtra(
                    "head_tracking_switch", false
                )
                Log.i(
                    TAG,
                    "Buds 360 SoundAlive broadcast " +
                        "profile=$profile headSwitch=$head " +
                        "settingOn=$spatialSettingOn " +
                        "running=$spatialRunning"
                )
                val ctx = context?.applicationContext
                    ?: spatialAppContext ?: return
                synchronized(spatialLock) {
                    if (spatialSettingOn && !spatialSuspended) {
                        evaluateSpatialLocked(ctx, "soundalive-bcast")
                    }
                }
            }
        }

    private val playbackCallback =
        object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(
                configs: MutableList<AudioPlaybackConfiguration>
            ) {
                val ctx = spatialAppContext ?: return
                synchronized(spatialLock) {
                    if (spatialSettingOn && !spatialSuspended) {
                        evaluateSpatialLocked(ctx, "playback")
                    }
                }
            }
        }

    private fun spatialHandler(): Handler {
        spatialHandler?.let { return it }
        val thread = HandlerThread("LiveBridgeSpatial")
        thread.start()
        spatialThread = thread
        return Handler(thread.looper).also { spatialHandler = it }
    }

    private fun audioManager(context: Context): AudioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private fun setSpatialParams(
        context: Context, params: String, label: String
    ): Boolean {
        val ok = runCatching {
            audioManager(context).setParameters(params)
        }.onFailure {
            Log.i(
                TAG,
                "Buds 360 setParameters $label failed: " +
                    "${it.javaClass.simpleName} ${it.message}"
            )
        }.isSuccess
        Log.i(TAG, "Buds 360 params $label ok=$ok")
        return ok
    }

    private fun semSetEnabled(
        context: Context, enabled: Boolean
    ): Boolean {
        val ok = runCatching {
            val spatializer = audioManager(context).spatializer
            // Round 615: a hidden call that returns an
            // error code / false did not succeed, even
            // though reflection itself did not throw.
            when (val result = spatializer.javaClass.getMethod(
                "semSetEnabled",
                Boolean::class.javaPrimitiveType
            ).invoke(spatializer, enabled)) {
                is Boolean -> result
                is Number -> result.toInt() == 0
                else -> true
            }
        }.onFailure {
            Log.i(
                TAG,
                "Buds 360 semSetEnabled failed: " +
                    "${it.javaClass.simpleName} ${it.message}"
            )
        }.getOrDefault(false)
        Log.i(TAG, "Buds 360 semSetEnabled=$enabled ok=$ok")
        return ok
    }

    private fun semPlatformInt(): Int = runCatching {
        Build.VERSION::class.java
            .getField("SEM_PLATFORM_INT").getInt(null)
    }.getOrDefault(0)

    // ---- SoundAlive provider (best-effort) ----

    private val soundAliveUri: Uri = Uri.parse(
        "content://com.sec.android.app.soundalive" +
            ".compatibility.SAContentProvider"
    )

    private fun soundAliveReadProfile(context: Context): Int? =
        runCatching {
            context.contentResolver.query(
                soundAliveUri,
                arrayOf("DOLBY_ATMOS_LEVEL"),
                null, null, null
            )?.use { c ->
                if (c.moveToFirst() && c.columnCount > 0) {
                    c.getString(0)?.toIntOrNull()
                } else null
            }
        }.onFailure {
            if (soundAliveFailLogged.add("read-profile")) {
                Log.i(
                    TAG,
                    "Buds 360 SoundAlive read profile failed: " +
                        "${it.javaClass.simpleName} ${it.message}"
                )
            }
        }.getOrNull()

    private fun soundAliveWrite(
        context: Context, key: String, value: Int
    ): Boolean {
        val ok = runCatching {
            val values = ContentValues()
            values.put(key, value)
            context.contentResolver
                .insert(soundAliveUri, values) != null
        }.onFailure {
            if (soundAliveFailLogged.add(key)) {
                Log.i(
                    TAG,
                    "Buds 360 SoundAlive write $key failed: " +
                        "${it.javaClass.simpleName} ${it.message}"
                )
            }
        }.getOrDefault(false)
        Log.i(TAG, "Buds 360 SoundAlive $key=$value ok=$ok")
        return ok
    }

    // ---- Dolby profile 8 (reflection, best-effort) ----

    private fun dolbyInvoke(
        method: String, types: Array<Class<*>>, vararg args: Any
    ): Boolean {
        val instance = dolbyInstance ?: return false
        return runCatching {
            // Round 615: AudioEffect-style methods report
            // failure as an int status / false return, not
            // only by throwing. Treating every non-throw as
            // success claimed Dolby worked when Samsung
            // had refused it.
            when (val result = instance.javaClass
                .getMethod(method, *types)
                .invoke(instance, *args)) {
                is Boolean -> result
                is Number -> result.toInt() == 0
                else -> true
            }
        }.onFailure {
            if (it is NoSuchMethodException) {
                dolbyUnsupported = true
            } else if (it is java.lang.reflect
                    .InvocationTargetException
            ) {
                // Effect may have lost control; recreate
                // on the next attempt instead of invoking
                // a dead instance forever.
                dolbyInstance = null
            }
            Log.i(
                TAG,
                "Buds 360 Dolby $method failed: " +
                    "${it.javaClass.simpleName} ${it.message}"
            )
        }.getOrDefault(false)
    }

    private fun dolbyInvokeValue(method: String): Any? {
        val instance = dolbyInstance ?: return null
        return runCatching {
            instance.javaClass.getMethod(method).invoke(instance)
        }.getOrNull()
    }

    private fun ensureDolby(): Boolean {
        if (dolbyUnsupported) return false
        if (dolbyInstance != null) return true
        return runCatching {
            val cls = Class.forName(
                "android.media.audiofx.SemDolbyAudioEffect"
            )
            val uuid = cls.getField(
                "EFFECT_TYPE_DOLBY_AUDIO_PROCESSING"
            ).get(null) as UUID
            val supported = runCatching {
                cls.getMethod("isSupported", UUID::class.java)
                    .invoke(null, uuid) as? Boolean
            }.getOrNull()
            if (supported == false) {
                dolbyUnsupported = true
                Log.i(TAG, "Buds 360 Dolby not supported")
                return@runCatching false
            }
            val ctor = runCatching {
                cls.getConstructor(
                    UUID::class.java,
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType
                )
            }.getOrElse {
                cls.getDeclaredConstructor(
                    UUID::class.java,
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType
                ).apply { isAccessible = true }
            }
            // Samsung: priority 0, session -3 (global mix).
            dolbyInstance = ctor.newInstance(uuid, 0, -3)
            Log.i(TAG, "Buds 360 Dolby instance created")
            true
        }.onFailure {
            if (it is ClassNotFoundException ||
                it is NoSuchMethodException ||
                it is NoSuchFieldException
            ) {
                dolbyUnsupported = true
            }
            Log.i(
                TAG,
                "Buds 360 Dolby create failed: " +
                    "${it.javaClass.simpleName} ${it.message}"
            )
        }.getOrDefault(false)
    }

    private fun currentDolbyProfile(context: Context): Int =
        soundAliveReadProfile(context)
            ?: (dolbyInvokeValue("getProfile") as? Int)
            ?: 5

    private fun setDolbyProfile(profile: Int): Boolean {
        if (!ensureDolby()) return false
        val enabledOk = dolbyInvoke(
            "setProfileEnabled",
            arrayOf(Boolean::class.javaPrimitiveType!!),
            profile != 5
        )
        val profileOk = dolbyInvoke(
            "setProfile",
            arrayOf(Int::class.javaPrimitiveType!!),
            profile
        )
        Log.i(
            TAG,
            "Buds 360 Dolby setProfile=$profile " +
                "enabled=${profile != 5} " +
                "invokeOk=${enabledOk && profileOk}"
        )
        return enabledOk && profileOk
    }

    private fun activateDolby(context: Context) {
        if (dolbyActive) return
        // Create the effect first so getProfile can back
        // up a denied SoundAlive read; capturing prev=5
        // by assumption could switch the user's own Dolby
        // off on restore.
        if (!ensureDolby()) return
        dolbyPrevProfile = currentDolbyProfile(context)
        if (setDolbyProfile(8)) {
            dolbyActive = true
            Log.i(
                TAG,
                "Buds 360 Dolby spatial profile 8 " +
                    "prev=$dolbyPrevProfile"
            )
        } else {
            Log.i(
                TAG,
                "Buds 360 Dolby activate failed " +
                    "prev=$dolbyPrevProfile; will retry " +
                    "while running"
            )
        }
    }

    /** Returns the restored profile (5 = off). */
    private fun restoreDolby(context: Context): Int {
        if (!dolbyActive) return currentDolbyProfile(context)
        val current = soundAliveReadProfile(context)
        val prev = dolbyPrevProfile ?: 5
        val restore = if (current != null && current != 8 &&
            current != prev
        ) {
            current
        } else {
            prev
        }
        val ok = setDolbyProfile(restore)
        if (ok) {
            dolbyActive = false
            dolbyPrevProfile = null
        }
        // Round 615: never log "restored" for a refused
        // call, and keep prev so the next stop retries
        // instead of forgetting the user's profile.
        Log.i(
            TAG,
            "Buds 360 Dolby restore profile=$restore ok=$ok"
        )
        return restore
    }

    private fun recoverDolby(context: Context) {
        if (!spatialRunning) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastDolbyRecoverMs < 5_000L) return
        lastDolbyRecoverMs = now
        if (!dolbyActive) {
            // Round 615: activation failing at running-on
            // (denied/transient) used to stay failed for
            // the whole session; recover only ran when
            // Dolby was already active.
            activateDolby(context)
            return
        }
        val profile = soundAliveReadProfile(context) ?: return
        if (profile != 8) {
            Log.i(
                TAG,
                "Buds 360 Dolby recover profile=$profile -> 8"
            )
            setDolbyProfile(8)
        }
    }

    // ---- gates ----

    private fun mediaActive(context: Context): Boolean {
        val am = audioManager(context)
        if (runCatching { am.isMusicActive }.getOrDefault(false)) {
            return true
        }
        return runCatching {
            am.activePlaybackConfigurations.any { config ->
                val usage = config.audioAttributes.usage
                usage == AudioAttributes.USAGE_MEDIA ||
                    usage == AudioAttributes.USAGE_GAME ||
                    usage == AudioAttributes.USAGE_UNKNOWN
            }
        }.getOrDefault(false)
    }

    private fun routeProper(context: Context): Boolean {
        val am = audioManager(context)
        // Samsung active-stream route first (hidden API,
        // best-effort); connected-device list is fallback.
        val active = runCatching {
            am.javaClass.getMethod("semGetActiveStreamDevice")
                .invoke(am)
        }.getOrNull()
        if (active is AudioDeviceInfo) {
            // Round 615: a non-Bluetooth active route
            // (speaker/wired) is never proper, even when
            // our address is unknown; a Bluetooth route
            // with a blank/redacted address still counts
            // by type instead of failing forever.
            val bluetoothRoute = active.type ==
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                active.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                active.type == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
                active.type == AudioDeviceInfo.TYPE_HEARING_AID
            if (!bluetoothRoute) return false
            val address = spatialAddress
            val activeAddress = runCatching { active.address }
                .getOrNull()
            return address.isNullOrBlank() ||
                activeAddress.isNullOrBlank() ||
                activeAddress.equals(address, ignoreCase = true)
        }
        if (active is String && active.isNotBlank()) {
            val address = spatialAddress
            return address.isNullOrBlank() ||
                active.equals(address, ignoreCase = true)
        }
        val devices = runCatching {
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .filter { device ->
                    device.type ==
                        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                        device.type ==
                        AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        device.type ==
                        AudioDeviceInfo.TYPE_BLE_SPEAKER ||
                        device.type ==
                        AudioDeviceInfo.TYPE_HEARING_AID
                }
        }.getOrDefault(emptyList())
        if (devices.isEmpty()) return false
        val address = spatialAddress
        if (address.isNullOrBlank()) return true
        return devices.any { device ->
            val deviceAddress = runCatching { device.address }
                .getOrNull()
            deviceAddress.isNullOrBlank() ||
                deviceAddress.equals(address, ignoreCase = true)
        }
    }

    private fun phoneGrvSensor(context: Context): Sensor? {
        val sm = context.getSystemService(
            Context.SENSOR_SERVICE
        ) as? SensorManager ?: return null
        // 15 = GAME_ROTATION_VECTOR, as Samsung registers.
        return sm.getDefaultSensor(15)
    }

    private fun ensureSpatialInfra(context: Context) {
        // Round 615: each registration retries on the
        // next configure if it failed; marking infra
        // ready before registering lost the callback /
        // receiver for the whole process after one
        // transient failure. Callbacks run on the spatial
        // thread, not main: evaluate() queries the
        // SoundAlive provider and must not block UI.
        if (!playbackCallbackReady) {
            playbackCallbackReady = runCatching {
                audioManager(context)
                    .registerAudioPlaybackCallback(
                        playbackCallback, spatialHandler()
                    )
                true
            }.onFailure {
                Log.i(TAG, "Buds 360 playback callback failed")
            }.getOrDefault(false)
        }
        if (!broadcastReceiverReady) {
            broadcastReceiverReady = runCatching {
                val filter = IntentFilter(
                    "com.sec.android.app.soundalive" +
                        ".SPATIAL_AUDIO_SETTINGS"
                )
                if (Build.VERSION.SDK_INT >= 33) {
                    context.registerReceiver(
                        spatialBroadcastReceiver, filter,
                        null, spatialHandler(), 2
                    )
                } else {
                    @Suppress("UnspecifiedRegisterReceiverFlag")
                    context.registerReceiver(
                        spatialBroadcastReceiver, filter,
                        null, spatialHandler()
                    )
                }
                true
            }.onFailure {
                Log.i(
                    TAG,
                    "Buds 360 SoundAlive receiver failed: " +
                        "${it.javaClass.simpleName} ${it.message}"
                )
            }.getOrDefault(false)
        }
    }

    private fun startGatePoll(context: Context) {
        if (gatePollRunnable != null) return
        lateinit var runnable: Runnable
        runnable = Runnable {
            synchronized(spatialLock) {
                // Round 615: identity + repost inside the
                // lock. Reposting after releasing it let a
                // stopped poll resurrect beside its
                // replacement after a quick off/on.
                if (gatePollRunnable !== runnable) return@Runnable
                if (!spatialSettingOn || spatialSuspended) {
                    gatePollRunnable = null
                    return@Runnable
                }
                evaluateSpatialLocked(context, "gate-poll")
                spatialHandler().postDelayed(
                    runnable,
                    if (spatialRunning) 1_000L else 250L
                )
            }
        }
        gatePollRunnable = runnable
        // Round 620: first gate check almost immediate;
        // playback/wear callbacks still evaluate at once.
        spatialHandler().postDelayed(runnable, 50L)
    }

    private fun stopGatePoll() {
        gatePollRunnable?.let {
            spatialHandler?.removeCallbacks(it)
        }
        gatePollRunnable = null
    }

    private fun sendHeadtrackerAvailable(
        context: Context, available: Boolean
    ) {
        if (headtrackerAvailableSent == available) return
        // Round 615: never clear a state we never set;
        // it may belong to Samsung's own manager.
        if (headtrackerAvailableSent == null && !available) return
        headtrackerAvailableSent = available
        setSpatialParams(
            context,
            "g_effect_headtracker_available=$available;",
            "headtracker-available"
        )
    }

    private fun sendDeviceConnected(
        context: Context, connected: Boolean
    ) {
        if (deviceConnectedSent == connected) return
        if (deviceConnectedSent == null && !connected) return
        deviceConnectedSent = connected
        soundAliveWrite(
            context, "SPATIAL_AUDIO_DEVICE_CONNECTED",
            if (connected) 1 else 0
        )
    }

    // ---- head pose stream ----

    private fun registerPhoneSensor(context: Context) {
        if (phoneSensorRegistered) return
        val sensor = phoneGrvSensor(context)
        phoneGrvAvailable = sensor != null
        if (sensor == null) {
            Log.i(TAG, "Buds 360 phone GRV unsupported")
            return
        }
        val sm = context.getSystemService(
            Context.SENSOR_SERVICE
        ) as? SensorManager ?: return
        phoneSensorRegistered = runCatching {
            sm.registerListener(
                phoneSensorListener, sensor, 10_000,
                spatialHandler()
            )
        }.getOrDefault(false)
        Log.i(
            TAG,
            "Buds 360 phone GRV registered=$phoneSensorRegistered"
        )
    }

    private fun unregisterPhoneSensor(context: Context) {
        if (!phoneSensorRegistered) return
        phoneSensorRegistered = false
        runCatching {
            (context.getSystemService(Context.SENSOR_SERVICE)
                as? SensorManager)
                ?.unregisterListener(phoneSensorListener)
        }
        phoneGrv = null
        phoneGrvAtMs = 0L
    }

    private fun startPositionPoll(context: Context) {
        if (positionPolling) return
        positionPolling = true
        val generation = ++positionPollGeneration
        val runnable = object : Runnable {
            override fun run() {
                if (!positionPolling ||
                    generation != positionPollGeneration
                ) return
                if (spatialRunning && spatialHeadDesired) {
                    val euler = lastEuler
                        ?: GalaxyBudsSpatialEuler(0.0, 0.0, 0.0)
                    runCatching {
                        audioManager(context).setParameters(
                            GalaxyBudsSpatialPose
                                .formatPosition(euler)
                        )
                    }
                }
                spatialHandler().postDelayed(this, 10L)
            }
        }
        spatialHandler().post(runnable)
    }

    private fun stopPositionPoll() {
        positionPolling = false
        positionPollGeneration++
    }

    private fun startHeadLocked(context: Context) {
        poseSmoother.reset()
        initialBudsQ = null
        latestBudsQ = null
        lastEuler = null
        fusionUsedPhone = null
        headStartedAtMs = SystemClock.elapsedRealtime()
        registerPhoneSensor(context)
        // Samsung: enable=true;ht_enable=true; on new
        // platforms, plain enable=true; on old ones.
        if (semPlatformInt() >= 140100) {
            setSpatialParams(
                context,
                "g_effect_headtracking_fx;" +
                    "enable=true;ht_enable=true;",
                "head-on"
            )
        } else {
            setSpatialParams(
                context,
                "g_effect_headtracking_fx;enable=true;",
                "head-on-legacy"
            )
        }
        startPositionPoll(context)
        // Round 620: seed the wire at centre immediately
        // instead of waiting for the first GRV frame.
        runCatching {
            audioManager(context).setParameters(
                GalaxyBudsSpatialPose.formatPosition(
                    GalaxyBudsSpatialEuler(0.0, 0.0, 0.0)
                )
            )
        }
        Log.i(TAG, "Buds 360 head tracking started")
    }

    private fun stopHeadLocked(
        context: Context, spatialStillRunning: Boolean
    ) {
        stopPositionPoll()
        // Round 620: keep phone GRV warm while the 360
        // setting/head switch remain on, so a gate reopen
        // (media resume/re-wear) does not wait for sensor
        // registration + first sample again.
        if (!spatialSettingOn || !spatialHeadDesired) {
            unregisterPhoneSensor(context)
        }
        lastEuler = null
        latestBudsQ = null
        initialBudsQ = null
        fusionUsedPhone = null
        if (spatialStillRunning && semPlatformInt() >= 140100) {
            setSpatialParams(
                context,
                "g_effect_headtracking_fx;" +
                    "enable=true;ht_enable=false;",
                "head-off"
            )
        } else if (semPlatformInt() >= 140100) {
            setSpatialParams(
                context,
                "g_effect_headtracking_fx;" +
                    "enable=false;ht_enable=false;",
                "head-off-stop"
            )
        } else {
            setSpatialParams(
                context,
                "g_effect_headtracking_fx;enable=false;",
                "head-off-legacy"
            )
        }
        Log.i(TAG, "Buds 360 head tracking stopped")
    }

    private fun startRunningLocked(context: Context) {
        if (spatialRunning) return
        spatialRunning = true
        activateDolby(context)
        soundAliveWrite(context, "SPATIAL_AUDIO", 1)
        if (semPlatformInt() >= 140100) {
            setSpatialParams(
                context,
                "g_effect_headtracking_fx;enable=true;" +
                    "ht_enable=$spatialHeadDesired;",
                "running-on"
            )
        }
        if (spatialHeadDesired) startHeadLocked(context)
        Log.i(TAG, "Buds 360 running started")
    }

    private fun stopRunningLocked(context: Context) {
        if (!spatialRunning) return
        val headWasOn = spatialHeadDesired
        spatialRunning = false
        if (headWasOn) {
            stopHeadLocked(context, spatialStillRunning = false)
        } else if (semPlatformInt() >= 140100) {
            setSpatialParams(
                context,
                "g_effect_headtracking_fx;" +
                    "enable=false;ht_enable=false;",
                "running-off"
            )
        } else {
            setSpatialParams(
                context,
                "g_effect_headtracking_fx;enable=false;",
                "running-off-legacy"
            )
        }
        soundAliveWrite(context, "SPATIAL_AUDIO", 0)
        restoreDolby(context)
        Log.i(TAG, "Buds 360 running stopped")
    }

    private fun evaluateSpatialLocked(
        context: Context, reason: String
    ) {
        if (!spatialSettingOn || spatialSuspended) return
        val media = mediaActive(context)
        val route = routeProper(context)
        val screen = runCatching {
            (context.getSystemService(Context.POWER_SERVICE)
                as PowerManager).isInteractive
        }.getOrDefault(true)
        val grv = phoneGrvAvailable
            ?: (phoneGrvSensor(context) != null).also {
                phoneGrvAvailable = it
            }
        val gate = spatialConnected && media &&
            spatialWearingGate && route && (screen || grv)
        val signature = "conn=$spatialConnected " +
            "wear=$spatialWearingGate media=$media " +
            "route=$route screen=$screen grv=$grv " +
            "head=$spatialHeadDesired gate=$gate " +
            "running=$spatialRunning"
        if (signature != spatialGateSignature) {
            spatialGateSignature = signature
            Log.i(TAG, "Buds 360 gate $signature reason=$reason")
        }
        sendHeadtrackerAvailable(
            context,
            spatialConnected && spatialHeadDesired
        )
        if (gate && !spatialRunning) {
            startRunningLocked(context)
        } else if (!gate && spatialRunning) {
            stopRunningLocked(context)
        } else if (spatialRunning) {
            recoverDolby(context)
        }
    }

    private fun applyWearingLocked(
        context: Context, wearing: Boolean, immediate: Boolean
    ) {
        if (wearing && spatialWearingRaw &&
            !spatialWearingGate && wearingDelayRunnable != null
        ) {
            // Repeated snapshots must not restart the
            // Samsung 3 s wear-on delay forever.
            return
        }
        spatialWearingRaw = wearing
        wearingDelayRunnable?.let {
            spatialHandler?.removeCallbacks(it)
        }
        wearingDelayRunnable = null
        if (!wearing) {
            spatialWearingGate = false
            evaluateSpatialLocked(context, "wear-off")
            return
        }
        if (immediate || spatialWearingGate) {
            spatialWearingGate = true
            evaluateSpatialLocked(context, "wear-on")
            return
        }
        // Samsung delays wear-on by 3 s before running.
        // Round 615 identity guard: a dequeued stale
        // delay must not clear its replacement or open
        // the gate early after a quick off/on.
        lateinit var runnable: Runnable
        runnable = Runnable {
            synchronized(spatialLock) {
                if (wearingDelayRunnable !== runnable) {
                    return@Runnable
                }
                wearingDelayRunnable = null
                if (spatialWearingRaw && spatialConnected &&
                    spatialSettingOn && !spatialSuspended
                ) {
                    spatialWearingGate = true
                    evaluateSpatialLocked(context, "wear-on-delayed")
                }
            }
        }
        wearingDelayRunnable = runnable
        spatialHandler().postDelayed(runnable, 3_000L)
    }

    /**
     * Round 615: undo exactly the phone state we turned
     * on (feature/SoundAlive switch/sem). No-op when we
     * never turned it on, so restore/shutdown of a pair
     * that never used LiveBridge 360 cannot clear
     * Samsung's own manager state.
     */
    private fun cleanupSpatialLocked(context: Context) {
        stopRunningLocked(context)
        wearingDelayRunnable?.let {
            spatialHandler?.removeCallbacks(it)
        }
        wearingDelayRunnable = null
        spatialWearingRaw = false
        spatialWearingGate = false
        if (!spatialSettingOn && !spatialCleanupNeeded) {
            spatialHeadDesired = false
            stopGatePoll()
            spatialGateSignature = null
            return
        }
        spatialSettingOn = false
        spatialHeadDesired = false
        unregisterPhoneSensor(context)
        spatialCleanupNeeded = false
        setSpatialParams(
            context,
            "g_effect_headtracking_fx;feature=false;",
            "feature-off"
        )
        soundAliveWrite(context, "SPATIAL_AUDIO_SWITCH", 0)
        // Samsung keeps sem enabled while another Dolby
        // profile is active; never force it off.
        semSetEnabled(context, currentDolbyProfile(context) != 5)
        sendHeadtrackerAvailable(context, false)
        stopGatePoll()
        spatialGateSignature = null
    }

    /** Restore retry probe: desired-on but not configured. */
    fun spatialNeedsConfigure(): Boolean =
        !spatialSettingOn && !spatialSuspended

    /**
     * Desired 360/head switches plus live pair state.
     * Setting-on sequence runs once; running itself is
     * gate-driven (media/wearing/route), exactly like
     * ShtCore, so toggling with no media does not fake
     * a running spatializer.
     */
    fun configureSpatial(
        context: Context,
        spatial: Boolean,
        head: Boolean,
        connected: Boolean,
        wearing: Boolean,
        address: String?,
        immediateWearing: Boolean = false
    ): Boolean {
        val ctx = context.applicationContext
        spatialAppContext = ctx
        if (spatial && !spatialSupported(ctx)) {
            // Round 615: a gate that closes after we
            // already turned phone state on must clean
            // that state up, not leave it running.
            synchronized(spatialLock) {
                spatialSuspended = false
                cleanupSpatialLocked(ctx)
            }
            Log.i(TAG, "Buds 360 refused: phone gate")
            return false
        }
        synchronized(spatialLock) {
            if (!spatial) {
                // Setting-off always undoes our own phone
                // state, including after a shutdown left
                // feature=true behind (Round 615); it is a
                // no-op if we never turned it on. The
                // persisted desired state is the caller's.
                spatialSuspended = false
                spatialConnected = connected
                cleanupSpatialLocked(ctx)
                Log.i(TAG, "Buds 360 setting off")
                return true
            }
            ensureSpatialInfra(ctx)
            spatialSuspended = false
            spatialAddress = address ?: spatialAddress
            val wasSetting = spatialSettingOn
            val wasHead = spatialHeadDesired
            spatialHeadDesired = head
            spatialConnected = connected
            if (!wasSetting) {
                spatialSettingOn = true
                spatialCleanupNeeded = true
                setSpatialParams(
                    ctx,
                    "g_effect_headtracking_fx;feature=true;",
                    "feature-on"
                )
                soundAliveWrite(ctx, "SPATIAL_AUDIO_SWITCH", 1)
                semSetEnabled(ctx, true)
                sendDeviceConnected(ctx, connected)
                startGatePoll(ctx)
            }
            sendDeviceConnected(ctx, connected)
            val wasRunning = spatialRunning
            // A disconnected pair can never open the
            // wearing gate from a stale wearing flag.
            // Round 620: an explicit user toggle while
            // already wearing must not replay Samsung's
            // 3 s wear-on transition delay. Restore/state
            // paths keep the transition delay.
            applyWearingLocked(
                ctx, wearing && connected,
                immediate = immediateWearing
            )
            if (spatialHeadDesired) {
                // Pre-warm phone GRV before the running
                // gate opens.
                registerPhoneSensor(ctx)
            } else {
                unregisterPhoneSensor(ctx)
            }
            if (wasRunning && spatialRunning &&
                wasHead != spatialHeadDesired
            ) {
                if (spatialHeadDesired) {
                    startHeadLocked(ctx)
                } else {
                    stopHeadLocked(ctx, spatialStillRunning = true)
                }
            }
            evaluateSpatialLocked(ctx, "configure")
            val readback = runCatching {
                val s = audioManager(ctx).spatializer
                "available=${s.isAvailable} " +
                    "enabled=${s.isEnabled} " +
                    "head=${s.isHeadTrackerAvailable}"
            }.getOrDefault("readback-unavailable")
            Log.i(
                TAG,
                "Buds 360 configure spatial=$spatial " +
                    "head=$spatialHeadDesired " +
                    "running=$spatialRunning $readback"
            )
            return true
        }
    }

    /** Live pair state from SPP snapshots / wear frames. */
    fun updateSpatialState(
        context: Context,
        connected: Boolean,
        wearing: Boolean,
        address: String?
    ) {
        val ctx = context.applicationContext
        spatialAppContext = ctx
        synchronized(spatialLock) {
            if (!spatialSettingOn || spatialSuspended) return
            spatialAddress = address ?: spatialAddress
            spatialConnected = connected
            sendDeviceConnected(ctx, connected)
            if (!connected) {
                applyWearingLocked(ctx, false, immediate = true)
            } else {
                applyWearingLocked(ctx, wearing, immediate = false)
            }
            evaluateSpatialLocked(ctx, "state")
        }
    }

    fun updateSpatialWearing(context: Context, wearing: Boolean) {
        val ctx = context.applicationContext
        spatialAppContext = ctx
        synchronized(spatialLock) {
            if (!spatialSettingOn || spatialSuspended) return
            applyWearingLocked(ctx, wearing, immediate = false)
            evaluateSpatialLocked(ctx, "wear-frame")
        }
    }

    /**
     * Disconnect/simulator shutdown: running stops, the
     * phone state we turned on is undone and SoundAlive
     * device-connected clears, but the user's persisted
     * setting is not rewritten; reconnect reconfigures
     * from prefs. Round 615: leaving feature=true /
     * SPATIAL_AUDIO_SWITCH=1 / sem enabled behind after
     * disconnect could spatialize a later route, and a
     * setting toggled off while disconnected then never
     * cleaned it on reconnect.
     */
    fun shutdownSpatial(context: Context) {
        val ctx = context.applicationContext
        spatialAppContext = ctx
        synchronized(spatialLock) {
            cleanupSpatialLocked(ctx)
            spatialSuspended = true
            spatialConnected = false
            sendDeviceConnected(ctx, false)
            Log.i(TAG, "Buds 360 shutdown (disconnect/simulator)")
        }
    }

    /**
     * Buds GRV quaternion (x,y,z,w) + role byte. Neck
     * pitch keeps its own order; 360 fusion converts to
     * w,x,y,z, fuses phone GRV + head-to-buds constant,
     * and the 10 ms poll sends Euler x128. Malformed
     * quaternions never invent movement.
     */
    fun onHeadPose(
        context: Context, q: FloatArray, role: Boolean = false
    ) {
        if (q.size < 4) return
        val norm = kotlin.math.sqrt(
            q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]
        )
        if (!norm.isFinite() || norm < 0.5f || norm > 1.5f) return
        NeckEngine.onPose(context, q)
        if (!spatialRunning || !spatialHeadDesired) return
        synchronized(spatialLock) {
            if (!spatialRunning || !spatialHeadDesired) return
            if (role != latestBudsRole) {
                // Role switch: no yaw delta accumulation
                // across the other bud's frame.
                poseSmoother.reset()
                initialBudsQ = null
                lastEuler = null
                fusionUsedPhone = null
                headStartedAtMs = SystemClock.elapsedRealtime()
            }
            latestBudsRole = role
            latestBudsQ = q.copyOf(4)
            val now = SystemClock.elapsedRealtime()
            // Round 615: a phone GRV sample older than
            // 1 s is stale (sensor paused/screen off);
            // fusing buds motion against a frozen phone
            // pose invents head movement. Switching
            // fusion source re-baselines, because the
            // buds-only and phone-relative yaw frames
            // differ by a constant that would otherwise
            // become a permanent offset.
            val freshPhone = phoneGrv?.takeIf {
                now - phoneGrvAtMs <= 1_000L
            }
            val usePhone = freshPhone != null
            if (fusionUsedPhone != null &&
                fusionUsedPhone != usePhone
            ) {
                poseSmoother.reset()
                initialBudsQ = q.copyOf(4)
                lastEuler = null
                headStartedAtMs = now
                Log.i(
                    TAG,
                    "Buds 360 fusion source phone=$usePhone; " +
                        "re-baselining"
                )
            }
            fusionUsedPhone = usePhone
            if (initialBudsQ == null) initialBudsQ = q.copyOf(4)
            val raw = GalaxyBudsSpatialPose.relativeEuler(
                q, freshPhone, role, initialBudsQ
            ) ?: return
            // Round 620 REA: Samsung recentering finishes
            // on the first attitude sample; holding yaw at
            // zero for 1 s was LiveBridge-only latency.
            lastEuler = poseSmoother.next(
                raw, recenterReady = true
            )
            if (now - lastPoseLogMs >= 1_000L) {
                lastPoseLogMs = now
                val e = lastEuler
                Log.i(
                    TAG,
                    "Buds 360 pose yaw=${e?.yawDeg} " +
                        "pitch=${e?.pitchDeg} roll=${e?.rollDeg} " +
                        "role=$role phoneGrv=$usePhone " +
                        "wire=${e?.let {
                            GalaxyBudsSpatialPose.formatPosition(it)
                        }}"
                )
            }
        }
    }

    // ---- Neck posture reminders ----

    internal object NeckEngine {
        @Volatile var enabled = false
        @Volatile var intervalMinutes = 20
        @Volatile private var wearingSinceMs = 0L
        @Volatile private var badSinceMs = 0L
        @Volatile private var lastNotifyMs = 0L
        @Volatile private var baselinePitch: Float? = null
        @Volatile var calibrating = false
        private var calSamples = mutableListOf<Float>()
        @Volatile private var modelName: String? = null

        private fun prefs(context: Context) =
            context.applicationContext.getSharedPreferences(
                "buds_feature_settings", Context.MODE_PRIVATE
            )

        fun setEnabled(
            context: Context, on: Boolean, interval: Int,
            model: GalaxyBudsModel? = null
        ) {
            enabled = on
            intervalMinutes = interval
            wearingSinceMs = 0L
            badSinceMs = 0L
            if (model != null) modelName = model.name
            // Round 583: restore the persisted baseline.
            // neckCalibrated survived restarts but the pitch
            // itself was RAM-only, so reminders silently
            // never fired after a process restart.
            val name = modelName
            if (name != null && baselinePitch == null) {
                val store = prefs(context)
                if (store.getBoolean(name + "_neckCalibrated", false) &&
                    store.contains(name + "_neckBaselinePitch")
                ) {
                    baselinePitch = store.getFloat(
                        name + "_neckBaselinePitch", 0f
                    )
                }
            }
            if (!on) cancelNotification(context)
            Log.i(TAG, "Buds neck engine on=$on interval=$interval")
        }

        fun startCalibration(model: GalaxyBudsModel? = null) {
            if (model != null) modelName = model.name
            calibrating = true
            calSamples = mutableListOf()
        }

        /** Disconnect/simulator: no reminders from a dead pair. */
        fun shutdown(context: Context) {
            enabled = false
            calibrating = false
            calSamples = mutableListOf()
            wearingSinceMs = 0L
            badSinceMs = 0L
            cancelNotification(context)
            Log.i(TAG, "Buds neck engine shutdown")
        }

        /** Returns true when calibration collected enough. */
        fun onPose(context: Context, q: FloatArray): Boolean {
            // Raw GRV order is x,y,z,w. Pitch uses
            // 2*(w*x - z*y) in that representation.
            val pitch = Math.toDegrees(
                kotlin.math.asin(
                    (2.0 * (q[3] * q[0] - q[2] * q[1]))
                        .coerceIn(-1.0, 1.0)
                )
            ).toFloat()
            if (calibrating) {
                calSamples += pitch
                if (calSamples.size >= 40) {
                    baselinePitch = calSamples.average().toFloat()
                    calibrating = false
                    // Persist with the calibrated flag so a
                    // restart restores the same baseline.
                    modelName?.let { name ->
                        prefs(context).edit()
                            .putFloat(
                                name + "_neckBaselinePitch",
                                baselinePitch ?: 0f
                            )
                            .putBoolean(name + "_neckCalibrated", true)
                            .apply()
                    }
                    Log.i(
                        TAG,
                        "Buds neck calibrated base=$baselinePitch"
                    )
                    return true
                }
                return false
            }
            if (!enabled) return false
            val base = baselinePitch ?: return false
            val now = SystemClock.elapsedRealtime()
            if (wearingSinceMs == 0L) wearingSinceMs = now
            val bent = abs(pitch - base) > 25f
            if (bent) {
                if (badSinceMs == 0L) badSinceMs = now
            } else {
                badSinceMs = 0L
            }
            val wornLong = now - wearingSinceMs >=
                intervalMinutes * 60_000L
            val badLong = badSinceMs != 0L &&
                now - badSinceMs >= 60_000L
            if ((wornLong || badLong) &&
                now - lastNotifyMs >= intervalMinutes * 60_000L
            ) {
                lastNotifyMs = now
                wearingSinceMs = now
                notify(context)
            }
            return false
        }

        fun onWearingChanged(wearing: Boolean) {
            if (!wearing) {
                wearingSinceMs = 0L
                badSinceMs = 0L
            } else if (wearingSinceMs == 0L) {
                wearingSinceMs = SystemClock.elapsedRealtime()
            }
        }

        private fun notify(context: Context) {
            val nm = context.getSystemService(
                Context.NOTIFICATION_SERVICE
            ) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(
                    "livebridge_neck_stretch",
                    "Giãn cổ Galaxy Buds",
                    NotificationManager.IMPORTANCE_DEFAULT
                )
            )
            val n = NotificationCompat.Builder(
                context, "livebridge_neck_stretch"
            )
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Giãn cổ")
                .setContentText(
                    "Ngẩng đầu, xoay cổ nhẹ nhàng vài giây nhé."
                )
                .setAutoCancel(true)
                .build()
            nm.notify(0x4E45434B, n)
            Log.i(TAG, "Buds neck reminder posted")
        }

        private fun cancelNotification(context: Context) {
            (context.getSystemService(
                Context.NOTIFICATION_SERVICE
            ) as NotificationManager).cancel(0x4E45434B)
        }
    }

    // ---- Voice notifications TTS ----

    internal object VoiceNoti {
        @Volatile var enabled = false
        @Volatile var ignoreScreenOn = false
        private var tts: TextToSpeech? = null
        private var ready = false
        private var focusRequest: AudioFocusRequest? = null
        /** Set by SPP client: sends msg 164 [1]/[0]. */
        @Volatile var statusSink: ((Boolean) -> Unit)? = null

        fun configure(
            context: Context, on: Boolean, ignoreScreen: Boolean
        ) {
            enabled = on
            ignoreScreenOn = ignoreScreen
            if (on) ensureTts(context) else stop()
            Log.i(TAG, "Buds voice noti on=$on ignore=$ignoreScreen")
        }

        private fun ensureTts(context: Context) {
            if (tts != null) return
            val app = context.applicationContext
            tts = TextToSpeech(app) { status ->
                ready = status == TextToSpeech.SUCCESS
                if (ready) {
                    tts?.language = Locale.getDefault()
                    tts?.setOnUtteranceProgressListener(
                        object : UtteranceProgressListener() {
                            override fun onStart(id: String?) {
                                statusSink?.invoke(true)
                            }
                            override fun onDone(id: String?) {
                                statusSink?.invoke(false)
                                abandonFocus(app)
                            }
                            @Deprecated("deprecated")
                            override fun onError(id: String?) {
                                statusSink?.invoke(false)
                                abandonFocus(app)
                            }
                        }
                    )
                }
                Log.i(TAG, "Buds voice noti TTS ready=$ready")
            }
        }

        fun speak(context: Context, text: String) {
            if (!enabled || text.isBlank()) return
            if (ignoreScreenOn) {
                val pm = context.getSystemService(
                    Context.POWER_SERVICE
                ) as PowerManager
                if (pm.isInteractive) return
            }
            ensureTts(context)
            handler.postDelayed({
                if (!enabled || !ready) return@postDelayed
                requestFocus(context)
                val params = Bundle().apply {
                    putInt(
                        TextToSpeech.Engine.KEY_PARAM_STREAM,
                        AudioManager.STREAM_MUSIC
                    )
                }
                tts?.speak(
                    text.take(300),
                    TextToSpeech.QUEUE_ADD,
                    params,
                    "livebridge-voice-noti-" +
                        SystemClock.elapsedRealtime()
                )
            }, 1_500L)
        }

        fun stop() {
            tts?.stop()
            statusSink?.invoke(false)
        }

        /** Disconnect/simulator: never speak for a dead pair. */
        fun shutdown(context: Context) {
            enabled = false
            ignoreScreenOn = false
            tts?.stop()
            // Clear the sink before invoking it would send a
            // status frame to the disconnected pair.
            statusSink = null
            abandonFocus(context.applicationContext)
            Log.i(TAG, "Buds voice noti shutdown")
        }

        private fun requestFocus(context: Context) {
            val am = context.getSystemService(
                Context.AUDIO_SERVICE
            ) as AudioManager
            val req = AudioFocusRequest.Builder(
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
            ).setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                    .setContentType(
                        AudioAttributes.CONTENT_TYPE_SPEECH
                    ).build()
            ).build()
            focusRequest = req
            am.requestAudioFocus(req)
        }

        private fun abandonFocus(context: Context) {
            val am = context.getSystemService(
                Context.AUDIO_SERVICE
            ) as AudioManager
            focusRequest?.let { am.abandonAudioFocusRequest(it) }
            focusRequest = null
        }
    }

    fun screenOn(context: Context): Boolean =
        (context.getSystemService(Context.POWER_SERVICE)
            as PowerManager).isInteractive

    fun notificationAccessGranted(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ).orEmpty()
        return enabled.contains(context.packageName)
    }
}
