/// F69 amendment: scroll-reveal direction gate.
///
/// Cường's rule (30/12/2026): the per-card reveal
/// animation applies only while scrolling down through
/// the Brief (scroll offset increasing, content moving
/// up, new cards entering from the bottom). Scrolling
/// back up must not replay or start a reveal — cards
/// entering from the top settle instantly, fully
/// visible. Native REA boundary is unchanged: Smart
/// Suggestions has no generic-card scroll reveal at
/// all; this gate only narrows the clone's requested
/// trigger, it does not claim a native mechanism.
enum NowBriefScrollDirection {
  /// No scroll movement yet this entry (entrance /
  /// widget replay / a data merge pushing a card into
  /// view). The entrance stagger still animates.
  none,

  /// Offset increasing: scrolling down the page,
  /// content moving up. Reveal animates.
  down,

  /// Offset decreasing: scrolling back up, content
  /// moving down. Reveal settles instantly.
  up,
}

/// Tracks scroll direction from raw offset samples.
///
/// Sub-pixel jitter and the bounce at either end must
/// not flip the gate, so direction only changes after
/// [threshold] logical pixels of travel from the last
/// anchor; the anchor moves only when the threshold is
/// crossed, so a slow drag still accumulates.
class NowBriefScrollDirectionTracker {
  NowBriefScrollDirectionTracker({this.threshold = 1.0});

  final double threshold;

  double? _anchor;
  NowBriefScrollDirection _direction = NowBriefScrollDirection.none;

  NowBriefScrollDirection get direction => _direction;

  /// Feed one offset sample; returns the (possibly
  /// unchanged) direction.
  NowBriefScrollDirection update(double pixels) {
    final double? anchor = _anchor;
    if (anchor == null) {
      _anchor = pixels;
      return _direction;
    }
    final double delta = pixels - anchor;
    if (delta >= threshold) {
      _direction = NowBriefScrollDirection.down;
      _anchor = pixels;
    } else if (delta <= -threshold) {
      _direction = NowBriefScrollDirection.up;
      _anchor = pixels;
    }
    return _direction;
  }

  /// Back to the entrance state. Used by the widget
  /// entrance replay, whose programmatic jump to the
  /// top would otherwise read as an upward scroll and
  /// settle the very stagger it replays.
  void reset() {
    _anchor = null;
    _direction = NowBriefScrollDirection.none;
  }
}

/// Whether a card becoming visible under [direction]
/// plays the reveal animation (true) or settles
/// instantly at full opacity (false).
bool nowBriefRevealAnimates(NowBriefScrollDirection direction) =>
    direction != NowBriefScrollDirection.up;

/// F77: one reveal pass per Brief entry. A card that
/// already revealed this entry (even if the lazy sliver
/// disposed and rebuilt it off-screen) and any card
/// first built after the user reached the page bottom
/// settle instantly. Only leaving/re-entering Brief
/// (or the widget entrance replay) re-arms the pass.
bool nowBriefRevealOnceAnimates({
  required NowBriefScrollDirection direction,
  required bool alreadyRevealed,
  required bool passComplete,
}) =>
    nowBriefRevealAnimates(direction) &&
    !alreadyRevealed &&
    !passComplete;

/// F77: reaching the bottom completes the pass.
bool nowBriefRevealPassComplete({
  required double pixels,
  required double maxScrollExtent,
}) =>
    maxScrollExtent > 0 && pixels >= maxScrollExtent - 2;

/// F83 entry-token gate.
///
/// Every physical entry into Now Brief gets a fresh,
/// monotonically increasing token: settings preview,
/// capsule/card, widget, resume after backgrounding,
/// returning from a page route above Brief, and the
/// destination-extra deep link (including a cold or
/// process-restored activity). The token is only
/// *consumed* — and therefore the reveal pass only
/// starts — once Brief is both resumed and the top
/// page route. That distinction is the retained-route
/// widget bug: a widget tap can deliver its intent
/// while the activity is still coming forward, and
/// starting the 500ms reveal then lets it finish
/// before the user ever sees the page, so the second
/// and third entries look unanimated.
///
/// Duplicate signals for one physical entry (destination
/// intent + lifecycle resume + route pop returning to
/// Brief) merge into the newest pending token instead
/// of replaying back-to-back. A consumed token can
/// never replay; the next entry must issue a new one.
class NowBriefEntryTokenGate {
  int _nextToken = 0;
  int? _pendingToken;
  int _consumedToken = 0;

