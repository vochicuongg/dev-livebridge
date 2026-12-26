import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/platform/livebridge_platform.dart';
import 'package:livebridge/screens/redesign/buds_feature_screens.dart';
import 'package:livebridge/screens/redesign/buds_home_screen.dart';

BudsHomeState state({
  String model = 'BUDS3',
  String touchProfile = 'PINCH',
  Set<String> features = const <String>{},
  bool spotify = false,
  bool mindfulness = false,
  bool interpreter = false,
  bool featureCommandSent = true,
  bool featureCommandSaved = false,
  bool simulatorEnabled = false,
  bool spatialAudio = false,
  bool spatialSupported = false,
  bool headTrackingAvailable = false,
  bool? gyroBiasPresent,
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
    featureCommandSent: featureCommandSent,
    featureCommandSaved: featureCommandSaved,
    simulatorEnabled: simulatorEnabled,
    spatialAudio: spatialAudio,
    spatialSupported: spatialSupported,
    headTrackingAvailable: headTrackingAvailable,
    gyroBiasPresent: gyroBiasPresent,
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
    // Round 613: no TOUCH_LOCK feature, no lock row.
    expect(find.text('Khóa cảm ứng'), findsNothing);
  });

  testWidgets('pinch touch page has no touch lock row', (
    WidgetTester tester,
  ) async {
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: SingleChildScrollView(
            child: touchControlsBody(
              state(features: const <String>{'TOUCH_CONTROLS'}),
              send,
            ),
          ),
        ),
      ),
    );
    expect(find.text('Điều khiển media'), findsOneWidget);
    expect(find.text('Khóa cảm ứng'), findsNothing);
  });

  testWidgets('tap touch page keeps official touch lock row', (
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
                features: const <String>{'TOUCH_CONTROLS', 'TOUCH_LOCK'},
              ),
              send,
            ),
          ),
        ),
      ),
    );
    expect(find.text('Khóa cảm ứng'), findsOneWidget);
  });

  test('touch entry subtitle advertises lock only with TOUCH_LOCK', () {
    // Round 614: pinch models have no lock row, so the home
    // entry must not promise khóa cảm ứng either.
    expect(
      budsTouchControlsSubtitle(
        state(features: const <String>{'TOUCH_CONTROLS'}),
      ),
      isNot(contains('khóa cảm ứng')),
    );
    expect(
      budsTouchControlsSubtitle(
        state(
          model: 'BUDS2',
          touchProfile: 'STANDARD_TAP',
          features: const <String>{'TOUCH_CONTROLS', 'TOUCH_LOCK'},
        ),
      ),
      contains('khóa cảm ứng'),
    );
  });

  test('refused command feedback never claims it was saved', () {
    // Round 614: refused (not sent, not saved) — e.g.
    // touchLock on a pinch model — must not say "đã lưu".
    final String? refused = budsFeatureCommandFeedback(
      'touchLock',
      state(featureCommandSent: false, featureCommandSaved: false),
    );
    expect(refused, isNotNull);
    expect(refused, isNot(contains('Đã lưu')));
    expect(refused, contains('chưa được lưu'));
    // Allowed setting with no live session really was saved.
    expect(
      budsFeatureCommandFeedback(
        'mediaControls',
        state(featureCommandSent: false, featureCommandSaved: true),
      ),
      contains('Đã lưu cài đặt'),
    );
    // Sent commands and one-shot failures keep their wording.
    expect(budsFeatureCommandFeedback('touchLock', state()), isNull);
    expect(
      budsFeatureCommandFeedback('findStart', state(featureCommandSent: false)),
      contains('Chưa gửi được lệnh'),
    );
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

  testWidgets('spatial off stays possible when phone gate closes', (
    WidgetTester tester,
  ) async {
    final List<String> sent = <String>[];
    Future<BudsHomeState> recordingSend(
      String command, {
      int value = 0,
      int left = 0,
      int right = 0,
    }) async {
      sent.add('$command=$value');
      return state();
    }

    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: SingleChildScrollView(
            child: spatialBody(
              state(spatialAudio: true, spatialSupported: false),
              recordingSend,
            ),
          ),
        ),
      ),
    );
    // Round 615: gate closed but switch is on, so the
    // user can still turn 360 off; the note must not
    // promise Samsung-internal Dolby/SoundAlive access.
    await tester.tap(find.byType(Switch).first);
    await tester.pump();
    expect(sent, contains('spatialAudio=0'));
    expect(find.textContaining('có thể bị chặn'), findsOneWidget);
  });

  testWidgets('spatial page hides gyro calibration like Samsung', (
    WidgetTester tester,
  ) async {
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: SingleChildScrollView(
            child: spatialBody(
              state(
                spatialAudio: true,
                spatialSupported: true,
                headTrackingAvailable: true,
                gyroBiasPresent: true,
              ),
              send,
            ),
          ),
        ),
      ),
    );
    // Round 619: calibration stays internal/native; the
    // 360 page only shows the official user controls.
    expect(find.text('Âm thanh 360'), findsOneWidget);
    expect(find.text('Theo dõi đầu'), findsOneWidget);
    expect(find.text('Hiệu chuẩn con quay'), findsNothing);
    expect(find.textContaining('dữ liệu hiệu chuẩn'), findsNothing);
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
