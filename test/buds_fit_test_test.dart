import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/platform/livebridge_platform.dart';
import 'package:livebridge/screens/redesign/buds_feature_screens.dart';
import 'package:livebridge/screens/redesign/buds_official_image.dart';

BudsHomeState state({
  bool wearingLeft = true,
  bool wearingRight = true,
  int fitLeft = -1,
  int fitRight = -1,
  int fitAt = 0,
  bool sent = true,
}) {
  return BudsHomeState(
    connected: true,
    deviceName: 'Buds3 của Chí Cường',
    model: 'BUDS3',
    modelName: 'Galaxy Buds3',
    colorName: 'Silver',
    batteryLeft: 99,
    batteryRight: 99,
    batteryCase: 90,
    chargingLeft: false,
    chargingRight: false,
    chargingCase: false,
    connectedLeft: true,
    connectedRight: true,
    wearingLeft: wearingLeft,
    wearingRight: wearingRight,
    reportsCaseBattery: true,
    noiseMode: 'OFF',
    noiseModes: const <String>['ANC', 'OFF'],
    features: const <String>{'FIT_TEST'},
    fitResultLeft: fitLeft,
    fitResultRight: fitRight,
    fitResultAtMs: fitAt,
    featureCommandSent: sent,
  );
}

void main() {
  testWidgets('Samsung fit flow tutorial ready checking result',
      (WidgetTester tester) async {
    final List<int> sent = <int>[];
    Future<BudsHomeState> send(String command,
        {int value = 0, int left = 0, int right = 0}) async {
      expect(command, 'fitTest');
      sent.add(value);
      return state();
    }

    Widget app(BudsHomeState s) => MaterialApp(
          home: Scaffold(body: FitTestBody(state: s, send: send)),
        );

    await tester.pumpWidget(app(state(wearingRight: false)));
    expect(find.text('Kiểm tra độ vừa tai của tai nghe'), findsOneWidget);
    // Round 331: tutorial is two separate earbuds, L and R,
    // not the pair PNG.
    expect(find.byType(BudsOfficialImage), findsNWidgets(2));
    expect(find.text('L'), findsOneWidget);
    expect(find.text('R'), findsOneWidget);
    // Round 332: each label is centred under its earbud box.
    final Finder images = find.byType(BudsOfficialImage);
    expect(tester.getCenter(find.text('L')).dx,
        closeTo(tester.getCenter(images.at(0)).dx, 0.5));
    expect(tester.getCenter(find.text('R')).dx,
        closeTo(tester.getCenter(images.at(1)).dx, 0.5));

    await tester.tap(find.text('Bắt đầu'));
    await tester.pump();
    expect(find.text('Đến nơi yên tĩnh và đeo tai nghe vào'),
        findsOneWidget);
    expect(find.text('Trong tai'), findsOneWidget);
    expect(find.text('Không trong tai'), findsOneWidget);
    expect(find.byType(BudsOfficialImage), findsNWidgets(2));
    expect(sent, isEmpty);

    await tester.pumpWidget(app(state()));
    await tester.tap(find.text('Tiếp theo'));
    await tester.pump();
    expect(find.text('Giữ tai nghe trong tai'), findsOneWidget);
    expect(sent, <int>[1]);

    // Early result is held until the 4 s progress finishes.
    await tester.pumpWidget(app(state(fitLeft: 1, fitRight: 0, fitAt: 2)));
    await tester.pump(const Duration(seconds: 2));
    expect(find.text('Giữ tai nghe trong tai'), findsOneWidget);
    await tester.pump(const Duration(seconds: 3));
    expect(find.text('Tai trái vừa, tai phải chưa vừa'), findsOneWidget);
    expect(find.text('Vừa tai'), findsOneWidget);
    expect(find.text('Chưa vừa'), findsOneWidget);
    expect(find.text('Thử lại'), findsOneWidget);
    expect(sent, <int>[1, 0]);
  });

  testWidgets('wearing flicker does not cancel, result still lands',
      (WidgetTester tester) async {
    final List<int> sent = <int>[];
    Future<BudsHomeState> send(String command,
        {int value = 0, int left = 0, int right = 0}) async {
      sent.add(value);
      return state();
    }

    Widget app(BudsHomeState s) => MaterialApp(
          home: Scaffold(body: FitTestBody(state: s, send: send)),
        );

    await tester.pumpWidget(app(state()));
    await tester.tap(find.text('Bắt đầu'));
    await tester.pump();
    expect(find.text('Giữ tai nghe trong tai'), findsOneWidget);
    expect(sent, <int>[1]);

    // One flickered wearing=false event, then recovery:
    // the test must keep running and must not send stop.
    await tester.pumpWidget(app(state(wearingRight: false)));
    await tester.pump(const Duration(milliseconds: 400));
    await tester.pumpWidget(app(state()));
    await tester.pump(const Duration(seconds: 1));
    expect(find.text('Giữ tai nghe trong tai'), findsOneWidget);
    expect(sent, <int>[1]);

    // Result arriving together with a wearing flicker is
    // shown, not discarded.
    await tester.pumpWidget(
        app(state(wearingRight: false, fitLeft: 1, fitRight: 1, fitAt: 5)));
    await tester.pump(const Duration(seconds: 4));
    expect(find.text('Bạn đã đeo vừa tai'), findsOneWidget);
    expect(sent, <int>[1, 0]);
  });

  testWidgets('unsent start retries once then reports, no fake checking',
      (WidgetTester tester) async {
    int starts = 0;
    Future<BudsHomeState> send(String command,
        {int value = 0, int left = 0, int right = 0}) async {
      if (value == 1) starts++;
      return state(sent: false);
    }

    await tester.pumpWidget(MaterialApp(
      home: Scaffold(body: FitTestBody(state: state(), send: send)),
    ));
    await tester.tap(find.text('Bắt đầu'));
    await tester.pump();
    expect(find.text('Giữ tai nghe trong tai'), findsOneWidget);
    await tester.pump(const Duration(milliseconds: 1600));
    await tester.pump();
    expect(starts, 2);
    expect(find.text('Kiểm tra độ vừa tai của tai nghe'), findsOneWidget);
  });
}
