import 'dart:async';
import 'package:flutter/material.dart';
import '../../platform/livebridge_platform.dart';
import 'buds_eq_screen.dart';
import 'buds_feature_screens.dart';
import 'buds_official_image.dart';
import 'buds_part_icon.dart';

/// Round 329: noise-slider stop centres, mirrored by
/// GalaxyBudsNoiseSliderGeometry for the Now Bar bitmap.
/// Round 327 fixed span for every mode count (no per-count
/// auto spacing); edge inset 38dp instead of 34dp makes
/// the span just 8dp shorter, matching the 48dp circles.
List<double> budsNoiseSliderCenters(double width, int modeCount) {
  assert(width >= 0);
  assert(modeCount >= 1 && modeCount <= 4);
  if (modeCount == 1) return <double>[width / 2];
  final double edgeInset = width / 4 < 38 ? width / 4 : 38;
  final double spacing = (width - 2 * edgeInset) / (modeCount - 1);
  return <double>[for (int i = 0; i < modeCount; i++) edgeInset + i * spacing];
}

/// Round 376: one continuous blue bar runs like a train
/// from the source stop to the destination stop. There
/// are no separate cars or gaps: the solid bar's tail
/// follows its head, and on confirmation the whole bar
/// keeps travelling into the station. The head front
/// overshoots the destination centre by the full bar
/// length, so the tail follows in and disappears instead
/// of being left on the track. Only then is the
/// destination button blue, with the grey track behind it.
class BudsNoiseTrainBar {
  const BudsNoiseTrainBar({required this.left, required this.width});

  final double left;
  final double width;
}

/// Continuous blue-bar length, mirrored by
/// GalaxyBudsNoiseSliderGeometry.TRAIN_LENGTH_DP.
const double budsNoiseTrainLength = 129;

/// Head-front x for [progress] 0..1. Travel eases to the
/// 87% confirmation hold exactly as before; the arrival
/// leg (0.87..1) carries the head front one full bar
/// length past the destination centre, so at progress 1
/// the tail has entered the station and no blue remains
/// on the track in either direction.
double budsNoiseTrainHeadX({
  required double sourceX,
  required double destinationX,
  required double progress,
}) {
  final double p = progress.clamp(0, 1).toDouble();
  final double direction = (destinationX - sourceX).sign;
  final double arrival = p <= 0.87 ? 0 : (p - 0.87) / 0.13;
  return sourceX +
      (destinationX - sourceX) * p +
      direction * budsNoiseTrainLength * arrival;
}

/// The single solid bar behind [headX], clipped to the
/// track. Null once the tail has fully entered the
/// station (or before the head has left the source).
BudsNoiseTrainBar? budsNoiseTrainBar({
  required double headX,
  required int direction,
  required double trackLeft,
  required double trackRight,
}) {
  if (direction == 0 || trackRight <= trackLeft) return null;
  final double rawLeft = direction > 0
      ? headX - budsNoiseTrainLength
      : headX;
  final double rawRight = rawLeft + budsNoiseTrainLength;
  final double left = rawLeft.clamp(trackLeft, trackRight).toDouble();
  final double right = rawRight.clamp(trackLeft, trackRight).toDouble();
  if (right <= left) return null;
  return BudsNoiseTrainBar(left: left, width: right - left);
}

/// Round 376: destination-button blue fraction during
/// the confirmation arrival leg. It reaches 1 exactly
/// when the bar tail enters the station.
double budsNoiseArrivalFraction(double progress) =>
    ((progress - 0.87) / 0.13).clamp(0, 1).toDouble();

/// Round 342: compact battery ETA, mirroring native
/// GalaxyBudsBatteryEta.formatCompact so home and Now Bar
/// agree. Round 343: same Vietnamese compact form as the
/// charging Now Bar ("≈ 2h 30p" / "≈ 18h" / "≈ 35p"), not
/// "g". Round 348: discharge floors to 5 min (98/99% off
/// read 5h50p/5h55p, not both the full-charge 6h);
/// charging rounds to the nearest 5 min.
/// Round 350/352: learning-window label for Galaxy Buds
/// home. Two short centred lines under the part status:
/// the one-line form overflowed its column and ran into
/// the neighbouring columns on device. The day is the
/// pair's common displayed day, so left/right/case agree.
String budsEtaLearningText(int day) =>
    'Đang học cách sử dụng pin\nNgày ${day.clamp(0, 7)}/7';

