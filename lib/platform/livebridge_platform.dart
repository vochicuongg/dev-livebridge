import 'dart:typed_data';
import 'package:flutter/services.dart';
import '../models/app_models.dart';
import '../models/promoted_notification_access.dart';

/// One connected device shown in the per-device Now Bar toggle
/// list (round 157). [key] is the stable capsule key the native
/// side stores the toggle under.
class NowBarDevice {
  const NowBarDevice({
    required this.key,
    required this.name,
    required this.kind,
    required this.batteryLevel,
    required this.enabled,
    this.themeColorArgb,
    this.deviceThemeColorArgb,
    this.themeColorIsUserChoice = false,
  });

  final String key;
  final String? name;
  final String kind;
  final int? batteryLevel;
  final bool enabled;
  // Round 547: effective Watch Now Bar theme colour.
  final int? themeColorArgb;
  // Round 572: automatic device colour, kept separate so
  // the picker preview stays truthful under a custom colour.
  final int? deviceThemeColorArgb;
  final bool themeColorIsUserChoice;

  NowBarDevice copyWith({
    bool? enabled,
    int? themeColorArgb,
    int? deviceThemeColorArgb,
    bool? themeColorIsUserChoice,
  }) {
    return NowBarDevice(
      key: key,
      name: name,
      kind: kind,
      batteryLevel: batteryLevel,
      enabled: enabled ?? this.enabled,
      themeColorArgb: themeColorArgb ?? this.themeColorArgb,
      deviceThemeColorArgb:
          deviceThemeColorArgb ?? this.deviceThemeColorArgb,
      themeColorIsUserChoice:
          themeColorIsUserChoice ?? this.themeColorIsUserChoice,
    );
  }
}

/// Round 278: LiveBridge EQ state from the persistent Buds SPP
/// session. [bands] is what the buds reported on the last
/// CUSTOM_EQUALIZE_RECV read; null until a read succeeds.
class BudsEqState {
  const BudsEqState({
    required this.supported,
    required this.connected,
    required this.bands,
    required this.presetBands,
    required this.savedBands,
    required this.preset,
    required this.enabled,
    required this.ownership,
    required this.confirmed,
    required this.error,
    required this.deviceName,
  });

  final bool supported;
  final bool connected;
  final List<int>? bands;
  final List<List<int>> presetBands;
  final List<int>? savedBands;
  final int? preset;
  final bool enabled;
  final bool ownership;
  final bool confirmed;
  final String? error;
  final String? deviceName;

  static BudsEqState fromMap(Map<dynamic, dynamic>? map) {
    List<int>? bandsOf(Object? value) => value is List
        ? value.whereType<num>().map((num v) => v.toInt()).toList()
        : null;
    final Map<dynamic, dynamic> m = map ?? const <dynamic, dynamic>{};
    return BudsEqState(
      supported: m['supported'] as bool? ?? false,
      connected: m['connected'] as bool? ?? false,
      bands: bandsOf(m['bands']),
      presetBands: m['presetBands'] is List
          ? (m['presetBands'] as List)
                .map((Object? row) => bandsOf(row) ?? const <int>[])
                .toList()
          : const <List<int>>[],
      savedBands: bandsOf(m['savedBands']),
      preset: (m['preset'] as num?)?.toInt(),
      enabled: m['enabled'] as bool? ?? true,
      ownership: m['ownership'] as bool? ?? false,
      confirmed: m['confirmed'] as bool? ?? false,
      error: m['error'] as String?,
      deviceName: m['deviceName'] as String?,
    );
  }
}

/// Round 286: Galaxy Buds home state. [features] is the native
/// model capability catalog; the home UI shows only listed
/// features, so unsupported entries never appear.
class BudsHomeState {
  const BudsHomeState({
    required this.connected,
    required this.deviceName,
    required this.model,
    required this.modelName,
    this.colorName,
    this.manualCode,
    this.touchProfile,
    this.eqPresetCount = 0,
    required this.batteryLeft,
    required this.batteryRight,
    required this.batteryCase,
    required this.chargingLeft,
    required this.chargingRight,
    required this.chargingCase,
    this.etaLeftMinutes,
    this.etaRightMinutes,
    this.etaCaseMinutes,
    this.etaLearningLeftDay,
    this.etaLearningRightDay,
    this.etaLearningCaseDay,
    this.connectedLeft = false,
    this.connectedRight = false,
    this.connectedCase = false,
    this.wearingLeft = false,
    this.wearingRight = false,
    this.inCaseLeft = false,
    this.inCaseRight = false,
    this.sessionConnected = false,
    required this.reportsCaseBattery,
    required this.noiseMode,
    required this.noiseModes,
    this.noisePendingMode,
    this.noisePendingFromMode,
    this.noisePendingProgress = 0,
    this.noisePendingArriving = false,
    this.noisePendingGeneration = 0,
    this.noiseCooldownMs = 0,
    this.noiseTapAccepted = false,
    required this.features,
    this.touchLocked = false,
    this.touchHoldLeft = 2,
    this.touchHoldRight = 2,
    this.mediaControls = true,
    this.callPinch = true,
    this.callPinchHold = true,
    this.spotifyAvailable = false,
    this.mindfulnessAvailable = false,
    this.interpreterAvailable = false,
    this.inEarDetection = true,
    this.gamingMode = false,
    this.voiceDetect = false,
    this.voiceDetectDuration = 1,
    this.adaptiveEq = false,
    this.soundBalance = 16,
    this.oneEarNoise = false,
    this.voiceBoost = false,
    this.loudnessNormalization = false,
    this.voiceBoostAvailable = false,
    this.seamlessConnection = false,
    this.fitResultLeft = -1,
    this.fitResultRight = -1,
    this.fitResultAtMs = 0,
    this.findRinging = false,
    this.findMuteLeft = false,
    this.findMuteRight = false,
    this.bladeLightStyle = 1,
    this.bladeLightsOn = null,
    this.hearingAmbient = false,
    this.hearingLeft = 2,
    this.hearingRight = 2,
    this.hearingBoost = false,
    this.hearingNoiseReduction = 7,
    this.spatialAudio = false,
    this.headTracking = false,
    this.spatialSupported = false,
    this.gyroBiasPresent = null,
    this.neckStretch = false,
    this.neckInterval = 20,
    this.neckCalibrated = false,
    this.bixbyWakeUp = false,
    this.bixbySupported = false,
    this.bixbyLanguage = 0,
    this.bixbyKeyword = 0,
    this.hotCommand = false,
    this.hotCommandLanguage = 0,
    this.voiceNotifications = false,
    this.voiceNotiIgnoreScreen = false,
    this.callActive = false,
    this.featureCommandSent = true,
    this.simulatorEnabled = false,
    this.simulatorModel,
    this.simulatorColor,
    this.simulatorModels = const <Map<String, Object?>>[],
  });

