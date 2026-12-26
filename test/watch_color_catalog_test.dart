import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/widgets/notification_color_picker.dart';
import 'package:livebridge/widgets/watch_color_catalog_picker.dart';

void main() {
  test('catalog covers all 18 Galaxy Watch lines', () {
    expect(watchColorCatalog, hasLength(18));
    expect(watchColorCatalog.first.line, 'Galaxy Watch');
    expect(watchColorCatalog.last.line, 'Galaxy Watch Ultra2');
    for (final WatchCatalogLine line in watchColorCatalog) {
      expect(line.colors, isNotEmpty, reason: line.line);
      expect(line.line, isNot(contains(RegExp(r'\(20\d\d\)'))));
    }
  });

  test('default strap colours are included', () {
    final List<String> names = watchColorCatalog
        .expand((WatchCatalogLine line) => line.colors)
        .map((WatchCatalogColor color) => color.name)
        .toList();
    expect(names, contains('40mm · Vỏ Silver · Dây Bora Purple'));
    expect(names, contains('Vỏ Titanium Gray · Dây Orange'));
    expect(names, contains('Vỏ Silver · Dây Blue'));
    expect(names, contains('44mm · Vỏ Silver · Dây Olive'));
  });

  test('default blue is separate from catalog colours', () {
    final Set<int> argbs = watchColorCatalog
        .expand((WatchCatalogLine line) => line.colors)
        .map((WatchCatalogColor color) => color.colorArgb)
        .toSet();
    expect(argbs, isNot(contains(watchDefaultBlueArgb)));
  });

  // Round 589: user feedback - the "Màu thiết bị" preview
  // was the default blue, identical to "Xanh mặc định",
  // while the real colour was simply not detected yet.
  testWidgets(
    'unknown device colour previews neutral, never blue',
    (WidgetTester tester) async {
      await tester.pumpWidget(
        const MaterialApp(
          home: Scaffold(
            body: WatchColorCatalogPickerSheet(
              currentColorArgb: 0xFF8C78C4,
              deviceColorArgb: null,
              isUserChoice: true,
            ),
          ),
        ),
      );
      final List<NotificationColorSwatch> swatches = tester
          .widgetList<NotificationColorSwatch>(
            find.byType(NotificationColorSwatch),
          )
          .toList();
      expect(swatches.first.colorArgb, watchUnknownDeviceColorArgb);
      expect(
        swatches.first.colorArgb,
        isNot(watchDefaultBlueArgb),
      );
      expect(
        find.textContaining('app sẽ tự'),
        findsOneWidget,
      );
    },
  );

  testWidgets(
    'detected device colour previews real colour under custom',
    (WidgetTester tester) async {
      await tester.pumpWidget(
        const MaterialApp(
          home: Scaffold(
            body: WatchColorCatalogPickerSheet(
              currentColorArgb: 0xFF8C78C4,
              deviceColorArgb: 0xFF383D42,
              isUserChoice: true,
            ),
          ),
        ),
      );
      final List<NotificationColorSwatch> swatches = tester
          .widgetList<NotificationColorSwatch>(
            find.byType(NotificationColorSwatch),
          )
          .toList();
      expect(swatches.first.colorArgb, 0xFF383D42);
      expect(
        find.text('Tự nhận diện màu dây mặc định thật'),
        findsOneWidget,
      );
    },
  );

  test('Watch FE Silver variant is its blue default band', () {
    final WatchCatalogLine fe = watchColorCatalog.firstWhere(
      (WatchCatalogLine line) => line.line == 'Galaxy Watch FE',
    );
    expect(
      fe.colors.map((WatchCatalogColor c) => c.name),
      containsAll(<String>[
        'Vỏ Black · Dây Black',
        'Vỏ Pink Gold · Dây Pink Gold',
        'Vỏ Silver · Dây Blue',
      ]),
    );
  });

  // Round 590: preview becomes the real detected colour
  // in place while the sheet stays open.
  testWidgets(
    'preview recolours when automatic detection lands',
    (WidgetTester tester) async {
      int calls = 0;
      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: WatchColorCatalogPickerSheet(
              currentColorArgb: 0xFF8C78C4,
              deviceColorArgb: null,
              isUserChoice: true,
              refreshDeviceColorArgb: () async {
                calls++;
                return calls >= 3 ? 0xFF383D42 : null;
              },
            ),
          ),
        ),
      );
      expect(find.textContaining('Đang tự nhận diện'), findsOneWidget);
      await tester.pump(const Duration(seconds: 3));
      await tester.pump();
      final List<NotificationColorSwatch> swatches = tester
          .widgetList<NotificationColorSwatch>(
            find.byType(NotificationColorSwatch),
          )
          .toList();
      expect(swatches.first.colorArgb, 0xFF383D42);
      expect(find.text('Tự nhận diện màu dây mặc định thật'), findsOneWidget);
    },
  );

  // Round 591: swatches follow the manufacturer's
  // default in-box strap across all 18 lines.
  // Round 592: labels say case and strap explicitly.
  test('mismatched variants preview default strap colour', () {
    WatchCatalogColor chip(String line, String name) =>
        watchColorCatalog
            .firstWhere((WatchCatalogLine l) => l.line == line)
            .colors
            .firstWhere((WatchCatalogColor c) => c.name == name);
    expect(chip('Galaxy Watch', '46mm · Vỏ Silver · Dây Black').colorArgb,
        0xFF383D42);
    expect(chip('Galaxy Watch3', 'Vỏ Mystic Silver · Dây Black').colorArgb,
        0xFF383D42);
    expect(
        chip('Galaxy Watch5', '40mm · Vỏ Silver · Dây Bora Purple')
            .colorArgb,
        0xFF8C78C4);
    expect(chip('Galaxy Watch6', '40mm · Vỏ Gold · Dây Cream').colorArgb,
        0xFFD6BE96);
    expect(
        chip('Galaxy Watch Ultra (bản đầu)',
                'Vỏ Titanium Gray · Dây Orange')
            .colorArgb,
        0xFFE86F28);
    expect(chip('Galaxy Watch8', 'Vỏ Silver · Dây White').colorArgb,
        0xFF9FAAB5);
    expect(
        chip('Galaxy Watch9', '44mm · Vỏ Silver · Dây Olive').colorArgb,
        0xFF7E914D);
    expect(
        chip('Galaxy Watch Ultra2', 'Vỏ Titanium Gray · Dây Black')
            .colorArgb,
        0xFF383D42);
  });

  // Round 592 owner feedback: demo shortened chips to the
  // strap name, so case colours vanished and look-alikes
  // collided. Lock the explicit labelling.
  test('every chip names case and strap, no duplicates per line', () {
    for (final WatchCatalogLine line in watchColorCatalog) {
      final List<String> names =
          line.colors.map((WatchCatalogColor c) => c.name).toList();
      expect(names.toSet(), hasLength(names.length), reason: line.line);
      for (final String name in names) {
        expect(name, contains('Vỏ '), reason: '${line.line}: $name');
        expect(name, contains(' · Dây '), reason: '${line.line}: $name');
      }
    }
    final List<String> lineNames =
        watchColorCatalog.map((WatchCatalogLine l) => l.line).toList();
    expect(lineNames.toSet(), hasLength(18));
    expect(lineNames, contains('Galaxy Watch Ultra (bản đầu)'));
    expect(lineNames, contains('Galaxy Watch Ultra (bản nâng cấp)'));
  });

  test('Titanium Silver case present in both Ultra generations', () {
    for (final String lineName in <String>[
      'Galaxy Watch Ultra (bản đầu)',
      'Galaxy Watch Ultra (bản nâng cấp)',
      'Galaxy Watch Ultra2',
    ]) {
      final WatchCatalogLine line = watchColorCatalog
          .firstWhere((WatchCatalogLine l) => l.line == lineName);
      expect(
        line.colors.map((WatchCatalogColor c) => c.name),
        contains(startsWith('Vỏ Titanium Silver · Dây ')),
        reason: lineName,
      );
    }
  });

  test('Active2 separates aluminium and stainless, Watch4 Silver by size',
      () {
    final WatchCatalogLine active2 = watchColorCatalog
        .firstWhere((WatchCatalogLine l) => l.line == 'Galaxy Watch Active2');
    final List<String> a2 =
        active2.colors.map((WatchCatalogColor c) => c.name).toList();
    expect(a2, contains('Nhôm · Vỏ Cloud Silver · Dây Cloud Silver'));
    expect(a2, contains('Nhôm 40mm · Vỏ Rose Gold · Dây Phantom Violet'));
    expect(a2, contains('Thép · Vỏ Silver · Dây Black'));
    expect(a2, contains('Thép · Vỏ Black · Dây Black'));
    final WatchCatalogLine watch4 = watchColorCatalog
        .firstWhere((WatchCatalogLine l) => l.line == 'Galaxy Watch4');
    final List<String> w4 =
        watch4.colors.map((WatchCatalogColor c) => c.name).toList();
    expect(w4, contains('44mm · Vỏ Silver · Dây Silver'));
    expect(w4, contains('40mm · Vỏ Silver · Dây White'));
  });
}
