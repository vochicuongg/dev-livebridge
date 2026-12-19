import 'dart:async';

import 'package:flutter/material.dart';

import '../../platform/livebridge_platform.dart';

/// Round 278: LiveBridge EQ for Buds3-generation pairs.
/// Bands shown first come from the buds themselves
/// (CUSTOM_EQUALIZE_RECV); Apply writes the 9-band table and
/// the native side confirms by reading it back.
class BudsEqScreen extends StatefulWidget {
  const BudsEqScreen({super.key});

  @override
  State<BudsEqScreen> createState() => _BudsEqScreenState();
}

class _BudsEqScreenState extends State<BudsEqScreen> {
  static const List<String> _bandLabels = <String>[
    '63 Hz',
    '125 Hz',
    '250 Hz',
    '500 Hz',
    '1 kHz',
    '2 kHz',
    '4 kHz',
    '8 kHz',
    '16 kHz',
  ];
  // Samsung jellymgr 8.5 EqualizerActivity order (APK-verified
  // 2026-12-20): Balanced, Bass boost, Smooth, Dynamic, Clear,
  // Treble boost, Custom (index 6).
  static const List<String> _presetLabels = <String>[
    'Balanced',
    'Bass boost',
    'Smooth',
    'Dynamic',
    'Clear',
    'Treble boost',
  ];

  BudsEqState? _state;
  List<int> _bands = List<int>.filled(9, 0);
  bool _busy = false;
  bool _customDirty = false;
  int? _selectedPreset;
  String? _status;

