import 'dart:async';

import 'package:flutter/material.dart';

import '../../l10n/app_strings.dart';
import '../../models/app_models.dart';
import '../../platform/livebridge_platform.dart';
import '../../theme/livebridge_tokens.dart';
import '../../utils/livebridge_haptics.dart';
import '../../widgets/notification_color_picker.dart';
import '../../widgets/redesign/lb_detail_screen.dart';
import '../../widgets/redesign/lb_icon.dart';
import '../../widgets/redesign/lb_info_title.dart';
import '../../widgets/redesign/lb_list_component.dart';
import '../../widgets/redesign/lb_modal_bottom_sheet.dart';
import '../../widgets/redesign/lb_selection_indicator.dart';
import '../../widgets/redesign/lb_slider.dart';
import '../../widgets/redesign/lb_toast.dart';
import '../../widgets/redesign/other_headphones_icon.dart';
import '../../widgets/watch_color_catalog_picker.dart';
import 'buds_home_screen.dart';

class RulesNetworkConnectionsScreen extends StatefulWidget {
  const RulesNetworkConnectionsScreen({super.key});

  @override
  State<RulesNetworkConnectionsScreen> createState() =>
      _RulesNetworkConnectionsScreenState();
}

class _RulesNetworkConnectionsScreenState
    extends State<RulesNetworkConnectionsScreen> {
  static const int _thresholdStepBytesPerSecond = 8 * 1024;
  static const int _thresholdMaxBytesPerSecond = 1024 * 1024;

  bool _vpnEnabled = true;
  bool _vpnLockscreenOnly = false;
  // Default OFF until the user turns it on (Round 399); the
  // stored value replaces this as soon as state loads.
  bool _externalDevicesEnabled = false;
  bool _ignoreDebuggingDevices = false;
  List<NowBarDevice> _nowBarDevices = const <NowBarDevice>[];
  String _batteryWidgetStatus = 'unavailable';
  int _nowBarDeviceRefreshGeneration = 0;
  Timer? _nowBarDevicePollTimer;
  int _nowBarDeviceEmptyScans = 0;
  // Round 557: Watch keys with a one-tap colour capture
  // in flight, so the row shows progress instead of
  // inviting a second tap.
  final Set<String> _capturingWatchColourKeys = <String>{};
  // Round 590: automatic capture guardrails. A Watch whose
  // colour is unknown is captured automatically when it
  // (re)connects or its colour picker opens, never on every
  // 2s poll: one attempt per Watch per cooldown, and the
  // native side still refuses during calls / while Buds
  // holds a classic profile.
  final Map<String, DateTime> _autoWatchColourAttemptAt =
      <String, DateTime>{};
  Set<String>? _knownWatchKeys;
  // Round 573: circular refresh button at the end of the
  // Samsung Battery widget row; one full turn per tap.
  bool _refreshingBatteryWidget = false;
  double _batteryWidgetRefreshTurns = 0;
  bool _networkSpeedEnabled = false;
  bool _networkSpeedHideWhenLocked = false;
  bool _savingHideWhenLocked = false;
  int _networkSpeedThresholdBytesPerSecond = 0;
  double _networkSpeedSliderValue = 0;
  NetworkSpeedDisplayMode _networkSpeedDisplayMode =
      NetworkSpeedDisplayMode.total;
  bool _networkSpeedPrioritizeUpload = false;
  bool _networkSpeedChipBackgroundDisabled = false;
  bool _networkSpeedRegularNotificationEnabled = false;
  bool _networkSpeedDailyUsageEnabled = false;
  int _networkSpeedNotificationColorArgb = defaultNotificationColorArgb;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      unawaited(_loadState());
    });
  }

  @override
  void dispose() {
    _nowBarDevicePollTimer?.cancel();
    super.dispose();
  }

  // Round 401: while the master toggle is on, keep watching
  // connections continuously. A Buds pair that connects
  // appears in this list right away (still switched OFF
  // until the user enables it); one that disconnects leaves
  // after two empty scans, so a transient profile-proxy flap
  // does not flicker the list.
  void _syncNowBarDevicePolling() {
    _nowBarDevicePollTimer?.cancel();
    _nowBarDevicePollTimer = null;
    if (!_externalDevicesEnabled) {
      return;
    }
    _nowBarDevicePollTimer = Timer.periodic(
      const Duration(seconds: 2),
      (_) => unawaited(_pollNowBarDevices()),
    );
  }

  Future<void> _pollNowBarDevices() async {
    if (!mounted || !_externalDevicesEnabled) {
      return;
    }
    // Do not scan Bluetooth on the main thread while another
    // page (Galaxy Buds) covers this one; scrolling there was
    // stuttering every poll tick.
    if (!(ModalRoute.of(context)?.isCurrent ?? true)) {
      return;
    }
    try {
      final List<NowBarDevice> devices =
          await LiveBridgePlatform.getNowBarDevices();
      if (!mounted || !_externalDevicesEnabled) {
        return;
      }
      if (devices.isEmpty && _nowBarDevices.isNotEmpty) {
        _nowBarDeviceEmptyScans++;
        if (_nowBarDeviceEmptyScans < 2) {
          return;
        }
      } else {
        _nowBarDeviceEmptyScans = 0;
      }
      final String status =
          await LiveBridgePlatform.getSamsungBatteryWidgetStatus();
      if (!mounted) return;
      final Set<String> watchKeys = devices
          .where(
            (NowBarDevice d) =>
                d.kind == 'WATCH' ||
                (d.kind == 'BAND' &&
                    ((d.name?.contains('Fit3') ?? false) ||
                        (d.name?.contains('Fit4') ?? false))),
          )
          .map((NowBarDevice d) => d.key)
          .toSet();
      final Set<String>? knownWatchKeys = _knownWatchKeys;
      _knownWatchKeys = watchKeys;
      setState(() {
        _nowBarDevices = devices;
        _batteryWidgetStatus = status;
      });
      // Round 590: a Watch that just (re)connected while
      // this screen is open gets its colour captured
      // automatically. The first observation only seeds
      // the known set, so merely opening the screen never
      // cycles a Watch that was already connected.
      if (knownWatchKeys != null) {
        for (final NowBarDevice device in devices) {
          if ((device.kind == 'WATCH' ||
                  (device.kind == 'BAND' &&
                      ((device.name?.contains('Fit3') ?? false) ||
                          (device.name?.contains('Fit4') ??
                              false)))) &&
              device.deviceThemeColorArgb == null &&
              !knownWatchKeys.contains(device.key)) {
            unawaited(
              _startWatchColourCapture(device, automatic: true),
            );
          }
        }
      }
    } catch (_) {}
  }

  Future<void> _loadState() async {
    try {
      final Future<bool> vpnEnabledFuture =
          LiveBridgePlatform.getSmartVpnEnabled();
      final Future<bool> vpnLockscreenOnlyFuture =
          LiveBridgePlatform.getSmartVpnLockscreenOnly();
      final Future<bool> externalDevicesEnabledFuture =
          LiveBridgePlatform.getSmartExternalDevicesEnabled();
      final Future<bool> ignoreDebuggingFuture =
          LiveBridgePlatform.getSmartExternalDevicesIgnoreDebugging();
      final Future<List<NowBarDevice>> nowBarDevicesFuture =
          LiveBridgePlatform.getNowBarDevices();
      final Future<String> batteryWidgetStatusFuture =
          LiveBridgePlatform.getSamsungBatteryWidgetStatus();
      final Future<bool> networkSpeedEnabledFuture =
          LiveBridgePlatform.getNetworkSpeedEnabled();
      final hideWhenLockedFuture =
          LiveBridgePlatform.getNetworkSpeedHideWhenLocked();
      final Future<int> networkSpeedThresholdFuture =
          LiveBridgePlatform.getNetworkSpeedMinThresholdBytesPerSecond();
      final Future<String> networkSpeedDisplayModeFuture =
          LiveBridgePlatform.getNetworkSpeedDisplayMode();
      final Future<bool> networkSpeedPrioritizeUploadFuture =
          LiveBridgePlatform.getNetworkSpeedPrioritizeUpload();
      final Future<bool> networkSpeedChipBackgroundDisabledFuture =
          LiveBridgePlatform.getNetworkSpeedChipBackgroundDisabled();
      final Future<bool> networkSpeedRegularNotificationFuture =
          LiveBridgePlatform.getNetworkSpeedRegularNotificationEnabled();
      final Future<bool> networkSpeedDailyUsageFuture =
          LiveBridgePlatform.getNetworkSpeedDailyUsageEnabled();
      final Future<int> networkSpeedNotificationColorFuture =
          LiveBridgePlatform.getNetworkSpeedNotificationColorArgb();

      final bool vpnEnabled = await vpnEnabledFuture;
      final bool vpnLockscreenOnly = await vpnLockscreenOnlyFuture;
      final bool externalDevicesEnabled = await externalDevicesEnabledFuture;
      final bool ignoreDebuggingDevices = await ignoreDebuggingFuture;
      final List<NowBarDevice> nowBarDevices = await nowBarDevicesFuture;
      final String batteryWidgetStatus = await batteryWidgetStatusFuture;
      final bool networkSpeedEnabled = await networkSpeedEnabledFuture;
      final hideWhenLocked = await hideWhenLockedFuture;
      final int networkSpeedThresholdBytesPerSecond =
          await networkSpeedThresholdFuture;
      final String networkSpeedDisplayMode =
          await networkSpeedDisplayModeFuture;
      final bool networkSpeedPrioritizeUpload =
          await networkSpeedPrioritizeUploadFuture;
      final bool networkSpeedChipBackgroundDisabled =
          await networkSpeedChipBackgroundDisabledFuture;
      final bool networkSpeedRegularNotificationEnabled =
          await networkSpeedRegularNotificationFuture;
      final bool networkSpeedDailyUsageEnabled =
          await networkSpeedDailyUsageFuture;
      final int networkSpeedNotificationColor =
          await networkSpeedNotificationColorFuture;

      if (!mounted) {
        return;
      }

      final int normalizedThreshold = networkSpeedThresholdBytesPerSecond.clamp(
        0,
        _thresholdMaxBytesPerSecond,
      );

      setState(() {
        _vpnEnabled = vpnEnabled;
        _vpnLockscreenOnly = vpnLockscreenOnly;
        _externalDevicesEnabled = externalDevicesEnabled;
        _ignoreDebuggingDevices = ignoreDebuggingDevices;
        _nowBarDevices = nowBarDevices;
        _batteryWidgetStatus = batteryWidgetStatus;
        _networkSpeedEnabled = networkSpeedEnabled;
        _networkSpeedHideWhenLocked = hideWhenLocked;
        _networkSpeedThresholdBytesPerSecond =
            networkSpeedThresholdBytesPerSecond.clamp(
              0,
              _thresholdMaxBytesPerSecond,
            );
        _networkSpeedSliderValue = _sliderPositionForBytesPerSecond(
          normalizedThreshold,
        );
        _networkSpeedDisplayMode = NetworkSpeedDisplayModeId.from(
          networkSpeedDisplayMode,
        );
        _networkSpeedPrioritizeUpload = networkSpeedPrioritizeUpload;
        _networkSpeedChipBackgroundDisabled =
            networkSpeedChipBackgroundDisabled;
        _networkSpeedRegularNotificationEnabled =
            networkSpeedRegularNotificationEnabled;
        _networkSpeedDailyUsageEnabled = networkSpeedDailyUsageEnabled;
        _networkSpeedNotificationColorArgb = _opaqueNotificationColor(
          networkSpeedNotificationColor,
        );
      });
      if (externalDevicesEnabled) {
        unawaited(_refreshNowBarDevices());
      }
      _knownWatchKeys = nowBarDevices
          .where(
            (NowBarDevice d) =>
                d.kind == 'WATCH' ||
                (d.kind == 'BAND' &&
                    ((d.name?.contains('Fit3') ?? false) ||
                        (d.name?.contains('Fit4') ?? false))),
          )
          .map((NowBarDevice d) => d.key)
          .toSet();
      _syncNowBarDevicePolling();
    } catch (_) {}
  }

  Future<void> _setVpnEnabled(bool value) async {
    if (value == _vpnEnabled) {
      return;
    }
    setState(() => _vpnEnabled = value);
    await LiveBridgePlatform.setSmartVpnEnabled(value);
  }

  Future<void> _setVpnLockscreenOnly(bool value) async {
    if (value == _vpnLockscreenOnly) {
      return;
    }
    setState(() => _vpnLockscreenOnly = value);
    await LiveBridgePlatform.setSmartVpnLockscreenOnly(value);
  }

  Future<void> _refreshNowBarDevices() async {
    final int generation = ++_nowBarDeviceRefreshGeneration;
    // Round 397: after a fresh install/data clear the first
    // list load can run before Bluetooth permission is granted
    // and before the headset/A2DP profile proxies bind, so it
    // comes back empty. Re-scan right away and a few times
    // over the next seconds; each result replaces the list in
    // place, no need to leave and re-enter the screen.
    const List<Duration> delays = <Duration>[
      Duration.zero,
      Duration(milliseconds: 400),
      Duration(milliseconds: 1200),
      Duration(milliseconds: 2500),
    ];
    for (final Duration delay in delays) {
      if (delay > Duration.zero) {
        await Future<void>.delayed(delay);
      }
      if (!mounted ||
          generation != _nowBarDeviceRefreshGeneration ||
          !_externalDevicesEnabled) {
        return;
      }
      try {
        final List<NowBarDevice> devices =
            await LiveBridgePlatform.getNowBarDevices();
        if (!mounted ||
            generation != _nowBarDeviceRefreshGeneration ||
            !_externalDevicesEnabled) {
          return;
        }
        // Keep the last non-empty list through a transient
        // empty scan (profile proxy flap) inside this window.
        if (devices.isNotEmpty || _nowBarDevices.isEmpty) {
          setState(() => _nowBarDevices = devices);
        }
      } catch (_) {}
    }
  }

  Future<void> _setExternalDevicesEnabled(bool value) async {
    if (value == _externalDevicesEnabled) {
      return;
    }
    setState(() {
      _externalDevicesEnabled = value;
      // Round 576: turning the master off hides every
      // device island at once; turning it back on starts
      // from a fresh scan instead of flashing stale rows.
      _nowBarDevices = const <NowBarDevice>[];
      _nowBarDeviceEmptyScans = 0;
    });
    if (!value) {
      _nowBarDeviceRefreshGeneration++;
    }
    _syncNowBarDevicePolling();
    await LiveBridgePlatform.setSmartExternalDevicesEnabled(value);
    if (value) {
      // The connected-devices capsule reads names and connection
      // state from the Bluetooth stack (Android 12+ runtime
      // permission); ask for it right where the feature is enabled.
      await LiveBridgePlatform.requestBluetoothConnectPermission();
      await _refreshNowBarDevices();
    }
  }

  Future<void> _setIgnoreDebuggingDevices(bool value) async {
    if (value == _ignoreDebuggingDevices) {
      return;
    }
    setState(() => _ignoreDebuggingDevices = value);
    await LiveBridgePlatform.setSmartExternalDevicesIgnoreDebugging(value);
  }

  Future<void> _setNowBarDeviceEnabled(
    NowBarDevice device,
    bool value,
  ) async {
    setState(() {
      _nowBarDevices = _nowBarDevices
          .map(
            (NowBarDevice item) =>
                item.key == device.key ? item.copyWith(enabled: value) : item,
          )
          .toList();
    });
    await LiveBridgePlatform.setNowBarDeviceEnabled(device.key, value);
  }

  // Round 571: no free-form Watch colour. The picker is
  // device colour, an official colour from the 18 Galaxy
  // Watch lines (strap colours included), or default blue.
  Future<void> _openWatchThemeColorPicker(
    NowBarDevice tappedDevice,
  ) async {
    // Round 589: the sheet is a snapshot and device polling
    // pauses while it is open, so refresh once first and
    // preview the freshest detected device colour instead
    // of the row's possibly stale one.
    await _pollNowBarDevices();
    if (!mounted) {
      return;
    }
    final NowBarDevice device = _nowBarDevices.firstWhere(
      (NowBarDevice item) => item.key == tappedDevice.key,
      orElse: () => tappedDevice,
    );
    // Round 590: opening the picker is the moment the
    // owner looks at "Màu thiết bị", so detect the real
    // colour automatically instead of sending them back
    // out to a manual capture row. Native safety rails
    // (call / Buds profile) still apply; the sheet polls
    // and recolours the preview in place when it lands.
    if (device.deviceThemeColorArgb == null &&
        (device.kind == 'WATCH' ||
            (device.name?.contains('Fit3') ?? false) ||
            (device.name?.contains('Fit4') ?? false))) {
      await _startWatchColourCapture(device, automatic: true);
      if (!mounted) {
        return;
      }
    }
    final WatchColorSelection? selection =
        await showLbModalBottomSheet<WatchColorSelection>(
      context: context,
      builder: (BuildContext context) {
        final bool isFit = device.kind == 'BAND';
        return WatchColorCatalogPickerSheet(
          currentColorArgb: device.themeColorArgb,
          deviceColorArgb: device.deviceThemeColorArgb,
          isUserChoice: device.themeColorIsUserChoice,
          refreshDeviceColorArgb: () =>
              _refreshWatchDeviceColor(device.key),
          title: isFit
              ? 'Màu Now Bar vòng đeo'
              : 'Màu Now Bar đồng hồ',
          catalog: isFit ? fitColorCatalog : watchColorCatalog,
          catalogTitle: isFit
              ? 'Custom theo màu 7 dòng Galaxy Fit / Gear Fit'
              : 'Custom theo màu dây mặc định 18 dòng Galaxy Watch\n(chấm màu là dây; nhãn ghi Vỏ · Dây)',
          deviceNoun: isFit ? 'vòng đeo' : 'đồng hồ',
        );
      },
    );
    if (selection == null || !mounted) {
      return;
    }
    unawaited(LiveBridgeHaptics.selection());
    await LiveBridgePlatform.setNowBarDeviceThemeColor(
      device.key,
      selection.colorArgb,
    );
    await _refreshNowBarDevices();
  }

  // Round 639: custom Now Bar colour is for the Galaxy
  // Buds line only. Tai nghe khác keeps the default blue
  // and has no colour row. Free HSV/hex picker; native
  // flips the white Buds glyph to black on light discs.
  Future<void> _openBudsThemeColorPicker(
    NowBarDevice device,
  ) async {
    final int? selectedColor = await showLbModalBottomSheet<int>(
      context: context,
      builder: (BuildContext context) {
        return NotificationColorPickerSheet(
          title: 'Màu Now Bar Galaxy Buds',
          doneLabel: AppStrings.of(context).save,
          initialColorArgb:
              device.themeColorArgb ?? watchDefaultBlueArgb,
        );
      },
    );
    if (selectedColor == null || !mounted) {
      return;
    }
    unawaited(LiveBridgeHaptics.selection());
    await LiveBridgePlatform.setNowBarDeviceThemeColor(
      device.key,
      _opaqueNotificationColor(selectedColor),
    );
    await _refreshNowBarDevices();
  }

  // Round 590: automatic Watch colour capture. Native
  // side cycles only this Watch's classic profiles for a
  // few seconds so its Easy Setup frame can be captured,
  // then reconnects; it refuses during calls and while
  // another device (Buds) holds a classic profile.
  // Automatic attempts are cooled down per Watch so a
  // colour that cannot be captured never cycles the
  // Watch repeatedly.
  Future<String> _startWatchColourCapture(
    NowBarDevice device, {
    required bool automatic,
  }) async {
    if (device.deviceThemeColorArgb != null) {
      return 'already-known';
    }
    if (_capturingWatchColourKeys.contains(device.key)) {
      return 'busy';
    }
    if (automatic) {
      final DateTime? last =
          _autoWatchColourAttemptAt[device.key];
      if (last != null &&
          DateTime.now().difference(last) <
              const Duration(minutes: 5)) {
        return 'busy';
      }
      _autoWatchColourAttemptAt[device.key] = DateTime.now();
    }
    if (mounted) {
      setState(() => _capturingWatchColourKeys.add(device.key));
    }
    String status = 'unsupported';
    try {
      status = await LiveBridgePlatform.captureNowBarWatchColour(
        device.key,
      );
    } catch (_) {}
    if (status == 'in-call') {
      // A call is transient: let the next picker open or
      // reconnect retry instead of cooling down for 5 min.
      _autoWatchColourAttemptAt.remove(device.key);
    }
    if (status == 'started' || status == 'busy') {
      // Capture + reconnect takes up to ~20s; keep the
      // progress state that long, polling refreshes the
      // colour as soon as the code lands.
      unawaited(
        Future<void>.delayed(const Duration(seconds: 20), () {
          if (!mounted) return;
          setState(
            () => _capturingWatchColourKeys.remove(device.key),
          );
          unawaited(_refreshNowBarDevices());
        }),
      );
    } else if (mounted) {
      setState(
        () => _capturingWatchColourKeys.remove(device.key),
      );
      if (status == 'already-known') {
        unawaited(_refreshNowBarDevices());
      }
    }
    return status;
  }

  // Round 590: device polling pauses while the picker
  // sheet is open (its route is not current), so the sheet
  // asks through here; this also keeps the island row
  // behind it in sync once the colour lands.
  Future<int?> _refreshWatchDeviceColor(String key) async {
    try {
      final List<NowBarDevice> devices =
          await LiveBridgePlatform.getNowBarDevices();
      if (!mounted) return null;
      NowBarDevice? match;
      for (final NowBarDevice device in devices) {
        if (device.key == key) match = device;
      }
      if (devices.isNotEmpty) {
        setState(() => _nowBarDevices = devices);
      }
      final int? color = match?.deviceThemeColorArgb;
      if (color != null &&
          _capturingWatchColourKeys.contains(key)) {
        setState(() => _capturingWatchColourKeys.remove(key));
      }
      return color;
    } catch (_) {
      return null;
    }
  }

  Future<void> _refreshBatteryWidget() async {
    if (_refreshingBatteryWidget ||
        !_externalDevicesEnabled ||
        _batteryWidgetStatus == 'unavailable') {
      return;
    }
    unawaited(LiveBridgeHaptics.selection());
    setState(() {
      _refreshingBatteryWidget = true;
      _batteryWidgetRefreshTurns += 1;
    });
    try {
      await LiveBridgePlatform.requestSamsungBatteryWidgetBind();
      await _pollNowBarDevices();
      await Future<void>.delayed(const Duration(milliseconds: 650));
    } catch (_) {
    } finally {
      if (mounted) {
        setState(() => _refreshingBatteryWidget = false);
      }
    }
  }

  Future<void> _setNetworkSpeedEnabled(bool value) async {
    if (value == _networkSpeedEnabled) {
      return;
    }
    setState(() => _networkSpeedEnabled = value);
    await LiveBridgePlatform.setNetworkSpeedEnabled(value);
  }

  Future<void> _setHideWhenLocked(bool value) async {
    if (_savingHideWhenLocked || value == _networkSpeedHideWhenLocked) return;
    setState(() => _savingHideWhenLocked = true);
    try {
      final saved = await LiveBridgePlatform.setNetworkSpeedHideWhenLocked(
        value,
      );
      if (!saved) {
        throw StateError("Setting was not saved");
      }
      if (mounted) setState(() => _networkSpeedHideWhenLocked = value);
    } catch (_) {
      if (mounted) {
        showLbToast(context, message: AppStrings.of(context).settingsSaveError);
      }
    } finally {
      if (mounted) setState(() => _savingHideWhenLocked = false);
    }
  }

  Future<void> _setNetworkSpeedThresholdBytesPerSecond(int value) async {
    final int normalized = value.clamp(0, _thresholdMaxBytesPerSecond);
    if (_networkSpeedThresholdBytesPerSecond != normalized && mounted) {
      setState(() => _networkSpeedThresholdBytesPerSecond = normalized);
    }
    await LiveBridgePlatform.setNetworkSpeedMinThresholdBytesPerSecond(
      normalized,
    );
  }

  Future<void> _setNetworkSpeedDisplayMode(
    NetworkSpeedDisplayMode value,
  ) async {
    if (value == _networkSpeedDisplayMode) {
      return;
    }
    setState(() => _networkSpeedDisplayMode = value);
    await LiveBridgePlatform.setNetworkSpeedDisplayMode(value.id);
  }

  Future<void> _setNetworkSpeedPrioritizeUpload(bool value) async {
    if (value == _networkSpeedPrioritizeUpload) {
      return;
    }
    setState(() => _networkSpeedPrioritizeUpload = value);
    await LiveBridgePlatform.setNetworkSpeedPrioritizeUpload(value);
  }

  Future<void> _setNetworkSpeedChipBackgroundDisabled(bool value) async {
    if (value == _networkSpeedChipBackgroundDisabled) {
      return;
    }
    setState(() => _networkSpeedChipBackgroundDisabled = value);
    await LiveBridgePlatform.setNetworkSpeedChipBackgroundDisabled(value);
  }

  Future<void> _setNetworkSpeedRegularNotificationEnabled(bool value) async {
    if (value == _networkSpeedRegularNotificationEnabled) {
      return;
    }
    setState(() => _networkSpeedRegularNotificationEnabled = value);
    await LiveBridgePlatform.setNetworkSpeedRegularNotificationEnabled(value);
  }

  Future<void> _setNetworkSpeedDailyUsageEnabled(bool value) async {
    if (value == _networkSpeedDailyUsageEnabled) {
      return;
    }
    setState(() => _networkSpeedDailyUsageEnabled = value);
    await LiveBridgePlatform.setNetworkSpeedDailyUsageEnabled(value);
  }

  Future<void> _setNetworkSpeedNotificationColorArgb(int value) async {
    final int normalized = _opaqueNotificationColor(value);
    if (normalized == _networkSpeedNotificationColorArgb) {
      return;
    }
    setState(() => _networkSpeedNotificationColorArgb = normalized);
    await LiveBridgePlatform.setNetworkSpeedNotificationColorArgb(normalized);
  }

  Future<void> _openNetworkSpeedColorPicker(AppStrings strings) async {
    final int? selectedColor = await showLbModalBottomSheet<int>(
      context: context,
      builder: (BuildContext context) {
        return NotificationColorPickerSheet(
          title: strings.selectNotificationColorTitle,
          doneLabel: strings.save,
          initialColorArgb: _networkSpeedNotificationColorArgb,
        );
      },
    );
    if (selectedColor == null) {
      return;
    }
    unawaited(LiveBridgeHaptics.selection());
    unawaited(_setNetworkSpeedNotificationColorArgb(selectedColor));
  }

  void _resetNetworkSpeedNotificationColor() {
    if (_networkSpeedNotificationColorArgb == defaultNotificationColorArgb) {
      return;
    }
    unawaited(LiveBridgeHaptics.warning());
    unawaited(
      _setNetworkSpeedNotificationColorArgb(defaultNotificationColorArgb),
    );
  }

  Future<void> _openDisplayModeSheet(AppStrings strings) async {
    final NetworkSpeedDisplayMode? selected =
        await showLbModalBottomSheet<NetworkSpeedDisplayMode>(
          context: context,
          builder: (BuildContext context) {
            return _SingleSelectSheet<NetworkSpeedDisplayMode>(
              title: strings.networkSpeedDisplayContentTitle,
              selectedValue: _networkSpeedDisplayMode,
              options: <_SheetOption<NetworkSpeedDisplayMode>>[
                _SheetOption<NetworkSpeedDisplayMode>(
                  value: NetworkSpeedDisplayMode.total,
                  label: strings.networkSpeedDisplayModeTotal,
                ),
                _SheetOption<NetworkSpeedDisplayMode>(
                  value: NetworkSpeedDisplayMode.upload,
                  label: strings.networkSpeedDisplayModeUpload,
                ),
                _SheetOption<NetworkSpeedDisplayMode>(
                  value: NetworkSpeedDisplayMode.download,
                  label: strings.networkSpeedDisplayModeDownload,
                ),
              ],
            );
          },
        );
    if (selected == null) {
      return;
    }
    unawaited(LiveBridgeHaptics.selection());
    unawaited(_setNetworkSpeedDisplayMode(selected));
  }

  int _snapThresholdBytesPerSecond(double sliderValue) {
    return (sliderValue.round() * _thresholdStepBytesPerSecond)
        .clamp(0, _thresholdMaxBytesPerSecond)
        .toInt();
  }

  double _sliderPositionForBytesPerSecond(int bytesPerSecond) {
    return (bytesPerSecond / _thresholdStepBytesPerSecond)
        .clamp(0, _thresholdMaxBytesPerSecond / _thresholdStepBytesPerSecond)
        .toDouble();
  }

  String _formatNetworkSpeedBytesPerSecond(int bytesPerSecond) {
    final int value = bytesPerSecond.clamp(0, 1 << 31).toInt();
    if (value <= 0) {
      return AppStrings.of(context).networkSpeedThresholdAlways;
    }
    if (value < 1024 * 1024) {
      return _formatCompactNetworkSpeedValue(value / 1024, 'kB/s');
    }
    if (value < 1024 * 1024 * 1024) {
      return _formatCompactNetworkSpeedValue(value / (1024 * 1024), 'MB/s');
    }
    return _formatCompactNetworkSpeedValue(
      value / (1024 * 1024 * 1024),
      'GB/s',
    );
  }

  String _formatCompactNetworkSpeedValue(double value, String suffix) {
    final String formatted = value < 10
        ? value.toStringAsFixed(1)
        : value.toStringAsFixed(0);
    return '$formatted $suffix';
  }

  int _opaqueNotificationColor(int colorArgb) {
    return 0xFF000000 | (colorArgb & 0x00FFFFFF);
  }

  String _formatNotificationColorHex(int colorArgb) {
    final int rgb = colorArgb & 0x00FFFFFF;
    return '#${rgb.toRadixString(16).padLeft(6, '0').toUpperCase()}';
  }

  String _networkSpeedDisplayModeLabel(
    AppStrings strings,
    NetworkSpeedDisplayMode mode,
  ) {
    switch (mode) {
      case NetworkSpeedDisplayMode.total:
        return strings.networkSpeedDisplayModeTotal;
      case NetworkSpeedDisplayMode.upload:
        return strings.networkSpeedDisplayModeUpload;
      case NetworkSpeedDisplayMode.download:
        return strings.networkSpeedDisplayModeDownload;
    }
  }

  @override
  Widget build(BuildContext context) {
    final AppStrings strings = AppStrings.of(context);
    final LbPalette palette = LbPalette.of(context);
    final double sliderMax =
        _thresholdMaxBytesPerSecond / _thresholdStepBytesPerSecond;

    final List<LbListItemData> primaryItems = <LbListItemData>[
      LbListItemData(
        title: strings.vpnsTitle,
        description: strings.vpnsDescription,
        showChevron: false,
        toggleValue: _vpnEnabled,
        onToggle: (bool value) {
          unawaited(_setVpnEnabled(value));
        },
        onTap: () {
          final bool nextValue = !_vpnEnabled;
          unawaited(LiveBridgeHaptics.toggle(nextValue));
          unawaited(_setVpnEnabled(nextValue));
        },
      ),
      LbListItemData(
        title: strings.smartVpnLockscreenOnlyTitle,
        description: strings.smartVpnLockscreenOnlySubtitle,
        showChevron: false,
        enabled: _vpnEnabled,
        toggleValue: _vpnLockscreenOnly,
        onToggle: _vpnEnabled
            ? (bool value) {
                unawaited(_setVpnLockscreenOnly(value));
              }
            : null,
        onTap: _vpnEnabled
            ? () {
                final bool nextValue = !_vpnLockscreenOnly;
                unawaited(LiveBridgeHaptics.toggle(nextValue));
                unawaited(_setVpnLockscreenOnly(nextValue));
              }
            : null,
      ),
      LbListItemData(
        title: strings.externalDevicesTitle,
        description: strings.externalDevicesDescription,
        showChevron: false,
        toggleValue: _externalDevicesEnabled,
        onToggle: (bool value) {
          unawaited(_setExternalDevicesEnabled(value));
        },
        onTap: () {
          final bool nextValue = !_externalDevicesEnabled;
          unawaited(LiveBridgeHaptics.toggle(nextValue));
          unawaited(_setExternalDevicesEnabled(nextValue));
        },
      ),
      if (_externalDevicesEnabled)
        LbListItemData(
        title: strings.ignoreDebuggingDevicesTitle,
        description: strings.ignoreDebuggingDevicesDescription,
        showChevron: false,
        toggleValue: _ignoreDebuggingDevices,
        enabled: _externalDevicesEnabled,
        onToggle: _externalDevicesEnabled
            ? (bool value) {
                unawaited(_setIgnoreDebuggingDevices(value));
              }
            : null,
        onTap: _externalDevicesEnabled
            ? () {
                final bool nextValue = !_ignoreDebuggingDevices;
                unawaited(LiveBridgeHaptics.toggle(nextValue));
                unawaited(_setIgnoreDebuggingDevices(nextValue));
              }
            : null,
      ),
    ];

    // Round 573: separate islands per device family, as
    // approved in the demo. Watch island carries its toggle,
    // Now Bar colour and the Samsung Battery widget row with
    // a circular refresh button at the end; Buds island
    // carries its toggle and Galaxy Buds customisation.
    // Other connected kinds keep their own island so no
    // existing toggle is lost.
    String kindLabel(String kind) => switch (kind) {
      'WATCH' => 'Đồng hồ',
      'BUDS' => 'Tai nghe',
      'BAND' => 'Vòng đeo',
      'RING' => 'Nhẫn',
      'GLASSES' => 'Kính',
      'HEADPHONES' => 'Tai nghe khác',
      'SPEAKER' => 'Loa',
      'PHONE' => 'Điện thoại',
      _ => 'Thiết bị',
    };

    IconData kindIcon(String kind) => switch (kind) {
      'WATCH' || 'BAND' => Icons.watch_outlined,
      'BUDS' => Icons.headphones_outlined,
      // Round 637: fallback only; the island disc below
      // renders Cường's supplied PNG for Tai nghe khác.
      'HEADPHONES' => Icons.earbuds,
      'SPEAKER' => Icons.speaker_outlined,
      'PHONE' => Icons.smartphone_outlined,
      _ => Icons.bluetooth_outlined,
    };

    Widget deviceDisc(NowBarDevice device) {
      // Round 639: Buds disc previews its custom colour
      // (or default blue) with the same black-glyph flip
      // on light colours as the native pill. Tai nghe
      // khác stays on the neutral island disc: default
      // blue pill, no custom colour.
      final bool themedDisc =
          device.kind == 'WATCH' ||
          device.kind == 'BAND' ||
          device.kind == 'BUDS';
      final Color background = themedDisc
          ? Color(device.themeColorArgb ?? watchDefaultBlueArgb)
          : palette.surfaceSoft;
      final Color foreground = device.kind == 'BUDS'
          ? (background.computeLuminance() > 0.30
                ? Colors.black
                : Colors.white)
          : themedDisc
          ? (background.computeLuminance() > 0.45
                ? Colors.black
                : Colors.white)
          : palette.accent;
      return Container(
        width: LbSpacing.listLeadingSize,
        height: LbSpacing.listLeadingSize,
        decoration: BoxDecoration(
          color: background,
          borderRadius: BorderRadius.circular(12),
        ),
        child: device.kind == 'HEADPHONES'
            ? Center(
                child: OtherHeadphonesIcon(
                  size: 21,
                  color: foreground,
                ),
              )
            : Icon(kindIcon(device.kind), size: 21, color: foreground),
      );
    }

    LbListItemData deviceToggleItem(NowBarDevice device) {
      // Round 643/644: measured-only ETA beside the
      // percent; học N/7 occupies its slot until that
      // pair's own drain is timed.
      final int? eta = device.headphonesEtaMinutes;
      final int? learning = device.headphonesEtaLearningProgress;
      final String etaLabel = eta == null
          ? learning == null
                ? ''
                : ' · học $learning/7'
          : eta < 60
          ? ' ≈ ${eta}p'
          : eta % 60 == 0
          ? ' ≈ ${eta ~/ 60}h'
          : ' ≈ ${eta ~/ 60}h ${eta % 60}p';
      return LbListItemData(
        title: device.name ?? kindLabel(device.kind),
        subtitle: device.batteryLevel != null
            ? '${kindLabel(device.kind)} · ${device.batteryLevel}%'
                  '$etaLabel'
            : kindLabel(device.kind),
        showChevron: false,
        enabled: _externalDevicesEnabled,
        leadingChild: deviceDisc(device),
        toggleValue: device.enabled,
        onToggle: _externalDevicesEnabled
            ? (bool value) {
                unawaited(_setNowBarDeviceEnabled(device, value));
              }
            : null,
        onTap: _externalDevicesEnabled
            ? () {
                final bool nextValue = !device.enabled;
                unawaited(LiveBridgeHaptics.toggle(nextValue));
                unawaited(_setNowBarDeviceEnabled(device, nextValue));
              }
            : null,
      );
    }

    LbListItemData batteryWidgetItem({String noun = 'đồng hồ'}) {
      final bool canRefresh =
          _externalDevicesEnabled &&
          _batteryWidgetStatus != 'unavailable' &&
          !_refreshingBatteryWidget;
      return LbListItemData(
        title: 'Pin qua widget Samsung',
        subtitle: switch (_batteryWidgetStatus) {
          'ready' => 'Đang nhận % pin $noun',
          'bound' => 'Đã bind widget Pin danh sách, đang chờ % pin $noun',
          'unbound' =>
            'Bấm nút xoay để đồng ý bind widget Pin danh sách, chạy ẩn',
          _ => 'Máy này không có widget Pin Samsung',
        },
        showChevron: false,
        enabled:
            _externalDevicesEnabled &&
            _batteryWidgetStatus != 'unavailable',
        trailingWidgetWidth: 44,
        trailingWidget: Material(
          color: palette.surfaceSoft,
          shape: CircleBorder(
            side: BorderSide(color: palette.recentSeparator),
          ),
          clipBehavior: Clip.antiAlias,
          child: IconButton(
            tooltip: 'Làm mới pin $noun',
            onPressed: canRefresh
                ? () => unawaited(_refreshBatteryWidget())
                : null,
            icon: AnimatedRotation(
              turns: _batteryWidgetRefreshTurns,
              duration: const Duration(milliseconds: 650),
              curve: Curves.easeOutCubic,
              child: LbIcon(
                symbol: LbIconSymbol.refresh,
                size: 20,
                color: canRefresh
                    ? palette.textPrimary
                    : palette.textMuted,
              ),
            ),
            padding: EdgeInsets.zero,
            constraints: const BoxConstraints.tightFor(
              width: 38,
              height: 38,
            ),
          ),
        ),
        onTap: canRefresh
            ? () => unawaited(_refreshBatteryWidget())
            : null,
      );
    }

    LbListItemData budsCustomizeItem() {
      return LbListItemData(
        title: 'Tùy chỉnh Galaxy Buds',
        subtitle: 'Pin, ANC, Equalizer và cài đặt tai nghe',
        enabled: _externalDevicesEnabled,
        onTap: _externalDevicesEnabled
            ? () {
                unawaited(
                  Navigator.of(context).push(
                    MaterialPageRoute<void>(
                      settings: const RouteSettings(name: '/galaxy-buds'),
                      builder: (BuildContext context) =>
                          const BudsHomeScreen(),
                    ),
                  ),
                );
              }
            : null,
      );
    }

    final List<NowBarDevice> watchDevices = _nowBarDevices
        .where((NowBarDevice device) => device.kind == 'WATCH')
        .toList();
    final List<NowBarDevice> budsDevices = _nowBarDevices
        .where((NowBarDevice device) => device.kind == 'BUDS')
        .toList();
    bool isFitDevice(NowBarDevice device) =>
        device.kind == 'BAND' &&
        ((device.name?.contains('Fit') ?? false) ||
            (device.name?.contains('Gear Fit') ?? false));
    final List<NowBarDevice> fitDevices = _nowBarDevices
        .where(isFitDevice)
        .toList();
    final List<NowBarDevice> otherDevices = _nowBarDevices
        .where(
          (NowBarDevice device) =>
              device.kind != 'WATCH' &&
              device.kind != 'BUDS' &&
              !isFitDevice(device),
        )
        .toList();

    // Round 576: master off hides the whole connected
    // devices section (only the master toggle above stays
    // reachable to turn it back on). A disconnected Watch
    // or Buds has no island at all: no placeholder Pin /
    // customise rows. The header island only exists while
    // at least one device is connected.
    final List<List<LbListItemData>> deviceIslands =
        !_externalDevicesEnabled
        ? const <List<LbListItemData>>[]
        : <List<LbListItemData>>[
          if (_nowBarDevices.isNotEmpty)
            <LbListItemData>[
              LbListItemData(
                title: strings.nowBarDevicesTitle,
                description: strings.nowBarDevicesDescription,
                showChevron: false,
                enabled: _externalDevicesEnabled,
              ),
            ],
          for (final NowBarDevice device in watchDevices)
            <LbListItemData>[
              deviceToggleItem(device),
              LbListItemData(
                title: 'Màu Now Bar đồng hồ',
                subtitle: device.themeColorIsUserChoice
                    ? device.deviceThemeColorArgb == null
                          ? 'Đang dùng màu bạn chọn · màu dây mặc định thật sẽ tự nhận diện'
                          : 'Đang dùng màu bạn chọn · bấm để đổi'
                    : device.themeColorArgb != null
                    ? 'Đã tự nhận diện màu dây mặc định của đồng hồ · bấm để chọn màu khác'
                    : 'Màu vỏ thật sẽ tự nhận diện · bấm để chọn màu',
                showChevron: false,
                enabled: _externalDevicesEnabled,
                trailingWidget: NotificationColorSwatch(
                  colorArgb: device.themeColorArgb ?? watchDefaultBlueArgb,
                ),
                onTap: _externalDevicesEnabled
                    ? () => unawaited(_openWatchThemeColorPicker(device))
                    : null,
              ),
              // Round 590: no manual capture row. Capture
              // starts automatically on (re)connect and on
              // picker open; this row only reports progress
              // while it runs.
              if (_capturingWatchColourKeys.contains(device.key))
                LbListItemData(
                  title: 'Đang tự nhận màu đồng hồ…',
                  subtitle:
                      'App đang kết nối lại đồng hồ trong vài giây để nhận màu dây mặc định thật',
                  showChevron: false,
                  enabled: false,
                ),
              batteryWidgetItem(),
            ],
          for (final NowBarDevice device in budsDevices)
            <LbListItemData>[
              deviceToggleItem(device),
              LbListItemData(
                title: 'Màu Now Bar Galaxy Buds',
                subtitle: device.themeColorIsUserChoice
                    ? 'Đang dùng màu bạn chọn '
                          '${_formatNotificationColorHex(device.themeColorArgb ?? watchDefaultBlueArgb)}'
                          ' · bấm để đổi'
                    : 'Đang dùng xanh mặc định · bấm để chọn màu',
                showChevron: false,
                enabled: _externalDevicesEnabled,
                trailingWidget: NotificationColorSwatch(
                  colorArgb:
                      device.themeColorArgb ?? watchDefaultBlueArgb,
                ),
                onTap: _externalDevicesEnabled
                    ? () => unawaited(
                        _openBudsThemeColorPicker(device),
                      )
                    : null,
              ),
              budsCustomizeItem(),
            ],
          for (final NowBarDevice device in fitDevices)
            <LbListItemData>[
              deviceToggleItem(device),
              LbListItemData(
                title: 'Màu Now Bar vòng đeo',
                subtitle: device.themeColorIsUserChoice
                    ? 'Đang dùng màu bạn chọn · bấm để đổi'
                    : device.themeColorArgb != null
                    ? 'Đã tự nhận diện màu vòng đeo · bấm để chọn màu khác'
                    : 'Bấm để chọn màu vòng đeo',
                showChevron: false,
                enabled: _externalDevicesEnabled,
                trailingWidget: NotificationColorSwatch(
                  colorArgb: device.themeColorArgb ?? watchDefaultBlueArgb,
                ),
                onTap: _externalDevicesEnabled
                    ? () => unawaited(_openWatchThemeColorPicker(device))
                    : null,
              ),
              if (_capturingWatchColourKeys.contains(device.key))
                LbListItemData(
                  title: 'Đang tự nhận màu vòng đeo…',
                  subtitle:
                      'App đang chờ vòng đeo phát tín hiệu nhận diện màu',
                  showChevron: false,
                  enabled: false,
                ),
              batteryWidgetItem(noun: 'vòng đeo'),
            ],
          for (final NowBarDevice device in otherDevices)
            <LbListItemData>[deviceToggleItem(device)],
        ];

    final List<LbListItemData> networkSpeedItems = <LbListItemData>[
      LbListItemData(
        title: strings.networkSpeedEnabledTitle,
        description: strings.networkSpeedEnabledSubtitle,
        showChevron: false,
        toggleValue: _networkSpeedEnabled,
        onToggle: (bool value) {
          unawaited(_setNetworkSpeedEnabled(value));
        },
        onTap: () {
          final bool nextValue = !_networkSpeedEnabled;
          unawaited(LiveBridgeHaptics.toggle(nextValue));
          unawaited(_setNetworkSpeedEnabled(nextValue));
        },
      ),
      LbListItemData(
        title: strings.networkSpeedDisplayContentTitle,
        subtitle: _networkSpeedDisplayModeLabel(
          strings,
          _networkSpeedDisplayMode,
        ),
        enabled: _networkSpeedEnabled,
        onTap: _networkSpeedEnabled
            ? () {
                unawaited(_openDisplayModeSheet(strings));
              }
            : null,
      ),
      LbListItemData(
        title: strings.notificationColorTitle,
        subtitle: _formatNotificationColorHex(
          _networkSpeedNotificationColorArgb,
        ),
        showChevron: false,
        enabled: _networkSpeedEnabled,
        leadingChild: Opacity(
          opacity: _networkSpeedEnabled ? 1 : 0.45,
          child: NotificationColorSwatch(
            colorArgb: _networkSpeedNotificationColorArgb,
          ),
        ),
        trailingWidgetWidth: 44,
        trailingWidget: IconButton(
          tooltip: strings.resetToDefault,
          onPressed: _networkSpeedEnabled
              ? _resetNetworkSpeedNotificationColor
              : null,
          icon: LbIcon(
            symbol: LbIconSymbol.restore,
            size: 20,
            color: _networkSpeedEnabled
                ? palette.textSecondary
                : palette.textMuted,
          ),
          padding: EdgeInsets.zero,
          constraints: const BoxConstraints.tightFor(width: 40, height: 40),
        ),
        onTap: _networkSpeedEnabled
            ? () {
                unawaited(_openNetworkSpeedColorPicker(strings));
              }
            : null,
      ),
      LbListItemData(
        title: strings.networkSpeedPrioritizeUploadTitle,
        description: strings.networkSpeedPrioritizeUploadSubtitle,
        showChevron: false,
        enabled: _networkSpeedEnabled,
        toggleValue: _networkSpeedPrioritizeUpload,
        onToggle: _networkSpeedEnabled
            ? (bool value) {
                unawaited(_setNetworkSpeedPrioritizeUpload(value));
              }
            : null,
        onTap: _networkSpeedEnabled
            ? () {
                final bool nextValue = !_networkSpeedPrioritizeUpload;
                unawaited(LiveBridgeHaptics.toggle(nextValue));
                unawaited(_setNetworkSpeedPrioritizeUpload(nextValue));
              }
            : null,
      ),
      LbListItemData(
        title: strings.networkSpeedDisableChipBackgroundTitle,
        description: strings.networkSpeedDisableChipBackgroundSubtitle,
        showChevron: false,
        enabled: _networkSpeedEnabled,
        toggleValue: _networkSpeedChipBackgroundDisabled,
        onToggle: _networkSpeedEnabled
            ? (bool value) {
                unawaited(_setNetworkSpeedChipBackgroundDisabled(value));
              }
            : null,
        onTap: _networkSpeedEnabled
            ? () {
                final bool nextValue = !_networkSpeedChipBackgroundDisabled;
                unawaited(LiveBridgeHaptics.toggle(nextValue));
                unawaited(_setNetworkSpeedChipBackgroundDisabled(nextValue));
              }
            : null,
      ),
      LbListItemData(
        title: strings.networkSpeedRegularNotificationTitle,
        description: strings.networkSpeedRegularNotificationSubtitle,
        showChevron: false,
        enabled: _networkSpeedEnabled,
        toggleValue: _networkSpeedRegularNotificationEnabled,
        onToggle: _networkSpeedEnabled
            ? (bool value) {
                unawaited(_setNetworkSpeedRegularNotificationEnabled(value));
              }
            : null,
        onTap: _networkSpeedEnabled
            ? () {
                final bool nextValue = !_networkSpeedRegularNotificationEnabled;
                unawaited(LiveBridgeHaptics.toggle(nextValue));
                unawaited(
                  _setNetworkSpeedRegularNotificationEnabled(nextValue),
                );
              }
            : null,
      ),
      LbListItemData(
        title: strings.networkSpeedDailyUsageTitle,
        description: strings.networkSpeedDailyUsageSubtitle,
        showChevron: false,
        enabled: _networkSpeedEnabled,
        toggleValue: _networkSpeedDailyUsageEnabled,
        onToggle: _networkSpeedEnabled
            ? (bool value) {
                unawaited(_setNetworkSpeedDailyUsageEnabled(value));
              }
            : null,
        onTap: _networkSpeedEnabled
            ? () {
                final bool nextValue = !_networkSpeedDailyUsageEnabled;
                unawaited(LiveBridgeHaptics.toggle(nextValue));
                unawaited(_setNetworkSpeedDailyUsageEnabled(nextValue));
              }
            : null,
      ),
    ];

    return LbDetailScreen(
      title: strings.networkConnectionsTitle,
      children: <Widget>[
        LbListComponent(items: primaryItems, extendDividersToEnd: true),
        for (final List<LbListItemData> island in deviceIslands) ...<Widget>[
          const SizedBox(height: LbSpacing.detailSectionGap),
          LbListComponent(items: island, extendDividersToEnd: true),
        ],
        const SizedBox(height: LbSpacing.detailSectionGap),
        Container(
          width: double.infinity,
          decoration: BoxDecoration(
            color: palette.surface,
            borderRadius: BorderRadius.circular(LbRadius.card),
          ),
          child: Column(
            children: <Widget>[
              SizedBox(
                height: LbSpacing.listRowHeight,
                child: Padding(
                  padding: const EdgeInsets.symmetric(horizontal: LbSpacing.md),
                  child: Row(
                    children: <Widget>[
                      const SizedBox(width: LbSpacing.listTextOnlyInset),
                      Expanded(
                        child: LbInfoTitle(
                          title: strings.networkSpeedThresholdTitle,
                          description: strings.networkSpeedThresholdDescription,
                          titleStyle: LbTextStyles.body.copyWith(
                            color: palette.textPrimary,
                          ),
                        ),
                      ),
                      Text(
                        _formatNetworkSpeedBytesPerSecond(
                          _networkSpeedThresholdBytesPerSecond,
                        ),
                        style: LbTextStyles.body.copyWith(
                          color: palette.textSecondary,
                        ),
                      ),
                    ],
                  ),
                ),
              ),
              Padding(
                padding: const EdgeInsets.only(
                  left: LbSpacing.listTextOnlyInset + LbSpacing.md,
                ),
                child: Divider(
                  height: LbSpacing.recentSeparatorThickness,
                  thickness: LbSpacing.recentSeparatorThickness,
                  color: palette.recentSeparator,
                ),
              ),
              LbListComponent(
                items: [
                  LbListItemData(
                    title: strings.networkSpeedHideWhenLocked,
                    description: strings.networkSpeedHideWhenLockedHelp,
                    toggleValue: _networkSpeedHideWhenLocked,
                    enabled: !_savingHideWhenLocked,
                    onToggle: (value) {
                      unawaited(_setHideWhenLocked(value));
                    },
                    showChevron: false,
                  ),
                ],
              ),
              Padding(
                padding: const EdgeInsets.fromLTRB(
                  LbSpacing.md + LbSpacing.listTextOnlyInset,
                  LbSpacing.md,
                  LbSpacing.md,
                  LbSpacing.md,
                ),
                child: AnimatedOpacity(
                  duration: const Duration(milliseconds: 180),
                  opacity: _networkSpeedEnabled ? 1 : 0.45,
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: <Widget>[
                      Row(
                        children: <Widget>[
                          LbIcon(
                            symbol: LbIconSymbol.dashboardFilled,
                            size: 28,
                            color: palette.textPrimary,
                          ),
                          const SizedBox(width: LbSpacing.md),
                          Expanded(
                            child: LbSlider(
                              value: _networkSpeedSliderValue,
                              min: 0,
                              max: sliderMax,
                              enabled: _networkSpeedEnabled,
                              onChanged: (double value) {
                                setState(() {
                                  _networkSpeedSliderValue = value;
                                  _networkSpeedThresholdBytesPerSecond =
                                      _snapThresholdBytesPerSecond(value);
                                });
                              },
                              onChangeEnd: (double value) {
                                final int nextValue =
                                    _snapThresholdBytesPerSecond(value);
                                setState(() {
                                  _networkSpeedSliderValue =
                                      _sliderPositionForBytesPerSecond(
                                        nextValue,
                                      );
                                  _networkSpeedThresholdBytesPerSecond =
                                      nextValue;
                                });
                                unawaited(
                                  _setNetworkSpeedThresholdBytesPerSecond(
                                    nextValue,
                                  ),
                                );
                              },
                            ),
                          ),
                        ],
                      ),
                    ],
                  ),
                ),
              ),
            ],
          ),
        ),
        const SizedBox(height: LbSpacing.detailSectionGap),
        LbListComponent(items: networkSpeedItems, extendDividersToEnd: true),
      ],
    );
  }
}

