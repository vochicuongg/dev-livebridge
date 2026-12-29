import 'dart:io';

import 'package:flutter_test/flutter_test.dart';

void main() {
  group('F83 widget size constraint', () {
    // Android provider metadata only supports a
    // rectangular resize envelope, not a discrete
    // size list. Lock that envelope to the nominal
    // 2x1 minimum and 4x2 maximum (70n-30dp), with
    // target cells exactly 2x1, 2x2 and 4x2.
    const Map<String, List<String>> providers =
        <String, List<String>>{
      'now_brief_widget_2x1_info.xml': <String>['2', '1'],
      'now_brief_widget_2x2_info.xml': <String>['2', '2'],
      'now_brief_widget_4x2_info.xml': <String>['4', '2'],
    };

    providers.forEach((String file, List<String> cells) {
      test('$file stays inside 2x1..4x2', () {
        final String xml = File(
          'android/app/src/main/res/xml/$file',
        ).readAsStringSync();
        expect(xml, contains('android:minResizeWidth="110dp"'));
        expect(xml, contains('android:minResizeHeight="40dp"'));
        expect(xml, contains('android:maxResizeWidth="250dp"'));
        expect(xml, contains('android:maxResizeHeight="110dp"'));
        expect(
          xml,
          contains('android:targetCellWidth="${cells[0]}"'),
        );
        expect(
          xml,
          contains('android:targetCellHeight="${cells[1]}"'),
        );
        expect(xml, contains('android:resizeMode="horizontal|vertical"'));
        expect(xml, isNot(contains('430dp')));
      });
    });
  });
}
