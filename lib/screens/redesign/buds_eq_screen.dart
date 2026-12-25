import 'dart:async';

import 'package:flutter/material.dart';

import '../../platform/livebridge_platform.dart';

/// Round 278: LiveBridge EQ for Buds3-generation pairs.
/// Bands shown first come from the buds themselves
/// (CUSTOM_EQUALIZE_RECV). Dragging a slider automatically
/// writes and saves the Custom table when released;
/// the native side confirms by reading it back.
class BudsEqScreen extends StatefulWidget {
  const BudsEqScreen({
    super.key,
    this.customEq = true,
    this.presetCount = 6,
    this.modelName,
    this.simulatorEnabled = false,
  });

  /// False = preset-only model: no 9-band graph/custom pill.
  final bool customEq;
  final int presetCount;
  final String? modelName;
  // Round 583: simulator and real pair of the same model
  // must never share the cached EQ selection/bands.
  final bool simulatorEnabled;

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
    'Cân bằng',
    'Tăng âm trầm',
    'Mượt',
    'Động',
    'Rõ',
    'Tăng âm bổng',
  ];
  // Pre-Buds3 preset order has no Balanced entry; index 0
  // is Bass boost and EQ off is its own state.
  static const List<String> _legacyPresetLabels = <String>[
    'Tăng âm trầm',
    'Mượt',
    'Động',
    'Rõ',
    'Tăng âm bổng',
  ];

  // Round 287: last known state survives leaving/re-entering
  // Equalizer, so modes and sliders paint correctly on the
  // first frame instead of flat/disabled while SPP refreshes.
  static BudsEqState? _cachedState;
  static List<int>? _cachedBands;
  static int? _cachedPreset;
  static String? _cachedModelName;
  static bool _cachedSimulatorEnabled = false;

  BudsEqState? _state;
  List<int> _bands = List<int>.filled(9, 0);
  int? _selectedPreset;
  bool _customPending = false;
  int _interactionVersion = 0;
  // Round 355: last selection native accepted (or loaded),
  // restored only when a write truly fails. A refresh that
  // arrives mid-reconnect with preset=null must never erase
  // the button/slider state already on screen.
  int? _stablePreset;
  List<int> _stableBands = List<int>.filled(9, 0);
  bool _eqWriteInFlight = false;
  ({int? preset, bool enabled})? _pendingPreset;
  List<int>? _pendingBands;
  bool _pendingBandsExplicit = false;
  int _loadAttempts = 0;

  @override
  void initState() {
    super.initState();
    if (_cachedModelName == widget.modelName &&
        _cachedSimulatorEnabled == widget.simulatorEnabled) {
      _state = _cachedState;
      if (_cachedBands != null && _cachedBands!.length == 9) {
        _bands = List<int>.from(_cachedBands!);
      }
      _selectedPreset = _cachedPreset;
      _stablePreset = _cachedPreset;
      _stableBands = List<int>.from(_bands);
    }
    WidgetsBinding.instance.addPostFrameCallback((_) {
      unawaited(_load());
    });
  }

  void _remember() {
    _cachedModelName = widget.modelName;
    _cachedSimulatorEnabled = widget.simulatorEnabled;
    _cachedState = _state;
    _cachedBands = List<int>.from(_bands);
    _cachedPreset = _selectedPreset;
  }

  BudsEqState _mergeState(BudsEqState incoming) {
    final BudsEqState? old = _state;
    if (old == null) return incoming;
    final bool degraded =
        !incoming.connected ||
        incoming.error != null ||
        incoming.preset == null;
    return BudsEqState(
      supported: incoming.supported || old.supported,
      connected: incoming.connected,
      bands: incoming.bands ?? old.bands,
      presetBands: incoming.presetBands.isNotEmpty
          ? incoming.presetBands
          : old.presetBands,
      savedBands: incoming.savedBands ?? old.savedBands,
      // A degraded refresh (session reconnecting, profile
      // not read yet) reports preset=null; that is missing
      // data, not "no preset selected".
      preset: degraded && incoming.preset == null
          ? old.preset
          : incoming.preset,
      enabled: degraded && incoming.preset == null
          ? old.enabled
          : incoming.enabled,
      ownership: incoming.ownership,
      confirmed: incoming.confirmed,
      error: incoming.error,
      deviceName: incoming.deviceName ?? old.deviceName,
    );
  }

  /// Selection this model's catalog can actually show:
  /// Custom (6) only with a custom table, presets only
  /// inside the preset count, null while EQ is off.
  int? _sanitizePreset(BudsEqState state) {
    if (!state.enabled) return null;
    final int? preset = state.preset;
    if (preset == null) return null;
    if (preset == 6) return widget.customEq ? 6 : null;
    return preset >= 0 && preset < widget.presetCount ? preset : null;
  }

  Future<void> _load() async {
    final int version = _interactionVersion;
    _loadAttempts++;
    try {
      // Cached native state first: no SPP round-trip, returns
      // immediately with saved preset/Custom bands.
      final BudsEqState cached = _mergeState(
        await LiveBridgePlatform.getBudsEqState(),
      );
      if (!mounted) return;
      if (_interactionVersion == version) {
        setState(() {
          _state = cached;
          _selectedPreset = _sanitizePreset(cached);
          _bands = _bandsForState(cached);
          _stablePreset = _selectedPreset;
          _stableBands = List<int>.from(_bands);
        });
        _remember();
      } else {
        _state = cached;
      }
      // Background refresh only fills anything still missing
      // (first read on a fresh session). It never locks the
      // screen and never overwrites a tap made meanwhile.
      final BudsEqState refreshed = _mergeState(
        await LiveBridgePlatform.getBudsEqState(refresh: true),
      );
      if (!mounted) return;
      setState(() {
        _state = refreshed;
        if (_interactionVersion == version && !_customPending) {
          _selectedPreset = _sanitizePreset(refreshed);
          _bands = _bandsForState(refreshed);
          _stablePreset = _selectedPreset;
          _stableBands = List<int>.from(_bands);
        }
      });
      _remember();
      // Session still reconnecting: keep retrying briefly
      // instead of leaving grey, dead pills on screen.
      if (!refreshed.connected && _loadAttempts < 6) {
        await Future<void>.delayed(const Duration(milliseconds: 700));
        if (mounted && _interactionVersion == version) {
          await _load();
        }
      }
    } catch (_) {
      // The clean Samsung-style screen has no status area.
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
    if (!_customPending) return;
    _customPending = false;
    unawaited(_applyBands());
  }

  Future<void> _applyBands({bool explicitCustomSelection = false}) async {
    _customPending = false;
    final List<int> bandsToApply = List<int>.from(_bands);
    _interactionVersion++;
    _remember();
    if (_eqWriteInFlight) {
      // Latest wins: never queue a stale drag/preset
      // sequence behind the write already on the wire.
      _pendingBands = bandsToApply;
      _pendingBandsExplicit = explicitCustomSelection;
      _pendingPreset = null;
      return;
    }
    _eqWriteInFlight = true;
    try {
      List<int>? nextBands = bandsToApply;
      while (nextBands != null) {
        final List<int> sending = nextBands;
        nextBands = null;
        try {
          final BudsEqState state = _mergeState(
            await LiveBridgePlatform.applyBudsEq(
              sending,
              explicitCustomSelection: explicitCustomSelection,
            ),
          );
          if (!mounted) return;
          if (state.error != null &&
              state.error != 'no_session' &&
              state.error != 'write_failed' &&
              state.error != 'read_failed') {
            if (_pendingBands == null && _pendingPreset == null) {
              setState(() {
                _state = state;
                _selectedPreset = _stablePreset;
                _bands = List<int>.from(_stableBands);
              });
            } else {
              _state = state;
            }
          } else {
            // Round 583: a transient session/write/read
            // failure keeps Custom selected with the edited
            // bands (native persists them for reapply);
            // reverting to the previous preset made Custom
            // look forgotten after every reconnect flap.
            _stablePreset = 6;
            _stableBands = List<int>.from(sending);
            if (_pendingBands == null && _pendingPreset == null) {
              setState(() {
                _state = state;
                _selectedPreset = 6;
                _bands = List<int>.from(sending);
              });
            } else {
              _state = state;
            }
          }
          _remember();
        } catch (_) {
          // Channel hiccup: keep Custom + edited bands,
          // exactly like the transient native errors above.
          _stablePreset = 6;
          _stableBands = List<int>.from(sending);
          if (_pendingBands == null && _pendingPreset == null) {
            setState(() {
              _selectedPreset = 6;
              _bands = List<int>.from(sending);
            });
          }
          _remember();
        }
        while (_pendingPreset != null) {
          final ({int? preset, bool enabled}) pending = _pendingPreset!;
          _pendingPreset = null;
          await _sendPreset(pending.preset, pending.enabled);
        }
        nextBands = _pendingBands;
        explicitCustomSelection = _pendingBandsExplicit;
        _pendingBands = null;
        _pendingBandsExplicit = false;
      }
    } finally {
      _eqWriteInFlight = false;
    }
  }

  Future<void> _restoreCustom() async {
    _customPending = false;
    _interactionVersion++;
    final List<int>? saved = _state?.savedBands;
    setState(() {
      if (saved != null && saved.length == 9) {
        _bands = List<int>.from(saved);
      }
      _selectedPreset = 6;
    });
    // Always send: selecting Custom with no saved profile
    // yet must not be a dead pill.
    await _applyBands(explicitCustomSelection: true);
  }

  Future<void> _sendPreset(int? preset, bool enabled) async {
    try {
      final BudsEqState state = _mergeState(
        await LiveBridgePlatform.applyBudsEqPreset(preset, enabled),
      );
      if (!mounted) return;
      // Round 581: only a truly unsupported preset reverts.
      // no_session/write_failed mean native saved the tap
      // for reapply on reconnect; bouncing back to Custom
      // made every other mode look unselectable. Sliders
      // stay locked outside Custom and saved Custom bands
      // are never written by a preset tap.
      if (state.error == 'unsupported_preset') {
        if (_pendingPreset == null && _pendingBands == null) {
          setState(() {
            _state = state;
            _selectedPreset = _stablePreset;
            _bands = List<int>.from(_stableBands);
          });
        } else {
          _state = state;
        }
      } else {
        _stablePreset = enabled ? preset : null;
        _stableBands = List<int>.from(_bandsForPreset(state, preset, enabled));
        if (_pendingPreset == null && _pendingBands == null) {
          setState(() {
            _state = state;
            _selectedPreset = _stablePreset;
            _bands = List<int>.from(_stableBands);
          });
        } else {
          _state = state;
        }
      }
      _remember();
    } catch (_) {
      // Channel hiccup: keep the tapped preset painted;
      // native selection/reapply owns the wire state.
      _stablePreset = enabled ? preset : null;
      _stableBands = List<int>.from(_bandsForPreset(_state, preset, enabled));
      if (_pendingPreset == null && _pendingBands == null) {
        setState(() {
          _selectedPreset = _stablePreset;
          _bands = List<int>.from(_stableBands);
        });
      }
      _remember();
    }
  }

  List<int> _bandsForPreset(BudsEqState? state, int? preset, bool enabled) {
    if (state != null &&
        preset != null &&
        preset >= 0 &&
        preset < state.presetBands.length &&
        state.presetBands[preset].length == 9) {
      return List<int>.from(state.presetBands[preset]);
    }
    if (preset == 6 &&
        state?.savedBands != null &&
        state!.savedBands!.length == 9) {
      return List<int>.from(state.savedBands!);
    }
    if (!enabled || preset == 0) {
      return List<int>.filled(9, 0);
    }
    return List<int>.from(_bands);
  }

  Future<void> _applyPreset(int? preset, bool enabled) async {
    _customPending = false;
    _interactionVersion++;
    // Optimistic like Samsung (REA jellymgr): button and
    // sliders move on tap, native saves on send, ACK is
    // confirmation only — never a gate that can leave the
    // screen stuck on the previous preset.
    setState(() {
      _selectedPreset = enabled ? preset : null;
      _bands = _bandsForPreset(_state, preset, enabled);
    });
    _remember();
    if (_eqWriteInFlight) {
      _pendingPreset = (preset: preset, enabled: enabled);
      _pendingBands = null;
      return;
    }
    _eqWriteInFlight = true;
    try {
      ({int? preset, bool enabled})? next = (preset: preset, enabled: enabled);
      while (next != null) {
        final ({int? preset, bool enabled}) sending = next;
        next = null;
        await _sendPreset(sending.preset, sending.enabled);
        if (_pendingBands != null) {
          final List<int> bands = _pendingBands!;
          final bool explicit = _pendingBandsExplicit;
          _pendingBands = null;
          _pendingBandsExplicit = false;
          _bands = List<int>.from(bands);
          if (explicit) _selectedPreset = 6;
          _eqWriteInFlight = false;
          await _applyBands(explicitCustomSelection: explicit);
          return;
        }
        next = _pendingPreset;
        _pendingPreset = null;
      }
    } finally {
      _eqWriteInFlight = false;
    }
  }

  @override
  Widget build(BuildContext context) {
    final BudsEqState? state = _state;
    // Round 355: pills stay live while the SPP session
    // reconnects; native apply waits for/reuses the
    // session. Greying them out was the stuck screen.
    final bool ready = state != null && state.supported;
    final bool isCustom = widget.customEq && _selectedPreset == 6;
    final List<String> labels = widget.presetCount >= 6
        ? _presetLabels
        : _legacyPresetLabels;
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
              if (widget.customEq) ...<Widget>[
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
                              enabled: ready && isCustom,
                              onChanged: (int value) {
                                // Round 577: editing in a preset
                                // must not switch to or overwrite
                                // Custom; only its pill selects it.
                                if (_selectedPreset != 6) return;
                                if (_bands[i] == value &&
                                    _selectedPreset == 6) {
                                  return;
                                }
                                _interactionVersion++;
                                setState(() {
                                  _bands[i] = value;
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
              ],
              for (int row = 0; row * 2 < labels.length; row++) ...<Widget>[
                Row(
                  children: <Widget>[
                    Expanded(
                      child: _presetPill(
                        label: labels[row * 2],
                        selected: _selectedPreset == row * 2,
                        enabled: ready,
                        onTap: () => unawaited(_applyPreset(row * 2, true)),
                      ),
                    ),
                    const SizedBox(width: 12),
                    if (row * 2 + 1 < labels.length)
                      Expanded(
                        child: _presetPill(
                          label: labels[row * 2 + 1],
                          selected: _selectedPreset == row * 2 + 1,
                          enabled: ready,
                          onTap: () =>
                              unawaited(_applyPreset(row * 2 + 1, true)),
                        ),
                      )
                    else
                      const Expanded(child: SizedBox()),
                  ],
                ),
                const SizedBox(height: 12),
              ],
              if (widget.customEq || widget.presetCount < 6) // Tắt only legacy
                Row(
                  children: <Widget>[
                    Expanded(
                      child: _presetPill(
                        label: widget.customEq ? 'Tùy chỉnh' : 'Tắt',
                        selected: widget.customEq
                            ? isCustom
                            : _selectedPreset == null,
                        enabled: ready,
                        onTap: () => unawaited(
                          widget.customEq
                              ? _restoreCustom()
                              : _applyPreset(null, false),
                        ),
                      ),
                    ),
                    const Expanded(child: SizedBox()),
                  ],
                ),
              const SizedBox(height: 20),
              Text(
                widget.customEq
                    ? 'Chọn Tùy chỉnh rồi kéo các thanh trượt. '
                          'Chế độ khác giữ nguyên và không ghi đè Tùy chỉnh.'
                    : '${widget.modelName ?? 'Galaxy Buds'} dùng '
                          'preset EQ của Samsung, không có '
                          'Tùy chỉnh 9 dải tần.',
                style: const TextStyle(color: Color(0xFF9E9EA7), fontSize: 13),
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
          color: selected ? const Color(0xFF2E7CF6) : const Color(0xFF3A3A3C),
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
          style: const TextStyle(color: Color(0xFF9E9EA7), fontSize: 13),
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
                final double f = (1 - (local.dy / height)).clamp(0.0, 1.0);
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
                            color: enabled ? blue : const Color(0xFF636366),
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
          style: const TextStyle(color: Color(0xFF9E9EA7), fontSize: 12),
        ),
      ],
    );
  }
}
