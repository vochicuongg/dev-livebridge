import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/screens/redesign/now_brief_period.dart';
import 'package:livebridge/screens/redesign/now_brief_weather_card.dart';

void main() {
  group('F56 weather background by brief period only', () {
    test('day periods blue, evening/night purple', () {
      expect(nowBriefWeatherBlueBackground(NowBriefPeriod.morning), isTrue);
      expect(nowBriefWeatherBlueBackground(NowBriefPeriod.afternoon), isTrue);
      expect(nowBriefWeatherBlueBackground(NowBriefPeriod.evening), isFalse);
      expect(nowBriefWeatherBlueBackground(NowBriefPeriod.night), isFalse);
    });
  });

  group('F56 today vs yesterday comparison', () {
    test('thresholds', () {
      expect(nowBriefTempComparison(34, 30), NowBriefTempComparison.higher);
      expect(
        nowBriefTempComparison(34, 33),
        NowBriefTempComparison.aLittleHigher,
      );
      expect(nowBriefTempComparison(34, 34), NowBriefTempComparison.similar);
      expect(
        nowBriefTempComparison(32, 34),
        NowBriefTempComparison.aLittleLower,
      );
      expect(nowBriefTempComparison(30, 34), NowBriefTempComparison.lower);
    });
  });
}
