import 'dart:async';

import 'package:flutter/material.dart';

import '../../platform/livebridge_platform.dart';

/// Round 278: LiveBridge EQ for Buds3-generation pairs.
/// Bands shown first come from the buds themselves
/// (CUSTOM_EQUALIZE_RECV). Dragging a slider automatically
/// writes and saves the Custom table when released;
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
  int? _selectedPreset;
  bool _customPending = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      unawaited(_load(refresh: true));
    });
  }

  Future<void> _load({bool refresh = false}) async {
    _customPending = false;
    setState(() => _busy = true);
    try {
      final BudsEqState state =
          await LiveBridgePlatform.getBudsEqState(refresh: refresh);
      if (!mounted) return;
      setState(() {
        _state = state;
        _selectedPreset = state.enabled ? state.preset : null;
        _bands = _bandsForState(state);
      });
    } catch (_) {
      // The clean Samsung-style screen has no status area.
    } finally {
      if (mounted) setState(() => _busy = false);
    }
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

  void _finishCustomDrag() {
    if (!_customPending || _busy) return;
    _customPending = false;
    unawaited(_applyBands());
  }

  Future<void> _applyBands() async {
    _customPending = false;
    final List<int> bandsToApply = List<int>.from(_bands);
    setState(() => _busy = true);
    try {
      final BudsEqState state =
          await LiveBridgePlatform.applyBudsEq(bandsToApply);
      if (!mounted) return;
      setState(() {
        _state = state;
        _selectedPreset = 6;
        if (state.confirmed &&
            state.bands != null &&
            state.bands!.length == 9) {
          _bands = List<int>.from(state.bands!);
        }
      });
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _restoreCustom() async {
    _customPending = false;
    final List<int>? saved = _state?.savedBands;
    if (saved != null && saved.length == 9) {
      setState(() {
        _bands = List<int>.from(saved);
        _selectedPreset = 6;
      });
      await _applyBands();
    } else {
      setState(() => _selectedPreset = 6);
    }
  }

  Future<void> _applyPreset(int? preset, bool enabled) async {
    _customPending = false;
    setState(() => _busy = true);
    try {
      final BudsEqState state =
          await LiveBridgePlatform.applyBudsEqPreset(preset, enabled);
      if (!mounted) return;
      setState(() {
        _state = state;
        _selectedPreset = enabled ? preset : null;
        _bands = _bandsForState(state);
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
                              if (_bands[i] == value &&
                                  _selectedPreset == 6) {
                                return;
                              }
                              setState(() {
                                _bands[i] = value;
                                _selectedPreset = 6;
                                _customPending = true;
                              });
                            },
                            onChangeEnd: _finishCustomDrag,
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
    required this.onChangeEnd,
  });

  final int value;
  final String label;
  final bool enabled;
  final ValueChanged<int> onChanged;
  final VoidCallback onChangeEnd;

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
                onTapUp: (_) {
                  if (enabled) onChangeEnd();
                },
                onTapCancel: () {
                  if (enabled) onChangeEnd();
                },
                onVerticalDragUpdate: (DragUpdateDetails d) =>
                    update(d.localPosition),
                onVerticalDragEnd: (_) {
                  if (enabled) onChangeEnd();
                },
                onVerticalDragCancel: () {
                  if (enabled) onChangeEnd();
                },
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
