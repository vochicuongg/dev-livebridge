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

      expect(settings.toMap()['included'],
          <String>['weather', 'music', 'news']);
      expect(settings.toMap()['prioritized'],
          <String>['weather', 'news']);
      expect(settings.customOrder, isFalse);
    });
    test('drag order is exact and survives toggles', () {
      final dragged = <String>[
        'news', 'energy', 'weather', 'alarm',
        'devices', 'phone', 'wellbeing', 'music',
      ];
      final settings = NowBriefContentSettings.defaults()
          .withPrioritized('weather', true)
          .withOrder(dragged)
          .withIncluded('alarm', false);
      expect(settings.customOrder, isTrue);
      expect(settings.orderedIncludedIds, <String>[
        'news', 'energy', 'weather',
        'devices', 'phone', 'wellbeing', 'music',
      ]);
      // Re-enabling returns the card to its dragged slot.
      expect(
        settings.withIncluded('alarm', true).orderedIncludedIds,
        dragged,
      );
      // Reset returns to priority/ranker ordering.
      final reset = settings.resetOrder();
      expect(reset.customOrder, isFalse);
      expect(reset.orderedIncludedIds.first, 'weather');
    });

    test('fromMap sanitizes drag order', () {
      final settings = NowBriefContentSettings.fromMap(
        <String, Object?>{
          'included': nowBriefContentCardIds,
          'prioritized': <String>[],
          'order': <String>['news', 'news', 'bogus', 'weather'],
          'customOrder': true,
        },
      );
      expect(settings.order.first, 'news');
      expect(settings.order.toSet(), nowBriefContentCardIds.toSet());
      expect(settings.order.length, nowBriefContentCardIds.length);
    });
  });
}
