import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/platform/livebridge_platform.dart';
import 'package:livebridge/screens/redesign/buds_feature_screens.dart';

BudsHomeState state({
  String model = 'BUDS3',
  String touchProfile = 'PINCH',
  Set<String> features = const <String>{},
  bool spotify = false,
  bool mindfulness = false,
  bool interpreter = false,
}) {
  return BudsHomeState(
    connected: true,
    deviceName: 'Galaxy Buds',
    model: model,
    modelName: 'Galaxy Buds',
    manualCode: model == 'UNKNOWN' ? null : 'SM-R530',
    touchProfile: touchProfile,
    batteryLeft: 90,
    batteryRight: 90,
    batteryCase: 80,
    chargingLeft: false,
    chargingRight: false,
    chargingCase: false,
    sessionConnected: true,
    reportsCaseBattery: true,
    noiseMode: 'OFF',
    noiseModes: const <String>['ANC', 'OFF'],
    features: features,
    spotifyAvailable: spotify,
    mindfulnessAvailable: mindfulness,
    interpreterAvailable: interpreter,
  );
}

Future<BudsHomeState> send(
  String command, {
  int value = 0,
  int left = 0,
  int right = 0,
}) async => state();

void main() {
  testWidgets('audio page shows only catalogued controls', (
    WidgetTester tester,
  ) async {
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: SingleChildScrollView(
            child: audioBody(
              state(
                features: const <String>{
                  'AUDIO',
                  'SOUND_BALANCE',
                  'ONE_EAR_NOISE',
                },
              ),
              send,
            ),
          ),
        ),
      ),
    );
    expect(find.text('Nhận diện giọng nói'), findsNothing);
    expect(find.text('Adaptive EQ'), findsNothing);
    expect(find.text('Điều khiển tiếng ồn một tai'), findsOneWidget);
    expect(find.text('Cân bằng âm thanh trái / phải'), findsOneWidget);
    expect(find.textContaining('360 audio'), findsNothing);
  });

  testWidgets('tap touch page hides call and pinch-only actions', (
    WidgetTester tester,
  ) async {
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: SingleChildScrollView(
            child: touchControlsBody(
              state(
                model: 'BUDS2',
                touchProfile: 'STANDARD_TAP',
                features: const <String>{'TOUCH_CONTROLS'},
                spotify: true,
              ),
              send,
            ),
          ),
        ),
      ),
    );
    expect(find.textContaining('Cuộc gọi:'), findsNothing);
    expect(find.textContaining('Vuốt lên/xuống'), findsNothing);
    expect(find.text('Giữ tai trái'), findsOneWidget);
  });

  testWidgets('audio body has no Samsung delegation', (
    WidgetTester tester,
  ) async {
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: audioBody(
            state(
              features: const <String>{
                'AUDIO',
                'HEARING_ENHANCEMENTS',
                'AUDIO_360',
              },
            ),
            send,
          ),
        ),
      ),
    );
    expect(find.textContaining('360 audio'), findsNothing);
    expect(find.textContaining('Hearing enhancements'), findsNothing);
    expect(find.text('Mở ứng dụng Samsung'), findsNothing);
  });

  testWidgets('unknown about has no rename manual or reset', (
    WidgetTester tester,
  ) async {
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: aboutBody(
            state(
              model: 'UNKNOWN',
              touchProfile: 'STANDARD_TAP',
              features: const <String>{'ABOUT'},
            ),
            send,
          ),
        ),
      ),
    );
    expect(find.text('Đổi tên tai nghe'), findsNothing);
    expect(find.textContaining('Hướng dẫn sử dụng'), findsNothing);
    expect(find.text('Đặt lại tai nghe'), findsNothing);
  });
}
