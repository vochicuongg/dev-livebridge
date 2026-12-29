import 'dart:io';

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

      // F86 migration: weather was excluded/prioritised
      // in the stored map; it re-enters fixed first and
      // leaves the priority set.
      expect(settings.included, <String>{'weather', 'music', 'news'});
      expect(settings.prioritized, <String>{'music'});
      expect(settings.orderedIncludedIds,
          <String>['weather', 'music', 'news']);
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
          'weather',
          'music',
          'news',
          'alarm',
          'energy',
          'health',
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
      expect(settings.toMap()['prioritized'], <String>['news']);
      expect(settings.toMap()['order']!.first, 'weather');
      expect(settings.customOrder, isTrue);
    });
    test('visible drag order is exact and survives toggles', () {
      final dragged = <String>[
        'news', 'energy', 'weather', 'alarm', 'health',
        'devices', 'phone', 'wellbeing', 'music',
      ];
      final settings = NowBriefContentSettings.defaults()
          .withVisibleOrder(dragged)
          .withIncluded('alarm', false);
      expect(settings.customOrder, isTrue);
      // F86: weather pinned first; the dragged relative
      // order of the movable cards is kept below it.
      expect(settings.orderedIncludedIds, <String>[
        'weather', 'news', 'energy', 'health',
        'devices', 'phone', 'wellbeing', 'music',
      ]);
      // Widget boost derives from the top movable cards.
      expect(settings.prioritized,
          <String>{'news', 'energy', 'health'});
      // Re-enabling returns the card to its dragged slot.
      expect(
        settings.withIncluded('alarm', true).orderedIncludedIds,
        <String>[
          'weather', 'news', 'energy', 'alarm', 'health',
          'devices', 'phone', 'wellbeing', 'music',
        ],
      );
      // Reset returns to automatic ordering, boost gone.
      final reset = settings.resetOrder();
      expect(reset.customOrder, isFalse);
      expect(reset.prioritized, isEmpty);
    });

    test('excluded cards keep slots during visible drag', () {
      final settings = NowBriefContentSettings.defaults()
          .withIncluded('alarm', false)
          .withVisibleOrder(<String>[
            'news', 'weather', 'energy', 'health',
            'devices', 'phone', 'wellbeing', 'music',
          ]);
      expect(settings.order.first, 'weather');
      expect(settings.order[1], 'alarm');
      expect(settings.orderedIncludedIds.first, 'weather');
      expect(settings.orderedIncludedIds[1], 'news');
    });

    test('pre-F81 priority migrates to manual order', () {
      final settings = NowBriefContentSettings.fromMap(
        <String, Object?>{
          'included': nowBriefContentCardIds,
          'prioritized': <String>['news', 'music'],
        },
      );
      expect(settings.customOrder, isTrue);
      expect(settings.orderedIncludedIds.take(3),
          <String>['weather', 'music', 'news']);
      expect(settings.prioritized, <String>{'music', 'news'});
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
      // F86: stored drag moved weather down; migration
      // pins it back to the front.
      expect(settings.order.first, 'weather');
      expect(settings.order[1], 'news');
      expect(settings.order.toSet(), nowBriefContentCardIds.toSet());
      expect(settings.order.length, nowBriefContentCardIds.length);
    });

    test('weather cannot be hidden, prioritised, or dragged (F86)', () {
      final settings = NowBriefContentSettings.defaults()
          .withIncluded('weather', false)
          .withPrioritized('weather', true);
      expect(settings.includes('weather'), isTrue);
      expect(settings.isPrioritized('weather'), isFalse);
      expect(settings.orderedIncludedIds.first, 'weather');
      // Dragging every movable card above it changes
      // nothing: weather stays first.
      final dragged = settings.withVisibleOrder(<String>[
        'news', 'music', 'wellbeing', 'phone',
        'devices', 'health', 'energy', 'alarm',
      ]);
      expect(dragged.orderedIncludedIds.first, 'weather');
      expect(dragged.orderedIncludedIds[1], 'news');
      expect(dragged.order.first, 'weather');
      // Even a visible list claiming weather last is
      // pinned back to the front.
      final claimed = settings.withVisibleOrder(<String>[
        'news', 'music', 'wellbeing', 'phone',
        'devices', 'health', 'energy', 'alarm', 'weather',
      ]);
      expect(claimed.orderedIncludedIds.first, 'weather');
    });

    test('pre-F86 hidden/moved weather migrates back (F86)', () {
      final settings = NowBriefContentSettings.fromMap(
        <String, Object?>{
          'included': <String>['alarm', 'news'],
          'prioritized': <String>['weather', 'news'],
          'order': <String>[
            'news', 'alarm', 'energy', 'health',
            'devices', 'phone', 'wellbeing', 'music', 'weather',
          ],
          'customOrder': true,
        },
      );
      expect(settings.includes('weather'), isTrue);
      expect(settings.isPrioritized('weather'), isFalse);
      expect(settings.order.first, 'weather');
      expect(settings.orderedIncludedIds,
          <String>['weather', 'news', 'alarm']);
      expect(settings.toMap()['included'],
          contains('weather'));
      expect(settings.toMap()['order']!.first, 'weather');
    });

    test('sheet has no weather toggle; page drag excludes it (F86)', () {
      final String screen = File(
        'lib/screens/redesign/now_brief_screen.dart',
      ).readAsStringSync();
      expect(
        screen,
        contains('if (id != nowBriefFixedFirstCardId)'),
      );
      expect(
        screen,
        contains('cardItem(nowBriefFixedFirstCardId, 0)'),
      );
      expect(screen, contains('itemCount: movableCardIds.length'));
      // Weather is not wrapped in a drag listener: the
      // only ReorderableDelayedDragStartListener in the
      // card list wraps movable items.
      expect(
        'ReorderableDelayedDragStartListener'.allMatches(screen).length,
        1,
      );
    });
  });
}
