import 'dart:io';

import 'package:flutter_test/flutter_test.dart';

String read(String path) => File(path).readAsStringSync();

void main() {
  group('F94 external destination first frame', () {
    test('cold destination is the initial route', () {
      final String activity = read(
        'android/app/src/main/kotlin/com/appsfolder/'
        'livebridge/MainActivity.kt',
      );
      expect(activity, contains('override fun getInitialRoute()'));
      expect(activity, contains('"/now-brief"'));
      expect(activity, contains('"/galaxy-buds"'));
      // F95: FlutterActivity.getInitialRoute() is
      // nullable in Kotlin; the non-destination
      // fallback must be non-null home, not String?.
      expect(
        activity,
        contains('super.getInitialRoute() ?: "/"'),
      );
      final String main = read('lib/main.dart');
      expect(main, contains('onGenerateInitialRoutes'));
      expect(main, contains('_initialRoute(initialRoute)'));
      // Home stays underneath for back, never on top.
      expect(
        main.indexOf("_initialRoute('/')"),
        lessThan(main.indexOf('_initialRoute(initialRoute)')),
      );
      expect(main, isNot(contains('home: const HomeRedesignScreen()')));
    });

    test('warm destination has no transition over home', () {
      final String main = read('lib/main.dart');
      expect(main, contains('transitionDuration: Duration.zero'));
      expect(main, contains('navigator.removeRoute(route)'));
      expect(main, isNot(contains('navigator.popUntil')));
      final String activity = read(
        'android/app/src/main/kotlin/com/appsfolder/'
        'livebridge/MainActivity.kt',
      );
      expect(activity, contains('showDestinationCover()'));
      expect(activity, contains('"destinationFrameReady"'));
      for (final String path in <String>[
        'android/app/src/main/kotlin/com/appsfolder/'
            'livebridge/liveupdate/NowBriefCapsule.kt',
        'android/app/src/main/kotlin/com/appsfolder/'
            'livebridge/liveupdate/NowBriefWidget.kt',
        'android/app/src/main/kotlin/com/appsfolder/'
            'livebridge/liveupdate/LiveUpdateNotifier.kt',
      ]) {
        expect(read(path), contains('FLAG_ACTIVITY_NO_ANIMATION'));
      }
    });
  });

  group('F94 title glyph guard', () {
    test('mask bounds expand, layout size does not', () {
      final String screen = read(
        'lib/screens/redesign/now_brief_screen.dart',
      );
      expect(screen, contains('_TitleGlyphGuard'));
      expect(screen, contains('guardBottom = 7 * guardScale'));
      expect(
        screen,
        contains('child.size.height - _guardTop - _guardBottom'),
      );
      expect(screen, contains('offset - Offset(0, _guardTop)'));
      // Native title size/weight/line height unchanged.
      expect(screen, contains('fontSize: 34'));
      expect(screen, contains('height: 1.18'));
    });
  });

  group('F94 energy diagnostic', () {
    test('exact outcome is persisted and shown', () {
      final String energy = read(
        'android/app/src/main/kotlin/com/appsfolder/'
        'livebridge/liveupdate/NowBriefEnergy.kt',
      );
      expect(energy, contains('KEY_DIAGNOSTIC'));
      expect(energy, contains('NowBrief energy diag'));
      expect(energy, contains('latestLocalDate='));
      expect(energy, contains('today.plusDays(1)'));
      final String screen = read(
        'lib/screens/redesign/now_brief_screen.dart',
      );
      expect(screen, contains("energy?['diagnostic']"));
    });
  });
}
