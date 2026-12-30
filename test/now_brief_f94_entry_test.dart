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
    test('guard area expands, layout size does not', () {
      final String title = read(
        'lib/screens/redesign/now_brief_title_motion.dart',
      );
      final String screen = read(
        'lib/screens/redesign/now_brief_screen.dart',
      );
      expect(title, contains('_TitleGlyphGuard'));
      expect(title, contains('guardBottom = 9 * guardScale'));
      expect(
        title,
        contains('child.size.height - _guardTop - _guardBottom'),
      );
      expect(
        title,
        contains(
          'context.paintChild(child, offset - Offset(0, _guardTop))',
        ),
      );
      // Native title size/weight/line height unchanged.
      expect(screen, contains('fontSize: 34'));
      expect(screen, contains('height: 1.18'));
    });
  });

  group('F96 title feet and settled colour', () {
    test('guard paint bounds expand past layout size', () {
      final String title = read(
        'lib/screens/redesign/now_brief_title_motion.dart',
      );
      final String screen = read(
        'lib/screens/redesign/now_brief_screen.dart',
      );
      expect(title, contains('Rect get paintBounds'));
      expect(title, contains('-_guardTop'));
      expect(title, contains('size.height + _guardBottom'));
      expect(title, contains('guardTop = 6 * guardScale'));
      // Header crossfade stack must not hard-clip
      // stacked tone marks above the column.
      expect(screen, contains('clipBehavior: Clip.none'));
    });

    test('settled title is plain exact target colour', () {
      final String title = read(
        'lib/screens/redesign/now_brief_title_motion.dart',
      );
      final String screen = read(
        'lib/screens/redesign/now_brief_screen.dart',
      );
      // F99: no ShaderMask anywhere in the Title
      // paint path. Settled and animating glyphs use
      // the same direct text paint; only the
      // foreground paint changes. Settled colour is
      // headerPrimary (0xFF010102 light /
      // 0xFFFCFCFF dark).
      expect(title, isNot(contains('ShaderMask(')));
      expect(title, contains('copyWith(foreground: foreground)'));
      expect(screen, contains('color: headerPrimary'));
    });

    test('guard paints through paintChild, never direct', () {
      final String title = read(
        'lib/screens/redesign/now_brief_title_motion.dart',
      );
      // F99 root cause (standing-still gradient):
      // direct child.paint bypassed
      // _paintWithContext, _needsPaint was never
      // cleared, and later markNeedsPaint calls were
      // swallowed before reaching the reveal
      // boundary. Pixel proof lives in
      // now_brief_title_motion_test.dart.
      expect(title, contains('context.paintChild(child,'));
      expect(title, isNot(contains('child?.paint(context')));
    });
  });

  group('F97 title gradient moves and fades', () {
    test('no wall-clock snap watchdog remains', () {
      final String screen = read(
        'lib/screens/redesign/now_brief_title_motion.dart',
      );
      // F96 root cause: watchdog on wall-clock time
      // snapped a muted-ticker static gradient
      // straight to settled white. F97 replaces it
      // with defer/pause/resume plus a smooth manual
      // drive; the snap deadline must not return.
      expect(screen, isNot(contains('_settleWatchdog')));
      expect(
        screen,
        isNot(
          contains(
            'nowBriefTitleFlowMs + nowBriefTitleFadeMs + 50',
          ),
        ),
      );
      expect(screen, contains('_progressWatchdog'));
      expect(screen, contains('_startManualDrive'));
      expect(screen, contains('nowBriefTitleManualValue'));
      expect(screen, contains('_syncVisibilityPause'));
      // F98: valuesOf is absent from Cường's Flutter
      // (Windows compile error); of() returns the
      // enabled bool and registers the dependency.
      expect(screen, contains('TickerMode.of(context)'));
      expect(
        screen,
        isNot(contains('TickerMode.valuesOf')),
      );
      // Glyph guard from F96 is untouched.
      expect(screen, contains('Rect get paintBounds'));
      expect(screen, contains('guardBottom = 9 * guardScale'));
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
