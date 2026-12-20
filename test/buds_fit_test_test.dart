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
  );
}

void main() {
  testWidgets('Samsung fit flow tutorial ready checking result',
      (WidgetTester tester) async {
    final List<int> sent = <int>[];
    Future<void> send(String command,
        {int value = 0, int left = 0, int right = 0}) async {
      expect(command, 'fitTest');
      sent.add(value);
    }

    Widget app(BudsHomeState s) => MaterialApp(
          home: Scaffold(body: FitTestBody(state: s, send: send)),
        );

    await tester.pumpWidget(app(state(wearingRight: false)));
    expect(find.text('Kiểm tra độ vừa tai của tai nghe'), findsOneWidget);
    expect(find.byType(BudsOfficialImage), findsOneWidget);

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
}
