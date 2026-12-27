import 'dart:async';
import 'package:flutter/material.dart';
import '../../l10n/app_strings.dart';
import '../../platform/livebridge_platform.dart';
import 'buds_eq_screen.dart';
import 'buds_feature_screens.dart';
import 'buds_menu.dart';

export 'buds_menu.dart' show budsTouchControlsSubtitle;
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

/// Display order for home, Now Bar and the simulator.
/// Four modes Off -> Ambient -> Adaptive -> ANC; golden
/// two modes Off left, ANC right. Three modes are
/// per-model: state.noiseModes arrives from Kotlin in
/// the model's display order (Buds Pro/Buds2
/// ANC -> Off -> Ambient, Buds2 Pro/FE/Core/Buds3 FE
/// Off -> Ambient -> ANC), so it is preserved as given.
/// Mirrors GalaxyBudsNoiseSliderGeometry.
List<String> budsNoiseOrderedModes(List<String> modes) {
  final List<String> distinct = modes.toSet().toList();
  final List<String> canonical = switch (distinct.length) {
    4 => const <String>['OFF', 'AMBIENT', 'ADAPTIVE', 'ANC'],
    // Per-model order, preserved from Kotlin.
    3 => distinct,
    2 => const <String>['OFF', 'ANC', 'AMBIENT', 'ADAPTIVE'],
    _ => distinct,
  };
  return <String>[
    ...canonical.where(distinct.contains),
    ...distinct.where((String m) => !canonical.contains(m)),
  ];
}

/// Round 414: destination liquid level when the train
/// tail has fully entered the station. Four-mode
/// buttons are half blue, three-mode about a third,
/// then post-fill completes to full. Two modes are
/// full at tail entry (golden).
double budsNoiseLiquidCap(int modeCount) => switch (modeCount) {
  4 => 0.5,
  3 => 1 / 3,
  _ => 1.0,
};

const Duration budsNoiseLiquidPostFillDuration = Duration(
  milliseconds: 240,
);

/// Round 624 REA (jellymgr/gemstonemgr
/// card_noise_controls_oneui8x): Samsung's home noise
/// button/icon view is 44dp (dimen/noise_controls_icon_size),
/// labels are 12sp with paddingTop 52dp, i.e. an 8dp gap
/// under the 44dp button. This is the Tùy chỉnh island
/// only; the Now Bar bitmap keeps its device-proven
/// geometry and centres.
const double budsNoiseHomeButtonSize = 44;
const double budsNoiseHomeIconSize = 33;
const double budsNoiseHomeLabelFontSize = 12;
const double budsNoiseHomeLabelGap = 8;

/// Grey track bounds are the outer button edges, so the
/// track never lies over either button. [radius] defaults
/// to the Now Bar bitmap radius; home passes 22dp.
({double left, double right}) budsNoiseTrackBounds(
  List<double> centers, {
  double radius = 24,
}) {
  return (left: centers.first + radius, right: centers.last - radius);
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

/// Round 412: scale the train to the travelled span.
/// Three/four-mode stops are close together, so the
/// fixed two-mode 129dp bar stretched across neighbouring
/// unselected buttons. The golden two-mode span still
/// gets the full 129dp.
double budsNoiseTrainLengthForSpan(
  double span, {
  double buttonSize = 48,
}) {
  final double tube =
      (span.abs() - buttonSize).clamp(0, double.infinity).toDouble();
  final double scaled = tube * 0.63;
  return scaled < budsNoiseTrainLength ? scaled : budsNoiseTrainLength;
}

/// Tube between source/destination button edges only.
/// Round 430: flat bar ends (no rounded caps); home
/// bounds unchanged, it was already excellent.
({double left, double right}) budsNoiseSegmentBounds(
  double sourceX,
  double destinationX, {
  double radius = 24,
}) {
  final double low = sourceX < destinationX ? sourceX : destinationX;
  final double high = sourceX < destinationX ? destinationX : sourceX;
  return (left: low + radius, right: high - radius);
}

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
  double buttonSize = 48,
}) {
  final double p = progress.clamp(0, 1).toDouble();
  final double direction = (destinationX - sourceX).sign;
  final double arrival = p <= 0.87 ? 0 : (p - 0.87) / 0.13;
  return sourceX +
      (destinationX - sourceX) * p +
      direction *
          budsNoiseTrainLengthForSpan(
            destinationX - sourceX,
            buttonSize: buttonSize,
          ) *
          arrival;
}

/// The single solid bar behind [headX], clipped to the
/// track. Null once the tail has fully entered the
/// station (or before the head has left the source).
BudsNoiseTrainBar? budsNoiseTrainBar({
  required double headX,
  required int direction,
  required double trackLeft,
  required double trackRight,
  double? trainLength,
}) {
  if (direction == 0 || trackRight <= trackLeft) return null;
  final double length = trainLength ?? budsNoiseTrainLength;
  final double rawLeft = direction > 0 ? headX - length : headX;
  final double rawRight = rawLeft + length;
  final double left = rawLeft.clamp(trackLeft, trackRight).toDouble();
  final double right = rawRight.clamp(trackLeft, trackRight).toDouble();
  if (right <= left) return null;
  return BudsNoiseTrainBar(left: left, width: right - left);
}

/// Round 389/390: Galaxy Buds home button blue is a
/// liquid level, not a colour cross-fade. Physics order:
/// the source drains downward while the solid blue bar
/// leaves it, the destination stays empty until the bar
/// head touches its edge, then rises from the bottom
/// while the tail enters the station. It is full at
/// progress 1, when the bar has disappeared and the mode
/// activates.
/// Round 417: one timing factor for home, the native
/// driver and the Now Bar AVDs, scaling by travelled
/// steps (mirrors GalaxyBudsNoiseSliderGeometry.
/// noiseTimingFactor). Home keeps its wider-canvas
/// golden durations (573+317ms for the two-mode span,
/// the same bar velocity as Now Bar 520+260ms); a
/// short 3/4-mode hop now runs the same fraction of
/// golden on every surface instead of home racing to
/// the hold and parking while Now Bar crawled.
double budsNoiseTimingFactor(int modeCount, int steps) {
  if (modeCount < 2 || modeCount > 4) return 1;
  final double fraction =
      steps.clamp(1, modeCount - 1) / (modeCount - 1);
  return 0.45 + 0.55 * fraction;
}

/// Round 428 (owner request): far jumps run at the
/// golden two-mode head speed. Three-mode 1<->3 and
/// four-mode 1<->4 already span the full width and keep
/// 573+317ms; four-mode 1<->3 / 2<->4 scale travel by
/// span and arrival by arrival head distance, landing
/// at 382+194ms with the same average head speed as
/// two-mode in both legs. Adjacent hops keep the
/// sub-linear factor. Mirrors
/// GalaxyBudsNoiseSliderGeometry.
double budsNoiseTravelTimingFactor(int modeCount, int steps) {
  if (modeCount < 2 || modeCount > 4) return 1;
  final int clampedSteps = steps.clamp(1, modeCount - 1);
  if (clampedSteps < 2) {
    return budsNoiseTimingFactor(modeCount, steps);
  }
  return clampedSteps / (modeCount - 1);
}

