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
      'assets/buds/galaxy-buds3-pro-silver.webp.b64',
    );
    expect(
      BudsOfficialImage.assetByModelColor['BUDS4_PRO|Pink Gold'],
      'assets/buds/galaxy-buds4-pro-pink-gold.webp.b64',
    );
    expect(
      BudsOfficialImage.assetByModelColor['BUDS4_PRO|Hồng Mơ'],
      'assets/buds/galaxy-buds4-pro-pink-gold.webp.b64',
    );
    expect(BudsOfficialImage.assetByModelColor['BUDS3|'], isNull);
    expect(BudsOfficialImage.assetByModelColor['UNKNOWN|Black'], isNull);
  });

  test('every mapped asset exists, is in pubspec and decodes as WebP', () {
    final String pubspec = File('pubspec.yaml').readAsStringSync();
    final Set<String> assets = <String>{
      ...BudsOfficialImage.assetByModelColor.values,
      ...BudsOfficialImage.defaultAssetByModel.values,
    };
    for (final String asset in assets) {
      expect(pubspec.contains('- $asset'), isTrue, reason: asset);
      final File file = File(asset);
      expect(file.existsSync(), isTrue, reason: asset);
      final List<int> bytes =
          base64Decode(file.readAsStringSync().replaceAll(RegExp(r'\s'), ''));
      expect(String.fromCharCodes(bytes.sublist(0, 4)), 'RIFF',
          reason: asset);
      expect(String.fromCharCodes(bytes.sublist(8, 12)), 'WEBP',
          reason: asset);
    }
  });

  test('known real model without proven color uses its own photo', () {
    const List<String> models = <String>[
      'BUDS',
      'BUDS_PLUS',
      'BUDS_LIVE',
      'BUDS_PRO',
      'BUDS2',
      'BUDS2_PRO',
      'BUDS_FE',
      'BUDS_CORE',
      'BUDS3',
      'BUDS3_PRO',
      'BUDS3_FE',
      'BUDS4',
      'BUDS4_PRO',
    ];
    expect(BudsOfficialImage.defaultAssetByModel.keys.toSet(),
        models.toSet());
    for (final String model in models) {
      expect(BudsOfficialImage.assetFor(model, null), isNotNull,
          reason: model);
      expect(BudsOfficialImage.assetFor(model, 'Unmapped colour'),
          BudsOfficialImage.defaultAssetByModel[model],
          reason: model);
    }
    // Exact detected colour still wins over the representative.
    expect(BudsOfficialImage.assetFor('BUDS_PRO', 'Phantom Violet'),
        'assets/buds/galaxy-buds-pro-phantom-violet.webp.b64');
    expect(BudsOfficialImage.assetFor('UNKNOWN', 'Black'), isNull);
    expect(BudsOfficialImage.assetFor(null, null), isNull);
  });

  testWidgets('real Buds Pro without proven color renders its photo',
      (WidgetTester tester) async {
    await tester.pumpWidget(MaterialApp(
      home: Scaffold(
        body: Column(
          children: <Widget>[
            BudsOfficialImage(state: state('BUDS_PRO', null)),
            BudsOfficialImage(
              state: state('BUDS_PRO', null),
              ear: 'left',
            ),
            BudsOfficialImage(
              state: state('BUDS_PRO', null),
              ear: 'right',
            ),
          ],
        ),
      ),
    ));
    await tester.runAsync(
      () => Future<void>.delayed(const Duration(milliseconds: 100)),
    );
    await tester.pump();
    expect(find.byIcon(Icons.earbuds), findsNothing);
    expect(find.byType(Image), findsOneWidget);
    expect(find.byType(CustomPaint), findsWidgets);
  });

  testWidgets('all 13 pair photos decode without aspect stretching',
      (WidgetTester tester) async {
    for (final String model
        in BudsOfficialImage.defaultAssetByModel.keys) {
      await tester.pumpWidget(MaterialApp(
        home: Scaffold(body: BudsOfficialImage(state: state(model, null))),
      ));
      await tester.runAsync(
        () => Future<void>.delayed(const Duration(milliseconds: 100)),
      );
      await tester.pump();

      final Image image = tester.widget<Image>(find.byType(Image));
      expect(image.fit, BoxFit.contain, reason: model);
      expect(image.cacheWidth, isNotNull, reason: model);
      // Round 602: a cacheHeight here resized the decoded
      // bitmap to the 150x100 hero box, stretching every
      // model whose official photo has another aspect ratio.
      expect(image.cacheHeight, isNull, reason: model);
    }
  });

  testWidgets('unknown model uses neutral icon',
      (WidgetTester tester) async {
    await tester.pumpWidget(MaterialApp(
      home: Scaffold(body: BudsOfficialImage(state: state('UNKNOWN', 'Black'))),
    ));
    expect(find.byIcon(Icons.earbuds), findsOneWidget);
  });
}
