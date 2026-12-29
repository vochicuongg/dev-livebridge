/// Feature F47: Now Brief content selection.
///
/// Native evidence (FEATURE-REA sec. E/M/AA): Smart
/// Suggestions has a "Content to include" preference
/// screen (selected categories appear when relevant,
/// unselected categories do not appear) and a separate
/// interests/priority semantic (selected interests are
/// shown more often). The APK exposes 50 selectable
/// content items, but LiveBridge only has real data for
/// the eight cards below, so F47 exposes exactly those
/// seven instead of inventing switches for cards that
/// do not exist. Weather has no native settings item
/// (it is a custom card, sec. M3); it is included here
/// because the clone's weather card already exists and
/// the user asked to add/remove the cards they want.
///
/// Clone ordering rule, labelled as ours: included
/// prioritised cards render first, then included normal
/// cards; the established base order is preserved
/// inside each group. Excluded cards never render.
const List<String> nowBriefContentCardIds = <String>[
  'weather',
  'alarm',
  'energy',
  'devices',
  'phone',
  'wellbeing',
  'music',
  'news',
];

class NowBriefContentSettings {
  const NowBriefContentSettings({
    required this.included,
    required this.prioritized,
  });

  /// Every existing card is selected by default. In
  /// particular music is selected before F47 ever ran,
  /// so its honest no-playback state is visible instead
  /// of the card silently disappearing (Cường, 29/12).
  factory NowBriefContentSettings.defaults() =>
      const NowBriefContentSettings(
        included: <String>{...nowBriefContentCardIds},
        prioritized: <String>{},
      );

  factory NowBriefContentSettings.fromMap(
    Map<dynamic, dynamic>? map,
  ) {
    if (map == null) {
      return NowBriefContentSettings.defaults();
    }
    Set<String> idsOf(Object? raw) => <String>{
          if (raw is List)
            for (final Object? id in raw)
              if (id is String &&
                  nowBriefContentCardIds.contains(id))
                id,
        };
    final Set<String> included = idsOf(map['included']);
    // Priority only has meaning for an included card;
    // an excluded card can never jump back in through
    // the priority set.
    final Set<String> prioritized =
        idsOf(map['prioritized']).intersection(included);
    return NowBriefContentSettings(
      included: included,
      prioritized: prioritized,
    );
  }

  final Set<String> included;
  final Set<String> prioritized;

  bool includes(String id) => included.contains(id);

  bool isPrioritized(String id) =>
      included.contains(id) && prioritized.contains(id);

  /// Included cards in render order: prioritised first,
  /// base order preserved inside each group.
  List<String> get orderedIncludedIds => <String>[
        for (final String id in nowBriefContentCardIds)
          if (isPrioritized(id)) id,
        for (final String id in nowBriefContentCardIds)
          if (includes(id) && !isPrioritized(id)) id,
      ];

  NowBriefContentSettings withIncluded(
    String id,
    bool value,
  ) {
    if (!nowBriefContentCardIds.contains(id)) return this;
    final Set<String> nextIncluded = <String>{...included};
    final Set<String> nextPrioritized = <String>{
      ...prioritized,
    };
    if (value) {
      nextIncluded.add(id);
    } else {
      nextIncluded.remove(id);
      nextPrioritized.remove(id);
    }
    return NowBriefContentSettings(
      included: nextIncluded,
      prioritized: nextPrioritized,
    );
  }

  NowBriefContentSettings withPrioritized(
    String id,
    bool value,
  ) {
    if (!includes(id)) return this;
    final Set<String> next = <String>{...prioritized};
    if (value) {
      next.add(id);
    } else {
      next.remove(id);
    }
    return NowBriefContentSettings(
      included: included,
      prioritized: next,
    );
  }

  Map<String, List<String>> toMap() =>
      <String, List<String>>{
        'included': <String>[
          for (final String id in nowBriefContentCardIds)
            if (included.contains(id)) id,
        ],
        'prioritized': <String>[
          for (final String id in nowBriefContentCardIds)
            if (isPrioritized(id)) id,
        ],
      };
}
