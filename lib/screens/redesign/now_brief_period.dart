/// Feature F1: Now Brief period, mirroring NowBriefPolicy.kt.
enum NowBriefPeriod { morning, midday, afternoon, evening, night }

/// Feature F2: how the Brief page was opened. Only a capsule
/// tap consumes the period; the settings preview must not, or
/// checking the page would eat the pill before it is seen.
enum NowBriefEntry { preview, capsule }

bool nowBriefShouldConsume(NowBriefEntry entry) =>
    entry == NowBriefEntry.capsule;

/// Feature F18: next whole-hour boundary after [now], the
/// moment the open Brief page refreshes its weather card.
/// Exactly on the hour still returns the following hour, so
/// the timer never fires in a tight loop.
DateTime nowBriefNextHourBoundary(DateTime now) =>
    DateTime(now.year, now.month, now.day, now.hour + 1);

NowBriefPeriod nowBriefPeriodAt(DateTime now) {
  final int hour = now.hour;
  if (hour >= 5 && hour < 11) return NowBriefPeriod.morning;
  if (hour >= 11 && hour < 13) return NowBriefPeriod.midday;
  if (hour >= 13 && hour < 17) return NowBriefPeriod.afternoon;
  if (hour >= 17 && hour < 22) return NowBriefPeriod.evening;
  return NowBriefPeriod.night;
}