  int? get pendingToken => _pendingToken;
  int get consumedToken => _consumedToken;
  bool get hasPending => _pendingToken != null;

  /// Issue the token for one new physical entry.
  int issue() => ++_nextToken;

  /// Queue [token] for consumption. Returns false when
  /// the token is stale (already consumed or superseded
  /// by a newer pending entry).
  bool queue(int token) {
    if (token <= _consumedToken) return false;
    final int? pending = _pendingToken;
    if (pending != null && token < pending) return false;
    _pendingToken = token;
    if (token > _nextToken) _nextToken = token;
    return true;
  }

  /// Consume the pending token only when Brief is
  /// actually visible to the user. Returns the token
  /// consumed, or null while it must stay pending.
  int? consume({required bool resumed, required bool topPageRoute}) {
    final int? pending = _pendingToken;
    if (pending == null || !resumed || !topPageRoute) {
      return null;
    }
    _pendingToken = null;
    _consumedToken = pending;
    return pending;
  }
}

/// F86 fail-safe for the entry gate.
///
/// Device evidence (30/12/2026, widget entry): Brief
/// painted only the mesh background with back/settings
/// — header and every card held at alpha 0 because the
/// entry token stayed pending. The consume attempt is
/// a one-shot two-post-frame hop gated on cached
/// resumed/top-route flags; if that hop lands while
/// bring-forward has not yet delivered the resumed
/// callback (or a flag is stale), consume returns null
/// and nothing retries until the next lifecycle/route
/// event, which may never come for a page already on
/// screen. Content must never stay hidden behind an
/// animation gate, so a watchdog re-checks with
/// ground truth — the binding's lifecycle state and
/// the route's own isCurrent — instead of the cached
/// flags, and force-consumes once Brief is provably
/// visible. While genuinely covered/backgrounded it
/// keeps waiting, so the stagger is not burned
/// off-screen; once visible it still plays in full.
bool nowBriefEntryGateForceOpen({
  required bool hasPending,
  required bool lifecycleResumed,
  required bool routeCurrent,
}) => hasPending && lifecycleResumed && routeCurrent;

/// F88 amendment (Cường correction): there is no
/// exactly-two-card constraint. Every card section
/// whose top is inside the first viewport reveals
/// naturally on entry, however many that is; sections
/// below the fold reveal on the downward scroll pass.
/// The earlier two-section gate was a mistaken
/// constraint and is removed, not relaxed.

/// F88 amendment: entrance replay only after a real
/// absence. Cường (30/12/2026): the every-entry
/// animation is right, but leaving for a very short
/// time and coming back replaying it every time is
/// annoying. Two minutes matches the clone's own F21
/// precedent (entrance only after >=2min away) and
/// sits well above a glance at another app / shade /
/// permission sheet, while a genuine later return
/// still gets the full stagger. A short return keeps
/// scroll position and the already-revealed pass
/// untouched instead of jumping to the top.
///
/// F91 amendment (Cường device test): the first entry
/// animates, but Title/Subtitle on the 2nd/3rd entry
/// are broken, and he asked for a rest time like the
/// native Brief. The old gate only covered the
/// retained route: fully closing Brief disposed the
/// State, so a fresh route seconds later bypassed the
/// absence check and replayed Title/Subtitle from
/// under the push transition every time, while a
/// retained short return settled — two different
/// behaviours for the same quick re-entry, neither of
/// them clean. The cooldown is therefore process-wide
/// and route-independent: it runs from both the last
/// entrance actually played and the last time Brief
/// stopped being visible, whichever is later. Inside
/// the cooldown every entry (fresh route, retained
/// route, widget/capsule) shows Title/Subtitle/cards
/// settled at once; after it, every entry replays the
/// full sequence. Never half of one and half of the
/// other. Exact REA (Smart Suggestions 7.3.31.4,
/// classes15/classes13): native has NO time cooldown
/// at all — no timestamp/throttle/debounce in the
/// Greeting path. Replay is instance lifecycle:
/// SuggestionUiContentActivity creates a new
/// GreetingView (full Title/Subtitle motion) only
/// when the header is absent or the description
/// changed, onResume resets the header only when
/// isDataChanged(), and FullViewBaseWidget
/// canStartAnimation() is one-shot per instance. Two
/// clean native states: new instance animates, old
/// instance stays settled. The clone's two minutes
/// is therefore NOT a native constant; it is the
/// clone's own F21/F88 rest value, kept because
/// Cường asked for a rest between entries and found
/// short-exit replay annoying (F88). What F91 takes
/// from native is the two-clean-states rule.
const Duration nowBriefEntranceReplayAfter =
    Duration(minutes: 2);

