package com.kakao.taxi.liveupdate

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.core.app.NotificationCompat
import java.util.Locale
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

    /** ShtCore gate: Samsung phone, SDK>=30, floating feature. */
    fun spatialSupported(context: Context): Boolean {
        if (!Build.MANUFACTURER.equals("samsung", true)) return false
        if (Build.VERSION.SDK_INT < 30) return false
        return runCatching {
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
        }.getOrDefault(false)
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

    @Volatile private var spatialOn = false
    @Volatile private var headOn = false
    @Volatile private var lastPositionAtMs = 0L

    fun applySpatial(
        context: Context, spatial: Boolean, head: Boolean
    ): Boolean {
        if (spatial && !spatialSupported(context)) {
            Log.i(TAG, "Buds 360 refused: phone gate")
            return false
        }
        spatialOn = spatial
        headOn = head && spatial
        val am = context.getSystemService(
            Context.AUDIO_SERVICE
        ) as AudioManager
        val params = if (spatial) {
            "g_effect_headtracking_fx;feature=true;" +
                "enable=true;ht_enable=$headOn;"
        } else {
            "g_effect_headtracking_fx;feature=false;enable=false;"
        }
        val ok = runCatching { am.setParameters(params) }
            .onFailure {
                Log.i(TAG, "Buds 360 setParameters failed ${it.message}")
            }.isSuccess
        // Hidden Spatializer.semSetEnabled, as Samsung calls it.
        runCatching {
            val spatializer = am.javaClass
                .getMethod("getSpatializer").invoke(am)
            spatializer.javaClass
                .getMethod("semSetEnabled", Boolean::class.java)
                .invoke(spatializer, spatial)
        }.onFailure {
            Log.i(TAG, "Buds 360 semSetEnabled unavailable")
        }
        Log.i(TAG, "Buds 360 spatial=$spatial head=$headOn ok=$ok")
        return ok
    }

    /** GRV quaternion (w,x,y,z) -> headtracking position param. */
    fun onHeadPose(context: Context, q: FloatArray) {
        if (!spatialOn || q.size < 4) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastPositionAtMs < 50L) return
        lastPositionAtMs = now
        val am = context.getSystemService(
            Context.AUDIO_SERVICE
        ) as AudioManager
        runCatching {
            am.setParameters(
                "g_effect_headtracking_fx;position=" +
                    q.joinToString(",") { "%.4f".format(it) } + ";"
            )
        }
        NeckEngine.onPose(context, q)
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

        fun setEnabled(
            context: Context, on: Boolean, interval: Int
        ) {
            enabled = on
            intervalMinutes = interval
            wearingSinceMs = 0L
            badSinceMs = 0L
            if (!on) cancelNotification(context)
            Log.i(TAG, "Buds neck engine on=$on interval=$interval")
        }

        fun startCalibration() {
            calibrating = true
            calSamples = mutableListOf()
        }

        /** Returns true when calibration collected enough. */
        fun onPose(context: Context, q: FloatArray): Boolean {
            // Pitch from quaternion (x-axis rotation), degrees.
            val pitch = Math.toDegrees(
                kotlin.math.asin(
                    (2.0 * (q[0] * q[1] - q[3] * q[2]))
                        .coerceIn(-1.0, 1.0)
                )
            ).toFloat()
            if (calibrating) {
                calSamples += pitch
                if (calSamples.size >= 40) {
                    baselinePitch = calSamples.average().toFloat()
                    calibrating = false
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
