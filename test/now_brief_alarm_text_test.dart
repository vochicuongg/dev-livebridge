import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/l10n/app_strings.dart';

void main() {
  group('F83 morning alarm empty text', () {
    test('does not repeat Samsung Clock after tap to open', () {
      final AppStrings vi = AppStrings(locale: const Locale('vi'));
      final AppStrings en = AppStrings(locale: const Locale('en'));
      final AppStrings ru = AppStrings(locale: const Locale('ru'));

      expect(
        vi.nowBriefAlarmNone,
        'Chưa có chuông báo buổi sáng trong Samsung Clock. Chạm để mở.',
      );
      expect(
        en.nowBriefAlarmNone,
        'No morning alarm is set in Samsung Clock. Tap to open.',
      );
      expect(
        ru.nowBriefAlarmNone,
        'В Samsung Clock нет утреннего будильника. Нажмите, чтобы открыть.',
      );
    });
  });
}