  final bool connected;
  final String? deviceName;
  final String? model;
  final String? modelName;
  final String? colorName;
  final String? manualCode;
  final String? touchProfile;
  final int eqPresetCount;
  final int? batteryLeft;
  final int? batteryRight;
  final int? batteryCase;
  final bool chargingLeft;
  final bool chargingRight;
  final bool chargingCase;
  // Round 342: estimated battery minutes from native (time
  // left / to full; case = extra listening), same numbers
  // as Now Bar. Null = no honest estimate yet.
  final int? etaLeftMinutes;
  final int? etaRightMinutes;
  final int? etaCaseMinutes;
  // Round 350: day of the 7-day ETA learning window while
  // it runs (numeric ETA above stays null); null = ready.
  final int? etaLearningLeftDay;
  final int? etaLearningRightDay;
  final int? etaLearningCaseDay;
  final bool connectedLeft;
  final bool connectedRight;
  final bool connectedCase;
  final bool wearingLeft;
  final bool wearingRight;
  final bool inCaseLeft;
  final bool inCaseRight;
  final bool sessionConnected;
  final bool reportsCaseBattery;
  final String? noiseMode;
  final List<String> noiseModes;
  // Round 314: in-flight switch + shared 1s cooldown, so the
  // Galaxy Buds home slider slides/rests exactly like Now Bar
  // whichever surface started the switch. noiseTapAccepted is
  // only true on the setBudsNoiseMode reply for an accepted tap.
  final String? noisePendingMode;
  final String? noisePendingFromMode;
  final double noisePendingProgress;
  // Round 380: true from real Buds confirmation until the
  // arrival leg completes; home starts its arrival tween
  // once on this edge instead of restarting per frame.
  final bool noisePendingArriving;
  final int noisePendingGeneration;
  final int noiseCooldownMs;
  final bool noiseTapAccepted;
  final Set<String> features;
  final bool touchLocked;
  final int touchHoldLeft;
  final int touchHoldRight;
  final bool mediaControls;
  final bool callPinch;
  final bool callPinchHold;
  final bool spotifyAvailable;
  final bool mindfulnessAvailable;
  final bool interpreterAvailable;
  final bool inEarDetection;
  final bool gamingMode;
  final bool voiceDetect;
  final int voiceDetectDuration;
  final bool adaptiveEq;
  final int soundBalance;
  final bool oneEarNoise;
  final bool voiceBoost;
  final bool loudnessNormalization;
  final bool voiceBoostAvailable;
  final bool seamlessConnection;
  // Round 296 contract with Kotlin BudsHomeState map:
  // fit result per ear, -1 = none yet, 0 = poor, 1 = good,
  // 2 = too noisy; fitResultAtMs stamps each new result so
  // the UI can tell a fresh result from a stale one.
  final int fitResultLeft;
  final int fitResultRight;
  final int fitResultAtMs;
  final bool findRinging;
  final bool findMuteLeft;
  final bool findMuteRight;
  final int bladeLightStyle;
  final bool? bladeLightsOn;
  final bool hearingAmbient;
  final int hearingLeft;
  final int hearingRight;
  final bool hearingBoost;
  final int hearingNoiseReduction;
  final bool spatialAudio;
  final bool headTracking;
  final bool spatialSupported;
  final bool? gyroBiasPresent;
  final bool neckStretch;
  final int neckInterval;
  final bool neckCalibrated;
  final bool bixbyWakeUp;
  final bool bixbySupported;
  final int bixbyLanguage;
  final int bixbyKeyword;
  final bool hotCommand;
  final int hotCommandLanguage;
  final bool voiceNotifications;
  final bool voiceNotiIgnoreScreen;
  // Round 330 REA FitTestActivity: fit test is blocked
  // during a call (telephony/SCO), like Samsung.
  final bool callActive;
  // Round 331: false when a feature command (fit test start)
  // never reached the buds because no SPP session was live;
  // Dart must not run a fake checking phase on it.
  final bool featureCommandSent;
  // Round 413 dev simulator (hidden long-press entry).
  final bool simulatorEnabled;
  final String? simulatorModel;
  final String? simulatorColor;
  final List<Map<String, Object?>> simulatorModels;

  bool hasFeature(String feature) => features.contains(feature);

