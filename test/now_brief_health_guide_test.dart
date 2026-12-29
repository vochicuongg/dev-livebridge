import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/l10n/app_strings.dart';

void main() {
  group('F83 Samsung Health connect guide', () {
    test('guide route is Samsung Health settings in vi/en/ru', () {
      final AppStrings vi = AppStrings(locale: const Locale('vi'));
      final AppStrings en = AppStrings(locale: const Locale('en'));
      final AppStrings ru = AppStrings(locale: const Locale('ru'));

      expect(vi.nowBriefHealthGuideTitle, 'Kết nối Samsung Health');
      expect(
        vi.nowBriefHealthGuideBody,
        contains('Cài đặt → Kết nối sức khỏe'),
      );
      expect(vi.nowBriefHealthGuideBody, contains('Chọn LiveBridge'));
      expect(vi.nowBriefHealthGuideBody, contains('cho phép tất cả'));

      expect(en.nowBriefHealthGuideTitle, 'Connect Samsung Health');
      expect(en.nowBriefHealthGuideBody, contains('Settings → Health Connect'));
      expect(en.nowBriefHealthGuideBody, contains('Choose LiveBridge'));
      expect(en.nowBriefHealthGuideBody, contains('allow all'));

      expect(ru.nowBriefHealthGuideTitle, 'Подключение Samsung Health');
      expect(
        ru.nowBriefHealthGuideBody,
        contains('Настройки → Health Connect'),
      );
      expect(ru.nowBriefHealthGuideBody, contains('Выберите LiveBridge'));
      expect(ru.nowBriefHealthGuideBody, contains('разрешите всё'));
    });

    test('no Health Connect open button or route remains', () {
      final String screen = File(
        'lib/screens/redesign/now_brief_screen.dart',
      ).readAsStringSync();
      final String strings = File(
        'lib/l10n/app_strings.dart',
      ).readAsStringSync();
      final String platform = File(
        'lib/platform/livebridge_platform.dart',
      ).readAsStringSync();
      final String health = File(
        'android/app/src/main/kotlin/com/appsfolder/livebridge/'
        'liveupdate/NowBriefHealth.kt',
      ).readAsStringSync();

      for (final String source in <String>[screen, strings, platform, health]) {
        expect(source, isNot(contains('openNowBriefHealthPermissions')));
        expect(source, isNot(contains('nowBriefHealthOpenConnect')));
        expect(source, isNot(contains('Mở Health Connect')));
        expect(source, isNot(contains('Open Health Connect')));
      }
      // The only destination left in the guide.
      expect(screen, contains('LiveBridgePlatform.openSamsungHealth()'));
    });

    test('shared-data health card has no visible open button', () {
      final String screen = File(
        'lib/screens/redesign/now_brief_screen.dart',
      ).readAsStringSync();
      final String strings = File(
        'lib/l10n/app_strings.dart',
      ).readAsStringSync();

      // REA found native card tap/deep-link behaviour but
      // no visible tap-to-open label/button in the health
      // resources/layouts, so the clone must not invent one.
      expect(screen, isNot(contains('nowBriefHealthTapHint')));
      expect(strings, isNot(contains('nowBriefHealthTapHint')));
      expect(strings, isNot(contains('Chạm để mở Samsung Health')));
      expect(strings, isNot(contains('Tap to open Samsung Health')));
      expect(screen, contains("if (state != 'ok')"));
      // Whole-card tap into Samsung Health remains.
      expect(screen, contains("if (state == 'ok')"));
      expect(screen, contains('LiveBridgePlatform.openSamsungHealth()'));
    });
  });
}
