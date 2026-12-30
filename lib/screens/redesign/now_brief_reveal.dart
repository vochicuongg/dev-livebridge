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
/// absence for a RETAINED route. Cường (30/12/2026):
/// leaving for a very short time and coming back
/// replaying it every time is annoying, but fully
/// closing Brief and reopening must run it again.
/// Two minutes matches the clone's own F21 precedent
/// for the retained-route absence; a short retained
/// return keeps scroll position and the
/// already-revealed pass untouched instead of jumping
/// to the top.
///
/// F91 made the rest process-wide, so a fresh route
/// opened seconds after fully closing Brief settled
/// Title/Subtitle/cards with no appearance effect at
/// all — the exact F91 device defect Cường reported
/// (Title/Subtitle still never appear). That
/// contradicted his fully-closed rule: disposal of
/// the route IS the close, and the next fresh route
/// is a new entry, not a short retained return.
/// F92 therefore scopes the rest to the retained
/// route only. Exact REA (Smart Suggestions
/// 7.3.31.4, classes15/classes13, FEATURE-REA AR):
/// native has NO time cooldown at all; replay is
/// instance lifecycle (new GreetingView animates,
/// unchanged header stays settled). A fresh clone
/// route is the new-instance case and always
/// animates; a retained route is the old-instance
/// case and only replays after a long absence. The
/// two minutes remains a clone value, not a native
/// constant.
const Duration nowBriefEntranceReplayAfter =
    Duration(minutes: 2);

/// F92: how one physical entry presents Title,
/// Subtitle and the sections visible on screen.
enum NowBriefEntranceMode {
  /// Full sequence: Title at 0, Subtitle at 500ms,
  /// every section intersecting the viewport at
  /// 1500ms, however many that is in this layout.
  animate,

  /// Retained route returned after a short absence:
  /// everything already revealed settles at full
  /// opacity / final colour, no partial stagger.
  /// Sections not yet revealed still reveal on the
  /// downward scroll pass once the entrance window
  /// has passed.
  settled,
}

/// F92 entrance decision. [freshRoute] is a newly
/// created Brief route (settings preview, capsule,
/// widget, deep link, process restore, reopen after
/// fully closing): always [NowBriefEntranceMode
/// .animate], however soon after the previous entry,
/// because fully closing is Cường's replay rule.
/// A retained route ([freshRoute] false) animates
/// only when it was hidden for at least
/// [nowBriefEntranceReplayAfter]; [hiddenSince] null
/// means it never left the screen, so a duplicate
/// signal while looking at Brief never replays.
NowBriefEntranceMode nowBriefEntranceMode({
  required bool freshRoute,
  required DateTime? hiddenSince,
  required DateTime now,
}) {
  if (freshRoute) return NowBriefEntranceMode.animate;
  if (hiddenSince != null &&
      now.difference(hiddenSince) >=
          nowBriefEntranceReplayAfter) {
    return NowBriefEntranceMode.animate;
  }
  return NowBriefEntranceMode.settled;
}

/// F92 geometry gate (Cường correction): appearance
/// effect is owed to every section that actually
/// intersects the phone screen in the current
/// layout/interface — portrait, landscape, cover
/// screen, split screen — not to a fixed count of
/// cards and not only to sections whose top crossed
/// an arbitrary 92% line. A section peeking into the
/// bottom (or side) edge is visible, so it animates
/// (or, on a settle path, shows at once) instead of
/// sitting as a blank strip until scrolled. A
/// section wholly outside the viewport stays armed
/// and reveals when scrolling brings it in. Bounds
/// are global logical pixels of the whole section
/// (heading + advice/insight + card content as one
/// reveal unit); the viewport is the window size.
bool nowBriefSectionIntersectsViewport({
  required double left,
  required double top,
  required double right,
  required double bottom,
  required double viewportWidth,
  required double viewportHeight,
}) =>
    left < viewportWidth &&
    right > 0 &&
    top < viewportHeight &&
    bottom > 0;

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
/// 500ms. F93 amendment (Cường, 30/12/2026): when
/// the Subtitle appears, cards appear 1s later.
/// Anchor is Subtitle appearance COMPLETION, not
/// its start: Subtitle starts at 500ms, its 500ms
/// reveal completes at 1000ms, so first-viewport
/// card sections start exactly 1000ms later, at
/// 2000ms (1500ms after Subtitle start; Title
/// gradient fade completes at 1050ms),
/// with no cap on how many sections that is;
/// below-fold sections reveal on downward scroll.
/// Which native views receive moments_content_1/2/3
/// _anim is not proven, so the card assignment and
/// this rest remain clone mapping/choice, not a
/// native constant. Short re-entry and period
/// transition do not replay.
const int nowBriefCardEntranceDelayMs = 1500;

/// Animated entrance window: card slot 1500ms +
/// 500ms reveal + 100ms settle buffer. Sections
/// first built after this reveal on downward scroll
/// instead of waiting out an entrance slot.
const int nowBriefEntranceWindowMs = 2100;

