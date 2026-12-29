import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/screens/redesign/now_brief_heading.dart';

void main() {
  group('F83 heading keyword gradient', () {
    test('every topic uses the REA native blue gradient', () {
      for (final NowBriefHeadingKind kind in NowBriefHeadingKind.values) {
        expect(
          nowBriefHeadingGradientColors(kind, dark: false),
          const <Color>[Color(0xFF3E85FB), Color(0xFF60B4FD)],
        );
        expect(
          nowBriefHeadingGradientColors(kind, dark: true),
          const <Color>[Color(0xFF86C1C2), Color(0xFFB4DABB)],
        );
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
                topic: 'thiết bị',
                suffix: ' của bạn.',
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
      expect(spans[0].style?.foreground, isNull);
      expect(spans[1].text, 'thiết bị');
      expect(spans[1].style?.foreground?.shader, isNotNull);
      expect(spans[1].style?.color, isNull);
      expect(spans[2].style?.foreground, isNull);
      expect(tester.takeException(), isNull);
    });
  });
}
