import 'dart:async';
import 'dart:math' as math;
import 'dart:convert';
import 'dart:typed_data';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart' show rootBundle;

import '../../platform/livebridge_platform.dart';
import 'buds_eq_screen.dart';
import 'buds_feature_screens.dart';

/// Round 286: Galaxy Buds home, Samsung One UI style.
///
/// One home for the whole Buds line: the native model
/// capability catalog decides which entries exist, so a model
/// never shows a control its firmware does not have. Buds3 is
/// wired end to end (battery, ANC/Tắt, Equalizer); supported
/// entries whose protocol is not implemented yet are shown
/// disabled with a "Sắp có" badge instead of a fake action.
class BudsHomeScreen extends StatefulWidget {
  const BudsHomeScreen({super.key});

  @override
  State<BudsHomeScreen> createState() => _BudsHomeScreenState();
}

class _BudsHomeScreenState extends State<BudsHomeScreen>
    with SingleTickerProviderStateMixin {
  BudsHomeState? _state;
  Timer? _poll;
  StreamSubscription<BudsHomeState>? _events;

  // Round 314: Galaxy Buds home noise slider mirrors Now Bar.
  // One blue thumb slides between the endpoint circles and the
  // blue fill transmits through the grey track behind it. The
  // slide eases to an 87% hold and only reaches the endpoint
  // on real Buds confirmation; switches rest for the same
  // shared 1s cooldown as Now Bar (owner request), so rapid
  // back-and-forth taps are ignored on either surface. The
  // AnimationController ticks at the display refresh rate
  // (60-120Hz), matching the Now Bar frame loop.
  late final AnimationController _noiseAnim;
  final ValueNotifier<double> _noiseThumbNotifier = ValueNotifier<double>(0);
  double get _noiseThumb => _noiseThumbNotifier.value;
  set _noiseThumb(double value) => _noiseThumbNotifier.value = value;
  bool _noiseThumbKnown = false;
  double _noiseAnimFrom = 0;
  double _noiseAnimTo = 0;
  String? _noiseTargetMode;
  int _noiseLocalGeneration = 0;
  int _noiseNativeGeneration = 0;
  int _noiseFinishedGeneration = 0;
  final Stopwatch _noiseClock = Stopwatch()..start();
  int _noiseCooldownUntilMs = 0;

  @override
  void initState() {
    super.initState();
    _noiseAnim = AnimationController(vsync: this)
      ..addListener(() {
        final double t = _noiseAnim.value.clamp(0.0, 1.0);
        final double eased = 1 - math.pow(1 - t, 1.6).toDouble();
        _noiseThumbKnown = true;
        // Only the slider listens, so 60-120Hz frames never
        // rebuild the whole home screen.
        _noiseThumb = _noiseAnimFrom + (_noiseAnimTo - _noiseAnimFrom) * eased;
      });
    WidgetsBinding.instance.addPostFrameCallback((_) {
      unawaited(_load(refresh: true));
    });
    // Round 288: SPP/BLE/ACL events push straight to this page;
    // the slow poll is only a safety net if the stream drops.
    // Round 314: events also carry the pending switch and the
    // shared cooldown, including switches started on Now Bar.
    _events = LiveBridgePlatform.budsHomeEvents().listen((BudsHomeState state) {
      if (mounted) _acceptState(state);
    }, onError: (_) {});
    _poll = Timer.periodic(const Duration(seconds: 10), (_) {
      unawaited(_load());
    });
  }

  @override
  void dispose() {
    _events?.cancel();
    _poll?.cancel();
    _noiseAnim.dispose();
    _noiseThumbNotifier.dispose();
    super.dispose();
  }

  Future<void> _load({bool refresh = false}) async {
    try {
      final BudsHomeState state = await LiveBridgePlatform.getBudsHomeState(
        refresh: refresh,
      );
      if (mounted) _acceptState(state);
    } catch (_) {
      // Keep the last known state on a transient channel error.
    }
  }

  static List<String> _orderedNoiseModes(BudsHomeState state) => <String>[
    if (state.noiseModes.contains('OFF')) 'OFF',
    ...state.noiseModes.where((String m) => m != 'OFF'),
  ];

  void _animateNoiseThumb(double to, Duration duration) {
    _noiseAnimFrom = _noiseThumb;
    _noiseAnimTo = to;
    _noiseThumbKnown = true;
    if (duration <= Duration.zero ||
        (_noiseAnimTo - _noiseAnimFrom).abs() < 0.001) {
      _noiseAnim.stop();
      _noiseThumb = to;
      return;
    }
    _noiseAnim.duration = duration;
    unawaited(_noiseAnim.forward(from: 0));
  }

  Duration _noiseSlideDuration(double from, double to) {
    final int ms = (740 * (to - from).abs() / 0.87).round();
    return Duration(milliseconds: ms.clamp(120, 740));
  }

  void _acceptState(BudsHomeState state) {
    if (!mounted) return;
    setState(() => _state = state);
    if (state.noiseCooldownMs > 0) {
      final int until = _noiseClock.elapsedMilliseconds + state.noiseCooldownMs;
      if (until > _noiseCooldownUntilMs) {
        _noiseCooldownUntilMs = until;
      }
    }
    final List<String> modes = _orderedNoiseModes(state);
    if (modes.length < 2) return;
    final int confirmedIndex = modes.indexOf(state.noiseMode ?? '');
    final String? pending = state.noisePendingMode;
    final int pendingIndex = pending == null ? -1 : modes.indexOf(pending);
    final bool stalePending =
        state.noisePendingGeneration != 0 &&
        state.noisePendingGeneration <= _noiseFinishedGeneration;
    if (pending != null && pendingIndex >= 0 && !stalePending) {
      if (_noiseTargetMode == pending) {
        // Our own tap (or the same switch already animating):
        // just learn the native generation, never restart.
        _noiseNativeGeneration = state.noisePendingGeneration;
        return;
      }
      // Switch started on Now Bar, or a reverse switch after
      // the cooldown: slide from the thumb's actual position.
      final int fromIndex = modes.indexOf(
        state.noisePendingFromMode ?? state.noiseMode ?? '',
      );
      final double nativePosition = fromIndex >= 0
          ? fromIndex +
                (pendingIndex - fromIndex) *
                    state.noisePendingProgress.clamp(0.0, 1.0)
          : pendingIndex.toDouble();
      if (!_noiseThumbKnown || (_noiseThumb - nativePosition).abs() > 0.25) {
        _noiseThumb = nativePosition;
        _noiseThumbKnown = true;
      }
      _noiseTargetMode = pending;
      _noiseNativeGeneration = state.noisePendingGeneration;
      final double hold = fromIndex >= 0
          ? fromIndex + (pendingIndex - fromIndex) * 0.87
          : pendingIndex.toDouble();
      _animateNoiseThumb(hold, _noiseSlideDuration(_noiseThumb, hold));
      return;
    }
    if (_noiseTargetMode != null) {
      // Pending cleared: complete only if the buds really
      // confirmed the target, otherwise slide back. This is
      // the same confirmation gate as Now Bar.
      final String target = _noiseTargetMode!;
      _noiseTargetMode = null;
      if (_noiseNativeGeneration > _noiseFinishedGeneration) {
        _noiseFinishedGeneration = _noiseNativeGeneration;
      }
      _noiseNativeGeneration = 0;
      if (confirmedIndex >= 0) {
        _animateNoiseThumb(
          confirmedIndex.toDouble(),
          Duration(milliseconds: state.noiseMode == target ? 140 : 320),
        );
      }
      return;
    }
    if (confirmedIndex >= 0) {
      if (!_noiseThumbKnown) {
        _noiseThumb = confirmedIndex.toDouble();
        _noiseThumbKnown = true;
      } else if (!_noiseAnim.isAnimating &&
          (_noiseThumb - confirmedIndex).abs() > 0.001) {
        // External change (pinch-hold on the earbud).
        _animateNoiseThumb(
          confirmedIndex.toDouble(),
          const Duration(milliseconds: 400),
        );
      }
    }
  }

  Future<void> _setNoiseMode(String mode) async {
    final BudsHomeState? state = _state;
    if (state == null) return;
    // Round 314: same 1s rest between switches as Now Bar.
    // Taps inside the cooldown are ignored, never queued.
    if (_noiseClock.elapsedMilliseconds < _noiseCooldownUntilMs) {
      return;
    }
    if (_noiseTargetMode == mode) return;
    if (_noiseTargetMode == null && state.noiseMode == mode) return;
    final List<String> modes = _orderedNoiseModes(state);
    final int targetIndex = modes.indexOf(mode);
    if (targetIndex < 0) return;
    final String? fromMode = _noiseTargetMode ?? state.noiseMode;
    final int fromIndex = modes.indexOf(fromMode ?? '');
    if (!_noiseThumbKnown && fromIndex >= 0) {
      _noiseThumb = fromIndex.toDouble();
      _noiseThumbKnown = true;
    }
    final int localGeneration = ++_noiseLocalGeneration;
    if (_noiseNativeGeneration > _noiseFinishedGeneration) {
      _noiseFinishedGeneration = _noiseNativeGeneration;
    }
    _noiseNativeGeneration = 0;
    _noiseTargetMode = mode;
    _noiseCooldownUntilMs = _noiseClock.elapsedMilliseconds + 1000;
    final double hold = fromIndex >= 0
        ? fromIndex + (targetIndex - fromIndex) * 0.87
        : targetIndex.toDouble();
    _animateNoiseThumb(hold, _noiseSlideDuration(_noiseThumb, hold));
    try {
      final BudsHomeState reply = await LiveBridgePlatform.setBudsNoiseMode(
        mode,
      );
      if (!mounted || localGeneration != _noiseLocalGeneration) {
        return;
      }
      if (!reply.noiseTapAccepted) {
        // Native shared cooldown (e.g. a Now Bar switch just
        // before this tap): the switch never started, so do
        // not keep animating toward it. _acceptState then
        // mirrors whatever switch is actually pending.
        _noiseTargetMode = null;
        _acceptState(reply);
        if (_noiseTargetMode == null) {
          final List<String> replyModes = _orderedNoiseModes(reply);
          final int confirmedIndex = replyModes.indexOf(reply.noiseMode ?? '');
          if (confirmedIndex >= 0) {
            _animateNoiseThumb(
              confirmedIndex.toDouble(),
              const Duration(milliseconds: 320),
            );
          }
        }
        return;
      }
      _acceptState(reply);
    } catch (_) {
      if (!mounted || localGeneration != _noiseLocalGeneration) {
        return;
      }
      _noiseTargetMode = null;
      final BudsHomeState? current = _state;
      if (current != null) {
        final int confirmedIndex = _orderedNoiseModes(
          current,
        ).indexOf(current.noiseMode ?? '');
        if (confirmedIndex >= 0) {
          _animateNoiseThumb(
            confirmedIndex.toDouble(),
            const Duration(milliseconds: 320),
          );
        }
      }
    }
  }

  static String _noiseLabel(String mode) => switch (mode) {
    'ANC' => 'ANC',
    'AMBIENT' => 'Ambient',
    'ADAPTIVE' => 'Adaptive',
    _ => 'Tắt',
  };

  @override
  Widget build(BuildContext context) {
    final BudsHomeState? state = _state;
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
                  Expanded(
                    child: Text(
                      state?.modelName ?? 'Galaxy Buds',
                      style: const TextStyle(
                        color: Colors.white,
                        fontSize: 28,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                  ),
                  GestureDetector(
                    onTap: () => unawaited(_load(refresh: true)),
                    behavior: HitTestBehavior.opaque,
                    child: const SizedBox(
                      width: 40,
                      height: 40,
                      child: Icon(
                        Icons.refresh,
                        color: Colors.white,
                        size: 22,
                      ),
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 24),
              if (state == null || !state.connected)
                const _Card(
                  child: Padding(
                    padding: EdgeInsets.symmetric(vertical: 32),
                    child: Center(
                      child: Text(
                        'Chưa kết nối Galaxy Buds',
                        style: TextStyle(
                          color: Color(0xFF9E9EA7),
                          fontSize: 16,
                        ),
                      ),
                    ),
                  ),
                )
              else ...<Widget>[
                _hero(state),
                if (state.hasFeature('NOISE_CONTROL')) ...<Widget>[
                  const SizedBox(height: 16),
                  _noiseCard(state),
                ],
                const SizedBox(height: 16),
                _entries(state),
              ],
            ],
          ),
        ),
      ),
    );
  }

  Widget _hero(BudsHomeState state) {
    return _Card(
      child: Column(
        children: <Widget>[
          _modelImage(state),
          const SizedBox(height: 12),
          Text(
            state.deviceName ?? state.modelName ?? 'Galaxy Buds',
            textAlign: TextAlign.center,
            style: const TextStyle(
              color: Colors.white,
              fontSize: 20,
              fontWeight: FontWeight.w600,
            ),
          ),
          const SizedBox(height: 4),
          const Text(
            'Đã kết nối',
            style: TextStyle(color: Color(0xFF2E7CF6), fontSize: 14),
          ),
          const SizedBox(height: 20),
          Row(
            // Top-align the three columns: with the default center
            // alignment a two-line status (e.g. "Đã kết nối ·
            // Đang đeo") makes its column taller and pushes its
            // label and % up out of line with the others.
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              _battery('Trái', state.batteryLeft, state.chargingLeft,
                  _status(state.connectedLeft, state.wearingLeft,
                      state.inCaseLeft, state.chargingLeft)),
              _battery('Phải', state.batteryRight, state.chargingRight,
                  _status(state.connectedRight, state.wearingRight,
                      state.inCaseRight, state.chargingRight)),
              if (state.reportsCaseBattery)
                _battery('Hộp', state.batteryCase, state.chargingCase,
                    _status(state.connectedCase, false, false,
                        state.chargingCase)),
            ],
          ),
        ],
      ),
    );
  }

  /// Official Samsung product PNGs by connected model. Models
  /// without an official PNG yet keep the neutral earbuds icon
  /// instead of showing another model's photo.
  // Official PNGs are stored as base64 text assets: the GitHub
  // connector snapshot push only carries UTF-8 files, so a raw
  // binary PNG cannot be pushed through it. Decoding at runtime
  // reproduces the exact PNG bytes.
  static final Map<String, Future<Uint8List>> _pngCache =
      <String, Future<Uint8List>>{};

  static Future<Uint8List> _loadPng(String asset) =>
      _pngCache.putIfAbsent(asset, () async {
        final String encoded = await rootBundle.loadString(asset);
        return base64Decode(encoded.replaceAll(RegExp(r'\s'), ''));
      });

  Widget _modelImage(BudsHomeState state) {
    // Round 299 PNG is the Silver variant. A known White pair
    // uses the White asset when present; unknown colour keeps
    // the Round 299 image instead of guessing.
    const Map<String, String> officialPngByModelColor =
        <String, String>{
      'BUDS3|Silver': 'assets/buds/galaxy-buds3.png.b64',
      'BUDS3|White': 'assets/buds/galaxy-buds3-white.png.b64',
      'BUDS3|': 'assets/buds/galaxy-buds3.png.b64',
    };
    final String? asset =
        officialPngByModelColor['${state.model}|${state.colorName ?? ''}'];
    const Widget fallback = Icon(
      Icons.earbuds,
      color: Colors.white,
      size: 72,
    );
    if (asset == null) return fallback;
    return FutureBuilder<Uint8List>(
      future: _loadPng(asset),
      builder: (BuildContext context, AsyncSnapshot<Uint8List> snapshot) {
        final Uint8List? bytes = snapshot.data;
        if (bytes == null) return fallback;
        return Image.memory(
          bytes,
          // Samsung One UI 8 home hero frame: 150x100dp.
          width: 150,
          height: 100,
          fit: BoxFit.contain,
          filterQuality: FilterQuality.high,
          semanticLabel: state.modelName ?? 'Galaxy Buds',
          errorBuilder: (_, __, ___) => fallback,
        );
      },
    );
  }

  static String _status(
          bool connected, bool wearing, bool inCase, bool charging) =>
      charging
          ? 'Đang sạc'
          : wearing
              ? 'Đã kết nối · Đang đeo'
              : inCase
                  ? 'Trong hộp'
                  : connected
                      ? 'Đã kết nối'
                      : 'Đã ngắt kết nối';

  Widget _battery(String label, int? level, bool charging, String status) {
    // Fixed-height rows so Trái/Phải/Hộp labels, % values and
    // status lines sit on the same horizontal lines even when
    // one earbud is disconnected ('--') or a status wraps to
    // two lines.
    return Expanded(
      child: Column(
        children: <Widget>[
          SizedBox(
            height: 18,
            child: Text(
              label,
              style: const TextStyle(
                color: Color(0xFF9E9EA7),
                fontSize: 13,
                height: 1.2,
              ),
            ),
          ),
          const SizedBox(height: 4),
          SizedBox(
            height: 24,
            child: Row(
              mainAxisAlignment: MainAxisAlignment.center,
              crossAxisAlignment: CrossAxisAlignment.center,
              children: <Widget>[
                // Round 290: white bolt icon, never the colored
                // emoji glyph, matching the Now Bar bolt.
                if (charging && level != null)
                  const Icon(Icons.bolt, color: Colors.white, size: 16),
                Text(
                  level == null ? '--' : '$level%',
                  style: const TextStyle(
                    color: Colors.white,
                    fontSize: 18,
                    fontWeight: FontWeight.w600,
                    height: 1.2,
                  ),
                ),
              ],
            ),
          ),
          const SizedBox(height: 2),
          SizedBox(
            // Two status lines at 11pt: a one-line status keeps
            // the same block height as a wrapped one.
            height: 28,
            child: Text(
              status,
              textAlign: TextAlign.center,
              maxLines: 2,
              style: const TextStyle(
                color: Color(0xFF9E9EA7),
                fontSize: 11,
                height: 1.25,
              ),
            ),
          ),
        ],
      ),
    );
  }

  Widget _noiseCard(BudsHomeState state) {
    // Samsung One UI 8 (REA jellymgr): no visible title, a
    // stop slider — Tắt left, Loại bỏ tiếng ồn chủ động right
    // for Buds3, 44dp circles, 6dp track, 12sp labels.
    // Round 314: one blue thumb slides between the stops and
    // the blue fill transmits through the grey track behind
    // it (ahead stays grey), filling toward ANC and draining
    // back toward Tắt, exactly like Now Bar. Multi-mode
    // models use the same slider with short labels.
    final List<String> modes = _orderedNoiseModes(state);
    if (modes.length < 2) return const SizedBox.shrink();
    return Semantics(
      label: 'Kiểm soát tiếng ồn',
      child: _Card(
        child: Padding(
          padding: const EdgeInsets.only(top: 8, bottom: 2),
          child: ValueListenableBuilder<double>(
            valueListenable: _noiseThumbNotifier,
            builder: (BuildContext context, double thumbValue, Widget? child) {
              return LayoutBuilder(
                builder: (BuildContext context, BoxConstraints constraints) {
                  final double width = constraints.maxWidth;
                  final double segment = width / modes.length;
                  final List<double> centers = <double>[
                    for (int i = 0; i < modes.length; i++) segment * (i + 0.5),
                  ];
                  final double thumbPosition = thumbValue.clamp(
                    0.0,
                    (modes.length - 1).toDouble(),
                  );
                  final int lower = thumbPosition.floor().clamp(
                    0,
                    modes.length - 1,
                  );
                  final int upper = math.min(lower + 1, modes.length - 1);
                  final double thumbX =
                      centers[lower] +
                      (centers[upper] - centers[lower]) *
                          (thumbPosition - lower);
                  final int highlighted = thumbPosition.round().clamp(
                    0,
                    modes.length - 1,
                  );
                  const Color blue = Color(0xFF387AFF);
                  const Color trackGrey = Color(0xFF3E3E3E);
                  String labelFor(String mode) =>
                      mode == 'ANC' && modes.length == 2
                      ? 'Loại bỏ tiếng ồn chủ động'
                      : _noiseLabel(mode);
                  return SizedBox(
                    height: 78,
                    child: Stack(
                      children: <Widget>[
                        // Grey track behind the circles.
                        Positioned(
                          top: 19,
                          left: centers.first,
                          width: centers.last - centers.first,
                          child: Container(
                            height: 6,
                            decoration: BoxDecoration(
                              color: trackGrey,
                              borderRadius: BorderRadius.circular(3),
                            ),
                          ),
                        ),
                        // Blue fill transmitted through the track,
                        // ending exactly under the thumb centre.
                        if (_noiseThumbKnown && thumbX > centers.first)
                          Positioned(
                            top: 19,
                            left: centers.first,
                            width: thumbX - centers.first,
                            child: Container(
                              height: 6,
                              decoration: BoxDecoration(
                                color: blue,
                                borderRadius: BorderRadius.circular(3),
                              ),
                            ),
                          ),
                        // Dark stop circles with person icons.
                        for (int i = 0; i < modes.length; i++)
                          Positioned(
                            top: 0,
                            left: centers[i] - 22,
                            child: Container(
                              width: 44,
                              height: 44,
                              decoration: const BoxDecoration(
                                shape: BoxShape.circle,
                                color: trackGrey,
                              ),
                              child: Icon(
                                Icons.person,
                                color: Colors.white.withValues(
                                  alpha: modes[i] == 'OFF' ? 0.4 : 1,
                                ),
                                size: 26,
                              ),
                            ),
                          ),
                        // The one blue thumb.
                        if (_noiseThumbKnown)
                          Positioned(
                            top: 0,
                            left: thumbX - 22,
                            child: Container(
                              width: 44,
                              height: 44,
                              decoration: const BoxDecoration(
                                shape: BoxShape.circle,
                                color: blue,
                              ),
                              child: const Icon(
                                Icons.person,
                                color: Colors.white,
                                size: 26,
                              ),
                            ),
                          ),
                        // Labels below, nearest the thumb in blue.
                        for (int i = 0; i < modes.length; i++)
                          Positioned(
                            top: 52,
                            left:
                                (centers[i] -
                                        (modes.length == 2
                                            ? 95
                                            : segment / 2 + 15))
                                    .clamp(
                                      0.0,
                                      math.max(
                                        0.0,
                                        width -
                                            (modes.length == 2
                                                ? 190
                                                : segment + 30),
                                      ),
                                    ),
                            width: modes.length == 2 ? 190 : segment + 30,
                            child: Text(
                              labelFor(modes[i]),
                              textAlign: TextAlign.center,
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: TextStyle(
                                color: _noiseThumbKnown && i == highlighted
                                    ? blue
                                    : const Color(0xFFFAFAFF),
                                fontSize: 12,
                                fontWeight: _noiseThumbKnown && i == highlighted
                                    ? FontWeight.w600
                                    : FontWeight.w400,
                              ),
                            ),
                          ),
                        // Tap areas, one per stop, full height.
                        // Cooldown/confirmation live in
                        // _setNoiseMode, mirroring Now Bar.
                        for (int i = 0; i < modes.length; i++)
                          Positioned(
                            top: 0,
                            bottom: 0,
                            left: segment * i,
                            width: segment,
                            child: Semantics(
                              button: true,
                              label: labelFor(modes[i]),
                              child: GestureDetector(
                                behavior: HitTestBehavior.opaque,
                                onTap: () => unawaited(_setNoiseMode(modes[i])),
                                child: const SizedBox.expand(),
                              ),
                            ),
                          ),
                      ],
                    ),
                  );
                },
              );
            },
          ),
        ),
      ),
    );
  }

  void _openFeature(
    String title,
    Widget Function(
      BudsHomeState,
      Future<void> Function(String, {int value, int left, int right}),
    ) builder,
  ) {
    final BudsHomeState? state = _state;
    if (state == null) return;
    unawaited(
      Navigator.of(context).push(
        MaterialPageRoute<void>(
          builder: (BuildContext context) => BudsFeatureScreen(
            title: title,
            initial: state,
            builder: builder,
          ),
        ),
      ),
    );
  }

  Widget _entries(BudsHomeState state) {
    final bool customEq = state.hasFeature('CUSTOM_EQUALIZER');
    final List<Widget> rows = <Widget>[
      if (state.hasFeature('EQUALIZER'))
        _entry(
          icon: Icons.equalizer,
          title: 'Equalizer',
          subtitle: customEq
              ? 'Cân bằng, Tăng âm trầm, Tùy chỉnh 9 dải tần'
              : 'Preset của ${state.modelName ?? 'Galaxy Buds'}',
          // Preset-only models: protocol not wired yet, so the
          // entry is disabled rather than opening a dead page.
          comingSoon: !customEq,
          onTap: customEq
              ? () {
                  unawaited(
                    Navigator.of(context).push(
                      MaterialPageRoute<void>(
                        builder: (BuildContext context) =>
                            const BudsEqScreen(),
                      ),
                    ),
                  );
                }
              : null,
        ),
      if (state.hasFeature('TOUCH_CONTROLS'))
        _entry(
          icon: Icons.touch_app_outlined,
          title: 'Điều khiển cảm ứng',
          subtitle: 'Nhấn giữ tai trái/phải, khóa cảm ứng',
          onTap: () => _openFeature(
            'Điều khiển cảm ứng',
            touchControlsBody,
          ),
        ),
      if (state.hasFeature('IN_EAR_DETECTION'))
        _entry(
          icon: Icons.hearing_outlined,
          title: 'Nhận diện đeo tai',
          subtitle: 'Tự tạm dừng / phát nhạc',
          onTap: () => _openFeature('Nhận diện đeo tai', inEarBody),
        ),
      if (state.hasFeature('FIND_EARBUDS'))
        _entry(
          icon: Icons.ring_volume_outlined,
          title: 'Tìm tai nghe',
          subtitle: 'Phát tiếng tai trái / phải',
          onTap: () => _openFeature(
            'Tìm tai nghe',
            (BudsHomeState s, send) =>
                FindEarbudsBody(state: s, send: send),
          ),
        ),
      if (state.hasFeature('AUDIO'))
        _entry(
          icon: Icons.spatial_audio_outlined,
          title: 'Âm thanh',
          subtitle:
              'Nhận diện giọng nói, Adaptive EQ, cân bằng trái / phải',
          onTap: () => _openFeature('Âm thanh', audioBody),
        ),
      if (state.hasFeature('FIT_TEST'))
        _entry(
          icon: Icons.hearing,
          title: 'Kiểm tra độ vừa tai',
          subtitle: 'Đeo cả hai tai để kiểm tra',
          onTap: () => _openFeature(
            'Kiểm tra độ vừa tai',
            (BudsHomeState s, send) =>
                FitTestBody(state: s, send: send),
          ),
        ),
      if (state.hasFeature('SEAMLESS_CONNECTION'))
        _entry(
          icon: Icons.swap_horiz,
          title: 'Kết nối liền mạch',
          subtitle: 'Tự chuyển giữa thiết bị Samsung',
          onTap: () =>
              _openFeature('Kết nối liền mạch', seamlessBody),
        ),
      if (state.hasFeature('VOICE_CONTROLS'))
        _entry(
          icon: Icons.mic_outlined,
          title: 'Điều khiển giọng nói',
          subtitle: 'Bixby, cài đặt trong ứng dụng Samsung',
          onTap: () => _openFeature(
              'Điều khiển giọng nói', voiceControlsBody),
        ),
      if (state.hasFeature('GAMING_MODE'))
        _entry(
          icon: Icons.sports_esports_outlined,
          title: 'Chế độ chơi game',
          subtitle: 'Giảm độ trễ âm thanh',
          onTap: () => _openFeature('Chế độ chơi game', gamingBody),
        ),
      if (state.hasFeature('NOTIFICATIONS'))
        _entry(
          icon: Icons.notifications_outlined,
          title: 'Thông báo',
          subtitle: 'Thông báo giọng nói qua tai nghe',
          onTap: () => _openFeature('Thông báo', notificationsBody),
        ),
      if (state.hasFeature('TIPS'))
        _entry(
          icon: Icons.lightbulb_outline,
          title: 'Mẹo và hướng dẫn',
          subtitle: 'Cử chỉ, ghép nối, manual',
          onTap: () =>
              _openFeature('Mẹo và hướng dẫn', tipsBody),
        ),
      if (state.hasFeature('ABOUT'))
        _entry(
          icon: Icons.info_outline,
          title: 'Thông tin tai nghe',
          subtitle: state.modelName ?? 'Galaxy Buds',
          onTap: () => _openFeature(
            'Thông tin tai nghe',
            (BudsHomeState s, send) => aboutBody(s, send),
          ),
        ),
    ];
    return _Card(
      padding: EdgeInsets.zero,
      child: Column(
        children: <Widget>[
          for (int i = 0; i < rows.length; i++) ...<Widget>[
            rows[i],
            if (i != rows.length - 1)
              const Divider(
                height: 1,
                indent: 68,
                color: Color(0xFF2C2C2E),
              ),
          ],
        ],
      ),
    );
  }

  Widget _entry({
    required IconData icon,
    required String title,
    required String subtitle,
    bool comingSoon = false,
    VoidCallback? onTap,
  }) {
    final bool enabled = !comingSoon && onTap != null;
    return GestureDetector(
      onTap: enabled ? onTap : null,
      behavior: HitTestBehavior.opaque,
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 16),
        child: Row(
          children: <Widget>[
            Icon(
              icon,
              color: enabled ? Colors.white : const Color(0xFF636366),
              size: 26,
            ),
            const SizedBox(width: 22),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  Text(
                    title,
                    style: TextStyle(
                      color:
                          enabled ? Colors.white : const Color(0xFF9E9EA7),
                      fontSize: 16,
                      fontWeight: FontWeight.w500,
                    ),
                  ),
                  const SizedBox(height: 2),
                  Text(
                    subtitle,
                    style: const TextStyle(
                      color: Color(0xFF636366),
                      fontSize: 13,
                    ),
                  ),
                ],
              ),
            ),
            if (comingSoon)
              Container(
                padding:
                    const EdgeInsets.symmetric(horizontal: 10, vertical: 4),
                decoration: BoxDecoration(
                  color: const Color(0xFF3A3A3C),
                  borderRadius: BorderRadius.circular(12),
                ),
                child: const Text(
                  'Sắp có',
                  style: TextStyle(
                    color: Color(0xFF9E9EA7),
                    fontSize: 12,
                    fontWeight: FontWeight.w600,
                  ),
                ),
              )
            else
              const Icon(
                Icons.chevron_right,
                color: Color(0xFF636366),
                size: 22,
              ),
          ],
        ),
      ),
    );
  }
}

class _Card extends StatelessWidget {
  const _Card({
    required this.child,
    this.padding = const EdgeInsets.all(20),
  });

  final Widget child;
  final EdgeInsets padding;

  @override
  Widget build(BuildContext context) {
    return Container(
      width: double.infinity,
      padding: padding,
      decoration: BoxDecoration(
        color: const Color(0xFF1C1C1E),
        borderRadius: BorderRadius.circular(28),
      ),
      child: child,
    );
  }
}