  static BudsHomeState fromMap(Map<dynamic, dynamic>? map) {
    final Map<dynamic, dynamic> m = map ?? const <dynamic, dynamic>{};
    List<String> stringsOf(Object? value) =>
        value is List ? value.whereType<String>().toList() : const <String>[];
    return BudsHomeState(
      connected: m['connected'] as bool? ?? false,
      deviceName: m['deviceName'] as String?,
      model: m['model'] as String?,
      modelName: m['modelName'] as String?,
      colorName: m['colorName'] as String?,
      manualCode: m['manualCode'] as String?,
      touchProfile: m['touchProfile'] as String?,
      eqPresetCount: (m['eqPresetCount'] as num?)?.toInt() ?? 0,
      batteryLeft: (m['batteryLeft'] as num?)?.toInt(),
      batteryRight: (m['batteryRight'] as num?)?.toInt(),
      batteryCase: (m['batteryCase'] as num?)?.toInt(),
      chargingLeft: m['chargingLeft'] as bool? ?? false,
      chargingRight: m['chargingRight'] as bool? ?? false,
      chargingCase: m['chargingCase'] as bool? ?? false,
      etaLeftMinutes: (m['etaLeftMinutes'] as num?)?.toInt(),
      etaRightMinutes: (m['etaRightMinutes'] as num?)?.toInt(),
      etaCaseMinutes: (m['etaCaseMinutes'] as num?)?.toInt(),
      etaLearningLeftDay: (m['etaLearningLeftDay'] as num?)?.toInt(),
      etaLearningRightDay: (m['etaLearningRightDay'] as num?)?.toInt(),
      etaLearningCaseDay: (m['etaLearningCaseDay'] as num?)?.toInt(),
      connectedLeft: m['connectedLeft'] as bool? ?? false,
      connectedRight: m['connectedRight'] as bool? ?? false,
      connectedCase: m['connectedCase'] as bool? ?? false,
      wearingLeft: m['wearingLeft'] as bool? ?? false,
      wearingRight: m['wearingRight'] as bool? ?? false,
      inCaseLeft: m['inCaseLeft'] as bool? ?? false,
      inCaseRight: m['inCaseRight'] as bool? ?? false,
      sessionConnected: m['sessionConnected'] as bool? ?? false,
      reportsCaseBattery: m['reportsCaseBattery'] as bool? ?? true,
      noiseMode: m['noiseMode'] as String?,
      noiseModes: stringsOf(m['noiseModes']),
      noisePendingMode: m['noisePendingMode'] as String?,
      noisePendingFromMode: m['noisePendingFromMode'] as String?,
      noisePendingProgress:
          (m['noisePendingProgress'] as num?)?.toDouble() ?? 0,
      noisePendingArriving: m['noisePendingArriving'] as bool? ?? false,
      noisePendingGeneration:
          (m['noisePendingGeneration'] as num?)?.toInt() ?? 0,
      noiseCooldownMs: (m['noiseCooldownMs'] as num?)?.toInt() ?? 0,
      noiseTapAccepted: m['noiseTapAccepted'] as bool? ?? false,
      features: stringsOf(m['features']).toSet(),
      touchLocked: m['touchLocked'] as bool? ?? false,
      touchHoldLeft: (m['touchHoldLeft'] as num?)?.toInt() ?? 2,
      touchHoldRight: (m['touchHoldRight'] as num?)?.toInt() ?? 2,
      mediaControls: m['mediaControls'] as bool? ?? true,
      callPinch: m['callPinch'] as bool? ?? true,
      callPinchHold: m['callPinchHold'] as bool? ?? true,
      spotifyAvailable: m['spotifyAvailable'] as bool? ?? false,
      mindfulnessAvailable: m['mindfulnessAvailable'] as bool? ?? false,
      interpreterAvailable: m['interpreterAvailable'] as bool? ?? false,
      inEarDetection: m['inEarDetection'] as bool? ?? true,
      gamingMode: m['gamingMode'] as bool? ?? false,
      voiceDetect: m['voiceDetect'] as bool? ?? false,
      voiceDetectDuration: (m['voiceDetectDuration'] as num?)?.toInt() ?? 1,
      adaptiveEq: m['adaptiveEq'] as bool? ?? false,
      soundBalance: (m['soundBalance'] as num?)?.toInt() ?? 16,
      oneEarNoise: m['oneEarNoise'] as bool? ?? false,
      voiceBoost: m['voiceBoost'] as bool? ?? false,
      loudnessNormalization: m['loudnessNormalization'] as bool? ?? false,
      voiceBoostAvailable: m['voiceBoostAvailable'] as bool? ?? false,
      seamlessConnection: m['seamlessConnection'] as bool? ?? false,
      fitResultLeft: (m['fitResultLeft'] as num?)?.toInt() ?? -1,
      fitResultRight: (m['fitResultRight'] as num?)?.toInt() ?? -1,
      fitResultAtMs: (m['fitResultAtMs'] as num?)?.toInt() ?? 0,
      findRinging: m['findRinging'] as bool? ?? false,
      findMuteLeft: m['findMuteLeft'] as bool? ?? false,
      findMuteRight: m['findMuteRight'] as bool? ?? false,
      bladeLightStyle: m['bladeLightStyle'] as int? ?? 1,
      bladeLightsOn: m['bladeLightsOn'] as bool?,
      hearingAmbient: m['hearingAmbient'] as bool? ?? false,
      hearingLeft: m['hearingLeft'] as int? ?? 2,
      hearingRight: m['hearingRight'] as int? ?? 2,
      hearingBoost: m['hearingBoost'] as bool? ?? false,
      hearingNoiseReduction: m['hearingNoiseReduction'] as int? ?? 7,
      spatialAudio: m['spatialAudio'] as bool? ?? false,
      headTracking: m['headTracking'] as bool? ?? false,
      spatialSupported: m['spatialSupported'] as bool? ?? false,
      gyroBiasPresent: m['gyroBiasPresent'] as bool?,
      neckStretch: m['neckStretch'] as bool? ?? false,
      neckInterval: m['neckInterval'] as int? ?? 20,
      neckCalibrated: m['neckCalibrated'] as bool? ?? false,
      bixbyWakeUp: m['bixbyWakeUp'] as bool? ?? false,
      bixbySupported: m['bixbySupported'] as bool? ?? false,
      bixbyLanguage: m['bixbyLanguage'] as int? ?? 0,
      bixbyKeyword: m['bixbyKeyword'] as int? ?? 0,
      hotCommand: m['hotCommand'] as bool? ?? false,
      hotCommandLanguage: m['hotCommandLanguage'] as int? ?? 0,
      voiceNotifications: m['voiceNotifications'] as bool? ?? false,
      voiceNotiIgnoreScreen: m['voiceNotiIgnoreScreen'] as bool? ?? false,
      callActive: m['callActive'] as bool? ?? false,
      featureCommandSent: m['featureCommandSent'] as bool? ?? true,
      simulatorEnabled: m['simulatorEnabled'] as bool? ?? false,
      simulatorModel: m['simulatorModel'] as String?,
      simulatorColor: m['simulatorColor'] as String?,
      simulatorModels: m['simulatorModels'] is List
          ? (m['simulatorModels'] as List)
                .whereType<Map<dynamic, dynamic>>()
                .map(
                  (Map<dynamic, dynamic> e) => <String, Object?>{
                    'model': e['model'],
                    'name': e['name'],
                    'colors': e['colors'] is List
                        ? (e['colors'] as List)
                              .whereType<String>()
                              .toList()
                        : const <String>[],
                  },
                )
                .toList()
          : const <Map<String, Object?>>[],
    );
  }
}

class LiveBridgePlatform {
  static const MethodChannel _channel = MethodChannel('livebridge/platform');
  static const Duration _appsTtl = Duration(hours: 24);
  static List<InstalledApp>? _appsBox;
  static DateTime? _appsTs;

  // Untyped invokes + `is` checks: after the upstream merge the native side
  // and test mocks may answer a method with a fallback value of another
  // type; a typed invokeMethod<T> would throw a cast error instead of
  // falling back to the default.
  static Future<bool> _askBool(
    String method, [
    Map<String, dynamic>? args,
  ]) async {
    final Object? res = await _channel.invokeMethod<Object?>(method, args);
    return res is bool ? res : false;
  }

  static Future<String> _askStr(
    String method, [
    Map<String, dynamic>? args,
  ]) async {
    final Object? res = await _channel.invokeMethod<Object?>(method, args);
    return res is String ? res : '';
  }

  static Future<int> _askInt(
    String method, [
    Map<String, dynamic>? args,
  ]) async {
    final Object? res = await _channel.invokeMethod<Object?>(method, args);
    return res is num ? res.toInt() : 0;
  }

  static Future<String?> consumeInitialDestination() async {
    final Object? res = await _channel.invokeMethod<Object?>(
      'consumeInitialDestination',
    );
    return res is String ? res : null;
  }

  static void setDestinationHandler(
    Future<void> Function(String destination) handler,
  ) {
    _channel.setMethodCallHandler((MethodCall call) async {
      if (call.method == 'openDestination' && call.arguments is String) {
        await handler(call.arguments as String);
      }
    });
  }

  static Future<bool> isNotificationListenerEnabled() =>
      _askBool('isNotificationListenerEnabled');
  static Future<bool> openNotificationListenerSettings() =>
      _askBool('openNotificationListenerSettings');
  static Future<bool> isNotificationPermissionGranted() =>
      _askBool('isNotificationPermissionGranted');
  static Future<bool> requestNotificationPermission() =>
      _askBool('requestNotificationPermission');
  static Future<bool> requestBluetoothConnectPermission() =>
      _askBool('requestBluetoothConnectPermission');
  static Future<PromotedNotificationAccess>
  getPromotedNotificationAccess() async {
    final value = await _channel.invokeMapMethod<Object?, Object?>(
      'getPromotedNotificationAccess',
    );
    return PromotedNotificationAccess.fromMap(value);
  }

