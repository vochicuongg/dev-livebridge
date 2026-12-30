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

/// Feature F69: next local midnight after [now], when
/// the Energy Score card resets like the native Brief:
/// yesterday's score/delta/mascot/advice must never pose
/// as today's. Exactly at midnight returns the following
/// midnight, so the timer never fires in a tight loop.
/// DateTime normalises day overflow across month/year
/// and DST transitions.
DateTime nowBriefNextDayBoundary(DateTime now) =>
    DateTime(now.year, now.month, now.day + 1);

/// F69: an Energy Score belongs to the local date the
/// SDK stamped it with (`scoreDate`, ISO `yyyy-MM-dd`
/// from LocalDate.toString()). Anything else — missing,
/// malformed, yesterday, a future date after a clock
/// change — is not today's score.
bool nowBriefEnergyIsToday(Object? scoreDate, DateTime now) {
  if (scoreDate is! String) return false;
  final List<String> parts = scoreDate.split('-');
  if (parts.length != 3) return false;
  final int? year = int.tryParse(parts[0]);
  final int? month = int.tryParse(parts[1]);
  final int? day = int.tryParse(parts[2]);
  return year == now.year && month == now.month && day == now.day;
}

/// F69: strip a stale Energy map down to the honest
/// waiting state. A score dated today passes through
/// untouched (same instance, so merge deep-equals and
/// card-widget caches stay stable); a score from any
/// other day loses score/prevScore — and with them the
/// delta, level mascot and advice the card derives —
/// and an `ok` state becomes `waiting_today` until the
/// SDK returns today's real point. Non-score states
/// (permission, unauthorized, sdk_missing, ...) keep
/// their state; only the stale numbers go.
Map<dynamic, dynamic> nowBriefSanitizeEnergy(
  Map<dynamic, dynamic> energy,
  DateTime now,
) {
  if (energy['score'] is! num ||
      nowBriefEnergyIsToday(energy['scoreDate'], now)) {
    return energy;
  }
  final Map<dynamic, dynamic> next = <dynamic, dynamic>{...energy}
    ..remove('score')
    ..remove('prevScore');
  if (next['state'] == 'ok') next['state'] = 'waiting_today';
  return next;
}

/// F87: Energy watch cadence while Brief is open.
/// The Samsung Health Data SDK exposes readData/
/// readChanges only, no change listener, so capture
/// is bounded polling: 5s while today's score is
/// still missing, 30s once it is in (intraday
/// revision only), and null (no polling) for states
/// polling cannot fix. Callers must re-ask after
/// every read completes: a watch armed from a stale
/// stopped state (e.g. `unauthorized` cached before
/// the user granted access in Samsung Health) must
/// not stay dead once the fresh read lands in
/// `waiting_today`.
Duration? nowBriefEnergyWatchDelay({
  required String state,
  required bool hasTodayScore,
}) {
  const Set<String> stopped = <String>{
    'sdk_missing',
    'health_missing',
    'health_old',
  };
  if (stopped.contains(state) && !hasTodayScore) {
    return null;
  }
  const Set<String> consent = <String>{
    'permission_needed',
    'denied',
    'unauthorized',
  };
  if (consent.contains(state) && !hasTodayScore) {
    return const Duration(seconds: 30);
  }
  return hasTodayScore
      ? const Duration(seconds: 30)
      : const Duration(seconds: 5);
}

NowBriefPeriod nowBriefPeriodAt(DateTime now) {
  final int hour = now.hour;
  if (hour >= 5 && hour < 11) return NowBriefPeriod.morning;
  if (hour >= 11 && hour < 13) return NowBriefPeriod.midday;
  if (hour >= 13 && hour < 17) return NowBriefPeriod.afternoon;
  if (hour >= 17 && hour < 22) return NowBriefPeriod.evening;
  return NowBriefPeriod.night;
}

/// F88 amendment: next period boundary strictly
/// after [now] (05/11/13/17/22), mirroring
/// NowBriefPolicy.nextBoundary. Exactly on a
/// boundary returns the following one.
DateTime nowBriefNextPeriodBoundary(DateTime now) {
  for (final int hour in <int>[5, 11, 13, 17, 22]) {
    final DateTime candidate = DateTime(now.year, now.month, now.day, hour);
    if (candidate.isAfter(now)) return candidate;
  }
  return DateTime(now.year, now.month, now.day + 1, 5);
}

/// F88 amendment: period-colour crossfade length
/// while Brief stays open across a boundary
/// (16:59 -> 17:00). REA found per-period colours
/// and brief-type re-ranking but no native
/// transition animation, so this ease is a clone
/// choice. Pill/widget use the same 1.2s in
/// stepwise frames (Android cannot animate those
/// surfaces); reduced motion snaps everywhere.
const Duration nowBriefPeriodTransitionDuration = Duration(milliseconds: 1200);
