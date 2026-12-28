/// Feature F1: Now Brief period, mirroring NowBriefPolicy.kt.
enum NowBriefPeriod { morning, day, evening, night }

/// Feature F2: how the Brief page was opened. Only a capsule
/// tap consumes the period; the settings preview must not, or
/// checking the page would eat the pill before it is seen.
enum NowBriefEntry { preview, capsule }

bool nowBriefShouldConsume(NowBriefEntry entry) =>
    entry == NowBriefEntry.capsule;

NowBriefPeriod nowBriefPeriodAt(DateTime now) {
  final int hour = now.hour;
  if (hour >= 5 && hour < 11) return NowBriefPeriod.morning;
  if (hour >= 11 && hour < 17) return NowBriefPeriod.day;
  if (hour >= 17 && hour < 22) return NowBriefPeriod.evening;
  return NowBriefPeriod.night;
}