/// Round 352: fixed status block under each battery bar.
/// Learning needs three lines (status + the two learning
/// lines); numeric ETA / plain status keep the original
/// two-line block. Explicit full column width, a small
/// side inset and scale-down text keep every line centred
/// inside its own Trái/Phải/Hộp column — never overflowing
/// into the next column, never moving bar/slider geometry.
Widget budsBatteryStatusBlock(String statusText, {required bool learning}) {
  return Padding(
    padding: const EdgeInsets.symmetric(horizontal: 3),
    child: SizedBox(
      width: double.infinity,
      height: learning ? 42 : 28,
      child: FittedBox(
        fit: BoxFit.scaleDown,
        alignment: Alignment.center,
        child: Text(
          statusText,
          textAlign: TextAlign.center,
          maxLines: learning ? 3 : 2,
          softWrap: false,
          style: const TextStyle(
            color: Color(0xFF9E9EA7),
            fontSize: 11,
            height: 1.25,
          ),
        ),
      ),
    ),
  );
}

/// Round 351: battery-bar colours, mirroring native
/// GalaxyBudsBatteryBarColors. Charging keeps the established
/// blue; not charging is white. Home is always on a black
/// card; Round 356 uses the brighter neutral-grey dark track
/// so the bar frame no longer sinks into the card.
const Color budsBatteryChargingBarColor = Color(0xFF2E7CF6);
const Color budsBatteryNotChargingBarColor = Colors.white;
const Color budsBatteryBarTrackColor = Color(0xFF7A828F);

Color budsBatteryBarColor(bool charging) =>
    charging ? budsBatteryChargingBarColor : budsBatteryNotChargingBarColor;

String budsEtaCompact(int minutes, {required bool charging}) {
  const int step = 5;
  int rounded = charging
      ? ((minutes + step ~/ 2) ~/ step) * step
      : (minutes ~/ step) * step;
  if (rounded < step) rounded = step;
  final int hours = rounded ~/ 60;
  final int rest = rounded % 60;
  if (hours == 0) return '≈ ${rest}p';
  if (rest == 0) return '≈ ${hours}h';
  return '≈ ${hours}h ${rest}p';
}

/// Round 286: Galaxy Buds home, Samsung One UI style.
///
/// One home for the whole Buds line: the native model
/// capability catalog decides which entries exist, so a model
/// never shows a control its firmware does not have. Buds3 is
/// wired end to end (battery, ANC/Tắt, Equalizer); supported
/// Phone-side/Samsung-private entries delegate to Samsung
/// instead of showing a fake toggle.
class BudsHomeScreen extends StatefulWidget {
  const BudsHomeScreen({super.key});

  @override
  State<BudsHomeScreen> createState() => _BudsHomeScreenState();
}

