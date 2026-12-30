import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/screens/redesign/now_brief_period.dart';

void main() {
  test('period boundaries match the native policy', () {
    DateTime at(int hour, [int minute = 0]) =>
        DateTime(2026, 12, 29, hour, minute);

    expect(nowBriefPeriodAt(at(4, 59)), NowBriefPeriod.night);
    expect(nowBriefPeriodAt(at(5)), NowBriefPeriod.morning);
    expect(nowBriefPeriodAt(at(10, 59)), NowBriefPeriod.morning);
    expect(nowBriefPeriodAt(at(11)), NowBriefPeriod.midday);
    expect(nowBriefPeriodAt(at(12, 59)), NowBriefPeriod.midday);
    expect(nowBriefPeriodAt(at(13)), NowBriefPeriod.afternoon);
    expect(nowBriefPeriodAt(at(16, 11)), NowBriefPeriod.afternoon);
    expect(nowBriefPeriodAt(at(16, 59)), NowBriefPeriod.afternoon);
    expect(nowBriefPeriodAt(at(17)), NowBriefPeriod.evening);
    expect(nowBriefPeriodAt(at(21, 59)), NowBriefPeriod.evening);
    expect(nowBriefPeriodAt(at(22)), NowBriefPeriod.night);
  });

  test('next hour boundary for the hourly weather refresh', () {
    expect(
      nowBriefNextHourBoundary(DateTime(2026, 12, 29, 5, 4, 30)),
      DateTime(2026, 12, 29, 6),
    );
    // Exactly on the hour waits for the following hour.
    expect(
      nowBriefNextHourBoundary(DateTime(2026, 12, 29, 6)),
      DateTime(2026, 12, 29, 7),
    );
    expect(
      nowBriefNextHourBoundary(DateTime(2026, 12, 29, 23, 59)),
      DateTime(2026, 12, 30),
    );
  });

  test('next day boundary for the Energy reset', () {
    expect(
      nowBriefNextDayBoundary(DateTime(2026, 12, 29, 23, 59, 30)),
      DateTime(2026, 12, 30),
    );
    // Exactly at midnight waits for the following one.
    expect(
      nowBriefNextDayBoundary(DateTime(2026, 12, 30)),
      DateTime(2026, 12, 31),
    );
    // Month/year overflow normalises.
    expect(
      nowBriefNextDayBoundary(DateTime(2026, 12, 31, 12)),
      DateTime(2027),
    );
  });

  test('Energy score is only today on its stamped date', () {
    final DateTime now = DateTime(2026, 12, 30, 0, 1);
    expect(nowBriefEnergyIsToday('2026-12-30', now), isTrue);
    expect(nowBriefEnergyIsToday('2026-12-29', now), isFalse);
    expect(nowBriefEnergyIsToday('2026-12-31', now), isFalse);
    expect(nowBriefEnergyIsToday(null, now), isFalse);
    expect(nowBriefEnergyIsToday('30/12/2026', now), isFalse);
    expect(nowBriefEnergyIsToday(20261230, now), isFalse);
  });

  test('stale Energy resets to waiting, today passes through', () {
    final DateTime now = DateTime(2026, 12, 30, 0, 1);
    final Map<dynamic, dynamic> yesterday = <dynamic, dynamic>{
      'state': 'ok',
      'score': 64,
      'prevScore': 59,
      'scoreDate': '2026-12-29',
      'fetchedAt': 123,
    };
    final Map<dynamic, dynamic> reset = nowBriefSanitizeEnergy(
      yesterday,
      now,
    );
    expect(reset['state'], 'waiting_today');
    expect(reset.containsKey('score'), isFalse);
    expect(reset.containsKey('prevScore'), isFalse);
    expect(reset['fetchedAt'], 123);

    final Map<dynamic, dynamic> today = <dynamic, dynamic>{
      'state': 'ok',
      'score': 70,
      'prevScore': 64,
      'scoreDate': '2026-12-30',
    };
    expect(identical(nowBriefSanitizeEnergy(today, now), today), isTrue);

    // Non-score states keep their reason; only the
    // stale numbers are stripped.
    final Map<dynamic, dynamic> denied = <dynamic, dynamic>{
      'state': 'denied',
      'score': 64,
      'scoreDate': '2026-12-29',
    };
    final Map<dynamic, dynamic> cleanDenied = nowBriefSanitizeEnergy(
      denied,
      now,
    );
    expect(cleanDenied['state'], 'denied');
    expect(cleanDenied.containsKey('score'), isFalse);

    // No score at all: untouched instance.
    final Map<dynamic, dynamic> waiting = <dynamic, dynamic>{
      'state': 'waiting_today',
    };
    expect(
      identical(nowBriefSanitizeEnergy(waiting, now), waiting),
      isTrue,
    );
  });

  test('Energy watch polls waiting, slows on score, stops dead', () {
    // F87: Health just published -> waiting states poll
    // at 5s; a stale stopped state must not poll, but
    // the caller re-asks after each read so a fresh
    // waiting_today re-arms it.
    expect(
      nowBriefEnergyWatchDelay(
        state: 'waiting_today',
        hasTodayScore: false,
      ),
      const Duration(seconds: 5),
    );
    expect(
      nowBriefEnergyWatchDelay(state: 'no_data', hasTodayScore: false),
      const Duration(seconds: 5),
    );
    expect(
      nowBriefEnergyWatchDelay(state: 'error', hasTodayScore: false),
      const Duration(seconds: 5),
    );
    expect(
      nowBriefEnergyWatchDelay(state: '', hasTodayScore: false),
      const Duration(seconds: 5),
    );
    expect(
      nowBriefEnergyWatchDelay(state: 'ok', hasTodayScore: true),
      const Duration(seconds: 30),
    );
    // F90: consent states poll slowly (no dialog; the
    // Kotlin re-ask gate suppresses the prompt) so
    // fixing Developer Mode/consent in Samsung Health
    // recovers while Brief stays open.
    for (final String consent in <String>[
      'permission_needed',
      'denied',
      'unauthorized',
    ]) {
      expect(
        nowBriefEnergyWatchDelay(
          state: consent,
          hasTodayScore: false,
        ),
        const Duration(seconds: 30),
        reason: consent,
      );
    }
    for (final String stopped in <String>[
      'sdk_missing',
      'health_missing',
      'health_old',
    ]) {
      expect(
        nowBriefEnergyWatchDelay(
          state: stopped,
          hasTodayScore: false,
        ),
        isNull,
        reason: stopped,
      );
    }
  });

  test('next period boundary for the colour crossfade', () {
    expect(
      nowBriefNextPeriodBoundary(DateTime(2026, 12, 30, 16, 59)),
      DateTime(2026, 12, 30, 17),
    );
    expect(
      nowBriefNextPeriodBoundary(DateTime(2026, 12, 30, 17)),
      DateTime(2026, 12, 30, 22),
    );
    expect(
      nowBriefNextPeriodBoundary(DateTime(2026, 12, 30, 23, 30)),
      DateTime(2026, 12, 31, 5),
    );
    expect(
      nowBriefNextPeriodBoundary(DateTime(2026, 12, 30, 4, 59)),
      DateTime(2026, 12, 30, 5),
    );
    expect(nowBriefPeriodTransitionDuration,
        const Duration(milliseconds: 1200));
  });

  test('only a capsule tap consumes the period', () {
    expect(nowBriefShouldConsume(NowBriefEntry.capsule), isTrue);
    expect(nowBriefShouldConsume(NowBriefEntry.preview), isFalse);
  });
}