double budsNoiseArrivalTimingFactor(int modeCount, int steps) {
  if (modeCount < 2 || modeCount > 4) return 1;
  final int clampedSteps = steps.clamp(1, modeCount - 1);
  if (clampedSteps < 2) {
    return budsNoiseTimingFactor(modeCount, steps);
  }
  final double span = 256 * clampedSteps / (modeCount - 1);
  final double arrivalDistance =
      span * 0.13 + budsNoiseTrainLengthForSpan(span);
  const double goldenDistance = 256 * 0.13 + budsNoiseTrainLength;
  return arrivalDistance / goldenDistance;
}

Duration budsNoiseTravelDuration(int modeCount, int steps) {
  return Duration(
    milliseconds:
        (573 * budsNoiseTravelTimingFactor(modeCount, steps)).round(),
  );
}

Duration budsNoiseArrivalDuration(int modeCount, int steps) {
  return Duration(
    milliseconds:
        (317 * budsNoiseArrivalTimingFactor(modeCount, steps)).round(),
  );
}

/// Round 421: velocity-continuous station entry.
/// Travel used to run linear into the 87% hold, then
/// arrival restarted linear at a different head speed
/// (+32% two-mode/full span, -16% adjacent four-mode),
/// a visible kink just before the station. Travel now
/// brakes smoothly to 62% of its average head speed at
/// the hold; arrival starts at exactly that head speed
/// and eases to rest as the tail enters. Endpoints and
/// total travel/arrival durations are unchanged, so
/// caps, activation timing and the 1s cooldown stand.
/// Mirrors GalaxyBudsNoiseSliderGeometry.
const double budsNoiseStationEntryVelocityFactor = 0.62;

double budsNoiseTravelFraction(double raw) {
  final double x = raw.clamp(0, 1).toDouble();
  const double b = budsNoiseStationEntryVelocityFactor;
  return x + (1 - b) * x * x + (b - 1) * x * x * x;
}

double budsNoiseArrivalFraction(
  double raw, {
  required int modeCount,
  required int steps,
}) {
  final double x = raw.clamp(0, 1).toDouble();
  final double span = 256 * steps / (modeCount - 1);
  final double train = budsNoiseTrainLengthForSpan(span);
  final double travelAvg =
      span * 0.87 / budsNoiseTravelDuration(modeCount, steps).inMilliseconds;
  final double arrivalAvg =
      (span * 0.13 + train) /
      budsNoiseArrivalDuration(modeCount, steps).inMilliseconds;
  final double r =
      budsNoiseStationEntryVelocityFactor * travelAvg / arrivalAvg;
  // Round 428: three/four-mode arrival keeps head speed
  // at tail entry (end slope 1, arrival-average speed)
  // instead of easing to rest. Easing to rest made the
  // destination liquid velocity collapse to ~0 at the
  // 1/3 / 1/2 cap, then surge into post-fill: the
  // visible step-climb entering the station. The bar is
  // fully inside the button at that instant, so nothing
  // visible stops; post-fill starts at the same liquid
  // velocity (see budsNoiseLiquidPostFillFraction).
  // Golden two-mode still eases to rest at full.
  final double endSlope = modeCount == 2 ? 0 : 1;
  return r * x +
      (3 - 2 * r - endSlope) * x * x +
      (r + endSlope - 2) * x * x * x;
}

/// Segment of a fraction curve, for a leg entered
/// part-way (late first event, early confirmation):
/// velocity stays on the same curve instead of
/// restarting a fresh ease.
class BudsNoiseSegmentCurve extends Curve {
  const BudsNoiseSegmentCurve(this.fraction, this.start);

  final double Function(double) fraction;
  final double start;

  @override
  double transformInternal(double t) {
    final double base = fraction(start);
    final double span = 1 - base;
    if (span <= 0) return 1;
    return ((fraction(start + (1 - start) * t) - base) / span)
        .clamp(0, 1)
        .toDouble();
  }
}

/// Round 421: progress through an early-confirmation
/// arrival. Confirmation often lands while the train is
/// still travelling (before the 87% hold); the remaining
/// travel segment and then the arrival leg run back to
/// back on their own curves/durations, so head velocity
/// never snaps, crawls, or surges at the hold. [t] is
/// normalized over remaining-travel + arrival time.
double budsNoiseArrivingProgress(
  double t, {
  required double startProgress,
  required int modeCount,
  required int steps,
}) {
  final double start = startProgress.clamp(0, 1).toDouble();
  if (start >= 0.87) {
    final double a0 = (start - 0.87) / 0.13;
    return 0.87 +
        0.13 *
            (budsNoiseArrivalFraction(
                  a0 + (1 - a0) * t.clamp(0, 1),
                  modeCount: modeCount,
                  steps: steps,
                ))
                .clamp(0, 1)
                .toDouble();
  }
  // Invert travel fraction: start = 0.87 * tf(s0).
  double s0 = (start / 0.87).clamp(0, 1).toDouble();
  for (int i = 0; i < 8; i++) {
    final double f = budsNoiseTravelFraction(s0) - start / 0.87;
    final double d =
        1 +
        2 * (1 - budsNoiseStationEntryVelocityFactor) * s0 +
        3 * (budsNoiseStationEntryVelocityFactor - 1) * s0 * s0;
    if (d.abs() < 1e-9) break;
    s0 = (s0 - f / d).clamp(0, 1).toDouble();
  }
  final int travelMs = budsNoiseTravelDuration(
    modeCount,
    steps,
  ).inMilliseconds;
  final int arrivalMs = budsNoiseArrivalDuration(
    modeCount,
    steps,
  ).inMilliseconds;
  final double remainingTravelMs = travelMs * (1 - s0);
  final double totalMs = remainingTravelMs + arrivalMs;
  final double elapsedMs = t.clamp(0, 1) * totalMs;
  if (elapsedMs <= remainingTravelMs) {
    final double u = remainingTravelMs <= 0
        ? 1
        : elapsedMs / remainingTravelMs;
    return 0.87 *
        budsNoiseTravelFraction(s0 + (1 - s0) * u);
  }
  final double u = (elapsedMs - remainingTravelMs) / arrivalMs;
  return 0.87 +
      0.13 *
          budsNoiseArrivalFraction(
            u.clamp(0, 1).toDouble(),
            modeCount: modeCount,
            steps: steps,
          );
}

