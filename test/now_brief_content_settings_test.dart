import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/screens/redesign/now_brief_content_settings.dart';

void main() {
  group('NowBriefContentSettings', () {
    test('defaults include every existing card, alarm and music included', () {
      final settings = NowBriefContentSettings.defaults();

      expect(settings.orderedIncludedIds, nowBriefContentCardIds);
      expect(settings.includes('music'), isTrue);
      expect(settings.includes('alarm'), isTrue);
      expect(settings.prioritized, isEmpty);
    });

    test('fromMap sanitizes unknown and excluded priority ids', () {
      final settings = NowBriefContentSettings.fromMap(
        <String, Object?>{
          'included': <String>['news', 'music', 'bogus'],
          'prioritized': <String>['weather', 'music', 'bogus'],
        },
      );

      expect(settings.included, <String>{'music', 'news'});
      expect(settings.prioritized, <String>{'music'});
      expect(settings.orderedIncludedIds, <String>['music', 'news']);
    });

    test('excluding a card also removes its priority', () {
      final settings = NowBriefContentSettings.defaults()
          .withPrioritized('music', true)
          .withIncluded('music', false);

      expect(settings.includes('music'), isFalse);
      expect(settings.isPrioritized('music'), isFalse);
      expect(settings.orderedIncludedIds, isNot(contains('music')));
    });

    test('priority cannot be set on an excluded card', () {
      final settings = NowBriefContentSettings.defaults()
          .withIncluded('music', false)
          .withPrioritized('music', true);

      expect(settings.isPrioritized('music'), isFalse);
    });

    test('prioritized cards come first in stable base order', () {
      final settings = NowBriefContentSettings.defaults()
          .withPrioritized('news', true)
          .withPrioritized('music', true);

      expect(
        settings.orderedIncludedIds,
        <String>[
          'music',
          'news',
          'weather',
          'alarm',
          'energy',
          'devices',
          'phone',
          'wellbeing',
        ],
      );
    });

    test('toMap writes stable base-order lists', () {
      final settings = NowBriefContentSettings.fromMap(
        <String, Object?>{
          'included': <String>['news', 'weather', 'music'],
          'prioritized': <String>['news', 'weather'],
        },
      );

      expect(settings.toMap(), <String, List<String>>{
        'included': <String>['weather', 'music', 'news'],
        'prioritized': <String>['weather', 'news'],
      });
    });
  });
}
