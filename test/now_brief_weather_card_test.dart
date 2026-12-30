import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/l10n/app_strings.dart';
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

  group('F60 UV insight is daytime daily-max only', () {
    test('hidden after sunset, shown before sunset', () {
      expect(
        nowBriefShowUvInsight(
          isDay: false,
          hasSunset: true,
          sunsetAhead: false,
        ),
        isFalse,
      );
      expect(
        nowBriefShowUvInsight(isDay: true, hasSunset: true, sunsetAhead: true),
        isTrue,
      );
      expect(
        nowBriefShowUvInsight(
          isDay: true,
          hasSunset: false,
          sunsetAhead: false,
        ),
        isTrue,
      );
    });
  });

  group('F60 sun event columns in six-slot strip', () {
    List<Map<String, Object>> hours(DateTime start, int count) =>
        <Map<String, Object>>[
          for (int i = 0; i < count; i++)
            <String, Object>{
              'time': start.add(Duration(hours: i)).toIso8601String(),
              'temperature': 20 + i,
            },
        ];

    test('reference: sunset 17:41 is sixth column', () {
      final DateTime start = DateTime(2026, 12, 29, 13);
      final List<NowBriefWeatherStripSlot> strip = nowBriefWeatherStrip(
        hourly: hours(start, 12),
        windowStart: start,
        sunrises: <DateTime>[DateTime(2026, 12, 29, 6, 12)],
        sunsets: <DateTime>[DateTime(2026, 12, 29, 17, 41)],
      );
      expect(strip, hasLength(6));
      expect(strip.map((NowBriefWeatherStripSlot s) => s.at.hour), <int>[
        13,
        14,
        15,
        16,
        17,
        17,
      ]);
      expect(strip.last.sunEvent, NowBriefSunEventKind.sunset);
      expect(strip.last.at.minute, 41);
    });

    test('sunrise inserted chronologically, last hour drops', () {
      final DateTime start = DateTime(2026, 12, 29, 4);
      final List<NowBriefWeatherStripSlot> strip = nowBriefWeatherStrip(
        hourly: hours(start, 12),
        windowStart: start,
        sunrises: <DateTime>[DateTime(2026, 12, 29, 5, 45)],
        sunsets: const <DateTime>[],
      );
      expect(strip, hasLength(6));
      expect(strip[1].at, DateTime(2026, 12, 29, 5));
      expect(strip[2].sunEvent, NowBriefSunEventKind.sunrise);
      expect(strip[3].at, DateTime(2026, 12, 29, 6));
      expect(strip.last.at, DateTime(2026, 12, 29, 8));
    });

    test('tomorrow sunrise across midnight; outside excluded', () {
      final DateTime start = DateTime(2026, 12, 29, 23);
      final List<NowBriefWeatherStripSlot> strip = nowBriefWeatherStrip(
        hourly: hours(start, 12),
        windowStart: start,
        sunrises: <DateTime>[
          DateTime(2026, 12, 29, 6, 12),
          DateTime(2026, 12, 30, 4, 50),
        ],
        sunsets: <DateTime>[DateTime(2026, 12, 30, 17, 41)],
      );
      expect(strip, hasLength(6));
      expect(strip.last.sunEvent, NowBriefSunEventKind.sunrise);
      expect(strip.last.at, DateTime(2026, 12, 30, 4, 50));
    });

    test('no event in window keeps six hourly columns', () {
      final DateTime start = DateTime(2026, 12, 29, 21);
      final List<NowBriefWeatherStripSlot> strip = nowBriefWeatherStrip(
        hourly: hours(start, 12),
        windowStart: start,
        sunrises: <DateTime>[DateTime(2026, 12, 30, 6, 12)],
        sunsets: <DateTime>[DateTime(2026, 12, 29, 17, 41)],
      );
      expect(strip, hasLength(6));
      expect(
        strip.every((NowBriefWeatherStripSlot s) => !s.isSunEvent),
        isTrue,
      );
      expect(strip.last.at, DateTime(2026, 12, 30, 2));
    });

    test('event in current hour shows even minutes after', () {
      final DateTime start = DateTime(2026, 12, 29, 17);
      final List<NowBriefWeatherStripSlot> strip = nowBriefWeatherStrip(
        hourly: hours(start, 12),
        windowStart: start,
        sunrises: const <DateTime>[],
        sunsets: <DateTime>[DateTime(2026, 12, 29, 17, 41)],
      );
      expect(strip[1].sunEvent, NowBriefSunEventKind.sunset);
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

  group('F83 per-quantity temperature calibration', () {
    test('current +1, high 0, low +1 exactly once; delta raw', () {
      expect(nowBriefCurrentTemperatureCalibrationC, 1);
      expect(nowBriefDailyHighCalibrationC, 0);
      expect(nowBriefDailyLowCalibrationC, 1);
      expect(nowBriefCalibratedCurrentTemperature(26.4), 27.4);
      expect(nowBriefDisplayCurrentDegrees(26.4), 27);
      expect(nowBriefDisplayCurrentDegrees(26.5), 28);
      expect(nowBriefDisplayCurrentDegrees(-1.5), -1);
      // F87: high bias flipped sign between Cường's
      // two 30/12 samples (34 vs Samsung 33 early,
      // raw ~33 vs Samsung 33 at 16:43), so no high
      // offset; low +1 held in both (24 -> 25).
      expect(nowBriefDisplayDailyHighDegrees(34), 34);
      expect(nowBriefDisplayDailyHighDegrees(33), 33);
      expect(nowBriefDisplayDailyLowDegrees(24), 25);
      expect(nowBriefRoundDegrees(26.4), 26);
      expect(nowBriefRoundDegrees(26.5), 27);
      expect(nowBriefRoundDegrees(26.9), 27);
      expect(nowBriefRoundDegrees(-1.4), -1);
      expect(nowBriefRoundDegrees(-1.5), -2);
      expect(nowBriefRoundDegrees(0.5), 1);
    });

    test('insight heat threshold uses calibrated high', () {
      final rows = nowBriefWeatherInsights(
        now: DateTime(2026, 12, 30, 13),
        period: NowBriefPeriod.afternoon,
        hourly: const <dynamic>[],
        weatherCode: 1,
        temperature: 30,
        high: 36,
        yesterdayHigh: 36,
      );
      expect(rows.first.kind, NowBriefWeatherInsightKind.healthHeat);
      expect(rows.first.value, 36);
    });

    test('comparison rounds the raw difference once', () {
      // +0.8 raw is a little higher; rounding each
      // high first (34 vs 34) wrongly read similar.
      expect(
        nowBriefTempComparison(34.4, 33.6),
        NowBriefTempComparison.aLittleHigher,
      );
      expect(
        nowBriefTempComparison(33.6, 34.4),
        NowBriefTempComparison.aLittleLower,
      );
      expect(
        nowBriefTempComparison(34.4, 34.0),
        NowBriefTempComparison.similar,
      );
    });
  });

  group('F66 automatic 30-minute refresh cadence', () {
    final DateTime now = DateTime(2026, 12, 30, 0, 30);
    test('no prior activity and 30-minute-old activity are due', () {
      expect(
        nowBriefWeatherRefreshDue(now: now, lastActivity: null),
        isTrue,
      );
      expect(
        nowBriefWeatherRefreshDue(
          now: now,
          lastActivity: now.subtract(const Duration(minutes: 30)),
        ),
        isTrue,
      );
      expect(
        nowBriefWeatherNextRefreshDelay(
          now: now,
          lastActivity: now.subtract(const Duration(minutes: 31)),
        ),
        Duration.zero,
      );
    });
    test('fresh activity waits only the remaining interval', () {
      expect(
        nowBriefWeatherRefreshDue(
          now: now,
          lastActivity: now.subtract(const Duration(minutes: 29)),
        ),
        isFalse,
      );
      expect(
        nowBriefWeatherNextRefreshDelay(
          now: now,
          lastActivity: now.subtract(const Duration(minutes: 12)),
        ),
        const Duration(minutes: 18),
      );
    });
  });

  group('F62 tap-to-grant loading phases', () {
    test('busy phases lock repeat taps', () {
      expect(
        nowBriefWeatherTapBusy(NowBriefWeatherTapPhase.permission),
        isTrue,
      );
      expect(
        nowBriefWeatherTapBusy(NowBriefWeatherTapPhase.locating),
        isTrue,
      );
      expect(nowBriefWeatherTapBusy(NowBriefWeatherTapPhase.idle), isFalse);
      expect(
        nowBriefWeatherTapBusy(NowBriefWeatherTapPhase.denied),
        isFalse,
      );
      expect(nowBriefWeatherTapBusy(NowBriefWeatherTapPhase.error), isFalse);
    });

    test('permission result walks to locating or honest denial', () {
      expect(
        nowBriefWeatherPhaseAfterPermission(<dynamic, dynamic>{
          'permissionGranted': true,
        }),
        NowBriefWeatherTapPhase.locating,
      );
      expect(
        nowBriefWeatherPhaseAfterPermission(<dynamic, dynamic>{
          'permissionGranted': false,
          'permanentDenied': true,
        }),
        NowBriefWeatherTapPhase.permanentDenied,
      );
      expect(
        nowBriefWeatherPhaseAfterPermission(<dynamic, dynamic>{
          'permissionGranted': false,
          'permanentDenied': false,
        }),
        NowBriefWeatherTapPhase.denied,
      );
      expect(
        nowBriefWeatherPhaseAfterPermission(null),
        NowBriefWeatherTapPhase.error,
      );
    });

    test('refresh ends idle only on a real temperature', () {
      expect(
        nowBriefWeatherPhaseAfterRefresh(<dynamic, dynamic>{
          'temperature': 31.0,
        }),
        NowBriefWeatherTapPhase.idle,
      );
      expect(
        nowBriefWeatherPhaseAfterRefresh(<dynamic, dynamic>{
          'temperature': null,
        }),
        NowBriefWeatherTapPhase.error,
      );
      expect(
        nowBriefWeatherPhaseAfterRefresh(null),
        NowBriefWeatherTapPhase.error,
      );
    });
  });

  group('F67 sun insight is the next solar event', () {
    final List<DateTime> sunrises = <DateTime>[
      DateTime(2026, 12, 30, 6, 12),
      DateTime(2026, 12, 31, 6, 13),
    ];
    final List<DateTime> sunsets = <DateTime>[
      DateTime(2026, 12, 30, 17, 40),
      DateTime(2026, 12, 31, 17, 41),
    ];

    test('00:53 names sunrise, not today sunset', () {
      final NowBriefWeatherStripSlot? next = nowBriefNextSunEvent(
        now: DateTime(2026, 12, 30, 0, 53),
        sunrises: sunrises,
        sunsets: sunsets,
      );
      expect(next?.sunEvent, NowBriefSunEventKind.sunrise);
      expect(next?.at, DateTime(2026, 12, 30, 6, 12));
    });

    test('daytime names sunset; after sunset tomorrow sunrise', () {
      expect(
        nowBriefNextSunEvent(
          now: DateTime(2026, 12, 30, 10),
          sunrises: sunrises,
          sunsets: sunsets,
        )?.sunEvent,
        NowBriefSunEventKind.sunset,
      );
      final NowBriefWeatherStripSlot? night = nowBriefNextSunEvent(
        now: DateTime(2026, 12, 30, 21),
        sunrises: sunrises,
        sunsets: sunsets,
      );
      expect(night?.sunEvent, NowBriefSunEventKind.sunrise);
      expect(night?.at, DateTime(2026, 12, 31, 6, 13));
    });

    test('no future event is null, never invented', () {
      expect(
        nowBriefNextSunEvent(
          now: DateTime(2027),
          sunrises: sunrises,
          sunsets: sunsets,
        ),
        isNull,
      );
    });
  });

  group('F78 weather insight groups', () {
    Map<String, Object> hour(
      DateTime at, {
      int code = 0,
      double precip = 0,
      double prob = 0,
    }) => <String, Object>{
      'time': at.toIso8601String(),
      'weatherCode': code,
      'precipitation': precip,
      'precipitationProbability': prob,
    };

    test('rain start wins, temperature second, solar displaced', () {
      final DateTime now = DateTime(2026, 12, 30, 13, 30);
      final rows = nowBriefWeatherInsights(
        now: now,
        period: NowBriefPeriod.afternoon,
        hourly: <dynamic>[
          hour(DateTime(2026, 12, 30, 13)),
          hour(DateTime(2026, 12, 30, 14)),
          hour(DateTime(2026, 12, 30, 15), code: 61, precip: 1.2, prob: 90),
          hour(DateTime(2026, 12, 30, 16), code: 61, precip: 1, prob: 90),
        ],
        weatherCode: 2,
        temperature: 31,
        high: 33.9,
        yesterdayHigh: 30,
        nextSun: NowBriefWeatherStripSlot.sun(
          DateTime(2026, 12, 30, 17, 40),
          NowBriefSunEventKind.sunset,
        ),
      );
      expect(rows, hasLength(2));
      expect(rows.first.kind, NowBriefWeatherInsightKind.rainStart);
      expect(rows.first.at, DateTime(2026, 12, 30, 15));
      expect(rows.first.umbrella, isTrue);
      expect(rows.last.kind, NowBriefWeatherInsightKind.temperatureToday);
    });

    test('raining now names stop time; possible evening rain', () {
      final rows = nowBriefWeatherInsights(
        now: DateTime(2026, 12, 30, 14, 20),
        period: NowBriefPeriod.afternoon,
        hourly: <dynamic>[
          hour(DateTime(2026, 12, 30, 14), code: 61, precip: 2, prob: 100),
          hour(DateTime(2026, 12, 30, 15), code: 61, precip: 1, prob: 90),
          hour(DateTime(2026, 12, 30, 16)),
        ],
        weatherCode: 61,
      );
      expect(rows.first.kind, NowBriefWeatherInsightKind.rainStop);
      expect(rows.first.at, DateTime(2026, 12, 30, 16));

      final possible = nowBriefWeatherInsights(
        now: DateTime(2026, 12, 30, 15),
        period: NowBriefPeriod.afternoon,
        hourly: <dynamic>[
          hour(DateTime(2026, 12, 30, 18), code: 2, prob: 45),
        ],
        weatherCode: 2,
      );
      expect(possible.first.kind, NowBriefWeatherInsightKind.rainPossible);
      expect(possible.first.evening, isTrue);
    });

    test('health only over threshold; evening tomorrow temperature', () {
      final rows = nowBriefWeatherInsights(
        now: DateTime(2026, 12, 30, 19),
        period: NowBriefPeriod.evening,
        hourly: const <dynamic>[],
        weatherCode: 1,
        temperature: 29,
        high: 34,
        yesterdayHigh: 34,
        tomorrowHigh: 31,
        usAqi: 132,
        humidity: 90,
      );
      expect(rows.first.kind, NowBriefWeatherInsightKind.healthAqi);
      expect(rows.last.kind, NowBriefWeatherInsightKind.temperatureTomorrow);
      expect(rows.last.comparison, NowBriefTempComparison.lower);

      final calm = nowBriefWeatherInsights(
        now: DateTime(2026, 12, 30, 10),
        period: NowBriefPeriod.morning,
        hourly: const <dynamic>[],
        weatherCode: 0,
        temperature: 27,
        usAqi: 80,
        humidity: 70,
        windSpeed: 12,
        uvIndex: 5,
        showUv: true,
      );
      expect(calm.single.kind, NowBriefWeatherInsightKind.generalSunny);
    });

    test('night brief: no stale heat/humidity/general rows', () {
      // Cường 03:36 saw Environment & health +
      // Temperatures: overnight humidity >=85% crowded
      // out sunrise. Night keeps AQI/wind warnings,
      // tomorrow temperature and the solar row.
      final rows = nowBriefWeatherInsights(
        now: DateTime(2026, 12, 30, 3, 36),
        period: NowBriefPeriod.night,
        hourly: const <dynamic>[],
        weatherCode: 0,
        temperature: 26,
        high: 36,
        yesterdayHigh: 35,
        tomorrowHigh: 37,
        humidity: 92,
        apparentTemperature: 39,
        nextSun: NowBriefWeatherStripSlot.sun(
          DateTime(2026, 12, 30, 6, 10),
          NowBriefSunEventKind.sunrise,
        ),
      );
      expect(rows.map((r) => r.kind), <NowBriefWeatherInsightKind>[
        NowBriefWeatherInsightKind.temperatureTomorrow,
        NowBriefWeatherInsightKind.solar,
      ]);

      final possible = nowBriefWeatherInsights(
        now: DateTime(2026, 12, 30, 23),
        period: NowBriefPeriod.night,
        hourly: <dynamic>[
          hour(DateTime(2026, 12, 31, 2), code: 2, prob: 45),
        ],
        weatherCode: 2,
      );
      expect(possible.first.genericPossible, isTrue);
      expect(possible.first.evening, isFalse);
    });

    test('F81 native short insight wording vi/en/ru', () {
      final AppStrings en = AppStrings(locale: const Locale('en'));
      final AppStrings vi = AppStrings(locale: const Locale('vi'));
      final AppStrings ru = AppStrings(locale: const Locale('ru'));
      expect(en.nowBriefStormTitle, 'Storms Coming');
      expect(en.nowBriefStormPossible, 'Storms possible today');
      expect(en.nowBriefProtectSkinTitle, 'Protect your Skin');
      expect(en.nowBriefHealthUv(11), 'Extreme UV today');
      expect(en.nowBriefTodayTemperature, "Today's temperature");
      expect(
        en.nowBriefTempTodaySimilar,
        'Same temperature expected today',
      );
      for (final AppStrings strings in <AppStrings>[en, vi, ru]) {
        final List<String> lines = <String>[
          strings.nowBriefRainTitle,
          strings.nowBriefStormTitle,
          strings.nowBriefRainStartAt('15:00'),
          strings.nowBriefStormPossible,
          strings.nowBriefAirQualityTitle,
          strings.nowBriefHealthAqi,
          strings.nowBriefProtectSkinTitle,
          strings.nowBriefHealthUv(8),
          strings.nowBriefHeatTitle,
          strings.nowBriefHealthHeat,
          strings.nowBriefWindTitle,
          strings.nowBriefHealthWind,
          strings.nowBriefHumidityTitle,
          strings.nowBriefHealthHumidity,
          strings.nowBriefTodayTemperature,
          strings.nowBriefTempTodaySimilar,
          strings.nowBriefTomorrowTemperature,
          strings.nowBriefTempTomorrowHigher,
          strings.nowBriefSunnyTitle,
          strings.nowBriefGeneralSunny,
          strings.nowBriefCloudyTitle,
          strings.nowBriefGeneralCloudy,
          strings.nowBriefOutdoorsTitle,
          strings.nowBriefGeneralIdeal,
        ];
        expect(lines.every((String line) => line.length <= 42), isTrue);
        expect(lines.any((String line) => line.contains('.')), isFalse);
      }
      final rows = nowBriefWeatherInsights(
        now: DateTime(2026, 12, 30, 13),
        period: NowBriefPeriod.afternoon,
        hourly: <dynamic>[
          hour(DateTime(2026, 12, 30, 15), code: 95, precip: 2, prob: 90),
          hour(DateTime(2026, 12, 30, 16), code: 95, precip: 2, prob: 90),
        ],
        weatherCode: 2,
      );
      expect(rows.first.storm, isTrue);
    });

    test('raining now with no dry hour keeps runtime storm flag', () {
      // Regression: this branch built a const insight with a
      // runtime storm expression and failed to compile.
      final rows = nowBriefWeatherInsights(
        now: DateTime(2026, 12, 30, 13),
        period: NowBriefPeriod.afternoon,
        hourly: <dynamic>[
          hour(DateTime(2026, 12, 30, 13), code: 95, precip: 2, prob: 90),
          hour(DateTime(2026, 12, 30, 14), code: 95, precip: 2, prob: 90),
        ],
        weatherCode: 95,
      );
      expect(rows.first.kind, NowBriefWeatherInsightKind.rainScattered);
      expect(rows.first.storm, isTrue);
      expect(rows.first.umbrella, isTrue);
    });

    test('solar retained with temperature when no warning', () {
      final rows = nowBriefWeatherInsights(
        now: DateTime(2026, 12, 30, 10),
        period: NowBriefPeriod.morning,
        hourly: const <dynamic>[],
        weatherCode: 2,
        temperature: 28,
        high: 33,
        yesterdayHigh: 33,
        nextSun: NowBriefWeatherStripSlot.sun(
          DateTime(2026, 12, 30, 17, 40),
          NowBriefSunEventKind.sunset,
        ),
      );
      expect(rows.map((r) => r.kind), <NowBriefWeatherInsightKind>[
        NowBriefWeatherInsightKind.temperatureToday,
        NowBriefWeatherInsightKind.solar,
      ]);
    });
  });
}
