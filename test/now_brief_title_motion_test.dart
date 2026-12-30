import 'dart:typed_data';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/screens/redesign/now_brief_title_motion.dart';

/// F99 regression: Cường's F98 Flip5 report — letter
/// feet clipped only while the Title gradient ran,
/// normal once settled. Root cause was the
/// ShaderMask saveLayer rasterising inside the
/// reveal Opacity boundary's layout-size paint
/// bounds, cutting glyph parts in the guard area.
/// These tests pump the real widget inside the same
/// Opacity/Transform reveal ancestors, capture real
/// pixels mid-animation, and require glyph paint
/// below the layout bottom (the guard area) in
/// every phase. On the F98 mechanism there is a
/// ShaderMask in the tree and the guard-area pixels
/// are clipped away.
void main() {
  final GlobalKey boundaryKey = GlobalKey();

  Widget harness({
    required Color target,
    required Color background,
    required ValueNotifier<bool> gate,
    required ValueNotifier<int> settle,
    bool play = true,
    bool tickerEnabled = true,
    double height = 0.75,
    double textScale = 1,
  }) {
    return MaterialApp(
      home: Scaffold(
        backgroundColor: background,
        body: RepaintBoundary(
          key: boundaryKey,
          child: Container(
            color: background,
            width: 560,
            height: 240,
            alignment: Alignment.topLeft,
            padding: const EdgeInsets.only(left: 16, top: 40),
            child: MediaQuery(
              data: MediaQueryData(
                textScaler: TextScaler.linear(textScale),
              ),
              // Same ancestors as the Brief reveal:
              // Opacity repaint boundary + Transform.
              child: Opacity(
                opacity: 0.99,
                child: Transform.translate(
                  offset: const Offset(0, 8),
                  child: TickerMode(
                    enabled: tickerEnabled,
                    child: NowBriefTitleMotion(
                      key: const ValueKey<String>('title'),
                      entryGate: gate,
                      settleSignal: settle,
                      play: play,
                      onStarted: () {},
                      targetColor: target,
                      text: 'Trời tối rồi',
                      style: TextStyle(
                        fontSize: 34,
                        fontWeight: FontWeight.w600,
                        // Tight line box: glyph feet paint
                        // below the layout bottom into the
                        // guard area, as sec does at 1.18
                        // on device.
                        height: height,
                        letterSpacing: 0,
                        color: target,
                      ),
                    ),
                  ),
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }

  Future<({Uint8List pixels, int width, int height})> capture(
    WidgetTester tester,
  ) async {
    final RenderRepaintBoundary boundary =
        boundaryKey.currentContext!.findRenderObject()!
            as RenderRepaintBoundary;
    late Uint8List pixels;
    late int width;
    late int height;
    await tester.runAsync(() async {
      final ui.Image image = await boundary.toImage(pixelRatio: 1);
      width = image.width;
      height = image.height;
      final ByteData? data = await image.toByteData(
        format: ui.ImageByteFormat.rawRgba,
      );
      pixels = data!.buffer.asUint8List();
      image.dispose();
    });
    return (pixels: pixels, width: width, height: height);
  }

  bool isInk(
    ({Uint8List pixels, int width, int height}) shot,
    int x,
    int y,
    Color background,
  ) {
    final int i = (y * shot.width + x) * 4;
    final int dr = shot.pixels[i] - (background.r * 255).round();
    final int dg = shot.pixels[i + 1] - (background.g * 255).round();
    final int db = shot.pixels[i + 2] - (background.b * 255).round();
    return dr * dr + dg * dg + db * db > 40 * 40;
  }

  /// Ink pixels below the Title layout bottom, inside
  /// the guard area — the letter feet F98 clipped.
  int feetPixels(
    WidgetTester tester,
    ({Uint8List pixels, int width, int height}) shot,
    Color background,
  ) {
    final Rect rect = tester.getRect(
      find.byType(NowBriefTitleMotion),
    );
    int count = 0;
    for (
      int y = rect.bottom.ceil() + 1;
      y < rect.bottom + 9 && y < shot.height;
      y++
    ) {
      for (
        int x = rect.left.floor();
        x < rect.right && x < shot.width;
        x++
      ) {
        if (isInk(shot, x, y, background)) count++;
      }
    }
    return count;
  }

  /// Mean ink colour over the Title box + guard area.
  ({double r, double g, double b}) meanInk(
    WidgetTester tester,
    ({Uint8List pixels, int width, int height}) shot,
    Color background,
  ) {
    final Rect rect = tester.getRect(
      find.byType(NowBriefTitleMotion),
    );
    double r = 0, g = 0, b = 0;
    int count = 0;
    for (
      int y = (rect.top - 6).floor();
      y < rect.bottom + 9 && y < shot.height;
      y++
    ) {
      if (y < 0) continue;
      for (
        int x = rect.left.floor();
        x < rect.right && x < shot.width;
        x++
      ) {
        if (!isInk(shot, x, y, background)) continue;
        final int i = (y * shot.width + x) * 4;
        r += shot.pixels[i];
        g += shot.pixels[i + 1];
        b += shot.pixels[i + 2];
        count++;
      }
    }
    expect(count, greaterThan(0), reason: 'title ink must paint');
    return (r: r / count, g: g / count, b: b / count);
  }

  /// Pixels that changed between two captures over
  /// the Title box + guard area. Mean colour is
  /// invariant while the gradient window sweeps
  /// (the colour cycle just translates), so movement
  /// is measured per-pixel.
  int diffPixels(
    WidgetTester tester,
    ({Uint8List pixels, int width, int height}) a,
    ({Uint8List pixels, int width, int height}) b,
  ) {
    final Rect rect = tester.getRect(
      find.byType(NowBriefTitleMotion),
    );
    int count = 0;
    for (
      int y = (rect.top - 6).floor();
      y < rect.bottom + 9 && y < a.height;
      y++
    ) {
      if (y < 0) continue;
      for (
        int x = rect.left.floor();
        x < rect.right && x < a.width;
        x++
      ) {
        final int i = (y * a.width + x) * 4;
        final int dr = a.pixels[i] - b.pixels[i];
        final int dg = a.pixels[i + 1] - b.pixels[i + 1];
        final int db = a.pixels[i + 2] - b.pixels[i + 2];
        if (dr * dr + dg * dg + db * db > 30 * 30) count++;
      }
    }
    return count;
  }

  double distance(
    ({double r, double g, double b}) a,
    ({double r, double g, double b}) b,
  ) {
    final double dr = a.r - b.r;
    final double dg = a.g - b.g;
    final double db = a.b - b.b;
    return dr * dr + dg * dg + db * db;
  }

  testWidgets(
    'gradient runs, feet paint in every frame, fades to settled',
    (WidgetTester tester) async {
      final ValueNotifier<bool> gate = ValueNotifier<bool>(true);
      final ValueNotifier<int> settle = ValueNotifier<int>(0);
      addTearDown(gate.dispose);
      addTearDown(settle.dispose);
      await tester.pumpWidget(
        harness(
          target: const Color(0xFFFCFCFF),
          background: Colors.black,
          gate: gate,
          settle: settle,
        ),
      );
      await tester.pump(const Duration(milliseconds: 300));
      // F98 mechanism had a ShaderMask here; its
      // saveLayer clipped the guard area on device.
      expect(find.byType(ShaderMask), findsNothing);
      var shot = await capture(tester);
      expect(
        feetPixels(tester, shot, Colors.black),
        greaterThan(0),
        reason: 'letter feet must paint while gradient runs',
      );
      final shotA = shot;

      await tester.pump(const Duration(milliseconds: 400));
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 16));
      shot = await capture(tester);
      expect(feetPixels(tester, shot, Colors.black), greaterThan(0));
      expect(
        diffPixels(tester, shotA, shot),
        greaterThan(500),
        reason: 'gradient window must actually move',
      );

      // Fade phase: colours approach settled white.
      await tester.pump(const Duration(milliseconds: 800));
      shot = await capture(tester);
      expect(feetPixels(tester, shot, Colors.black), greaterThan(0));
      final meanC = meanInk(tester, shot, Colors.black);
      await tester.pump(const Duration(milliseconds: 400));
      shot = await capture(tester);
      final meanD = meanInk(tester, shot, Colors.black);
      const white = (r: 252.0, g: 252.0, b: 255.0);
      expect(
        distance(meanD, white),
        lessThan(distance(meanC, white)),
        reason: 'fade must move smoothly toward settled',
      );

      await tester.pump(const Duration(milliseconds: 800));
      shot = await capture(tester);
      expect(feetPixels(tester, shot, Colors.black), greaterThan(0));
      final meanE = meanInk(tester, shot, Colors.black);
      expect(meanE.r, greaterThan(240));
      expect(meanE.g, greaterThan(240));
      expect(meanE.b, greaterThan(240));
    },
  );

  testWidgets('light settled black, retained play=false is plain', (
    WidgetTester tester,
  ) async {
    final ValueNotifier<bool> gate = ValueNotifier<bool>(true);
    final ValueNotifier<int> settle = ValueNotifier<int>(0);
    addTearDown(gate.dispose);
    addTearDown(settle.dispose);
    await tester.pumpWidget(
      harness(
        target: const Color(0xFF010102),
        background: Colors.white,
        gate: gate,
        settle: settle,
        play: false,
        textScale: 1.3,
      ),
    );
    await tester.pump(const Duration(milliseconds: 100));
    expect(find.byType(ShaderMask), findsNothing);
    final shot = await capture(tester);
    expect(
      feetPixels(tester, shot, Colors.white),
      greaterThan(0),
      reason: 'settled feet paint at larger text scale too',
    );
    final mean = meanInk(tester, shot, Colors.white);
    expect(mean.r, lessThan(20));
    expect(mean.g, lessThan(20));
    expect(mean.b, lessThan(20));
  });

  testWidgets('fresh entry gate starts gradient, settle signal ends it', (
    WidgetTester tester,
  ) async {
    final ValueNotifier<bool> gate = ValueNotifier<bool>(false);
    final ValueNotifier<int> settle = ValueNotifier<int>(0);
    addTearDown(gate.dispose);
    addTearDown(settle.dispose);
    await tester.pumpWidget(
      harness(
        target: const Color(0xFF010102),
        background: Colors.white,
        gate: gate,
        settle: settle,
      ),
    );
    await tester.pump(const Duration(milliseconds: 300));
    var shot = await capture(tester);
    var mean = meanInk(tester, shot, Colors.white);
    expect(mean.r, lessThan(20), reason: 'gate closed: plain');
    final plainShot = shot;

    gate.value = true;
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 300));
    shot = await capture(tester);
    expect(feetPixels(tester, shot, Colors.white), greaterThan(0));
    expect(
      diffPixels(tester, plainShot, shot),
      greaterThan(500),
      reason: 'gate open: gradient colours, not settled black',
    );

    settle.value++;
    await tester.pump();
    shot = await capture(tester);
    mean = meanInk(tester, shot, Colors.white);
    expect(mean.r, lessThan(20), reason: 'settle signal: plain');
    expect(feetPixels(tester, shot, Colors.white), greaterThan(0));
  });

  testWidgets('ticker mute defers and pauses, resume completes', (
    WidgetTester tester,
  ) async {
    final ValueNotifier<bool> gate = ValueNotifier<bool>(true);
    final ValueNotifier<int> settle = ValueNotifier<int>(0);
    addTearDown(gate.dispose);
    addTearDown(settle.dispose);
    Widget build(bool ticker) => harness(
      target: const Color(0xFFFCFCFF),
      background: Colors.black,
      gate: gate,
      settle: settle,
      tickerEnabled: ticker,
    );

    await tester.pumpWidget(build(false));
    await tester.pump(const Duration(milliseconds: 600));
    var shot = await capture(tester);
    var mean = meanInk(tester, shot, Colors.black);
    expect(
      mean.r,
      greaterThan(240),
      reason: 'muted start is deferred, sweep not burned',
    );
    final plainShot = shot;

    await tester.pumpWidget(build(true));
    await tester.pump(const Duration(milliseconds: 300));
    shot = await capture(tester);
    expect(feetPixels(tester, shot, Colors.black), greaterThan(0));
    expect(
      diffPixels(tester, plainShot, shot),
      greaterThan(500),
      reason: 'unmuted: gradient actually runs',
    );
    final runningShot = shot;

    await tester.pumpWidget(build(false));
    await tester.pump(const Duration(milliseconds: 1000));
    shot = await capture(tester);
    expect(
      diffPixels(tester, runningShot, shot),
      lessThan(50),
      reason: 'muted mid-run pauses, never snaps to settled',
    );

    await tester.pumpWidget(build(true));
    await tester.pump(const Duration(milliseconds: 2500));
    shot = await capture(tester);
    mean = meanInk(tester, shot, Colors.black);
    expect(mean.r, greaterThan(240), reason: 'resumed: settled');
    expect(feetPixels(tester, shot, Colors.black), greaterThan(0));
  });
}
