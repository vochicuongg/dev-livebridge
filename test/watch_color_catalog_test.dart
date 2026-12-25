import 'package:flutter_test/flutter_test.dart';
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

  test('strap colours Bora Purple and Orange are included', () {
    final List<String> names = watchColorCatalog
        .expand((WatchCatalogLine line) => line.colors)
        .map((WatchCatalogColor color) => color.name)
        .toList();
    expect(names, contains('Bora Purple'));
    expect(names, contains('Titanium Orange'));
  });

  test('default blue is separate from catalog colours', () {
    final Set<int> argbs = watchColorCatalog
        .expand((WatchCatalogLine line) => line.colors)
        .map((WatchCatalogColor color) => color.colorArgb)
        .toSet();
    expect(argbs, isNot(contains(watchDefaultBlueArgb)));
  });
}