int budsNoiseArrivingDurationMs({
  required double startProgress,
  required int modeCount,
  required int steps,
}) {
  final double start = startProgress.clamp(0, 1).toDouble();
  final int arrivalMs = budsNoiseArrivalDuration(
    modeCount,
    steps,
  ).inMilliseconds;
  if (start >= 0.87) {
    return (arrivalMs * (1 - (start - 0.87) / 0.13))
        .round()
        .clamp(50, arrivalMs);
  }
  final int travelMs = budsNoiseTravelDuration(
    modeCount,
    steps,
  ).inMilliseconds;
  // Round 428: invert the travel curve like
  // budsNoiseArrivingProgress; the linear estimate ran
  // early-confirmation arrival up to ~6.5% fast, a
  // small velocity step at the seam.
  double s0 = (start / 0.87).clamp(0, 1).toDouble();
  for (int i = 0; i < 8; i++) {
    final double f = budsNoiseTravelFraction(s0) - start / 0.87;
    final double d =
        1 +
        2 * (1 - budsNoiseStationEntryVelocityFactor) * s0 +
        3 * (budsNoiseStationEntryVelocityFactor - 1) * s0 * s0;
    if (d.abs() < 1e-9) break;
    s0 = (s0 - f / d).clamp(0, 1).toDouble();
  }
  return (travelMs * (1 - s0) + arrivalMs).round();
}

class BudsNoiseArrivingCurve extends Curve {
  const BudsNoiseArrivingCurve({
    required this.startProgress,
    required this.modeCount,
    required this.steps,
  });

  final double startProgress;
  final int modeCount;
  final int steps;

  @override
  double transformInternal(double t) {
    final double p = budsNoiseArrivingProgress(
      t,
      startProgress: startProgress,
      modeCount: modeCount,
      steps: steps,
    );
    return ((p - startProgress) / (1 - startProgress))
        .clamp(0, 1)
        .toDouble();
  }
}

/// Progress at which the bar head first touches the
/// destination button edge (radius 24dp). Head distance
/// follows budsNoiseTrainHeadX: linear travel to the
/// 87% hold, then the arrival leg overshoots by one bar
/// length. For the two-mode 256dp span this is just
/// after the hold, so the destination cannot fill while
/// the head is still travelling across the track.
double budsNoiseLiquidFillStart({double span = 256}) {
  final double touchDistance = span - 24;
  if (touchDistance <= 0) return 0;
  final double holdDistance = span * 0.87;
  if (touchDistance <= holdDistance) return touchDistance / span;
  return 0.87 +
      0.13 *
          (touchDistance - holdDistance) /
          (span * 0.13 + budsNoiseTrainLengthForSpan(span));
}

({double source, double destination}) budsNoiseLiquidFractions(
  double progress, {
  double span = 256,
  int modeCount = 2,
  double buttonSize = 48,
}) {
  final double p = progress.clamp(0, 1).toDouble();
  // Round 417: levels are a function of head position
  // (dp), mirroring GalaxyBudsNoiseSliderGeometry.
  // liquidFractions. The old progress-space model made
  // the destination rise several times faster during
  // late travel than during arrival on short 3/4-mode
  // spans, a visible velocity cliff at the hold.
  final double train =
      budsNoiseTrainLengthForSpan(span, buttonSize: buttonSize);
  final double arrival = p <= 0.87 ? 0 : (p - 0.87) / 0.13;
  final double headDistance = span * p + train * arrival;
  final double contactDistance = span - buttonSize / 2;
  // Round 421: source drain eases to rest at contact
  // (smoothstep), matching the destination's zero
  // slope there. Linear drain stopped abruptly at
  // contact while destination fill started from rest,
  // which read as a small hitch just before the station.
  final double drain = contactDistance <= 0
      ? 1
      : (headDistance / contactDistance).clamp(0, 1).toDouble();
  final double source = 1 - drain * drain * (3 - 2 * drain);
  final double rawDestination = ((headDistance - contactDistance) /
          (train + buttonSize / 2))
      .clamp(0, 1)
      .toDouble();
  final double destination =
      budsNoiseSmoothDestinationLiquid(rawDestination, modeCount) *
      budsNoiseLiquidCap(modeCount);
  return (source: source, destination: destination);
}

/// Round 418: destination fill as one continuous
/// Hermite curve. Linear-to-cap then linear post-fill
/// changed speed abruptly at the cap and read as steps
/// entering the station. Zero slope at head contact;
/// end slope matched to the post-fill leg below so
/// velocity is continuous through the 1/3 / 1/2 cap.
/// Two modes end at full, so end slope is zero.
/// Mirrors GalaxyBudsNoiseSliderGeometry.
/// smoothDestinationLiquid.
double budsNoiseSmoothDestinationLiquid(double raw, int modeCount) {
  final double x = raw.clamp(0, 1).toDouble();
  final double endSlope = switch (modeCount) {
    3 => 1.35,
    4 => 1.05,
    _ => 0.0,
  };
  final double x2 = x * x;
  return ((3 - endSlope) * x2 + (endSlope - 2) * x2 * x)
      .clamp(0, 1)
      .toDouble();
}

/// Round 428: post-fill leg starts at the exact liquid
/// velocity the destination had at the cap, then eases
/// to rest at full. Arrival keeps head speed at tail
/// entry for 3/4 modes, so cap velocity is nonzero;
/// starting post-fill from rest (Round 421 smoothstep)
/// collapsed then surged the climb. Hermite with start
/// slope matched to cap velocity, end slope 0.
double budsNoiseLiquidPostFillFraction(
  double raw,
  int modeCount, {
  int steps = 1,
  double buttonSize = 48,
}) {
  final double x = raw.clamp(0, 1).toDouble();
  if (modeCount < 3) return x * x * (3 - 2 * x);
  final double span = 256 * steps / (modeCount - 1);
  final double train =
      budsNoiseTrainLengthForSpan(span, buttonSize: buttonSize);
  final double arrivalAvg =
      (span * 0.13 + train) /
      budsNoiseArrivalDuration(modeCount, steps).inMilliseconds;
  final double cap = budsNoiseLiquidCap(modeCount);
  final double endSlope = modeCount == 3 ? 1.35 : 1.05;
  // Destination height velocity at the cap, dp/ms:
  // button height, cap fraction, smooth-curve end slope,
  // raw fill rate from head speed over train+radius.
  final double capVelocity =
      buttonSize * cap * endSlope * arrivalAvg / (train + buttonSize / 2);
  final double startSlope =
      capVelocity *
      budsNoiseLiquidPostFillDuration.inMilliseconds /
      (buttonSize * (1 - cap));
  return (startSlope * x +
          (3 - 2 * startSlope) * x * x +
          (startSlope - 2) * x * x * x)
      .clamp(0, 1)
      .toDouble();
}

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
/// blue; not charging is white; Round 645 fills a part at
/// ≤20% and not charging red. Home is always on a black
/// card; Round 356 uses the brighter neutral-grey dark track
/// so the bar frame no longer sinks into the card.
const Color budsBatteryChargingBarColor = Color(0xFF2E7CF6);
const Color budsBatteryNotChargingBarColor = Colors.white;
const Color budsBatteryLowBarColor = Color(0xFFE53935);
const Color budsBatteryBarTrackColor = Color(0xFF7A828F);

