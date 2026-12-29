import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/screens/redesign/now_brief_health_insights.dart';
import 'package:livebridge/screens/redesign/now_brief_period.dart';

void main() {
  final DateTime morning = DateTime(2026, 12, 30, 8);
  final DateTime evening = DateTime(2026, 12, 30, 20);

  test('no permission or no data produces no lines', () {
    expect(
      nowBriefHealthLines(
        period: NowBriefPeriod.morning,
        health: <dynamic, dynamic>{'state': 'permission_needed'},
        now: morning,
      ),
      isEmpty,
    );
    expect(
      nowBriefHealthLines(
        period: NowBriefPeriod.morning,
        health: null,
        now: morning,
      ),
      isEmpty,
    );
  });

  test('good sleep with deep stage, morning activity summary', () {
    final List<NowBriefHealthLine> lines = nowBriefHealthLines(
      period: NowBriefPeriod.morning,
      health: <dynamic, dynamic>{
        'state': 'ok',
        'sleepMinutes': 450,
        'sleepDeepMinutes': 80,
        'stepsToday': 1200,
        'activeCalories': 60,
      },
      now: morning,
    );
    expect(lines.first.kind, NowBriefHealthLineKind.sleepGood);
    expect(lines.first.extra, 80);
    expect(lines[1].kind, NowBriefHealthLineKind.activitySummary);
  });

  test('late bedtime beats duration, short sleep flagged', () {
    final List<NowBriefHealthLine> late = nowBriefHealthLines(
      period: NowBriefPeriod.morning,
      health: <dynamic, dynamic>{
        'state': 'ok',
        'sleepMinutes': 430,
        'sleepBedtimeAxis': 25 * 60,
        'sleepBedtimeMedianAxis': 23 * 60 + 30,
      },
      now: morning,
    );
    expect(late.first.kind, NowBriefHealthLineKind.sleepLate);
    final List<NowBriefHealthLine> short = nowBriefHealthLines(
      period: NowBriefPeriod.morning,
      health: <dynamic, dynamic>{'state': 'ok', 'sleepMinutes': 300},
      now: morning,
    );
    expect(short.first.kind, NowBriefHealthLineKind.sleepShort);
  });

  test('evening goal, remaining and below-average activity', () {
    NowBriefHealthLine first(Map<dynamic, dynamic> h) =>
        nowBriefHealthLines(
          period: NowBriefPeriod.evening,
          health: h,
          now: evening,
        ).first;
    expect(
      first(<dynamic, dynamic>{'state': 'ok', 'stepsToday': 10500}).kind,
      NowBriefHealthLineKind.activityGoal,
    );
    final NowBriefHealthLine remaining = first(<dynamic, dynamic>{
      'state': 'ok',
      'stepsToday': 8000,
      'stepsPrev7Total': 56000,
    });
    expect(remaining.kind, NowBriefHealthLineKind.activityRemaining);
    expect(remaining.value, 2000);
    expect(
      first(<dynamic, dynamic>{
        'state': 'ok',
        'stepsToday': 3000,
        'stepsPrev7Total': 70000,
      }).kind,
      NowBriefHealthLineKind.activityBelowAverage,
    );
  });

  test('hydration tip only from recorded low volume', () {
    final List<NowBriefHealthLine> lines = nowBriefHealthLines(
      period: NowBriefPeriod.afternoon,
      health: <dynamic, dynamic>{
        'state': 'ok',
        'stepsToday': 5000,
        'hydrationLiters': 0.4,
      },
      now: DateTime(2026, 12, 30, 15),
    );
    expect(lines.last.kind, NowBriefHealthLineKind.hydrationTip);
    expect(lines.last.value, 4);
  });
}
