import 'dart:io';

import 'package:flutter_test/flutter_test.dart';

void main() {
  group('F83/F86 widget size constraint', () {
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

    test('2x1 capsule is capped, not match_parent', () {
      final String xml = File(
        'android/app/src/main/res/layout/'
        'now_brief_widget_2x1.xml',
      ).readAsStringSync();
      // F86: a physical 3x1/4x1 span must leave the
      // extra cells transparent. Background and content
      // live inside a start-anchored 148dp capsule
      // (160dp with the root inset), never stretched
      // across the allocated span.
      expect(xml, contains('now_brief_widget_capsule'));
      expect(xml, contains('android:layout_width="148dp"'));
      expect(
        xml,
        contains('android:layout_gravity="start|center_vertical"'),
      );
      expect(
        xml.indexOf('now_brief_widget_capsule'),
        lessThan(xml.indexOf('now_brief_widget_bg')),
      );
      final String kotlin = File(
        'android/app/src/main/kotlin/com/appsfolder/'
        'livebridge/liveupdate/NowBriefWidget.kt',
      ).readAsStringSync();
      expect(kotlin, contains('fun capsuleWidthDp'));
      expect(kotlin, contains('setViewLayoutWidth'));
      expect(kotlin, contains('R.id.now_brief_widget_capsule'));
    });

    test('no invented wide pill; OUT/IN on content change', () {
      // F88 exact REA: WidgetLayoutEnum is only
      // SMALL/MEDIUM/LARGE and the shape enum has no
      // capsule, so no clock/greeting pill layout may
      // exist. The proven automatic transformation is
      // previous OUT + current IN on a real content /
      // background change, NONE when unchanged.
      expect(
        File(
          'android/app/src/main/res/layout/'
          'now_brief_widget_wide_pill.xml',
        ).existsSync(),
        isFalse,
      );
      final String kotlin = File(
        'android/app/src/main/kotlin/com/appsfolder/'
        'livebridge/liveupdate/NowBriefWidget.kt',
      ).readAsStringSync();
      expect(kotlin, isNot(contains('wide_pill')));
      expect(kotlin, isNot(contains('pillGreeting')));
      expect(kotlin, contains('shouldAnimateContent'));
      expect(kotlin, contains('postWithContentTransition'));
      expect(kotlin, contains('now_brief_widget_shape_rounded'));
    });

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