  static Future<bool> isWearOsLiveUpdatesAvailable() =>
      _askBool('isWearOsLiveUpdatesAvailable');
  static Future<bool> getWearOsLiveUpdatesEnabled() =>
      _askBool('getWearOsLiveUpdatesEnabled');
  static Future<bool> setWearOsLiveUpdatesEnabled(bool value) =>
      _askBool('setWearOsLiveUpdatesEnabled', {'value': value});

  static Future<bool> getNetworkSpeedHideWhenLocked() =>
      _askBool('getNetworkSpeedHideWhenLocked');
  static Future<bool> setNetworkSpeedHideWhenLocked(bool value) =>
      _askBool('setNetworkSpeedHideWhenLocked', {'value': value});

  static Future<bool> canPostPromotedNotifications() =>
      _askBool('canPostPromotedNotifications');
  static Future<bool> openPromotedNotificationSettings() =>
      _askBool('openPromotedNotificationSettings');
  static Future<bool> openAppNotificationSettings() =>
      _askBool('openAppNotificationSettings');
  static Future<bool> openBatterySettings() => _askBool('openBatterySettings');
  // Round 120: "granted" | "requested" | "failed" (see MainActivity).
  static Future<String> requestDozeExemption() =>
      _askStr('requestDozeExemption');
  // Round 126: confirms a Doze grant after the system dialog.
  static Future<bool> isDozeExempt() => _askBool('isDozeExempt');
  static Future<String> exportLiveBridgeSettingsBackup() =>
      _askStr('exportLiveBridgeSettingsBackup');
  static Future<String> saveLiveBridgeSettingsBackupToDownloads() =>
      _askStr('saveLiveBridgeSettingsBackupToDownloads');
  static Future<bool> importLiveBridgeSettingsBackup(String value) =>
      _askBool('importLiveBridgeSettingsBackup', {'value': value});
  static Future<String> previewLiveBridgeSettingsBackup(String value) =>
      _askStr('previewLiveBridgeSettingsBackup', {'value': value});

  static Future<String> getNotificationTextFilters() =>
      _askStr('getNotificationTextFilters');
  static Future<bool> setNotificationTextFilters(String value) =>
      _askBool('setNotificationTextFilters', {'value': value});
  static Future<String> getDictionaryWordAdditions() =>
      _askStr('getDictionaryWordAdditions');
  static Future<bool> setDictionaryWordAdditions(String value) =>
      _askBool('setDictionaryWordAdditions', {'value': value});

  static Future<bool> getHideFromRecentsEnabled() =>
      _askBool('getHideFromRecentsEnabled');
  static Future<bool> setHideFromRecentsEnabled(bool value) =>
      _askBool('setHideFromRecentsEnabled', {'value': value});
  static Future<String> getSourceChannels() => _askStr('getSourceChannels');
  static Future<bool> setSourceChannelEnabled(
    String packageName,
    String channelId,
    bool enabled,
  ) => _askBool('setSourceChannelEnabled', {
    'packageName': packageName,
    'channelId': channelId,
    'enabled': enabled,
  });

  static Future<String> getPackageRules() => _askStr('getPackageRules');
  static Future<bool> setPackageRules(String value) =>
      _askBool('setPackageRules', {'value': value});
  static Future<String> getPackageMode() => _askStr('getPackageMode');
  static Future<bool> setPackageMode(String value) =>
      _askBool('setPackageMode', {'value': value});
  static Future<String> getBypassPackageRules() =>
      _askStr('getBypassPackageRules');
  static Future<bool> setBypassPackageRules(String value) =>
      _askBool('setBypassPackageRules', {'value': value});