Color budsBatteryBarColor(bool charging, [int? level]) => charging
    ? budsBatteryChargingBarColor
    : (level != null && level <= 20)
    ? budsBatteryLowBarColor
    : budsBatteryNotChargingBarColor;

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

/// Round 380: one vsync-driven AnimationController for the
/// whole Galaxy Buds noise slider. Flutter's ticker follows
/// the display refresh rate (60/90/120Hz), and bar, buttons
/// and labels rebuild from the same frame value, so they can
/// never drift apart. Repeated native progress events do not
/// restart the tween: only a new travel/arrival phase does.
/// The old stack of TweenAnimationBuilders restarted a fresh
/// 200ms tween on every native arrival frame, which made the
/// solid blue bar stutter near activation.
class _BudsNoiseSlider extends StatefulWidget {
  const _BudsNoiseSlider({
    required this.modes,
    required this.confirmedMode,
    required this.pendingMode,
    required this.pendingFromMode,
    required this.pendingProgress,
    required this.pendingArriving,
    required this.labelFor,
    required this.onTapMode,
  });

  final List<String> modes;
  final String? confirmedMode;
  final String? pendingMode;
  final String? pendingFromMode;
  final double pendingProgress;
  final bool pendingArriving;
  final String Function(String mode) labelFor;
  final ValueChanged<String> onTapMode;

  @override
  State<_BudsNoiseSlider> createState() => _BudsNoiseSliderState();
}

