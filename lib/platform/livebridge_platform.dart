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
    this.headphonesCharging = false,
    this.themeColorArgb,
    this.deviceThemeColorArgb,
    this.themeColorIsUserChoice = false,
  });

  final String key;
  final String? name;
  final String kind;
  final int? batteryLevel;
  final bool enabled;

  /// Round 645: Tai nghe khác charging bolt evidence.
  final bool headphonesCharging;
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
      headphonesCharging: headphonesCharging,
      themeColorArgb: themeColorArgb ?? this.themeColorArgb,
      deviceThemeColorArgb: deviceThemeColorArgb ?? this.deviceThemeColorArgb,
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
    // Round 583: malformed native values degrade to
    // defaults, never throw a cast error into the UI.
    bool boolOf(Object? value, [bool fallback = false]) =>
        value is bool ? value : fallback;
    int? intOrNull(Object? value) => value is num ? value.toInt() : null;
    List<int>? bandsOf(Object? value) => value is List
        ? value.whereType<num>().map((num v) => v.toInt()).toList()
        : null;
    final Map<dynamic, dynamic> m = map ?? const <dynamic, dynamic>{};
    return BudsEqState(
      supported: boolOf(m['supported']),
      connected: boolOf(m['connected']),
      bands: bandsOf(m['bands']),
      presetBands: m['presetBands'] is List
          ? (m['presetBands'] as List)
                .map((Object? row) => bandsOf(row) ?? const <int>[])
                .toList()
          : const <List<int>>[],
      savedBands: bandsOf(m['savedBands']),
      preset: intOrNull(m['preset']),
      enabled: boolOf(m['enabled'], true),
      ownership: boolOf(m['ownership']),
      confirmed: boolOf(m['confirmed']),
      error: m['error'] is String ? m['error'] as String : null,
      deviceName: m['deviceName'] is String ? m['deviceName'] as String : null,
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
    this.eqPreset,
    this.eqEnabled = true,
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
    this.headTrackingAvailable = false,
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
    this.featureCommandSaved = false,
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
  // Round 623: saved Bộ chỉnh âm selection for the menu
  // subtitle; null preset = never selected here, so the
  // menu must not invent a mode.
  final int? eqPreset;
  final bool eqEnabled;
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
  // Round 583: native catalog+revision gate (Buds2 Pro
  // head tracking needs ext revision >= 8); Dart must not
  // re-derive it from the model name alone.
  final bool headTrackingAvailable;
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
  // Round 614: true only when native really persisted the
  // setting as desired state. A refused command (feature
  // not in this model's catalog, phone gate) is neither
  // sent nor saved, and feedback must not claim it was.
  final bool featureCommandSaved;
  // Round 413 dev simulator (hidden long-press entry).
  final bool simulatorEnabled;
  final String? simulatorModel;
  final String? simulatorColor;
  final List<Map<String, Object?>> simulatorModels;

  bool hasFeature(String feature) => features.contains(feature);

  /// Round 583: full-field copy. The home optimistic noise
  /// state used to rebuild this object by hand and silently
  /// dropped fields added later (media/call/voice/audio),
  /// so a noise tap reset unrelated controls on screen.
  BudsHomeState copyWith({
    bool? connected,
    String? deviceName,
    String? model,
    String? modelName,
    String? colorName,
    String? manualCode,
    String? touchProfile,
    int? eqPresetCount,
    int? eqPreset,
    bool? eqEnabled,
    int? batteryLeft,
    int? batteryRight,
    int? batteryCase,
    bool? chargingLeft,
    bool? chargingRight,
    bool? chargingCase,
    int? etaLeftMinutes,
    int? etaRightMinutes,
    int? etaCaseMinutes,
    int? etaLearningLeftDay,
    int? etaLearningRightDay,
    int? etaLearningCaseDay,
    bool? connectedLeft,
    bool? connectedRight,
    bool? connectedCase,
    bool? wearingLeft,
    bool? wearingRight,
    bool? inCaseLeft,
    bool? inCaseRight,
    bool? sessionConnected,
    bool? reportsCaseBattery,
    String? noiseMode,
    List<String>? noiseModes,
    String? noisePendingMode,
    String? noisePendingFromMode,
    double? noisePendingProgress,
    bool? noisePendingArriving,
    int? noisePendingGeneration,
    int? noiseCooldownMs,
    bool? noiseTapAccepted,
    Set<String>? features,
    bool? touchLocked,
    int? touchHoldLeft,
    int? touchHoldRight,
    bool? mediaControls,
    bool? callPinch,
    bool? callPinchHold,
    bool? spotifyAvailable,
    bool? mindfulnessAvailable,
    bool? interpreterAvailable,
    bool? inEarDetection,
    bool? gamingMode,
    bool? voiceDetect,
    int? voiceDetectDuration,
    bool? adaptiveEq,
    int? soundBalance,
    bool? oneEarNoise,
    bool? voiceBoost,
    bool? loudnessNormalization,
    bool? voiceBoostAvailable,
    bool? seamlessConnection,
    int? fitResultLeft,
    int? fitResultRight,
    int? fitResultAtMs,
    bool? findRinging,
    bool? findMuteLeft,
    bool? findMuteRight,
    int? bladeLightStyle,
    bool? bladeLightsOn,
    bool? hearingAmbient,
    int? hearingLeft,
    int? hearingRight,
    bool? hearingBoost,
    int? hearingNoiseReduction,
    bool? spatialAudio,
    bool? headTracking,
    bool? headTrackingAvailable,
    bool? spatialSupported,
    bool? gyroBiasPresent,
    bool? neckStretch,
    int? neckInterval,
    bool? neckCalibrated,
    bool? bixbyWakeUp,
    bool? bixbySupported,
    int? bixbyLanguage,
    int? bixbyKeyword,
    bool? hotCommand,
    int? hotCommandLanguage,
    bool? voiceNotifications,
    bool? voiceNotiIgnoreScreen,
    bool? callActive,
    bool? featureCommandSent,
    bool? featureCommandSaved,
    bool? simulatorEnabled,
    String? simulatorModel,
    String? simulatorColor,
    List<Map<String, Object?>>? simulatorModels,
  }) {
    return BudsHomeState(
      connected: connected ?? this.connected,
      deviceName: deviceName ?? this.deviceName,
      model: model ?? this.model,
      modelName: modelName ?? this.modelName,
      colorName: colorName ?? this.colorName,
      manualCode: manualCode ?? this.manualCode,
      touchProfile: touchProfile ?? this.touchProfile,
      eqPresetCount: eqPresetCount ?? this.eqPresetCount,
      eqPreset: eqPreset ?? this.eqPreset,
      eqEnabled: eqEnabled ?? this.eqEnabled,
      batteryLeft: batteryLeft ?? this.batteryLeft,
      batteryRight: batteryRight ?? this.batteryRight,
      batteryCase: batteryCase ?? this.batteryCase,
      chargingLeft: chargingLeft ?? this.chargingLeft,
      chargingRight: chargingRight ?? this.chargingRight,
      chargingCase: chargingCase ?? this.chargingCase,
      etaLeftMinutes: etaLeftMinutes ?? this.etaLeftMinutes,
      etaRightMinutes: etaRightMinutes ?? this.etaRightMinutes,
      etaCaseMinutes: etaCaseMinutes ?? this.etaCaseMinutes,
      etaLearningLeftDay: etaLearningLeftDay ?? this.etaLearningLeftDay,
      etaLearningRightDay: etaLearningRightDay ?? this.etaLearningRightDay,
      etaLearningCaseDay: etaLearningCaseDay ?? this.etaLearningCaseDay,
      connectedLeft: connectedLeft ?? this.connectedLeft,
      connectedRight: connectedRight ?? this.connectedRight,
      connectedCase: connectedCase ?? this.connectedCase,
      wearingLeft: wearingLeft ?? this.wearingLeft,
      wearingRight: wearingRight ?? this.wearingRight,
      inCaseLeft: inCaseLeft ?? this.inCaseLeft,
      inCaseRight: inCaseRight ?? this.inCaseRight,
      sessionConnected: sessionConnected ?? this.sessionConnected,
      reportsCaseBattery: reportsCaseBattery ?? this.reportsCaseBattery,
      noiseMode: noiseMode ?? this.noiseMode,
      noiseModes: noiseModes ?? this.noiseModes,
      noisePendingMode: noisePendingMode ?? this.noisePendingMode,
      noisePendingFromMode: noisePendingFromMode ?? this.noisePendingFromMode,
      noisePendingProgress: noisePendingProgress ?? this.noisePendingProgress,
      noisePendingArriving: noisePendingArriving ?? this.noisePendingArriving,
      noisePendingGeneration:
          noisePendingGeneration ?? this.noisePendingGeneration,
      noiseCooldownMs: noiseCooldownMs ?? this.noiseCooldownMs,
      noiseTapAccepted: noiseTapAccepted ?? this.noiseTapAccepted,
      features: features ?? this.features,
      touchLocked: touchLocked ?? this.touchLocked,
      touchHoldLeft: touchHoldLeft ?? this.touchHoldLeft,
      touchHoldRight: touchHoldRight ?? this.touchHoldRight,
      mediaControls: mediaControls ?? this.mediaControls,
      callPinch: callPinch ?? this.callPinch,
      callPinchHold: callPinchHold ?? this.callPinchHold,
      spotifyAvailable: spotifyAvailable ?? this.spotifyAvailable,
      mindfulnessAvailable: mindfulnessAvailable ?? this.mindfulnessAvailable,
      interpreterAvailable: interpreterAvailable ?? this.interpreterAvailable,
      inEarDetection: inEarDetection ?? this.inEarDetection,
      gamingMode: gamingMode ?? this.gamingMode,
      voiceDetect: voiceDetect ?? this.voiceDetect,
      voiceDetectDuration: voiceDetectDuration ?? this.voiceDetectDuration,
      adaptiveEq: adaptiveEq ?? this.adaptiveEq,
      soundBalance: soundBalance ?? this.soundBalance,
      oneEarNoise: oneEarNoise ?? this.oneEarNoise,
      voiceBoost: voiceBoost ?? this.voiceBoost,
      loudnessNormalization:
          loudnessNormalization ?? this.loudnessNormalization,
      voiceBoostAvailable: voiceBoostAvailable ?? this.voiceBoostAvailable,
      seamlessConnection: seamlessConnection ?? this.seamlessConnection,
      fitResultLeft: fitResultLeft ?? this.fitResultLeft,
      fitResultRight: fitResultRight ?? this.fitResultRight,
      fitResultAtMs: fitResultAtMs ?? this.fitResultAtMs,
      findRinging: findRinging ?? this.findRinging,
      findMuteLeft: findMuteLeft ?? this.findMuteLeft,
      findMuteRight: findMuteRight ?? this.findMuteRight,
      bladeLightStyle: bladeLightStyle ?? this.bladeLightStyle,
      bladeLightsOn: bladeLightsOn ?? this.bladeLightsOn,
      hearingAmbient: hearingAmbient ?? this.hearingAmbient,
      hearingLeft: hearingLeft ?? this.hearingLeft,
      hearingRight: hearingRight ?? this.hearingRight,
      hearingBoost: hearingBoost ?? this.hearingBoost,
      hearingNoiseReduction:
          hearingNoiseReduction ?? this.hearingNoiseReduction,
      spatialAudio: spatialAudio ?? this.spatialAudio,
      headTracking: headTracking ?? this.headTracking,
      headTrackingAvailable:
          headTrackingAvailable ?? this.headTrackingAvailable,
      spatialSupported: spatialSupported ?? this.spatialSupported,
      gyroBiasPresent: gyroBiasPresent ?? this.gyroBiasPresent,
      neckStretch: neckStretch ?? this.neckStretch,
      neckInterval: neckInterval ?? this.neckInterval,
      neckCalibrated: neckCalibrated ?? this.neckCalibrated,
      bixbyWakeUp: bixbyWakeUp ?? this.bixbyWakeUp,
      bixbySupported: bixbySupported ?? this.bixbySupported,
      bixbyLanguage: bixbyLanguage ?? this.bixbyLanguage,
      bixbyKeyword: bixbyKeyword ?? this.bixbyKeyword,
      hotCommand: hotCommand ?? this.hotCommand,
      hotCommandLanguage: hotCommandLanguage ?? this.hotCommandLanguage,
      voiceNotifications: voiceNotifications ?? this.voiceNotifications,
      voiceNotiIgnoreScreen:
          voiceNotiIgnoreScreen ?? this.voiceNotiIgnoreScreen,
      callActive: callActive ?? this.callActive,
      featureCommandSent: featureCommandSent ?? this.featureCommandSent,
      featureCommandSaved: featureCommandSaved ?? this.featureCommandSaved,
      simulatorEnabled: simulatorEnabled ?? this.simulatorEnabled,
      simulatorModel: simulatorModel ?? this.simulatorModel,
      simulatorColor: simulatorColor ?? this.simulatorColor,
      simulatorModels: simulatorModels ?? this.simulatorModels,
    );
  }

  static BudsHomeState fromMap(Map<dynamic, dynamic>? map) {
    final Map<dynamic, dynamic> m = map ?? const <dynamic, dynamic>{};
    bool boolOf(Object? value, [bool fallback = false]) =>
        value is bool ? value : fallback;
    String? stringOf(Object? value) => value is String ? value : null;
    int intOf(Object? value, int fallback) =>
        value is num ? value.toInt() : fallback;
    int? intOrNull(Object? value) => value is num ? value.toInt() : null;
    List<String> stringsOf(Object? value) =>
        value is List ? value.whereType<String>().toList() : const <String>[];
    return BudsHomeState(
      connected: boolOf(m['connected']),
      deviceName: stringOf(m['deviceName']),
      model: stringOf(m['model']),
      modelName: stringOf(m['modelName']),
      colorName: stringOf(m['colorName']),
      manualCode: stringOf(m['manualCode']),
      touchProfile: stringOf(m['touchProfile']),
      eqPresetCount: intOf(m['eqPresetCount'], 0),
      eqPreset: intOrNull(m['eqPreset']),
      eqEnabled: boolOf(m['eqEnabled'], true),
      batteryLeft: intOrNull(m['batteryLeft']),
      batteryRight: intOrNull(m['batteryRight']),
      batteryCase: intOrNull(m['batteryCase']),
      chargingLeft: boolOf(m['chargingLeft']),
      chargingRight: boolOf(m['chargingRight']),
      chargingCase: boolOf(m['chargingCase']),
      etaLeftMinutes: intOrNull(m['etaLeftMinutes']),
      etaRightMinutes: intOrNull(m['etaRightMinutes']),
      etaCaseMinutes: intOrNull(m['etaCaseMinutes']),
      etaLearningLeftDay: intOrNull(m['etaLearningLeftDay']),
      etaLearningRightDay: intOrNull(m['etaLearningRightDay']),
      etaLearningCaseDay: intOrNull(m['etaLearningCaseDay']),
      connectedLeft: boolOf(m['connectedLeft']),
      connectedRight: boolOf(m['connectedRight']),
      connectedCase: boolOf(m['connectedCase']),
      wearingLeft: boolOf(m['wearingLeft']),
      wearingRight: boolOf(m['wearingRight']),
      inCaseLeft: boolOf(m['inCaseLeft']),
      inCaseRight: boolOf(m['inCaseRight']),
      sessionConnected: boolOf(m['sessionConnected']),
      reportsCaseBattery: boolOf(m['reportsCaseBattery'], true),
      noiseMode: stringOf(m['noiseMode']),
      noiseModes: stringsOf(m['noiseModes']),
      noisePendingMode: stringOf(m['noisePendingMode']),
      noisePendingFromMode: stringOf(m['noisePendingFromMode']),
      noisePendingProgress: m['noisePendingProgress'] is num
          ? (m['noisePendingProgress'] as num).toDouble()
          : 0,
      noisePendingArriving: boolOf(m['noisePendingArriving']),
      noisePendingGeneration: intOf(m['noisePendingGeneration'], 0),
      noiseCooldownMs: intOf(m['noiseCooldownMs'], 0),
      noiseTapAccepted: boolOf(m['noiseTapAccepted']),
      features: stringsOf(m['features']).toSet(),
      touchLocked: boolOf(m['touchLocked']),
      touchHoldLeft: intOrNull(m['touchHoldLeft']) ?? 2,
      touchHoldRight: intOrNull(m['touchHoldRight']) ?? 2,
      mediaControls: boolOf(m['mediaControls'], true),
      callPinch: boolOf(m['callPinch'], true),
      callPinchHold: boolOf(m['callPinchHold'], true),
      spotifyAvailable: boolOf(m['spotifyAvailable']),
      mindfulnessAvailable: boolOf(m['mindfulnessAvailable']),
      interpreterAvailable: boolOf(m['interpreterAvailable']),
      inEarDetection: boolOf(m['inEarDetection'], true),
      gamingMode: boolOf(m['gamingMode']),
      voiceDetect: boolOf(m['voiceDetect']),
      voiceDetectDuration: intOrNull(m['voiceDetectDuration']) ?? 1,
      adaptiveEq: boolOf(m['adaptiveEq']),
      soundBalance: intOrNull(m['soundBalance']) ?? 16,
      oneEarNoise: boolOf(m['oneEarNoise']),
      voiceBoost: boolOf(m['voiceBoost']),
      loudnessNormalization: boolOf(m['loudnessNormalization']),
      voiceBoostAvailable: boolOf(m['voiceBoostAvailable']),
      seamlessConnection: boolOf(m['seamlessConnection']),
      fitResultLeft: intOrNull(m['fitResultLeft']) ?? -1,
      fitResultRight: intOrNull(m['fitResultRight']) ?? -1,
      fitResultAtMs: intOf(m['fitResultAtMs'], 0),
      findRinging: boolOf(m['findRinging']),
      findMuteLeft: boolOf(m['findMuteLeft']),
      findMuteRight: boolOf(m['findMuteRight']),
      bladeLightStyle: intOf(m['bladeLightStyle'], 1),
      bladeLightsOn: m['bladeLightsOn'] is bool
          ? m['bladeLightsOn'] as bool
          : null,
      hearingAmbient: boolOf(m['hearingAmbient']),
      hearingLeft: intOf(m['hearingLeft'], 2),
      hearingRight: intOf(m['hearingRight'], 2),
      hearingBoost: boolOf(m['hearingBoost']),
      hearingNoiseReduction: intOf(m['hearingNoiseReduction'], 7),
      spatialAudio: boolOf(m['spatialAudio']),
      headTracking: boolOf(m['headTracking']),
      headTrackingAvailable: boolOf(m['headTrackingAvailable']),
      spatialSupported: boolOf(m['spatialSupported']),
      gyroBiasPresent: m['gyroBiasPresent'] is bool
          ? m['gyroBiasPresent'] as bool
          : null,
      neckStretch: boolOf(m['neckStretch']),
      neckInterval: intOf(m['neckInterval'], 20),
      neckCalibrated: boolOf(m['neckCalibrated']),
      bixbyWakeUp: boolOf(m['bixbyWakeUp']),
      bixbySupported: boolOf(m['bixbySupported']),
      bixbyLanguage: intOf(m['bixbyLanguage'], 0),
      bixbyKeyword: intOf(m['bixbyKeyword'], 0),
      hotCommand: boolOf(m['hotCommand']),
      hotCommandLanguage: intOf(m['hotCommandLanguage'], 0),
      voiceNotifications: boolOf(m['voiceNotifications']),
      voiceNotiIgnoreScreen: boolOf(m['voiceNotiIgnoreScreen']),
      callActive: boolOf(m['callActive']),
      featureCommandSent: boolOf(m['featureCommandSent'], true),
      featureCommandSaved: boolOf(m['featureCommandSaved']),
      simulatorEnabled: boolOf(m['simulatorEnabled']),
      simulatorModel: stringOf(m['simulatorModel']),
      simulatorColor: stringOf(m['simulatorColor']),
      simulatorModels: m['simulatorModels'] is List
          ? (m['simulatorModels'] as List)
                .whereType<Map<dynamic, dynamic>>()
                .map(
                  (Map<dynamic, dynamic> e) => <String, Object?>{
                    'model': e['model'],
                    'name': e['name'],
                    'colors': e['colors'] is List
                        ? (e['colors'] as List).whereType<String>().toList()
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

  /// F94: native cover shown during external
  /// bring-forward is removed only after Dart has
  /// put the destination route on top and a frame
  /// with it has been scheduled.
  static Future<void> destinationFrameReady() async {
    try {
      await _channel.invokeMethod<Object?>(
        'destinationFrameReady',
      );
    } catch (_) {
      // Native side also has a timeout; a missing
      // cover must never block navigation.
    }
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
  // Feature F1: Now Brief.
  static Future<bool> getNowBriefEnabled() =>
      _askBool('getNowBriefEnabled');
  static Future<bool> setNowBriefEnabled(bool value) =>
      _askBool('setNowBriefEnabled', {'value': value});
  // F47: content selection lives inside Open Now Brief
  // (page gear), mirroring the native Content to
  // include + interests/priority settings. Native
  // stores the choice; defaults include every existing
  // card, music included.
  static Future<Map<dynamic, dynamic>?>
  getNowBriefContentSettings() =>
      _channel.invokeMapMethod<dynamic, dynamic>(
        'getNowBriefContentSettings',
      );
  static Future<bool> setNowBriefContentSettings({
    required List<String> included,
    required List<String> prioritized,
    // F77: user-dragged card order + whether it is
    // active (exact page order, ranker stands down).
    List<String>? order,
    bool customOrder = false,
    // F61: decayed interaction stats for the ranker;
    // null keeps the stored stats untouched.
    List<String>? interactions,
  }) => _askBool('setNowBriefContentSettings', {
    'included': included,
    'prioritized': prioritized,
    'order': order,
    'customOrder': customOrder,
    'interactions': interactions,
  });
  static Future<Map<dynamic, dynamic>?> getNowBriefData({
    bool includeWellbeing = true,
  }) =>
      _channel.invokeMapMethod<dynamic, dynamic>(
        'getNowBriefData',
        <String, bool>{'includeWellbeing': includeWellbeing},
      );
  // F54: one-shot now-playing read when the Music card
  // first reaches the viewport.
  // F60: next Samsung Clock morning alarm via the
  // public AlarmManager next-alarm API, package-checked
  // natively; tap opens Samsung Clock.
  static Future<Map<dynamic, dynamic>?> getNowBriefAlarm() =>
      _channel.invokeMapMethod<dynamic, dynamic>(
        'getNowBriefAlarm',
      );
  static Future<bool> openNowBriefAlarm() =>
      _askBool('openNowBriefAlarm');
  static Future<bool> openNowBriefWeather() =>
      _askBool('openNowBriefWeather');
  static Future<Map<dynamic, dynamic>?> getNowBriefMusic() =>
      _channel.invokeMapMethod<dynamic, dynamic>(
        'getNowBriefMusic',
      );
  // F16: device scan runs on its own channel/thread so the
  // Brief page renders phone/weather/usage first and merges
  // devices when the scan lands.
  static Future<List<dynamic>?> getNowBriefDevices() =>
      _channel.invokeListMethod<dynamic>('getNowBriefDevices');
  // F16: weather refresh completes independently; the page
  // shows the cached weather while this is in flight.
  // F66 automatic = entry/30-minute location check:
  // native refetches only when the rounded place moved,
  // weather is stale, or the ward is missing. A plain
  // refresh (tap/grant) always fetches.
  static Future<Map<dynamic, dynamic>?> refreshNowBriefWeather({
    bool automatic = false,
  }) => _channel.invokeMapMethod<dynamic, dynamic>(
    'refreshNowBriefWeather',
    <String, bool>{'automatic': automatic},
  );
  // F19: live Brief page stream (phone battery broadcasts,
  // device events + light rescan, wellbeing). One shared
  // broadcast stream like budsHomeEvents; cancelling the
  // last subscription unregisters native listeners.
  // F21: initial flags let a seconds-later reopen keep
  // listening for real events without re-running the
  // device scan / wellbeing query it just did.
  static Stream<Map<dynamic, dynamic>> nowBriefLiveEvents({
    bool initialDevices = true,
    bool initialWellbeing = true,
    bool initialMusic = true,
  }) {
    return const EventChannel('livebridge/now_brief_live')
        .receiveBroadcastStream(<String, bool>{
          'initialDevices': initialDevices,
          'initialWellbeing': initialWellbeing,
          'initialMusic': initialMusic,
        })
        .map((Object? e) =>
            e is Map ? e.cast<dynamic, dynamic>() : <dynamic, dynamic>{})
        .asBroadcastStream();
  }

  // F24: news cache first, RSS refresh merges over it;
  // a failed fetch returns the same cache. Music rides
  // the F19 live stream as a 'music' patch. F47: the
  // patch always carries a state (real session, or an
  // honest no-playback state with the installed music
  // app to open), so a selected music card never
  // silently disappears. These two only open the
  // original article / the music app.
  static Future<Map<dynamic, dynamic>?> getNowBriefNews(
    String language,
  ) =>
      _channel.invokeMapMethod<dynamic, dynamic>(
        'getNowBriefNews',
        <String, String>{'language': language},
      );
  static Future<Map<dynamic, dynamic>?> refreshNowBriefNews(
    String language, {
    bool force = false,
  }) =>
      _channel.invokeMapMethod<dynamic, dynamic>(
        'refreshNowBriefNews',
        <String, Object>{'language': language, 'force': force},
      );

  // F42: explicit topic choice + on-device learning
  // signals (open/dismiss). Nothing leaves the phone.
  static Future<bool> setNowBriefNewsTopics(
    List<String> topics,
  ) =>
      _askBool('setNowBriefNewsTopics', {'topics': topics});
  static Future<bool> recordNowBriefNewsSignal({
    required String link,
    required List<String> topics,
    required String action,
  }) =>
      _askBool('recordNowBriefNewsSignal', {
        'link': link,
        'topics': topics,
        'action': action,
      });
  static Future<bool> openNowBriefNewsLink(String url) =>
      _askBool('openNowBriefNewsLink', {'url': url});
  static Future<bool> openNowBriefMusicApp(String packageName) =>
      _askBool('openNowBriefMusicApp', {'packageName': packageName});
  // F58: empty package = Automatic. Native validates a
  // non-empty choice against installed music platforms,
  // persists it, and returns the refreshed music state.
  static Future<Map<dynamic, dynamic>?>
  setNowBriefMusicPlatform(String packageName) =>
      _channel.invokeMapMethod<dynamic, dynamic>(
        'setNowBriefMusicPlatform',
        <String, String>{'packageName': packageName},
      );

  // F19: Usage Access is granted in system settings; the
  // wellbeing card tap is the entry point, inside Open
  // Now Brief like every other Brief permission (F5).
  // F27: Energy Score (Samsung Health Data SDK).
  // Cached status paints first; refresh carries the
  // consent request because opening Now Brief is the
  // single permission entry (F5 rule). force=true is
  // the card tap, bypassing the 24h re-ask guard.
  static Future<Map<dynamic, dynamic>?> getNowBriefEnergy() =>
      _channel.invokeMapMethod<dynamic, dynamic>(
        'getNowBriefEnergy',
      );
  static Future<Map<dynamic, dynamic>?> refreshNowBriefEnergy({
    bool requestPermission = false,
    bool force = false,
  }) =>
      _channel.invokeMapMethod<dynamic, dynamic>(
        'refreshNowBriefEnergy',
        <String, bool>{
          'requestPermission': requestPermission,
          'force': force,
        },
      );
  /// F62: decode the mascot video cache file in the
  /// background ahead of platform-view creation.
  static Future<bool> preloadNowBriefEnergyVideo(String level) =>
      _askBool(
        'preloadNowBriefEnergyVideo',
        <String, String>{'level': level},
      );
  static Future<Uint8List?> getNowBriefEnergyIcon(
    String level,
  ) =>
      _channel.invokeMethod<Uint8List>(
        'getNowBriefEnergyIcon',
        <String, String>{'level': level},
      );
  // F79/F83: Health Connect sleep/steps/calories/
  // hydration. Permission is granted inside Samsung
  // Health (Cài đặt → Kết nối sức khỏe → LiveBridge);
  // there is no Health Connect open call.
  static Future<Map<dynamic, dynamic>?> getNowBriefHealth() =>
      _channel.invokeMapMethod<dynamic, dynamic>(
        'getNowBriefHealth',
      );
  static Future<bool> openSamsungHealth() =>
      _askBool('openSamsungHealth');
  static Future<bool> openNowBriefUsageAccess() =>
      _askBool('openNowBriefUsageAccess');
  static Future<bool> markNowBriefOpened() =>
      _askBool('markNowBriefOpened');
  static Future<bool> reshowNowBriefPill() =>
      _askBool('reshowNowBriefPill');
  // Feature F5: single permission entry point, embedded in
  // opening Now Brief. Future Brief permissions plug into
  // this one call, never new settings rows.
  static Future<Map<dynamic, dynamic>?>
  requestNowBriefPermissions({bool forceFine = false}) => _channel
      .invokeMapMethod<dynamic, dynamic>(
        'requestNowBriefPermissions',
        <String, bool>{'forceFine': forceFine},
      );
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
  static Future<bool> getScreenshotNowBarEnabled() =>
      _askBool('getScreenshotNowBarEnabled');
  static Future<bool> setScreenshotNowBarEnabled(bool value) =>
      _askBool('setScreenshotNowBarEnabled', {'value': value});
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
            key: map['key'] is String ? map['key'] as String : '',
            name: map['name'] is String ? map['name'] as String : null,
            kind: map['kind'] is String ? map['kind'] as String : 'GENERIC',
            batteryLevel: battery is num ? battery.toInt() : null,
            headphonesCharging: map['headphonesCharging'] is bool
                ? map['headphonesCharging'] as bool
                : false,
            enabled: map['enabled'] is bool ? map['enabled'] as bool : true,
            themeColorArgb: map['themeColorArgb'] is num
                ? (map['themeColorArgb'] as num).toInt()
                : null,
            deviceThemeColorArgb: map['deviceThemeColorArgb'] is num
                ? (map['deviceThemeColorArgb'] as num).toInt()
                : null,
            themeColorIsUserChoice: map['themeColorIsUserChoice'] is bool
                ? map['themeColorIsUserChoice'] as bool
                : false,
          );
        })
        .where((device) => device.key.isNotEmpty)
        .toList();
  }

  static Future<bool> setNowBarDeviceEnabled(String key, bool value) =>
      _askBool('setNowBarDeviceEnabled', {'key': key, 'value': value});

  // Round 547: per-watch theme colour; null = automatic.
  static Future<bool> setNowBarDeviceThemeColor(String key, int? colorArgb) =>
      _askBool('setNowBarDeviceThemeColor', {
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

  /// F20: exact Samsung device glyph PNG bytes for the
  /// Now Brief device card. Buds resolve per model through
  /// the same SystemUI runtime lookup as the Now Bar pair
  /// icon; Watch/Fit/Ring use Samsung's runtime glyphs.
  /// Null (UNKNOWN Buds, other headphones, unreadable
  /// package) keeps the neutral Material fallback; no
  /// model icon is guessed and no asset is copied.
  static Future<Uint8List?> getNowBriefDeviceIcon({
    required String kind,
    String? model,
    String? name,
    required bool dark,
  }) async {
    try {
      return await _channel.invokeMethod<Uint8List>(
        'getNowBriefDeviceIcon',
        {'kind': kind, 'model': model, 'name': name, 'dark': dark},
      );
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

  /// Round 617: exact Samsung Galaxy Buds / Buds3 menu
  /// icon PNG bytes for a Tùy chỉnh entry; null keeps
  /// the Material fallback.
  static Future<Uint8List?> getBudsEntryIcon(String entry) async {
    try {
      return await _channel.invokeMethod<Uint8List>('getBudsEntryIcon', {
        'entry': entry,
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
      return await _channel.invokeMethod<Uint8List>('getBudsChargingBoltIcon');
    } catch (_) {
      return null;
    }
  }

  static Future<BudsHomeState> getBudsHomeState({bool refresh = false}) =>
      _budsHome('getBudsHomeState', {'refresh': refresh});
  // Round 583: one shared broadcast stream for every
  // listener. Each receiveBroadcastStream() call used to
  // register its own platform handler, so opening a feature
  // page stole the home page's events and cancelling either
  // subscription killed the other. asBroadcastStream keeps
  // exactly one platform listen while anyone is subscribed
  // and re-listens after the last cancel.
  static Stream<BudsHomeState>? _budsHomeEvents;
  static Stream<BudsHomeState> budsHomeEvents() {
    return _budsHomeEvents ??= const EventChannel('livebridge/buds_events')
        .receiveBroadcastStream()
        .map((Object? e) {
          return BudsHomeState.fromMap(
            e is Map ? e.cast<dynamic, dynamic>() : null,
          );
        })
        .asBroadcastStream();
  }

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
