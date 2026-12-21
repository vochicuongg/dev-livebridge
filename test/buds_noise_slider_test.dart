import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/screens/redesign/buds_home_screen.dart';

void main() {
  const MethodChannel channel = MethodChannel('livebridge/platform');
  const EventChannel events = EventChannel('livebridge/buds_events');
  final TestWidgetsFlutterBinding binding =
      TestWidgetsFlutterBinding.ensureInitialized();
  final List<String> writes = <String>[];
  final List<Completer<Map<String, Object?>>> replies =
      <Completer<Map<String, Object?>>>[];

  Map<String, Object?> state({
    String noiseMode = 'OFF',
    bool accepted = false,
  }) {
    return <String, Object?>{
      'connected': true,
      'deviceName': 'Buds3 của Chí Cường',
      'model': 'UNKNOWN',
      'modelName': 'Galaxy Buds3',
      'batteryLeft': 99,
      'batteryRight': 99,
      'batteryCase': 90,
      'chargingLeft': false,
      'chargingRight': false,
      'chargingCase': false,
      'connectedLeft': true,
      'connectedRight': true,
      'connectedCase': true,
      'wearingLeft': true,
      'wearingRight': true,
      'sessionConnected': true,
      'reportsCaseBattery': true,
      'noiseMode': noiseMode,
      'noiseModes': <String>['ANC', 'OFF'],
      'noiseTapAccepted': accepted,
      'features': <String>['NOISE_CONTROL'],
    };
  }

  setUp(() {
    writes.clear();
    replies.clear();
    binding.defaultBinaryMessenger.setMockMethodCallHandler(channel, (
      MethodCall call,
    ) async {
      switch (call.method) {
        case 'getBudsHomeState':
          return state();
        case 'setBudsNoiseMode':
          writes.add((call.arguments as Map)['mode'] as String);
          final Completer<Map<String, Object?>> reply =
              Completer<Map<String, Object?>>();
          replies.add(reply);
          return reply.future;
        default:
          return null;
      }
    });
    binding.defaultBinaryMessenger.setMockStreamHandler(
      events,
      MockStreamHandler.inline(
        onListen: (Object? arguments, MockStreamHandlerEventSink sink) {},
      ),
    );
  });

  tearDown(() {
    binding.defaultBinaryMessenger.setMockMethodCallHandler(channel, null);
    binding.defaultBinaryMessenger.setMockStreamHandler(events, null);
  });

  // Visible blue train head width (0 once it has faded
  // into the station), via the head car's key.
  double blueTrackWidth(WidgetTester tester) {
    final Finder head = find.byKey(
      const ValueKey<String>('buds-noise-train-head'),
    );
    if (head.evaluate().isEmpty) return 0;
    final Finder opacity = find.ancestor(
      of: head.first,
      matching: find.byType(AnimatedOpacity),
    );
    final double alpha = opacity.evaluate().isEmpty
        ? 1
        : tester.widget<AnimatedOpacity>(opacity.first).opacity;
    return tester.getSize(head.first).width * alpha;
  }

  double trainHeadCenterX(WidgetTester tester) {
    final Finder head = find.byKey(
      const ValueKey<String>('buds-noise-train-head'),
    );
    return tester.getCenter(head.first).dx;
  }

  // Blue endpoint buttons currently rendered (circle
  // decoration in the selected blue).
  int blueButtonCount(WidgetTester tester) {
    return find
        .byWidgetPredicate((Widget widget) {
          if (widget is! AnimatedContainer) return false;
          final Decoration? decoration = widget.decoration;
          return decoration is BoxDecoration &&
              decoration.shape == BoxShape.circle &&
              decoration.color == const Color(0xFF387AFF);
        })
        .evaluate()
        .length;
  }

  // Round 329: Round 327 fixed span for every mode count
  // (no per-count auto spacing), edge inset 38dp, matching
  // the Now Bar bitmap geometry.
  test('noise slider fixed span every mode count', () {
    expect(budsNoiseSliderCenters(332, 2), <double>[38, 294]);
    expect(budsNoiseSliderCenters(332, 3), <double>[38, 166, 294]);
    final List<double> homeFour = budsNoiseSliderCenters(332, 4);
    expect(homeFour.first, 38);
    expect(homeFour.last, 294);
    expect(homeFour[1] - homeFour[0], closeTo(85.333, 0.001));
    expect(budsNoiseSliderCenters(330, 2), <double>[38, 292]);
    expect(budsNoiseSliderCenters(330, 3), <double>[38, 165, 292]);
    for (int count = 2; count <= 4; count++) {
      final List<double> centers = budsNoiseSliderCenters(330, count);
      expect((centers.first + centers.last) / 2, 165);
    }
  });

  // Round 374: train head front at headX, tail cars
  // behind it in both directions, clipped to the track.
  test('noise train head and tail both directions', () {
    final List<BudsNoiseTrainSegment> right = budsNoiseTrainSegments(
      headX: 200,
      direction: 1,
      trackLeft: 38,
      trackRight: 294,
    );
    expect(right.length, 4);
    expect(right.first.left + right.first.width, 200);
    expect(right.first.opacity, 1);
    expect(right[1].left + right[1].width, lessThan(right.first.left));
    expect(right.last.opacity, lessThan(right[1].opacity));

    final List<BudsNoiseTrainSegment> left = budsNoiseTrainSegments(
      headX: 100,
      direction: -1,
      trackLeft: 38,
      trackRight: 294,
    );
    expect(left.length, 4);
    expect(left.first.left, 100);
    expect(left[1].left, greaterThan(left.first.left + left.first.width));

    // Departing the left stop, tail cars clip away.
    expect(
      budsNoiseTrainSegments(
        headX: 38,
        direction: 1,
        trackLeft: 38,
        trackRight: 294,
      ),
      isEmpty,
    );

    // Round 375: at the 87% hold the tail is still on
    // the track; on arrival the whole train follows into
    // the station, so at progress 1 no blue segment is
    // left in either direction.
    for (final (double source, double destination, int direction)
        in <(double, double, int)>[(38, 294, 1), (294, 38, -1)]) {
      List<BudsNoiseTrainSegment> at(double progress) =>
          budsNoiseTrainSegments(
            headX: budsNoiseTrainHeadX(
              sourceX: source,
              destinationX: destination,
              progress: progress,
            ),
            direction: direction,
            trackLeft: 38,
            trackRight: 294,
          );
      expect(at(0.87), isNotEmpty);
      final double holdWidth = at(
        0.87,
      ).fold(0, (double sum, BudsNoiseTrainSegment s) => sum + s.width);
      final double enteringWidth = at(
        0.97,
      ).fold(0, (double sum, BudsNoiseTrainSegment s) => sum + s.width);
      expect(enteringWidth, lessThan(holdWidth));
      expect(at(1), isEmpty);
    }
  });

  testWidgets(
    'train runs to destination, button blue only on arrival, rests 1s',
    (WidgetTester tester) async {
      tester.view.physicalSize = const Size(800, 1400);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.resetPhysicalSize);
      addTearDown(tester.view.resetDevicePixelRatio);

      await tester.pumpWidget(const MaterialApp(home: BudsHomeScreen()));
      await tester.pump();
      await tester.pump();

      expect(find.text('Tắt'), findsOneWidget);
      expect(find.text('Loại bỏ tiếng\nồn chủ động'), findsOneWidget);
      expect(blueTrackWidth(tester), 0);

      await tester.tap(
        find.text('Loại bỏ tiếng\nồn chủ động'),
        warnIfMissed: false,
      );
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 200));
      expect(writes, <String>['ANC']);
      expect(blueTrackWidth(tester), greaterThan(0));
      final double earlyHeadX = trainHeadCenterX(tester);
      // Mid-journey no button is blue yet: the destination
      // turns blue only when the train arrives.
      expect(blueButtonCount(tester), 0);

      await tester.pump(const Duration(milliseconds: 300));
      expect(trainHeadCenterX(tester), greaterThan(earlyHeadX));
      expect(
        find.byKey(const ValueKey<String>('buds-noise-train-tail-0')),
        findsOneWidget,
      );
      // Still unconfirmed at the 87% hold: not arrived.
      expect(blueButtonCount(tester), 0);

      // Inside the shared 1s cooldown the reverse tap is
      // ignored, exactly like Now Bar.
      await tester.tap(find.text('Tắt'), warnIfMissed: false);
      await tester.pump();
      expect(writes, <String>['ANC']);

      // After the rest interval the reverse switch is accepted
      // even while the first command is still unconfirmed.
      await tester.pump(const Duration(milliseconds: 600));
      // Cooldown uses a real monotonic clock, while widget
      // animation time above is fake; wait out the real rest.
      await tester.runAsync(
        () => Future<void>.delayed(const Duration(milliseconds: 1100)),
      );
      await tester.tap(find.text('Tắt'), warnIfMissed: false);
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 200));
      expect(writes, <String>['ANC', 'OFF']);
      final double reverseHeadX = trainHeadCenterX(tester);
      await tester.pump(const Duration(milliseconds: 300));
      expect(trainHeadCenterX(tester), lessThan(reverseHeadX));
      expect(blueButtonCount(tester), 0);

      replies[0].complete(state(noiseMode: 'OFF', accepted: true));
      replies[1].complete(state(noiseMode: 'OFF', accepted: true));
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 500));
      // Arrived back at Tắt: train gone, only Tắt blue.
      expect(blueTrackWidth(tester), 0);
      expect(blueButtonCount(tester), 1);
    },
  );

  testWidgets('active ANC leaves grey track and only button blue', (
    WidgetTester tester,
  ) async {
    tester.view.physicalSize = const Size(800, 1400);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    await tester.pumpWidget(const MaterialApp(home: BudsHomeScreen()));
    await tester.pump();
    await tester.pump();
    await tester.tap(
      find.text('Loại bỏ tiếng\nồn chủ động'),
      warnIfMissed: false,
    );
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 500));
    expect(blueTrackWidth(tester), greaterThan(0));
    expect(blueButtonCount(tester), 0);

    replies.single.complete(state(noiseMode: 'ANC', accepted: true));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 500));
    expect(blueTrackWidth(tester), 0);
    // Round 375: no leftover tail cars on the track.
    expect(
      find.byKey(const ValueKey<String>('buds-noise-train-tail-0')),
      findsNothing,
    );
    expect(
      find.byKey(const ValueKey<String>('buds-noise-train-tail-2')),
      findsNothing,
    );
    expect(blueButtonCount(tester), 1);
  });
}
