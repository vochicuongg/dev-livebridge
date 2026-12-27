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
  bool watchConnected = false;
  bool headphonesConnected = false;
  final List<Object?> themeColorCalls = <Object?>[];
  int batteryWidgetBinds = 0;

  setUp(() {
    externalEnabled = false;
    permissionGranted = false;
    deviceScans = 0;
    budsConnected = true;
    watchConnected = false;
    headphonesConnected = false;
    themeColorCalls.clear();
    batteryWidgetBinds = 0;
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
          if (!permissionGranted ||
              (!budsConnected && !watchConnected && !headphonesConnected)) {
            return const <Object?>[];
          }
          return <Object?>[
            if (watchConnected)
              const <String, Object?>{
                'key': 'watch:fe',
                'name': 'Watch FE',
                'kind': 'WATCH',
                'batteryLevel': 38,
                'enabled': true,
                'themeColorArgb': 0xFF383D42,
                'deviceThemeColorArgb': 0xFF383D42,
              },
            if (headphonesConnected)
              const <String, Object?>{
                'key': 'headphones:soundcore r50i',
                'name': 'soundcore R50i',
                'kind': 'HEADPHONES',
                'batteryLevel': 82,
                'enabled': true,
                'themeColorArgb': 0xFFFFFFFF,
                'themeColorIsUserChoice': true,
              },
            if (budsConnected)
              const <String, Object?>{
              'key': 'buds:buds3:BUDS_3',
              'name': 'Buds3',
              'kind': 'BUDS',
              'batteryLevel': 90,
              'enabled': false,
            },
          ];
        case 'setNowBarDeviceThemeColor':
          themeColorCalls.add(call.arguments);
          return true;
        case 'getSamsungBatteryWidgetStatus':
          return 'ready';
        case 'requestSamsungBatteryWidgetBind':
          batteryWidgetBinds++;
          return true;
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
      expect(find.text('No connected devices right now'), findsNothing);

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
      expect(find.text('No connected devices right now'), findsNothing);

      budsConnected = true;
      await tester.pump(const Duration(seconds: 2));
      await tester.pump();
      expect(item(tester, 'Buds3').toggleValue, isFalse);
      await tester.pumpWidget(const SizedBox.shrink());
    },
  );

  testWidgets('Watch and Buds render as separate islands', (tester) async {
    externalEnabled = true;
    permissionGranted = true;
    watchConnected = true;
    await tester.pumpWidget(
      const MaterialApp(home: RulesNetworkConnectionsScreen()),
    );
    await tester.pumpAndSettle();

    final lists = tester
        .widgetList<LbListComponent>(find.byType(LbListComponent))
        .map((list) => list.items.map((item) => item.title).toList())
        .toList();
    expect(
      lists.any(
        (titles) =>
            titles.contains('Watch FE') &&
            titles.contains('Màu Now Bar đồng hồ') &&
            titles.contains('Pin qua widget Samsung') &&
            !titles.contains('Buds3'),
      ),
      isTrue,
    );
    expect(
      lists.any(
        (titles) =>
            titles.contains('Buds3') &&
            titles.contains('Tùy chỉnh Galaxy Buds') &&
            !titles.contains('Watch FE'),
      ),
      isTrue,
    );

    await tester.ensureVisible(find.byTooltip('Làm mới pin đồng hồ'));
    await tester.tap(find.byTooltip('Làm mới pin đồng hồ'));
    await tester.pump(const Duration(milliseconds: 100));
    expect(batteryWidgetBinds, 1);
    await tester.pump(const Duration(seconds: 1));
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('master off and disconnected devices hide islands',
      (tester) async {
    externalEnabled = true;
    permissionGranted = true;
    watchConnected = true;
    await tester.pumpWidget(
      const MaterialApp(home: RulesNetworkConnectionsScreen()),
    );
    await tester.pumpAndSettle();
    expect(find.text('Watch FE'), findsWidgets);
    expect(find.text('Buds3'), findsWidgets);

    // Buds disconnects: its island disappears, Watch stays.
    budsConnected = false;
    await tester.pump(const Duration(seconds: 2));
    await tester.pump();
    expect(find.text('Buds3'), findsNothing);
    expect(find.text('Tùy chỉnh Galaxy Buds'), findsNothing);
    expect(find.text('Watch FE'), findsWidgets);

    // Master off: every island hides, toggle stays reachable.
    item(tester, 'External devices').onToggle!(false);
    await tester.pump();
    expect(find.text('Watch FE'), findsNothing);
    expect(find.text('Pin qua widget Samsung'), findsNothing);
    expect(item(tester, 'External devices').toggleValue, isFalse);

    // Master back on rescans and shows connected Watch.
    item(tester, 'External devices').onToggle!(true);
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 100));
    expect(find.text('Watch FE'), findsWidgets);
    await tester.pump(const Duration(seconds: 5));
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('Tai nghe khác island carries custom colour row',
      (tester) async {
    externalEnabled = true;
    permissionGranted = true;
    budsConnected = false;
    headphonesConnected = true;
    await tester.pumpWidget(
      const MaterialApp(home: RulesNetworkConnectionsScreen()),
    );
    await tester.pumpAndSettle();

    final lists = tester
        .widgetList<LbListComponent>(find.byType(LbListComponent))
        .map((list) => list.items.map((item) => item.title).toList())
        .toList();
    expect(
      lists.any(
        (titles) =>
            titles.contains('soundcore R50i') &&
            titles.contains('Màu Now Bar tai nghe khác') &&
            !titles.contains('Tùy chỉnh Galaxy Buds'),
      ),
      isTrue,
    );
    // The stored white custom colour is reported truthfully.
    expect(
      item(tester, 'Màu Now Bar tai nghe khác').subtitle,
      contains('#FFFFFF'),
    );

    // Picking a colour stores it against the headphones key.
    item(tester, 'Màu Now Bar tai nghe khác').onTap!();
    await tester.pumpAndSettle();
    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();
    expect(themeColorCalls, hasLength(1));
    final Map<dynamic, dynamic> args =
        themeColorCalls.single! as Map<dynamic, dynamic>;
    expect(args['key'], 'headphones:soundcore r50i');
    expect(args['colorArgb'], 0xFFFFFFFF);
    await tester.pumpWidget(const SizedBox.shrink());
  });
}
