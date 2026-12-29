import 'now_brief_period.dart';

/// F79 Health & Wellness insight selection.
///
/// Four groups supplied by Cường, mapped only to real
/// data: Energy wording lives in the Energy card (real
/// Samsung score); sleep/activity/hydration come from
/// Health Connect. Medication and stress lines are not
/// produced: no legitimate local source exists here,
/// so inventing a reminder or a stress state would be
/// fake health data. Thresholds below are labelled
/// clone choices, not Samsung's AI rules.
enum NowBriefHealthLineKind {
  sleepGood,
  sleepShort,
  sleepLate,
  sleepRegular,
  activityGoal,
  activityRemaining,
  activityBelowAverage,
  activitySummary,
  hydrationTip,
  stretchTip,
}

class NowBriefHealthLine {
  const NowBriefHealthLine(this.kind, {this.value = 0, this.extra = 0});

  final NowBriefHealthLineKind kind;

  /// Primary number (minutes / steps / litres x10).
  final int value;

  /// Secondary number (deep minutes / calories).
  final int extra;
}

/// Clone step goal, shown as Now Brief's own goal in
/// the UI text; Health Connect carries no step goal
/// and Samsung's goal is not readable here.
const int nowBriefHealthStepGoal = 10000;

List<NowBriefHealthLine> nowBriefHealthLines({
  required NowBriefPeriod period,
  required Map<dynamic, dynamic>? health,
  required DateTime now,
}) {
  if (health == null || health['state'] != 'ok') {
    return const <NowBriefHealthLine>[];
  }
  int? intOf(String key) {
    final Object? raw = health[key];
    return raw is num ? raw.round() : null;
  }

  final List<NowBriefHealthLine> lines = <NowBriefHealthLine>[];
  final bool morningLike =
      period == NowBriefPeriod.morning ||
      period == NowBriefPeriod.midday;
  final bool eveningLike =
      period == NowBriefPeriod.evening ||
      period == NowBriefPeriod.night;

  // Sleep: morning group. Latest completed session
  // only; regularity needs a real 3+ night median.
  final int? sleep = intOf('sleepMinutes');
  if (morningLike && sleep != null && sleep > 0) {
    final int deep = intOf('sleepDeepMinutes') ?? 0;
    final int? bedtime = intOf('sleepBedtimeAxis');
    final int? median = intOf('sleepBedtimeMedianAxis');
    if (bedtime != null && median != null && bedtime - median >= 60) {
      lines.add(
        NowBriefHealthLine(
          NowBriefHealthLineKind.sleepLate,
          value: sleep,
          extra: deep,
        ),
      );
    } else if (sleep < 6 * 60) {
      lines.add(
        NowBriefHealthLine(
          NowBriefHealthLineKind.sleepShort,
          value: sleep,
          extra: deep,
        ),
      );
    } else if (sleep >= 7 * 60) {
      lines.add(
        NowBriefHealthLine(
          NowBriefHealthLineKind.sleepGood,
          value: sleep,
          extra: deep,
        ),
      );
    } else {
      lines.add(
        NowBriefHealthLine(
          NowBriefHealthLineKind.sleepRegular,
          value: sleep,
          extra: deep,
        ),
      );
    }
  }

  // Activity: evening summary, daytime remaining.
  final int? steps = intOf('stepsToday');
  final int calories = intOf('activeCalories') ?? 0;
  if (steps != null) {
    final int? prev7 = intOf('stepsPrev7Total');
    final int average = prev7 == null ? 0 : (prev7 / 7).round();
    if (steps >= nowBriefHealthStepGoal) {
      lines.add(
        NowBriefHealthLine(
          NowBriefHealthLineKind.activityGoal,
          value: steps,
          extra: calories,
        ),
      );
    } else if (eveningLike && average > 0 && steps < average * 0.7) {
      lines.add(
        NowBriefHealthLine(
          NowBriefHealthLineKind.activityBelowAverage,
          value: steps,
          extra: calories,
        ),
      );
    } else if (!morningLike) {
      lines.add(
        NowBriefHealthLine(
          NowBriefHealthLineKind.activityRemaining,
          value: nowBriefHealthStepGoal - steps,
          extra: steps,
        ),
      );
    } else {
      lines.add(
        NowBriefHealthLine(
          NowBriefHealthLineKind.activitySummary,
          value: steps,
          extra: calories,
        ),
      );
    }
  }

  // Wellness tip: hydration only from a real recorded
  // volume; otherwise a plain stretch/water reminder
  // in daytime, labelled as a tip, not a measurement.
  final Object? hydrationRaw = health['hydrationLiters'];
  final double? hydration = hydrationRaw is num
      ? hydrationRaw.toDouble()
      : null;
  if (hydration != null && now.hour >= 12 && hydration < 1.0) {
    lines.add(
      NowBriefHealthLine(
        NowBriefHealthLineKind.hydrationTip,
        value: (hydration * 10).round(),
      ),
    );
  } else if (!eveningLike) {
    lines.add(
      const NowBriefHealthLine(NowBriefHealthLineKind.stretchTip),
    );
  }
  return lines.take(3).toList(growable: false);
}
