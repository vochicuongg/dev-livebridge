package com.kakao.taxi

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.ContentValues
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.util.Log
import android.widget.Toast
import android.view.View
import android.view.ViewGroup
import android.content.res.Configuration
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutManagerCompat
import com.kakao.taxi.liveupdate.AppPresentationOverridesCodec
import com.kakao.taxi.liveupdate.AppPresentationOverridesLoader
import com.kakao.taxi.liveupdate.ConnectedDeviceScanner
import com.kakao.taxi.liveupdate.ConverterPrefs
import com.kakao.taxi.liveupdate.ConversionLogStore
import com.kakao.taxi.liveupdate.DeviceBlocker
import com.kakao.taxi.liveupdate.DeviceProps
import com.kakao.taxi.liveupdate.FlashlightController
import com.kakao.taxi.liveupdate.GalaxyBudsEqState
import com.kakao.taxi.liveupdate.GalaxyBudsCommandPolicy
import com.kakao.taxi.liveupdate.GalaxyBudsFeature
import com.kakao.taxi.liveupdate.GalaxyBudsModel
import com.kakao.taxi.liveupdate.GalaxyBudsUnknownProbePolicy
import com.kakao.taxi.liveupdate.GalaxyBudsAdvanced
import com.kakao.taxi.liveupdate.GalaxyBudsSimulator
import com.kakao.taxi.liveupdate.GalaxyBudsNoiseMode
import com.kakao.taxi.liveupdate.ConnectedDeviceInfo
import com.kakao.taxi.liveupdate.ConnectedDeviceKind
import com.kakao.taxi.liveupdate.GalaxyBudsBleScanner
import com.kakao.taxi.liveupdate.GalaxyWatchCodeProbe
import com.kakao.taxi.liveupdate.GalaxyWatchColourCapture
import com.kakao.taxi.liveupdate.GalaxyWatchEasySetup
import com.kakao.taxi.liveupdate.GalaxyWatchTheme
import com.kakao.taxi.liveupdate.GalaxyBudsSppClient
import com.kakao.taxi.liveupdate.FlashlightForegroundService
import com.kakao.taxi.liveupdate.InstalledAppsRepository
import com.kakao.taxi.liveupdate.KeepAliveForegroundService
import com.kakao.taxi.liveupdate.LiveBridgeTileService
import com.kakao.taxi.liveupdate.LiveParserDictionary
import com.kakao.taxi.liveupdate.LiveParserDictionaryLoader
import com.kakao.taxi.liveupdate.LiveUpdateNotifier
import com.kakao.taxi.liveupdate.LiveUpdateNotificationListenerService
import com.kakao.taxi.liveupdate.NetworkSpeedForegroundService
import com.kakao.taxi.liveupdate.NowBriefAlarm
import com.kakao.taxi.liveupdate.NowBriefCapsule
import com.kakao.taxi.liveupdate.NowBriefContentSettings
import com.kakao.taxi.liveupdate.EnergyVideoPreload
import com.kakao.taxi.liveupdate.EnergyVideoViewFactory
import com.kakao.taxi.liveupdate.NowBriefEnergy
import com.kakao.taxi.liveupdate.NowBriefHealth
import com.kakao.taxi.liveupdate.NowBriefMusic
import com.kakao.taxi.liveupdate.NowBriefNews
import com.kakao.taxi.liveupdate.NowBriefWeather
import com.kakao.taxi.liveupdate.NowBriefWidget
import com.kakao.taxi.liveupdate.WearOsLiveUpdatesPolicy
import com.kakao.taxi.liveupdate.PromotedAccessPolicy
import com.kakao.taxi.liveupdate.NativeAppStrings
import com.kakao.taxi.liveupdate.SamsungBatteryWidgetHost
import com.kakao.taxi.liveupdate.SamsungDeviceIcons
import com.kakao.taxi.liveupdate.SetupBackup
import com.kakao.taxi.liveupdate.networkspeed.NetworkSpeedController
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodChannel
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : FlutterActivity() {
    private var platformChannel: MethodChannel? = null
    private var pendingDestination: String? = null
    // F94: opaque cover over the previous Flutter
    // frame during external bring-forward, removed
    // when Dart signals the destination frame ready
    // (or by timeout, never stuck).
    private var destinationCover: View? = null
    private val destinationCoverHandler =
        Handler(Looper.getMainLooper())
    private val destinationCoverTimeout = Runnable {
        removeDestinationCover()
    }
    private var notificationPermissionResult: MethodChannel.Result? = null
    private var bluetoothConnectPermissionResult: MethodChannel.Result? = null
    private var weatherLocationResult: MethodChannel.Result? = null
    // Round 396/599: last Buds entry with SPP detail, held
    // only while native holding proves the pair present.
    private var lastBudsHomeDevice: ConnectedDeviceInfo? = null

    // Round 278/353: LiveBridge EQ. Finds the connected Buds
    // pair with catalogued preset EQ (custom where supported)
    // and runs the SPP operation on the persistent session;
    // result posted back on the main thread.
    private fun budsEqDevice(): Triple<String, GalaxyBudsModel, String?>? {
        // Round 355: EQ must bind to the same merged entry
        // Galaxy Buds home shows (SPP-detail twin preferred).
        // The raw scan's first EQUALIZER entry can be the LE
        // twin, whose address has no live SPP session, which
        // left Equalizer greyed out and preset taps dead
        // while home looked connected.
        val device = budsHomeDevice() ?: return null
        val model = device.budsModel ?: return null
        if (!model.hasFeature(GalaxyBudsFeature.EQUALIZER)) {
            return null
        }
        return Triple(device.address, model, device.name)
    }

    private fun budsEqResult(
        res: MethodChannel.Result,
        state: GalaxyBudsEqState,
        deviceName: String?
    ) {
        runOnUiThread {
            res.success(
                mapOf<String, Any?>(
                    "supported" to state.supported,
                    "connected" to state.connected,
                    "bands" to state.bands,
                    "presetBands" to state.presetBands,
                    "savedBands" to state.savedBands,
                    "preset" to state.preset,
                    "enabled" to state.enabled,
                    "ownership" to state.ownership,
                    "confirmed" to state.confirmed,
                    "error" to state.error,
                    "deviceName" to deviceName
                )
            )
        }
    }

    // Round 286: Galaxy Buds home. Capability catalog on the
    // model drives which entries the UI shows; battery/noise
    // come from the same SPP snapshot Now Bar uses.
    private fun budsHomeDevice(): ConnectedDeviceInfo? {
        val devices = GalaxyBudsSppClient.mergeInto(
            ConnectedDeviceScanner.scan(applicationContext)
        ).filter { it.budsModel != null }
        // Prefer the entry already carrying SPP detail (the
        // classic twin), then a known model over UNKNOWN.
        val selected = devices.firstOrNull { it.hasBudsDetail }
            ?: devices.firstOrNull {
                it.budsModel != GalaxyBudsModel.UNKNOWN
            }
            ?: devices.firstOrNull()
        if (selected == null) {
            // Round 396/599: scan can lose both twins while
            // the lid is open. Keep showing the last snapshot
            // while native holding proves the pair present
            // (SPP/grace, or fresh own-pair BLE with no total
            // cap); mergeInto still decides the levels shown.
            val held = lastBudsHomeDevice ?: return null
            if (!GalaxyBudsSppClient.hasHeldSnapshot(
                    held.address, held.budsModel
                )
            ) {
                return null
            }
            return GalaxyBudsSppClient.mergeInto(
                listOf(held)
            ).firstOrNull()
        }
        if (selected.hasBudsDetail) {
            lastBudsHomeDevice = selected
        }
        if (selected.budsColorName != null) return selected
        // Round 302: a Buds pair scans as LE + classic twins and
        // only one twin may carry the device-ID UUID that proves
        // the colour. Borrow it from the same pair's twin so the
        // home screen does not fall back to the Silver PNG for a
        // White pair just because the detail twin lacked the UUID.
        val twin = devices.firstOrNull { other ->
            other.budsColorName != null &&
                other.budsModel == selected.budsModel &&
                (other.name == null || selected.name == null ||
                    other.name.equals(selected.name, ignoreCase = true))
        } ?: return selected
        val colored = selected.copy(budsColorName = twin.budsColorName)
        if (colored.hasBudsDetail) {
            lastBudsHomeDevice = colored
        }
        return colored
    }


    private fun renameBuds(newName: String): Map<String, Any?> {
        fun result(ok: Boolean, message: String) = mapOf<String, Any?>(
            "ok" to ok, "message" to message,
            "state" to budsHomeMap(budsHomeDevice())
        )
        if (GalaxyBudsSimulator.enabled) {
            return result(false, "Đang giả lập, không đổi tên tai nghe thật")
        }
        if (newName.isEmpty() || newName.contains('\n')) {
            return result(false, "Tên không hợp lệ")
        }
        val info = budsHomeDevice()
            ?: return result(false, "Chưa kết nối tai nghe")
        if (info.budsModel?.hasFeature(
                GalaxyBudsFeature.RENAME
            ) != true
        ) {
            return result(false, "Chưa nhận diện được model tai nghe")
        }
        if (ContextCompat.checkSelfPermission(
                this, Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return result(false, "Chưa cấp quyền Bluetooth")
        }
        val adapter = (getSystemService(Context.BLUETOOTH_SERVICE)
            as? BluetoothManager)?.adapter
            ?: return result(false, "Bluetooth chưa bật")
        val bonded = runCatching { adapter.bondedDevices }
            .getOrNull().orEmpty()
        val device: BluetoothDevice = bonded.firstOrNull {
            it.address == info.address
        } ?: bonded.firstOrNull {
            runCatching { it.name }.getOrNull()
                ?.equals(info.name, ignoreCase = true) == true
        } ?: runCatching { adapter.getRemoteDevice(info.address) }
            .getOrNull()
            ?: return result(false, "Không tìm thấy tai nghe đã ghép nối")
        fun callHidden(name: String, vararg args: Any): Any? {
            val types = args.map {
                when (it) {
                    is ByteArray -> ByteArray::class.java
                    is String -> String::class.java
                    else -> it.javaClass
                }
            }.toTypedArray()
            val method = device.javaClass.getMethod(name, *types)
            return method.invoke(device, *args)
        }
        var lastError: String? = null
        // Round 305: remember which source was written so the
        // readback checks that same source. The metadata path
        // writes the remote name; reading the alias afterwards
        // always showed the old name and reported false failure.
        var wroteMetadata = false
        var expectedName = newName
        // Metadata path first (Samsung order).
        runCatching {
            val probe = callHidden(
                "semGetMetadata", byteArrayOf(0x05, 0xC1.toByte())
            ) as? ByteArray
            val maxByte = probe?.getOrNull(3)?.toInt()?.and(0xFF) ?: 0
            val editableProbe = callHidden(
                "semGetMetadata", byteArrayOf(0x06, 0xC1.toByte())
            ) as? ByteArray
            val editable =
                editableProbe?.getOrNull(3)?.toInt()?.and(0xFF) == 1
            if (maxByte > 0 && editable) {
                var trimmed = newName
                while (trimmed.toByteArray(Charsets.UTF_8).size >
                    maxByte && trimmed.isNotEmpty()
                ) {
                    trimmed = trimmed.dropLast(1)
                }
                val utf8 = trimmed.toByteArray(Charsets.UTF_8)
                val payload = byteArrayOf(
                    0x08, 0x03, utf8.size.toByte()
                ) + utf8
                callHidden("semSetMetadata", payload)
                wroteMetadata = true
                expectedName = trimmed
                Log.i("LiveUpdateListener",
                    "Buds rename metadata maxByte=$maxByte")
            } else {
                throw IllegalStateException(
                    "metadata unsupported maxByte=$maxByte"
                )
            }
        }.onFailure { lastError = it.cause?.message ?: it.message }
        if (lastError != null) {
            // Alias fallback: semSetAlias Boolean, else
            // setAlias Int (0 = success), 51-char Samsung limit.
            val aliasName = newName.take(51)
            val aliasOk = runCatching {
                callHidden("semSetAlias", aliasName) as? Boolean
            }.getOrNull() == true || runCatching {
                (callHidden("setAlias", aliasName) as? Number)
                    ?.toInt() == 0
            }.getOrDefault(false)
            if (!aliasOk) {
                Log.i("LiveUpdateListener",
                    "Buds rename failed: $lastError")
                return result(
                    false,
                    "Không đổi được tên trên máy này."
                )
            }
            lastError = null
        }
        // Readback verification from the source just written;
        // never report fake success, never false-fail by
        // reading a different source than the write.
        val readback = if (wroteMetadata) {
            runCatching {
                val raw = callHidden(
                    "semGetMetadata", byteArrayOf(0x08, 0x03)
                ) as? ByteArray ?: return@runCatching null
                // Reply mirrors the write payload:
                // [0x08, 0x03, len, utf8...]. Parse that shape,
                // else fall back to the whole buffer trimmed.
                val body = if (raw.size >= 3 &&
                    raw[0] == 0x08.toByte() &&
                    raw[1] == 0x03.toByte()
                ) {
                    val len = raw[2].toInt() and 0xFF
                    raw.copyOfRange(
                        3, minOf(raw.size, 3 + len)
                    )
                } else {
                    raw
                }
                String(body, Charsets.UTF_8)
                    .trim('\u0000', ' ')
                    .takeIf { it.isNotEmpty() }
            }.getOrNull()
        } else {
            expectedName = newName.take(51)
            runCatching {
                callHidden("semGetAlias") as? String
            }.getOrNull() ?: runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    device.alias
                } else {
                    null
                }
            }.getOrNull()
        }
        Log.i("LiveUpdateListener",
            "Buds rename readback=$readback " +
                "expected=$expectedName metadata=$wroteMetadata")
        return if (readback?.trim() == expectedName) {
            result(true, "Đã đổi tên tai nghe")
        } else {
            result(false, "Tên chưa thay đổi, thử lại sau.")
        }
    }

    private fun budsHomeMap(device: ConnectedDeviceInfo?): Map<String, Any?> {
        val model = device?.budsModel
        // Round 597: UNKNOWN on the legacy channel is the
        // original-Buds generation, which never reports a
        // case percent; hide the case column like BUDS.
        val reportsCaseBattery =
            model?.reportsCaseBattery != false &&
                device?.budsUnknownProbeChannel
                    ?.reportsCaseBattery != false
        // Round 623: selected Bộ chỉnh âm mode for the menu
        // subtitle (blue, like Samsung). Simulator reads
        // its own store; real pair reads the saved EQ
        // profile, never a guessed mode.
        val eqSelection: Pair<Int?, Boolean> = when {
            model == null -> null to true
            GalaxyBudsSimulator.enabled &&
                model == GalaxyBudsSimulator.model ->
                GalaxyBudsSimulator.eqPreset(applicationContext) to
                    GalaxyBudsSimulator.eqEnabled(applicationContext)
            else -> GalaxyBudsSppClient.savedEqSelection(
                applicationContext, model
            )
        }
        return mapOf<String, Any?>(
            "connected" to (device != null),
            "simulatorEnabled" to GalaxyBudsSimulator.enabled,
            "simulatorModel" to GalaxyBudsSimulator.model.name,
            "simulatorColor" to GalaxyBudsSimulator.colorName,
            "simulatorModels" to GalaxyBudsSimulator.models.map {
                mapOf<String, Any?>(
                    "model" to it.name,
                    "name" to it.displayName,
                    "colors" to
                        GalaxyBudsSimulator.colorsByModel[it]
                )
            },
            "deviceName" to device?.name,
            "model" to model?.name,
            "modelName" to model?.displayName,
            "manualCode" to model?.manualCode,
            "touchProfile" to model?.touchProfile?.name,
            "eqPresetCount" to (model?.let {
                GalaxyBudsCommandPolicy.eqPresetCount(it)
            } ?: 0),
            "eqPreset" to eqSelection.first,
            "eqEnabled" to eqSelection.second,
            "colorName" to device?.budsColorName,
            "batteryLeft" to device?.budsBatteryLeft,
            "batteryRight" to device?.budsBatteryRight,
            // Original Buds never reports case battery;
            // Dart must never receive a stale case percent.
            "batteryCase" to if (reportsCaseBattery) {
                device?.budsBatteryCase
            } else {
                null
            },
            "chargingLeft" to (device?.budsChargingLeft ?: false),
            "chargingRight" to (device?.budsChargingRight ?: false),
            "chargingCase" to ((device?.budsChargingCase ?: false) &&
                reportsCaseBattery),
            // Round 342: same ETA minutes Now Bar shows.
            "etaLeftMinutes" to device?.budsEtaLeftMinutes,
            "etaRightMinutes" to device?.budsEtaRightMinutes,
            "etaCaseMinutes" to device?.budsEtaCaseMinutes,
            // Round 350: learning day while the 7-day ETA
            // window runs; null once numeric ETA shows.
            "etaLearningLeftDay" to device?.budsEtaLearningLeftDay,
            "etaLearningRightDay" to device?.budsEtaLearningRightDay,
            "etaLearningCaseDay" to device?.budsEtaLearningCaseDay,
            "connectedLeft" to (device?.budsConnectedLeft ?: false),
            "connectedRight" to (device?.budsConnectedRight ?: false),
            "connectedCase" to ((device?.budsConnectedCase ?: false) &&
                reportsCaseBattery),
            "wearingLeft" to (device?.budsWearingLeft ?: false),
            "wearingRight" to (device?.budsWearingRight ?: false),
            "inCaseLeft" to (device?.budsInCaseLeft ?: false),
            "inCaseRight" to (device?.budsInCaseRight ?: false),
            "sessionConnected" to (device?.budsSessionConnected ?: false),
            "reportsCaseBattery" to reportsCaseBattery,
            // Round 317: shared confirmed mode (see Now Bar).
            "noiseMode" to (device?.let {
                com.kakao.taxi.liveupdate.GalaxyBudsSppClient
                    .confirmedNoiseMode(it.address, model)
            } ?: device?.budsNoiseMode)?.name,
            "noiseModes" to (model?.noiseModes?.map { it.name }
                ?: emptyList<String>()),
            // Round 314: pending switch + shared 1s cooldown,
            // so Galaxy Buds home slides/rests exactly like
            // Now Bar whichever surface started the switch.
            "noisePendingMode" to device?.let {
                GalaxyBudsSppClient.pendingMode(it.address, model)?.name
            },
            "noisePendingFromMode" to device?.let {
                GalaxyBudsSppClient.pendingFromMode(
                    it.address, model
                )?.name
            },
            "noisePendingProgress" to (device?.let {
                GalaxyBudsSppClient.pendingProgress(it.address, model)
            } ?: 0f),
            "noisePendingArriving" to (device?.let {
                GalaxyBudsSppClient.pendingArriving(it.address, model)
            } ?: false),
            "noisePendingGeneration" to (device?.let {
                GalaxyBudsSppClient.pendingGeneration(it.address, model)
            } ?: 0L),
            "noiseCooldownMs" to (device?.let {
                GalaxyBudsSppClient.noiseCooldownRemainingMs(
                    it.address, model
                )
            } ?: 0L),
            "noiseTapAccepted" to false,
            // Round 353: revision-gated features stay hidden
            // until a status frame proves the firmware.
            "features" to (model?.availableFeatures(
                GalaxyBudsSppClient.extRevision(device?.address, model)
            )?.map { it.name } ?: emptyList<String>()),
            // Round 290: per-model feature settings, persisted
            // so Buds3 / Buds3 Pro / FE each keep their own.
            "touchLocked" to (model?.hasFeature(
                GalaxyBudsFeature.TOUCH_LOCK
            ) == true && budsSetting(model, "touchLocked", false)),
            "touchHoldLeft" to budsSetting(model, "touchHoldLeft", 2),
            "touchHoldRight" to budsSetting(model, "touchHoldRight", 2),
            "mediaControls" to budsSetting(model, "mediaControls", true),
            "callPinch" to budsSetting(model, "callPinch", true),
            "callPinchHold" to budsSetting(model, "callPinchHold", true),
            // REA: Spotify/Mindfulness pinch-hold options only
            // appear when the companion app is installed.
            "spotifyAvailable" to packageInstalled("com.spotify.music"),
            "mindfulnessAvailable" to
                packageInstalled("com.sec.android.app.shealth"),
            "interpreterAvailable" to
                packageInstalled("com.samsung.android.app.interpreter"),
            "inEarDetection" to budsSetting(model, "inEar", true),
            "gamingMode" to budsSetting(model, "gaming", false),
            // Round 295 REA-proven Buds3 audio/system settings,
            // persisted per model like touch settings.
            "voiceDetect" to budsSetting(model, "voiceDetect", false),
            "voiceDetectDuration" to
                budsSetting(model, "voiceDetectDuration", 1),
            "adaptiveEq" to budsSetting(model, "adaptiveEq", false),
            "soundBalance" to budsSetting(model, "soundBalance", 16),
            "oneEarNoise" to budsSetting(model, "oneEarNoise", false),
            "voiceBoost" to budsSetting(model, "voiceBoost", false),
            "loudnessNormalization" to
                budsSetting(model, "loudnessNormalization", false),
            // REA: msg 106 pair only proven on Buds3 at ext
            // revision >= 3 (catalog + revision gate).
            "voiceBoostAvailable" to (model?.hasFeature(
                GalaxyBudsFeature.VOICE_BOOST,
                GalaxyBudsSppClient.extRevision(device?.address, model)
            ) ?: false),
            "seamlessConnection" to
                budsSetting(model, "seamless", false),
            // Round 296 REA fit/find contract for Dart. Fit
            // values are raw msg-158 bytes (1 = good, 2 = too
            // noisy, other = poor; -1 = none) with the epoch-ms
            // time the result landed; find state is the Kotlin
            // state machine (180s auto-stop, inbound mute /
            // auto-stop frames included).
            "fitResultLeft" to (device?.budsFitResultLeft ?: -1),
            "fitResultRight" to (device?.budsFitResultRight ?: -1),
            "fitResultAtMs" to (device?.budsFitResultAtMs ?: 0L),
            "findRinging" to (device?.budsFindRinging ?: false),
            "findMuteLeft" to (device?.budsFindMuteLeft ?: false),
            "findMuteRight" to (device?.budsFindMuteRight ?: false),
            "bladeLightStyle" to
                budsSetting(model, "bladeLightStyle", 1),
            "bladeLightsOn" to device?.budsBladeLightsOn,
            "hearingAmbient" to
                budsSetting(model, "hearingAmbient", false),
            "hearingLeft" to budsSetting(model, "hearingLeft", 2),
            "hearingRight" to
                budsSetting(model, "hearingRight", 2),
            "hearingBoost" to
                budsSetting(model, "hearingBoost", false),
            "hearingNoiseReduction" to budsSetting(
                model, "hearingNoiseReduction", 7
            ),
            "spatialAudio" to
                budsSetting(model, "spatialAudio", false),
            "headTracking" to
                budsSetting(model, "headTracking", false),
            // Round 583: catalog + ext-revision gate from
            // native policy (Buds2 Pro head tracking needs
            // ext revision >= 8); Dart must not guess by name.
            "headTrackingAvailable" to (model != null &&
                GalaxyBudsCommandPolicy.allows(
                    model, "headTracking", 1, 0, 0,
                    GalaxyBudsSppClient.extRevision(
                        device?.address, model
                    )
                )),
            "spatialSupported" to
                GalaxyBudsAdvanced.spatialSupported(this),
            "gyroBiasPresent" to device?.budsGyroBiasPresent,
            "neckStretch" to
                budsSetting(model, "neckStretch", false),
            "neckInterval" to
                budsSetting(model, "neckInterval", 20),
            "neckCalibrated" to
                budsSetting(model, "neckCalibrated", false),
            "bixbyWakeUp" to
                budsSetting(model, "bixbyWakeUp", false),
            "bixbySupported" to
                GalaxyBudsAdvanced.bixbySupported(this),
            "bixbyLanguage" to budsSetting(
                model, "bixbyLanguage",
                GalaxyBudsAdvanced.bixbyLocaleIndex(this)
            ),
            "bixbyKeyword" to
                budsSetting(model, "bixbyKeyword", 0),
            "hotCommand" to
                budsSetting(model, "hotCommand", false),
            "hotCommandLanguage" to
                budsSetting(model, "hotCommandLanguage", 0),
            "voiceNotifications" to budsSetting(
                model, "voiceNotifications", false
            ),
            "voiceNotiIgnoreScreen" to budsSetting(
                model, "voiceNotiIgnoreScreen", false
            ),
            // Round 330 REA FitTestActivity.e0: Samsung blocks
            // the fit test during a call/SCO session.
            "callActive" to run {
                val audio = getSystemService(Context.AUDIO_SERVICE)
                    as? AudioManager
                audio?.mode == AudioManager.MODE_IN_CALL ||
                    audio?.mode == AudioManager.MODE_IN_COMMUNICATION
            }
        )
    }

    private fun packageInstalled(pkg: String): Boolean =
        runCatching { packageManager.getPackageInfo(pkg, 0) }.isSuccess

    private fun budsSettings() =
        getSharedPreferences("buds_feature_settings", MODE_PRIVATE)

    private fun budsSettingPrefix(
        model: com.kakao.taxi.liveupdate.GalaxyBudsModel?
    ): String =
        if (GalaxyBudsSimulator.enabled) {
            "SIM_${model?.name ?: "UNKNOWN"}_"
        } else {
            "${model?.name ?: "UNKNOWN"}_"
        }

    private fun budsSetting(
        model: com.kakao.taxi.liveupdate.GalaxyBudsModel?,
        key: String, fallback: Boolean
    ): Boolean = budsSettings().getBoolean(
        budsSettingPrefix(model) + key, fallback
    )

    private fun budsSetting(
        model: com.kakao.taxi.liveupdate.GalaxyBudsModel?,
        key: String, fallback: Int
    ): Int = budsSettings().getInt(
        budsSettingPrefix(model) + key, fallback
    )

    private fun budsSimulatorEqMap(): Map<String, Any?> {
        val model = GalaxyBudsSimulator.model
        return mapOf<String, Any?>(
            "supported" to
                model.hasFeature(GalaxyBudsFeature.EQUALIZER),
            "connected" to true,
            "bands" to GalaxyBudsSimulator.eqBands(applicationContext),
            "presetBands" to emptyList<List<Int>>(),
            "savedBands" to
                GalaxyBudsSimulator.eqBands(applicationContext),
            "preset" to GalaxyBudsSimulator.eqPreset(applicationContext),
            "enabled" to GalaxyBudsSimulator.eqEnabled(applicationContext),
            "ownership" to true,
            "confirmed" to true,
            "error" to null,
            "deviceName" to "${model.displayName} (Giả lập)"
        )
    }

    private fun budsEqNoDevice(res: MethodChannel.Result) {
        res.success(
            mapOf<String, Any?>(
                "supported" to false,
                "connected" to false,
                "bands" to null,
                "savedBands" to null,
                "preset" to null,
                "enabled" to true,
                "ownership" to false,
                "confirmed" to false,
                "error" to "no_buds",
                "deviceName" to null
            )
        )
    }

    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == SamsungBatteryWidgetHost.REQUEST_BIND) {
            SamsungBatteryWidgetHost.onBindResult(this, resultCode)
            LiveUpdateNotificationListenerService.requestSnapshotSync()
        }
    }

    // F94: cold/killed external destination becomes
    // the Flutter initial route synchronously, so
    // the first frame is the destination on top of
    // home, never home-then-push.
    override fun getInitialRoute(): String {
        return when (destinationOf(intent)) {
            DESTINATION_NOW_BRIEF,
            DESTINATION_NOW_BRIEF_WIDGET -> "/now-brief"
            DESTINATION_GALAXY_BUDS -> "/galaxy-buds"
            // FlutterActivity.getInitialRoute() is
            // nullable; Dart treats "/" as home.
            else -> super.getInitialRoute() ?: "/"
        }
    }

    private fun destinationOf(intent: Intent?): String? =
        intent?.getStringExtra(EXTRA_DESTINATION)
            ?: if (intent?.action == ACTION_OPEN_GALAXY_BUDS) {
                DESTINATION_GALAXY_BUDS
            } else {
                null
            }

    private fun showDestinationCover() {
        if (destinationCover != null) return
        val dark = (resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val cover = View(this).apply {
            setBackgroundColor(
                if (dark) 0xFF0C1514.toInt()
                else 0xFFF5F7F6.toInt()
            )
            isClickable = true
            isFocusable = true
        }
        val decor = window.decorView as? ViewGroup
            ?: return
        decor.addView(
            cover,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        destinationCover = cover
        destinationCoverHandler.removeCallbacks(
            destinationCoverTimeout
        )
        destinationCoverHandler.postDelayed(
            destinationCoverTimeout, 1500L
        )
    }

    private fun removeDestinationCover() {
        destinationCoverHandler.removeCallbacks(
            destinationCoverTimeout
        )
        val cover = destinationCover ?: return
        destinationCover = null
        (cover.parent as? ViewGroup)?.removeView(cover)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        captureDestination(intent)
        syncRecentsVisibility()
    }

    override fun onNewIntent(intent: Intent) {
        // F94: cover the previous frame (often home)
        // before the task comes forward; Dart removes
        // it after the destination route's frame.
        if (destinationOf(intent) != null) {
            showDestinationCover()
        }
        super.onNewIntent(intent)
        setIntent(intent)
        captureDestination(intent)
        // Warm start: Dart is already running, route immediately.
        // F83: keep the destination pending until Dart
        // confirms receipt; if the engine/handler is not
        // ready during bring-forward, the resume-time
        // consumeInitialDestination still delivers this
        // entry instead of dropping its animation token.
        val channel = platformChannel
        if (channel != null) {
            pendingDestination?.let { destination ->
                channel.invokeMethod(
                    "openDestination",
                    destination,
                    object : MethodChannel.Result {
                        override fun success(result: Any?) {
                            if (pendingDestination == destination) {
                                pendingDestination = null
                            }
                        }

                        override fun error(
                            errorCode: String,
                            errorMessage: String?,
                            errorDetails: Any?
                        ) = Unit

                        override fun notImplemented() = Unit
                    }
                )
            }
        }
    }

    private fun captureDestination(intent: Intent?) {
        val destination = destinationOf(intent)
        if (destination != null) pendingDestination = destination
    }

    override fun onResume() {
        super.onResume()
        syncRecentsVisibility()
        NowBriefCapsule.sync(applicationContext)
        val prefs = ConverterPrefs(applicationContext)
        if (prefs.getConverterEnabled() && !LiveUpdateNotificationListenerService.isConnected()) {
            LiveUpdateNotificationListenerService.requestRebindIfEnabled(applicationContext, "app_resumed")
        }
        LiveUpdateNotificationListenerService.invalidateSnapshotCache()
        // Round 547: app restart / overlay install with
        // Thiết bị ngoài already on must rescan Watch/Buds
        // by itself; recovery reads saved toggles only.
        LiveUpdateNotificationListenerService
            .requestExternalDevicesRecovery(
                applicationContext, "app-resumed"
            )
    }

    private fun syncRecentsVisibility() {
        val hidden = ConverterPrefs(applicationContext).getHideFromRecentsEnabled()
        val manager = getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        manager.appTasks.firstOrNull { it.taskInfo.taskId == taskId }?.setExcludeFromRecents(hidden)
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        flutterEngine.platformViewsController.registry.registerViewFactory(
            "livebridge/energy_video",
            EnergyVideoViewFactory(
                applicationContext,
                // F62: native -> Dart "first frame ready"
                // so the mascot poster fades only then.
                MethodChannel(
                    flutterEngine.dartExecutor.binaryMessenger,
                    "livebridge/energy_video_events"
                )
            )
        )

        platformChannel = MethodChannel(
            flutterEngine.dartExecutor.binaryMessenger,
            METHOD_CHANNEL
        ).also { channel ->
            channel.setMethodCallHandler { call, result ->
                handleMethodCall(call, result)
            }
        }

        EventChannel(flutterEngine.dartExecutor.binaryMessenger, "livebridge/buds_events")
            .setStreamHandler(object : EventChannel.StreamHandler {
                private var listener: ((com.kakao.taxi.liveupdate.GalaxyBudsSnapshot?) -> Unit)? = null
                // Round 409: first-connect snapshot bursts used
                // to run a Bluetooth scan + merge on the UI
                // thread for every event, starving both the
                // Flutter slider and the native Choreographer.
                // Coalesce to one background scan + one dirty
                // rerun; the rerun reads the latest state.
                private val eventExecutor = Executors.newSingleThreadExecutor { r ->
                    Thread(r, "buds-home-events").apply { isDaemon = true }
                }
                private val eventRunning = AtomicBoolean(false)
                private val eventDirty = AtomicBoolean(false)
                @Volatile private var activeSink: EventChannel.EventSink? = null
                private fun publishLatest() {
                    eventDirty.set(true)
                    if (!eventRunning.compareAndSet(false, true)) return
                    eventExecutor.execute {
                        try {
                            while (eventDirty.getAndSet(false)) {
                                // Round 583: deliver only to the
                                // sink this publish started for;
                                // a cancel/re-listen in between
                                // must not get a stale map (Dart
                                // multiplexes home+feature onto
                                // this one platform listen).
                                val sink = activeSink
                                val map = budsHomeMap(budsHomeDevice())
                                runOnUiThread {
                                    if (activeSink === sink) {
                                        sink?.success(map)
                                    }
                                }
                            }
                        } finally {
                            eventRunning.set(false)
                            if (eventDirty.get()) publishLatest()
                        }
                    }
                }
                override fun onListen(arguments: Any?, events: EventChannel.EventSink?) {
                    activeSink = events
                    val cb: (com.kakao.taxi.liveupdate.GalaxyBudsSnapshot?) -> Unit = {
                        publishLatest()
                    }
                    listener = cb
                    GalaxyBudsSppClient.addHomeEventListener(cb)
                    publishLatest()
                }
                override fun onCancel(arguments: Any?) {
                    listener?.let {
                        GalaxyBudsSppClient.removeHomeEventListener(it)
                    }
                    listener = null
                    activeSink = null
                }
            })

        // Feature F19: live Brief page updates while (and
        // only while) Dart listens. Phone battery rides the
        // system battery/power broadcasts — plug/unplug and
        // every percent step land at once, no polling.
        // Devices refresh on real events (Buds SPP home
        // events, Bluetooth ACL/adapter changes) plus one
        // light connected-list rescan every 15s, which is
        // the only route that sees Samsung Battery widget
        // Watch/Fit values and stack battery for other
        // headphones (neither pushes an event to us).
        // Scan+merge runs on a background thread, coalesced
        // like buds_events; unchanged device lists are not
        // re-emitted. onCancel unregisters everything.
        EventChannel(
            flutterEngine.dartExecutor.binaryMessenger,
            "livebridge/now_brief_live"
        ).setStreamHandler(object : EventChannel.StreamHandler {
            private val mainHandler = Handler(Looper.getMainLooper())
            private val deviceExecutor =
                Executors.newSingleThreadExecutor { r ->
                    Thread(r, "now-brief-live").apply {
                        isDaemon = true
                    }
                }
            private val deviceRunning = AtomicBoolean(false)
            private val deviceDirty = AtomicBoolean(false)
            @Volatile private var activeSink:
                EventChannel.EventSink? = null
            @Volatile private var lastPhoneSignature: String? = null
            @Volatile private var lastDevicesSignature: String? = null
            @Volatile private var lastWellbeingSignature: String? = null
            @Volatile private var lastMusicSignature: String? = null
            private var budsListener:
                ((com.kakao.taxi.liveupdate.GalaxyBudsSnapshot?) -> Unit)? =
                null
            private var receiver: BroadcastReceiver? = null
            private var periodic: Runnable? = null

            private fun emit(map: Map<String, Any?>) {
                val sink = activeSink ?: return
                mainHandler.post {
                    if (activeSink === sink) sink.success(map)
                }
            }

            private fun emitPhone(
                intent: Intent? = null,
                chargingOverride: Boolean? = null
            ) {
                val map = NowBriefCapsule.phoneBatteryMap(
                    applicationContext, intent, chargingOverride
                ) ?: return
                val signature = map.toString()
                if (signature == lastPhoneSignature) return
                lastPhoneSignature = signature
                emit(map)
            }

            private fun refreshDevices() {
                deviceDirty.set(true)
                if (!deviceRunning.compareAndSet(false, true)) {
                    return
                }
                deviceExecutor.execute {
                    try {
                        while (deviceDirty.getAndSet(false)) {
                            if (activeSink == null) break
                            val devices =
                                NowBriefCapsule.devicesMap(
                                    applicationContext
                                )
                            val signature = devices.toString()
                            if (signature !=
                                lastDevicesSignature
                            ) {
                                lastDevicesSignature = signature
                                emit(
                                    mapOf(
                                        "devices" to devices
                                    )
                                )
                            }
                        }
                    } finally {
                        deviceRunning.set(false)
                        if (deviceDirty.get() &&
                            activeSink != null
                        ) {
                            refreshDevices()
                        }
                    }
                }
            }

            private fun refreshWellbeing() {
                deviceExecutor.execute {
                    if (activeSink == null) return@execute
                    val wellbeing =
                        NowBriefCapsule.wellbeingMap(
                            applicationContext
                        )
                    val signature = wellbeing.toString()
                    if (signature == lastWellbeingSignature) {
                        return@execute
                    }
                    lastWellbeingSignature = signature
                    emit(mapOf("wellbeing" to wellbeing))
                }
            }

            // F24: now-playing music rides the same
            // stream. MediaSession has no push to us
            // without registering a callback per session,
            // so the existing 15s tick re-reads it; the
            // signature excludes the cover bytes, so an
            // unchanged track is never re-emitted. F47:
            // nothing playing is still a real state map
            // (hasSession=false plus the installed music
            // app to open), so a selected music card
            // stays visible with an honest empty state
            // instead of disappearing.
            private fun refreshMusic() {
                deviceExecutor.execute {
                    if (activeSink == null) return@execute
                    val music = NowBriefMusic.statusMap(
                        applicationContext
                    )
                    val signature = listOf(
                        music["hasSession"],
                        music["packageName"],
                        music["title"],
                        music["artist"],
                        music["isPlaying"],
                        music["preferredPackageName"],
                        music["selectedPackageName"],
                        music["platforms"].toString()
                    ).joinToString("|")
                    if (signature == lastMusicSignature) {
                        return@execute
                    }
                    lastMusicSignature = signature
                    emit(mapOf("music" to music))
                }
            }

            override fun onListen(
                arguments: Any?,
                events: EventChannel.EventSink?
            ) {
                activeSink = events
                lastPhoneSignature = null
                lastDevicesSignature = null
                lastWellbeingSignature = null
                lastMusicSignature = null
                val rx = object : BroadcastReceiver() {
                    override fun onReceive(
                        receiverContext: Context,
                        intent: Intent
                    ) {
                        when (intent.action) {
                            Intent.ACTION_BATTERY_CHANGED ->
                                emitPhone(intent)
                            Intent.ACTION_POWER_CONNECTED ->
                                emitPhone(
                                    chargingOverride = true
                                )
                            Intent.ACTION_POWER_DISCONNECTED ->
                                emitPhone(
                                    chargingOverride = false
                                )
                            BluetoothDevice.ACTION_ACL_CONNECTED,
                            BluetoothDevice.ACTION_ACL_DISCONNECTED,
                            BluetoothAdapter.ACTION_STATE_CHANGED -> {
                                refreshDevices()
                                // Profile proxies lag the ACL
                                // broadcast; one follow-up
                                // catches the settled state.
                                mainHandler.postDelayed(
                                    { refreshDevices() }, 2_000L
                                )
                            }
                        }
                    }
                }
                receiver = rx
                runCatching {
                    registerReceiver(
                        rx,
                        IntentFilter().apply {
                            addAction(
                                Intent.ACTION_BATTERY_CHANGED
                            )
                            addAction(
                                Intent.ACTION_POWER_CONNECTED
                            )
                            addAction(
                                Intent.ACTION_POWER_DISCONNECTED
                            )
                            addAction(
                                BluetoothDevice
                                    .ACTION_ACL_CONNECTED
                            )
                            addAction(
                                BluetoothDevice
                                    .ACTION_ACL_DISCONNECTED
                            )
                            addAction(
                                BluetoothAdapter
                                    .ACTION_STATE_CHANGED
                            )
                        }
                    )
                }
                val cb: (com.kakao.taxi.liveupdate.GalaxyBudsSnapshot?) -> Unit =
                    { refreshDevices() }
                budsListener = cb
                GalaxyBudsSppClient.addHomeEventListener(cb)
                val tick = object : Runnable {
                    override fun run() {
                        if (activeSink == null) return
                        refreshDevices()
                        refreshWellbeing()
                        refreshMusic()
                        mainHandler.postDelayed(this, 15_000L)
                    }
                }
                periodic = tick
                mainHandler.postDelayed(tick, 15_000L)
                emitPhone()
                // F54: music read deferred until the
                // Music card reaches the viewport (Dart
                // one-shot getNowBriefMusic); the 15s
                // tick below keeps it current after.
                val musicArgs = arguments as? Map<*, *>
                if (musicArgs?.get("initialMusic") != false) {
                    refreshMusic()
                }
                // F21: a reopen seconds later keeps the
                // listeners but skips the initial scan /
                // wellbeing query; events and the 15s
                // tick still refresh while viewing.
                val args = arguments as? Map<*, *>
                if (args?.get("initialDevices") != false) {
                    refreshDevices()
                }
                if (args?.get("initialWellbeing") != false) {
                    refreshWellbeing()
                }
            }

            override fun onCancel(arguments: Any?) {
                activeSink = null
                periodic?.let {
                    mainHandler.removeCallbacks(it)
                }
                periodic = null
                receiver?.let {
                    runCatching { unregisterReceiver(it) }
                }
                receiver = null
                budsListener?.let {
                    GalaxyBudsSppClient
                        .removeHomeEventListener(it)
                }
                budsListener = null
                deviceDirty.set(false)
            }
        })

        val prefs = ConverterPrefs(applicationContext)
        initializeKeepAliveDefaultIfNeeded(prefs)
        syncKeepAliveForegroundService(prefs)
        syncNetworkSpeedService(prefs)
        syncFlashlightService(prefs)
        NowBriefCapsule.sync(applicationContext)
        syncNotificationCapsule(prefs)
        syncChargingInfo(prefs)
        clearDynamicLauncherShortcuts()
        LiveBridgeTileService.requestStateSync(applicationContext)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_POST_NOTIFICATIONS) {
            val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            notificationPermissionResult?.success(granted)
            notificationPermissionResult = null
        }
        if (requestCode == REQUEST_WEATHER_LOCATION) {
            // F26: fine + coarse are requested together;
            // Android may grant approximate only.
            val byPermission = permissions.zip(
                grantResults.toTypedArray()
            ).toMap()
            val fineGranted = byPermission[
                Manifest.permission.ACCESS_FINE_LOCATION
            ] == PackageManager.PERMISSION_GRANTED
            val granted = fineGranted || byPermission[
                Manifest.permission.ACCESS_COARSE_LOCATION
            ] == PackageManager.PERMISSION_GRANTED
            if (!fineGranted) {
                // Approximate kept (or denied): do not nag
                // for the fine upgrade on every Brief open.
                NowBriefWeather.markFineUpgradeAsked(
                    applicationContext
                )
            }
            val result = weatherLocationResult
            weatherLocationResult = null
            if (granted) {
                // F16: return cache at once; Dart refreshes
                // weather independently after this.
                Thread {
                    val status = NowBriefWeather.statusMap(
                        applicationContext
                    )
                    runOnUiThread { result?.success(status) }
                }.start()
            } else {
                // No rationale left after a denial means the
                // user chose 'don't ask again' (or policy
                // blocks it): mark permanent so opening Brief
                // never nags (Feature F5).
                val permanent = !ActivityCompat
                    .shouldShowRequestPermissionRationale(
                        this,
                        Manifest.permission.ACCESS_FINE_LOCATION
                    ) && !ActivityCompat
                    .shouldShowRequestPermissionRationale(
                        this,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    )
                NowBriefWeather.markDenied(
                    applicationContext, permanent
                )
                Thread {
                    val status = NowBriefWeather.statusMap(
                        applicationContext
                    )
                    runOnUiThread { result?.success(status) }
                }.start()
            }
        }
        if (requestCode == REQUEST_BLUETOOTH_CONNECT) {
            // Both CONNECT and SCAN are requested together;
            // granting only the first still leaves BLE scan
            // (and the Buds advertisement trigger) dead.
            val granted = grantResults.isNotEmpty() &&
                grantResults.all { it == PackageManager.PERMISSION_GRANTED }
            bluetoothConnectPermissionResult?.success(granted)
            bluetoothConnectPermissionResult = null
        }
    }

    private fun handleMethodCall(call: MethodCall, res: MethodChannel.Result) {
        val prefs = ConverterPrefs(applicationContext)

        when (call.method) {
            // Cold start from the Buds Now Bar card: Dart asks
            // once after its navigator is ready.
            "destinationFrameReady" -> {
                removeDestinationCover()
                res.success(null)
            }
            "consumeInitialDestination" -> {
                val destination = pendingDestination
                pendingDestination = null
                res.success(destination)
            }
            "isDeviceBlocked" -> res.success(
                DeviceBlocker.isBlockedDevice()
            )

            "isNotificationListenerEnabled" -> res.success(isNotificationListenerEnabled())
            "requestNotificationListenerRebind" -> res.success(requestNotificationListenerRebind())
            "openNotificationListenerSettings" -> res.success(openNotificationListenerSettings())
            "isNotificationPermissionGranted" -> res.success(isNotificationPermissionGranted())
            "requestNotificationPermission" -> requestNotificationPermission(res)
            "requestBluetoothConnectPermission" -> requestBluetoothConnectPermission(res)
            "canPostPromotedNotifications" -> res.success(canPostPromotedNotifications())
            "getPromotedNotificationAccess" -> res.success(getPromotedNotificationAccess())
            "openPromotedNotificationSettings" -> res.success(openPromotedNotificationSettings())
            "openAppNotificationSettings" -> res.success(openAppNotificationSettings())
            "openBatterySettings" -> res.success(openBatterySettings())
            "requestDozeExemption" -> res.success(requestDozeExemption())
            "isDozeExempt" -> res.success(isDozeExempt())
            "getInstalledApps" -> loadInstalledAppsAsync(
                forceRefresh = call.argument<Boolean>("forceRefresh") ?: false,
                res = res
            )
            "getDeviceInfo" -> res.success(getDeviceInfo())
            "exportLiveBridgeSettingsBackup" -> res.success(
                SetupBackup.export(
                    applicationContext,
                    JSONObject(prefs.exportSettingsBackupJson())
                )
            )
            "previewLiveBridgeSettingsBackup" -> {
                val raw = call.argument<String>("value")?.trim().orEmpty()
                runCatching { SetupBackup.preview(raw).toString() }
                    .onSuccess(res::success)
                    .onFailure { res.success("") }
            }
            "saveLiveBridgeSettingsBackupToDownloads" -> {
                val savedUri = saveJsonToDownloads(
                    raw = SetupBackup.export(
                        applicationContext,
                        JSONObject(prefs.exportSettingsBackupJson())
                    ),
                    filePrefix = "livebridge_setup",
                    extension = "json"
                )
                if (savedUri == null) {
                    res.error("save_failed", "Unable to save LiveBridge settings backup", null)
                } else {
                    res.success(savedUri)
                }
            }
            "importLiveBridgeSettingsBackup" -> {
                val raw = call.argument<String>("value")?.trim().orEmpty()
                if (raw.isBlank()) {
                    res.success(false)
                    return
                }
                val valid = runCatching {
                    SetupBackup.preview(raw)
                }.isSuccess
                val imported = valid &&
                    SetupBackup.importSetup(applicationContext, raw) &&
                    prefs.importSettingsBackupJson(raw)
                if (imported) {
                    afterSettingsBackupImported(prefs)
                    syncRecentsVisibility()
                }
                res.success(imported)
            }
            "getAppListAccessGranted" -> res.success(prefs.getAppListAccessGranted())
            "setAppListAccessGranted" -> {
                prefs.setAppListAccessGranted(call.argument<Boolean>("value") ?: false)
                res.success(true)
            }

            "getBackgroundWarningDismissed" -> res.success(prefs.getBackgroundWarningDismissed())
            "setBackgroundWarningDismissed" -> {
                prefs.setBackgroundWarningDismissed(call.argument<Boolean>("value") ?: false)
                res.success(true)
            }

            "getSamsungWarningDismissed" -> res.success(prefs.getSamsungWarningDismissed())
            "setSamsungWarningDismissed" -> {
                prefs.setSamsungWarningDismissed(call.argument<Boolean>("value") ?: false)
                res.success(true)
            }

            "getSamsungRemoteReparserEnabled" -> res.success(prefs.getSamsungRemoteReparserEnabled())
            "setSamsungRemoteReparserEnabled" -> {
                prefs.setSamsungRemoteReparserEnabled(call.argument<Boolean>("value") ?: true)
                res.success(true)
            }

            "hasExpandedSectionsState" -> res.success(prefs.hasExpandedSectionsState())
            "getExpandedSections" -> res.success(prefs.getExpandedSectionsRaw())
            "setExpandedSections" -> {
                prefs.setExpandedSectionsRaw(call.argument<String>("value"))
                res.success(true)
            }

            "getAppPresentationOverrides" -> res.success(prefs.getAppPresentationOverridesRaw())
            "setAppPresentationOverrides" -> {
                val raw = call.argument<String>("value")
                val normalized = AppPresentationOverridesCodec.normalizeForStorage(raw)
                if (normalized == null) {
                    res.error("invalid_app_overrides", "App overrides JSON is invalid", null)
                    return
                }
                prefs.setAppPresentationOverridesRaw(normalized)
                AppPresentationOverridesLoader.invalidate()
                res.success(true)
            }

            "saveAppPresentationOverridesToDownloads" -> {
                val raw = AppPresentationOverridesCodec.normalizeForDownload(
                    prefs.getAppPresentationOverridesRaw()
                ) ?: run {
                    res.error("invalid_app_overrides", "App overrides JSON is invalid", null)
                    return
                }
                val savedUri = saveJsonToDownloads(
                    raw = raw,
                    filePrefix = "livebridge_app_overrides"
                )
                if (savedUri == null) {
                    res.error("save_failed", "Unable to save app overrides to Downloads", null)
                } else {
                    res.success(savedUri)
                }
            }

            "hasCustomParserDictionary" -> res.success(prefs.hasCustomParserDictionary())
            "getParserDictionaryJson" -> res.success(
                prefs.getCustomParserDictionaryRaw() ?: loadBundledParserDictionaryJson().orEmpty()
            )

            "saveParserDictionaryToDownloads" -> {
                val userRaw = prefs.getCustomParserDictionaryRaw()
                val raw = userRaw ?: loadBundledParserDictionaryJson().orEmpty()
                if (raw.isBlank()) {
                    res.error("dictionary_empty", "Dictionary payload is empty", null)
                    return
                }
                val filePrefix = if (userRaw.isNullOrBlank()) {
                    "livebridge_dictionary"
                } else {
                    "livebridge_user_dictionary"
                }
                val savedUri = saveJsonToDownloads(raw = raw, filePrefix = filePrefix)
                if (savedUri == null) {
                    res.error("save_failed", "Unable to save dictionary to Downloads", null)
                } else {
                    res.success(savedUri)
                }
            }

            "setCustomParserDictionary" -> {
                val raw = call.argument<String>("value")?.trim().orEmpty()
                if (raw.isBlank()) {
                    res.error("invalid_dictionary", "Dictionary payload is empty", null)
                    return
                }
                if (!isValidJsonObject(raw)) {
                    res.error("invalid_dictionary", "Dictionary JSON is invalid", null)
                    return
                }
                prefs.setCustomParserDictionaryRaw(raw)
                LiveParserDictionaryLoader.invalidate()
                LiveUpdateNotificationListenerService.invalidateSnapshotCache()
                res.success(true)
            }

            "clearCustomParserDictionary" -> {
                prefs.clearCustomParserDictionary()
                LiveParserDictionaryLoader.invalidate()
                LiveUpdateNotificationListenerService.invalidateSnapshotCache()
                res.success(true)
            }

            "getParserDictionaryEnabledLanguages" -> {
                res.success(prefs.getParserDictionaryEnabledLanguageIds().toList())
            }

            "setParserDictionaryEnabledLanguages" -> {
                val values = call.argument<List<String>>("value").orEmpty().toSet()
                prefs.setParserDictionaryEnabledLanguageIds(values)
                LiveParserDictionaryLoader.invalidate()
                res.success(true)
            }

            "setParserDictionaryLanguageOverride" -> {
                val languageId = call.argument<String>("languageId")?.trim().orEmpty()
                if (languageId.isBlank()) {
                    res.error("invalid_language", "Language id is required", null)
                    return
                }
                val raw = call.argument<String>("value")?.trim().orEmpty()
                if (raw.isNotBlank() && !isValidJsonObject(raw)) {
                    res.error("invalid_dictionary", "Dictionary JSON is invalid", null)
                    return
                }
                val saved = prefs.setParserDictionaryLanguageOverrideRaw(languageId, raw)
                if (saved) {
                    LiveParserDictionaryLoader.invalidate()
                }
                res.success(saved)
            }

            "getHideFromRecentsEnabled" -> res.success(prefs.getHideFromRecentsEnabled())
            "setHideFromRecentsEnabled" -> {
                prefs.setHideFromRecentsEnabled(call.argument<Boolean>("value") ?: false)
                syncRecentsVisibility()
                res.success(true)
            }
            "getNotificationTextFilters" -> res.success(prefs.getNotificationTextFiltersRaw())
            "setNotificationTextFilters" -> {
                try {
                    prefs.setNotificationTextFiltersRaw(call.argument<String>("value") ?: "{}")
                    LiveUpdateNotificationListenerService.invalidateSnapshotCache()
                    res.success(true)
                } catch (error: Exception) {
                    res.error("invalid_filters", "Invalid notification text filters", null)
                }
            }
            "getDictionaryWordAdditions" -> res.success(prefs.getDictionaryWordAdditionsRaw())
            "setDictionaryWordAdditions" -> {
                try {
                    prefs.setDictionaryWordAdditionsRaw(call.argument<String>("value") ?: "{}")
                    LiveParserDictionaryLoader.invalidate()
                    LiveUpdateNotificationListenerService.invalidateSnapshotCache()
                    res.success(true)
                } catch (error: Exception) {
                    res.error("invalid_words", "Invalid dictionary words", null)
                }
            }
            "getSourceChannels" -> appsLoaderExecutor.execute {
                try {
                    val json = com.kakao.taxi.liveupdate.SourceChannelStore.listJson(applicationContext, prefs)
                    runOnUiThread { res.success(json) }
                } catch (error: Exception) {
                    runOnUiThread { res.error("channels_failed", "Unable to load channels", null) }
                }
            }
            "setSourceChannelEnabled" -> {
                val pkg = call.argument<String>("packageName").orEmpty()
                val id = call.argument<String>("channelId").orEmpty()
                if (pkg.isBlank() || id.isEmpty()) {
                    res.error("invalid_channel", "Package and channel are required", null)
                    return
                }
                val blocked = JSONObject(prefs.getBlockedSourceChannelsRaw())
                val ids = blocked.optJSONArray(pkg) ?: org.json.JSONArray()
                val values = (0 until ids.length()).map { ids.getString(it) }.toMutableSet()
                if (call.argument<Boolean>("enabled") == true) values.remove(id) else values.add(id)
                blocked.put(pkg, org.json.JSONArray(values.toList()))
                prefs.setBlockedSourceChannelsRaw(blocked.toString())
                LiveUpdateNotificationListenerService.invalidateSnapshotCache()
                res.success(true)
            }

            "getPackageRules" -> res.success(prefs.getPackageRulesRaw())
            "setPackageRules" -> {
                prefs.setPackageRulesRaw(call.argument<String>("value"))
                res.success(true)
            }

            "getPackageMode" -> res.success(prefs.getPackageMode())
            "setPackageMode" -> {
                prefs.setPackageMode(call.argument<String>("value"))
                res.success(true)
            }

            "getBypassPackageRules" -> res.success(prefs.getBypassPackageRulesRaw())
            "setBypassPackageRules" -> {
                prefs.setBypassPackageRulesRaw(call.argument<String>("value"))
                res.success(true)
            }

            "getOnlyWithProgress" -> res.success(prefs.getOnlyWithProgress())
            "setOnlyWithProgress" -> {
                prefs.setOnlyWithProgress(call.argument<Boolean>("value") ?: true)
                res.success(true)
            }

            "getTextProgressEnabled" -> res.success(prefs.getTextProgressEnabled())
            "setTextProgressEnabled" -> {
                prefs.setTextProgressEnabled(call.argument<Boolean>("value") ?: true)
                res.success(true)
            }

            "getNetworkSpeedEnabled" -> {
                syncNetworkSpeedService(prefs)
                res.success(prefs.getNetworkSpeedEnabled())
            }
            "setNetworkSpeedEnabled" -> {
                prefs.setNetworkSpeedEnabled(call.argument<Boolean>("value") ?: false)
                syncNetworkSpeedService(prefs)
                res.success(true)
            }

            "getNetworkSpeedMinThresholdBytesPerSecond" -> {
                syncNetworkSpeedService(prefs)
                res.success(prefs.getNetworkSpeedMinThresholdBytesPerSecond())
            }
            "setNetworkSpeedMinThresholdBytesPerSecond" -> {
                prefs.setNetworkSpeedMinThresholdBytesPerSecond(
                    call.argument<Number>("value")?.toLong() ?: 0L
                )
                syncNetworkSpeedService(prefs)
                res.success(true)
            }

            "getNetworkSpeedDisplayMode" -> res.success(prefs.getNetworkSpeedDisplayMode())
            "setNetworkSpeedDisplayMode" -> {
                prefs.setNetworkSpeedDisplayMode(call.argument<String>("value"))
                syncNetworkSpeedService(prefs)
                res.success(true)
            }

            "getNetworkSpeedPrioritizeUpload" -> res.success(prefs.getNetworkSpeedPrioritizeUpload())
            "setNetworkSpeedPrioritizeUpload" -> {
                prefs.setNetworkSpeedPrioritizeUpload(call.argument<Boolean>("value") ?: false)
                syncNetworkSpeedService(prefs)
                res.success(true)
            }

            "getNetworkSpeedChipBackgroundDisabled" ->
                res.success(prefs.getNetworkSpeedChipBackgroundDisabled())
            "setNetworkSpeedChipBackgroundDisabled" -> {
                prefs.setNetworkSpeedChipBackgroundDisabled(call.argument<Boolean>("value") ?: false)
                syncNetworkSpeedService(prefs)
                res.success(true)
            }
            "getNetworkSpeedRegularNotificationEnabled" ->
                res.success(prefs.getNetworkSpeedRegularNotificationEnabled())
            "setNetworkSpeedRegularNotificationEnabled" -> {
                prefs.setNetworkSpeedRegularNotificationEnabled(
                    call.argument<Boolean>("value") ?: false
                )
                syncNetworkSpeedService(prefs)
                res.success(true)
            }
            "getNetworkSpeedDailyUsageEnabled" ->
                res.success(prefs.getNetworkSpeedDailyUsageEnabled())
            "setNetworkSpeedDailyUsageEnabled" -> {
                prefs.setNetworkSpeedDailyUsageEnabled(call.argument<Boolean>("value") ?: false)
                syncNetworkSpeedService(prefs)
                res.success(true)
            }
            "getNetworkSpeedNotificationColorArgb" ->
                res.success(prefs.getNetworkSpeedNotificationColorArgb().toLong() and 0xFFFFFFFFL)
            "setNetworkSpeedNotificationColorArgb" -> {
                val value = call.argument<Number>("value")?.toLong()?.toInt()
                    ?: prefs.getNetworkSpeedNotificationColorArgb()
                prefs.setNetworkSpeedNotificationColorArgb(value)
                syncNetworkSpeedService(prefs)
                res.success(true)
            }

            "getConverterEnabled" -> res.success(
                !DeviceBlocker.isBlockedDevice() && prefs.getConverterEnabled()
            )
            "setConverterEnabled" -> {
                val value = call.argument<Boolean>("value") ?: true
                applyConverterEnabled(prefs, value)
                res.success(true)
            }

            "getKeepAliveForegroundEnabled" -> {
                syncKeepAliveForegroundService(prefs)
                res.success(prefs.getKeepAliveForegroundEnabled())
            }

            "setKeepAliveForegroundEnabled" -> {
                val value = call.argument<Boolean>("value") ?: false
                prefs.setKeepAliveForegroundEnabled(value)
                syncKeepAliveForegroundService(prefs)
                res.success(true)
            }

            "getSpringTransitionsEnabled" -> res.success(prefs.getSpringTransitionsEnabled())
            "setSpringTransitionsEnabled" -> {
                prefs.setSpringTransitionsEnabled(call.argument<Boolean>("value") ?: true)
                res.success(true)
            }

            "getPreventMirrorDismissEnabled" -> res.success(prefs.getPreventMirrorDismissEnabled())
            "setPreventMirrorDismissEnabled" -> {
                prefs.setPreventMirrorDismissEnabled(call.argument<Boolean>("value") ?: false)
                res.success(true)
            }

            "getAutoDismissNowBarEnabled" -> res.success(prefs.getAutoDismissNowBarEnabled())
            "setAutoDismissNowBarEnabled" -> {
                prefs.setAutoDismissNowBarEnabled(call.argument<Boolean>("value") ?: true)
                res.success(true)
            }

            "getHideLockscreenContentEnabled" -> res.success(prefs.getHideLockscreenContentEnabled())
            "setHideLockscreenContentEnabled" -> {
                prefs.setHideLockscreenContentEnabled(call.argument<Boolean>("value") ?: false)
                LiveUpdateNotifier.ensureChannel(applicationContext)
                LiveUpdateNotificationListenerService.requestSnapshotSync()
                res.success(true)
            }

            "getConvertedNotificationSoundEnabled" -> {
                res.success(prefs.getConvertedNotificationSoundEnabled())
            }
            "setConvertedNotificationSoundEnabled" -> {
                prefs.setConvertedNotificationSoundEnabled(
                    call.argument<Boolean>("value") ?: false
                )
                LiveUpdateNotifier.ensureChannel(applicationContext)
                res.success(true)
            }

            "getConvertedNotificationVibrationEnabled" -> {
                res.success(prefs.getConvertedNotificationVibrationEnabled())
            }
            "setConvertedNotificationVibrationEnabled" -> {
                prefs.setConvertedNotificationVibrationEnabled(call.argument<Boolean>("value") ?: false)
                LiveUpdateNotifier.ensureChannel(applicationContext)
                res.success(true)
            }

            "getHintsDisabled" -> res.success(prefs.getHintsDisabled())
            "setHintsDisabled" -> {
                prefs.setHintsDisabled(call.argument<Boolean>("value") ?: false)
                res.success(true)
            }

            "getConversionLogEnabled" -> res.success(prefs.getConversionLogEnabled())
            "setConversionLogEnabled" -> {
                prefs.setConversionLogEnabled(call.argument<Boolean>("value") ?: false)
                res.success(true)
            }

            "getBugReportAutoCopyEnabled" -> res.success(prefs.getBugReportAutoCopyEnabled())
            "setBugReportAutoCopyEnabled" -> {
                prefs.setBugReportAutoCopyEnabled(call.argument<Boolean>("value") ?: false)
                res.success(true)
            }

            "getAppLanguageTag" -> res.success(prefs.getAppLanguageTag())
            "setAppLanguageTag" -> {
                prefs.setAppLanguageTag(call.argument<String>("value"))
                LiveUpdateNotificationListenerService.invalidateSnapshotCache()
                LiveUpdateNotifier.ensureChannel(applicationContext)
                syncKeepAliveForegroundService(prefs)
                syncNetworkSpeedForegroundService(prefs)
                LiveBridgeTileService.requestStateSync(applicationContext)
                ensureUpdateNotificationChannel()
                res.success(true)
            }

            "getConversionLogMaxBytes" -> res.success(prefs.getConversionLogMaxBytes())
            "setConversionLogMaxBytes" -> {
                prefs.setConversionLogMaxBytes(call.argument<Number>("value")?.toInt() ?: 0)
                conversionLogExecutor.execute {
                    try {
                        ConversionLogStore.trimToPrefs(applicationContext, prefs)
                        runOnUiThread { res.success(true) }
                    } catch (error: Exception) {
                        runOnUiThread { res.error("conversion_log_trim_failed", error.message, null) }
                    }
                }
            }

            "getConversionLogEntries" -> {
                conversionLogExecutor.execute {
                    try {
                        val raw = ConversionLogStore.getEntriesRaw(applicationContext)
                        runOnUiThread { res.success(raw) }
                    } catch (error: Exception) {
                        runOnUiThread { res.error("conversion_log_failed", error.message, null) }
                    }
                }
            }

            "getConversionLogEntriesPage" -> {
                loadConversionLogEntriesPageAsync(call, res)
            }

            "getNetworkSpeedEnabled" -> {
                syncNetworkSpeedForegroundService(prefs)
                res.success(prefs.getNetworkSpeedEnabled())
            }

            "setNetworkSpeedEnabled" -> {
                val value = call.argument<Boolean>("value") ?: false
                prefs.setNetworkSpeedEnabled(value)
                syncNetworkSpeedForegroundService(prefs)
                res.success(true)
            }

            "isWearOsLiveUpdatesAvailable" -> res.success(WearOsLiveUpdatesPolicy.isAvailable(Build.VERSION.SDK_INT))
            "getWearOsLiveUpdatesEnabled" -> res.success(
                !WearOsLiveUpdatesPolicy.isLocalOnly(Build.VERSION.SDK_INT, prefs.getWearOsLiveUpdatesEnabled())
            )
            "setWearOsLiveUpdatesEnabled" -> {
                val value = call.argument<Boolean>("value") ?: false
                if (value && !WearOsLiveUpdatesPolicy.isAvailable(Build.VERSION.SDK_INT)) {
                    res.success(false)
                    return
                }
                prefs.setWearOsLiveUpdatesEnabled(value)
                LiveUpdateNotifier.refreshWearOsBridging(applicationContext)
                LiveUpdateNotificationListenerService.invalidateSnapshotCache()
                syncNetworkSpeedForegroundService(prefs)
                res.success(true)
            }

            "getNetworkSpeedHideWhenLocked" -> res.success(prefs.getNetworkSpeedHideWhenLocked())
            "setNetworkSpeedHideWhenLocked" -> {
                prefs.setNetworkSpeedHideWhenLocked(call.argument<Boolean>("value") ?: false)
                syncNetworkSpeedForegroundService(prefs)
                res.success(true)
            }

            "getNetworkSpeedMinThresholdBytesPerSecond" -> {
                syncNetworkSpeedForegroundService(prefs)
                res.success(prefs.getNetworkSpeedMinThresholdBytesPerSecond())
            }

            "setNetworkSpeedMinThresholdBytesPerSecond" -> {
                val value = call.argument<Number>("value")?.toLong() ?: 0L
                prefs.setNetworkSpeedMinThresholdBytesPerSecond(value)
                syncNetworkSpeedForegroundService(prefs)
                res.success(true)
            }

            "getSyncDndEnabled" -> res.success(prefs.getSyncDndEnabled())
            "setSyncDndEnabled" -> {
                prefs.setSyncDndEnabled(call.argument<Boolean>("value") ?: false)
                res.success(true)
            }

            "getUpdateChecksEnabled" -> res.success(prefs.getUpdateChecksEnabled())
            "setUpdateChecksEnabled" -> {
                prefs.setUpdateChecksEnabled(call.argument<Boolean>("value") ?: true)
                res.success(true)
            }

            "getUpdateLastCheckAtMs" -> res.success(prefs.getUpdateLastCheckAtMs())
            "setUpdateLastCheckAtMs" -> {
                prefs.setUpdateLastCheckAtMs(call.argument<Number>("value")?.toLong() ?: 0L)
                res.success(true)
            }

            "getUpdateCachedLatestVersion" -> res.success(prefs.getUpdateCachedLatestVersion())
            "setUpdateCachedLatestVersion" -> {
                prefs.setUpdateCachedLatestVersion(call.argument<String>("value"))
                res.success(true)
            }

            "getUpdateCachedAvailable" -> res.success(prefs.getUpdateCachedAvailable())
            "setUpdateCachedAvailable" -> {
                prefs.setUpdateCachedAvailable(call.argument<Boolean>("value") ?: false)
                res.success(true)
            }

            "getUpdateLastNotifiedVersion" -> res.success(prefs.getUpdateLastNotifiedVersion())
            "setUpdateLastNotifiedVersion" -> {
                prefs.setUpdateLastNotifiedVersion(call.argument<String>("value"))
                res.success(true)
            }

            "getAppVersionName" -> res.success(getAppVersionName())
            "showUpdateAvailableNotification" -> {
                val version = call.argument<String>("version")?.trim().orEmpty()
                val releaseUrl = call.argument<String>("releaseUrl")?.trim().orEmpty()
                if (version.isEmpty()) {
                    res.success(false)
                } else {
                    res.success(showUpdateAvailableNotification(version, releaseUrl))
                }
            }
            "showToast" -> {
                val message = call.argument<String>("message")?.trim().orEmpty()
                if (message.isEmpty()) {
                    res.success(false)
                } else {
                    runOnUiThread {
                        Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
                    }
                    res.success(true)
                }
            }

            "getAospCuttingEnabled" -> res.success(prefs.getAospCuttingEnabled())
            "setAospCuttingEnabled" -> {
                prefs.setAospCuttingEnabled(call.argument<Boolean>("value") ?: false)
                res.success(true)
            }
            "getAospCuttingLength" ->
                res.success(prefs.getAospCuttingLength())
            "setAospCuttingLength" -> {
                prefs.setAospCuttingLength(
                    call.argument<Number>("value")?.toInt() ?: 7
                )
                res.success(true)
            }

            "getAnimatedIslandEnabled" -> res.success(prefs.getAnimatedIslandEnabled())
            "setAnimatedIslandEnabled" -> {
                prefs.setAnimatedIslandEnabled(call.argument<Boolean>("value") ?: false)
                res.success(true)
            }
            "getAnimatedIslandUpdateFrequencyMs" ->
                res.success(prefs.getAnimatedIslandUpdateFrequencyMs())
            "setAnimatedIslandUpdateFrequencyMs" -> {
                prefs.setAnimatedIslandUpdateFrequencyMs(
                    call.argument<Number>("value")?.toInt() ?: 2250
                )
                res.success(true)
            }

            "getHyperBridgeEnabled" -> res.success(prefs.getHyperBridgeEnabled())
            "setHyperBridgeEnabled" -> {
                prefs.setHyperBridgeEnabled(call.argument<Boolean>("value") ?: false)
                res.success(true)
            }

            "getNotificationDedupEnabled" -> res.success(prefs.getNotificationDedupEnabled())
            "setNotificationDedupEnabled" -> {
                prefs.setNotificationDedupEnabled(call.argument<Boolean>("value") ?: false)
                res.success(true)
            }

            "getNotificationDedupMode" -> res.success(prefs.getNotificationDedupMode())
            "setNotificationDedupMode" -> {
                prefs.setNotificationDedupMode(call.argument<String>("value"))
                res.success(true)
            }

            "getNotificationDedupPackageRules" -> {
                res.success(prefs.getNotificationDedupPackageRulesRaw())
            }
            "setNotificationDedupPackageRules" -> {
                prefs.setNotificationDedupPackageRulesRaw(call.argument<String>("value"))
                res.success(true)
            }

            "getNotificationDedupPackageMode" -> {
                res.success(prefs.getNotificationDedupPackageMode())
            }
            "setNotificationDedupPackageMode" -> {
                prefs.setNotificationDedupPackageMode(call.argument<String>("value"))
                res.success(true)
            }

            "getOtpRemoveOriginalMessageEnabled" -> {
                res.success(prefs.getOtpRemoveOriginalMessageEnabled())
            }
            "setOtpRemoveOriginalMessageEnabled" -> {
                prefs.setOtpRemoveOriginalMessageEnabled(call.argument<Boolean>("value") ?: false)
                res.success(true)
            }

            "getSmartRemoveOriginalMessageEnabled" -> {
                res.success(prefs.getSmartRemoveOriginalMessageEnabled())
            }
            "setSmartRemoveOriginalMessageEnabled" -> {
                prefs.setSmartRemoveOriginalMessageEnabled(call.argument<Boolean>("value") ?: false)
                res.success(true)
            }
            "getSmartStatusDetectionEnabled" -> res.success(prefs.getSmartStatusDetectionEnabled())
            "setSmartStatusDetectionEnabled" -> {
                val value = call.argument<Boolean>("value") ?: true
                prefs.setSmartStatusDetectionEnabled(value)
                if (value) {
                    LiveUpdateNotificationListenerService.requestSnapshotSync()
                } else {
                    LiveUpdateNotifier.cancelCallMirrors(applicationContext)
                }
                res.success(true)
            }

            "getSmartPackageRules" -> res.success(prefs.getSmartPackageRulesRaw())
            "setSmartPackageRules" -> {
                prefs.setSmartPackageRulesRaw(call.argument<String>("value"))
                res.success(true)
            }

            "getSmartPackageMode" -> res.success(prefs.getSmartPackageMode())
            "setSmartPackageMode" -> {
                prefs.setSmartPackageMode(call.argument<String>("value"))
                res.success(true)
            }

            "getSmartTaxiEnabled" -> res.success(prefs.getSmartTaxiEnabled())
            "setSmartTaxiEnabled" -> {
                prefs.setSmartTaxiEnabled(call.argument<Boolean>("value") ?: true)
                res.success(true)
            }

            "getSmartDeliveryEnabled" -> res.success(prefs.getSmartDeliveryEnabled())
            "setSmartDeliveryEnabled" -> {
                prefs.setSmartDeliveryEnabled(call.argument<Boolean>("value") ?: true)
                res.success(true)
            }

            "getSmartCallsEnabled" -> res.success(prefs.getSmartCallsEnabled())
            "setSmartCallsEnabled" -> {
                val value = call.argument<Boolean>("value") ?: true
                prefs.setSmartCallsEnabled(value)
                if (value) {
                    LiveUpdateNotificationListenerService.requestSnapshotSync()
                } else {
                    LiveUpdateNotifier.cancelCallMirrors(applicationContext)
                }
                res.success(true)
            }

            "getSmartMediaPlaybackEnabled" -> res.success(prefs.getSmartMediaPlaybackEnabled())
            "setSmartMediaPlaybackEnabled" -> {
                prefs.setSmartMediaPlaybackEnabled(call.argument<Boolean>("value") ?: false)
                res.success(true)
            }
            "getSmartMediaPlaybackShowOnLockScreen" -> {
                res.success(prefs.getSmartMediaPlaybackShowOnLockScreen())
            }
            "setSmartMediaPlaybackShowOnLockScreen" -> {
                prefs.setSmartMediaPlaybackShowOnLockScreen(
                    call.argument<Boolean>("value") ?: false
                )
                res.success(true)
            }
            "getSmartMediaPlaybackUseSymbolsInPlayer" -> {
                res.success(prefs.getSmartMediaPlaybackUseSymbolsInPlayer())
            }
            "setSmartMediaPlaybackUseSymbolsInPlayer" -> {
                prefs.setSmartMediaPlaybackUseSymbolsInPlayer(
                    call.argument<Boolean>("value") ?: false
                )
                res.success(true)
            }

            "getSmartNavigationEnabled" -> res.success(prefs.getSmartNavigationEnabled())
            "setSmartNavigationEnabled" -> {
                prefs.setSmartNavigationEnabled(call.argument<Boolean>("value") ?: true)
                res.success(true)
            }

            "getSmartWeatherEnabled" -> res.success(prefs.getSmartWeatherEnabled())
            "setSmartWeatherEnabled" -> {
                val value = call.argument<Boolean>("value") ?: true
                prefs.setSmartWeatherEnabled(value)
                syncWeatherMirrors(prefs, enabled = value)
                res.success(true)
            }
            "getSmartWeatherLockscreenOnly" -> res.success(prefs.getSmartWeatherLockscreenOnly())
            "setSmartWeatherLockscreenOnly" -> {
                prefs.setSmartWeatherLockscreenOnly(call.argument<Boolean>("value") ?: false)
                syncWeatherMirrors(prefs, enabled = prefs.getSmartWeatherEnabled())
                res.success(true)
            }
            "getSmartChargingInfoEnabled" -> {
                res.success(prefs.getSmartChargingInfoEnabled())
            }
            "setSmartChargingInfoEnabled" -> {
                prefs.setSmartChargingInfoEnabled(call.argument<Boolean>("value") ?: false)
                syncChargingInfo(prefs)
                res.success(true)
            }
            "getSmartNotificationCapsuleEnabled" -> {
                res.success(prefs.getSmartNotificationCapsuleEnabled())
            }
            "setSmartNotificationCapsuleEnabled" -> {
                prefs.setSmartNotificationCapsuleEnabled(call.argument<Boolean>("value") ?: false)
                syncNotificationCapsule(prefs)
                res.success(true)
            }
            "getNotificationCapsuleSmartEnabled" -> {
                res.success(prefs.getNotificationCapsuleSmartEnabled())
            }
            "setNotificationCapsuleSmartEnabled" -> {
                prefs.setNotificationCapsuleSmartEnabled(call.argument<Boolean>("value") ?: false)
                syncNotificationCapsule(prefs)
                res.success(true)
            }
            "getNotificationCapsuleMode" -> {
                res.success(prefs.getNotificationCapsuleMode())
            }
            "setNotificationCapsuleMode" -> {
                prefs.setNotificationCapsuleMode(call.argument<String>("value"))
                syncNotificationCapsule(prefs)
                res.success(true)
            }
            "getNotificationCapsuleClearActionEnabled" -> {
                res.success(prefs.getNotificationCapsuleClearActionEnabled())
            }
            "setNotificationCapsuleClearActionEnabled" -> {
                prefs.setNotificationCapsuleClearActionEnabled(
                    call.argument<Boolean>("value") ?: false
                )
                syncNotificationCapsule(prefs)
                res.success(true)
            }
            "getScreenshotNowBarEnabled" -> {
                res.success(prefs.getScreenshotNowBarEnabled())
            }
            "setScreenshotNowBarEnabled" -> {
                prefs.setScreenshotNowBarEnabled(
                    call.argument<Boolean>("value") ?: false
                )
                // Re-run active sources so turning it off removes
                // an existing screenshot Now Bar at once and
                // turning it on can restore one; capsule refresh
                // rides the same snapshot sync.
                LiveUpdateNotificationListenerService.requestSnapshotSync()
                syncNotificationCapsule(prefs)
                res.success(true)
            }
            "getNotificationCapsuleExcludedPackageRules" -> {
                res.success(prefs.getNotificationCapsuleExcludedPackageRulesRaw())
            }
            "setNotificationCapsuleExcludedPackageRules" -> {
                prefs.setNotificationCapsuleExcludedPackageRulesRaw(call.argument<String>("value"))
                syncNotificationCapsule(prefs)
                res.success(true)
            }

            "getSmartExternalDevicesEnabled" -> res.success(prefs.getSmartExternalDevicesEnabled())
            "setSmartExternalDevicesEnabled" -> {
                prefs.setSmartExternalDevicesEnabled(call.argument<Boolean>("value") ?: false)
                // Round 397: turning external devices on must
                // start the device scan/capsule sync at once
                // (fresh install: nothing has scanned yet),
                // not wait for the next unrelated snapshot.
                LiveUpdateNotificationListenerService.requestSnapshotSync()
                res.success(true)
            }
            // Round 157: per-device Now Bar toggles. The list is
            // the currently connected devices (Buds duplicates
            // merged by capsule key) with each device's toggle
            // state, for the Network & Connections screen.
            "getNowBarDevices" -> {
                // Round 402: one item per physical pair. The
                // scan lists a Buds pair twice (LE/classic
                // twins); showing both let the owner enable a
                // twin key the capsule filter never matched,
                // so no pill posted. Known-model entries win;
                // an UNKNOWN Buds entry beside exactly one
                // known pair is that pair's twin and is dropped.
                // Round 556: opening the devices screen is
                // when an existing Watch owner follows the
                // one-time guidance, so keep the capture
                // window/scan live here even if the listener
                // process is not bound yet.
                if (prefs.getSmartExternalDevicesEnabled()) {
                    GalaxyBudsBleScanner.boostWatchCapture(
                        applicationContext, "devices-screen"
                    )
                }
                // Round 598: Connected island uses same
                // stabilized merged list as Now Bar/Tùy chỉnh;
                // raw scan flapped open-lid and island vanished.
                val scanned = GalaxyBudsSppClient.mergeInto(
                    ConnectedDeviceScanner.scan(applicationContext)
                )
                val knownBudsModels = scanned
                    .mapNotNull { it.budsModel }
                    .filter { it != GalaxyBudsModel.UNKNOWN }
                    .distinct()
                val deduped = scanned
                    .filter { device ->
                        !(device.budsModel ==
                            GalaxyBudsModel.UNKNOWN &&
                            knownBudsModels.size == 1)
                    }
                    .groupBy { device ->
                        val model = device.budsModel
                        if (model != null &&
                            model != GalaxyBudsModel.UNKNOWN
                        ) {
                            "buds:model:${model.name}"
                        } else if (device.fitModel != null) {
                            "fit:${device.fitModel.name}:" +
                                device.name.orEmpty().trim()
                                    .lowercase()
                        } else if (
                            device.kind ==
                                ConnectedDeviceKind.HEADPHONES
                        ) {
                            // Round 636: LE/classic twins of
                            // one non-Galaxy pair are one
                            // display-only island/toggle.
                            "headphones:" +
                                device.name.orEmpty().trim()
                                    .lowercase()
                                    .ifEmpty { device.address }
                        } else {
                            device.capsuleKey
                        }
                    }
                    .values
                    .map { group ->
                        group.maxWithOrNull(
                            compareBy<ConnectedDeviceInfo> {
                                it.hasBudsDetail &&
                                    (it.budsSessionConnected ||
                                        it.budsSessionGrace)
                            }.thenBy { it.hasBudsDetail }
                                .thenBy {
                                    !it.budsExplicitDisconnect
                                }
                                .thenBy {
                                    it.budsModel != null &&
                                        it.budsModel !=
                                            GalaxyBudsModel.UNKNOWN
                                }
                                .thenBy {
                                    it.batteryLevel != null
                                }
                        ) ?: group.first()
                    }
                val devices = deduped.map { device ->
                    // Round 572: keep the automatic device
                    // colour separate from the effective
                    // colour, so the picker preview for
                    // "Màu thiết bị" stays truthful while a
                    // custom colour is active.
                    // Round 652: Galaxy Buds custom colour
                    // removed (default blue only, like Tai
                    // nghe khác). Watch/Fit catalogues stay.
                    val userThemeColorArgb = when {
                        device.kind ==
                            ConnectedDeviceKind.WATCH ||
                            device.fitModel != null ->
                            prefs.getWatchThemeColorArgb(
                                device.capsuleKey
                            )
                        else -> null
                    }
                    val deviceThemeColorArgb =
                        if (
                            device.kind ==
                                ConnectedDeviceKind.WATCH ||
                            device.fitModel
                                ?.hasEasySetupDeviceCode == true
                        ) {
                            GalaxyWatchEasySetup
                                .chooseObservation(
                                    observations =
                                        GalaxyBudsBleScanner
                                            .watchObservationsSnapshot() +
                                            GalaxyWatchCodeProbe
                                                .observationsSnapshot() +
                                            GalaxyWatchCodeProbe
                                                .persistedObservations(
                                                    applicationContext
                                                ),
                                    address = device.address,
                                    deviceName = device.name,
                                    allowModelFallback =
                                        scanned.filter {
                                            it.kind == device.kind
                                        }.map {
                                            it.name.orEmpty()
                                                .trim()
                                                .lowercase()
                                        }.distinct()
                                            .size == 1,
                                    nowElapsedMs =
                                        SystemClock
                                            .elapsedRealtime()
                                )?.let {
                                    GalaxyWatchTheme
                                        .deviceCodeColorArgb(
                                            it.deviceCode
                                        )
                                } ?: device.watchThemeColorArgb
                        } else {
                            device.watchThemeColorArgb
                        }
                    mapOf<String, Any?>(
                        "key" to device.capsuleKey,
                        "name" to device.name,
                        "kind" to device.kind.name,
                        "batteryLevel" to device.batteryLevel,
                        "headphonesCharging" to
                            device.headphonesCharging,
                        "enabled" to prefs.isDeviceCapsuleEnabled(
                            device
                        ),
                        "themeColorArgb" to (
                            userThemeColorArgb
                                ?: deviceThemeColorArgb
                        ),
                        "deviceThemeColorArgb" to
                            deviceThemeColorArgb,
                        "themeColorIsUserChoice" to (
                            userThemeColorArgb != null
                        )
                    )
                }
                res.success(devices)
            }
            // Round 510: hidden Samsung Battery widget host
            // for Watch percent; consent dialog once.
            "getSamsungBatteryWidgetStatus" -> {
                res.success(
                    SamsungBatteryWidgetHost.status(applicationContext)
                )
            }
            "requestSamsungBatteryWidgetBind" -> {
                res.success(
                    SamsungBatteryWidgetHost.requestBind(this)
                )
            }
            "setNowBarDeviceEnabled" -> {
                val key = call.argument<String>("key")
                val value = call.argument<Boolean>("value") ?: false
                if (key != null) {
                    prefs.setDeviceCapsuleEnabled(key, value)
                    LiveUpdateNotificationListenerService.requestSnapshotSync()
                }
                res.success(true)
            }
            // Round 547: per-watch Now Bar theme colour.
            // Round 652: Galaxy Buds custom colour removed;
            // buds:/headphones: keys are ignored (default
            // blue only). Null clears Watch/Fit to default.
            "setNowBarDeviceThemeColor" -> {
                val key = call.argument<String>("key")
                val color = call.argument<Number>("colorArgb")
                    ?.toInt()
                if (key != null &&
                    !key.startsWith("headphones:") &&
                    !key.startsWith("buds:")
                ) {
                    prefs.setWatchThemeColorArgb(key, color)
                    LiveUpdateNotificationListenerService
                        .requestExternalDevicesRecovery(
                            applicationContext, "device-theme-color"
                        )
                }
                res.success(true)
            }

            // Round 557: one-tap Watch colour capture. The
            // capsule key for a Watch is addr:<address>; the
            // native side cycles only that Watch's classic
            // profiles for a few seconds so its Easy Setup
            // frame can be captured, then reconnects them.
            // No manual Bluetooth toggle on the watch.
            "captureNowBarWatchColour" -> {
                val key = call.argument<String>("key").orEmpty()
                val address = key.removePrefix("addr:")
                val status = if (address == key) {
                    "not-found"
                } else {
                    GalaxyWatchColourCapture.start(
                        applicationContext, address
                    )
                }
                res.success(status)
            }

            // Round 335: exact Samsung left/right/case battery
            // icon (SystemUI / jellymgr / budsunitemgr runtime
            // lookup) as PNG bytes for the Galaxy Buds home;
            // null lets Dart keep its fallback painter.
            "getBudsPartIcon" -> {
                val part = SamsungDeviceIcons.BudsPart.entries.firstOrNull {
                    it.name == call.argument<String>("part")
                }
                val model = GalaxyBudsModel.entries.firstOrNull {
                    it.name == call.argument<String>("model")
                }
                val bitmap = part?.let {
                    SamsungDeviceIcons.budsPartIconBitmap(
                        applicationContext, it, model, 0xFFFFFFFF.toInt()
                    )
                }
                res.success(bitmap?.let {
                    val stream = java.io.ByteArrayOutputStream()
                    it.compress(
                        android.graphics.Bitmap.CompressFormat.PNG, 100, stream
                    )
                    stream.toByteArray()
                })
            }
            // F20: exact Samsung device glyph for the Now
            // Brief device card, same runtime routes as the
            // Now Bar: Buds pair per model from SystemUI
            // (bean pair / stem pair / Buds4 solid pair,
            // solid white from Buds3 on), Watch/Fit/Ring
            // Samsung glyphs. UNKNOWN Buds returns null so
            // Dart keeps a neutral fallback instead of a
            // guessed model icon. Nothing is copied.
            "getNowBriefDeviceIcon" -> {
                val kind = ConnectedDeviceKind.entries.firstOrNull {
                    it.name == call.argument<String>("kind")
                }
                val model = GalaxyBudsModel.entries.firstOrNull {
                    it.name == call.argument<String>("model")
                }
                val tint = if (call.argument<Boolean>("dark") == true) {
                    0xFFE4E4E7.toInt()
                } else {
                    0xFF252528.toInt()
                }
                val bitmap = when (kind) {
                    ConnectedDeviceKind.BUDS ->
                        if (model == null ||
                            model == GalaxyBudsModel.UNKNOWN
                        ) {
                            null
                        } else {
                            SamsungDeviceIcons.budsIconBitmap(
                                applicationContext, model,
                                tintColor = tint
                            )
                        }
                    ConnectedDeviceKind.WATCH,
                    ConnectedDeviceKind.BAND,
                    ConnectedDeviceKind.RING ->
                        SamsungDeviceIcons.iconBitmap(
                            applicationContext, kind,
                            call.argument<String>("name"),
                            tintColor = tint
                        )
                    else -> null
                }
                res.success(bitmap?.let {
                    val stream = java.io.ByteArrayOutputStream()
                    it.compress(
                        android.graphics.Bitmap.CompressFormat.PNG, 100, stream
                    )
                    stream.toByteArray()
                })
            }
            // Round 336: exact Samsung noise-mode icon
            // (SystemUI / jellymgr / budsunitemgr runtime
            // lookup) as PNG bytes for the Galaxy Buds home
            // slider circles; null keeps the person fallback.
            "getBudsNoiseIcon" -> {
                val mode = GalaxyBudsNoiseMode.entries.firstOrNull {
                    it.name == call.argument<String>("mode")
                }
                val bitmap = mode?.let {
                    SamsungDeviceIcons.budsNoiseIconBitmap(
                        applicationContext, it, 0xFFFFFFFF.toInt()
                    )
                }
                res.success(bitmap?.let {
                    val stream = java.io.ByteArrayOutputStream()
                    it.compress(
                        android.graphics.Bitmap.CompressFormat.PNG, 100, stream
                    )
                    stream.toByteArray()
                })
            }
            // Round 617: exact Samsung Galaxy Buds /
            // Buds3 menu icon for a Tùy chỉnh entry;
            // null keeps the Material fallback.
            "getBudsEntryIcon" -> {
                val entry = call.argument<String>("entry").orEmpty()
                val bitmap = SamsungDeviceIcons.budsEntryIconBitmap(
                    applicationContext, entry, 0xFFFFFFFF.toInt()
                )
                res.success(bitmap?.let {
                    val stream = java.io.ByteArrayOutputStream()
                    it.compress(
                        android.graphics.Bitmap.CompressFormat.PNG, 100, stream
                    )
                    stream.toByteArray()
                })
            }
            // Round 357: exact Samsung charging bolt
            // (SystemUI / jellymgr / budsunitemgr runtime
            // lookup) as PNG bytes for the Galaxy Buds home;
            // null keeps the current text bolt. The bolt is
            // never redrawn in this app.
            "getBudsChargingBoltIcon" -> {
                val bitmap = SamsungDeviceIcons.chargingBoltBitmap(
                    applicationContext, 0xFFFFFFFF.toInt()
                )
                res.success(bitmap?.let {
                    val stream = java.io.ByteArrayOutputStream()
                    it.compress(
                        android.graphics.Bitmap.CompressFormat.PNG, 100, stream
                    )
                    stream.toByteArray()
                })
            }
            // Round 413: dev-only Galaxy Buds simulator
            // (long-press the Galaxy Buds home title).
            "setBudsSimulator" -> {
                GalaxyBudsSimulator.configure(
                    applicationContext,
                    call.argument<Boolean>("enabled") ?: false,
                    GalaxyBudsModel.entries.firstOrNull {
                        it.name == call.argument<String>("model")
                    },
                    call.argument<String>("color")
                )
                // Round 583: real phone engines stop at the
                // toggle either way; off lets the next real
                // snapshot restore them from prefs.
                GalaxyBudsSppClient.onSimulatorToggled(
                    applicationContext,
                    GalaxyBudsSimulator.enabled
                )
                if (GalaxyBudsSimulator.enabled) {
                    // Fake pair only: pre-enable its Now Bar
                    // toggle so the capsule can post at once.
                    GalaxyBudsSimulator.device(applicationContext)
                        ?.let {
                            prefs.setDeviceCapsuleEnabled(
                                it.capsuleKey, true
                            )
                        }
                }
                LiveUpdateNotificationListenerService
                    .requestSnapshotSync()
                res.success(budsHomeMap(budsHomeDevice()))
            }
            // Round 286: Galaxy Buds home screen.
            "getBudsHomeState" -> {
                val device = budsHomeDevice()
                if (device != null &&
                    call.argument<Boolean>("refresh") == true
                ) {
                    val model = device.budsModel
                    if (model != null &&
                        (model != GalaxyBudsModel.UNKNOWN ||
                            GalaxyBudsUnknownProbePolicy
                                .canReadBattery(
                                    model,
                                    device.budsUnknownProbeChannel
                                ))
                    ) {
                        // Round 595-597: opening Tùy chỉnh is
                        // explicit manager use. Known model:
                        // start SPP even if Now Bar session is
                        // not up. UNKNOWN (fully renamed pair,
                        // any of the 13 lines): read-only
                        // battery probe only over the SPP
                        // channel SDP proves; no model/features
                        // are guessed and no command is sent.
                        GalaxyBudsBleScanner.ensureScanning(
                            applicationContext
                        )
                        GalaxyBudsSppClient.markManagerLease(
                            device.address, model
                        )
                        GalaxyBudsSppClient.refreshAsync(
                            applicationContext,
                            device.address, model, force = true,
                            unknownProbeChannel =
                                device.budsUnknownProbeChannel
                                    .takeIf {
                                        model ==
                                            GalaxyBudsModel.UNKNOWN
                                    }
                        ) {
                            LiveUpdateNotificationListenerService
                                .requestSnapshotSync()
                        }
                    } else {
                        GalaxyBudsBleScanner.ensureScanning(
                            applicationContext
                        )
                        LiveUpdateNotificationListenerService
                            .requestSnapshotSync()
                    }
                }
                res.success(budsHomeMap(device))
            }
            "setBudsNoiseMode" -> {
                val device = budsHomeDevice()
                val mode = GalaxyBudsNoiseMode.entries.firstOrNull {
                    it.name == call.argument<String>("mode")
                }
                val model = device?.budsModel
                if (device == null || mode == null || model == null ||
                    mode !in model.noiseModes
                ) {
                    res.success(budsHomeMap(device))
                } else {
                    // Round 314 (owner request): Galaxy Buds
                    // home rests between switches exactly like
                    // Now Bar. The shared 1s cooldown ignores
                    // taps on either surface (never queued into
                    // a rapid reverse switch); the reply says
                    // the tap was not accepted so the home
                    // slider does not animate a switch that
                    // never started.
                    val cooldownMs = GalaxyBudsSppClient
                        .noiseTapCooldownRemainingMs(
                            device.address, model, mode
                        )
                    if (cooldownMs > 0L) {
                        android.util.Log.i(
                            "LiveUpdateListener",
                            "Buds home noise tap ignored " +
                                "cooldown=${cooldownMs}ms mode=$mode"
                        )
                        res.success(
                            budsHomeMap(device) +
                                ("noiseTapAccepted" to false)
                        )
                    } else {
                        // Round 296 confirmation-gated: pending
                        // overlay only, generation-scoped
                        // cleanup; the map below reports the
                        // confirmed mode (reverting on
                        // AckOnly/Timeout/Failed). Round 314
                        // drives the same 60-120Hz slide +
                        // blue track fill and the same late-
                        // confirmation finish as Now Bar.
                        val generation = GalaxyBudsSppClient
                            .beginPendingNoiseMode(
                                device.address, model, mode
                            )
                        GalaxyBudsSppClient
                            .drivePendingNoiseAnimation(
                                applicationContext, device.address,
                                model, generation
                            )
                        GalaxyBudsSppClient.setNoiseModeAsync(
                            applicationContext, device.address,
                            model, mode, generation
                        ) { outcome ->
                            GalaxyBudsSppClient
                                .finishPendingNoiseMode(
                                    applicationContext,
                                    device.address, model, mode,
                                    generation, outcome
                                ) { confirmed ->
                                    android.util.Log.i(
                                        "LiveUpdateListener",
                                        "Buds home noise " +
                                            "result=${outcome.result} " +
                                            "mode=$mode " +
                                            "confirmed=$confirmed " +
                                            "gen=$generation"
                                    )
                                    val updated = budsHomeDevice()
                                    runOnUiThread {
                                        res.success(
                                            budsHomeMap(updated) +
                                                ("noiseTapAccepted" to true)
                                        )
                                    }
                                }
                        }
                    }
                }
            }

            // Round 290: unlocked Buds feature commands.
            "budsFeatureCommand" -> {
                val device = budsHomeDevice()
                val model = device?.budsModel
                val command = call.argument<String>("command") ?: ""
                val value = call.argument<Number>("value")?.toInt() ?: 0
                val left = call.argument<Number>("left")?.toInt() ?: 0
                val right = call.argument<Number>("right")?.toInt() ?: 0
                if (device == null || model == null) {
                    res.success(
                        budsHomeMap(device) +
                            ("featureCommandSent" to false) +
                            ("featureCommandSaved" to false)
                    )
                } else {
                    // Reset gate: catalogued model, connected,
                    // battery >= 15% (case, else L, else R).
                    // In-ear detection is LiveBridge pause/resume
                    // plus the SPP setting; it still needs the
                    // catalog feature, and only an allowed
                    // command may persist a setting.
                    val resetBattery = (if (
                        model.reportsCaseBattery
                    ) {
                        device.budsBatteryCase
                    } else {
                        null
                    }) ?: device.budsBatteryLeft
                        ?: device.budsBatteryRight ?: 0
                    val allowed = GalaxyBudsCommandPolicy.allows(
                        model, command, value, left, right,
                        GalaxyBudsSppClient.extRevision(device.address, model)
                    )
                    val phoneGate = when {
                        command == "spatialAudio" && value != 0 ->
                            GalaxyBudsAdvanced
                                .spatialSupported(this)
                        // Round 615: head-on while 360 is
                        // desired-on needs the same phone
                        // gate; otherwise msg 124 lands but
                        // the phone engine refuses and the
                        // saved switches disagree.
                        command == "headTracking" && value != 0 &&
                            budsSetting(
                                model, "spatialAudio", false
                            ) ->
                            GalaxyBudsAdvanced
                                .spatialSupported(this)
                        command == "bixbyWakeUp" && value != 0 ->
                            GalaxyBudsAdvanced
                                .bixbySupported(this)
                        else -> true
                    }
                    val sent = if (!allowed || !phoneGate ||
                        (command == "resetBuds" &&
                            (!device.budsSessionConnected ||
                                resetBattery < 15))
                    ) {
                        false
                    } else {
                        GalaxyBudsSppClient.sendFeatureCommand(
                            device.address, model, command, value,
                            left, right
                        )
                    }
                    // Round 583: an allowed setting with no
                    // live session persists as desired state
                    // and reapplies on reconnect; Dart shows
                    // feedback from featureCommandSent=false.
                    // One-shot actions have no desired state.
                    // Round 614: a refused command (not in
                    // this model's catalog, or phone gate)
                    // persists nothing, so the reply carries
                    // featureCommandSaved separately; Dart
                    // must not tell the user it was saved.
                    val oneShot = command in setOf(
                        "findStart", "findStop", "findMute",
                        "findMuteLeft", "findMuteRight",
                        "fitTest", "resetBuds", "bladeLightsOff",
                        "gyroCalibration", "neckCalibration"
                    )
                    val saved = allowed && phoneGate && !oneShot
                    if (saved) {
                        val e = budsSettings().edit()
                        val prefix = budsSettingPrefix(model)
                        when (command) {
                            "touchLock" -> e.putBoolean(
                                prefix + "touchLocked", value != 0)
                            "mediaControls" -> e.putBoolean(
                                prefix + "mediaControls", value != 0)
                            "callPinch" -> e.putBoolean(
                                prefix + "callPinch", value != 0)
                            "callPinchHold" -> e.putBoolean(
                                prefix + "callPinchHold", value != 0)
                            "touchHold" -> {
                                e.putInt(prefix + "touchHoldLeft", left)
                                e.putInt(prefix + "touchHoldRight", right)
                            }
                            "touchHoldLeft" -> e.putInt(
                                prefix + "touchHoldLeft", value)
                            "touchHoldRight" -> e.putInt(
                                prefix + "touchHoldRight", value)
                            "gaming" -> e.putBoolean(
                                prefix + "gaming", value != 0)
                            "inEar" -> e.putBoolean(
                                prefix + "inEar", value != 0)
                            "voiceDetect" -> e.putBoolean(
                                prefix + "voiceDetect", value != 0)
                            "voiceDetectDuration" -> e.putInt(
                                prefix + "voiceDetectDuration", value)
                            "adaptiveEq" -> e.putBoolean(
                                prefix + "adaptiveEq", value != 0)
                            "soundBalance" -> e.putInt(
                                prefix + "soundBalance", value)
                            "oneEarNoise" -> e.putBoolean(
                                prefix + "oneEarNoise", value != 0)
                            "voiceBoostPair" -> {
                                e.putBoolean(
                                    prefix + "voiceBoost", left != 0)
                                e.putBoolean(
                                    prefix + "loudnessNormalization",
                                    right != 0)
                            }
                            "voiceBoost" -> e.putBoolean(
                                prefix + "voiceBoost", value != 0)
                            "loudnessNormalization" -> e.putBoolean(
                                prefix + "loudnessNormalization",
                                value != 0)
                            "seamless" -> e.putBoolean(
                                prefix + "seamless", value != 0)
                            "bladeLightStyle" -> e.putInt(
                                prefix + "bladeLightStyle", value)
                            "hearingAmbient" -> e.putBoolean(
                                prefix + "hearingAmbient",
                                value != 0)
                            "hearingLeft" -> e.putInt(
                                prefix + "hearingLeft", value)
                            "hearingRight" -> e.putInt(
                                prefix + "hearingRight", value)
                            "hearingBoost" -> e.putBoolean(
                                prefix + "hearingBoost", value != 0)
                            "hearingNoiseReduction" -> {
                                e.putInt(
                                    prefix +
                                        "hearingNoiseReduction",
                                    value)
                                e.putBoolean(
                                    prefix +
                                        "hearingNoiseReductionOn",
                                    value > 0)
                            }
                            "spatialAudio" -> e.putBoolean(
                                prefix + "spatialAudio", value != 0)
                            "headTracking" -> e.putBoolean(
                                prefix + "headTracking", value != 0)
                            "neckStretch" -> e.putBoolean(
                                prefix + "neckStretch", value != 0)
                            "neckInterval" -> e.putInt(
                                prefix + "neckInterval", value)
                            "bixbyWakeUp" -> e.putBoolean(
                                prefix + "bixbyWakeUp", value != 0)
                            "bixbyLanguage" -> e.putInt(
                                prefix + "bixbyLanguage", value)
                            "bixbyKeyword" -> e.putInt(
                                prefix + "bixbyKeyword", value)
                            "hotCommand" -> e.putBoolean(
                                prefix + "hotCommand", value != 0)
                            "hotCommandLanguage" -> e.putInt(
                                prefix + "hotCommandLanguage",
                                value)
                            "voiceNotifications" -> e.putBoolean(
                                prefix + "voiceNotifications",
                                value != 0)
                            "voiceNotiIgnoreScreen" ->
                                e.putBoolean(
                                    prefix +
                                        "voiceNotiIgnoreScreen",
                                    value != 0)
                        }
                        e.apply()
                    }
                    // Round 331: Dart must know whether the
                    // command really reached the buds. A fit
                    // start with no live session used to run a
                    // fake checking phase and time out silently;
                    // restart the session so Dart's one retry
                    // can land msg 157 for real.
                    if (!sent && allowed && phoneGate &&
                        !GalaxyBudsSimulator.enabled
                    ) {
                        GalaxyBudsSppClient.ensureSession(
                            applicationContext, device.address, model
                        )
                    }
                    res.success(
                        budsHomeMap(budsHomeDevice()) +
                            ("featureCommandSent" to sent) +
                            ("featureCommandSaved" to saved)
                    )
                }
            }

            // REA rename: Samsung writes the remote name via
            // Bluetooth-stack metadata (semSetMetadata key
            // 0x0308), falling back to semSetAlias/setAlias.
            // Reflection only; success is readback-verified.
            "renameBuds" -> {
                val newName = call.argument<String>("name")
                    ?.trim().orEmpty()
                res.success(renameBuds(newName))
            }

            // Round 278: LiveBridge EQ screen.
            "getBudsEqState" -> {
                if (GalaxyBudsSimulator.enabled) {
                    res.success(budsSimulatorEqMap())
                    return
                }
                val device = budsEqDevice()
                if (device == null) {
                    budsEqNoDevice(res)
                } else {
                    GalaxyBudsSppClient.eqState(
                        applicationContext, device.first, device.second,
                        refresh = call.argument<Boolean>("refresh") ?: false
                    ) { state -> budsEqResult(res, state, device.third) }
                }
            }
            "applyBudsEq" -> {
                if (GalaxyBudsSimulator.enabled) {
                    GalaxyBudsSimulator.setEqBands(
                        applicationContext,
                        call.argument<List<Number>>("bands")
                            ?.map { it.toInt() } ?: emptyList(),
                        call.argument<Boolean>(
                            "explicitCustomSelection"
                        ) ?: false
                    )
                    GalaxyBudsSppClient.notifyHomeListeners()
                    res.success(budsSimulatorEqMap())
                    return
                }
                val device = budsEqDevice()
                val bands = call.argument<List<Number>>("bands")
                    ?.map { it.toInt() } ?: emptyList()
                if (device == null) {
                    budsEqNoDevice(res)
                } else {
                    GalaxyBudsSppClient.applyCustomEq(
                        applicationContext, device.first, device.second,
                        bands,
                        call.argument<Boolean>(
                            "explicitCustomSelection"
                        ) ?: false
                    ) { state ->
                        GalaxyBudsSppClient.notifyHomeListeners()
                        budsEqResult(res, state, null)
                    }
                }
            }
            "applyBudsEqPreset" -> {
                if (GalaxyBudsSimulator.enabled) {
                    GalaxyBudsSimulator.setEqPreset(
                        applicationContext,
                        call.argument<Number>("preset")?.toInt()
                    )
                    GalaxyBudsSppClient.notifyHomeListeners()
                    res.success(budsSimulatorEqMap())
                    return
                }
                val device = budsEqDevice()
                if (device == null) {
                    budsEqNoDevice(res)
                } else {
                    GalaxyBudsSppClient.applyEqPreset(
                        applicationContext, device.first, device.second,
                        presetIndex = call.argument<Number>("preset")
                            ?.toInt(),
                        enabled = call.argument<Boolean>("enabled") ?: true
                    ) { state ->
                        GalaxyBudsSppClient.notifyHomeListeners()
                        budsEqResult(res, state, null)
                    }
                }
            }
            "setBudsEqOwnership" -> {
                if (GalaxyBudsSimulator.enabled) {
                    res.success(budsSimulatorEqMap())
                    return
                }
                val device = budsEqDevice()
                if (device == null) {
                    budsEqNoDevice(res)
                } else {
                    GalaxyBudsSppClient.setEqOwnership(
                        applicationContext, device.first, device.second,
                        ownership = call.argument<Boolean>("value") ?: false
                    ) { state -> budsEqResult(res, state, null) }
                }
            }
            "getSmartExternalDevicesIgnoreDebugging" -> res.success(
                prefs.getSmartExternalDevicesIgnoreDebugging()
            )
            "setSmartExternalDevicesIgnoreDebugging" -> {
                prefs.setSmartExternalDevicesIgnoreDebugging(call.argument<Boolean>("value") ?: true)
                res.success(true)
            }

            "getSmartVpnEnabled" -> res.success(prefs.getSmartVpnEnabled())
            "setSmartVpnEnabled" -> {
                prefs.setSmartVpnEnabled(call.argument<Boolean>("value") ?: true)
                res.success(true)
            }
            "getSmartVpnLockscreenOnly" -> res.success(prefs.getSmartVpnLockscreenOnly())
            "setSmartVpnLockscreenOnly" -> {
                prefs.setSmartVpnLockscreenOnly(call.argument<Boolean>("value") ?: false)
                LiveUpdateNotificationListenerService.requestSnapshotSync()
                res.success(true)
            }
            "getSmartFlashlightEnabled" -> res.success(prefs.getSmartFlashlightEnabled())
            "setSmartFlashlightEnabled" -> {
                prefs.setSmartFlashlightEnabled(call.argument<Boolean>("value") ?: false)
                syncFlashlightService(prefs)
                res.success(true)
            }
            "getSmartFlashlightLevel" -> res.success(prefs.getSmartFlashlightLevel())
            "setSmartFlashlightLevel" -> {
                prefs.setSmartFlashlightLevel(
                    call.argument<Number>("value")?.toInt() ?: FlashlightController.DEFAULT_LEVEL_INDEX
                )
                syncFlashlightService(prefs)
                res.success(true)
            }
            "getFlashlightCapability" -> {
                res.success(FlashlightController(applicationContext).getCapability().toMap())
            }
            // Feature F1: Now Brief.
            "getNowBriefEnabled" -> res.success(prefs.getNowBriefEnabled())
            "setNowBriefEnabled" -> {
                prefs.setNowBriefEnabled(
                    call.argument<Boolean>("value") ?: false
                )
                NowBriefCapsule.sync(applicationContext)
                res.success(true)
            }
            // F47: content selection from the gear inside
            // Open Now Brief. No new settings row outside
            // the Brief page (F2/F5 rule).
            "getNowBriefContentSettings" -> {
                res.success(
                    NowBriefContentSettings.statusMap(
                        applicationContext
                    )
                )
            }
            "setNowBriefContentSettings" -> {
                NowBriefContentSettings.save(
                    applicationContext,
                    call.argument<List<String>>("included"),
                    call.argument<List<String>>(
                        "prioritized"
                    ),
                    call.argument<List<String>>(
                        "interactions"
                    ),
                    call.argument<List<String>>("order"),
                    call.argument<Boolean>("customOrder")
                        ?: false
                )
                // F74: widget highlight follows the
                // content customization immediately.
                runCatching {
                    NowBriefWidget.onPreferenceChanged(
                        applicationContext
                    )
                }
                res.success(true)
            }
            // F16: instant snapshot (phone/usage/cached
            // weather/last devices) off the UI thread;
            // the device scan and weather refresh complete
            // on their own channels and merge in Dart.
            "getNowBriefData" -> {
                val includeWellbeing =
                    call.argument<Boolean>(
                        "includeWellbeing"
                    ) != false
                Thread {
                    val data = NowBriefCapsule.dataMap(
                        applicationContext,
                        includeWellbeing
                    )
                    runOnUiThread { res.success(data) }
                }.start()
            }
            "getNowBriefAlarm" -> {
                Thread {
                    val alarm = NowBriefAlarm.statusMap(
                        applicationContext
                    )
                    runOnUiThread { res.success(alarm) }
                }.start()
            }
            "openNowBriefAlarm" -> {
                res.success(
                    NowBriefAlarm.openSamsungClock(
                        applicationContext
                    )
                )
            }
            "openNowBriefWeather" -> {
                res.success(
                    NowBriefWeather.openSamsungWeather(
                        applicationContext
                    )
                )
            }
            "getNowBriefMusic" -> {
                Thread {
                    val music = NowBriefMusic.statusMap(
                        applicationContext
                    )
                    runOnUiThread { res.success(music) }
                }.start()
            }
            "getNowBriefDevices" -> {
                Thread {
                    val devices = NowBriefCapsule.devicesMap(
                        applicationContext
                    )
                    runOnUiThread { res.success(devices) }
                }.start()
            }
            "refreshNowBriefWeather" -> {
                val automatic =
                    call.argument<Boolean>("automatic") == true
                if (!NowBriefWeather.hasPermission(
                        applicationContext
                    )
                ) {
                    Thread {
                        val status =
                            NowBriefWeather.statusMap(
                                applicationContext
                            )
                        runOnUiThread { res.success(status) }
                    }.start()
                } else {
                    val refresh: ((Boolean) -> Unit) -> Unit =
                        if (automatic) {
                            { done ->
                                NowBriefWeather.refreshOnEntry(
                                    applicationContext, done
                                )
                            }
                        } else {
                            { done ->
                                NowBriefWeather.fetch(
                                    applicationContext, done
                                )
                            }
                        }
                    refresh {
                        // F60: statusMap renders Samsung
                        // weather icons; keep it off the UI
                        // thread during entry/scroll.
                        Thread {
                            val status =
                                NowBriefWeather.statusMap(
                                    applicationContext
                                )
                            runOnUiThread { res.success(status) }
                        }.start()
                    }
                }
            }
            // F24: news cache returns at once; the RSS
            // refresh runs in parallel with the other
            // sections and merges over it. A failed fetch
            // returns the same cache, never an empty card.
            "getNowBriefNews" -> {
                val language =
                    call.argument<String>("language")
                Thread {
                    val data = NowBriefNews.statusMap(
                        applicationContext, language
                    )
                    runOnUiThread { res.success(data) }
                }.start()
            }
            "refreshNowBriefNews" -> {
                val language =
                    call.argument<String>("language")
                val force =
                    call.argument<Boolean>("force") == true
                if (!force && !NowBriefNews.isStale(
                        applicationContext, language
                    )
                ) {
                    res.success(
                        NowBriefNews.statusMap(
                            applicationContext, language
                        )
                    )
                } else {
                    NowBriefNews.fetch(
                        applicationContext, language
                    ) {
                        runOnUiThread {
                            res.success(
                                NowBriefNews.statusMap(
                                    applicationContext, language
                                )
                            )
                        }
                    }
                }
            }
            "setNowBriefNewsTopics" -> {
                val topics =
                    call.argument<List<String>>("topics")
                        ?: emptyList()
                NowBriefNews.setSelectedTopics(
                    applicationContext, topics
                )
                runCatching {
                    NowBriefWidget.updateAll(applicationContext)
                }
                res.success(true)
            }
            "recordNowBriefNewsSignal" -> {
                NowBriefNews.recordSignal(
                    applicationContext,
                    call.argument<String>("link") ?: "",
                    call.argument<List<String>>("topics")
                        ?: emptyList(),
                    call.argument<String>("action") ?: "open"
                )
                res.success(true)
            }
            "openNowBriefNewsLink" -> {
                res.success(
                    NowBriefNews.openLink(
                        applicationContext,
                        call.argument<String>("url") ?: ""
                    )
                )
            }
            "setNowBriefMusicPlatform" -> {
                Thread {
                    val music =
                        NowBriefMusic.setPreferredPackage(
                            applicationContext,
                            call.argument<String>(
                                "packageName"
                            ) ?: ""
                        )
                    runOnUiThread { res.success(music) }
                }.start()
            }
            "openNowBriefMusicApp" -> {
                res.success(
                    NowBriefMusic.openApp(
                        applicationContext,
                        call.argument<String>("packageName") ?: ""
                    )
                )
            }
            // F27: Energy Score via the official Samsung
            // Health Data SDK (optional AAR, reflection
            // bridge in NowBriefEnergy). Cached status
            // paints first; refresh asks consent only
            // through this Open-Now-Brief path.
            "getNowBriefEnergy" -> {
                Thread {
                    val status = NowBriefEnergy.statusMap(
                        applicationContext
                    )
                    runOnUiThread { res.success(status) }
                }.start()
            }
            "refreshNowBriefEnergy" -> {
                NowBriefEnergy.refresh(
                    this,
                    requestPermission = call.argument<Boolean>(
                        "requestPermission"
                    ) ?: false,
                    force = call.argument<Boolean>("force")
                        ?: false
                ) { data ->
                    runOnUiThread { res.success(data) }
                }
            }
            "preloadNowBriefEnergyVideo" -> {
                // F62: background decode of the mascot
                // video cache file ahead of view creation.
                EnergyVideoPreload.preload(
                    applicationContext,
                    call.argument<String>("level") ?: "attention"
                )
                res.success(true)
            }
            "getNowBriefEnergyIcon" -> {
                Thread {
                    val bytes = NowBriefEnergy.iconPng(
                        applicationContext,
                        call.argument<String>("level") ?: "good"
                    )
                    runOnUiThread { res.success(bytes) }
                }.start()
            }
            "getNowBriefHealth" -> {
                Thread {
                    val status = NowBriefHealth.statusMap(
                        applicationContext
                    )
                    runOnUiThread { res.success(status) }
                }.start()
            }
            "openSamsungHealth" -> {
                res.success(
                    NowBriefEnergy.openSamsungHealth(
                        applicationContext
                    )
                )
            }
            "openNowBriefUsageAccess" -> {
                // F19: Usage Access lives in system settings;
                // the wellbeing card tap lands here. Returning
                // to the Brief page refreshes via the live
                // stream, so the card fills in by itself.
                val opened = runCatching {
                    startActivity(
                        Intent(
                            Settings.ACTION_USAGE_ACCESS_SETTINGS
                        )
                    )
                    true
                }.getOrDefault(false)
                res.success(opened)
            }
            "markNowBriefOpened" -> {
                NowBriefCapsule.markOpened(applicationContext)
                res.success(true)
            }
            "reshowNowBriefPill" -> {
                NowBriefCapsule.reshow(applicationContext)
                res.success(true)
            }
            // Feature F5: ONE permission entry point, embedded
            // in opening Now Brief (Cường: no separate weather
            // row; future Brief permissions plug in here).
            "requestNowBriefPermissions" -> {
                requestNowBriefPermissions(
                    res,
                    forceFine =
                        call.argument<Boolean>("forceFine") ==
                            true
                )
            }

            "getOtpDetectionEnabled" -> res.success(prefs.getOtpDetectionEnabled())
            "setOtpDetectionEnabled" -> {
                prefs.setOtpDetectionEnabled(call.argument<Boolean>("value") ?: true)
                res.success(true)
            }

            "getOtpAutoCopyEnabled" -> res.success(prefs.getOtpAutoCopyEnabled())
            "setOtpAutoCopyEnabled" -> {
                prefs.setOtpAutoCopyEnabled(call.argument<Boolean>("value") ?: false)
                res.success(true)
            }

            "getOtpPackageRules" -> res.success(prefs.getOtpPackageRulesRaw())
            "setOtpPackageRules" -> {
                prefs.setOtpPackageRulesRaw(call.argument<String>("value"))
                res.success(true)
            }

            "getOtpPackageMode" -> res.success(prefs.getOtpPackageMode())
            "setOtpPackageMode" -> {
                prefs.setOtpPackageMode(call.argument<String>("value"))
                res.success(true)
            }

            "isBatteryOptimizationExempt" -> res.success(
                KeepAliveForegroundService.isBatteryOptimizationExempt(applicationContext)
            )
            "requestBatteryOptimizationExemption" -> {
                val intent = KeepAliveForegroundService
                    .buildBatteryOptimizationExemptionIntent(applicationContext)
                if (intent != null) {
                    try {
                        startActivity(intent)
                        res.success(true)
                    } catch (e: ActivityNotFoundException) {
                        Log.e(TAG, "Cannot open battery optimization settings", e)
                        res.success(false)
                    }
                } else {
                    // Already exempt or intent not available
                    res.success(false)
                }
            }

            "getListenerWatchdogStatus" -> {
                val alive = LiveUpdateNotificationListenerService.isListenerAlive(30_000L)
                val lastHeartbeat = LiveUpdateNotificationListenerService.lastHeartbeatMs
                val map = HashMap<String, Any>()
                map["alive"] = alive
                map["lastHeartbeatMs"] = lastHeartbeat
                map["batteryOptimizationExempt"] =
                    KeepAliveForegroundService.isBatteryOptimizationExempt(applicationContext)
                res.success(map)
            }

            else -> res.notImplemented()
        }
    }

    private fun loadBundledParserDictionaryJson(): String? {
        return try {
            assets.open("liveupdate_dictionary.json")
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
        } catch (error: Throwable) {
            Log.e(TAG, "Failed to read bundled parser dictionary asset", error)
            null
        }
    }

    private fun isValidJsonObject(raw: String): Boolean {
        return runCatching { JSONObject(raw) }.isSuccess
    }

    private fun saveJsonToDownloads(
        raw: String,
        filePrefix: String,
        extension: String = "json",
        mimeType: String = "application/json"
    ): String? {
        val resolver = contentResolver
        val normalizedExtension = extension.trim().trimStart('.').ifBlank { "json" }
        val fileName = "${filePrefix}_${System.currentTimeMillis()}.$normalizedExtension"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }

        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null

        return try {
            resolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8).use { writer ->
                if (writer == null) {
                    throw IllegalStateException("Unable to open output stream for $uri")
                }
                writer.write(raw)
                writer.flush()
            }

            val publishValues = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            resolver.update(uri, publishValues, null, null)
            uri.toString()
        } catch (error: Throwable) {
            Log.e(TAG, "Failed to save JSON to Downloads for $filePrefix", error)
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }

    private fun afterSettingsBackupImported(prefs: ConverterPrefs) {
        GalaxyBudsSimulator.load(applicationContext)
        LiveUpdateNotificationListenerService
            .requestExternalDevicesRecovery(
                applicationContext, "settings-backup-imported"
            )
        LiveUpdateNotifier.refreshWearOsBridging(applicationContext)
        AppPresentationOverridesLoader.invalidate()
        LiveParserDictionaryLoader.invalidate()
        conversionLogExecutor.execute { ConversionLogStore.trimToPrefs(applicationContext, prefs) }
        LiveUpdateNotifier.ensureChannel(applicationContext)
        applyConverterEnabled(prefs, prefs.getConverterEnabled())
        syncFlashlightService(prefs)
        syncWeatherMirrors(prefs, enabled = prefs.getSmartWeatherEnabled())
        syncNotificationCapsule(prefs)
        syncChargingInfo(prefs)
        LiveBridgeTileService.requestStateSync(applicationContext)
    }

    private fun syncKeepAliveForegroundService(prefs: ConverterPrefs) {
        val shouldRun =
            prefs.getConverterEnabled() &&
                    prefs.getKeepAliveForegroundEnabled() &&
                    isNotificationListenerEnabled() &&
                    !DeviceBlocker.isBlockedDevice()
        if (shouldRun) {
            KeepAliveForegroundService.start(applicationContext)
        } else {
            KeepAliveForegroundService.stop(applicationContext)
        }
    }

    // Upstream v2.2 call sites use this name; the fork's implementation
    // (flat NetworkSpeedForegroundService + DeviceBlocker) lives below.
    private fun syncNetworkSpeedForegroundService(prefs: ConverterPrefs) {
        syncNetworkSpeedService(prefs)
    }

    private fun syncNetworkSpeedService(prefs: ConverterPrefs) {
        if (prefs.getNetworkSpeedEnabled() && !DeviceBlocker.isBlockedDevice()) {
            NetworkSpeedForegroundService.sync(applicationContext)
        } else {
            NetworkSpeedForegroundService.stop(applicationContext)
        }
    }

    private fun syncFlashlightService(prefs: ConverterPrefs) {
        if (prefs.getSmartFlashlightEnabled()) {
            requestNotificationListenerRebind()
            LiveUpdateNotificationListenerService.requestFlashlightSnapshotSync()
        } else {
            FlashlightForegroundService.stop(applicationContext)
            LiveUpdateNotificationListenerService.requestFlashlightSnapshotSync()
        }
    }

    private fun syncWeatherMirrors(prefs: ConverterPrefs, enabled: Boolean) {
        if (enabled && prefs.getConverterEnabled() && !DeviceBlocker.isBlockedDevice()) {
            val refreshed = LiveUpdateNotifier.refreshWeatherMirrors(applicationContext, prefs)
            LiveUpdateNotificationListenerService.requestSnapshotSync()
            if (refreshed == 0) {
                requestNotificationListenerRebind()
            }
        } else {
            LiveUpdateNotifier.cancelWeatherMirrors(applicationContext)
        }
    }

    private fun syncNotificationCapsule(prefs: ConverterPrefs) {
        if (
            prefs.getSmartNotificationCapsuleEnabled() &&
            prefs.getConverterEnabled() &&
            !DeviceBlocker.isBlockedDevice()
        ) {
            LiveUpdateNotificationListenerService.requestSnapshotSync()
            requestNotificationListenerRebind()
        } else {
            LiveUpdateNotifier.cancelNotificationCapsule(applicationContext)
        }
    }

    private fun syncChargingInfo(prefs: ConverterPrefs) {
        if (
            prefs.getSmartChargingInfoEnabled() &&
            prefs.getConverterEnabled() &&
            !DeviceBlocker.isBlockedDevice()
        ) {
            LiveUpdateNotifier.refreshChargingInfo(applicationContext, prefs)
            LiveUpdateNotificationListenerService.requestChargingInfoSync()
            requestNotificationListenerRebind()
        } else {
            LiveUpdateNotifier.cancelChargingInfo(applicationContext)
            LiveUpdateNotificationListenerService.requestChargingInfoSync()
        }
    }

    private fun initializeKeepAliveDefaultIfNeeded(prefs: ConverterPrefs) {
        if (prefs.hasKeepAliveForegroundPreference()) {
            return
        }
        if (isLikelyChineseDevice()) {
            prefs.setKeepAliveForegroundEnabled(true)
        }
    }

    private fun applyConverterEnabled(prefs: ConverterPrefs, value: Boolean) {
        val effectiveValue = value && !DeviceBlocker.isBlockedDevice()
        prefs.setConverterEnabled(effectiveValue)
        if (!effectiveValue) {
            LiveUpdateNotifier.cancelAllMirrored(applicationContext)
        } else {
            requestNotificationListenerRebind()
        }
        syncKeepAliveForegroundService(prefs)
        syncNetworkSpeedService(prefs)
        syncNotificationCapsule(prefs)
        syncChargingInfo(prefs)
        LiveBridgeTileService.requestStateSync(applicationContext)
    }

    private fun clearDynamicLauncherShortcuts() {
        runCatching { ShortcutManagerCompat.removeAllDynamicShortcuts(applicationContext) }
    }

    private fun getAppVersionName(): String {
        return try {
            val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(packageName, 0)
            }
            packageInfo.versionName?.trim().orEmpty()
        } catch (error: Throwable) {
            Log.e(TAG, "Failed to resolve app version", error)
            ""
        }
    }

    private fun showUpdateAvailableNotification(version: String, releaseUrl: String): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !isNotificationPermissionGranted()) {
            return false
        }

        val manager = NotificationManagerCompat.from(applicationContext)
        if (!manager.areNotificationsEnabled()) {
            return false
        }

        ensureUpdateNotificationChannel()

        val normalizedReleaseUrl = releaseUrl.ifBlank { DEFAULT_RELEASES_URL }
        val openReleaseIntent = Intent(Intent.ACTION_VIEW, Uri.parse(normalizedReleaseUrl)).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            UPDATE_NOTIFICATION_ID,
            openReleaseIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = NativeAppStrings.text(this, "LiveBridge update available", "Доступно обновление LiveBridge", "Actualización de LiveBridge disponible", "LiveBridge-Update verfügbar")
        val content = NativeAppStrings.text(this, "New version: $version", "Новая версия: $version", "Nueva versión: $version", "Neue Version: $version")

        val notification = NotificationCompat.Builder(applicationContext, UPDATE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_liveupdate)
            .setContentTitle(title)
            .setContentText(content)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        manager.notify(UPDATE_NOTIFICATION_ID, notification)
        return true
    }

    private fun ensureUpdateNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return
        }

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val name = NativeAppStrings.text(this, "LiveBridge Updates", "Обновления LiveBridge", "Actualizaciones de LiveBridge", "LiveBridge-Updates")
        val description = NativeAppStrings.text(this, "LiveBridge app update notifications", "Уведомления об обновлениях LiveBridge", "Notificaciones de actualizaciones de LiveBridge", "Benachrichtigungen über LiveBridge-Updates")
        val existing = manager.getNotificationChannel(UPDATE_CHANNEL_ID)
        if (existing != null && existing.name == name && existing.description == description) return
        val channel = existing ?: NotificationChannel(UPDATE_CHANNEL_ID, name, NotificationManager.IMPORTANCE_HIGH).apply {
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        channel.name = name
        channel.description = description
        manager.createNotificationChannel(channel)
    }

    private fun isLikelyChineseDevice(): Boolean {
        val manufacturer = (Build.MANUFACTURER ?: "").lowercase(Locale.ROOT)
        val brand = (Build.BRAND ?: "").lowercase(Locale.ROOT)
        val fingerprint = (Build.FINGERPRINT ?: "").lowercase(Locale.ROOT)
        val display = (Build.DISPLAY ?: "").lowercase(Locale.ROOT)
        val product = (Build.PRODUCT ?: "").lowercase(Locale.ROOT)
        val combined = "$manufacturer $brand $fingerprint $display $product"

        if (CHINESE_DEVICE_MARKERS.any(combined::contains)) {
            return true
        }
        return CHINESE_ROM_MARKERS.any(combined::contains)
    }

    private fun isNotificationListenerEnabled(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            ?: return false
        val service = ComponentName(this, LiveUpdateNotificationListenerService::class.java)

        return enabled.split(":")
            .mapNotNull(ComponentName::unflattenFromString)
            .any { it == service }
    }

    private fun requestNotificationListenerRebind(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            return false
        }
        if (!isNotificationListenerEnabled()) {
            return false
        }

        return try {
            NotificationListenerService.requestRebind(
                ComponentName(this, LiveUpdateNotificationListenerService::class.java)
            )
            true
        } catch (error: Throwable) {
            Log.e(TAG, "Failed to request listener rebind", error)
            false
        }
    }

    private fun isNotificationPermissionGranted(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return true
        }

        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Feature F5 single permission-flow entry for Now Brief.
     * Called when Brief opens; proceeds regardless of the
     * answer. Granted -> fetch weather. Permanently denied
     * -> return at once, never nag. Future Brief permissions
     * are added to this flow, not new settings rows.
     */
    private fun requestNowBriefPermissions(
        res: MethodChannel.Result,
        forceFine: Boolean = false
    ) {
        if (NowBriefWeather.hasFinePermission(applicationContext) ||
            (!forceFine &&
                NowBriefWeather.hasPermission(applicationContext) &&
                !NowBriefWeather.needsFineUpgrade(applicationContext))
        ) {
            // F16: cached weather at once; the page then
            // refreshes on refreshNowBriefWeather without
            // blocking render or the other cards.
            // F26: coarse-only users fall through once for
            // the fine upgrade so the ward can resolve.
            Thread {
                val status = NowBriefWeather.statusMap(
                    applicationContext
                )
                runOnUiThread { res.success(status) }
            }.start()
            return
        }
        if (!NowBriefWeather.hasPermission(applicationContext) &&
            NowBriefWeather.isPermanentlyDenied(applicationContext)
        ) {
            Thread {
                val status = NowBriefWeather.statusMap(
                    applicationContext
                )
                runOnUiThread { res.success(status) }
            }.start()
            return
        }
        if (weatherLocationResult != null) {
            res.error(
                "permission_in_progress",
                "Weather location request is already in progress",
                null
            )
            return
        }
        weatherLocationResult = res
        ActivityCompat.requestPermissions(
            this,
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ),
            REQUEST_WEATHER_LOCATION
        )
    }

    /**
     * F62 amendment: a runtime permission is grantable by
     * dialog only when it is missing and either was never
     * asked or Android still allows rationale (not
     * permanently denied). Asked-state is remembered so
     * 'Mở Now Brief' never spams a permanently denied
     * permission on every open. A permission permanently
     * denied before this tracking existed gets one
     * immediate no-dialog system answer, then is marked.
     */
    private fun permissionGrantableByDialog(
        permissions: Array<String>
    ): Boolean {
        val prefs = getSharedPreferences(
            "livebridge_permission_asked",
            Context.MODE_PRIVATE
        )
        return permissions.any { permission ->
            ContextCompat.checkSelfPermission(
                this,
                permission
            ) != PackageManager.PERMISSION_GRANTED &&
                (!prefs.getBoolean(permission, false) ||
                    ActivityCompat
                        .shouldShowRequestPermissionRationale(
                            this,
                            permission
                        ))
        }
    }

    private fun markPermissionsAsked(
        permissions: Array<String>
    ) {
        val editor = getSharedPreferences(
            "livebridge_permission_asked",
            Context.MODE_PRIVATE
        ).edit()
        permissions.forEach { editor.putBoolean(it, true) }
        editor.apply()
    }

    private fun requestNotificationPermission(res: MethodChannel.Result) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || isNotificationPermissionGranted()) {
            res.success(true)
            return
        }

        if (notificationPermissionResult != null) {
            res.error(
                "permission_in_progress",
                "Notification permission request is already in progress",
                null
            )
            return
        }
        val permissions =
            arrayOf(Manifest.permission.POST_NOTIFICATIONS)
        if (!permissionGrantableByDialog(permissions)) {
            res.success(false)
            return
        }
        markPermissionsAsked(permissions)
        notificationPermissionResult = res
        ActivityCompat.requestPermissions(
            this,
            permissions,
            REQUEST_POST_NOTIFICATIONS
        )
    }

    private fun isBluetoothConnectPermissionGranted(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return true
        }
        // Round 184: BLUETOOTH_SCAN (passive Buds advertisement
        // listening) must be granted too; checking CONNECT alone
        // short-circuited the request and scan never started.
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.BLUETOOTH_CONNECT
        ) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED
    }

    // The connected-devices capsule (tier 1) reads device names and
    // connection state from the Bluetooth stack, which Android 12+
    // gates behind this runtime permission. Requested from the
    // Network & connections screen when the external-devices
    // toggle is switched on.
    private fun requestBluetoothConnectPermission(res: MethodChannel.Result) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || isBluetoothConnectPermissionGranted()) {
            res.success(true)
            return
        }
        if (bluetoothConnectPermissionResult != null) {
            res.error(
                "permission_in_progress",
                "Bluetooth connect permission request is already in progress",
                null
            )
            return
        }
        val permissions = arrayOf(
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN
        )
        if (!permissionGrantableByDialog(permissions)) {
            res.success(false)
            return
        }
        markPermissionsAsked(permissions)
        bluetoothConnectPermissionResult = res
        ActivityCompat.requestPermissions(
            this,
            permissions,
            REQUEST_BLUETOOTH_CONNECT
        )
    }

    private fun promotionSettingsIntent() =
        Intent("android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS").apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        }

    private fun getPromotedNotificationAccess(): Map<String, Any> {
        val settingsAvailable = runCatching {
            promotionSettingsIntent().resolveActivity(packageManager) != null
        }.getOrDefault(false)
        var apiAvailable = false
        val status = if (Build.VERSION.SDK_INT < 36) "unavailable" else {
            try {
                val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val method = manager.javaClass.getMethod("canPostPromotedNotifications")
                apiAvailable = true
                PromotedAccessPolicy.status(apiAvailable,
                    method.invoke(manager) as? Boolean, settingsAvailable)
            } catch (_: NoSuchMethodException) {
                "unavailable"
            } catch (_: Exception) {
                "unknown"
            }
        }
        return mapOf("status" to status, "apiAvailable" to apiAvailable,
            "settingsAvailable" to settingsAvailable)
    }

    private fun canPostPromotedNotifications(): Boolean =
        getPromotedNotificationAccess()["status"] == "granted"

    private fun openNotificationListenerSettings(): Boolean {
        if (launchSettingsIntent(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))) {
            return true
        }

        return launchSettingsIntent(appDetailsIntent())
    }

    private fun openAppNotificationSettings(): Boolean {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        }

        if (launchSettingsIntent(intent)) {
            return true
        }

        return launchSettingsIntent(appDetailsIntent())
    }

    private fun openBatterySettings(): Boolean {
        // Round 114: Samsung's per-app Battery setting
        // (Unrestricted / Optimized / Restricted) — the
        // "Quyền sử dụng Pin không hạn chế" step that keeps
        // the system from closing LiveBridge. The entry opens
        // the app-details page, where the user picks Battery >
        // Unrestricted; Samsung does not expose this setting's
        // state to apps, so the permissions screen shows no
        // granted badge.
        // Round 116 tried a direct deep link to the
        // PowerBackgroundUsageDetail fragment inside
        // com.android.settings/.SubSettings, but SubSettings
        // is not exported to third-party apps, so the launch
        // always fell back here (confirmed on the owner's J7).
        // A third-party app cannot open the per-app Battery
        // page directly; the app-details page (Battery one tap
        // away) is the deepest reachable page. The direct code
        // was removed in round 117 for that reason.
        return launchSettingsIntent(appDetailsIntent())
    }

    private fun requestDozeExemption(): String {
        // Round 120: supplementary to Samsung's Unrestricted
        // setting — the AOSP Doze exemption dialog. Returns
        // "granted" when already exempt (no dialog shown),
        // "requested" when the system dialog was launched, and
        // "failed" when it could not be launched. Note this
        // does NOT replace Samsung's Unrestricted: Samsung can
        // still sleep the app even when Doze is exempted.
        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return "failed"
        if (powerManager.isIgnoringBatteryOptimizations(packageName)) {
            return "granted"
        }
        return try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
            "requested"
        } catch (e: ActivityNotFoundException) {
            "failed"
        } catch (e: SecurityException) {
            "failed"
        }
    }

    private fun isDozeExempt(): Boolean {
        // Round 126: PowerManager check used by the permissions
        // screen to confirm a Doze grant after the user returns
        // from the system dialog.
        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return false
        return powerManager.isIgnoringBatteryOptimizations(packageName)
    }

    private fun openPromotedNotificationSettings(): Boolean {
        val intent = promotionSettingsIntent()

        if (launchSettingsIntent(intent)) {
            return true
        }

        return openAppNotificationSettings()
    }

    private fun appDetailsIntent(): Intent {
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
        }
    }

    private fun loadInstalledAppsAsync(
        forceRefresh: Boolean,
        res: MethodChannel.Result
    ) {
        appsLoaderExecutor.execute {
            try {
                val apps = InstalledAppsRepository.loadInstalledApps(
                    context = applicationContext,
                    selfPackageName = packageName,
                    forceRefresh = forceRefresh
                )
                runOnUiThread {
                    res.success(apps)
                }
            } catch (error: Throwable) {
                Log.e(TAG, "Failed to load installed apps", error)
                runOnUiThread {
                    res.error(
                        "installed_apps_failed",
                        "Failed to load installed apps",
                        error.message
                    )
                }
            }
        }
    }

    private fun loadConversionLogEntriesPageAsync(call: MethodCall, res: MethodChannel.Result) {
        val offset = call.argument<Number>("offset")?.toInt() ?: 0
        val limit = call.argument<Number>("limit")?.toInt() ?: 10

        conversionLogExecutor.execute {
            try {
                val page = ConversionLogStore.getEntriesPageRaw(
                    context = applicationContext,
                    offset = offset,
                    limit = limit
                )
                runOnUiThread {
                    res.success(page)
                }
            } catch (error: Throwable) {
                Log.e(TAG, "Failed to load conversion log page", error)
                runOnUiThread {
                    res.error(
                        "conversion_log_page_failed",
                        "Failed to load conversion log page",
                        error.message
                    )
                }
            }
        }
    }

    private fun getDeviceInfo(): Map<String, String> {
        val mn = DeviceProps.marketName()
        return mapOf(
            "manufacturer" to (Build.MANUFACTURER ?: ""),
            "brand" to (Build.BRAND ?: ""),
            "model" to mn,
            "marketName" to mn,
            "rawModel" to (Build.MODEL ?: ""),
            "product" to (Build.PRODUCT ?: ""),
            "device" to (Build.DEVICE ?: ""),
            "board" to (Build.BOARD ?: ""),
            "hardware" to (Build.HARDWARE ?: ""),
            "bootloader" to (Build.BOOTLOADER ?: ""),
            "host" to (Build.HOST ?: ""),
            "id" to (Build.ID ?: ""),
            "tags" to (Build.TAGS ?: ""),
            "type" to (Build.TYPE ?: ""),
            "user" to (Build.USER ?: ""),
            "fingerprint" to (Build.FINGERPRINT ?: ""),
            "display" to (Build.DISPLAY ?: "")
        )
    }

    private fun launchSettingsIntent(intent: Intent): Boolean {
        return try {
            if (intent.resolveActivity(packageManager) == null) {
                false
            } else {
                startActivity(intent)
                true
            }
        } catch (_: ActivityNotFoundException) {
            false
        } catch (error: SecurityException) {
            Log.e(TAG, "Unable to open settings with intent: ${intent.action}", error)
            false
        }
    }

    companion object {
        const val ACTION_OPEN_GALAXY_BUDS =
            "com.kakao.taxi.action.OPEN_GALAXY_BUDS"
        const val EXTRA_DESTINATION = "livebridge_destination"
        const val DESTINATION_GALAXY_BUDS = "galaxy_buds"
        const val DESTINATION_NOW_BRIEF = "now_brief"
        // F69: widget taps are distinguished from capsule
        // taps so Dart can replay the entrance animation
        // when the Brief route is already in the stack
        // (popUntil would otherwise reuse completed
        // reveal state and skip the animation entirely).
        const val DESTINATION_NOW_BRIEF_WIDGET =
            "now_brief_widget"
        private const val METHOD_CHANNEL = "livebridge/platform"
        private const val REQUEST_POST_NOTIFICATIONS = 2406
        private const val REQUEST_BLUETOOTH_CONNECT = 2407
        private const val REQUEST_WEATHER_LOCATION = 2408
        private const val TAG = "MainActivity"
        private const val UPDATE_CHANNEL_ID = "livebridge_update_checks"
        private const val UPDATE_NOTIFICATION_ID = 32001
        private const val DEFAULT_RELEASES_URL = "https://appsfolder.github.io/livebridge/"

        private val appsLoaderExecutor = Executors.newSingleThreadExecutor()
        private val conversionLogExecutor = Executors.newSingleThreadExecutor()
        private val CHINESE_DEVICE_MARKERS = setOf(
            "xiaomi",
            "redmi",
            "poco",
            "realme",
            "oppo",
            "oneplus",
            "vivo",
            "iqoo",
            "huawei",
            "honor",
            "zte",
            "nubia",
            "meizu",
            "lenovo"
        )
        private val CHINESE_ROM_MARKERS = setOf(
            "miui",
            "hyperos",
            "coloros",
            "originos",
            "funtouch",
            "harmony",
            "emui"
        )
    }
}
