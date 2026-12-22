import 'dart:convert';
import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/platform/livebridge_platform.dart';
import 'package:livebridge/screens/redesign/buds_official_image.dart';

BudsHomeState state(String model, String? color) {
  return BudsHomeState(
    connected: true,
    deviceName: 'Galaxy Buds',
    model: model,
    modelName: 'Galaxy Buds',
    colorName: color,
    batteryLeft: 99,
    batteryRight: 99,
    batteryCase: 90,
    chargingLeft: false,
    chargingRight: false,
    chargingCase: false,
    connectedLeft: true,
    connectedRight: true,
    wearingLeft: true,
    wearingRight: true,
    reportsCaseBattery: true,
    noiseMode: 'OFF',
    noiseModes: const <String>['ANC', 'OFF'],
    features: const <String>{},
  );
}

void main() {
  test('official image map is exact model/color, never empty color', () {
    for (final String key in BudsOfficialImage.assetByModelColor.keys) {
      expect(key.endsWith('|'), isFalse, reason: key);
      expect(key.split('|').length, 2, reason: key);
    }
    expect(
      BudsOfficialImage.assetByModelColor['BUDS3_PRO|Silver'],
      'assets/buds/galaxy-buds3-pro-silver.png.b64',
    );
    expect(
      BudsOfficialImage.assetByModelColor['BUDS4_PRO|Pink Gold'],
      'assets/buds/galaxy-buds4-pro-pink-gold.png.b64',
    );
    expect(
      BudsOfficialImage.assetByModelColor['BUDS4_PRO|Hồng Mơ'],
      'assets/buds/galaxy-buds4-pro-pink-gold.png.b64',
    );
    expect(BudsOfficialImage.assetByModelColor['BUDS3|'], isNull);
    expect(BudsOfficialImage.assetByModelColor['UNKNOWN|Black'], isNull);
  });

  test('every mapped asset exists, is in pubspec and decodes as PNG', () {
    final String pubspec = File('pubspec.yaml').readAsStringSync();
    final Set<String> assets =
        BudsOfficialImage.assetByModelColor.values.toSet();
    for (final String asset in assets) {
      expect(pubspec.contains('- $asset'), isTrue, reason: asset);
      final File file = File(asset);
      expect(file.existsSync(), isTrue, reason: asset);
      final List<int> bytes =
          base64Decode(file.readAsStringSync().replaceAll(RegExp(r'\s'), ''));
      expect(bytes.sublist(0, 8),
          <int>[0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A],
          reason: asset);
    }
  });

  testWidgets('undetected color and unknown model use neutral icon',
      (WidgetTester tester) async {
    await tester.pumpWidget(MaterialApp(
      home: Scaffold(body: BudsOfficialImage(state: state('BUDS4_PRO', null))),
    ));
    expect(find.byIcon(Icons.earbuds), findsOneWidget);

    await tester.pumpWidget(MaterialApp(
      home: Scaffold(body: BudsOfficialImage(state: state('UNKNOWN', 'Black'))),
    ));
    expect(find.byIcon(Icons.earbuds), findsOneWidget);
  });
}