int nowBriefEntranceDelayMs(int index) => switch (index) {
  <= 0 => 0,
  1 => 500,
  _ => nowBriefCardEntranceDelayMs,
};

/// F93 (Cường device screenshot 30/12/2026 18:38):
/// the Health heading 'Đây là tổng kết sức khỏe của
/// bạn.' sat inside the frame at the bottom edge —
/// heading visible, its card below the fold — yet
/// showed no appearance effect. A section first
/// BUILT late (lazy sliver + cacheExtent, or a data
/// merge shrinking a card above and pulling it into
/// the frame after the entrance window) must not
/// wait out a fresh full entrance stagger, and must
/// never settle merely for being built late or in
/// the cache extent: if it is actually visible and
/// has not animated yet, it animates now. The
/// stagger is anchored to the entry-gate opening,
/// so a late-built visible section only waits the
/// remainder of its slot, clamped at zero. Applies
/// identically in every layout/interface (portrait,
/// landscape, cover, split screen, fold states,
/// font scales, light/dark): geometry decides
/// visibility, this decides timing, neither depends
/// on the interface. [entranceElapsedMs] null means
/// the gate has not opened yet (check held by the
/// gate), so the full slot remains.
int nowBriefSectionRevealDelayMs({
  required int index,
  required bool firstCheck,
  required int? entranceElapsedMs,
}) {
  if (!firstCheck) return 0;
  final int slot = nowBriefEntranceDelayMs(index);
  if (entranceElapsedMs == null) return slot;
  final int remaining = slot - entranceElapsedMs;
  return remaining > 0 ? remaining : 0;
}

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
const int nowBriefTitleMotionMs =
    nowBriefTitleFlowMs + nowBriefTitleFadeMs;

/// F97: Title gradient phase at controller progress
/// [t]. The gradient window moves continuously
/// left-to-right through the flow phase ([shift]
/// -1 -> 1), then holds while every gradient colour
/// fades smoothly to the settled colour through the
/// fade phase ([fadeT] 0 -> 1). Kept as a pure
/// helper so the moving sweep and the smooth ending
/// are locked by tests, not by eyeballing a shader.
({double flowT, double fadeT, double shift})
nowBriefTitleMotionPhase(double t) {
  final double clamped = t.clamp(0.0, 1.0);
  final double elapsedMs = clamped * nowBriefTitleMotionMs;
  final double flowT = (elapsedMs / nowBriefTitleFlowMs).clamp(
    0.0,
    1.0,
  );
  final double fadeT =
      ((elapsedMs - nowBriefTitleFlowMs) / nowBriefTitleFadeMs)
          .clamp(0.0, 1.0);
  return (flowT: flowT, fadeT: fadeT, shift: -1 + 2 * flowT);
}

/// F97 root cause of Cường's F96 device report
/// (gradient stands still, then switches straight
/// to white with no ending effect): the F96 settle
/// watchdog ran on wall-clock time, while an
/// AnimationController runs on ticker time. A muted
/// ticker (bring-forward cover, inactive lifecycle,
/// TickerMode off) freezes the painted gradient but
/// neither clock stops: ticker elapsed time keeps
/// accruing and the watchdog still fired at
/// flow+fade+50ms, snapping the static gradient
/// straight to the plain settled colour. The old
/// builds had no watchdog, so the sweep/fade simply
/// played when the ticker resumed.
///
/// F97 therefore never snaps on a deadline. A stall
/// only counts while the page is actually resumed
/// with tickers enabled; muted/inactive time is
/// paused out (the controller is stopped and resumed
/// from its current value), and a genuinely dead
/// ticker while visible is taken over by a manual
/// drive that advances the same controller in small
/// steps, so the sweep and fade still move smoothly
/// to the exact settled colour.
const int nowBriefTitleStallMs = 350;

bool nowBriefTitleTickerStalled({
  required int sinceProgressMs,
  required bool resumed,
  required bool tickerEnabled,
}) =>
    resumed &&
    tickerEnabled &&
    sinceProgressMs >= nowBriefTitleStallMs;

/// One manual-drive step: advance [value] by the
/// share of the whole motion that [elapsedMs]
/// represents. Small steps only — never a jump to
/// the settled state.
double nowBriefTitleManualValue({
  required double value,
  required int elapsedMs,
}) => (value + elapsedMs / nowBriefTitleMotionMs).clamp(0.0, 1.0);

/// F93 first-frame coherence (Cường screen recording
/// 30/12/2026 18:40, one-frame flash): Title faint at
/// gradient start, huge blank middle, Health heading/
/// card at the bottom fully settled while Subtitle/
/// Weather/Energy above were still invisible. During
/// an animated entrance, no section may settle before
/// its entrance slot — not via already-revealed
/// rebuild, pass-complete, or any other shortcut —
/// so the first rendered frame is one coherent
/// sequence in every interface/layout. Settled-mode
/// short returns and reduced motion are exempt
/// (handled by the caller).
bool nowBriefEntranceSlotPending({
  required int index,
  required int? entranceElapsedMs,
}) =>
    entranceElapsedMs != null &&
    entranceElapsedMs < nowBriefEntranceDelayMs(index);