  static Future<bool> getOnlyWithProgress() => _askBool('getOnlyWithProgress');
  static Future<bool> setOnlyWithProgress(bool value) =>
      _askBool('setOnlyWithProgress', {'value': value});
  static Future<bool> getTextProgressEnabled() =>
      _askBool('getTextProgressEnabled');
  static Future<bool> setTextProgressEnabled(bool value) =>
      _askBool('setTextProgressEnabled', {'value': value});
  static Future<bool> getConverterEnabled() => _askBool('getConverterEnabled');
  static Future<bool> setConverterEnabled(bool value) =>
      _askBool('setConverterEnabled', {'value': value});
  static Future<bool> getKeepAliveForegroundEnabled() =>
      _askBool('getKeepAliveForegroundEnabled');
  static Future<bool> setKeepAliveForegroundEnabled(bool value) =>
      _askBool('setKeepAliveForegroundEnabled', {'value': value});
  static Future<bool> getSpringTransitionsEnabled() =>
      _askBool('getSpringTransitionsEnabled');
  static Future<bool> setSpringTransitionsEnabled(bool value) =>
      _askBool('setSpringTransitionsEnabled', {'value': value});
  static Future<bool> getPreventMirrorDismissEnabled() =>
      _askBool('getPreventMirrorDismissEnabled');
  static Future<bool> setPreventMirrorDismissEnabled(bool value) =>
      _askBool('setPreventMirrorDismissEnabled', {'value': value});
  static Future<bool> getAutoDismissNowBarEnabled() =>
      _askBool('getAutoDismissNowBarEnabled');
  static Future<bool> setAutoDismissNowBarEnabled(bool value) =>
      _askBool('setAutoDismissNowBarEnabled', {'value': value});
  static Future<bool> getHideLockscreenContentEnabled() =>
      _askBool('getHideLockscreenContentEnabled');
  static Future<bool> setHideLockscreenContentEnabled(bool value) =>
      _askBool('setHideLockscreenContentEnabled', {'value': value});
  static Future<bool> getConvertedNotificationSoundEnabled() =>
      _askBool('getConvertedNotificationSoundEnabled');
  static Future<bool> setConvertedNotificationSoundEnabled(bool value) =>
      _askBool('setConvertedNotificationSoundEnabled', {'value': value});
  static Future<bool> getConvertedNotificationVibrationEnabled() =>
      _askBool('getConvertedNotificationVibrationEnabled');
  static Future<bool> setConvertedNotificationVibrationEnabled(bool value) =>
      _askBool('setConvertedNotificationVibrationEnabled', {'value': value});
  static Future<bool> getHintsDisabled() => _askBool('getHintsDisabled');
  static Future<bool> setHintsDisabled(bool value) =>
      _askBool('setHintsDisabled', {'value': value});
  static Future<bool> getConversionLogEnabled() =>
      _askBool('getConversionLogEnabled');
  static Future<bool> setConversionLogEnabled(bool value) =>
      _askBool('setConversionLogEnabled', {'value': value});
  static Future<bool> getBugReportAutoCopyEnabled() =>
      _askBool('getBugReportAutoCopyEnabled');
  static Future<bool> setBugReportAutoCopyEnabled(bool value) =>
      _askBool('setBugReportAutoCopyEnabled', {'value': value});
  static Future<String> getAppLanguageTag() => _askStr('getAppLanguageTag');
  static Future<bool> setAppLanguageTag(String value) =>
      _askBool('setAppLanguageTag', {'value': value});
  static Future<int> getConversionLogMaxBytes() =>
      _askInt('getConversionLogMaxBytes');
  static Future<bool> setConversionLogMaxBytes(int value) =>
      _askBool('setConversionLogMaxBytes', {'value': value});
  static Future<String> getConversionLogEntries() =>
      _askStr('getConversionLogEntries');
  static Future<String> getConversionLogEntriesPage({
    required int offset,
    required int limit,
  }) => _askStr('getConversionLogEntriesPage', {
    'offset': offset,
    'limit': limit,
  });
  static Future<bool> getNetworkSpeedEnabled() =>
      _askBool('getNetworkSpeedEnabled');
  static Future<bool> setNetworkSpeedEnabled(bool value) =>
      _askBool('setNetworkSpeedEnabled', {'value': value});
  static Future<int> getNetworkSpeedMinThresholdBytesPerSecond() =>
      _askInt('getNetworkSpeedMinThresholdBytesPerSecond');
  static Future<bool> setNetworkSpeedMinThresholdBytesPerSecond(int value) =>
      _askBool('setNetworkSpeedMinThresholdBytesPerSecond', {'value': value});
  static Future<String> getNetworkSpeedDisplayMode() =>
      _askStr('getNetworkSpeedDisplayMode');
  static Future<bool> setNetworkSpeedDisplayMode(String value) =>
      _askBool('setNetworkSpeedDisplayMode', {'value': value});
  static Future<bool> getNetworkSpeedPrioritizeUpload() =>
      _askBool('getNetworkSpeedPrioritizeUpload');
  static Future<bool> setNetworkSpeedPrioritizeUpload(bool value) =>
      _askBool('setNetworkSpeedPrioritizeUpload', {'value': value});
  static Future<bool> getNetworkSpeedChipBackgroundDisabled() =>
      _askBool('getNetworkSpeedChipBackgroundDisabled');
  static Future<bool> setNetworkSpeedChipBackgroundDisabled(bool value) =>
      _askBool('setNetworkSpeedChipBackgroundDisabled', {'value': value});
  static Future<bool> getNetworkSpeedRegularNotificationEnabled() =>
      _askBool('getNetworkSpeedRegularNotificationEnabled');
  static Future<bool> setNetworkSpeedRegularNotificationEnabled(bool value) =>
      _askBool('setNetworkSpeedRegularNotificationEnabled', {'value': value});
  static Future<bool> getNetworkSpeedDailyUsageEnabled() =>
      _askBool('getNetworkSpeedDailyUsageEnabled');
  static Future<bool> setNetworkSpeedDailyUsageEnabled(bool value) =>
      _askBool('setNetworkSpeedDailyUsageEnabled', {'value': value});
  static Future<int> getNetworkSpeedNotificationColorArgb() =>
      _askInt('getNetworkSpeedNotificationColorArgb');
  static Future<bool> setNetworkSpeedNotificationColorArgb(int value) =>
      _askBool('setNetworkSpeedNotificationColorArgb', {'value': value});
  static Future<bool> getSyncDndEnabled() => _askBool('getSyncDndEnabled');
  static Future<bool> setSyncDndEnabled(bool value) =>
      _askBool('setSyncDndEnabled', {'value': value});
  static Future<bool> getUpdateChecksEnabled() =>
      _askBool('getUpdateChecksEnabled');
  static Future<bool> setUpdateChecksEnabled(bool value) =>
      _askBool('setUpdateChecksEnabled', {'value': value});
  static Future<int> getUpdateLastCheckAtMs() async {
    final num? value = await _channel.invokeMethod<num>(
      'getUpdateLastCheckAtMs',
    );
    return value?.toInt() ?? 0;
  }

