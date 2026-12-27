import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/screens/redesign/buds_home_screen.dart';
import 'package:livebridge/screens/redesign/buds_part_icon.dart';

void main() {
  test('ETA compact format mirrors native rounding', () {
    expect(budsEtaCompact(150, charging: false), '≈ 2h 30p');
    // Round 348: discharge floors to 5 min.
    expect(budsEtaCompact(276, charging: false), '≈ 4h 35p');
    expect(budsEtaCompact(33, charging: true), '≈ 35p');
    expect(budsEtaCompact(1080, charging: false), '≈ 18h');
    expect(budsEtaCompact(87, charging: true), '≈ 1h 25p');
    expect(budsEtaCompact(3, charging: false), '≈ 5p');
    expect(budsEtaCompact(65, charging: true), '≈ 1h 5p');
  });

  test('near-full discharge stays below full-charge ETA', () {
    // Buds3 off spec-only: 98/99/100% = 353/356/360 min.
    expect(budsEtaCompact(353, charging: false), '≈ 5h 50p');
    expect(budsEtaCompact(356, charging: false), '≈ 5h 55p');
    expect(budsEtaCompact(360, charging: false), '≈ 6h');
    // Buds3 ANC spec-only: 98/99/100% = 294/297/300 min.
    expect(budsEtaCompact(294, charging: false), '≈ 4h 50p');
    expect(budsEtaCompact(297, charging: false), '≈ 4h 55p');
    expect(budsEtaCompact(300, charging: false), '≈ 5h');
  });

  test('battery bar is blue charging and white otherwise', () {
    expect(budsBatteryBarColor(true).toARGB32(), 0xFF2E7CF6);
    expect(budsBatteryBarColor(false).toARGB32(), 0xFFFFFFFF);
    // Round 645: tube fills red at ≤20% not charging;
    // charging keeps blue, 21% stays white.
    expect(budsBatteryBarColor(false, 20).toARGB32(), 0xFFE53935);
    expect(budsBatteryBarColor(false, 21).toARGB32(), 0xFFFFFFFF);
    expect(budsBatteryBarColor(true, 20).toARGB32(), 0xFF2E7CF6);
    // Round 356: brighter neutral-grey track on the black
    // Galaxy Buds card, distinct from both fills.
    expect(budsBatteryBarTrackColor.toARGB32(), 0xFF7A828F);
  });

  test('learning label is two short lines', () {
    expect(budsEtaLearningText(0), 'Đang học cách sử dụng pin\nNgày 0/7');
    expect(budsEtaLearningText(3), 'Đang học cách sử dụng pin\nNgày 3/7');
    expect(budsEtaLearningText(9), 'Đang học cách sử dụng pin\nNgày 7/7');
  });

  testWidgets('learning status stays centred in its own column',
      (WidgetTester tester) async {
    // Round 352 device screenshot: the one-line learning
    // label ran across all three columns and touched the
    // neighbouring text. Three 120dp columns must each
    // contain their own centred three-line block.
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: SizedBox(
            width: 360,
            child: Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                for (final String status in <String>[
                  'Đang đeo',
                  'Đang sạc',
                  'Đã kết nối',
                ])
                  Expanded(
                    child: budsBatteryStatusBlock(
                      '$status\n${budsEtaLearningText(1)}',
                      learning: true,
                    ),
                  ),
              ],
            ),
          ),
        ),
      ),
    );
    expect(tester.takeException(), isNull);
    final Finder texts = find.byType(Text);
    expect(texts, findsNWidgets(3));
    for (int i = 0; i < 3; i++) {
      final Rect rect = tester.getRect(texts.at(i));
      expect(rect.width, lessThanOrEqualTo(114));
      expect(rect.center.dx, closeTo(60 + 120.0 * i, 1));
      expect(rect.height, lessThanOrEqualTo(42));
    }
  });

  testWidgets('charging bolt keeps text fallback without Samsung icon',
      (WidgetTester tester) async {
    // Round 357: the bolt is never redrawn. With no native
    // Samsung drawable answering (test channel), the same
    // digit-height slot keeps the current white text bolt and no
    // Material bolt icon appears.
    await tester.pumpWidget(
      const MaterialApp(
        home: Scaffold(body: Center(child: BudsChargingBoltIcon())),
      ),
    );
    await tester.pump();
    expect(find.text('⚡︎'), findsOneWidget);
    expect(find.byIcon(Icons.bolt), findsNothing);
    expect(tester.getSize(find.byType(BudsChargingBoltIcon)),
        const Size(12, 13));
  });
}