/// F91: how one physical entry presents Title,
/// Subtitle and the first-viewport cards.
enum NowBriefEntranceMode {
  /// Full sequence: Title at 0, Subtitle at 500ms,
  /// first-viewport cards at 1000ms.
  animate,

  /// Inside the cooldown: everything settled at full
  /// opacity / final colour from the first frame, no
  /// partial stagger. Below-fold sections still
  /// reveal on the downward scroll pass once the
  /// entrance window has passed.
  settled,
}

/// F91 cooldown decision, shared by every entry
/// route. [lastPlayedAt] is when the entrance
/// animation last actually started (gate consumed),
/// [hiddenSince] when Brief last stopped being
/// visible (backgrounded, covered, or route closed);
/// either one inside the cooldown settles this entry.
/// Both null (first entry this process) animates. A
/// duplicate signal while Brief is already on screen
/// never reaches here — the caller keeps that as a
/// no-op so a running animation is not settled by a
/// stray widget/pill tap.
NowBriefEntranceMode nowBriefEntranceMode({
  required DateTime? lastPlayedAt,
  required DateTime? hiddenSince,
  required DateTime now,
}) {
  bool insideCooldown(DateTime? at) =>
      at != null &&
      now.difference(at) < nowBriefEntranceReplayAfter;
  if (insideCooldown(lastPlayedAt) ||
      insideCooldown(hiddenSince)) {
    return NowBriefEntranceMode.settled;
  }
  return NowBriefEntranceMode.animate;
}

/// Whether a retained Brief route becoming visible
/// again replays the entrance. [hiddenSince] is when
/// Brief stopped being visible (app backgrounded or
/// a page covered it); null means it never left the
/// screen, so a duplicate widget/pill signal while
/// already looking at Brief never replays.
bool nowBriefShouldReplayEntrance({
  required DateTime? hiddenSince,
  required DateTime now,
}) =>
    hiddenSince != null &&
    now.difference(hiddenSince) >=
        nowBriefEntranceReplayAfter;

/// F88 entry sequence, exact REA (Smart Suggestions
/// 7.3.31.4, classes15.dex): GreetingView
/// .startTitleMotion runs MotionTextView
/// MotionType.USAGE_TITLE with no start delay
/// (1000ms only from keyguard) and a
/// LinearGradientShimmerShaderConfig whose colours
/// are greeting_title_vi_gradient_color_1..5 then
/// colour_1 again; GreetingMessageView
/// ANIMATION_START_DELAY is 500ms (1500ms keyguard)
/// before MotionType.USAGE_SUBTITLE
/// (motionCharUnitDuration 200ms, interval 10ms).
/// F90 amendment (Cường device test): Title and
/// Subtitle must visibly appear first, sequentially,
/// and only then content/cards. Title at 0 (500ms
/// reveal + gradient sweep), Subtitle at the proven
/// 500ms, first-viewport card sections at 1000ms —
/// after the Subtitle reveal completes — with no cap
/// on how many sections that is; below-fold sections
/// reveal on downward scroll. The earlier 300ms card
/// offset put cards on screen before the Subtitle
/// had even appeared. Which native views receive
/// moments_content_1/2/3_anim is not proven, so the
/// card assignment remains the clone mapping. Short
/// re-entry and period transition do not replay.
int nowBriefEntranceDelayMs(int index) => switch (index) {
  <= 0 => 0,
  1 => 500,
  _ => 1000,
};

/// APK greeting_title_vi_gradient_color_1..5 (+1 to
/// close the sweep), resources.arsc values.
const List<int> nowBriefTitleGradientArgb = <int>[
  0xFFFFE653,
  0xFFFEC088,
  0xFFBDFAA5,
  0xFF88E6E3,
  0xFF3E85FB,
  0xFFFFE653,
];

/// LinearGradientShimmerShaderConfig long arguments
/// in GreetingView.startTitleMotion: flow 1020ms,
/// fade-out 1050ms (field order inferred from the
/// config toString; the two values are proven).
const int nowBriefTitleFlowMs = 1020;
const int nowBriefTitleFadeMs = 1050;