class _SheetOption<T> {
  const _SheetOption({required this.value, required this.label});

  final T value;
  final String label;
}

class _SingleSelectSheet<T> extends StatelessWidget {
  const _SingleSelectSheet({
    required this.title,
    required this.selectedValue,
    required this.options,
  });

  final String title;
  final T selectedValue;
  final List<_SheetOption<T>> options;

  @override
  Widget build(BuildContext context) {
    final LbPalette palette = LbPalette.of(context);

    return Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Text(
          title,
          style: LbTextStyles.title.copyWith(color: palette.textPrimary),
        ),
        const SizedBox(height: LbSpacing.lg),
        for (int index = 0; index < options.length; index += 1) ...<Widget>[
          InkWell(
            borderRadius: BorderRadius.circular(LbRadius.card),
            onTap: () {
              Navigator.of(context).pop<T>(options[index].value);
            },
            child: Padding(
              padding: const EdgeInsets.symmetric(
                horizontal: LbSpacing.xs,
                vertical: LbSpacing.sm,
              ),
              child: Row(
                children: <Widget>[
                  Expanded(
                    child: Text(
                      options[index].label,
                      style: LbTextStyles.body.copyWith(
                        color: palette.textPrimary,
                      ),
                    ),
                  ),
                  LbSelectionIndicator(
                    selected: options[index].value == selectedValue,
                  ),
                ],
              ),
            ),
          ),
          if (index != options.length - 1)
            Divider(
              height: LbSpacing.recentSeparatorThickness * 2,
              thickness: LbSpacing.recentSeparatorThickness,
              color: palette.recentSeparator,
            ),
        ],
      ],
    );
  }
}
