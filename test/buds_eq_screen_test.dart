import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/screens/redesign/buds_eq_screen.dart';

const MethodChannel _channel = MethodChannel('livebridge/platform');

const List<List<int>> _presetBands = <List<int>>[
  <int>[0, 0, 0, 0, 0, 0, 0, 0, 0],
  <int>[6, 5, 1, -1, -2, -1, 0, 1, 0],
  <int>[1, 3, 4, 2, 0, 0, 0, -3, -5],
  <int>[4, 3, 2, 1, 0, 1, 2, 3, 4],
  <int>[-2, -1, 0, 1, 2, 3, 4, 5, 6],
  <int>[-5, -3, 0, 0, 0, 2, 4, 3, 1],
];

Map<String, Object?> eqState({
  required bool connected,
  required int? preset,
  bool confirmed = true,
  String? error,
}) {
  return <String, Object?>{
    'supported': true,
    'connected': connected,
    'bands': preset == null
        ? null
        : preset == 6
        ? const <int>[6, 5, 1, -1, -2, -1, 0, 1, 0]
        : _presetBands[preset],
    'presetBands': _presetBands,
    'savedBands': const <int>[6, 5, 1, -1, -2, -1, 0, 1, 0],
    'preset': preset,
    'enabled': true,
    'ownership': true,
    'confirmed': confirmed,
    'error': error,
    'deviceName': 'Buds3 của Chí Cường',
  };
}

Color pillColor(WidgetTester tester, String label) {
  final Finder container = find.ancestor(
    of: find.text(label),
    matching: find.byType(Container),
  );
  final Container widget = tester.widget<Container>(container.first);
  return (widget.decoration! as BoxDecoration).color!;
}

