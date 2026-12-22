import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/screens/redesign/rules_network_connections_screen.dart';
import 'package:livebridge/widgets/redesign/lb_list_component.dart';

void main() {
  const channel = MethodChannel('livebridge/platform');
  final binding = TestWidgetsFlutterBinding.ensureInitialized();
  bool externalEnabled = false;
  bool permissionGranted = false;
  int deviceScans = 0;
  bool budsConnected = true;

  setUp(() {
    externalEnabled = false;
    permissionGranted = false;
    deviceScans = 0;
    budsConnected = true;
    binding.defaultBinaryMessenger.setMockMethodCallHandler(channel, (
      call,
    ) async {
      switch (call.method) {
        case 'getSmartExternalDevicesEnabled':
          return externalEnabled;
        case 'setSmartExternalDevicesEnabled':
          externalEnabled = (call.arguments as Map)['value'] as bool;
          return true;
        case 'requestBluetoothConnectPermission':
          permissionGranted = true;
          return true;
        case 'getNowBarDevices':
          deviceScans++;
          if (!permissionGranted || !budsConnected) {
            return const <Object?>[];
          }
          return const <Object?>[
            <String, Object?>{
              'key': 'buds:buds3:BUDS_3',
              'name': 'Buds3',
              'kind': 'BUDS',
              'batteryLevel': 90,
              'enabled': false,
            },
          ];
        case 'getNetworkSpeedMinThresholdBytesPerSecond':
          return 0;
        case 'getNetworkSpeedDisplayMode':
          return 'total';
        case 'getNetworkSpeedNotificationColorArgb':
          return 0xFF000000;
        default:
          return false;
      }
    });
  });

  tearDown(
    () =>
        binding.defaultBinaryMessenger.setMockMethodCallHandler(channel, null),
  );

  LbListItemData item(WidgetTester tester, String title) => tester
      .widgetList<LbListComponent>(find.byType(LbListComponent))
      .expand((list) => list.items)
      .singleWhere((item) => item.title == title);

  testWidgets(
    'turning external devices on refreshes Now Bar device list in place',
    (tester) async {
      await tester.pumpWidget(
        const MaterialApp(home: RulesNetworkConnectionsScreen()),
      );
      await tester.pumpAndSettle();
      // Round 399: external devices start OFF; the user turns
      // the toggle on themselves.
      expect(item(tester, 'External devices').toggleValue, isFalse);
      expect(item(tester, 'No connected devices right now'), isNotNull);

      item(tester, 'External devices').onToggle!(true);
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 100));

      // Round 401: Connected items are OFF by default.
      expect(item(tester, 'Buds3').toggleValue, isFalse);
      expect(deviceScans, greaterThan(1));

      // Let the remaining refresh retries finish.
      await tester.pump(const Duration(seconds: 5));
      await tester.pumpWidget(const SizedBox.shrink());
    },
  );

  testWidgets(
    'Buds connecting later appears in list while master toggle stays on',
    (tester) async {
      budsConnected = false;
      await tester.pumpWidget(
        const MaterialApp(home: RulesNetworkConnectionsScreen()),
      );
      await tester.pumpAndSettle();
      item(tester, 'External devices').onToggle!(true);
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 100));
      expect(item(tester, 'No connected devices right now'), isNotNull);

      budsConnected = true;
      await tester.pump(const Duration(seconds: 2));
      await tester.pump();
      expect(item(tester, 'Buds3').toggleValue, isFalse);
      await tester.pumpWidget(const SizedBox.shrink());
    },
  );
}
