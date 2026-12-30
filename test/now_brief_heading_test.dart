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
      // F93: spans are split at real line breaks, so
      // assert on the joined text and shader roles:
      // keyword segments carry the gradient shader,
      // the plain neighbours never do.
      expect(
        spans.map((TextSpan e) => e.text).join(),
        'Đây là tổng kết về thiết bị của bạn.',
      );
      expect(
        spans.where((TextSpan e) => e.style?.foreground?.shader != null),
        isNotEmpty,
      );
      expect(spans.first.style?.foreground?.shader, isNull);
      expect(spans.last.text, '.');
      expect(spans.last.style?.foreground?.shader, isNull);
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
      expect(
        spans.map((TextSpan e) => e.text).join(),
        'Đây là tổng kết về thiết bị của bạn.',
      );
      expect(
        spans.where((TextSpan e) => e.style?.foreground?.shader != null),
        isNotEmpty,
      );
      expect(tester.takeException(), isNull);
    });
  });

  test('sweep runs line 1 first, then drops to line 2 (F93)', () {
    // Two equal lines: halfway through the sweep
    // window line 1 is done, line 2 untouched.
    const List<double> equal = <double>[200, 200];
    expect(
      nowBriefHeadingLineProgress(
        elapsedMs: 800,
        lineWidths: equal,
        lineIndex: 0,
      ),
      0,
    );
    expect(
      nowBriefHeadingLineProgress(
        elapsedMs: 1200,
        lineWidths: equal,
        lineIndex: 0,
      ),
      1,
    );
    expect(
      nowBriefHeadingLineProgress(
        elapsedMs: 1200,
        lineWidths: equal,
        lineIndex: 1,
      ),
      0,
    );
    expect(
      nowBriefHeadingLineProgress(
        elapsedMs: 1400,
        lineWidths: equal,
        lineIndex: 1,
      ),
      0.5,
    );
    expect(
      nowBriefHeadingLineProgress(
        elapsedMs: 1600,
        lineWidths: equal,
        lineIndex: 1,
      ),
      1,
    );
    // Width-weighted: a 300px line 1 and 100px
    // line 2 — at 75% of the sweep the boundary
    // has travelled 300px, exactly finishing
    // line 1; line 2 starts only after that.
    const List<double> weighted = <double>[300, 100];
    expect(
      nowBriefHeadingLineProgress(
        elapsedMs: 1400,
        lineWidths: weighted,
        lineIndex: 0,
      ),
      1,
    );
    expect(
      nowBriefHeadingLineProgress(
        elapsedMs: 1400,
        lineWidths: weighted,
        lineIndex: 1,
      ),
      0,
    );
    // Three lines stay strictly sequential.
    const List<double> three = <double>[100, 100, 100];
    final double mid = nowBriefHeadingLineProgress(
      elapsedMs: 1200,
      lineWidths: three,
      lineIndex: 1,
    );
    expect(mid, greaterThan(0));
    expect(mid, lessThan(1));
    expect(
      nowBriefHeadingLineProgress(
        elapsedMs: 1200,
        lineWidths: three,
        lineIndex: 2,
      ),
      0,
    );
  });

  testWidgets('two-line heading: line 2 keyword waits for the sweep (F93)', (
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
              width: 170,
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
      ),
    );
    List<TextSpan> spans() {
      final RichText rich = tester.widget<RichText>(find.byType(RichText));
      return (rich.text as TextSpan).children!.cast<TextSpan>();
    }

    // Narrow width wraps to multiple lines, split
    // into per-line segments, text unchanged.
    expect(spans().length, greaterThan(3));
    expect(
      spans().map((TextSpan e) => e.text).join(),
      'Đây là tổng kết về thiết bị của bạn.',
    );
    // Pending: fully plain, no shader anywhere.
    expect(
      spans().every((TextSpan e) => e.style?.foreground?.shader == null),
      isTrue,
    );
    sweep.value = NowBriefHeadingSweep.animate;
    await tester.pump();
    // Just into the sweep (plain hold 800ms):
    // boundary is still on line 1, so the last
    // line's segments carry no shader yet.
    await tester.pump(const Duration(milliseconds: 900));
    expect(spans().last.style?.foreground?.shader, isNull);
    expect(
      spans()
          .skip(spans().length - 2)
          .every((TextSpan e) => e.style?.foreground?.shader == null),
      isTrue,
    );
    // Sweep completes: keyword segments gradient,
    // trailing plain segment stays plain.
    await tester.pump(const Duration(milliseconds: 900));
    expect(
      spans().where((TextSpan e) => e.style?.foreground?.shader != null),
      isNotEmpty,
    );
    expect(spans().last.style?.foreground?.shader, isNull);
    expect(tester.takeException(), isNull);
  });

  testWidgets('line split follows width, font scale and language (F93)', (
    WidgetTester tester,
  ) async {
    Future<List<TextSpan>> pumpHeading({
      required double width,
      required double scale,
      required String prefix,
      required String topic,
      required String suffix,
    }) async {
      await tester.pumpWidget(
        MaterialApp(
          home: MediaQuery(
            data: MediaQueryData(textScaler: TextScaler.linear(scale)),
            child: Scaffold(
              body: SizedBox(
                width: width,
                child: NowBriefGradientHeading(
                  prefix: prefix,
                  topic: topic,
                  suffix: suffix,
                  kind: NowBriefHeadingKind.health,
                  dark: false,
                  style: const TextStyle(fontSize: 21, color: Colors.black),
                ),
              ),
            ),
          ),
        ),
      );
      final RichText rich = tester.widget<RichText>(find.byType(RichText));
      return (rich.text as TextSpan).children!.cast<TextSpan>();
    }

    final List<TextSpan> wide = await pumpHeading(
      width: 340,
      scale: 1,
      prefix: 'Đây là tổng kết ',
      topic: 'sức khỏe của bạn',
      suffix: '.',
    );
    final List<TextSpan> narrowLarge = await pumpHeading(
      width: 160,
      scale: 1.6,
      prefix: 'Đây là tổng kết ',
      topic: 'sức khỏe của bạn',
      suffix: '.',
    );
    expect(
      wide.map((TextSpan e) => e.text).join(),
      'Đây là tổng kết sức khỏe của bạn.',
    );
    expect(
      narrowLarge.map((TextSpan e) => e.text).join(),
      'Đây là tổng kết sức khỏe của bạn.',
    );
    // Narrower + larger font wraps more, so more
    // per-line segments; settled keyword shader
    // present in both.
    expect(narrowLarge.length, greaterThan(wide.length));
    for (final List<TextSpan> spans in <List<TextSpan>>[wide, narrowLarge]) {
      expect(
        spans.where((TextSpan e) => e.style?.foreground?.shader != null),
        isNotEmpty,
      );
    }
    // Every app language wraps and joins cleanly
    // at a narrow width with enlarged text.
    for (final String code in <String>['vi', 'en', 'ru']) {
      final AppStrings strings = AppStrings(locale: Locale(code));
      final List<TextSpan> spans = await pumpHeading(
        width: 150,
        scale: 1.3,
        prefix: strings.nowBriefHealthIntroPrefix,
        topic: strings.nowBriefHealthIntroTopic,
        suffix: strings.nowBriefHealthIntroSuffix,
      );
      expect(
        spans.map((TextSpan e) => e.text).join(),
        strings.nowBriefHealthIntroPrefix +
            strings.nowBriefHealthIntroTopic +
            strings.nowBriefHealthIntroSuffix,
        reason: code,
      );
      expect(tester.takeException(), isNull, reason: code);
    }
  });
}
