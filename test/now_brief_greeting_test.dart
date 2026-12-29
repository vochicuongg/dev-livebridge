import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/screens/redesign/now_brief_greeting.dart';

void main() {
  // 2026-12-29 is a Tuesday; 2026-12-26 a Saturday.
  DateTime tue(int hour) => DateTime(2026, 12, 29, hour);
  DateTime sat(int hour) => DateTime(2026, 12, 26, hour);

  test('TimeType buckets follow native endTime hours', () {
    expect(nowBriefTimeTypeAt(tue(3)), NowBriefTimeType.lateNight);
    expect(nowBriefTimeTypeAt(tue(4)), NowBriefTimeType.dawn);
    expect(nowBriefTimeTypeAt(tue(6)), NowBriefTimeType.earlyMorning);
    expect(nowBriefTimeTypeAt(tue(9)), NowBriefTimeType.lateMorning);
    expect(nowBriefTimeTypeAt(tue(12)), NowBriefTimeType.earlyAfternoon);
    expect(nowBriefTimeTypeAt(tue(15)), NowBriefTimeType.lateAfternoon);
    expect(nowBriefTimeTypeAt(tue(18)), NowBriefTimeType.evening);
    expect(nowBriefTimeTypeAt(tue(22)), NowBriefTimeType.night);
  });

  test('weekend counts LateNight to the ending day', () {
    expect(nowBriefIsWeekend(sat(10)), isTrue);
    expect(nowBriefIsWeekend(sat(2)), isFalse);
    expect(nowBriefIsWeekend(DateTime(2026, 12, 28, 2)), isTrue);
    expect(nowBriefIsWeekend(tue(10)), isFalse);
  });

  test('weather type from WMO code and temperature', () {
    expect(nowBriefWeatherType(code: -1, temperature: 30), isNull);
    expect(
      nowBriefWeatherType(code: 0, temperature: 30),
      NowBriefWeatherType.sunny,
    );
    expect(
      nowBriefWeatherType(code: 3, temperature: 30),
      NowBriefWeatherType.cloudy,
    );
    expect(
      nowBriefWeatherType(code: 45, temperature: 30),
      NowBriefWeatherType.fog,
    );
    expect(
      nowBriefWeatherType(code: 61, temperature: 30),
      NowBriefWeatherType.rain,
    );
    expect(
      nowBriefWeatherType(code: 80, temperature: 30),
      NowBriefWeatherType.shower,
    );
    expect(
      nowBriefWeatherType(code: 95, temperature: 30),
      NowBriefWeatherType.thunder,
    );
    expect(
      nowBriefWeatherType(code: 71, temperature: 0),
      NowBriefWeatherType.snow,
    );
    expect(
      nowBriefWeatherType(code: 0, temperature: 36),
      NowBriefWeatherType.hot,
    );
    expect(
      nowBriefWeatherType(code: 0, temperature: 8),
      NowBriefWeatherType.cold,
    );
  });

  test('title/subtitle are proven pool strings per language', () {
    final String viTitle = nowBriefGreetingTitle(
      now: tue(20),
      language: 'vi',
      weather: null,
    );
    expect(
      viTitle,
      isIn(<String>[
        'Trời đã tối',
        'Tóm tắt buổi tối',
        'Điểm tin buổi tối',
        'Trời tối rồi',
      ]),
    );
    final String enSub = nowBriefGreetingSubtitle(
      now: tue(7),
      language: 'en',
      weather: NowBriefWeatherType.rain,
    );
    expect(enSub, isNotEmpty);
    expect(enSub.contains('%'), isFalse);
    final String weekendTitle = nowBriefGreetingTitle(
      now: sat(10),
      language: 'en',
      weather: null,
    );
    expect(weekendTitle, isIn(<String>["It's the weekend", 'Weekend time']));
  });
}