class _BudsNoiseSliderState extends State<_BudsNoiseSlider>
    with TickerProviderStateMixin {
  late final AnimationController _controller;
  // Round 414: post-fill leg. At tail entry a 3/4-mode
  // destination is only 1/3 / 1/2 blue; this controller
  // raises it to full over 240ms, mirroring the Now Bar
  // AVD destination animator.
  late final AnimationController _postFill;
  int _postFillIndex = -1;
  String? _phaseKey;
  final Map<String, Widget> _stableIcons = <String, Widget>{};

  // Round 389 liquid levels. Start fractions are captured
  // when a transition begins, so reversing mid-journey
  // drains/fills from the levels already on screen instead
  // of snapping the new source back to full.
  int _liquidFromIndex = 0;
  int _liquidTargetIndex = 0;
  double _liquidStartFrom = 1;
  double _liquidStartTarget = 1;
  bool _liquidActive = false;

  int _indexOf(String? mode, int fallback) {
    final int index = widget.modes.indexOf(mode ?? '');
    return index >= 0 ? index : fallback;
  }

  @override
  void initState() {
    super.initState();
    final int confirmed = _indexOf(widget.confirmedMode, 0);
    _controller = AnimationController(
      vsync: this,
      lowerBound: -1,
      upperBound: 4,
      value: confirmed.toDouble(),
    );
    _liquidFromIndex = confirmed;
    _liquidTargetIndex = confirmed;
    _postFill = AnimationController(
      vsync: this,
      duration: budsNoiseLiquidPostFillDuration,
    );
    _controller.addStatusListener((AnimationStatus status) {
      if (status == AnimationStatus.completed) {
        _maybeStartPostFill();
      }
    });
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) _syncAnimation();
    });
  }

  @override
  void didUpdateWidget(_BudsNoiseSlider oldWidget) {
    super.didUpdateWidget(oldWidget);
    _syncAnimation();
  }

  @override
  void dispose() {
    _controller.dispose();
    _postFill.dispose();
    super.dispose();
  }

  void _maybeStartPostFill() {
    // Round 417: post-fill starts as soon as the arrival
    // leg completes (tail entered, confirmation already
    // landed), even if the native pending overlay has
    // not cleared yet. Waiting for pendingMode == null
    // froze 3/4-mode destinations at their 1/3 / 1/2 cap
    // for the rest of the native arrival driver.
    if (!mounted) return;
    if (budsNoiseLiquidCap(widget.modes.length) >= 1) return;
    final int target = _liquidTargetIndex;
    if (_liquidFromIndex == target) return;
    if ((_controller.value - target).abs() > 0.001) return;
    if (_postFillIndex == target &&
        (_postFill.isAnimating || _postFill.value >= 1)) {
      return;
    }
    _postFillIndex = target;
    _postFill.forward(from: 0);
  }

  void _animateTo(double target, Duration duration, Curve curve) {
    if ((_controller.value - target).abs() < 0.0001) {
      _controller.value = target;
      return;
    }
    _controller.animateTo(target, duration: duration, curve: curve);
  }

  double _liquidProgress() {
    if (_liquidFromIndex == _liquidTargetIndex) return 1;
    return ((_controller.value - _liquidFromIndex) /
            (_liquidTargetIndex - _liquidFromIndex))
        .clamp(0, 1)
        .toDouble();
  }

  double _currentLiquidFraction(int index) {
    final int steps = (_liquidTargetIndex - _liquidFromIndex).abs();
    final double span = widget.modes.length > 1
        ? 256 / (widget.modes.length - 1) * (steps == 0 ? 1 : steps)
        : 256;
    final ({double source, double destination}) fractions =
        budsNoiseLiquidFractions(
          _liquidProgress(),
          span: span,
          modeCount: widget.modes.length,
          buttonSize: budsNoiseHomeButtonSize,
        );
    if (index == _liquidTargetIndex) {
      final double capped =
          _liquidStartTarget +
          (1 - _liquidStartTarget) * fractions.destination;
      // Post-fill: capped level -> full after tail entry.
      if (index == _postFillIndex && _postFill.value > 0) {
        return capped +
            (1 - capped) *
                budsNoiseLiquidPostFillFraction(
                  _postFill.value,
                  widget.modes.length,
                  steps: steps,
                  buttonSize: budsNoiseHomeButtonSize,
                );
      }
      return capped;
    }
    if (index == _liquidFromIndex) {
      return _liquidStartFrom * fractions.source;
    }
    return 0;
  }

  void _captureLiquidTransition(int from, int target) {
    if (_liquidActive &&
        from == _liquidFromIndex &&
        target == _liquidTargetIndex) {
      return;
    }
    final double startFrom = _currentLiquidFraction(from);
    final double startTarget = _currentLiquidFraction(target);
    _postFill.stop();
    _postFill.value = 0;
    _postFillIndex = -1;
    _liquidFromIndex = from;
    _liquidTargetIndex = target;
    _liquidStartFrom = startFrom;
    _liquidStartTarget = startTarget;
    _liquidActive = true;
  }

  void _syncAnimation() {
    final int confirmed = _indexOf(widget.confirmedMode, 0);
    final int target = _indexOf(widget.pendingMode, confirmed);
    final int from = _indexOf(widget.pendingFromMode, confirmed);
    if (widget.pendingMode != null && target != from) {
      _captureLiquidTransition(from, target);
      final bool arriving =
          widget.pendingArriving || widget.pendingProgress > 0.87;
      final String key =
          'pending:$from>$target:${arriving ? 'arrive' : 'travel'}';
      if (key == _phaseKey) return;
      _phaseKey = key;
      // Round 409: a late first pending event (first-connect
      // burst) carries native progress already part-way;
      // start from that position instead of replaying the
      // whole travel from the source button.
      final double nativePosition =
          from + (target - from) * widget.pendingProgress.clamp(0, 1);
      // Round 421: never snap a train already moving on
      // screen to native progress (5-19dp jump, then a
      // crawl and surge at the hold). The snap is only
      // for a late first event with nothing animating.
      if (!_controller.isAnimating &&
          (nativePosition - from).abs() >
              (_controller.value - from).abs()) {
        _controller.value = nativePosition;
      }
      if (arriving) {
        // Confirmation landed, possibly before the hold:
        // remaining travel + arrival run piecewise on
        // their own curves (Round 421), no snap/crawl/
        // surge at the station mouth.
        final int steps = (target - from).abs();
        final double startProgress =
            ((_controller.value - from) / (target - from))
                .clamp(0, 1)
                .toDouble();
        _animateTo(
          target.toDouble(),
          Duration(
            milliseconds: budsNoiseArrivingDurationMs(
              startProgress: startProgress,
              modeCount: widget.modes.length,
              steps: steps,
            ),
          ),
          BudsNoiseArrivingCurve(
            startProgress: startProgress,
            modeCount: widget.modes.length,
            steps: steps,
          ),
        );
      } else {
        final double hold = from + (target - from) * 0.87;
        final int fullMs = budsNoiseTravelDuration(
          widget.modes.length,
          (target - from).abs(),
        ).inMilliseconds;
        final double travelStart =
            ((_controller.value - from) / (target - from) / 0.87)
                .clamp(0, 1)
                .toDouble();
        final int ms =
            (fullMs * (1 - travelStart)).round().clamp(50, fullMs);
        _animateTo(
          hold,
          Duration(milliseconds: ms),
          BudsNoiseSegmentCurve(budsNoiseTravelFraction, travelStart),
        );
      }
      return;
    }
    final String key = 'settled:$confirmed';
    if (key == _phaseKey) return;
    _phaseKey = key;
    if (_liquidTargetIndex != confirmed) {
      // External confirmation/revert with no pending phase:
      // drain/fill from the levels currently on screen.
      final int from = _controller.value.round().clamp(
        0,
        widget.modes.length - 1,
      );
      _liquidActive = false;
      _captureLiquidTransition(from, confirmed);
    }
    // Round 421: pending-clear must not restart an
    // arrival already animating to the confirmed target
    // (velocity jump near the cap, delayed post-fill).
    if (_liquidTargetIndex == confirmed &&
        _controller.isAnimating) {
      return;
    }
    // Stored pair/starts keep driving the settle frames;
    // the next tap recaptures from the visible levels.
    _liquidActive = false;
    final double remaining = (confirmed - _controller.value).abs();
    if (remaining < 0.0001) {
      _controller.value = confirmed.toDouble();
      _maybeStartPostFill();
      return;
    }
    // Confirmation/revert settle: same Round 421
    // arrival curve as Now Bar.
    final int fullMs = budsNoiseArrivalDuration(
      widget.modes.length,
      (confirmed - _liquidFromIndex).abs().clamp(1, 3),
    ).inMilliseconds;
    final int ms =
        (fullMs * (remaining / 0.13)).round().clamp(50, fullMs + 80);
    final double settleStart =
        ((_liquidProgress() - 0.87) / 0.13).clamp(0, 1).toDouble();
    _animateTo(
      confirmed.toDouble(),
      Duration(milliseconds: ms),
      BudsNoiseSegmentCurve(
        (double x) => budsNoiseArrivalFraction(
          x,
          modeCount: widget.modes.length,
          steps: (confirmed - _liquidFromIndex).abs().clamp(1, 3),
        ),
        settleStart,
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final List<String> modes = widget.modes;
    return Semantics(
      label: AppStrings.of(context).budsNoiseControlTitle,
      child: _Card(
        child: Padding(
          padding: const EdgeInsets.only(top: 8, bottom: 2),
          child: LayoutBuilder(
            builder: (BuildContext context, BoxConstraints constraints) {
              final double width = constraints.maxWidth;
              final List<double> centers = budsNoiseSliderCenters(
                width,
                modes.length,
              );
              double labelWidthFor(int i) {
                final double wanted = modes.length == 2 && modes[i] == 'ANC'
                    ? 88
                    : 72;
                return width < wanted ? width : wanted;
              }

              final int confirmedIndex = _indexOf(widget.confirmedMode, 0);
              final int targetIndex = _indexOf(
                widget.pendingMode,
                confirmedIndex,
              );
              final int fromIndex = _indexOf(
                widget.pendingFromMode,
                confirmedIndex,
              );
              // Round 381: build each Samsung button icon
              // once per layout/mode list, outside the
              // per-frame AnimatedBuilder. Rebuilding
              // Image.memory every vsync made both icons
              // flicker while the bar ran.
              final List<Widget> stableIcons = <Widget>[
                for (final String mode in modes)
                  _stableIcons.putIfAbsent(
                    mode,
                    () => RepaintBoundary(
                      key: ValueKey<String>('buds-noise-icon-$mode'),
                      child: BudsNoiseIcon(mode: mode, size: budsNoiseHomeIconSize),
                    ),
                  ),
              ];
              return SizedBox(
                height: budsNoiseHomeButtonSize + budsNoiseHomeLabelGap + 30,
                child: Stack(
                  clipBehavior: Clip.none,
                  children: <Widget>[
                    RepaintBoundary(
                      child: AnimatedBuilder(
                        animation: Listenable.merge(<Listenable>[
                          _controller,
                          _postFill,
                        ]),
                        builder: (BuildContext context, Widget? child) {
                          final double position = _controller.value;
                          final bool sliding =
                              widget.pendingMode != null &&
                              targetIndex != fromIndex;
                          final int direction = sliding
                              ? (targetIndex - fromIndex).sign
                              : position < targetIndex
                              ? 1
                              : position > targetIndex
                              ? -1
                              : (targetIndex > 0 ? 1 : -1);
                          // Round 412: at rest there is no train
                          // at all. The old settled branch
                          // invented an adjacent source and
                          // clipped to the whole track, so a
                          // selected middle stop (ANC in a
                          // 4-mode slider) kept a blue bar
                          // running through Adaptive/Ambient.
                          final bool settling =
                              !sliding &&
                              (position - targetIndex).abs() > 0.001;
                          final double progress = sliding
                              ? ((position - fromIndex) /
                                        (targetIndex - fromIndex))
                                    .clamp(0, 1)
                                    .toDouble()
                              : _liquidProgress().clamp(0.87, 1).toDouble();
                          final int barFromIndex = sliding
                              ? fromIndex
                              : _liquidFromIndex;
                          final double sourceX = centers[barFromIndex];
                          final double headX = budsNoiseTrainHeadX(
                            sourceX: sourceX,
                            destinationX: centers[targetIndex],
                            progress: progress,
                            buttonSize: budsNoiseHomeButtonSize,
                          );
                          final ({double left, double right}) segment =
                              budsNoiseSegmentBounds(
                                sourceX,
                                centers[targetIndex],
                                radius: budsNoiseHomeButtonSize / 2,
                              );
                          final BudsNoiseTrainBar? bar =
                              (sliding || settling) &&
                                  barFromIndex != targetIndex
                              ? budsNoiseTrainBar(
                                  headX: headX,
                                  direction: direction,
                                  trackLeft: segment.left,
                                  trackRight: segment.right,
                                  trainLength: budsNoiseTrainLengthForSpan(
                                    centers[targetIndex] - sourceX,
                                    buttonSize: budsNoiseHomeButtonSize,
                                  ),
                                )
                              : null;
                          return Stack(
                            clipBehavior: Clip.none,
                            children: <Widget>[
                              Positioned(
                                top: budsNoiseHomeButtonSize / 2 - 3,
                                left: budsNoiseTrackBounds(
                                  centers,
                                  radius: budsNoiseHomeButtonSize / 2,
                                ).left,
                                right:
                                    width -
                                    budsNoiseTrackBounds(
                                      centers,
                                      radius: budsNoiseHomeButtonSize / 2,
                                    ).right,
                                child: Container(
                                  height: 6,
                                  color: const Color(0xFF3E3E3E),
                                ),
                              ),
                              // Round 378/380: solid blue, no fade,
                              // one continuous bar; geometry alone
                              // removes it once the tail is in.
                              // Round 430: flat ends; the old
                              // 3dp rounded caps left curved
                              // gaps at the stations.
                              if (bar != null)
                                Positioned(
                                  top: budsNoiseHomeButtonSize / 2 - 3,
                                  left: bar.left,
                                  child: Container(
                                    key: const ValueKey<String>(
                                      'buds-noise-train-bar',
                                    ),
                                    width: bar.width,
                                    height: 6,
                                    decoration: const BoxDecoration(
                                      color: Color(0xFF387AFF),
                                    ),
                                  ),
                                ),
                              for (int i = 0; i < modes.length; i++)
                                Positioned(
                                  left: centers[i] - labelWidthFor(i) / 2,
                                  width: labelWidthFor(i),
                                  child: IgnorePointer(
                                    child: Builder(
                                      builder: (BuildContext context) {
                                        // Same controller frame as
                                        // the blue bar: source drains
                                        // as it leaves; destination
                                        // rises only after head contact.
                                        final double blueFraction =
                                            _currentLiquidFraction(i);
                                        return Column(
                                          children: <Widget>[
                                            SizedBox(
                                              width: labelWidthFor(i),
                                              height: budsNoiseHomeButtonSize,
                                              child: Stack(
                                                children: <Widget>[
                                                  Positioned(
                                                    left:
                                                        labelWidthFor(i) / 2 -
                                                        budsNoiseHomeButtonSize /
                                                            2,
                                                    // Round 429: no
                                                    // BoxDecoration
                                                    // circle. The grey
                                                    // base is a full
                                                    // rect inside the
                                                    // same ClipOval as
                                                    // the blue liquid,
                                                    // so empty, partial
                                                    // and full states
                                                    // share one clip
                                                    // edge and the
                                                    // button cannot
                                                    // shift by a pixel
                                                    // at the liquid
                                                    // line.
                                                    child: SizedBox(
                                                      width:
                                                          budsNoiseHomeButtonSize,
                                                      height:
                                                          budsNoiseHomeButtonSize,
                                                      child: ClipOval(
                                                        child: Stack(
                                                          children: <Widget>[
                                                            Container(
                                                              width:
                                                                  budsNoiseHomeButtonSize,
                                                              height:
                                                                  budsNoiseHomeButtonSize,
                                                              color:
                                                                  const Color(
                                                                    0xFF3E3E3E,
                                                                  ),
                                                            ),
                                                            Align(
                                                              alignment:
                                                                  Alignment
                                                                      .bottomCenter,
                                                              child: Container(
                                                                key: ValueKey<
                                                                  String
                                                                >(
                                                                  'buds-noise-liquid-${modes[i]}',
                                                                ),
                                                                width:
                                                                    budsNoiseHomeButtonSize,
                                                                height:
                                                                    budsNoiseHomeButtonSize *
                                                                    blueFraction,
                                                                color:
                                                                    const Color(
                                                                      0xFF387AFF,
                                                                    ),
                                                              ),
                                                            ),
                                                            Center(
                                                              child:
                                                                  stableIcons[i],
                                                            ),
                                                          ],
                                                        ),
                                                      ),
                                                    ),
                                                  ),
                                                ],
                                              ),
                                            ),
                                            const SizedBox(height: budsNoiseHomeLabelGap),
                                            SizedBox(
                                              width: labelWidthFor(i),
                                              child: Text(
                                                widget.labelFor(modes[i]),
                                                maxLines: 2,
                                                softWrap: true,
                                                textAlign: TextAlign.center,
                                                style: TextStyle(
                                                  color: Color.lerp(
                                                    const Color(0xFFFAFAFF),
                                                    const Color(0xFF387AFF),
                                                    blueFraction,
                                                  ),
                                                  fontSize: budsNoiseHomeLabelFontSize,
                                                  height: 1.2,
                                                  fontWeight:
                                                      blueFraction > 0.9
                                                      ? FontWeight.w600
                                                      : FontWeight.w400,
                                                ),
                                              ),
                                            ),
                                          ],
                                        );
                                      },
                                    ),
                                  ),
                                ),
                            ],
                          );
                        },
                      ),
                    ),
                    for (int i = 0; i < modes.length; i++)
                      Positioned(
                        left: i == 0 ? 0 : (centers[i - 1] + centers[i]) / 2,
                        right: i == modes.length - 1
                            ? 0
                            : width - (centers[i] + centers[i + 1]) / 2,
                        top: 0,
                        bottom: 0,
                        child: GestureDetector(
                          behavior: HitTestBehavior.opaque,
                          onTap: () => widget.onTapMode(modes[i]),
                        ),
                      ),
                  ],
                ),
              );
            },
          ),
        ),
      ),
    );
  }
}

/// Round 286: Galaxy Buds home, Samsung One UI style.
///
/// One home for the whole Buds line: the native model
/// capability catalog decides which entries exist, so a model
/// never shows a control its firmware does not have. Buds3 is
/// wired end to end (battery, ANC/Tắt, Equalizer); supported
/// Phone-side/Samsung-private entries stay hidden instead
/// of showing a fake toggle or delegating to Samsung.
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
        // Round 583: copyWith keeps every field; the old
        // hand rebuild dropped media/call/voice settings.
        _state = s.copyWith(
          noisePendingMode: mode,
          noisePendingFromMode: s.noisePendingMode ?? s.noiseMode,
          noisePendingProgress: 0,
          noisePendingArriving: false,
          noisePendingGeneration: s.noisePendingGeneration + 1,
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

  // Round 414: labels follow the app language, same
  // table as the Now Bar bitmap.
  String _noiseLabel(String mode) {
    final AppStrings strings = AppStrings.of(context);
    return switch (mode) {
      'ANC' => 'ANC',
      'AMBIENT' => strings.budsNoiseAmbient,
      'ADAPTIVE' => strings.budsNoiseAdaptive,
      _ => strings.budsNoiseOff,
    };
  }

  Future<void> _showSimulatorSheet() async {
    BudsHomeState? current = _state;
    if (current == null) {
      await _load();
      current = _state;
    }
    if (!mounted || current == null) return;
    bool enabled = current.simulatorEnabled;
    String? model = current.simulatorModel;
    String? color = current.simulatorColor;
    final List<Map<String, Object?>> models =
        current.simulatorModels;
    await showModalBottomSheet<void>(
      context: context,
      backgroundColor: const Color(0xFF1C1C1E),
      isScrollControlled: true,
      builder: (BuildContext sheetContext) {
        return StatefulBuilder(
          builder: (BuildContext context, StateSetter setSheet) {
            Future<void> apply() async {
              final BudsHomeState next =
                  await LiveBridgePlatform.setBudsSimulator(
                    enabled: enabled,
                    model: model,
                    color: color,
                  );
              if (mounted) setState(() => _state = next);
              setSheet(() {
                enabled = next.simulatorEnabled;
                model = next.simulatorModel;
                color = next.simulatorColor;
              });
            }

            final Map<String, Object?> selected = models.firstWhere(
              (Map<String, Object?> e) => e['model'] == model,
              orElse: () => const <String, Object?>{},
            );
            final List<String> colors =
                (selected['colors'] as List<String>?) ??
                const <String>[];
            return SafeArea(
              child: Padding(
                padding: const EdgeInsets.fromLTRB(20, 16, 20, 24),
                child: SingleChildScrollView(
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: <Widget>[
                      const Text(
                        'Giả lập Galaxy Buds (dev)',
                        style: TextStyle(
                          color: Colors.white,
                          fontSize: 20,
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                      const SizedBox(height: 4),
                      const Text(
                        'Chỉ thay giao diện/Now Bar để test. '
                        'Không gửi lệnh tới tai nghe thật; tắt '
                        'giả lập là quay về tai nghe thật.',
                        style: TextStyle(color: Color(0xFF9E9EA7)),
                      ),
                      SwitchListTile(
                        contentPadding: EdgeInsets.zero,
                        title: const Text(
                          'Bật giả lập',
                          style: TextStyle(color: Colors.white),
                        ),
                        value: enabled,
                        onChanged: (bool value) {
                          enabled = value;
                          unawaited(apply());
                        },
                      ),
                      const SizedBox(height: 8),
                      Wrap(
                        spacing: 8,
                        runSpacing: 8,
                        children: <Widget>[
                          for (final Map<String, Object?> e in models)
                            ChoiceChip(
                              label: Text('${e['name']}'),
                              selected: model == e['model'],
                              onSelected: (_) {
                                model = e['model'] as String?;
                                color = null;
                                unawaited(apply());
                              },
                            ),
                        ],
                      ),
                      const SizedBox(height: 16),
                      const Text(
                        'Màu',
                        style: TextStyle(
                          color: Colors.white,
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                      const SizedBox(height: 8),
                      Wrap(
                        spacing: 8,
                        runSpacing: 8,
                        children: <Widget>[
                          for (final String c in colors)
                            ChoiceChip(
                              label: Text(c),
                              selected: color == c,
                              onSelected: (_) {
                                color = c;
                                unawaited(apply());
                              },
                            ),
                        ],
                      ),
                    ],
                  ),
                ),
              ),
            );
          },
        );
      },
    );
    await _load();
  }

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
                    child: GestureDetector(
                      // Round 413: hidden dev entry. Long-press
                      // the title to simulate any Galaxy Buds.
                      onLongPress: () =>
                          unawaited(_showSimulatorSheet()),
                      child: Text(
                        state?.modelName ?? 'Galaxy Buds',
                      style: const TextStyle(
                        color: Colors.white,
                        fontSize: 28,
                          fontWeight: FontWeight.w600,
                        ),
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
                RepaintBoundary(child: _hero(state)),
                if (state.hasFeature('NOISE_CONTROL')) ...<Widget>[
                  const SizedBox(height: 16),
                  RepaintBoundary(child: _noiseCard(state)),
                ],
                const SizedBox(height: 16),
                RepaintBoundary(child: _entries(state)),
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
                if (charging && level != null) const BudsChargingBoltIcon(),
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
                    color: budsBatteryBarColor(charging, level),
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
    // right, 44dp buttons, 6dp track, 12sp labels with
    // 8dp gap (Round 624, back to the original size).
    // Round 327 fixed span for every
    // mode count, same geometry as the Now Bar bitmap;
    // edge inset 38dp makes the span just 8dp shorter.
    // Same track, two-line centred labels and cross-fade.
    // Canonical order (4 Off/Ambient/Adaptive/ANC,
    // 3 per-model from Kotlin, 2 Off/ANC).
    final List<String> modes = budsNoiseOrderedModes(
      state.noiseModes,
    );
    if (modes.length < 2 || modes.length > 4) {
      return const SizedBox.shrink();
    }
    String labelFor(String mode) {
      if (modes.length == 2 && mode == 'ANC') {
        return AppStrings.of(context).budsNoiseAncLong;
      }
      return _noiseLabel(mode);
    }

    return _BudsNoiseSlider(
      modes: modes,
      confirmedMode: state.noiseMode,
      pendingMode: state.noisePendingMode,
      pendingFromMode: state.noisePendingFromMode,
      pendingProgress: state.noisePendingProgress,
      pendingArriving: state.noisePendingArriving,
      labelFor: labelFor,
      onTapMode: (String mode) => unawaited(_setNoiseMode(mode)),
    );
  }

  void _openFeature(
    String title,
    Set<String> requiredFeatures,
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
              BudsFeatureScreen(
                title: title,
                initial: state,
                builder: builder,
                requiredFeatures: requiredFeatures,
              ),
        ),
      ),
    );
  }

  // Round 621: feature menu regrouped like the original
  // Samsung app (buds_menu.dart): main items in group
  // cards, existing sub items under their main item.
  // Header/hero/battery/noise slider above are untouched.
  Widget _entries(BudsHomeState state) {
    final List<BudsMenuGroup> groups = budsMenuGroups(state);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        for (int g = 0; g < groups.length; g++) ...<Widget>[
          if (g != 0) const SizedBox(height: 16),
          if (groups[g].header != null) ...<Widget>[
            Padding(
              padding: const EdgeInsets.only(left: 8, bottom: 8),
              child: Text(
                groups[g].header!,
                style: const TextStyle(
                  color: Color(0xFF9E9EA7),
                  fontSize: 14,
                  fontWeight: FontWeight.w600,
                ),
              ),
            ),
          ],
          _menuCard(<Widget>[
            for (final BudsMenuMain main in groups[g].mains)
              _entry(
                icon: _menuFallbackIcon(main.iconEntry),
                entry: main.iconEntry,
                title: main.title,
                subtitle: main.subtitle,
                onTap: () => main.direct
                    ? _openSub(main.subs.single)
                    : _openMain(main),
              ),
          ]),
        ],
      ],
    );
  }

  Widget _menuCard(List<Widget> rows) {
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

  // Sub-item page for one main item. Recomputed from the
  // live state on every frame, so subtitles stay real
  // and a model change closes the page (BudsFeatureScreen
  // model guard) instead of showing another model's subs.
  void _openMain(BudsMenuMain main) {
    _openFeature(main.title, const <String>{}, (BudsHomeState s, send) {
      for (final BudsMenuGroup group in budsMenuGroups(s)) {
        for (final BudsMenuMain current in group.mains) {
          if (current.id == main.id) {
            return _menuCard(<Widget>[
              for (final BudsMenuSub sub in current.subs)
                _entry(
                  icon: _menuFallbackIcon(sub.id),
                  entry: sub.id,
                  title: sub.title,
                  subtitle: sub.subtitle,
                  subtitleAccent: sub.subtitleAccent,
                  onTap: () => _openSub(sub),
                ),
            ]);
          }
        }
      }
      return const SizedBox.shrink();
    });
  }

  // Every sub item opens exactly the body/command it
  // opened before Round 621; only the grouping changed.
  void _openSub(BudsMenuSub sub) {
    switch (sub.id) {
      case 'EQUALIZER':
        {
          final BudsHomeState? state = _state;
          if (state == null) return;
          final bool customEq = state.hasFeature('CUSTOM_EQUALIZER');
          unawaited(
            Navigator.of(context).push(
              MaterialPageRoute<void>(
                builder: (BuildContext context) => BudsEqScreen(
                  customEq: customEq,
                  presetCount: state.eqPresetCount,
                  modelName: state.modelName,
                  simulatorEnabled: state.simulatorEnabled,
                ),
              ),
            ),
          );
        }
      case 'TOUCH_CONTROLS':
        _openFeature(
          'Điều khiển cảm ứng',
          {'TOUCH_CONTROLS'},
          touchControlsBody,
        );
      case 'IN_EAR_DETECTION':
        _openFeature(
          'Nhận diện đeo tai',
          {'IN_EAR_DETECTION'},
          inEarBody,
        );
      case 'FIND_EARBUDS':
        _openFeature(
          'Tìm tai nghe của bạn',
          {'FIND_EARBUDS'},
          (BudsHomeState s, send) => FindEarbudsBody(state: s, send: send),
        );
      case 'AUDIO':
        _openFeature('Âm thanh', {'AUDIO'}, audioBody);
      case 'EARBUD_LIGHTS':
        _openFeature(
          'Đèn tai nghe',
          {'EARBUD_LIGHTS'},
          bladeLightsBody,
        );
      case 'HEARING_ENHANCEMENTS':
        _openFeature(
          'Tăng cường thính giác',
          {'HEARING_ENHANCEMENTS'},
          hearingBody,
        );
      case 'AUDIO_360':
        _openFeature('Âm thanh 360', {'AUDIO_360'}, spatialBody);
      case 'NECK_STRETCH':
        _openFeature('Giãn cổ', {'NECK_STRETCH'}, neckBody);
      case 'VOICE_CONTROLS':
        _openFeature(
          'Điều khiển giọng nói',
          {'VOICE_CONTROLS'},
          voiceControlsBody,
        );
      case 'NOTIFICATIONS':
        _openFeature(
          'Thông báo giọng nói',
          {'NOTIFICATIONS'},
          voiceNotificationsBody,
        );
      case 'FIT_TEST':
        _openFeature(
          'Kiểm tra độ vừa tai',
          {'FIT_TEST'},
          (BudsHomeState s, send) => FitTestBody(state: s, send: send),
        );
      case 'SEAMLESS_CONNECTION':
        _openFeature(
          'Quản lý kết nối',
          {'SEAMLESS_CONNECTION'},
          seamlessBody,
        );
      case 'GAMING_MODE':
        _openFeature(
          'Chế độ chơi game',
          {'GAMING_MODE'},
          gamingBody,
        );
      case 'TIPS':
        _openFeature(
          'Gợi ý và hướng dẫn sử dụng',
          {'TIPS'},
          tipsBody,
        );
      case 'ABOUT':
        _openFeature(
          'Thông tin tai nghe',
          {'ABOUT'},
          (BudsHomeState s, send) => aboutBody(s, send),
        );
    }
  }

  // Material fallback only; the Samsung runtime glyph
  // (Round 617/618) wins whenever a package answers.
  IconData _menuFallbackIcon(String entry) => switch (entry) {
    'EQUALIZER' => Icons.equalizer,
    'TOUCH_CONTROLS' => Icons.touch_app_outlined,
    'IN_EAR_DETECTION' => Icons.hearing_outlined,
    'FIND_EARBUDS' => Icons.ring_volume_outlined,
    'AUDIO' => Icons.spatial_audio_outlined,
    'EARBUD_LIGHTS' => Icons.lightbulb_circle_outlined,
    'HEARING_ENHANCEMENTS' => Icons.hearing_outlined,
    'AUDIO_360' => Icons.spatial_audio,
    'NECK_STRETCH' => Icons.self_improvement_outlined,
    'VOICE_CONTROLS' => Icons.record_voice_over_outlined,
    'NOTIFICATIONS' => Icons.notifications_active_outlined,
    'FIT_TEST' => Icons.hearing,
    'SEAMLESS_CONNECTION' => Icons.swap_horiz,
    'GAMING_MODE' => Icons.sports_esports_outlined,
    'TIPS' => Icons.lightbulb_outline,
    'ABOUT' => Icons.info_outline,
    _ => Icons.settings_outlined,
  };

  Widget _entry({
    required String entry,
    required IconData icon,
    required String title,
    required String subtitle,
    bool subtitleAccent = false,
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
            BudsEntryIcon(
              entry: entry,
              fallback: icon,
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
                    style: TextStyle(
                      // Round 623: selected Bộ chỉnh âm
                      // mode in Samsung blue (same blue as
                      // the selected EQ pill); rest grey.
                      color: subtitleAccent
                          ? const Color(0xFF2E7CF6)
                          : const Color(0xFF636366),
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