  static Future<bool> setUpdateLastCheckAtMs(int value) =>
      _askBool('setUpdateLastCheckAtMs', {'value': value});
  static Future<String> getUpdateCachedLatestVersion() =>
      _askStr('getUpdateCachedLatestVersion');
  static Future<bool> setUpdateCachedLatestVersion(String value) =>
      _askBool('setUpdateCachedLatestVersion', {'value': value});
  static Future<bool> getUpdateCachedAvailable() =>
      _askBool('getUpdateCachedAvailable');
  static Future<bool> setUpdateCachedAvailable(bool value) =>
      _askBool('setUpdateCachedAvailable', {'value': value});
  static Future<String> getUpdateLastNotifiedVersion() =>
      _askStr('getUpdateLastNotifiedVersion');
  static Future<bool> setUpdateLastNotifiedVersion(String value) =>
      _askBool('setUpdateLastNotifiedVersion', {'value': value});
  static Future<String> getAppVersionName() => _askStr('getAppVersionName');
  static Future<bool> showUpdateAvailableNotification({
    required String version,
    required String releaseUrl,
  }) => _askBool('showUpdateAvailableNotification', {
    'version': version,
    'releaseUrl': releaseUrl,
  });
  static Future<bool> showToast(String message) =>
      _askBool('showToast', {'message': message});
  static Future<bool> getAospCuttingEnabled() =>
      _askBool('getAospCuttingEnabled');
  static Future<bool> setAospCuttingEnabled(bool value) =>
      _askBool('setAospCuttingEnabled', {'value': value});
  static Future<int> getAospCuttingLength() => _askInt('getAospCuttingLength');
  static Future<bool> setAospCuttingLength(int value) =>
      _askBool('setAospCuttingLength', {'value': value});
  static Future<bool> getAnimatedIslandEnabled() =>
      _askBool('getAnimatedIslandEnabled');
  static Future<bool> setAnimatedIslandEnabled(bool value) =>
      _askBool('setAnimatedIslandEnabled', {'value': value});
  static Future<int> getAnimatedIslandUpdateFrequencyMs() =>
      _askInt('getAnimatedIslandUpdateFrequencyMs');
  static Future<bool> setAnimatedIslandUpdateFrequencyMs(int value) =>
      _askBool('setAnimatedIslandUpdateFrequencyMs', {'value': value});
  static Future<bool> getHyperBridgeEnabled() =>
      _askBool('getHyperBridgeEnabled');
  static Future<bool> setHyperBridgeEnabled(bool value) =>
      _askBool('setHyperBridgeEnabled', {'value': value});
  static Future<bool> getNotificationDedupEnabled() =>
      _askBool('getNotificationDedupEnabled');
  static Future<bool> setNotificationDedupEnabled(bool value) =>
      _askBool('setNotificationDedupEnabled', {'value': value});
  static Future<String> getNotificationDedupMode() =>
      _askStr('getNotificationDedupMode');
  static Future<bool> setNotificationDedupMode(String value) =>
      _askBool('setNotificationDedupMode', {'value': value});
  static Future<String> getNotificationDedupPackageRules() =>
      _askStr('getNotificationDedupPackageRules');
  static Future<bool> setNotificationDedupPackageRules(String value) =>
      _askBool('setNotificationDedupPackageRules', {'value': value});
  static Future<String> getNotificationDedupPackageMode() =>
      _askStr('getNotificationDedupPackageMode');
  static Future<bool> setNotificationDedupPackageMode(String value) =>
      _askBool('setNotificationDedupPackageMode', {'value': value});
  static Future<bool> getOtpRemoveOriginalMessageEnabled() =>
      _askBool('getOtpRemoveOriginalMessageEnabled');
  static Future<bool> setOtpRemoveOriginalMessageEnabled(bool value) =>
      _askBool('setOtpRemoveOriginalMessageEnabled', {'value': value});
  static Future<bool> getSmartRemoveOriginalMessageEnabled() =>
      _askBool('getSmartRemoveOriginalMessageEnabled');
  static Future<bool> setSmartRemoveOriginalMessageEnabled(bool value) =>
      _askBool('setSmartRemoveOriginalMessageEnabled', {'value': value});
  static Future<String> getSmartPackageRules() =>
      _askStr('getSmartPackageRules');
  static Future<bool> setSmartPackageRules(String value) =>
      _askBool('setSmartPackageRules', {'value': value});
  static Future<String> getSmartPackageMode() => _askStr('getSmartPackageMode');
  static Future<bool> setSmartPackageMode(String value) =>
      _askBool('setSmartPackageMode', {'value': value});
  static Future<bool> getSmartStatusDetectionEnabled() =>
      _askBool('getSmartStatusDetectionEnabled');
  static Future<bool> setSmartStatusDetectionEnabled(bool value) =>
      _askBool('setSmartStatusDetectionEnabled', {'value': value});
  static Future<bool> getSmartTaxiEnabled() => _askBool('getSmartTaxiEnabled');
  static Future<bool> setSmartTaxiEnabled(bool value) =>
      _askBool('setSmartTaxiEnabled', {'value': value});
  static Future<bool> getSmartDeliveryEnabled() =>
      _askBool('getSmartDeliveryEnabled');
  static Future<bool> setSmartDeliveryEnabled(bool value) =>
      _askBool('setSmartDeliveryEnabled', {'value': value});
  static Future<bool> getSmartCallsEnabled() =>
      _askBool('getSmartCallsEnabled');
  static Future<bool> setSmartCallsEnabled(bool value) =>
      _askBool('setSmartCallsEnabled', {'value': value});
  static Future<bool> getSmartMediaPlaybackEnabled() =>
      _askBool('getSmartMediaPlaybackEnabled');
  static Future<bool> setSmartMediaPlaybackEnabled(bool value) =>
      _askBool('setSmartMediaPlaybackEnabled', {'value': value});
  static Future<bool> getSmartMediaPlaybackShowOnLockScreen() =>
      _askBool('getSmartMediaPlaybackShowOnLockScreen');
  static Future<bool> setSmartMediaPlaybackShowOnLockScreen(bool value) =>
      _askBool('setSmartMediaPlaybackShowOnLockScreen', {'value': value});
  static Future<bool> getSmartMediaPlaybackUseSymbolsInPlayer() =>
      _askBool('getSmartMediaPlaybackUseSymbolsInPlayer');
  static Future<bool> setSmartMediaPlaybackUseSymbolsInPlayer(bool value) =>
      _askBool('setSmartMediaPlaybackUseSymbolsInPlayer', {'value': value});
  static Future<bool> getSmartNavigationEnabled() =>
      _askBool('getSmartNavigationEnabled');
  static Future<bool> setSmartNavigationEnabled(bool value) =>
      _askBool('setSmartNavigationEnabled', {'value': value});
  static Future<bool> getSmartWeatherEnabled() =>
      _askBool('getSmartWeatherEnabled');
  static Future<bool> setSmartWeatherEnabled(bool value) =>
      _askBool('setSmartWeatherEnabled', {'value': value});
  static Future<bool> getSmartWeatherLockscreenOnly() =>
      _askBool('getSmartWeatherLockscreenOnly');
  static Future<bool> setSmartWeatherLockscreenOnly(bool value) =>
      _askBool('setSmartWeatherLockscreenOnly', {'value': value});
  static Future<bool> getSmartVpnLockscreenOnly() =>
      _askBool('getSmartVpnLockscreenOnly');
  static Future<bool> setSmartVpnLockscreenOnly(bool value) =>
      _askBool('setSmartVpnLockscreenOnly', {'value': value});
  static Future<bool> getSmartChargingInfoEnabled() =>
      _askBool('getSmartChargingInfoEnabled');
  static Future<bool> setSmartChargingInfoEnabled(bool value) =>
      _askBool('setSmartChargingInfoEnabled', {'value': value});
  static Future<bool> getSmartNotificationCapsuleEnabled() =>
      _askBool('getSmartNotificationCapsuleEnabled');
  static Future<bool> setSmartNotificationCapsuleEnabled(bool value) =>
      _askBool('setSmartNotificationCapsuleEnabled', {'value': value});
  static Future<bool> getNotificationCapsuleSmartEnabled() =>
      _askBool('getNotificationCapsuleSmartEnabled');
  static Future<bool> setNotificationCapsuleSmartEnabled(bool value) =>
      _askBool('setNotificationCapsuleSmartEnabled', {'value': value});
  static Future<String> getNotificationCapsuleMode() =>
      _askStr('getNotificationCapsuleMode');
  static Future<bool> setNotificationCapsuleMode(String value) =>
      _askBool('setNotificationCapsuleMode', {'value': value});
  static Future<bool> getNotificationCapsuleClearActionEnabled() =>
      _askBool('getNotificationCapsuleClearActionEnabled');
  static Future<bool> setNotificationCapsuleClearActionEnabled(bool value) =>
      _askBool('setNotificationCapsuleClearActionEnabled', {'value': value});
  static Future<String> getNotificationCapsuleExcludedPackageRules() =>
      _askStr('getNotificationCapsuleExcludedPackageRules');
  static Future<bool> setNotificationCapsuleExcludedPackageRules(
    String value,
  ) => _askBool('setNotificationCapsuleExcludedPackageRules', {'value': value});
  static Future<bool> getSmartExternalDevicesEnabled() =>
      _askBool('getSmartExternalDevicesEnabled');
  static Future<bool> setSmartExternalDevicesEnabled(bool value) =>
      _askBool('setSmartExternalDevicesEnabled', {'value': value});
  static Future<List<NowBarDevice>> getNowBarDevices() async {
    final Object? res = await _channel.invokeMethod<Object?>(
      'getNowBarDevices',
    );
    if (res is! List) {
      return const <NowBarDevice>[];
    }
    return res
        .whereType<Map<dynamic, dynamic>>()
        .map((map) {
          final Object? battery = map['batteryLevel'];
          return NowBarDevice(
            key: map['key'] as String? ?? '',
            name: map['name'] as String?,
            kind: map['kind'] as String? ?? 'GENERIC',
            batteryLevel: battery is num ? battery.toInt() : null,
            enabled: map['enabled'] as bool? ?? true,
            themeColorArgb: (map['themeColorArgb'] as num?)?.toInt(),
            deviceThemeColorArgb:
                (map['deviceThemeColorArgb'] as num?)?.toInt(),
            themeColorIsUserChoice:
                map['themeColorIsUserChoice'] as bool? ?? false,
          );
        })
        .where((device) => device.key.isNotEmpty)
        .toList();
  }

