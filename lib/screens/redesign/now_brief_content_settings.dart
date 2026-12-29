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
/// F77/F81 manual order: once the user long-press
/// drags a card on the Brief page itself, that exact
/// order is the strongest signal — the page renders
/// included cards in the dragged order and the F61
/// auto-promotion ranker no longer reorders the page.
/// F81 removes the separate Interests/priority and
/// drag-order sections from Content settings (the
/// page drag replaces both); the stored priority set
/// survives only as the widget-highlight boost,
/// derived from the top dragged cards. A pre-F81
/// priority set migrates into a manual order with
/// those cards first, so nothing the user chose is
/// lost. Excluded cards never render.
const List<String> nowBriefContentCardIds = <String>[
  'weather',
  'alarm',
  'energy',
  'health',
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
    this.order = nowBriefContentCardIds,
    this.customOrder = false,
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
    // F77: persisted drag order; unknown/duplicate ids
    // drop, missing cards append in base order so a new
    // card can never vanish from the list.
    final List<String> order = <String>[];
    final Object? rawOrder = map['order'];
    if (rawOrder is List) {
      for (final Object? id in rawOrder) {
        if (id is String &&
            nowBriefContentCardIds.contains(id) &&
            !order.contains(id)) {
          order.add(id);
        }
      }
    }
    for (final String id in nowBriefContentCardIds) {
      if (!order.contains(id)) order.add(id);
    }
    // F81 migration: a stored Interests/priority set
    // with no manual order becomes a manual order with
    // the prioritised cards first (their old page
    // position), keeping the set as widget boost.
    final bool customOrder = map['customOrder'] == true;
    if (!customOrder && prioritized.isNotEmpty) {
      final List<String> migrated = <String>[
        for (final String id in nowBriefContentCardIds)
          if (prioritized.contains(id)) id,
        for (final String id in order)
          if (!prioritized.contains(id)) id,
      ];
      return NowBriefContentSettings(
        included: included,
        prioritized: prioritized,
        order: migrated,
        customOrder: true,
      );
    }
    return NowBriefContentSettings(
      included: included,
      prioritized: prioritized,
      order: order,
      customOrder: customOrder,
    );
  }

  final Set<String> included;
  final Set<String> prioritized;

  /// All cards in the user's drag order (base order
  /// until first drag). [customOrder] marks that the
  /// user actually dragged, which is what switches the
  /// page from ranker order to this exact order.
  final List<String> order;
  final bool customOrder;

  bool includes(String id) => included.contains(id);

  bool isPrioritized(String id) =>
      included.contains(id) && prioritized.contains(id);

  /// Included cards in render order. Custom drag order
  /// wins exactly; otherwise prioritised first, base
  /// order preserved inside each group.
  List<String> get orderedIncludedIds => customOrder
      ? <String>[
          for (final String id in order)
            if (includes(id)) id,
        ]
      : <String>[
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
      order: order,
      customOrder: customOrder,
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
      order: order,
      customOrder: customOrder,
    );
  }

  /// F81: long-press drag reorder directly on the
  /// Brief page. [visible] is the included cards in
  /// their new on-page order; excluded cards keep
  /// their relative slots in the full order so
  /// re-enabling one returns it near where it was.
  /// The widget-highlight boost derives from the top
  /// three dragged cards, replacing Interests.
  NowBriefContentSettings withVisibleOrder(
    List<String> visible,
  ) {
    final List<String> clean = <String>[
      for (final String id in visible)
        if (includes(id)) id,
    ];
    if (clean.length != included.length ||
        clean.toSet().length != clean.length) {
      return this;
    }
    int slot = 0;
    final List<String> next = <String>[
      for (final String id in order)
        if (includes(id)) clean[slot++] else id,
    ];
    return NowBriefContentSettings(
      included: included,
      prioritized: clean.take(3).toSet(),
      order: List<String>.unmodifiable(next),
      customOrder: true,
    );
  }

  /// Back to automatic (ranker) ordering; the derived
  /// widget boost goes with the manual order.
  NowBriefContentSettings resetOrder() =>
      NowBriefContentSettings(
        included: included,
        prioritized: const <String>{},
      );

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
        'order': order,
        'customOrder': <String>[
          if (customOrder) 'true',
        ],
      };
}