Future<void> pumpEq(WidgetTester tester, String modelName) async {
  tester.view.physicalSize = const Size(1080, 2640);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);
  await tester.pumpWidget(
    MaterialApp(
      home: BudsEqScreen(customEq: true, presetCount: 6, modelName: modelName),
    ),
  );
  await tester.pump();
  await tester.pump(const Duration(milliseconds: 50));
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  tearDown(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(_channel, null);
  });

  testWidgets('degraded refresh keeps Smooth and tap still switches', (
    WidgetTester tester,
  ) async {
    int getCalls = 0;
    final List<int?> applied = <int?>[];
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(_channel, (MethodCall call) async {
          switch (call.method) {
            case 'getBudsEqState':
              getCalls++;
              if (getCalls == 1) {
                return eqState(connected: true, preset: 2);
              }
              // Session reconnecting: native used to report
              // preset=null here and erase the selection.
              return eqState(
                connected: false,
                preset: null,
                confirmed: false,
                error: 'no_session',
              );
            case 'applyBudsEqPreset':
              final Map<dynamic, dynamic> args =
                  call.arguments as Map<dynamic, dynamic>;
              applied.add((args['preset'] as num?)?.toInt());
              return eqState(
                connected: true,
                preset: applied.last,
                confirmed: false,
              );
            default:
              return null;
          }
        });

    await pumpEq(tester, 'Galaxy Buds3 degraded');
    expect(pillColor(tester, 'Mượt'), const Color(0xFF2E7CF6));
    expect(find.text('+4'), findsOneWidget);

    await tester.tap(find.text('Động'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 50));

    expect(applied, <int?>[3]);
    expect(pillColor(tester, 'Động'), const Color(0xFF2E7CF6));
    expect(pillColor(tester, 'Mượt'), const Color(0xFF3A3A3C));
    // Dynamic slider values replaced Smooth values.
    expect(find.text('+4'), findsNWidgets(2));
    expect(find.text('-5'), findsNothing);
    // Drain the reconnect retry timer.
    await tester.pump(const Duration(milliseconds: 800));
  });

  testWidgets('rapid preset taps send first then latest only', (
    WidgetTester tester,
  ) async {
    final List<int?> applied = <int?>[];
    final Completer<Map<String, Object?>> first =
        Completer<Map<String, Object?>>();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(_channel, (MethodCall call) async {
          switch (call.method) {
            case 'getBudsEqState':
              return eqState(connected: true, preset: 2);
            case 'applyBudsEqPreset':
              final Map<dynamic, dynamic> args =
                  call.arguments as Map<dynamic, dynamic>;
              final int? preset = (args['preset'] as num?)?.toInt();
              applied.add(preset);
              if (applied.length == 1) return first.future;
              return eqState(connected: true, preset: preset);
            default:
              return null;
          }
        });

    await pumpEq(tester, 'Galaxy Buds3 rapid');
    await tester.tap(find.text('Tăng âm trầm'));
    await tester.pump();
    await tester.tap(find.text('Rõ'));
    await tester.pump();
    await tester.tap(find.text('Tăng âm bổng'));
    await tester.pump();

    // Latest tap paints immediately; intermediate Rõ is
    // coalesced away instead of queueing behind ACK waits.
    expect(pillColor(tester, 'Tăng âm bổng'), const Color(0xFF2E7CF6));
    expect(applied, <int?>[1]);

    first.complete(eqState(connected: true, preset: 1));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 50));

    expect(applied, <int?>[1, 5]);
    expect(pillColor(tester, 'Tăng âm bổng'), const Color(0xFF2E7CF6));
    expect(find.text('-5'), findsOneWidget);
  });

  testWidgets('custom restores saved bands after preset sequence', (
    WidgetTester tester,
  ) async {
    final List<String> calls = <String>[];
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(_channel, (MethodCall call) async {
          switch (call.method) {
            case 'getBudsEqState':
              return eqState(connected: true, preset: 2);
            case 'applyBudsEqPreset':
              calls.add('preset');
              return eqState(connected: true, preset: 0);
            case 'applyBudsEq':
              calls.add('custom');
              return eqState(connected: true, preset: 6);
            default:
              return null;
          }
        });

    await pumpEq(tester, 'Galaxy Buds3 custom');
    await tester.tap(find.text('Cân bằng'));
    await tester.pump(const Duration(milliseconds: 50));
    await tester.tap(find.text('Tùy chỉnh'));
    await tester.pump(const Duration(milliseconds: 50));

    expect(calls, <String>['preset', 'custom']);
    expect(pillColor(tester, 'Tùy chỉnh'), const Color(0xFF2E7CF6));
    expect(find.text('+6'), findsOneWidget);
    expect(find.text('+5'), findsOneWidget);
  });

  testWidgets('slider in preset cannot switch or overwrite Custom', (
    WidgetTester tester,
  ) async {
    int customCalls = 0;
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(_channel, (MethodCall call) async {
          switch (call.method) {
            case 'getBudsEqState':
              return eqState(connected: true, preset: 2);
            case 'applyBudsEq':
              customCalls++;
              return eqState(connected: true, preset: 6);
            default:
              return null;
          }
        });
    await pumpEq(tester, 'Galaxy Buds3 preset slider guard');
    await tester.drag(find.text('+4').first, const Offset(0, -120));
    await tester.pump(const Duration(milliseconds: 50));
    expect(customCalls, 0);
    expect(pillColor(tester, 'Mượt'), const Color(0xFF2E7CF6));
    expect(pillColor(tester, 'Tùy chỉnh'), const Color(0xFF3A3A3C));
  });

  testWidgets('preset from Custom stays selected on transient error', (
    WidgetTester tester,
  ) async {
    int customCalls = 0;
    final List<int?> applied = <int?>[];
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(_channel, (MethodCall call) async {
          switch (call.method) {
            case 'getBudsEqState':
              return eqState(connected: true, preset: 6);
            case 'applyBudsEqPreset':
              final Map<dynamic, dynamic> args =
                  call.arguments as Map<dynamic, dynamic>;
              applied.add((args['preset'] as num?)?.toInt());
              // Native saved the tap for reconnect reapply
              // but the socket write failed this time.
              return eqState(
                connected: false,
                preset: 6,
                confirmed: false,
                error: applied.length == 1
                    ? 'write_failed'
                    : 'no_session',
              );
            case 'applyBudsEq':
              customCalls++;
              return eqState(connected: true, preset: 6);
            default:
              return null;
          }
        });
    await pumpEq(tester, 'Galaxy Buds3 preset transient error');
    expect(pillColor(tester, 'Tùy chỉnh'), const Color(0xFF2E7CF6));

    await tester.tap(find.text('Mượt'));
    await tester.pump(const Duration(milliseconds: 50));
    expect(applied, <int?>[2]);
    expect(pillColor(tester, 'Mượt'), const Color(0xFF2E7CF6));
    expect(pillColor(tester, 'Tùy chỉnh'), const Color(0xFF3A3A3C));

    // Slider locked in preset: no Custom write, mode kept.
    await tester.drag(find.text('+4').first, const Offset(0, -120));
    await tester.pump(const Duration(milliseconds: 50));
    expect(customCalls, 0);
    expect(pillColor(tester, 'Mượt'), const Color(0xFF2E7CF6));

    await tester.tap(find.text('Động'));
    await tester.pump(const Duration(milliseconds: 50));
    expect(applied, <int?>[2, 3]);
    expect(pillColor(tester, 'Động'), const Color(0xFF2E7CF6));
    expect(customCalls, 0);
  });
}
