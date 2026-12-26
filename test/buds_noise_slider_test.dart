import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/l10n/app_strings.dart';
import 'package:livebridge/screens/redesign/buds_home_screen.dart';
import 'package:livebridge/screens/redesign/buds_part_icon.dart';

void main() {
  const MethodChannel channel = MethodChannel('livebridge/platform');
  const EventChannel events = EventChannel('livebridge/buds_events');
  final TestWidgetsFlutterBinding binding =
      TestWidgetsFlutterBinding.ensureInitialized();
  final List<String> writes = <String>[];
  final List<Completer<Map<String, Object?>>> replies =
      <Completer<Map<String, Object?>>>[];
  List<String> homeModes = const <String>['ANC', 'OFF'];
  String homeMode = 'OFF';

  Widget app({Locale locale = const Locale('vi')}) {
    return MaterialApp(
      locale: locale,
      supportedLocales: const <Locale>[
        Locale('vi'),
        Locale('en'),
        Locale('es'),
        Locale('de'),
      ],
      localizationsDelegates: const <LocalizationsDelegate<dynamic>>[
        GlobalMaterialLocalizations.delegate,
        GlobalWidgetsLocalizations.delegate,
        GlobalCupertinoLocalizations.delegate,
      ],
      home: const BudsHomeScreen(),
    );
  }

  Map<String, Object?> state({
    String noiseMode = 'OFF',
    bool accepted = false,
    List<String> noiseModes = const <String>['ANC', 'OFF'],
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
      'noiseModes': noiseModes,
      'noiseTapAccepted': accepted,
      'features': <String>['NOISE_CONTROL'],
    };
  }

  setUp(() {
    writes.clear();
    replies.clear();
    homeModes = const <String>['ANC', 'OFF'];
    homeMode = 'OFF';
    binding.defaultBinaryMessenger.setMockMethodCallHandler(channel, (
      MethodCall call,
    ) async {
      switch (call.method) {
        case 'getBudsHomeState':
          return state(noiseMode: homeMode, noiseModes: homeModes);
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

  // Visible continuous blue-bar width (0 once its tail
  // has entered the station), via the bar's key.
  double blueTrackWidth(WidgetTester tester) {
    final Finder head = find.byKey(
      const ValueKey<String>('buds-noise-train-bar'),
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

  double trainBarCenterX(WidgetTester tester) {
    final Finder head = find.byKey(
      const ValueKey<String>('buds-noise-train-bar'),
    );
    return tester.getCenter(head.first).dx;
  }

  double liquidHeight(WidgetTester tester, String mode) {
    final Finder liquid = find.byKey(
      ValueKey<String>('buds-noise-liquid-$mode'),
    );
    return tester.getSize(liquid).height;
  }

  // Buttons whose blue liquid level is completely full.
  int blueButtonCount(WidgetTester tester) {
    return <String>[
      'OFF',
      'ANC',
    ].where((String mode) => liquidHeight(tester, mode) >= 43.9).length;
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
    // Round 392: grey track only between button edges.
    final ({double left, double right}) bounds = budsNoiseTrackBounds(
      budsNoiseSliderCenters(332, 2),
    );
    expect(bounds.left, 62);
    expect(bounds.right, 270);
  });

  // Round 624 REA: Samsung home buttons are 44dp with
  // 12sp labels and an 8dp gap for 2/3/4 buttons; the
  // glyph box scales to 33dp and stays centred on the
  // same centres. Now Bar geometry is unchanged. The
  // liquid rect is 44dp wide and bottom-aligned with
  // its circle, so left+22/bottom-22 is its centre.
  for (final List<String> modes in <List<String>>[
    <String>['ANC', 'OFF'],
    <String>['OFF', 'AMBIENT', 'ANC'],
    <String>['OFF', 'AMBIENT', 'ADAPTIVE', 'ANC'],
  ]) {
    testWidgets(
      'home noise icons centred for ${modes.length} buttons',
      (WidgetTester tester) async {
        tester.view.physicalSize = const Size(800, 1400);
        tester.view.devicePixelRatio = 1;
        addTearDown(tester.view.resetPhysicalSize);
        addTearDown(tester.view.resetDevicePixelRatio);
        homeModes = modes;
        homeMode = 'OFF';

        await tester.pumpWidget(app());
        await tester.pump();
        await tester.pump();

        expect(find.byType(BudsNoiseIcon), findsNWidgets(modes.length));
        for (final String mode in modes) {
          final Rect liquid = tester.getRect(
            find.byKey(ValueKey<String>('buds-noise-liquid-$mode')),
          );
          final Offset iconCenter = tester.getCenter(
            find.byKey(ValueKey<String>('buds-noise-icon-$mode')),
          );
          expect(liquid.width, closeTo(budsNoiseHomeButtonSize, 0.001),
              reason: mode);
          expect(liquid.height, lessThanOrEqualTo(budsNoiseHomeButtonSize),
              reason: mode);
          expect(iconCenter.dx, closeTo(liquid.left + 22, 0.001),
              reason: mode);
          expect(iconCenter.dy, closeTo(liquid.bottom - 22, 0.001),
              reason: mode);
          expect(
            tester
                .widget<BudsNoiseIcon>(
                  find.descendant(
                    of: find.byKey(ValueKey<String>('buds-noise-icon-$mode')),
                    matching: find.byType(BudsNoiseIcon),
                  ),
                )
                .size,
            budsNoiseHomeIconSize,
            reason: mode,
          );
        }
        final List<Text> labels = tester
            .widgetList<Text>(find.byType(Text))
            .where((Text t) => t.style?.fontSize == budsNoiseHomeLabelFontSize)
            .toList();
        expect(labels.length, modes.length);
      },
    );
  }

  // Round 376: one continuous blue bar, no separate
  // cars or gaps, in both directions, clipped to track.
  test('noise blue bar is one continuous segment both directions', () {
    final BudsNoiseTrainBar? right = budsNoiseTrainBar(
      headX: 200,
      direction: 1,
      trackLeft: 38,
      trackRight: 294,
    );
    expect(right, isNotNull);
    expect(right!.left, 200 - budsNoiseTrainLength);
    expect(right.left + right.width, 200);
    expect(right.width, budsNoiseTrainLength);

    final BudsNoiseTrainBar? left = budsNoiseTrainBar(
      headX: 100,
      direction: -1,
      trackLeft: 38,
      trackRight: 294,
    );
    expect(left, isNotNull);
    expect(left!.left, 100);
    expect(left.width, budsNoiseTrainLength);

    // Departing the left stop, the tail is still clipped
    // behind the source centre.
    expect(
      budsNoiseTrainBar(
        headX: 38,
        direction: 1,
        trackLeft: 38,
        trackRight: 294,
      ),
      isNull,
    );

    // At the 87% hold the full continuous bar is on the
    // track; on arrival its tail follows into the
    // station, so at progress 1 no blue is left in
    // either direction.
    for (final (double source, double destination, int direction)
        in <(double, double, int)>[(38, 294, 1), (294, 38, -1)]) {
      BudsNoiseTrainBar? at(double progress) => budsNoiseTrainBar(
        headX: budsNoiseTrainHeadX(
          sourceX: source,
          destinationX: destination,
          progress: progress,
        ),
        direction: direction,
        trackLeft: 38,
        trackRight: 294,
      );
      expect(at(0.87)?.width, budsNoiseTrainLength);
      expect(at(0.97)?.width, lessThan(budsNoiseTrainLength));
      expect(at(1), isNull);
    }
  });

  // Round 412: 3/4-mode train is scaled and clipped to
  // the travelled segment; it never crosses unselected
  // stops and leaves nothing at progress 1.
  test('multi-mode train stays inside travelled segment', () {
    for (final int count in <int>[3, 4]) {
      final List<double> centers = budsNoiseSliderCenters(330, count);
      for (int from = 0; from < count; from++) {
        for (int to = 0; to < count; to++) {
          if (from == to) continue;
          final ({double left, double right}) segment =
              budsNoiseSegmentBounds(centers[from], centers[to]);
          // Round 430: home segment bounds unchanged
          // (button edges); only the caps went flat.
          expect(
            segment.left,
            (centers[from] < centers[to]
                    ? centers[from]
                    : centers[to]) +
                24,
          );
          expect(
            segment.right,
            (centers[from] > centers[to]
                    ? centers[from]
                    : centers[to]) -
                24,
          );
          for (final double progress in <double>[0, 0.3, 0.87, 0.97, 1]) {
            final BudsNoiseTrainBar? bar = budsNoiseTrainBar(
              headX: budsNoiseTrainHeadX(
                sourceX: centers[from],
                destinationX: centers[to],
                progress: progress,
              ),
              direction: (to - from).sign,
              trackLeft: segment.left,
              trackRight: segment.right,
              trainLength: budsNoiseTrainLengthForSpan(
                centers[to] - centers[from],
              ),
            );
            if (progress == 1) {
              expect(bar, isNull, reason: '$count $from>$to settled');
            } else if (bar != null) {
              expect(bar.left, greaterThanOrEqualTo(segment.left));
              expect(
                bar.left + bar.width,
                lessThanOrEqualTo(segment.right),
              );
            }
          }
        }
      }
    }
    // Golden two-mode length unchanged; adjacent 4-mode
    // train is far shorter than the old fixed 129dp.
    expect(budsNoiseTrainLengthForSpan(256), budsNoiseTrainLength);
    expect(budsNoiseTrainLengthForSpan(85.333), lessThan(30));
    // Liquid: destination empty before contact on a
    // short 4-mode segment too.
    final double fillStart = budsNoiseLiquidFillStart(span: 85.333);
    expect(budsNoiseLiquidFractions(0.5, span: 85.333).destination, 0);
    expect(
      budsNoiseLiquidFractions(fillStart, span: 85.333).source,
      closeTo(0, 0.001),
    );
    expect(budsNoiseLiquidFractions(1, span: 85.333).destination, 1);
  });

  test('home speed matches Now Bar linear bar velocity', () {
    // Golden two-mode home durations unchanged.
    expect(budsNoiseTravelDuration(2, 1).inMilliseconds, 573);
    expect(budsNoiseArrivalDuration(2, 1).inMilliseconds, 317);
    // Round 417: short 3/4-mode hops scale by the same
    // factor as native/Now Bar (0.45 + 0.55*steps/(n-1)),
    // full-span hops keep golden durations.
    expect(budsNoiseTravelDuration(4, 1).inMilliseconds, 363);
    expect(budsNoiseArrivalDuration(4, 1).inMilliseconds, 201);
    expect(budsNoiseTravelDuration(3, 1).inMilliseconds, 415);
    expect(budsNoiseArrivalDuration(3, 1).inMilliseconds, 230);
    expect(budsNoiseTravelDuration(4, 3).inMilliseconds, 573);
    expect(budsNoiseArrivalDuration(3, 2).inMilliseconds, 317);
    expect(budsNoiseTimingFactor(4, 1), closeTo(0.6333, 0.001));
    // Round 428: far jumps at golden two-mode head
    // speed: 3-mode 1<->3 and 4-mode 1<->4 keep
    // 573+317ms; 4-mode 1<->3 / 2<->4 run 382+194ms.
    expect(budsNoiseTravelDuration(3, 2).inMilliseconds, 573);
    expect(budsNoiseArrivalDuration(4, 3).inMilliseconds, 317);
    expect(budsNoiseTravelDuration(4, 2).inMilliseconds, 382);
    expect(budsNoiseArrivalDuration(4, 2).inMilliseconds, 194);
  });

  test('station entry velocity is continuous', () {
    // Round 421: travel brakes to 62% average head
    // speed at the hold; arrival starts at that speed.
    expect(budsNoiseTravelFraction(0), 0);
    expect(budsNoiseTravelFraction(1), 1);
    const double eps = 0.001;
    final double travelEndSlope =
        (budsNoiseTravelFraction(1) -
            budsNoiseTravelFraction(1 - eps)) /
        eps;
    expect(travelEndSlope, closeTo(0.62, 0.01));
    for (final (int, int) pair in <(int, int)>[
      (2, 1),
      (3, 1),
      (3, 2),
      (4, 1),
      (4, 2),
      (4, 3),
    ]) {
      final int modeCount = pair.$1;
      final int steps = pair.$2;
      final double span = 256 * steps / (modeCount - 1);
      final double train = budsNoiseTrainLengthForSpan(span);
      final double travelAvg =
          span * 0.87 /
          budsNoiseTravelDuration(modeCount, steps).inMilliseconds;
      final double arrivalAvg =
          (span * 0.13 + train) /
          budsNoiseArrivalDuration(modeCount, steps).inMilliseconds;
      final double startSlope =
          budsNoiseArrivalFraction(
            eps,
            modeCount: modeCount,
            steps: steps,
          ) /
          eps;
      expect(
        startSlope * arrivalAvg,
        closeTo(0.62 * travelAvg, 0.01),
        reason: '$modeCount modes $steps steps',
      );
      expect(
        budsNoiseArrivalFraction(
          1,
          modeCount: modeCount,
          steps: steps,
        ),
        1,
      );
    }
    // Round 428: post-fill starts at cap velocity, not
    // from rest, and 3/4-mode arrival keeps head speed
    // at tail entry (end slope 1); golden two-mode
    // still eases to rest (end slope 0).
    expect(
      budsNoiseLiquidPostFillFraction(0.01, 4),
      greaterThan(0.005),
    );
    for (final (int, int) pair in <(int, int)>[
      (3, 1),
      (3, 2),
      (4, 1),
      (4, 2),
      (4, 3),
    ]) {
      final int modeCount = pair.$1;
      final int steps = pair.$2;
      final double endSlope =
          (1 -
              budsNoiseArrivalFraction(
                1 - eps,
                modeCount: modeCount,
                steps: steps,
              )) /
          eps;
      expect(
        endSlope,
        closeTo(1, 0.01),
        reason: '$modeCount modes $steps steps end slope',
      );
      // Liquid velocity either side of the cap matches:
      // destination height derivative just before tail
      // entry vs post-fill derivative just after.
      final double span = 256 * steps / (modeCount - 1);
      final double train = budsNoiseTrainLengthForSpan(span);
      final double arrivalAvg =
          (span * 0.13 + train) /
          budsNoiseArrivalDuration(modeCount, steps).inMilliseconds;
      final double cap = budsNoiseLiquidCap(modeCount);
      final double smoothEndSlope = modeCount == 3 ? 1.35 : 1.05;
      final double capVelocity =
          48 * cap * smoothEndSlope * arrivalAvg / (train + 24);
      final double postFillStartVelocity =
          48 *
          (1 - cap) *
          (budsNoiseLiquidPostFillFraction(
                eps,
                modeCount,
                steps: steps,
              ) /
              eps) /
          budsNoiseLiquidPostFillDuration.inMilliseconds;
      expect(
        postFillStartVelocity,
        closeTo(capVelocity, capVelocity * 0.02),
        reason: '$modeCount modes $steps steps cap velocity',
      );
      expect(capVelocity, greaterThan(0.08));
    }
    final double goldenEndSlope =
        (1 -
            budsNoiseArrivalFraction(
              1 - eps,
              modeCount: 2,
              steps: 1,
            )) /
        eps;
    expect(goldenEndSlope, closeTo(0, 0.01));
  });

  test('early confirmation arrival has no hold surge', () {
    // Start before the hold: progress is continuous,
    // passes 0.87 exactly at the travel/arrival seam,
    // and head velocity either side of the seam matches.
    for (final (int, int) pair in <(int, int)>[
      (2, 1),
      (3, 1),
      (4, 1),
      (4, 3),
    ]) {
      final int modeCount = pair.$1;
      final int steps = pair.$2;
      const double start = 0.74;
      final int totalMs = budsNoiseArrivingDurationMs(
        startProgress: start,
        modeCount: modeCount,
        steps: steps,
      );
      double at(double t) => budsNoiseArrivingProgress(
        t,
        startProgress: start,
        modeCount: modeCount,
        steps: steps,
      );
      expect(at(0), closeTo(start, 0.001));
      expect(at(1), closeTo(1, 0.001));
      // Find seam where p crosses 0.87, compare dp/dt.
      double seam = 0;
      for (double t = 0; t <= 1; t += 0.001) {
        if (at(t) >= 0.87) {
          seam = t;
          break;
        }
      }
      const double dt = 0.01;
      final double before = (at(seam) - at(seam - dt)) / dt;
      final double after = (at(seam + dt) - at(seam)) / dt;
      // dp/dt itself jumps by design (0.87 vs 0.13 leg
      // spans); head velocity continuity is checked in
      // the station-entry test. Here: no crawl/surge
      // beyond the leg-span ratio.
      expect(after / before, lessThan(2.0),
          reason: '$modeCount modes $steps steps');
      expect(totalMs, greaterThan(200));
    }
  });

  test('button liquid drains source, destination fills on contact', () {
    final double fillStart = budsNoiseLiquidFillStart();
    // Two-mode span 256dp, button radius 24dp: head touches
    // the destination edge just after the 87% hold.
    expect(fillStart, greaterThan(0.87));
    expect(fillStart, lessThan(0.89));
    expect(budsNoiseLiquidFractions(0).source, 1);
    expect(budsNoiseLiquidFractions(0).destination, 0);
    // Mid-track the source is draining but the destination
    // has not been touched, so it cannot receive liquid yet.
    expect(budsNoiseLiquidFractions(0.5).source, inInclusiveRange(0.4, 0.45));
    expect(budsNoiseLiquidFractions(0.5).destination, 0);
    expect(budsNoiseLiquidFractions(0.87).destination, 0);
    expect(budsNoiseLiquidFractions(fillStart).source, 0);
    expect(budsNoiseLiquidFractions(fillStart).destination, 0);
    // Arrival: tail entering the station fills destination.
    // Round 417 head-space model: halfway in progress
    // from contact to tail-entry is just under half
    // full (head overshoot is not linear in progress).
    expect(
      budsNoiseLiquidFractions((fillStart + 1) / 2).destination,
      closeTo(0.493, 0.002),
    );
    expect(budsNoiseLiquidFractions(1).source, 0);
    expect(budsNoiseLiquidFractions(1).destination, 1);
    // Round 418: one continuous curve through the cap:
    // monotonic, no linear-leg velocity step at cap/full.
    for (final int modeCount in <int>[2, 3, 4]) {
      double previous = 0;
      for (int i = 0; i <= 20; i++) {
        final double value =
            budsNoiseSmoothDestinationLiquid(i / 20, modeCount);
        expect(value, greaterThanOrEqualTo(previous));
        previous = value;
      }
      expect(previous, 1);
      expect(budsNoiseLiquidPostFillFraction(0, modeCount), 0);
      expect(budsNoiseLiquidPostFillFraction(1, modeCount), 1);
    }
    // Midpoint is eased, not the old linear 0.5.
    expect(budsNoiseSmoothDestinationLiquid(0.5, 2), 0.5);
    expect(
      budsNoiseSmoothDestinationLiquid(0.25, 4),
      lessThan(0.25),
    );
  });

  testWidgets(
    'train runs to destination, button blue only on arrival, rests 1s',
    (WidgetTester tester) async {
      tester.view.physicalSize = const Size(800, 1400);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.resetPhysicalSize);
      addTearDown(tester.view.resetDevicePixelRatio);

      await tester.pumpWidget(app());
      await tester.pump();
      await tester.pump();

      final List<Widget> iconsBefore = tester
          .widgetList(find.byType(BudsNoiseIcon))
          .toList();
      expect(iconsBefore, hasLength(2));
      expect(find.text('Tắt'), findsOneWidget);
      expect(find.text('Loại bỏ tiếng\nồn chủ động'), findsOneWidget);
      expect(blueTrackWidth(tester), 0);
      expect(liquidHeight(tester, 'OFF'), budsNoiseHomeButtonSize);
      expect(liquidHeight(tester, 'ANC'), 0);

      await tester.tap(
        find.text('Loại bỏ tiếng\nồn chủ động'),
        warnIfMissed: false,
      );
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 200));
      expect(writes, <String>['ANC']);
      expect(blueTrackWidth(tester), greaterThan(0));
      final double earlyBarX = trainBarCenterX(tester);
      // Source is draining as the bar leaves it. The head
      // has not touched ANC yet, so ANC stays empty.
      expect(liquidHeight(tester, 'OFF'), inInclusiveRange(1, 47));
      expect(liquidHeight(tester, 'ANC'), 0);
      expect(blueButtonCount(tester), 0);
      // Round 381: button icons are stable widgets, not
      // rebuilt/refetched per animation frame.
      final List<Widget> iconsDuring = tester
          .widgetList(find.byType(BudsNoiseIcon))
          .toList();
      expect(identical(iconsBefore[0], iconsDuring[0]), isTrue);
      expect(identical(iconsBefore[1], iconsDuring[1]), isTrue);

      // Travel leg is 573ms at this span; 200+400ms
      // lands on the 87% hold.
      await tester.pump(const Duration(milliseconds: 400));
      expect(trainBarCenterX(tester), greaterThan(earlyBarX));
      // Exactly one continuous bar widget, no tail cars.
      expect(
        find.byKey(const ValueKey<String>('buds-noise-train-bar')),
        findsOneWidget,
      );
      // Still unconfirmed near the 87% hold: Tắt is almost
      // drained and ANC is still empty before head contact.
      expect(liquidHeight(tester, 'OFF'), lessThan(2));
      expect(liquidHeight(tester, 'ANC'), 0);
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
      // Reverse before ANC was ever touched: both buttons
      // are empty while the bar carries the liquid back;
      // Tắt only refills after the returning head touches it.
      expect(liquidHeight(tester, 'ANC'), 0);
      // Only the residual level captured at reverse.
      expect(liquidHeight(tester, 'OFF'), lessThan(2));
      final double reverseBarX = trainBarCenterX(tester);
      await tester.pump(const Duration(milliseconds: 300));
      expect(trainBarCenterX(tester), lessThan(reverseBarX));
      expect(blueButtonCount(tester), 0);

      replies[0].complete(state(noiseMode: 'OFF', accepted: true));
      replies[1].complete(state(noiseMode: 'OFF', accepted: true));
      await tester.pump();
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 500));
      // Arrived back at Tắt: train gone, Tắt liquid full,
      // ANC liquid empty.
      expect(blueTrackWidth(tester), 0);
      expect(liquidHeight(tester, 'OFF'), budsNoiseHomeButtonSize);
      expect(liquidHeight(tester, 'ANC'), 0);
      expect(blueButtonCount(tester), 1);
    },
  );

  // Canonical order + liquid cap per count; three
  // modes preserve the per-model order from Kotlin.
  test('noise order and liquid cap per mode count', () {
    expect(
      budsNoiseOrderedModes(<String>['ANC', 'ADAPTIVE', 'AMBIENT', 'OFF']),
      <String>['OFF', 'AMBIENT', 'ADAPTIVE', 'ANC'],
    );
    expect(
      budsNoiseOrderedModes(<String>['ANC', 'OFF', 'AMBIENT']),
      <String>['ANC', 'OFF', 'AMBIENT'],
    );
    expect(
      budsNoiseOrderedModes(<String>['OFF', 'AMBIENT', 'ANC']),
      <String>['OFF', 'AMBIENT', 'ANC'],
    );
    expect(
      budsNoiseOrderedModes(<String>['ANC', 'OFF']),
      <String>['OFF', 'ANC'],
    );
    expect(budsNoiseLiquidCap(2), 1);
    expect(budsNoiseLiquidCap(3), closeTo(1 / 3, 0.001));
    expect(budsNoiseLiquidCap(4), 0.5);
    expect(
      budsNoiseLiquidFractions(0.5, span: 85.333, modeCount: 4)
          .destination,
      0,
    );
    expect(
      budsNoiseLiquidFractions(1, span: 85.333, modeCount: 4).destination,
      0.5,
    );
    expect(
      budsNoiseLiquidFractions(1, span: 128, modeCount: 3).destination,
      closeTo(1 / 3, 0.001),
    );
    expect(budsNoiseLiquidFractions(1).destination, 1);
    // Round 418: one continuous curve through the cap:
    // monotonic, no linear-leg velocity step at cap/full.
    for (final int modeCount in <int>[2, 3, 4]) {
      double previous = 0;
      for (int i = 0; i <= 20; i++) {
        final double value =
            budsNoiseSmoothDestinationLiquid(i / 20, modeCount);
        expect(value, greaterThanOrEqualTo(previous));
        previous = value;
      }
      expect(previous, 1);
      expect(budsNoiseLiquidPostFillFraction(0, modeCount), 0);
      expect(budsNoiseLiquidPostFillFraction(1, modeCount), 1);
    }
    // Midpoint is eased, not the old linear 0.5.
    expect(budsNoiseSmoothDestinationLiquid(0.5, 2), 0.5);
    expect(
      budsNoiseSmoothDestinationLiquid(0.25, 4),
      lessThan(0.25),
    );
  });

  test('noise labels follow app language', () {
    final AppStrings vi = AppStrings(locale: const Locale('vi'));
    expect(vi.budsNoiseOff, 'Tắt');
    expect(vi.budsNoiseAmbient, 'Xuyên âm');
    expect(vi.budsNoiseAdaptive, 'Thích ứng');
    final AppStrings en = AppStrings(locale: const Locale('en'));
    expect(en.budsNoiseOff, 'Off');
    expect(en.budsNoiseAmbient, 'Ambient');
    expect(en.budsNoiseAncLong, 'Active noise\ncancelling');
    final AppStrings es = AppStrings(locale: const Locale('es'));
    expect(es.budsNoiseOff, 'Desactivado');
    expect(es.budsNoiseAdaptive, 'Adaptativo');
    final AppStrings de = AppStrings(locale: const Locale('de'));
    expect(de.budsNoiseOff, 'Aus');
    expect(de.budsNoiseAmbient, 'Umgebung');
  });

  testWidgets('4-mode order Off Ambient Adaptive ANC, post-fill to full', (
    WidgetTester tester,
  ) async {
    tester.view.physicalSize = const Size(800, 1400);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    homeModes = const <String>['ANC', 'ADAPTIVE', 'AMBIENT', 'OFF'];
    await tester.pumpWidget(app());
    await tester.pump();
    await tester.pump();
    final double offX = tester.getCenter(find.text('Tắt')).dx;
    final double ambientX = tester.getCenter(find.text('Xuyên âm')).dx;
    final double adaptiveX = tester.getCenter(find.text('Thích ứng')).dx;
    final double ancX = tester.getCenter(find.text('ANC')).dx;
    expect(offX < ambientX && ambientX < adaptiveX && adaptiveX < ancX,
        isTrue);
    expect(liquidHeight(tester, 'OFF'), budsNoiseHomeButtonSize);
    await tester.tap(find.text('ANC'), warnIfMissed: false);
    await tester.pump();
    expect(writes, <String>['ANC']);
    replies.single.complete(
      state(noiseMode: 'ANC', accepted: true, noiseModes: homeModes),
    );
    await tester.pump();
    bool sawCapped = false;
    for (int i = 0; i < 40; i++) {
      await tester.pump(const Duration(milliseconds: 50));
      final double h = liquidHeight(tester, 'ANC');
      if (h > 18 && h <= 22.5) sawCapped = true;
      if (h >= 43.9) break;
    }
    expect(sawCapped, isTrue);
    await tester.pump(const Duration(milliseconds: 400));
    expect(liquidHeight(tester, 'ANC'), budsNoiseHomeButtonSize);
    expect(liquidHeight(tester, 'OFF'), 0);
  });

  testWidgets('3-mode order ANC Off Ambient', (WidgetTester tester) async {
    tester.view.physicalSize = const Size(800, 1400);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    homeModes = const <String>['ANC', 'OFF', 'AMBIENT'];
    await tester.pumpWidget(app());
    await tester.pump();
    await tester.pump();
    final double ancX = tester.getCenter(find.text('ANC')).dx;
    final double offX = tester.getCenter(find.text('Tắt')).dx;
    final double ambientX = tester.getCenter(find.text('Xuyên âm')).dx;
    expect(ancX < offX && offX < ambientX, isTrue);
  });

  testWidgets('3-mode order Off Ambient ANC', (WidgetTester tester) async {
    tester.view.physicalSize = const Size(800, 1400);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    homeModes = const <String>['OFF', 'AMBIENT', 'ANC'];
    await tester.pumpWidget(app());
    await tester.pump();
    await tester.pump();
    final double offX = tester.getCenter(find.text('Tắt')).dx;
    final double ambientX = tester.getCenter(find.text('Xuyên âm')).dx;
    final double ancX = tester.getCenter(find.text('ANC')).dx;
    expect(offX < ambientX && ambientX < ancX, isTrue);
  });

  testWidgets('english labels in english app language', (
    WidgetTester tester,
  ) async {
    tester.view.physicalSize = const Size(800, 1400);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    await tester.pumpWidget(app(locale: const Locale('en')));
    await tester.pump();
    await tester.pump();
    expect(find.text('Off'), findsOneWidget);
    expect(find.text('Active noise\ncancelling'), findsOneWidget);
    expect(find.text('Tắt'), findsNothing);
  });

  testWidgets('active ANC leaves grey track and only button blue', (
    WidgetTester tester,
  ) async {
    tester.view.physicalSize = const Size(800, 1400);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    await tester.pumpWidget(app());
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
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 500));
    expect(blueTrackWidth(tester), 0);
    // Round 376: no leftover blue bar on the track.
    expect(
      find.byKey(const ValueKey<String>('buds-noise-train-bar')),
      findsNothing,
    );
    expect(liquidHeight(tester, 'ANC'), budsNoiseHomeButtonSize);
    expect(liquidHeight(tester, 'OFF'), 0);
    expect(blueButtonCount(tester), 1);
  });
}