class _BudsHomeScreenState extends State<BudsHomeScreen> {
  BudsHomeState? _state;
  DateTime? _lastNoiseTapAt;
  int _noiseTapSeq = 0;
  Timer? _poll;
  StreamSubscription<BudsHomeState>? _events;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      unawaited(_load(refresh: true));
    });
    // Round 288: SPP/BLE/ACL events push straight to this page;
    // the slow poll is only a safety net if the stream drops.
    _events = LiveBridgePlatform.budsHomeEvents().listen((BudsHomeState state) {
      // Round 317: always accept the shared native state
      // (confirmed + pending mode), even while a home tap
      // is in flight, so a Now Bar switch animates here too
      // and the two surfaces cannot diverge.
      if (mounted) setState(() => _state = state);
    }, onError: (_) {});
    _poll = Timer.periodic(const Duration(seconds: 10), (_) {
      unawaited(_load());
    });
  }

  @override
  void dispose() {
    _events?.cancel();
    _poll?.cancel();
    super.dispose();
  }

  Future<void> _load({bool refresh = false}) async {
    try {
      final BudsHomeState state = await LiveBridgePlatform.getBudsHomeState(
        refresh: refresh,
      );
      if (mounted) setState(() => _state = state);
    } catch (_) {
      // Keep the last known state on a transient channel error.
    }
  }

  Future<void> _setNoiseMode(String mode) async {
    if (_state?.noiseMode == mode && _state?.noisePendingMode == null) {
      return;
    }
    // Shared 1s rest: reverse tap after the rest is
    // accepted even while the first switch is unconfirmed;
    // taps inside the rest are ignored, never queued.
    final DateTime now = DateTime.now();
    final DateTime? last = _lastNoiseTapAt;
    if (last != null && now.difference(last) < const Duration(seconds: 1)) {
      return;
    }
    _lastNoiseTapAt = now;
    final int seq = ++_noiseTapSeq;
    setState(() {
      final BudsHomeState? s = _state;
      if (s != null) {
        _state = BudsHomeState(
          connected: s.connected,
          deviceName: s.deviceName,
          model: s.model,
          modelName: s.modelName,
          colorName: s.colorName,
          manualCode: s.manualCode,
          touchProfile: s.touchProfile,
          eqPresetCount: s.eqPresetCount,
          batteryLeft: s.batteryLeft,
          batteryRight: s.batteryRight,
          batteryCase: s.batteryCase,
          chargingLeft: s.chargingLeft,
          chargingRight: s.chargingRight,
          chargingCase: s.chargingCase,
          etaLeftMinutes: s.etaLeftMinutes,
          etaRightMinutes: s.etaRightMinutes,
          etaCaseMinutes: s.etaCaseMinutes,
          etaLearningLeftDay: s.etaLearningLeftDay,
          etaLearningRightDay: s.etaLearningRightDay,
          etaLearningCaseDay: s.etaLearningCaseDay,
          connectedLeft: s.connectedLeft,
          connectedRight: s.connectedRight,
          connectedCase: s.connectedCase,
          wearingLeft: s.wearingLeft,
          wearingRight: s.wearingRight,
          inCaseLeft: s.inCaseLeft,
          inCaseRight: s.inCaseRight,
          sessionConnected: s.sessionConnected,
          reportsCaseBattery: s.reportsCaseBattery,
          noiseMode: s.noiseMode,
          noiseModes: s.noiseModes,
          noisePendingMode: mode,
          noisePendingFromMode: s.noisePendingMode ?? s.noiseMode,
          noisePendingProgress: 0,
          noisePendingGeneration: s.noisePendingGeneration + 1,
          features: s.features,
          touchLocked: s.touchLocked,
          touchHoldLeft: s.touchHoldLeft,
          touchHoldRight: s.touchHoldRight,
          inEarDetection: s.inEarDetection,
          gamingMode: s.gamingMode,
          fitResultLeft: s.fitResultLeft,
          fitResultRight: s.fitResultRight,
          fitResultAtMs: s.fitResultAtMs,
          findRinging: s.findRinging,
          findMuteLeft: s.findMuteLeft,
          findMuteRight: s.findMuteRight,
          callActive: s.callActive,
        );
      }
    });
    try {
      final BudsHomeState state = await LiveBridgePlatform.setBudsNoiseMode(
        mode,
      );
      // Only the latest tap may reconcile the slider; an
      // older reply must not overwrite a reverse switch.
      if (mounted && seq == _noiseTapSeq) {
        setState(() => _state = state);
      }
    } catch (_) {
      // Native state/events reconcile the slider.
    }
  }

  /// Round 374: mode whose button may be blue. While the
  /// train is still travelling (pending, progress < 1) no
  /// button is blue; the destination turns blue only on
  /// arrival, which native reports as pendingProgress 1
  /// on real Buds confirmation, then pending clears.
  static String? _noiseStationMode(BudsHomeState state) {
    final String? pending = state.noisePendingMode;
    if (pending == null) return state.noiseMode;
    return state.noisePendingProgress >= 1 ? pending : null;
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
                      child: Icon(Icons.refresh, color: Colors.white, size: 22),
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
          BudsOfficialImage(state: state),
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
              _battery(
                state.model,
                BudsPart.left,
                'Trái',
                state.batteryLeft,
                state.chargingLeft,
                state.etaLeftMinutes,
                state.etaLearningLeftDay,
                _status(
                  state.connectedLeft,
                  state.wearingLeft,
                  state.inCaseLeft,
                  state.chargingLeft,
                ),
              ),
              _battery(
                state.model,
                BudsPart.right,
                'Phải',
                state.batteryRight,
                state.chargingRight,
                state.etaRightMinutes,
                state.etaLearningRightDay,
                _status(
                  state.connectedRight,
                  state.wearingRight,
                  state.inCaseRight,
                  state.chargingRight,
                ),
              ),
              if (state.reportsCaseBattery)
                _battery(
                  state.model,
                  BudsPart.chargingCase,
                  'Hộp',
                  state.batteryCase,
                  state.chargingCase,
                  state.etaCaseMinutes,
                  state.etaLearningCaseDay,
                  _status(
                    state.connectedCase,
                    false,
                    false,
                    state.chargingCase,
                  ),
                ),
            ],
          ),
        ],
      ),
    );
  }

  static String _status(
    bool connected,
    bool wearing,
    bool inCase,
    bool charging,
  ) => charging
      ? 'Đang sạc'
      : wearing
      ? 'Đang đeo'
      : inCase
      ? 'Trong hộp'
      : connected
      ? 'Đã kết nối'
      : 'Đã ngắt kết nối';

  Widget _battery(
    String? model,
    BudsPart part,
    String label,
    int? level,
    bool charging,
    int? etaMinutes,
    int? etaLearningDay,
    String status,
  ) {
    // Round 342: ETA is the second line of the existing
    // fixed-height status block; column geometry unchanged.
    // Round 350/352: during the 7-day learning window the
    // status is followed by two short centred learning
    // lines ("Đang học cách sử dụng pin" / "Ngày N/7"); the
    // block below keeps them inside this column.
    final String statusText = etaMinutes != null
        ? '$status\n${charging
                  ? 'Đầy sau'
                  : part == BudsPart.chargingCase
                  ? 'Nghe thêm'
                  : 'Còn'} '
              '${budsEtaCompact(etaMinutes, charging: charging)}'
        : etaLearningDay != null
        ? '$status\n${budsEtaLearningText(etaLearningDay)}'
        : status;
    // Fixed-height rows so Trái/Phải/Hộp labels, % values and
    // status lines sit on the same horizontal lines even when
    // one earbud is disconnected ('--') or a status wraps to
    // two lines.
    return Expanded(
      child: Column(
        children: <Widget>[
          // Round 335: exact Samsung left/right/case icons,
          // same runtime icon set as the Now Bar rows.
          BudsPartIcon(part: part, model: model),
          const SizedBox(height: 4),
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
                // Round 357: real Samsung charging bolt
                // loaded at runtime (SystemUI / Samsung Buds
                // manager), never redrawn; the text bolt
                // stays only when no Samsung drawable
                // answers. Same slot as the Now Bar bolt.
                if (charging && level != null)
                  const BudsChargingBoltIcon(),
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
          // Round 351: slim per-part battery bar in the gap
          // under the percent. Blue while this part is really
          // charging, white while it is not; column width,
          // status block and slider geometry are unchanged.
          SizedBox(
            height: 6,
            child: Center(
              child: SizedBox(
                width: 56,
                height: 4,
                child: ClipRRect(
                  borderRadius: BorderRadius.circular(2),
                  child: LinearProgressIndicator(
                    value: level == null
                        ? 0
                        : (level.clamp(0, 100) / 100).toDouble(),
                    minHeight: 4,
                    color: budsBatteryBarColor(charging),
                    backgroundColor: budsBatteryBarTrackColor,
                  ),
                ),
              ),
            ),
          ),
          budsBatteryStatusBlock(
            statusText,
            learning: etaMinutes == null && etaLearningDay != null,
          ),
        ],
      ),
    );
  }

  Widget _noiseCard(BudsHomeState state) {
    // Samsung One UI 8 (REA jellymgr): no visible title, a
    // stop slider — Tắt left, Loại bỏ tiếng ồn chủ động
    // right, 48dp ticks (Round 329, up from 44dp), 6dp
    // track, 12sp labels. Round 327 fixed span for every
    // mode count, same geometry as the Now Bar bitmap;
    // edge inset 38dp makes the span just 8dp shorter.
    // Same track, two-line centred labels and cross-fade.
    final List<String> modes = <String>[
      if (state.noiseModes.contains('OFF')) 'OFF',
      ...state.noiseModes.where((String m) => m != 'OFF'),
    ];
    if (modes.length < 2 || modes.length > 4) {
      return const SizedBox.shrink();
    }
    String labelFor(String mode) {
      if (modes.length == 2 && mode == 'ANC') {
        return 'Loại bỏ tiếng\nồn chủ động';
      }
      return _noiseLabel(mode);
    }

    return Semantics(
      label: 'Kiểm soát tiếng ồn',
      child: _Card(
        child: Padding(
          padding: const EdgeInsets.only(top: 8, bottom: 2),
          child: LayoutBuilder(
            builder: (BuildContext context, BoxConstraints constraints) {
              final double width = constraints.maxWidth;
              // Round 329 fixed-span centres (see
              // budsNoiseSliderCenters): the track runs
              // centre to centre across the span.
              final List<double> centers = budsNoiseSliderCenters(
                width,
                modes.length,
              );
              // Round 327: labels centred exactly under
              // their circle. The long two-mode ANC label
              // wraps to two compact lines in an 88dp box;
              // short labels (Tắt) use a 72dp box. Boxes may
              // extend a few dp into the card padding at the
              // edges instead of clamping, which used to
              // pull the text off-centre toward the middle.
              double labelWidthFor(int i) {
                final double wanted = modes.length == 2 && modes[i] == 'ANC'
                    ? 88
                    : 72;
                return width < wanted ? width : wanted;
              }

              return SizedBox(
                height: 48 + 8 + 30,
                child: Stack(
                  clipBehavior: Clip.none,
                  children: <Widget>[
                    Positioned(
                      top: 21,
                      left: centers.first,
                      right: width - centers.last,
                      child: Container(
                        height: 6,
                        decoration: BoxDecoration(
                          color: const Color(0xFF3E3E3E),
                          borderRadius: BorderRadius.circular(3),
                        ),
                      ),
                    ),
                    // Round 376: one continuous blue bar
                    // runs into the station. It eases to
                    // the 87% confirmation hold while
                    // pending; on confirmation the whole
                    // bar, tail included, travels into
                    // the destination button and
                    // disappears, so no blue is left on
                    // the grey track.
                    Positioned.fill(
                      child: AnimatedOpacity(
                        duration: Duration(
                          milliseconds: state.noisePendingMode == null
                              ? 120
                              : 400,
                        ),
                        curve: const Cubic(0.33, 0, 0.67, 1),
                        opacity: state.noisePendingMode == null ? 0 : 1,
                        child: TweenAnimationBuilder<double>(
                          tween: Tween<double>(
                            end: () {
                              final int confirmedIndex = modes
                                  .indexOf(state.noiseMode ?? modes.first)
                                  .clamp(0, modes.length - 1);
                              final String? pending =
                                  state.noisePendingMode;
                              if (pending == null) {
                                return confirmedIndex.toDouble();
                              }
                              final int targetIndex = modes.indexOf(
                                pending,
                              );
                              final int fromIndex = modes.indexOf(
                                state.noisePendingFromMode ??
                                    state.noiseMode ??
                                    modes.first,
                              );
                              if (targetIndex < 0 || fromIndex < 0) {
                                return confirmedIndex.toDouble();
                              }
                              // Round 376: once native
                              // confirms (progress past the
                              // hold), tween once to the
                              // destination over the same
                              // 200ms arrival leg. Native
                              // frame updates keep this end
                              // unchanged, so the tween does
                              // not restart and stutter near
                              // activation.
                              final double progress =
                                  state.noisePendingProgress < 0.87
                                  ? 0.87
                                  : 1;
                              return fromIndex +
                                  (targetIndex - fromIndex) * progress;
                            }(),
                          ),
                          duration: Duration(
                            milliseconds: state.noisePendingMode == null
                                ? 120
                                : state.noisePendingProgress > 0.87
                                ? 200
                                : 400,
                          ),
                          curve: state.noisePendingProgress > 0.87
                              ? const Cubic(0.42, 0, 0.58, 1)
                              : const Cubic(0.33, 0, 0.67, 1),
                          builder:
                              (
                                BuildContext context,
                                double position,
                                Widget? child,
                              ) {
                                final int targetIndex = modes.indexOf(
                                  state.noisePendingMode ??
                                      state.noiseMode ??
                                      modes.first,
                                );
                                final int fromIndex = modes.indexOf(
                                  state.noisePendingFromMode ??
                                      state.noiseMode ??
                                      modes.first,
                                );
                                final int direction =
                                    state.noisePendingMode != null
                                    ? (targetIndex - fromIndex).sign
                                    : position < targetIndex
                                    ? 1
                                    : position > targetIndex
                                    ? -1
                                    : (targetIndex > 0 ? 1 : -1);
                                // Progress in index units from
                                // the tween position; after
                                // pending clears, the final
                                // approach to the confirmed
                                // stop is the arrival leg.
                                final double progress =
                                    targetIndex != fromIndex
                                    ? (position - fromIndex) /
                                          (targetIndex - fromIndex)
                                    : (1 - (targetIndex - position).abs())
                                          .clamp(0.87, 1)
                                          .toDouble();
                                final double sourceX =
                                    targetIndex != fromIndex
                                    ? centers[fromIndex]
                                    : centers[targetIndex] -
                                          direction *
                                              (centers.last -
                                                  centers.first) /
                                              (modes.length - 1);
                                final double headX =
                                    budsNoiseTrainHeadX(
                                      sourceX: sourceX,
                                      destinationX: centers[targetIndex],
                                      progress: progress,
                                    );
                                final BudsNoiseTrainBar? bar =
                                    budsNoiseTrainBar(
                                      headX: headX,
                                      direction: direction,
                                      trackLeft: centers.first,
                                      trackRight: centers.last,
                                    );
                                return Stack(
                                  clipBehavior: Clip.none,
                                  children: <Widget>[
                                    if (bar != null)
                                      Positioned(
                                        top: 21,
                                        left: bar.left,
                                        child: Container(
                                          key: const ValueKey<String>(
                                            'buds-noise-train-bar',
                                          ),
                                          width: bar.width,
                                          height: 6,
                                          decoration: BoxDecoration(
                                            color: const Color(0xFF387AFF),
                                            borderRadius:
                                                BorderRadius.circular(3),
                                          ),
                                        ),
                                      ),
                                  ],
                                );
                              },
                        ),
                      ),
                    ),
                    for (int i = 0; i < modes.length; i++) ...<Widget>[
                      Positioned(
                        left: centers[i] - labelWidthFor(i) / 2,
                        width: labelWidthFor(i),
                        child: IgnorePointer(
                          child: Column(
                            children: <Widget>[
                              SizedBox(
                                width: labelWidthFor(i),
                                height: 48,
                                child: Stack(
                                  children: <Widget>[
                                    Positioned(
                                      left: labelWidthFor(i) / 2 - 24,
                                      child: AnimatedContainer(
                                        // Departure fade 400ms;
                                        // during arrival the
                                        // destination cross-fades
                                        // blue frame by frame and
                                        // completes exactly as
                                        // the bar enters.
                                        duration: Duration(
                                          milliseconds:
                                              state.noisePendingMode ==
                                                      modes[i] &&
                                                  state.noisePendingProgress >
                                                      0.87
                                              ? 16
                                              : _noiseStationMode(state) ==
                                                    null
                                              ? 400
                                              : 60,
                                        ),
                                        curve: const Cubic(0.33, 0, 0.67, 1),
                                        width: 48,
                                        height: 48,
                                        decoration: BoxDecoration(
                                          shape: BoxShape.circle,
                                          color:
                                              _noiseStationMode(state) ==
                                                  modes[i]
                                              ? const Color(0xFF387AFF)
                                              : state.noisePendingMode ==
                                                    modes[i]
                                              ? Color.lerp(
                                                  const Color(0xFF3E3E3E),
                                                  const Color(0xFF387AFF),
                                                  budsNoiseArrivalFraction(
                                                    state
                                                        .noisePendingProgress,
                                                  ),
                                                )
                                              : const Color(0xFF3E3E3E),
                                        ),
                                        // Round 336: exact
                                        // Samsung noise-mode
                                        // icon, same set as
                                        // Now Bar; person
                                        // glyph is fallback.
                                        child: Center(
                                          child: BudsNoiseIcon(
                                            mode: modes[i],
                                            fallbackAlpha:
                                                modes[i] == 'OFF' &&
                                                    _noiseStationMode(state) !=
                                                        modes[i]
                                                ? 0.4
                                                : 1,
                                          ),
                                        ),
                                      ),
                                    ),
                                  ],
                                ),
                              ),
                              const SizedBox(height: 8),
                              SizedBox(
                                width: labelWidthFor(i),
                                child: Text(
                                  labelFor(modes[i]),
                                  maxLines: 2,
                                  softWrap: true,
                                  textAlign: TextAlign.center,
                                  style: TextStyle(
                                    color:
                                        _noiseStationMode(state) == modes[i]
                                        ? const Color(0xFF387AFF)
                                        : state.noisePendingMode == modes[i]
                                        ? Color.lerp(
                                            const Color(0xFFFAFAFF),
                                            const Color(0xFF387AFF),
                                            budsNoiseArrivalFraction(
                                              state.noisePendingProgress,
                                            ),
                                          )
                                        : const Color(0xFFFAFAFF),
                                    fontSize: 12,
                                    height: 1.2,
                                    fontWeight:
                                        _noiseStationMode(state) == modes[i] ||
                                            (state.noisePendingMode ==
                                                    modes[i] &&
                                                budsNoiseArrivalFraction(
                                                      state
                                                          .noisePendingProgress,
                                                    ) >
                                                    0.5)
                                        ? FontWeight.w600
                                        : FontWeight.w400,
                                  ),
                                ),
                              ),
                            ],
                          ),
                        ),
                      ),
                      // Tap zone: partition the card at the
                      // midpoints between stops, full height,
                      // so the wide span also means wide,
                      // unambiguous tap targets.
                      Positioned(
                        left: i == 0 ? 0 : (centers[i - 1] + centers[i]) / 2,
                        right: i == modes.length - 1
                            ? 0
                            : width - (centers[i] + centers[i + 1]) / 2,
                        top: 0,
                        bottom: 0,
                        child: GestureDetector(
                          behavior: HitTestBehavior.opaque,
                          onTap: () => unawaited(_setNoiseMode(modes[i])),
                        ),
                      ),
                    ],
                  ],
                ),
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
      Future<BudsHomeState> Function(String, {int value, int left, int right}),
    )
    builder,
  ) {
    final BudsHomeState? state = _state;
    if (state == null) return;
    unawaited(
      Navigator.of(context).push(
        MaterialPageRoute<void>(
          builder: (BuildContext context) =>
              BudsFeatureScreen(title: title, initial: state, builder: builder),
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
          onTap: () {
            unawaited(
              Navigator.of(context).push(
                MaterialPageRoute<void>(
                  builder: (BuildContext context) => BudsEqScreen(
                    customEq: customEq,
                    presetCount: state.eqPresetCount,
                    modelName: state.modelName,
                  ),
                ),
              ),
            );
          },
        ),
      if (state.hasFeature('TOUCH_CONTROLS'))
        _entry(
          icon: Icons.touch_app_outlined,
          title: 'Điều khiển cảm ứng',
          subtitle: 'Nhấn giữ tai trái/phải, khóa cảm ứng',
          onTap: () => _openFeature('Điều khiển cảm ứng', touchControlsBody),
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
            (BudsHomeState s, send) => FindEarbudsBody(state: s, send: send),
          ),
        ),
      if (state.hasFeature('AUDIO'))
        _entry(
          icon: Icons.spatial_audio_outlined,
          title: 'Âm thanh',
          subtitle: 'Âm thanh của ${state.modelName ?? 'Galaxy Buds'}',
          onTap: () => _openFeature('Âm thanh', audioBody),
        ),
      if (state.hasFeature('EARBUD_LIGHTS'))
        _entry(
          icon: Icons.lightbulb_outlined,
          title: 'Đèn tai nghe',
          subtitle: 'Blade Lights, cài trong ứng dụng Samsung',
          onTap: () => _openFeature(
            'Đèn tai nghe',
            (BudsHomeState s, send) => delegatedBody(
              s,
              'Blade Lights cần giao thức riêng của Samsung; '
              'LiveBridge không giả lập công tắc đèn.',
            ),
          ),
        ),
      if (state.hasFeature('HEARING_ENHANCEMENTS'))
        _entry(
          icon: Icons.hearing_outlined,
          title: 'Hỗ trợ nghe',
          subtitle: 'Cân chỉnh nghe, cài trong ứng dụng Samsung',
          onTap: () => _openFeature(
            'Hỗ trợ nghe',
            (BudsHomeState s, send) => delegatedBody(
              s,
              'Hearing enhancements / adapt sound phụ thuộc '
              'điện thoại, thị trường và firmware Samsung; '
              'cài đặt trong ứng dụng Samsung.',
            ),
          ),
        ),
      if (state.hasFeature('AUDIO_360'))
        _entry(
          icon: Icons.surround_sound_outlined,
          title: '360 audio',
          subtitle: 'Âm thanh không gian phía điện thoại Samsung',
          onTap: () => _openFeature(
            '360 audio',
            (BudsHomeState s, send) => delegatedBody(
              s,
              '360 audio chạy bằng thư viện phía điện thoại '
              'Samsung, không phải công tắc SPP trên tai nghe.',
            ),
          ),
        ),
      if (state.hasFeature('NECK_STRETCH'))
        _entry(
          icon: Icons.accessibility_new_outlined,
          title: 'Giãn cổ',
          subtitle: 'Nhắc tư thế trong ứng dụng Samsung',
          onTap: () => _openFeature(
            'Giãn cổ',
            (BudsHomeState s, send) => delegatedBody(
              s,
              'Neck stretch/posture dùng cảm biến và lịch nhắc '
              'phía Samsung; LiveBridge không giả lập lịch này.',
            ),
          ),
        ),
      if (state.hasFeature('FIT_TEST'))
        _entry(
          icon: Icons.hearing,
          title: 'Kiểm tra độ vừa tai',
          subtitle: 'Đeo cả hai tai để kiểm tra',
          onTap: () => _openFeature(
            'Kiểm tra độ vừa tai',
            (BudsHomeState s, send) => FitTestBody(state: s, send: send),
          ),
        ),
      if (state.hasFeature('SEAMLESS_CONNECTION'))
        _entry(
          icon: Icons.swap_horiz,
          title: 'Kết nối liền mạch',
          subtitle: 'Tự chuyển giữa thiết bị Samsung',
          onTap: () => _openFeature('Kết nối liền mạch', seamlessBody),
        ),
      if (state.hasFeature('VOICE_CONTROLS'))
        _entry(
          icon: Icons.mic_outlined,
          title: 'Điều khiển giọng nói',
          subtitle: 'Bixby, cài đặt trong ứng dụng Samsung',
          onTap: () => _openFeature('Điều khiển giọng nói', voiceControlsBody),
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
          onTap: () => _openFeature('Mẹo và hướng dẫn', tipsBody),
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
              const Divider(height: 1, indent: 68, color: Color(0xFF2C2C2E)),
          ],
        ],
      ),
    );
  }

  Widget _entry({
    required IconData icon,
    required String title,
    required String subtitle,
    VoidCallback? onTap,
  }) {
    final bool enabled = onTap != null;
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
                      color: enabled ? Colors.white : const Color(0xFF9E9EA7),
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
            const Icon(Icons.chevron_right, color: Color(0xFF636366), size: 22),
          ],
        ),
      ),
    );
  }
}

class _Card extends StatelessWidget {
  const _Card({required this.child, this.padding = const EdgeInsets.all(20)});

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
