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

  test('only a capsule tap consumes the period', () {
    expect(nowBriefShouldConsume(NowBriefEntry.capsule), isTrue);
    expect(nowBriefShouldConsume(NowBriefEntry.preview), isFalse);
  });
}
