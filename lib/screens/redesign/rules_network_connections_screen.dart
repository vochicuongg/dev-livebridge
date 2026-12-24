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
  // Round 487: companion state shown inside the Watch item
  // (node reachable, companion installed); sync itself is
  // leased by the Watch item toggle, no standalone switch.
  (bool, bool) _wearCompanionStatus = (false, false);
  List<NowBarDevice> _nowBarDevices = const <NowBarDevice>[];
  int _nowBarDeviceRefreshGeneration = 0;
  Timer? _nowBarDevicePollTimer;
  int _nowBarDeviceEmptyScans = 0;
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
      setState(() => _nowBarDevices = devices);
      final (bool, bool) status =
          await LiveBridgePlatform.getWearCompanionStatus();
      if (mounted && status != _wearCompanionStatus) {
        setState(() => _wearCompanionStatus = status);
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
      final Future<(bool, bool)> wearCompanionFuture =
          LiveBridgePlatform.getWearCompanionStatus();
      final Future<List<NowBarDevice>> nowBarDevicesFuture =
          LiveBridgePlatform.getNowBarDevices();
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
      final (bool, bool) wearCompanionStatus = await wearCompanionFuture;
      final List<NowBarDevice> nowBarDevices = await nowBarDevicesFuture;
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
        _wearCompanionStatus = wearCompanionStatus;
        _nowBarDevices = nowBarDevices;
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
    setState(() => _externalDevicesEnabled = value);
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

  // Round 491: companion install inside the Watch item —
  // Wireless ADB in-app is the default (not on Play Store);
  // the watch is auto-discovered, only the 6-digit code is
  // typed. Polling flips the item to ready by itself.
  Future<void> _openWearCompanionInstallSheet(AppStrings strings) async {
    await showLbModalBottomSheet<void>(
      context: context,
      builder: (BuildContext context) =>
          _WearCompanionInstallSheet(strings: strings),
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

    // Round 401: one switch per connected device, OFF by
    // default; nothing is auto-enabled. The list is what is
    // connected right now and refreshes continuously while
    // the master toggle is on; a device the user enables
    // stays enabled across reconnects.
    final List<LbListItemData> nowBarDeviceItems = <LbListItemData>[
      LbListItemData(
        title: strings.nowBarDevicesTitle,
        description: strings.nowBarDevicesDescription,
        showChevron: false,
        enabled: _externalDevicesEnabled,
      ),
      if (_nowBarDevices.isEmpty)
        LbListItemData(
          title: strings.nowBarDevicesEmpty,
          showChevron: false,
          enabled: false,
        ),
      for (final NowBarDevice device in _nowBarDevices)
        LbListItemData(
          title: device.name ?? device.kind,
          // Round 487: the Watch item is the Wear OS sync
          // switch; its line shows percent plus companion
          // state, so enabling it never fails silently.
          description: device.kind == 'WATCH'
              ? <String>[
                  if (device.batteryLevel != null)
                    '${device.batteryLevel}%',
                  if (!device.enabled)
                    strings.wearCompanionOff
                  else if (_wearCompanionStatus.$2)
                    strings.wearCompanionReady
                  else if (_wearCompanionStatus.$1)
                    strings.wearCompanionNotInstalled
                  else
                    strings.wearCompanionNoNode,
                ].join(' · ')
              : device.batteryLevel != null
              ? '${device.kind} · ${device.batteryLevel}%'
              : device.kind,
          showChevron: false,
          enabled: _externalDevicesEnabled,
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
        ),
      // Round 488: enabled Watch without the companion gets
      // the install guide right here, not a silent setup card.
      if (_nowBarDevices.any(
            (NowBarDevice d) => d.kind == 'WATCH' && d.enabled,
          ) &&
          !_wearCompanionStatus.$2)
        LbListItemData(
          title: strings.wearCompanionInstallTitle,
          description: strings.wearCompanionInstallDescription,
          showChevron: true,
          enabled: _externalDevicesEnabled,
          onTap: () =>
              unawaited(_openWearCompanionInstallSheet(strings)),
        ),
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
        const SizedBox(height: LbSpacing.detailSectionGap),
        LbListComponent(items: nowBarDeviceItems, extendDividersToEnd: true),
        const SizedBox(height: LbSpacing.detailSectionGap),
        LbListComponent(
          items: <LbListItemData>[
            LbListItemData(
              title: 'Galaxy Buds',
              description: 'Pin, ANC, Equalizer và cài đặt tai nghe',
              enabled: _externalDevicesEnabled,
              onTap: _externalDevicesEnabled
                  ? () {
                      unawaited(
                        Navigator.of(context).push(
                          MaterialPageRoute<void>(
                            settings: const RouteSettings(
                              name: '/galaxy-buds',
                            ),
                            builder: (BuildContext context) =>
                                const BudsHomeScreen(),
                          ),
                        ),
                      );
                    }
                  : null,
            ),
          ],
          extendDividersToEnd: true,
        ),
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


// Round 491: companion install sheet — Wireless ADB inside
// the app is the default (LiveBridge is not on Play Store).
// The watch is auto-discovered over mDNS; the user only types
// the 6-digit pairing code. Stage progress + clear errors.
class _WearCompanionInstallSheet extends StatefulWidget {
  const _WearCompanionInstallSheet({required this.strings});

  final AppStrings strings;

  @override
  State<_WearCompanionInstallSheet> createState() =>
      _WearCompanionInstallSheetState();
}

class _WearCompanionInstallSheetState
    extends State<_WearCompanionInstallSheet> {
  final TextEditingController _pairingCode = TextEditingController();
  StreamSubscription<String>? _stageSub;
  bool _busy = false;
  bool _failed = false;
  String? _status;

  @override
  void dispose() {
    _stageSub?.cancel();
    _pairingCode.dispose();
    super.dispose();
  }

  String _stageText(String stage) {
    final AppStrings strings = widget.strings;
    return switch (stage) {
      'discovering' => strings.wearInstallStageDiscovering,
      'pairing' => strings.wearInstallStagePairing,
      'connecting' => strings.wearInstallStageConnecting,
      'installing' => strings.wearInstallStageInstalling,
      'launching' => strings.wearInstallStageLaunching,
      'done' => strings.wearInstallDone,
      _ => strings.wearInstallStageDiscovering,
    };
  }

  String _errorText(String message) {
    final AppStrings strings = widget.strings;
    if (message == 'watch_not_found') {
      return strings.wearInstallErrorNotFound;
    }
    if (message == 'pairing_failed') {
      return strings.wearInstallErrorPairing;
    }
    if (message == 'connect_failed') {
      return strings.wearInstallErrorConnect;
    }
    return strings.wearInstallErrorGeneric;
  }

  Future<void> _install() async {
    setState(() {
      _busy = true;
      _failed = false;
      _status = widget.strings.wearInstallStageDiscovering;
    });
    await _stageSub?.cancel();
    _stageSub = LiveBridgePlatform.wearInstallStages.listen((String stage) {
      if (mounted && _busy) {
        setState(() => _status = _stageText(stage));
      }
    });
    final (bool ok, String message) =
        await LiveBridgePlatform.installWearCompanionAdb(
      pairingCode: _pairingCode.text.trim(),
    );
    await _stageSub?.cancel();
    _stageSub = null;
    if (!mounted) return;
    setState(() {
      _busy = false;
      _failed = !ok;
      _status = ok ? widget.strings.wearInstallDone : _errorText(message);
    });
  }

  @override
  Widget build(BuildContext context) {
    final LbPalette palette = LbPalette.of(context);
    final AppStrings strings = widget.strings;
    final bool codeReady = _pairingCode.text.trim().length == 6;
    return LbModalBottomSheetSurface(
      child: SingleChildScrollView(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            Text(
              strings.wearCompanionInstallTitle,
              style: TextStyle(
                color: palette.textPrimary,
                fontSize: 18,
                fontWeight: FontWeight.w700,
              ),
            ),
            const SizedBox(height: 12),
            Text(
              strings.wearInstallSteps,
              style: TextStyle(color: palette.textSecondary, fontSize: 14),
            ),
            const SizedBox(height: 14),
            TextField(
              controller: _pairingCode,
              keyboardType: TextInputType.number,
              maxLength: 6,
              enabled: !_busy,
              onChanged: (_) => setState(() {}),
              style: TextStyle(
                color: palette.textPrimary,
                fontSize: 22,
                letterSpacing: 6,
              ),
              decoration: InputDecoration(
                labelText: strings.wearInstallCodeLabel,
                labelStyle: TextStyle(color: palette.textSecondary),
                counterText: '',
              ),
            ),
            const SizedBox(height: 14),
            FilledButton(
              onPressed: (_busy || !codeReady) ? null : _install,
              child: Text(
                _failed
                    ? strings.wearInstallRetryButton
                    : strings.wearInstallButton,
              ),
            ),
            if (_status != null) ...<Widget>[
              const SizedBox(height: 12),
              Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  if (_busy) ...<Widget>[
                    const SizedBox(
                      width: 16,
                      height: 16,
                      child: CircularProgressIndicator(strokeWidth: 2),
                    ),
                    const SizedBox(width: 10),
                  ],
                  Expanded(
                    child: Text(
                      _status!,
                      style: TextStyle(
                        color: palette.textSecondary,
                        fontSize: 14,
                      ),
                    ),
                  ),
                ],
              ),
            ],
            const SizedBox(height: 16),
          ],
        ),
      ),
    );
  }
}
