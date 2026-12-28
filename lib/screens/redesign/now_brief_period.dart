/// Feature F1: Now Brief period, mirroring NowBriefPolicy.kt.
enum NowBriefPeriod { morning, day, evening, night }

NowBriefPeriod nowBriefPeriodAt(DateTime now) {
  final int hour = now.hour;
  if (hour >= 5 && hour < 11) return NowBriefPeriod.morning;
  if (hour >= 11 && hour < 17) return NowBriefPeriod.day;
  if (hour >= 17 && hour < 22) return NowBriefPeriod.evening;
  return NowBriefPeriod.night;
}
