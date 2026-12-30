import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/l10n/app_strings.dart';
import 'package:livebridge/screens/redesign/now_brief_heading.dart';

void main() {
  group('F83 heading keyword gradient', () {
    test('every topic uses the REA native blue gradient', () {
      for (final NowBriefHeadingKind kind in NowBriefHeadingKind.values) {
        expect(nowBriefHeadingGradientColors(kind, dark: false), const <Color>[
          Color(0xFF3E85FB),
          Color(0xFF60B4FD),
        ]);
        expect(nowBriefHeadingGradientColors(kind, dark: true), const <Color>[
          Color(0xFF86C1C2),
          Color(0xFFB4DABB),
        ]);
      }
    });

    testWidgets('keyword span carries a shader, neighbours stay plain', (
      WidgetTester tester,
    ) async {
      await tester.pumpWidget(
        const MaterialApp(
          home: Scaffold(
            body: SizedBox(
              width: 220,
              child: NowBriefGradientHeading(
                prefix: 'Đây là tổng kết về ',
                topic: 'thiết bị của bạn',
                suffix: '.',
                kind: NowBriefHeadingKind.devices,
                dark: true,
                style: TextStyle(fontSize: 21, color: Colors.white),
              ),
            ),
          ),
        ),
      );
      final RichText rich = tester.widget<RichText>(find.byType(RichText));
      final TextSpan root = rich.text as TextSpan;
      final List<TextSpan> spans = root.children!.cast<TextSpan>();
      expect(spans[0].style?.foreground?.shader, isNull);
      expect(spans[1].text, 'thiết bị của bạn');
      expect(spans[1].style?.foreground?.shader, isNotNull);
      expect(spans[1].style?.color, isNull);
      expect(spans[2].style?.foreground?.shader, isNull);
      expect(tester.takeException(), isNull);
    });

    test('every narrative heading colours only its keyword phrase', () {
      // F88 span audit (Cường): coloured spans are exact
      // keyword phrases like 'Điểm năng lượng' and
      // 'Thiết bị của bạn' (possessive included); the
      // rest of every line stays plain settled.
      final Map<String, List<List<String>>> expected =
          <String, List<List<String>>>{
            'vi': <List<String>>[
              <String>['', 'Điểm năng lượng', ' hôm nay của bạn như sau.'],
              <String>['Đây là tổng kết về ', 'thiết bị của bạn', '.'],
              <String>['Bạn đã đặt ', 'chuông báo buổi sáng', ' tiếp theo.'],
              <String>['Đây là tổng kết ', 'sức khỏe của bạn', '.'],
            ],
            'en': <List<String>>[
              <String>['This is your ', 'energy score', ' for today.'],
              <String>['Here is a summary of ', 'your devices', '.'],
              <String>["You've set your next ", 'morning alarm', '.'],
              <String>['Here is ', 'your health', ' summary.'],
            ],
            'ru': <List<String>>[
              <String>['Это ваш ', 'показатель энергии', ' на сегодня.'],
              <String>['Вот сводка о ', 'ваших устройствах', '.'],
              <String>['Вы настроили следующий ', 'утренний будильник', '.'],
              <String>['Ваша сводка о ', 'здоровье', '.'],
            ],
          };
      for (final MapEntry<String, List<List<String>>> entry
          in expected.entries) {
        final AppStrings strings = AppStrings(locale: Locale(entry.key));
        final List<List<String>> actual = <List<String>>[
          <String>[
            strings.nowBriefEnergyIntroPrefix,
            strings.nowBriefEnergyIntroTopic,
            strings.nowBriefEnergyIntroSuffix,
          ],
          <String>[
            strings.nowBriefSectionIntroPrefix,
            strings.nowBriefSectionIntroTopic,
            '.',
          ],
          <String>[
            strings.nowBriefAlarmIntroPrefix,
            strings.nowBriefAlarmIntroTopic,
            strings.nowBriefAlarmIntroSuffix,
          ],
          <String>[
            strings.nowBriefHealthIntroPrefix,
            strings.nowBriefHealthIntroTopic,
            strings.nowBriefHealthIntroSuffix,
          ],
        ];
        expect(actual, entry.value, reason: entry.key);
        // Wellbeing advice: highlight is a proper,
        // unique substring, never the whole line.
        final List<List<String>> advice = <List<String>>[
          <String>[
            strings.nowBriefWellbeingAdvicePermission,
            strings.nowBriefWellbeingAdvicePermissionHighlight,
          ],
          <String>[strings.nowBriefWellbeingAdviceTopApp('Zalo'), 'Zalo'],
          <String>[
            strings.nowBriefWellbeingAdviceHigh,
            strings.nowBriefWellbeingAdviceHighHighlight,
          ],
          <String>[
            strings.nowBriefWellbeingAdviceMid,
            strings.nowBriefWellbeingAdviceMidHighlight,
          ],
          <String>[
            strings.nowBriefWellbeingAdviceLow,
            strings.nowBriefWellbeingAdviceLowHighlight,
          ],
        ];
        for (final List<String> pair in advice) {
          expect(pair[1], isNotEmpty, reason: entry.key);
          expect(pair[1].length, lessThan(pair[0].length));
          expect(pair[0].indexOf(pair[1]), greaterThanOrEqualTo(0));
          expect(
            pair[0].indexOf(pair[1], pair[0].indexOf(pair[1]) + 1),
            -1,
            reason: 'highlight must occur once: ${pair[0]}',
          );
        }
      }
    });

    test('sweep is plain first, then colours left-to-right (F88)', () {
      expect(nowBriefHeadingSweepPlainMs, 800);
      expect(nowBriefHeadingSweepMs, 800);
      // Plain settled colour through the flow phase:
      // boundary still at the keyword's left edge.
      expect(nowBriefHeadingSweepStops(0)[1], 0);
      expect(nowBriefHeadingSweepStops(800)[1], 0);
      // Mid-sweep boundary halfway across the keyword.
      expect(nowBriefHeadingSweepStops(1200)[1], 0.5);
      // Settled gradient after flow + fade.
      expect(nowBriefHeadingSweepStops(1600)[1], 1);
      expect(nowBriefHeadingSweepStops(5000)[1], 1);
    });

    testWidgets('pending stays plain, animate sweeps, settled final', (
      WidgetTester tester,
    ) async {
      final ValueNotifier<NowBriefHeadingSweep> sweep =
          ValueNotifier<NowBriefHeadingSweep>(NowBriefHeadingSweep.pending);
      addTearDown(sweep.dispose);
      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: NowBriefHeadingSweepScope(
              sweep: sweep,
              child: const SizedBox(
                width: 320,
                child: NowBriefGradientHeading(
                  prefix: '',
                  topic: 'Điểm năng lượng',
                  suffix: ' hôm nay của bạn như sau.',
                  kind: NowBriefHeadingKind.energy,
                  dark: true,
                  style: TextStyle(fontSize: 21, color: Colors.white),
                ),
              ),
            ),
          ),
        ),
      );
      expect(tester.takeException(), isNull);
      sweep.value = NowBriefHeadingSweep.animate;
      await tester.pump(const Duration(milliseconds: 1200));
      expect(tester.takeException(), isNull);
      await tester.pump(const Duration(milliseconds: 600));
      expect(tester.takeException(), isNull);
    });

    testWidgets('settled scope shows final gradient, no replay', (
      WidgetTester tester,
    ) async {
      final ValueNotifier<NowBriefHeadingSweep> sweep =
          ValueNotifier<NowBriefHeadingSweep>(NowBriefHeadingSweep.settled);
      addTearDown(sweep.dispose);
      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: NowBriefHeadingSweepScope(
              sweep: sweep,
              child: const NowBriefGradientHeading(
                prefix: 'Đây là tổng kết về ',
                topic: 'thiết bị của bạn',
                suffix: '.',
                kind: NowBriefHeadingKind.devices,
                dark: true,
                style: TextStyle(fontSize: 21, color: Colors.white),
              ),
            ),
          ),
        ),
      );
      final RichText rich = tester.widget<RichText>(find.byType(RichText));
      final TextSpan root = rich.text as TextSpan;
      final List<TextSpan> spans = root.children!.cast<TextSpan>();
      expect(spans[1].style?.foreground?.shader, isNotNull);
      expect(tester.takeException(), isNull);
    });
  });
}