  bool get _vi =>
      Localizations.localeOf(context).languageCode == 'vi';

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      unawaited(_load(refresh: true));
    });
  }

  Future<void> _load({bool refresh = false}) async {
    setState(() => _busy = true);
    try {
      final BudsEqState state =
          await LiveBridgePlatform.getBudsEqState(refresh: refresh);
      if (!mounted) return;
      setState(() {
        _state = state;
        _selectedPreset = state.enabled ? state.preset : null;
        _customDirty = false;
        _bands = _bandsForState(state);
        _status = _describe(state);
      });
    } catch (_) {
      if (mounted) {
        setState(() => _status = _vi ? 'Không đọc được EQ' : 'EQ read failed');
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  String _describe(BudsEqState state) {
    if (!state.supported) {
      return _vi
          ? 'Chưa thấy Galaxy Buds3/Buds4 đang kết nối'
          : 'No connected Galaxy Buds3/Buds4 found';
    }
    if (!state.connected) {
      return _vi
          ? 'Chưa có phiên SPP. Bật thiết bị trên Now Bar rồi thử lại'
          : 'No SPP session yet. Enable the device on Now Bar and retry';
    }
    if (state.bands == null) {
      return _vi
          ? 'Buds chưa trả bảng EQ, chưa ghi gì xuống tai nghe'
          : 'Buds did not return the EQ table; nothing was written';
    }
    return _vi
        ? 'Đã đọc EQ hiện tại từ tai nghe'
        : 'Current EQ read from the buds';
  }

  List<int> _bandsForState(BudsEqState state) {
    final int? preset = state.enabled ? state.preset : null;
    if (preset == 6 &&
        state.savedBands != null &&
        state.savedBands!.length == 9) {
      return List<int>.from(state.savedBands!);
    }
    if (preset != null &&
        preset >= 0 &&
        preset < state.presetBands.length &&
        state.presetBands[preset].length == 9) {
      return List<int>.from(state.presetBands[preset]);
    }
    if (!state.enabled || preset == 0) {
      return List<int>.filled(9, 0);
    }
    if (state.bands != null && state.bands!.length == 9) {
      return List<int>.from(state.bands!);
    }
    return _bands;
  }

  Future<void> _applyBands() async {
    setState(() {
      _busy = true;
      _status = _vi ? 'Đang ghi EQ xuống tai nghe…' : 'Writing EQ to buds…';
    });
    try {
      final BudsEqState state =
          await LiveBridgePlatform.applyBudsEq(_bands);
      if (!mounted) return;
      setState(() {
        _state = state;
        _selectedPreset = 6;
        _customDirty = false;
        if (state.bands != null && state.bands!.length == 9) {
          _bands = List<int>.from(state.bands!);
        }
        _status = state.confirmed
            ? (_vi
                ? 'Đã ghi và đọc lại khớp, LiveBridge giữ EQ này'
                : 'Written and read back matching; LiveBridge keeps this EQ')
            : (_vi
                ? 'Chưa xác nhận được EQ (${state.error ?? 'timeout'})'
                : 'EQ not confirmed (${state.error ?? 'timeout'})');
      });
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _restoreCustom() async {
    final List<int>? saved = _state?.savedBands;
    if (saved != null && saved.length == 9) {
      setState(() {
        _bands = List<int>.from(saved);
        _selectedPreset = 6;
        _customDirty = true;
      });
      await _applyBands();
    } else {
      setState(() => _selectedPreset = 6);
    }
  }

  Future<void> _applyPreset(int? preset, bool enabled) async {
    setState(() => _busy = true);
    try {
      final BudsEqState state =
          await LiveBridgePlatform.applyBudsEqPreset(preset, enabled);
      if (!mounted) return;
      setState(() {
        _state = state;
        _selectedPreset = enabled ? preset : null;
        _customDirty = false;
        _bands = _bandsForState(state);
        _status = state.confirmed
            ? (_vi ? 'Đã áp dụng preset' : 'Preset applied')
            : (_vi
                ? 'Preset chưa được xác nhận (${state.error ?? 'timeout'})'
                : 'Preset not confirmed (${state.error ?? 'timeout'})');
      });
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _setOwnership(bool value) async {
    setState(() => _busy = true);
    try {
      final BudsEqState state =
          await LiveBridgePlatform.setBudsEqOwnership(value);
      if (!mounted) return;
      setState(() {
        _state = state;
        if (!value &&
            state.bands != null &&
            state.bands!.length == 9) {
          _bands = List<int>.from(state.bands!);
        }
        _status = value
            ? (_vi
                ? 'LiveBridge sẽ áp lại EQ đã lưu mỗi lần kết nối'
                : 'LiveBridge will re-apply the saved EQ on reconnect')
            : (_vi
                ? 'Đã nhận EQ hiện tại của tai nghe, không ghi đè nữa'
                : 'Adopted the buds current EQ; no more overwriting');
      });
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final BudsEqState? state = _state;
    final bool ready = state != null && state.connected && !_busy;
    final bool isCustom = _selectedPreset == 6;
    // Round 282 (owner screenshot): Samsung Galaxy Buds3
    // Equalizer exactly — black page, back arrow + Equalizer,
    // graph card on top, two-column pill presets below.
    return Scaffold(
      backgroundColor: Colors.black,
      body: SafeArea(
        child: SingleChildScrollView(
          physics: const BouncingScrollPhysics(),
          padding: const EdgeInsets.fromLTRB(20, 12, 20, 32),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Row(
                children: <Widget>[
                  GestureDetector(
                    onTap: () => Navigator.of(context).maybePop(),
                    behavior: HitTestBehavior.opaque,
                    child: const SizedBox(
                      width: 40,
                      height: 40,
                      child: Icon(
                        Icons.arrow_back_ios_new,
                        color: Colors.white,
                        size: 22,
                      ),
                    ),
                  ),
                  const Text(
                    'Equalizer',
                    style: TextStyle(
                      color: Colors.white,
                      fontSize: 28,
                      fontWeight: FontWeight.w600,
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 24),
              Container(
                padding: const EdgeInsets.fromLTRB(16, 20, 16, 16),
                decoration: BoxDecoration(
                  color: const Color(0xFF1C1C1E),
                  borderRadius: BorderRadius.circular(28),
                ),
                child: SizedBox(
                  height: 360,
                  child: Row(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: <Widget>[
                      for (int i = 0; i < 9; i++)
                        Expanded(
                          child: _VerticalBandSlider(
                            value: _bands[i],
                            label: _bandLabels[i],
                            enabled: ready,
                            onChanged: (int value) {
                              setState(() {
                                _bands[i] = value;
                                _selectedPreset = 6;
                                _customDirty = true;
                              });
                            },
                          ),
                        ),
                    ],
                  ),
                ),
              ),
              const SizedBox(height: 20),
              for (int row = 0; row < 3; row++) ...<Widget>[
                Row(
                  children: <Widget>[
                    Expanded(
                      child: _presetPill(
                        label: _presetLabels[row * 2],
                        selected: _selectedPreset == row * 2,
                        enabled: ready,
                        onTap: () =>
                            unawaited(_applyPreset(row * 2, true)),
                      ),
                    ),
                    const SizedBox(width: 12),
                    Expanded(
                      child: _presetPill(
                        label: _presetLabels[row * 2 + 1],
                        selected: _selectedPreset == row * 2 + 1,
                        enabled: ready,
                        onTap: () =>
                            unawaited(_applyPreset(row * 2 + 1, true)),
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 12),
              ],
              Row(
                children: <Widget>[
                  Expanded(
                    child: _presetPill(
                      label: 'Custom',
                      selected: isCustom,
                      enabled: ready,
                      onTap: () => unawaited(_restoreCustom()),
                    ),
                  ),
                  const Expanded(child: SizedBox()),
                ],
              ),
              const SizedBox(height: 20),
              const Text(
                'Set the sound just how you like it.',
                style: TextStyle(color: Colors.white, fontSize: 17),
              ),
              const SizedBox(height: 24),
              Text(
                _status ?? (_vi ? 'Đang đọc EQ…' : 'Reading EQ…'),
                style: const TextStyle(
                  color: Color(0xFF9E9EA7),
                  fontSize: 13,
                ),
              ),
              const SizedBox(height: 12),
              Row(
                children: <Widget>[
                  Expanded(
                    child: FilledButton(
                      onPressed: ready && _customDirty
                          ? () => unawaited(_applyBands())
                          : null,
                      child: Text(
                        _vi ? 'Áp dụng Custom EQ' : 'Apply custom EQ',
                      ),
                    ),
                  ),
                  const SizedBox(width: 12),
                  OutlinedButton(
                    onPressed: _busy
                        ? null
                        : () => unawaited(_load(refresh: true)),
                    child: Text(_vi ? 'Đọc lại' : 'Re-read'),
                  ),
                ],
              ),
              SwitchListTile(
                contentPadding: EdgeInsets.zero,
                title: Text(
                  _vi ? 'LiveBridge giữ EQ' : 'LiveBridge keeps EQ',
                  style: const TextStyle(color: Colors.white),
                ),
                subtitle: Text(
                  _vi
                      ? 'Áp lại EQ đã lưu sau mỗi lần kết nối. Tắt để nhận EQ chỉnh trong Galaxy Buds3/Customize.'
                      : 'Re-applies the saved EQ on reconnect. Turn off to adopt EQ edited in Galaxy Buds3/Customize.',
                  style: const TextStyle(color: Color(0xFF9E9EA7)),
                ),
                value: state?.ownership ?? false,
                onChanged: ready
                    ? (bool value) => unawaited(_setOwnership(value))
                    : null,
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _presetPill({
    required String label,
    required bool selected,
    required bool enabled,
    required VoidCallback onTap,
  }) {
    return GestureDetector(
      onTap: enabled ? onTap : null,
      child: Container(
        height: 56,
        alignment: Alignment.center,
        decoration: BoxDecoration(
          color: selected
              ? const Color(0xFF2E7CF6)
              : const Color(0xFF3A3A3C),
          borderRadius: BorderRadius.circular(28),
        ),
        child: Text(
          label,
          style: TextStyle(
            color: enabled ? Colors.white : const Color(0xFF9E9EA7),
            fontSize: 17,
            fontWeight: FontWeight.w600,
          ),
        ),
      ),
    );
  }

}

/// Samsung custom EQ seekbar: vertical track, center zero line,
/// filled portion from zero to the thumb, value above and
/// frequency below. Dragging snaps to whole dB steps -10..+10.
class _VerticalBandSlider extends StatelessWidget {
  const _VerticalBandSlider({
    required this.value,
    required this.label,
    required this.enabled,
    required this.onChanged,
  });

  final int value;
  final String label;
  final bool enabled;
  final ValueChanged<int> onChanged;

  @override
  Widget build(BuildContext context) {
    const Color blue = Color(0xFF2E7CF6);
    return Column(
      children: <Widget>[
        Text(
          value > 0 ? '+$value' : '$value',
          style: const TextStyle(
            color: Color(0xFF9E9EA7),
            fontSize: 13,
          ),
        ),
        const SizedBox(height: 10),
        Expanded(
          child: LayoutBuilder(
            builder: (BuildContext context, BoxConstraints constraints) {
              final double height = constraints.maxHeight;
              final double fraction = (value + 10) / 20;
              final double thumbY = height * (1 - fraction);
              void update(Offset local) {
                if (!enabled) return;
                final double f =
                    (1 - (local.dy / height)).clamp(0.0, 1.0);
                onChanged((f * 20 - 10).round().clamp(-10, 10));
              }

              return GestureDetector(
                behavior: HitTestBehavior.opaque,
                onTapDown: (TapDownDetails d) => update(d.localPosition),
                onVerticalDragUpdate: (DragUpdateDetails d) =>
                    update(d.localPosition),
                child: Stack(
                  alignment: Alignment.topCenter,
                  children: <Widget>[
                    for (int i = 0; i <= 10; i++)
                      Positioned(
                        top: height * i / 10,
                        left: 0,
                        right: 0,
                        child: Container(
                          height: 1,
                          color: const Color(0xFF2C2C2E),
                        ),
                      ),
                    Positioned(
                      top: 0,
                      bottom: 0,
                      child: Container(
                        width: 3,
                        color: const Color(0xFFD1D1D6),
                      ),
                    ),
                    Positioned(
                      top: thumbY,
                      bottom: 0,
                      child: Container(
                        width: 3,
                        color: enabled ? blue : const Color(0xFF636366),
                      ),
                    ),
                    Positioned(
                      top: thumbY - 11,
                      child: Container(
                        width: 22,
                        height: 22,
                        decoration: BoxDecoration(
                          shape: BoxShape.circle,
                          color: const Color(0xFF1C1C1E),
                          border: Border.all(
                            color: enabled
                                ? blue
                                : const Color(0xFF636366),
                            width: 3,
                          ),
                        ),
                      ),
                    ),
                  ],
                ),
              );
            },
          ),
        ),
        const SizedBox(height: 10),
        Text(
          label.replaceAll(' Hz', '').replaceAll(' kHz', 'k'),
          style: const TextStyle(
            color: Color(0xFF9E9EA7),
            fontSize: 12,
          ),
        ),
      ],
    );
  }
}