  static Future<bool> setNowBarDeviceEnabled(String key, bool value) =>
      _askBool('setNowBarDeviceEnabled', {'key': key, 'value': value});

  // Round 547: per-watch theme colour; null = automatic.
  static Future<bool> setNowBarDeviceThemeColor(
    String key,
    int? colorArgb,
  ) => _askBool('setNowBarDeviceThemeColor', {
    'key': key,
    'colorArgb': colorArgb,
  });

  // Round 557: one-tap Watch colour capture; native side
  // cycles only that Watch's profiles for a few seconds.
  // Returns started / busy / in-call / unsupported / ...
  static Future<String> captureNowBarWatchColour(String key) async {
    final Object? res = await _channel.invokeMethod<Object?>(
      'captureNowBarWatchColour',
      {'key': key},
    );
    return res is String ? res : 'unsupported';
  }

  // Round 510: hidden Samsung Battery widget host status:
  // unavailable / unbound / bound / ready.
  static Future<String> getSamsungBatteryWidgetStatus() async {
    final Object? res = await _channel.invokeMethod<Object?>(
      'getSamsungBatteryWidgetStatus',
    );
    return res is String ? res : 'unavailable';
  }

  static Future<bool> requestSamsungBatteryWidgetBind() =>
      _askBool('requestSamsungBatteryWidgetBind');

  static Future<BudsHomeState> _budsHome(
    String method, [
    Map<String, dynamic>? args,
  ]) async {
    final Object? res = await _channel.invokeMethod<Object?>(method, args);
    return BudsHomeState.fromMap(
      res is Map ? Map<dynamic, dynamic>.from(res) : null,
    );
  }

  /// Round 335: exact Samsung left/right/case battery icon
  /// PNG bytes loaded natively from SystemUI / the Samsung
  /// Buds manager package; null keeps the fallback painter.
  static Future<Uint8List?> getBudsPartIcon(String part, String? model) async {
    try {
      return await _channel.invokeMethod<Uint8List>('getBudsPartIcon', {
        'part': part,
        'model': model,
      });
    } catch (_) {
      return null;
    }
  }

  /// Round 336: exact Samsung noise-mode icon PNG bytes
  /// loaded natively from SystemUI / the Samsung Buds
  /// manager package; null keeps the person fallback.
  static Future<Uint8List?> getBudsNoiseIcon(String mode) async {
    try {
      return await _channel.invokeMethod<Uint8List>('getBudsNoiseIcon', {
        'mode': mode,
      });
    } catch (_) {
      return null;
    }
  }

  /// Round 357: exact Samsung charging-bolt PNG bytes
  /// loaded natively from SystemUI / the Samsung Buds
  /// manager package; null keeps the current text bolt.
  /// The bolt is never redrawn in this app.
  static Future<Uint8List?> getBudsChargingBoltIcon() async {
    try {
      return await _channel.invokeMethod<Uint8List>(
        'getBudsChargingBoltIcon',
      );
    } catch (_) {
      return null;
    }
  }

  static Future<BudsHomeState> getBudsHomeState({bool refresh = false}) =>
      _budsHome('getBudsHomeState', {'refresh': refresh});
  static Stream<BudsHomeState> budsHomeEvents() =>
      const EventChannel('livebridge/buds_events').receiveBroadcastStream().map(
        (Object? e) =>
            BudsHomeState.fromMap(e is Map ? e.cast<dynamic, dynamic>() : null),
      );
  static Future<BudsHomeState> setBudsNoiseMode(String mode) =>
      _budsHome('setBudsNoiseMode', {'mode': mode});
  static Future<BudsHomeState> setBudsSimulator({
    required bool enabled,
    String? model,
    String? color,
  }) => _budsHome('setBudsSimulator', {
    'enabled': enabled,
    'model': model,
    'color': color,
  });
  static Future<BudsHomeState> budsFeatureCommand(
    String command, {
    int value = 0,
    int left = 0,
    int right = 0,
  }) => _budsHome('budsFeatureCommand', {
    'command': command,
    'value': value,
    'left': left,
    'right': right,
  });
  static Future<({bool ok, String message})> renameBuds(String name) async {
    final Object? res = await _channel.invokeMethod<Object?>('renameBuds', {
      'name': name,
    });
    final Map<dynamic, dynamic> map = res is Map
        ? res
        : const <dynamic, dynamic>{};
    return (
      ok: map['ok'] == true,
      message: map['message']?.toString() ?? 'Không đổi được tên',
    );
  }

  static Future<BudsEqState> _budsEq(
    String method, [
    Map<String, dynamic>? args,
  ]) async {
    final Object? res = await _channel.invokeMethod<Object?>(method, args);
    return BudsEqState.fromMap(
      res is Map ? Map<dynamic, dynamic>.from(res) : null,
    );
  }

  static Future<BudsEqState> getBudsEqState({bool refresh = false}) =>
      _budsEq('getBudsEqState', {'refresh': refresh});
  static Future<BudsEqState> applyBudsEq(
    List<int> bands, {
    bool explicitCustomSelection = false,
  }) => _budsEq('applyBudsEq', {
    'bands': bands,
    'explicitCustomSelection': explicitCustomSelection,
  });
  static Future<BudsEqState> applyBudsEqPreset(int? preset, bool enabled) =>
      _budsEq('applyBudsEqPreset', {'preset': preset, 'enabled': enabled});
  static Future<BudsEqState> setBudsEqOwnership(bool value) =>
      _budsEq('setBudsEqOwnership', {'value': value});
  static Future<bool> getSmartExternalDevicesIgnoreDebugging() =>
      _askBool('getSmartExternalDevicesIgnoreDebugging');
  static Future<bool> setSmartExternalDevicesIgnoreDebugging(bool value) =>
      _askBool('setSmartExternalDevicesIgnoreDebugging', {'value': value});
  static Future<bool> getSmartVpnEnabled() => _askBool('getSmartVpnEnabled');
  static Future<bool> setSmartVpnEnabled(bool value) =>
      _askBool('setSmartVpnEnabled', {'value': value});
  static Future<bool> getSmartFlashlightEnabled() =>
      _askBool('getSmartFlashlightEnabled');
  static Future<bool> setSmartFlashlightEnabled(bool value) =>
      _askBool('setSmartFlashlightEnabled', {'value': value});
  static Future<int> getSmartFlashlightLevel() =>
      _askInt('getSmartFlashlightLevel');
  static Future<bool> setSmartFlashlightLevel(int value) =>
      _askBool('setSmartFlashlightLevel', {'value': value});
  static Future<FlashlightCapability> getFlashlightCapability() async {
    final Map<dynamic, dynamic>? res = await _channel
        .invokeMethod<Map<dynamic, dynamic>>('getFlashlightCapability');
    final Map<String, dynamic> map = res == null
        ? const <String, dynamic>{}
        : Map<String, dynamic>.from(res);
    return FlashlightCapability.fromMap(map);
  }

