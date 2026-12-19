import 'dart:async';

import 'package:flutter/material.dart';

import '../../platform/livebridge_platform.dart';
import '../../theme/livebridge_tokens.dart';
import '../../widgets/redesign/lb_detail_screen.dart';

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
    final LbPalette palette = LbPalette.of(context);
    final BudsEqState? state = _state;
    final bool ready = state != null && state.connected && !_busy;
    return LbDetailScreen(
      title: 'EQ Galaxy Buds',
      children: <Widget>[
        Text(
          state?.deviceName ??
              (_vi ? 'Galaxy Buds3 / Buds4' : 'Galaxy Buds3 / Buds4'),
          style: LbTextStyles.body.copyWith(color: palette.textPrimary),
        ),
        const SizedBox(height: LbSpacing.sm),
        Text(
          _status ?? (_vi ? 'Đang đọc EQ…' : 'Reading EQ…'),
          style: LbTextStyles.body.copyWith(color: palette.textSecondary),
        ),
        const SizedBox(height: LbSpacing.md),
        Wrap(
          spacing: LbSpacing.sm,
          runSpacing: LbSpacing.sm,
          children: <Widget>[
            ChoiceChip(
              label: Text(_vi ? 'Tắt' : 'Off'),
              selected: _selectedPreset == null && state != null && !state.enabled,
              onSelected: ready
                  ? (_) => unawaited(_applyPreset(null, false))
                  : null,
            ),
            for (int i = 0; i < _presetLabels.length; i++)
              ChoiceChip(
                label: Text(_presetLabels[i]),
                selected: _selectedPreset == i,
                onSelected: ready
                    ? (_) => unawaited(_applyPreset(i, true))
                    : null,
              ),
            ChoiceChip(
              label: const Text('Custom'),
              selected: _selectedPreset == 6,
              onSelected: ready
                  ? (_) => setState(() => _selectedPreset = 6)
                  : null,
            ),
          ],
        ),
        const SizedBox(height: LbSpacing.md),
        for (int i = 0; i < 9; i++)
          Row(
            children: <Widget>[
              SizedBox(
                width: 64,
                child: Text(
                  _bandLabels[i],
                  style: LbTextStyles.body
                      .copyWith(color: palette.textSecondary),
                ),
              ),
              Expanded(
                child: Slider(
                  value: _bands[i].toDouble(),
                  min: -10,
                  max: 10,
                  divisions: 20,
                  label: '${_bands[i]}',
                  onChanged: ready
                      ? (double value) {
                          setState(() {
                            _bands[i] = value.round();
                            _selectedPreset = 6;
                            _customDirty = true;
                          });
                        }
                      : null,
                ),
              ),
              SizedBox(
                width: 40,
                child: Text(
                  _bands[i] > 0 ? '+${_bands[i]}' : '${_bands[i]}',
                  textAlign: TextAlign.end,
                  style: LbTextStyles.body
                      .copyWith(color: palette.textPrimary),
                ),
              ),
            ],
          ),
        const SizedBox(height: LbSpacing.md),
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
            const SizedBox(width: LbSpacing.sm),
            OutlinedButton(
              onPressed:
                  _busy ? null : () => unawaited(_load(refresh: true)),
              child: Text(_vi ? 'Đọc lại' : 'Re-read'),
            ),
          ],
        ),
        const SizedBox(height: LbSpacing.md),
        SwitchListTile(
          contentPadding: EdgeInsets.zero,
          title: Text(
            _vi ? 'LiveBridge giữ EQ' : 'LiveBridge keeps EQ',
            style: LbTextStyles.body.copyWith(color: palette.textPrimary),
          ),
          subtitle: Text(
            _vi
                ? 'Áp lại EQ đã lưu sau mỗi lần kết nối. Tắt để nhận EQ '
                    'chỉnh trong Galaxy Buds3/Customize.'
                : 'Re-applies the saved EQ on reconnect. Turn off to '
                    'adopt EQ edited in Galaxy Buds3/Customize.',
            style:
                LbTextStyles.body.copyWith(color: palette.textSecondary),
          ),
          value: state?.ownership ?? false,
          onChanged: ready
              ? (bool value) => unawaited(_setOwnership(value))
              : null,
        ),
      ],
    );
  }
}
