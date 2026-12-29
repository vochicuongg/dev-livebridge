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
///
/// F86: weather is the fixed first card. It has no
/// settings toggle, cannot be hidden, and cannot be
/// dragged or displaced — manual order and the
/// ranker arrange only the cards below it. Stored
/// settings from before F86 migrate on read: weather
/// re-enters `included`, moves to the front of the
/// order, and leaves the priority set (fixed is not
/// an interest). Every invariant below is enforced
/// in the model itself, not just the sheet UI, so no
/// caller can hide or move it.
const String nowBriefFixedFirstCardId = 'weather';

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
    // F86 migration: weather was hideable/movable
    // before F86; a stored exclusion no longer applies.
    final Set<String> included = idsOf(map['included'])
      ..add(nowBriefFixedFirstCardId);
    // Priority only has meaning for an included card;
    // an excluded card can never jump back in through
    // the priority set. Weather is fixed first, so it
    // is never a priority/interest either.
    final Set<String> prioritized =
        idsOf(map['prioritized']).intersection(included)
          ..remove(nowBriefFixedFirstCardId);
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
    // F86 migration: a pre-F86 drag that moved weather
    // down is undone; the rest keep their dragged
    // relative order below it.
    order
      ..remove(nowBriefFixedFirstCardId)
      ..insert(0, nowBriefFixedFirstCardId);
    // F81 migration: a stored Interests/priority set
    // with no manual order becomes a manual order with
    // the prioritised cards first (their old page
    // position), keeping the set as widget boost.
    final bool customOrder = map['customOrder'] == true;
    if (!customOrder && prioritized.isNotEmpty) {
      final List<String> migrated = <String>[
        nowBriefFixedFirstCardId,
        for (final String id in nowBriefContentCardIds)
          if (prioritized.contains(id)) id,
        for (final String id in order)
          if (id != nowBriefFixedFirstCardId &&
              !prioritized.contains(id))
            id,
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

  /// F86: weather is always included, even if a
  /// directly-constructed or pre-F86 stored set omits
  /// it; it cannot be hidden.
  bool includes(String id) =>
      id == nowBriefFixedFirstCardId || included.contains(id);

  bool isPrioritized(String id) =>
      id != nowBriefFixedFirstCardId &&
      includes(id) &&
      prioritized.contains(id);

  /// Included cards in render order: weather fixed
  /// first, then custom drag order exactly, or
  /// prioritised first with base order inside groups.
  List<String> get orderedIncludedIds {
    // Explicit branches, not a collection if/else: in
    // a collection literal the else binds to the inner
    // for-if, which dropped/duplicated cards (caught
    // by content-settings tests at F86 audit).
    if (customOrder) {
      return <String>[
        nowBriefFixedFirstCardId,
        for (final String id in order)
          if (id != nowBriefFixedFirstCardId && includes(id))
            id,
      ];
    }
    return <String>[
      nowBriefFixedFirstCardId,
      for (final String id in nowBriefContentCardIds)
        if (isPrioritized(id)) id,
      for (final String id in nowBriefContentCardIds)
        if (id != nowBriefFixedFirstCardId &&
            includes(id) &&
            !isPrioritized(id))
          id,
    ];
  }

  NowBriefContentSettings withIncluded(
    String id,
    bool value,
  ) {
    // F86: weather cannot be hidden; toggling it off
    // is a no-op whatever the caller asks.
    if (id == nowBriefFixedFirstCardId) return this;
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
    if (customOrder) {
      // Widget boost is the top three movable included
      // cards; toggling one refills it from the order.
      nextPrioritized
        ..clear()
        ..addAll(
          order
              .where(
                (String cardId) =>
                    cardId != nowBriefFixedFirstCardId &&
                    nextIncluded.contains(cardId),
              )
              .take(3),
        );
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
    if (id == nowBriefFixedFirstCardId) return this;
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
  ///
  /// F86: weather is fixed first and not draggable.
  /// Whatever [visible] claims, weather is pinned to
  /// the front and only the cards below it reorder;
  /// the boost derives from the top three movable
  /// cards. [visible] may omit weather entirely (the
  /// page drags only the movable list).
  NowBriefContentSettings withVisibleOrder(
    List<String> visible,
  ) {
    final List<String> movable = <String>[
      for (final String id in visible)
        if (id != nowBriefFixedFirstCardId && includes(id)) id,
    ];
    final Set<String> movableIncluded = <String>{
      for (final String id in nowBriefContentCardIds)
        if (id != nowBriefFixedFirstCardId && includes(id)) id,
    };
    if (movable.length != movableIncluded.length ||
        movable.toSet().length != movable.length ||
        !movable.toSet().containsAll(movableIncluded)) {
      return this;
    }
    int slot = 0;
    final List<String> next = <String>[
      nowBriefFixedFirstCardId,
      for (final String id in order)
        if (id == nowBriefFixedFirstCardId)
          // Pinned above; skip its old slot.
          ...const <String>[]
        else if (includes(id))
          movable[slot++]
        else
          id,
    ];
    // A stored order missing some movable card (new
    // card appended by migration) still yields a full
    // permutation.
    for (final String id in movable) {
      if (!next.contains(id)) next.add(id);
    }
    return NowBriefContentSettings(
      included: <String>{...included, nowBriefFixedFirstCardId},
      prioritized: movable.take(3).toSet(),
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
        // F86: persisted form always carries weather
        // included and first, so a downgrade/older
        // reader still renders it in place.
        'included': <String>[
          for (final String id in nowBriefContentCardIds)
            if (includes(id)) id,
        ],
        'prioritized': <String>[
          for (final String id in nowBriefContentCardIds)
            if (isPrioritized(id)) id,
        ],
        'order': <String>[
          nowBriefFixedFirstCardId,
          for (final String id in order)
            if (id != nowBriefFixedFirstCardId) id,
        ],
        'customOrder': <String>[
          if (customOrder) 'true',
        ],
      };
}