  static Future<bool> getOtpDetectionEnabled() =>
      _askBool('getOtpDetectionEnabled');
  static Future<bool> setOtpDetectionEnabled(bool value) =>
      _askBool('setOtpDetectionEnabled', {'value': value});
  static Future<bool> getOtpAutoCopyEnabled() =>
      _askBool('getOtpAutoCopyEnabled');
  static Future<bool> setOtpAutoCopyEnabled(bool value) =>
      _askBool('setOtpAutoCopyEnabled', {'value': value});

  static Future<String> getOtpPackageRules() => _askStr('getOtpPackageRules');
  static Future<bool> setOtpPackageRules(String value) =>
      _askBool('setOtpPackageRules', {'value': value});
  static Future<String> getOtpPackageMode() => _askStr('getOtpPackageMode');
  static Future<bool> setOtpPackageMode(String value) =>
      _askBool('setOtpPackageMode', {'value': value});

  static Future<List<InstalledApp>> getInstalledApps({
    bool forceRefresh = false,
  }) async {
    final DateTime ts = DateTime.now();
    if (!forceRefresh &&
        _appsBox != null &&
        _appsTs != null &&
        ts.difference(_appsTs!) <= _appsTtl) {
      return _appsBox!;
    }
    final List<dynamic>? res = await _channel.invokeMethod<List<dynamic>>(
      'getInstalledApps',
      <String, dynamic>{'forceRefresh': forceRefresh},
    );
    if (res == null) return <InstalledApp>[];

    final List<InstalledApp> apps = res
        .whereType<Map>()
        .map((Map e) {
          final Map<String, dynamic> m = Map<String, dynamic>.from(e);
          final String pkg = (m['packageName'] as String?) ?? '';
          return InstalledApp(
            packageName: pkg,
            label: (m['label'] as String?) ?? pkg,
            icon: m['icon'] is Uint8List ? m['icon'] as Uint8List : null,
            isSystem: m['isSystem'] == true,
          );
        })
        .where((app) => app.packageName.isNotEmpty)
        .toList();

    _appsBox = apps;
    _appsTs = ts;
    return apps;
  }

  static Future<bool> getAppListAccessGranted() =>
      _askBool('getAppListAccessGranted');
  static Future<bool> setAppListAccessGranted(bool value) =>
      _askBool('setAppListAccessGranted', {'value': value});
  static Future<bool> getBackgroundWarningDismissed() =>
      _askBool('getBackgroundWarningDismissed');
  static Future<bool> setBackgroundWarningDismissed(bool value) =>
      _askBool('setBackgroundWarningDismissed', {'value': value});
  static Future<bool> getSamsungWarningDismissed() =>
      _askBool('getSamsungWarningDismissed');
  static Future<bool> setSamsungWarningDismissed(bool value) =>
      _askBool('setSamsungWarningDismissed', {'value': value});
  static Future<bool> getSamsungRemoteReparserEnabled() =>
      _askBool('getSamsungRemoteReparserEnabled');
  static Future<bool> setSamsungRemoteReparserEnabled(bool value) =>
      _askBool('setSamsungRemoteReparserEnabled', {'value': value});
  static Future<bool> hasExpandedSectionsState() =>
      _askBool('hasExpandedSectionsState');
  static Future<String> getExpandedSections() => _askStr('getExpandedSections');
  static Future<bool> setExpandedSections(String value) =>
      _askBool('setExpandedSections', {'value': value});
  static Future<String> getAppPresentationOverrides() =>
      _askStr('getAppPresentationOverrides');
  static Future<bool> setAppPresentationOverrides(String value) =>
      _askBool('setAppPresentationOverrides', {'value': value});
  static Future<String> saveAppPresentationOverridesToDownloads() =>
      _askStr('saveAppPresentationOverridesToDownloads');
  static Future<bool> hasCustomParserDictionary() =>
      _askBool('hasCustomParserDictionary');
  static Future<String> getParserDictionaryJson() =>
      _askStr('getParserDictionaryJson');
  static Future<String> saveParserDictionaryToDownloads() =>
      _askStr('saveParserDictionaryToDownloads');
  static Future<bool> setCustomParserDictionary(String value) =>
      _askBool('setCustomParserDictionary', {'value': value});
  static Future<bool> clearCustomParserDictionary() =>
      _askBool('clearCustomParserDictionary');
  static Future<List<String>> getParserDictionaryEnabledLanguages() async {
    final List<dynamic>? res = await _channel.invokeMethod<List<dynamic>>(
      'getParserDictionaryEnabledLanguages',
    );
    return res
            ?.whereType<String>()
            .map((String value) => value.trim().toLowerCase())
            .where((String value) => value.isNotEmpty)
            .toList() ??
        const <String>[];
  }

  static Future<bool> setParserDictionaryEnabledLanguages(List<String> value) =>
      _askBool('setParserDictionaryEnabledLanguages', {'value': value});

  static Future<bool> setParserDictionaryLanguageOverride({
    required String languageId,
    required String value,
  }) => _askBool('setParserDictionaryLanguageOverride', {
    'languageId': languageId,
    'value': value,
  });

  static Future<DeviceInfo> getDeviceInfo() async {
    final Map<dynamic, dynamic>? res = await _channel
        .invokeMethod<Map<dynamic, dynamic>>('getDeviceInfo');
    final Map<String, dynamic> m = res == null
        ? const <String, dynamic>{}
        : Map<String, dynamic>.from(res);
    return DeviceInfo(
      manufacturer: (m['manufacturer'] as String?) ?? '',
      brand: (m['brand'] as String?) ?? '',
      marketName:
          (m['marketName'] as String?) ?? ((m['model'] as String?) ?? ''),
      model: (m['model'] as String?) ?? '',
      rawModel: (m['rawModel'] as String?) ?? '',
      product: (m['product'] as String?) ?? '',
      device: (m['device'] as String?) ?? '',
      board: (m['board'] as String?) ?? '',
      hardware: (m['hardware'] as String?) ?? '',
      bootloader: (m['bootloader'] as String?) ?? '',
      host: (m['host'] as String?) ?? '',
      id: (m['id'] as String?) ?? '',
      tags: (m['tags'] as String?) ?? '',
      type: (m['type'] as String?) ?? '',
      user: (m['user'] as String?) ?? '',
      fingerprint: (m['fingerprint'] as String?) ?? '',
      display: (m['display'] as String?) ?? '',
    );
  }
}
