import 'dart:async';
import 'dart:convert';
import 'dart:math' as math;
import 'dart:typed_data';

import 'package:flutter/foundation.dart' show ValueListenable;
import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';

import '../../l10n/app_locale_controller.dart';
import '../../l10n/app_strings.dart';
import '../../platform/livebridge_platform.dart';
import '../../theme/livebridge_tokens.dart';
import '../../utils/livebridge_haptics.dart';
import '../../widgets/redesign/lb_icon.dart';
import '../../widgets/redesign/lb_swipe_dismiss_detail.dart';
import 'now_brief_content_settings.dart';
import 'now_brief_greeting.dart';
import 'now_brief_heading.dart';
import 'now_brief_health_insights.dart';
import 'now_brief_news_language.dart';
import 'now_brief_period.dart';
import 'now_brief_ranker.dart';
import 'now_brief_reveal.dart';
import 'now_brief_weather_card.dart';

export 'now_brief_period.dart' show NowBriefEntry;

/// F18 font REA (FEATURE-REA sec. Q): native Brief text
/// styles set android:fontFamily "sec" (weight 400/600),
/// the Samsung system family; SESL strings map regular/
/// medium to sec-roboto-light, bold to sans-serif, light
/// to sans-serif-light. No Samsung font file is copied or
/// bundled: the page asks the system for "sec" and falls
/// back to the default sans-serif when unreadable.
const String _briefFontFamily = 'sec';
const List<String> _briefFontFallback = <String>['sans-serif'];

/// F25: native current-temp style
/// (TravelDestinationWeatherCardCurrentTempTextStyle)
/// is fontFamily "sec-num" weight 600; numeric lines
/// ask for it first, then sec, then sans-serif.
const String _briefNumFontFamily = 'sec-num';
const List<String> _briefNumFontFallback = <String>['sec', 'sans-serif'];

/// Feature F1/F2: Now Brief page, native-style UI pass.
///
/// Design tokens evidenced from Smart Suggestions 7.3.31.4
/// resources.arsc (REA audit, 29/12/2026), not guessed:
/// - Page background is a per-period gradient
///   (ai_suggestion_background_<period>_a/_b, plus _dark_a/_b
///   and a _topping glow colour).
/// - Cards are frosted: #BFFCFCFF (75% white) with a 20%
///   white stroke in light theme, #4D010102 (30% black) with
///   a 20% black stroke in dark theme
///   (moments_nudge_card_bg_color / _stroke_color).
/// - Card radius 22-24dp (moments_card_root_background_radius
///   22, moments_weekly_card_corner_radius 24), card padding
///   16dp (moments_card_root_padding), horizontal/vertical
///   card margin 16dp (now_brief_card_default_*_margin).
/// - Text #252528 / #010102 on light, #FCFCFF on dark
///   (brief_help_description_text_color,
///   ai_suggestion_app_widget_text_color*).
/// - Per-category pastel tints from
///   custom_card_view_background_stop_0..4 (light and dark).
/// Every number is real data; a source with nothing to report
/// renders an honest empty state instead of invented values.
class NowBriefScreen extends StatefulWidget {
  const NowBriefScreen({
    super.key,
    this.entry = NowBriefEntry.preview,
    this.entryToken,
  });

  /// Capsule taps consume the period; preview opens do not.
  final NowBriefEntry entry;

  /// F83: unique token for this physical entry. Every
  /// route in — settings preview, capsule/card, widget,
  /// destination deep link, cold/process-restored start
  /// — issues one; a route constructed without one
  /// (any future caller) issues its own in initState,
  /// so no entry can silently reuse a consumed pass.
  final int? entryToken;

  // F69/F83: entrance replay for a retained Brief
  // route. Diagnosis: a widget/capsule tap with the
  // Brief route already in the stack (app left with
  // Brief open, CLEAR_TOP + SINGLE_TOP brings it
  // forward) took the popUntil path in main.dart,
  // reusing this State whose _NowBriefReveal children
  // had all completed — so no entrance animation at
  // all, unlike in-app Open Now Brief. Worse, the
  // intent can land before the activity is resumed,
  // so an immediate replay finished off-screen and
  // the 2nd/3rd widget entries looked unanimated.
  // Each replay therefore carries a fresh entry token
  // that the visible Brief state only consumes once
  // it is resumed and the top page route, replaying
  // the exact established motion: 500ms alpha + 15dp
  // rise, first-screenful stagger 0/200/300ms, then
  // the one downward scroll-reveal pass for the entry.
  static final NowBriefEntryTokenGate _entryTokens =
      NowBriefEntryTokenGate();
  static final ValueNotifier<int> _entranceReplaySignal =
      ValueNotifier<int>(0);

  /// Route observer shared with MaterialApp so a Brief
  /// route covered by another page knows when it is
  /// returned to (didPopNext) and replays then, while
  /// sheets/dialogs opened inside Brief do not count
  /// as leaving and re-entering. RouteAware callbacks
  /// take no route argument, so the PageRoute type
  /// filter is what keeps popup routes (sheets and
  /// dialogs) from reaching didPushNext/didPopNext.
  static final RouteObserver<PageRoute<dynamic>> routeObserver =
      RouteObserver<PageRoute<dynamic>>();

  static int issueEntryToken() => _entryTokens.issue();

  static void replayEntrance() {
    _entranceReplaySignal.value = issueEntryToken();
  }

  @override
  State<NowBriefScreen> createState() => _NowBriefScreenState();
}

class _NowBriefScreenState extends State<NowBriefScreen>
    with WidgetsBindingObserver, RouteAware, SingleTickerProviderStateMixin {
  // F16: last data this process rendered, shown instantly
  // on reopen while fresh sections load in parallel.
  // F21: section timestamps live beside it, so leaving
  // and returning seconds later reloads nothing: no scan,
  // no network. Only a section older than its threshold
  // refreshes (in the background, over the numbers
  // already on screen): snapshot/devices/wellbeing 60s,
  // weather 30min by its native fetchedAt. F40: the
  // entrance animation is presentation, not data, so it
  // replays on every entry again.
  static Map<dynamic, dynamic>? _lastData;
  // F47: content selection survives page visits in
  // this process and is persisted natively, so the
  // first frame after reopening already honours the
  // user's included/prioritised cards.
  static NowBriefContentSettings? _lastContentSettings;
  // F61: decayed interaction learning for the
  // auto-promotion ranker; loaded with content
  // settings, persisted on-device only.
  static NowBriefInteractionStats _interactionStats =
      NowBriefInteractionStats();
  static final Map<String, DateTime> _sectionAt = <String, DateTime>{};
  static DateTime? _lastWeatherAttemptAt;
  static const Duration _snapshotFreshFor = Duration(seconds: 60);
  static const Duration _devicesFreshFor = Duration(seconds: 60);
  static const Duration _weatherFreshFor = Duration(minutes: 30);
  // F24: news refreshes at most every 30 minutes,
  // matching the native RSS cache staleness.
  static const Duration _newsFreshFor = Duration(minutes: 30);
  // F43: Energy Score is a daily value, but Samsung
  // Health can revise today's score intraday (device
  // evidence 29/12: 64 in Brief, Health edited to 70,
  // Brief never caught it). The old 30-minute freshness
  // gate skipped the SDK read on reopen, and the cached
  // merge itself marked the section fresh, so the stale
  // score re-armed its own gate. Energy now re-reads on
  // every page open and every return to the foreground,
  // plus this light check while the page is watched;
  // the read is a local SDK query, no network.
  // F45: 60s read as "not immediate" on device. Five
  // seconds while watched; open/resume still read at
  // once, background still stops the timer.
  // F87: cadence lives in nowBriefEnergyWatchDelay
  // (5s waiting for today, 30s revision-only, stopped
  // states do not poll).

  Map<dynamic, dynamic>? _data = _lastData;
  NowBriefContentSettings _contentSettings =
      _lastContentSettings ?? NowBriefContentSettings.defaults();
  // F34: Energy Score simulation for previewing the
  // mascot/animation. Display-only state: it never
  // writes _data, the real score, or any cache, and
  // turning it off returns to the real card at once.
  String? _newsLanguage;
  // F54: heavy sections start only when their card
  // first reaches the viewport (reveal callback), so
  // entry pays for the header + first screenful, not
  // every scan/feed/video below the fold. Cached real
  // data still paints instantly; nothing is invented
  // while a section waits its turn.
  final Set<String> _sectionLoadsStarted = <String>{};
  // F60 cold entry: route transition + reveal paint
  // first. Heavy native sections (weather permission/
  // location, Energy SDK, Bluetooth, UsageStats, RSS,
  // live receivers, snapshot icon rendering) are queued
  // until the push transition settles, instead of all
  // landing in the first 1-2 frames on first-ever entry
  // (no process cache, JIT/shader/font warm-up already
  // happening). Cached data still paints immediately.
  bool _entrySettled = false;
  final Set<String> _queuedSectionLoads = <String>{};
  Timer? _entrySettleTimer;
  Animation<double>? _routeAnimation;
  void Function(AnimationStatus)? _routeStatusListener;
  // F60: unchanged card/header/mesh widget instances are
  // reused across merges. A weather/Energy/live patch
  // therefore rebuilds only its own card, not every
  // visible card (news images, device icons, music art)
  // on every frame-coalesced rebuild.
  final Map<String, ({List<Object?> signature, Widget widget})>
  _cardWidgetCache =
      <String, ({List<Object?> signature, Widget widget})>{};
  ({List<Object?> signature, Widget widget})? _headerWidgetCache;
  ({List<Object?> signature, Widget widget})? _meshWidgetCache;
  bool _rebuildScheduled = false;
  // F61: card order is frozen per settings state for
  // the whole visit. Data merges (weather, Energy
  // ticks, live battery) never reorder cards under
  // the user's finger; the next entry re-ranks with
  // fresh context, and a manual customize change
  // re-ranks at once because the user asked for it.
  String? _frozenOrderKey;
  List<String> _frozenOrder = const <String>[];
  final Set<String> _tappedThisVisit = <String>{};
  Timer? _interactionPersistTimer;
  // F54: sanitised-news memo. Build used to re-run the
  // language filter (regex per item) on every rebuild,
  // including 5s Energy ticks; the source map identity
  // only changes when a real news patch lands.
  Object? _sanitizedNewsSource;
  String? _sanitizedNewsLanguage;
  Map<dynamic, dynamic>? _sanitizedNews;
  bool _energySimOn = false;
  double _energySimScore = 92;

  String get _appNewsLanguage {
    // F40: an explicit app-language choice wins; Auto
    // falls back to the resolved MaterialApp locale, the
    // same source AppStrings renders from.
    final String code =
        appLocaleOverrideNotifier.value?.languageCode ??
        Localizations.localeOf(context).languageCode;
    return nowBriefNewsLanguage(code);
  }

  bool _isFresh(String section, Duration threshold) {
    final DateTime? at = _sectionAt[section];
    return at != null && DateTime.now().difference(at) < threshold;
  }

  void _markSections(Map<dynamic, dynamic> patch) {
    final DateTime now = DateTime.now();
    if (patch.containsKey('phoneBatteryLevel')) {
      _sectionAt['phone'] = now;
    }
    if (patch.containsKey('devices')) {
      _sectionAt['devices'] = now;
    }
    if (patch.containsKey('wellbeing')) {
      _sectionAt['wellbeing'] = now;
    }
    // F43: energy carries no freshness timestamp: a
    // cached merge must never mark itself fresh (that
    // was the 64-vs-70 bug). Open/resume/watch-timer
    // drive its re-reads instead.
    final Object? news = patch['news'];
    if (news is Map) {
      final Object? fetchedAt = news['fetchedAt'];
      if (fetchedAt is num && fetchedAt > 0) {
        _sectionAt['news_${news['language']}'] =
            DateTime.fromMillisecondsSinceEpoch(fetchedAt.toInt());
      }
    }
    final Object? weather = patch['weather'];
    if (weather is Map) {
      final Object? fetchedAt = weather['fetchedAt'];
      if (fetchedAt is num && fetchedAt > 0) {
        _sectionAt['weather'] = DateTime.fromMillisecondsSinceEpoch(
          fetchedAt.toInt(),
        );
      } else if (weather['temperature'] is num) {
        _sectionAt['weather'] = now;
      }
    }
  }

  Map<dynamic, dynamic>? _sanitizeNewsCached(Object? raw) {
    final String language = _appNewsLanguage;
    if (identical(raw, _sanitizedNewsSource) &&
        language == _sanitizedNewsLanguage) {
      return _sanitizedNews;
    }
    final Map<dynamic, dynamic>? clean = nowBriefSanitizeNews(language, raw);
    _sanitizedNewsSource = raw;
    _sanitizedNewsLanguage = language;
    _sanitizedNews = clean;
    return clean;
  }

  static bool _deepEquals(Object? a, Object? b) {
    if (identical(a, b)) return true;
    if (a is Map && b is Map) {
      if (a.length != b.length) return false;
      for (final MapEntry<dynamic, dynamic> e in a.entries) {
        if (!b.containsKey(e.key) || !_deepEquals(e.value, b[e.key])) {
          return false;
        }
      }
      return true;
    }
    if (a is List && b is List) {
      if (a.length != b.length) return false;
      for (int i = 0; i < a.length; i++) {
        if (!_deepEquals(a[i], b[i])) return false;
      }
      return true;
    }
    if (a is Uint8List && b is Uint8List) {
      if (a.length != b.length) return false;
      // F60: cover/icon bytes can be hundreds of KB;
      // byte-by-byte compare on every merge was UI-thread
      // work. Length + head/middle/tail samples identify
      // an unchanged re-emit; a real change in between
      // still lands on the next distinct patch.
      final int n = a.length;
      for (final int start in <int>[0, n ~/ 2, n - 64]) {
        final int from = start < 0 ? 0 : start;
        final int to = math.min(n, from + 64);
        for (int i = from; i < to; i++) {
          if (a[i] != b[i]) return false;
        }
      }
      return true;
    }
    return a == b;
  }

  /// F54: patches landing in the same frame (snapshot +
  /// live + cached section reads at entry) coalesce
  /// into one rebuild instead of one full-page build
  /// per patch. Data itself is stored at once, so a
  /// build triggered by anything else sees it too.
  void _scheduleRebuild() {
    if (_rebuildScheduled || !mounted) return;
    _rebuildScheduled = true;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      _rebuildScheduled = false;
      if (mounted) setState(() {});
    });
  }

  // F19: live phone/device/wellbeing updates while the
  // page is open; cancelled on dispose and in background
  // so native listeners never outlive the page.
  StreamSubscription<Map<dynamic, dynamic>>? _liveSub;

  // F43: light Energy re-check while watched; cancelled
  // in background/dispose like the live stream.
  Timer? _energyWatchTimer;
  // F69: local-midnight Energy reset, like the native
  // Brief. Armed at entry/resume, cancelled in the
  // background/dispose; entry/resume sanitising covers
  // a midnight crossed while the page was away.
  Timer? _energyDayTimer;
  // F69: entrance-replay epoch; part of every reveal
  // key, so bumping it recreates reveal state and the
  // stagger replays. Data, section-load and frozen
  // card order are untouched (onVisible dedupes in
  // _ensureCardLoaded), only presentation replays.
  int _revealEpoch = 0;
  final ScrollController _scrollController = ScrollController();
  // F69 amendment: reveal animates only while
  // scrolling down (content moving up); scrolling
  // back up settles cards instantly, no replay. The
  // direction is page-level so a card first built
  // during an upward scroll already knows the gate,
  // and in-progress reveals settle on the flip.
  final NowBriefScrollDirectionTracker _scrollDirectionTracker =
      NowBriefScrollDirectionTracker();
  final ValueNotifier<NowBriefScrollDirection> _scrollDirection =
      ValueNotifier<NowBriefScrollDirection>(
        NowBriefScrollDirection.none,
      );
  // F77: reveal animation runs one pass per entry.
  // _revealedCardKeys survives lazy-sliver disposal of
  // off-screen cards, so scrolling back to the top and
  // down again never replays a card; reaching the
  // bottom completes the pass, so cards first built
  // afterwards settle instantly too. Only exit/re-enter
  // (fresh state) or widget entrance replay re-arms.
  final Set<String> _revealedCardKeys = <String>{};
  final ValueNotifier<bool> _revealPassComplete =
      ValueNotifier<bool>(false);
  // F83: per-State entry-token gate. The reveal gate
  // stays closed (cards held at alpha 0, section loads
  // not yet triggered by reveal) until the pending
  // entry token is consumed on a frame where Brief is
  // resumed and the top page route; only then does
  // the established stagger/scroll pass start, so a
  // retained route can never burn the animation
  // off-screen or reuse a completed pass.
  final NowBriefEntryTokenGate _entryGate =
      NowBriefEntryTokenGate();
  final ValueNotifier<bool> _entryRevealGate =
      ValueNotifier<bool>(false);
  bool _appResumed = true;
  bool _backgroundedSinceEntry = false;
  // F88 amendment: when Brief last stopped being
  // visible (backgrounded or covered by a page).
  // A retained-route return replays the entrance
  // only after nowBriefEntranceReplayAfter; a short
  // exit keeps scroll/reveal state as left. A fully
  // closed route disposes this State, so reopening
  // is a fresh initState entry and always animates.
  DateTime? _hiddenSince;
  // F88: Title gradient armed only by a real entry
  // queue; period crossfade/short return rebuilds
  // must not replay it. F90: a fresh route IS a real
  // entry, so it starts armed — initState queues with
  // resetReveal:false (nothing to reset yet) and the
  // old false initialiser meant the Title gradient
  // never played on a fresh open, only on a retained-
  // route long-absence replay. onStarted disarms it.
  bool _titleGradientArmed = true;
  // F92: no process-wide entrance cooldown. F91's
  // static stamps settled a fresh route opened
  // seconds after fully closing Brief, so
  // Title/Subtitle had no appearance effect at all
  // on the normal close/reopen test path — Cường's
  // repeated defect. Fully closing disposes this
  // State; the next fresh route always animates
  // (see nowBriefEntranceMode). Only a retained
  // route returning after a short absence settles.
  // F92: retained route returned after a short
  // absence, so Title/Subtitle/visible sections
  // settle at once instead of staggering. Expires
  // after the
  // entrance window (see _armEntranceSettledExpiry)
  // so below-fold sections built later still reveal
  // on the downward scroll pass.
  bool _entranceSettledMode = false;
  Timer? _entranceSettledTimer;
  // F91: settle any entrance still in flight (Title
  // gradient, Subtitle/card delay timers, heading
  // sweep) in one synchronous step. Fired when Brief
  // stops being visible mid-animation and when a
  // short-absence entry returns to a retained route:
  // delay Timers keep running in the background while
  // AnimationController tickers are muted, so without
  // this the Subtitle/cards could complete unseen
  // while the Title gradient froze mid-sweep — the
  // half-broken 2nd/3rd entry. Below-fold sections
  // that never started are untouched.
  final ValueNotifier<int> _settleEntranceSignal =
      ValueNotifier<int>(0);
  // F93: when the entry gate last opened. The
  // entrance stagger is anchored here, so a section
  // first built late (lazy sliver/cacheExtent, data
  // merge pulling a bottom-edge heading into the
  // frame) waits only the remainder of its slot —
  // zero after the window — instead of a fresh full
  // stagger or a settle. Null while the gate is
  // closed for a queued entry.
  DateTime? _entryGateOpenedAt;
  // F93: bumped (coalesced, post-frame) whenever the
  // scroll metrics change without a scroll offset
  // event — a card above shrinking/growing on a data
  // merge, font-scale change, fold/rotate/resize —
  // so an unstarted section pulled into the frame
  // rechecks its real geometry and animates instead
  // of sitting settled/blank until the next scroll.
  final ValueNotifier<int> _revealLayoutSignal =
      ValueNotifier<int>(0);
  bool _revealLayoutCheckQueued = false;
  bool _routeIsTopPage = true;
  PageRoute<dynamic>? _subscribedRoute;
  int _entryConsumeGeneration = 0;
  // F86: fail-safe watchdog for a pending entry token
  // whose one-shot consume hop missed (see
  // nowBriefEntryGateForceOpen). Without it a stale
  // resumed/top-route flag leaves the gate closed and
  // the whole page blank behind the mesh background.
  Timer? _entryGateWatchdog;
  bool _energyLoadRunning = false;
  bool _energyLoadPending = false;
  bool _energyLoadPendingForce = false;
  bool _energyLoadPendingRequestPermission = false;
  // F62 amendment: set only by the unauthorized-card
  // guide button; returning from Samsung Health then
  // force re-checks and asks read consent, separate
  // from the generic permission sequence.
  bool _energyRecheckOnResume = false;

  // F18: hourly weather refresh while the page is open.
  Timer? _weatherHourTimer;
  // F66: 30-minute automatic location/weather check
  // while the page is open; entry/resume check at once.
  Timer? _weatherAutoTimer;
  // F88 amendment: period state held in State so a
  // boundary crossed while Brief stays open
  // (16:59 -> 17:00) eases colours instead of
  // snapping on the next incidental rebuild. The
  // timer fires at the boundary itself; greeting,
  // mesh and weather-card colours move together,
  // entry reveal/scroll/order are untouched.
  Timer? _periodTimer;
  late final AnimationController _periodAnim;
  NowBriefPeriod _displayPeriod = nowBriefPeriodAt(DateTime.now());
  NowBriefPeriod? _transitionFromPeriod;
  DateTime _displayNow = DateTime.now();
  DateTime? _nextWeatherBoundary;
  bool _weatherRefreshPending = false;
  DateTime? _weatherRefreshStartedAt;
  Future<Map<dynamic, dynamic>?>? _weatherRefreshFuture;
  // F62: tap-to-grant feedback. The phase flips in
  // the tap frame (spinner + status line on the card)
  // and walks permission -> locating -> idle/denied/
  // error; a tap landing while the entry load is
  // already asking queues one follow-up instead of
  // hitting the native permission_in_progress error.
  NowBriefWeatherTapPhase _weatherTapPhase =
      NowBriefWeatherTapPhase.idle;
  bool _weatherLoadRunning = false;
  bool _weatherTapQueued = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    final AppLifecycleState? lifecycle =
        WidgetsBinding.instance.lifecycleState;
    _appResumed =
        lifecycle == null || lifecycle == AppLifecycleState.resumed;
    _backgroundedSinceEntry = !_appResumed;
    _periodAnim = AnimationController(
      vsync: this,
      duration: nowBriefPeriodTransitionDuration,
    )..addListener(() {
        if (mounted) setState(() {});
      });
    _schedulePeriodBoundary();
    if (!_appResumed) _hiddenSince = DateTime.now();
    // F92: fresh push (settings preview, capsule,
    // widget, deep link, process restore, reopen
    // after fully closing) ALWAYS animates Title ->
    // Subtitle -> visible sections, however soon
    // after the previous entry. _titleGradientArmed
    // starts true and _entranceSettledMode false, so
    // nothing here may settle the entrance; the gate
    // below only delays it until Brief is resumed,
    // top route and the push transition has finished,
    // so the effect is seen, not burned off-screen.
    // Queue this entry's token; consumption waits for
    // a visible frame (and, when animating, for the
    // push transition to finish — see
    // _scheduleEntryConsume).
    _queueEntrance(
      widget.entryToken ?? NowBriefScreen.issueEntryToken(),
      resetReveal: false,
    );
    // F69: process-cached Energy from yesterday never
    // paints as today's on entry; the SDK re-read on
    // card reveal fills today's real point when ready.
    _sanitizeEnergyDay();
    _scheduleEnergyDayReset();
    NowBriefScreen._entranceReplaySignal.addListener(
      _onEntranceReplay,
    );
    _scrollController.addListener(_onScrollDirection);
    _scheduleWeatherHour();
    _scheduleWeatherAuto();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      // F60: wait for the push transition to finish
      // before starting live receivers / snapshot /
      // queued section loads. First-ever entry otherwise
      // stacked transition raster, reveal save-layers,
      // Samsung icon PNG rendering, location, SDK and
      // scans into the same frames. A short fallback
      // covers routes with no animation.
      final Animation<double>? animation = ModalRoute.of(
        context,
      )?.animation;
      void settle() {
        if (!mounted || _entrySettled) return;
        _entrySettled = true;
        _entrySettleTimer?.cancel();
        _preloadMascotFor(_data?['energy']);
        _startLive();
    // F79/F83: entry re-reads health at once; the
    // resumed handler does the same on return from
    // Samsung Health.
    if (_sectionLoadsStarted.contains('health')) {
      unawaited(_loadHealth());
    }
        unawaited(_load());
        // F77: catch today's Energy Score from entry,
        // not only when the card scrolls into view, so
        // the moment Samsung Health records it the card
        // (and widget) already have it. No consent
        // dialog from here: permission stays with the
        // card reveal / Open Now Brief flow.
        if (_contentSettings.includes('energy')) {
          unawaited(_loadEnergy(requestPermission: false));
          _startEnergyWatch();
        }
        // F77: news prefetches in the background after
        // entry settles, so scrolling down to the card
        // does not start the RSS wait there. Cache
        // paints first; refresh only when stale.
        if (_contentSettings.includes('news') &&
            !_isFresh('news_$_appNewsLanguage', _newsFreshFor)) {
          unawaited(_loadNews());
        }
        final List<String> queued = _queuedSectionLoads.toList();
        _queuedSectionLoads.clear();
        for (final String id in queued) {
          _startCardLoad(id);
        }
      }

      if (animation == null ||
          animation.status == AnimationStatus.completed) {
        _entrySettleTimer = Timer(
          const Duration(milliseconds: 120),
          settle,
        );
      } else {
        _routeAnimation = animation;
        void listener(AnimationStatus status) {
          if (status == AnimationStatus.completed) settle();
        }

        _routeStatusListener = listener;
        animation.addStatusListener(listener);
        _entrySettleTimer = Timer(
          const Duration(milliseconds: 650),
          settle,
        );
      }
      // F52: each card reveals when it first enters the
      // viewport (see _NowBriefReveal), so below-fold
      // cards no longer finish their entrance unseen.
      // Data freshness above is untouched, so nothing
      // reloads just to animate.
    });
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final ModalRoute<dynamic>? modalRoute = ModalRoute.of(context);
    final PageRoute<dynamic>? route =
        modalRoute is PageRoute<dynamic> ? modalRoute : null;
    if (route != _subscribedRoute) {
      if (_subscribedRoute != null) {
        NowBriefScreen.routeObserver.unsubscribe(this);
      }
      _subscribedRoute = route;
      if (route != null) {
        NowBriefScreen.routeObserver.subscribe(this, route);
      }
    }
    final String language = _appNewsLanguage;
    if (_newsLanguage == null) {
      _newsLanguage = language;
      return;
    }
    if (_newsLanguage != language) {
      _newsLanguage = language;
      // F38: never keep showing the previous language.
      final Map<dynamic, dynamic>? data = _data;
      if (data != null && data.containsKey('news')) {
        final Map<dynamic, dynamic> next = <dynamic, dynamic>{...data}
          ..remove('news');
        _data = next;
        _lastData = next;
        _sanitizedNewsSource = null;
        _sanitizedNews = null;
      }
      if (_sectionLoadsStarted.contains('news')) {
        unawaited(_loadNews());
      }
    }
  }

  @override
  void dispose() {
    // F92: closing the route ends this entry; the
    // next fresh route animates again in full.
    _entranceSettledTimer?.cancel();
    _entryGateWatchdog?.cancel();
    _entrySettleTimer?.cancel();
    _interactionPersistTimer?.cancel();
    final void Function(AnimationStatus)? listener =
        _routeStatusListener;
    if (listener != null) {
      _routeAnimation?.removeStatusListener(listener);
    }
    unawaited(_liveSub?.cancel());
    _liveSub = null;
    _weatherHourTimer?.cancel();
    _weatherAutoTimer?.cancel();
    _energyWatchTimer?.cancel();
    _energyDayTimer?.cancel();
    _periodTimer?.cancel();
    _periodAnim.dispose();
    NowBriefScreen._entranceReplaySignal.removeListener(
      _onEntranceReplay,
    );
    _scrollController.removeListener(_onScrollDirection);
    _scrollController.dispose();
    _scrollDirection.dispose();
    _revealPassComplete.dispose();
    _entryRevealGate.dispose();
    _settleEntranceSignal.dispose();
    _revealLayoutSignal.dispose();
    if (_subscribedRoute != null) {
      NowBriefScreen.routeObserver.unsubscribe(this);
      _subscribedRoute = null;
    }
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  /// F18: backgrounding pauses the timer (no network for a
  /// page nobody sees); returning after the boundary
  /// refreshes once, then the next hour is scheduled.
  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.paused ||
        state == AppLifecycleState.hidden ||
        state == AppLifecycleState.detached) {
      _appResumed = false;
      _backgroundedSinceEntry = true;
      _hiddenSince ??= DateTime.now();
      // An entrance still in flight settles unseen
      // instead of diverging (delay timers vs muted
      // tickers); _hiddenSince starts the retained-
      // route absence clock.
      _settleEntranceSignal.value++;
      _weatherHourTimer?.cancel();
      _weatherHourTimer = null;
      _weatherAutoTimer?.cancel();
      _weatherAutoTimer = null;
      _energyWatchTimer?.cancel();
      _energyWatchTimer = null;
      _energyDayTimer?.cancel();
      _energyDayTimer = null;
      _periodTimer?.cancel();
      _periodTimer = null;
      unawaited(_liveSub?.cancel());
      _liveSub = null;
      return;
    }
    if (state == AppLifecycleState.inactive && mounted) {
      // A pending entry token must not be consumed
      // while the window is not yet interactive; the
      // resumed handler below releases it. Inactive
      // alone (shade, permission sheet) is not treated
      // as leaving Brief, so it does not queue a replay.
      _appResumed = false;
      // F45: returning from Samsung Health passes
      // through inactive; start the re-read there so
      // the revised score is already landing on resume.
      if (_contentSettings.includes('energy')) {
        unawaited(
          _loadEnergy(
            force: _energyRecheckOnResume,
            requestPermission:
                _energyRecheckOnResume ||
                _sectionLoadsStarted.contains('energy'),
          ),
        );
      }
      return;
    }
    if (state != AppLifecycleState.resumed || !mounted) return;
    _appResumed = true;
    // A boundary crossed in the background snaps on
    // return; only a boundary watched live eases.
    _syncPeriodOnReturn();
    if (_backgroundedSinceEntry) {
      _backgroundedSinceEntry = false;
      // F83: returning to a retained Brief (launcher,
      // recents, widget/capsule intent, back from an
      // external app) is a new entry. Queue a fresh
      // token; if the destination intent already queued
      // one for this same return, the gate merges them
      // into a single replay. A Brief covered by
      // another page does not replay hidden — its
      // didPopNext queues the entry when uncovered.
      if (_routeIsTopPage) {
        _maybeQueueEntrance(
          NowBriefScreen.issueEntryToken(),
          visible: true,
        );
      } else {
        // Still covered: the absence clock keeps
        // running until didPopNext uncovers Brief.
        _scheduleEntryConsume();
      }
    } else {
      _scheduleEntryConsume();
    }
    // F69: a midnight crossed in the background resets
    // Energy before anything repaints; the re-read below
    // (card already seen) or on reveal (not yet seen)
    // then asks the SDK for today's point.
    _sanitizeEnergyDay();
    _scheduleEnergyDayReset();
    // F19: re-listening re-emits phone/devices/wellbeing
    // at once, so returning from Usage Access settings or
    // the background shows current numbers immediately.
    _startLive();
    // F43/F77: returning to the foreground (e.g. back
    // from Samsung Health after it revised today's
    // score) re-reads Energy at once and resumes the
    // watch, whether or not the card was scrolled to.
    if (_contentSettings.includes('energy')) {
      final bool forceEnergy = _energyRecheckOnResume;
      _energyRecheckOnResume = false;
      unawaited(
        _loadEnergy(
          force: forceEnergy,
          requestPermission:
              forceEnergy ||
              _sectionLoadsStarted.contains('energy'),
        ),
      );
      _startEnergyWatch();
    }
    // F60: returning from Samsung Clock after editing
    // the alarm re-reads the next alarm at once.
    if (_sectionLoadsStarted.contains('alarm')) {
      unawaited(_loadAlarm());
    }
    // F83: returning from Samsung Health (where the
    // Kết nối sức khỏe permission was just granted)
    // re-reads health at once, so the card fills in
    // without leaving Now Brief.
    if (_sectionLoadsStarted.contains('health')) {
      unawaited(_loadHealth());
    }
    // F66: returning to Brief/app foreground is an
    // entry for location purposes: check the current
    // place now, even if weather is under 30 minutes
    // old. Native dedupes entry+resume seconds apart
    // and only refetches on a moved rounded cell,
    // stale weather, or a missing ward.
    unawaited(_refreshWeatherOnly(automatic: true));
    _scheduleWeatherHour();
    _scheduleWeatherAuto();
  }

  /// F88: one timer to the next hour/period
  /// boundary, whichever is first. The period
  /// boundary starts the colour crossfade; a plain
  /// hour boundary just refreshes the greeting clock
  /// as the hourly weather rebuild used to.
  void _schedulePeriodBoundary() {
    _periodTimer?.cancel();
    if (!_appResumed || !_routeIsTopPage) return;
    final DateTime now = DateTime.now();
    final DateTime periodAt = nowBriefNextPeriodBoundary(now);
    final DateTime hourAt = nowBriefNextHourBoundary(now);
    final DateTime target =
        periodAt.isBefore(hourAt) ? periodAt : hourAt;
    _periodTimer = Timer(target.difference(now), () {
      if (!mounted) return;
      _onPeriodBoundary();
    });
  }

  void _onPeriodBoundary() {
    final DateTime now = DateTime.now();
    final NowBriefPeriod next = nowBriefPeriodAt(now);
    if (next == _displayPeriod) {
      setState(() => _displayNow = now);
      _schedulePeriodBoundary();
      return;
    }
    final bool reduced =
        MediaQuery.maybeOf(context)?.disableAnimations ?? false;
    setState(() {
      _transitionFromPeriod = reduced ? null : _displayPeriod;
      _displayPeriod = next;
      _displayNow = now;
    });
    if (reduced) {
      _periodAnim.value = 1;
    } else {
      _periodAnim.forward(from: 0);
    }
    _schedulePeriodBoundary();
  }

  void _syncPeriodOnReturn() {
    final DateTime now = DateTime.now();
    final NowBriefPeriod next = nowBriefPeriodAt(now);
    if (next != _displayPeriod || now.hour != _displayNow.hour) {
      _transitionFromPeriod = null;
      _periodAnim.value = 1;
      if (mounted) {
        setState(() {
          _displayPeriod = next;
          _displayNow = now;
        });
      } else {
        _displayPeriod = next;
        _displayNow = now;
      }
    }
    _schedulePeriodBoundary();
  }

  double get _periodTransitionT {
    if (_transitionFromPeriod == null) return 1;
    return Curves.easeInOut.transform(_periodAnim.value);
  }

  /// F18: one timer to the next whole hour (+5s so the
  /// weather source has rolled into the new hour), then
  /// reschedule. The card keeps showing its cache while
  /// the refresh merges over it.
  void _scheduleWeatherHour() {
    _weatherHourTimer?.cancel();
    final DateTime now = DateTime.now();
    final DateTime boundary = nowBriefNextHourBoundary(now);
    _nextWeatherBoundary = boundary;
    _weatherHourTimer = Timer(
      boundary.difference(now) + const Duration(seconds: 5),
      () {
        if (!mounted) return;
        if (_sectionLoadsStarted.contains('weather')) {
          unawaited(_refreshWeatherOnly(hourly: true));
        }
        _scheduleWeatherHour();
      },
    );
  }

  /// F66: next automatic check 30 minutes after the
  /// last native fetched/checked/attempted timestamp.
  /// Backgrounding cancels it; the native inexact
  /// alarm/widget wake and next entry cover that case
  /// within Android's foreground-location limits.
  void _scheduleWeatherAuto() {
    _weatherAutoTimer?.cancel();
    // A denied/failed refresh may carry no new native
    // timestamp; the local start time still prevents a
    // one-second retry loop while the page is open.
    DateTime? lastActivity = _weatherRefreshStartedAt;
    final Object? weather = _data?['weather'];
    if (weather is Map) {
      for (final String key in <String>[
        'fetchedAt',
        'locationCheckedAt',
        'locationAttemptAt',
      ]) {
        final Object? raw = weather[key];
        if (raw is num && raw > 0) {
          final DateTime at = DateTime.fromMillisecondsSinceEpoch(
            raw.toInt(),
          );
          if (lastActivity == null || at.isAfter(lastActivity)) {
            lastActivity = at;
          }
        }
      }
    }
    final Duration delay = nowBriefWeatherNextRefreshDelay(
      now: DateTime.now(),
      lastActivity: lastActivity,
    );
    _weatherAutoTimer = Timer(
      delay == Duration.zero ? const Duration(seconds: 1) : delay,
      () async {
        if (!mounted) return;
        await _refreshWeatherOnly(automatic: true);
        if (mounted) _scheduleWeatherAuto();
      },
    );
  }

  /// F16: sections load in parallel and merge as each
  /// lands. Before, _load awaited the permission flow —
  /// which fetched location + weather over the network —
  /// before even asking for phone/device/usage data, so
  /// every card sat empty until weather finished (device
  /// evidence 29/12 04:50 vs 04:53).
  Future<void> _load() async {
    // Only a capsule tap consumes this period's capsule,
    // like the Samsung original. The settings preview is a
    // look, not a read (Feature F2).
    if (nowBriefShouldConsume(widget.entry)) {
      unawaited(LiveBridgePlatform.markNowBriefOpened());
    }
    unawaited(_loadContentSettings());
    // F54 progressive loading: only the instant snapshot
    // (phone + cached weather/devices, no scan/network/
    // UsageStats) runs at entry. Weather network, Energy
    // SDK, Bluetooth scan, UsageStats and RSS each start
    // when their card first reaches the viewport via
    // _ensureCardLoaded; freshness gates still apply, so
    // a seconds-later reopen loads nothing again.
    unawaited(_loadSnapshot());
    // F66: every Brief entry checks the current
    // location, even below the fold / weather card
    // disabled, so the widget place cannot stay on
    // the previous ward. No permission = native no-op;
    // the card viewport flow still owns asking.
    unawaited(_refreshWeatherOnly(automatic: true));
  }

  /// F54: first-viewport trigger for one card's heavy
  /// section. Called by the reveal wrapper exactly once
  /// per card per page visit; cached data is already on
  /// screen, this only starts the refresh behind it.
  void _ensureCardLoaded(String id) {
    if (!mounted || !_sectionLoadsStarted.add(id)) return;
    _recordInteraction(id, NowBriefInteractionStats.viewWeight);
    if (!_entrySettled) {
      _queuedSectionLoads.add(id);
      return;
    }
    _startCardLoad(id);
  }

  void _startCardLoad(String id) {
    if (!mounted) return;
    switch (id) {
      case 'weather':
        // F66: entry location check already runs in
        // _load; this viewport flow owns permission /
        // ward completion when the card is seen.
        if (_weatherNeedsLoad()) unawaited(_loadWeather());
      case 'energy':
        // F27/F43: consent plugs into opening Brief;
        // every visit re-reads once the card is seen,
        // Health may have revised today's score.
        unawaited(_loadEnergy());
        _startEnergyWatch();
      case 'devices':
        if (!_isFresh('devices', _devicesFreshFor)) {
          unawaited(_loadDevices());
        }
      case 'wellbeing':
        if (!_isFresh('wellbeing', _snapshotFreshFor)) {
          unawaited(_loadWellbeing());
        }
      case 'news':
        // F40: a poisoned cache is never 'fresh'.
        if (!_isFresh('news_$_appNewsLanguage', _newsFreshFor) ||
            nowBriefNewsPoisoned(_appNewsLanguage, _data?['news'])) {
          unawaited(_loadNews());
        }
      case 'health':
        unawaited(_loadHealth());
      case 'alarm':
        unawaited(_loadAlarm());
      case 'music':
        unawaited(_loadMusic());
      default:
        break;
    }
  }

  /// F60: next Samsung Clock morning alarm. The read
  /// is a local AlarmManager query (no permission, no
  /// network), started when the card reaches the
  /// viewport like every other heavy section.
  Future<void> _loadAlarm() async {
    try {
      final Map<dynamic, dynamic>? alarm =
          await LiveBridgePlatform.getNowBriefAlarm();
      if (!mounted || alarm == null) return;
      _merge(<dynamic, dynamic>{'alarm': alarm});
    } catch (_) {}
  }

  /// F79: Health Connect read, started when the card
  /// reaches the viewport; permission is granted in
  /// Samsung Health (guide on card tap), never here.
  Future<void> _loadHealth() async {
    try {
      final Map<dynamic, dynamic>? health =
          await LiveBridgePlatform.getNowBriefHealth();
      if (!mounted || health == null) return;
      _merge(<dynamic, dynamic>{'health': health});
    } catch (_) {}
  }

  /// F47: persisted Content to include + priority.
  /// Defaults already render every existing card, so a
  /// slow or failed read never hides music (or any
  /// other selected-by-default card) on first paint.
  Future<void> _loadContentSettings() async {
    try {
      final Map<dynamic, dynamic>? map =
          await LiveBridgePlatform.getNowBriefContentSettings();
      if (!mounted || map == null) return;
      final NowBriefContentSettings settings = NowBriefContentSettings.fromMap(
        map,
      );
      _lastContentSettings = settings;
      // Views/taps recorded before this read landed
      // are newer than the stored copy; keep them.
      if (_interactionStats.encode().isEmpty) {
        _interactionStats = NowBriefInteractionStats.fromEncoded(
          map['interactions'],
        );
      }
      setState(() => _contentSettings = settings);
    } catch (_) {}
  }

  Future<void> _saveContentSettings(NowBriefContentSettings next) async {
    final NowBriefContentSettings previous = _contentSettings;
    _lastContentSettings = next;
    setState(() => _contentSettings = next);
    try {
      final Map<String, List<String>> map = next.toMap();
      final bool saved = await LiveBridgePlatform.setNowBriefContentSettings(
        included: map['included']!,
        prioritized: map['prioritized']!,
        order: map['order'],
        customOrder: next.customOrder,
        interactions: _interactionStats.encode(),
      );
      if (!saved && mounted) {
        _lastContentSettings = previous;
        setState(() => _contentSettings = previous);
      }
    } catch (_) {
      if (!mounted) return;
      _lastContentSettings = previous;
      setState(() => _contentSettings = previous);
    }
  }

  /// F61: learn from real interaction only. A tap is
  /// recorded once per card per visit, a viewport
  /// view once (the reveal trigger); recording never
  /// reorders the current page.
  void _recordInteraction(String id, double weight) {
    _interactionStats.record(id, weight, DateTime.now());
    _interactionPersistTimer?.cancel();
    _interactionPersistTimer = Timer(
      const Duration(milliseconds: 1500),
      () {
        final Map<String, List<String>> map = _contentSettings.toMap();
        unawaited(
          LiveBridgePlatform.setNowBriefContentSettings(
            included: map['included']!,
            prioritized: map['prioritized']!,
            order: map['order'],
            customOrder: _contentSettings.customOrder,
            interactions: _interactionStats.encode(),
          ),
        );
      },
    );
  }

  /// F61: rank context from real data already on
  /// screen (process cache at entry). Missing data
  /// stays null and demotes its card in the ranker;
  /// nothing is invented to promote a card.
  NowBriefRankContext _rankContext(DateTime now) {
    Map<dynamic, dynamic>? mapOf(String key) {
      final Object? raw = _data?[key];
      return raw is Map ? raw : null;
    }

    final Map<dynamic, dynamic>? weather = mapOf('weather');
    final Map<dynamic, dynamic>? alarm = mapOf('alarm');
    final Map<dynamic, dynamic>? energy = mapOf('energy');
    final Map<dynamic, dynamic>? wellbeing = mapOf('wellbeing');
    final Map<dynamic, dynamic>? health = mapOf('health');
    final Map<dynamic, dynamic>? music = mapOf('music');
    final Map<dynamic, dynamic>? news = _sanitizeNewsCached(_data?['news']);
    int? lowestDevice;
    bool hasDevices = false;
    final Object? devicesRaw = _data?['devices'];
    if (devicesRaw is List) {
      for (final Object? entry in devicesRaw) {
        if (entry is! Map) continue;
        hasDevices = true;
        for (final String key in <String>[
          'batteryLevel',
          'budsBatteryLeft',
          'budsBatteryRight',
          'budsBatteryCase',
        ]) {
          final Object? level = entry[key];
          if (level is num &&
              (lowestDevice == null || level < lowestDevice)) {
            lowestDevice = level.toInt();
          }
        }
      }
    }
    final Object? triggerAt = alarm?['triggerAt'];
    final Object? screenMs = wellbeing?['screenTimeMs'];
    final Object? newsFetchedAt = news?['fetchedAt'];
    final Object? phoneLevel = _data?['phoneBatteryLevel'];
    return NowBriefRankContext(
      period: nowBriefPeriodAt(now),
      hasMorningAlarm: alarm?['state'] == 'morning_alarm',
      alarmIn: triggerAt is num
          ? DateTime.fromMillisecondsSinceEpoch(
              triggerAt.toInt(),
            ).difference(now)
          : null,
      weatherCode: weather?['weatherCode'] is num
          ? (weather!['weatherCode'] as num).toInt()
          : null,
      temperature: weather?['temperature'] is num
          ? nowBriefCalibratedCurrentTemperature(weather!['temperature'] as num).toDouble()
          : null,
      // F69: yesterday's score must not promote the
      // card in the new day either.
      energyScore:
          energy?['score'] is num &&
              nowBriefEnergyIsToday(energy!['scoreDate'], now)
          ? (energy['score'] as num).toInt()
          : null,
      hasHealth: health?['state'] == 'ok',
      lowestDeviceBattery: lowestDevice,
      hasDevices: hasDevices,
      phoneBattery: phoneLevel is num ? phoneLevel.toInt() : null,
      phoneCharging: _data?['phoneCharging'] == true,
      screenTime: screenMs is num
          ? Duration(milliseconds: screenMs.toInt())
          : null,
      musicPlaying: music?['isPlaying'] == true,
      musicPaused:
          music != null &&
          music['isPlaying'] != true &&
          (music['title']?.toString().trim().isNotEmpty ?? false),
      hasNews: news?['items'] is List && (news!['items'] as List).isNotEmpty,
      newsAge: newsFetchedAt is num && newsFetchedAt > 0
          ? now.difference(
              DateTime.fromMillisecondsSinceEpoch(newsFetchedAt.toInt()),
            )
          : null,
    );
  }

  bool _weatherNeedsLoad() {
    final Object? weather = _data?['weather'];
    if (weather is! Map) return true;
    // F59: only a ward-level name (placeLevel 0) counts.
    // Missing/district/city place means re-resolve the
    // current ward on open; never keep a cached city.
    final Object? placeLevel = weather['placeLevel'];
    final String place = (weather['placeName']?.toString() ?? '').trim();
    if (place.isEmpty || placeLevel != 0) return true;
    // F60 amendment: a cache written before sunrise
    // times were fetched has no sun-event columns;
    // refresh once so they can appear. The native flag
    // is set by every new fetch, even when Open-Meteo
    // returns no sunrise (polar day/night), so this
    // never becomes a per-open refetch loop.
    if (weather['temperature'] is num && weather['sunTimesFetched'] != true) {
      return true;
    }
    if (_isFresh('weather', _weatherFreshFor)) return false;
    // No permission yet: the open-embedded request runs
    // once per visit, but not again seconds later.
    final DateTime? attempt = _lastWeatherAttemptAt;
    if (weather['permissionGranted'] != true &&
        attempt != null &&
        DateTime.now().difference(attempt) < _snapshotFreshFor) {
      return false;
    }
    return true;
  }

  void _merge(Map<dynamic, dynamic> patch) {
    if (!mounted || patch.isEmpty) return;
    final Map<dynamic, dynamic> next = <dynamic, dynamic>{...?_data, ...patch};
    // A section that comes back empty never erases real
    // data already on screen (cached devices/weather).
    final Object? devices = patch['devices'];
    final Object? oldDevices = _data?['devices'];
    if (devices is List &&
        devices.isEmpty &&
        oldDevices is List &&
        oldDevices.isNotEmpty) {
      next['devices'] = oldDevices;
    }
    final Object? weather = patch['weather'];
    final Object? oldWeather = _data?['weather'];
    if (weather is Map &&
        weather['temperature'] is! num &&
        oldWeather is Map &&
        oldWeather['temperature'] is num) {
      next['weather'] = oldWeather;
    } else if (weather is Map && oldWeather is Map) {
      // F18: an hourly refresh whose strip failed to parse
      // keeps the strip already on screen instead of
      // blanking it; the render filters it to this hour.
      final Object? hourly = weather['hourly'];
      final Object? oldHourly = oldWeather['hourly'];
      if ((hourly is! List || hourly.isEmpty) &&
          oldHourly is List &&
          oldHourly.isNotEmpty) {
        next['weather'] = <dynamic, dynamic>{...weather, 'hourly': oldHourly};
      }
    }
    // F40: incoming news is sanitised before it can
    // render; wrong-language items
    // are dropped here even if a cache labelled them
    // with the current language.
    if (patch.containsKey('news')) {
      final Map<dynamic, dynamic>? clean = _sanitizeNewsCached(patch['news']);
      if (clean == null) {
        next.remove('news');
      } else {
        next['news'] = clean;
      }
    }
    // F24: an empty news refresh (offline, no cache
    // yet on the native side) never erases stories
    // already on screen. F40: the stories it protects
    // must themselves pass the language check.
    final Object? news = next['news'];
    final Object? oldNews = _sanitizeNewsCached(_data?['news']);
    if (news is Map &&
        oldNews is Map &&
        news['language'] == oldNews['language']) {
      final Object? items = news['items'];
      final Object? oldItems = oldNews['items'];
      if ((items is! List || items.isEmpty) &&
          oldItems is List &&
          oldItems.isNotEmpty) {
        next['news'] = oldNews;
      }
    }
    // F69: Energy is a daily value. A score stamped
    // with any date but today is stripped here, whatever
    // path it arrived by (process cache, cached
    // statusMap, a refresh that read only yesterday's
    // point), so score/delta/mascot/advice reset at the
    // date change like the native Brief.
    final DateTime energyNow = DateTime.now();
    final Object? nextEnergy = next['energy'];
    if (nextEnergy is Map) {
      next['energy'] = nowBriefSanitizeEnergy(nextEnergy, energyNow);
    }
    // F27: a refresh that comes back without a score
    // (SDK missing, consent pending) never erases the
    // last real score already on screen. F69: only
    // TODAY's score is protected that way; yesterday's
    // is never carried into the new day.
    final Object? energy = patch['energy'];
    final Object? oldEnergy = _data?['energy'];
    if (energy is Map &&
        energy['score'] is! num &&
        oldEnergy is Map &&
        oldEnergy['score'] is num &&
        nowBriefEnergyIsToday(oldEnergy['scoreDate'], energyNow)) {
      next['energy'] = <dynamic, dynamic>{
        ...energy,
        'score': oldEnergy['score'],
        'prevScore': oldEnergy['prevScore'],
        'scoreDate': oldEnergy['scoreDate'],
      };
    }
    _markSections(patch);
    // F54: an unchanged patch (5s Energy re-read, live
    // tick with the same values) must not rebuild the
    // whole page; a changed one coalesces per frame.
    if (_deepEquals(_data, next)) return;
    _data = next;
    _lastData = next;
    _scheduleRebuild();
  }

  void _startLive() {
    if (_liveSub != null) return;
    // F54: the stream listens for real events from the
    // first frame after entry, but its initial device
    // scan / UsageStats query / music read no longer
    // run at entry: each starts when its card reaches
    // the viewport (_ensureCardLoaded), and the 15s
    // native tick keeps them current afterwards.
    // Wellbeing without Usage Access re-checks on that
    // tick, so granting it and returning still fills
    // the card without a manual reload.
    _liveSub =
        LiveBridgePlatform.nowBriefLiveEvents(
          initialDevices: false,
          initialWellbeing: false,
          initialMusic: false,
        ).listen((Map<dynamic, dynamic> patch) {
          if (!mounted || patch.isEmpty) return;
          // Live device lists replace wholesale: an empty
          // list is a real disconnect, unlike the F16
          // snapshot merge which protects cached rows.
          final Map<dynamic, dynamic> next = <dynamic, dynamic>{
            ...?_data,
            ...patch,
          };
          // F69: live ticks bypass _merge; a stale-day
          // Energy map must not ride them past midnight.
          final Object? liveEnergy = next['energy'];
          if (liveEnergy is Map) {
            next['energy'] = nowBriefSanitizeEnergy(
              liveEnergy,
              DateTime.now(),
            );
          }
          _markSections(patch);
          if (_deepEquals(_data, next)) return;
          _data = next;
          _lastData = next;
          _scheduleRebuild();
        }, onError: (Object _) {});
  }

  /// Instant snapshot: phone battery and the cached
  /// weather/devices, no scan, no network and (F54) no
  /// UsageStats query on this entry path.
  Future<void> _loadSnapshot() async {
    try {
      final Map<dynamic, dynamic>? data =
          await LiveBridgePlatform.getNowBriefData(includeWellbeing: false);
      if (data != null) _merge(data);
    } catch (_) {}
  }

  /// F54: UsageStats query only once the Wellbeing
  /// card reaches the viewport.
  Future<void> _loadWellbeing() async {
    try {
      final Map<dynamic, dynamic>? data =
          await LiveBridgePlatform.getNowBriefData(includeWellbeing: true);
      final Object? wellbeing = data?['wellbeing'];
      if (wellbeing != null) {
        _merge(<dynamic, dynamic>{'wellbeing': wellbeing});
      }
    } catch (_) {}
  }

  /// F54: now-playing read only once the Music card
  /// reaches the viewport; the live stream's 15s tick
  /// keeps it current afterwards.
  Future<void> _loadMusic() async {
    try {
      final Map<dynamic, dynamic>? music =
          await LiveBridgePlatform.getNowBriefMusic();
      if (music != null) {
        _merge(<dynamic, dynamic>{'music': music});
      }
    } catch (_) {}
  }

  /// Bluetooth scan on its own thread/channel; the device
  /// card updates when it lands, nothing waits for it.
  Future<void> _loadDevices() async {
    try {
      final List<dynamic>? devices =
          await LiveBridgePlatform.getNowBriefDevices();
      if (devices != null) {
        _merge(<dynamic, dynamic>{'devices': devices});
      }
    } catch (_) {}
  }

  void _setWeatherTapPhase(NowBriefWeatherTapPhase phase) {
    if (!mounted || _weatherTapPhase == phase) return;
    setState(() => _weatherTapPhase = phase);
  }

  bool get _weatherTapStillNeeded {
    final Object? weather = _data?['weather'];
    if (weather is! Map) return true;
    if (weather['temperature'] is! num) return true;
    final String place = weather['placeLevel'] == 0
        ? (weather['placeName']?.toString() ?? '').trim()
        : '';
    return place.isEmpty;
  }

  /// Permission flow returns the cached weather at once
  /// (F16); the network refresh then completes on its own
  /// and merges over the cache. Render never blocks on
  /// either step, and a permanent denial never nags.
  /// F62: a card tap ([tap]) drives the on-card loading
  /// phase through permission and locating so the card
  /// reacts in the tap frame; the entry load stays
  /// silent unless a tap queues behind it.
  Future<void> _loadWeather({
    bool forceFine = false,
    bool tap = false,
  }) async {
    if (_weatherLoadRunning) {
      if (tap) {
        _weatherTapQueued = true;
        _setWeatherTapPhase(NowBriefWeatherTapPhase.permission);
      }
      return;
    }
    _weatherLoadRunning = true;
    if (tap) {
      final Object? weather = _data?['weather'];
      _setWeatherTapPhase(
        weather is Map && weather['permissionGranted'] == true
            ? NowBriefWeatherTapPhase.locating
            : NowBriefWeatherTapPhase.permission,
      );
    }
    _lastWeatherAttemptAt = DateTime.now();
    try {
      Map<dynamic, dynamic>? cached;
      bool permissionFailed = false;
      try {
        cached = await LiveBridgePlatform.requestNowBriefPermissions(
          forceFine: forceFine,
        );
        if (cached != null) {
          _merge(<dynamic, dynamic>{'weather': cached});
        }
      } catch (_) {
        permissionFailed = true;
      }
      if (tap) {
        final NowBriefWeatherTapPhase phase = permissionFailed
            ? NowBriefWeatherTapPhase.error
            : nowBriefWeatherPhaseAfterPermission(cached);
        _setWeatherTapPhase(phase);
        if (phase != NowBriefWeatherTapPhase.locating) return;
      }
      final Map<dynamic, dynamic>? fresh =
          await _refreshWeatherOnly(automatic: true);
      if (tap) {
        _setWeatherTapPhase(
          nowBriefWeatherPhaseAfterRefresh(fresh ?? cached),
        );
      }
    } finally {
      _weatherLoadRunning = false;
      if (_weatherTapQueued) {
        _weatherTapQueued = false;
        if (mounted && _weatherTapStillNeeded) {
          unawaited(_loadWeather(forceFine: true, tap: true));
        } else {
          _setWeatherTapPhase(NowBriefWeatherTapPhase.idle);
        }
      }
    }
  }

  /// F18: weather-only refresh, no permission request (the
  /// hourly timer must never nag; native returns the cache
  /// when permission is absent). One fetch at a time: an
  /// hourly tick landing mid-fetch that started before the
  /// boundary queues exactly one follow-up so the new
  /// hour's numbers still arrive.
  Future<Map<dynamic, dynamic>?> _refreshWeatherOnly({
    bool hourly = false,
    bool automatic = false,
  }) {
    final Object? weather = _data?['weather'];
    if (hourly && weather is Map && weather['permissionGranted'] == false) {
      return Future<Map<dynamic, dynamic>?>.value();
    }
    final Future<Map<dynamic, dynamic>?>? running =
        _weatherRefreshFuture;
    if (running != null) {
      final DateTime? started = _weatherRefreshStartedAt;
      final DateTime? boundary = _nextWeatherBoundary;
      if (hourly &&
          started != null &&
          boundary != null &&
          started.isBefore(boundary)) {
        _weatherRefreshPending = true;
      }
      // F62: a tap waiting on locating shares the
      // in-flight fetch instead of reading a null
      // result as an error.
      return running;
    }
    _weatherRefreshStartedAt = DateTime.now();
    final Future<Map<dynamic, dynamic>?> future = () async {
      try {
        final Map<dynamic, dynamic>? fresh =
            await LiveBridgePlatform.refreshNowBriefWeather(
              automatic: automatic || hourly,
            );
        if (fresh != null) {
          _merge(<dynamic, dynamic>{'weather': fresh});
        }
        return fresh;
      } catch (_) {
        return null;
      }
    }();
    _weatherRefreshFuture = future;
    unawaited(
      future.whenComplete(() {
        if (identical(_weatherRefreshFuture, future)) {
          _weatherRefreshFuture = null;
        }
        _weatherRefreshStartedAt = null;
        if (_weatherRefreshPending && mounted) {
          _weatherRefreshPending = false;
          unawaited(_refreshWeatherOnly(hourly: true));
        }
        if (mounted) _scheduleWeatherAuto();
      }),
    );
    return future;
  }

  /// F24: cached stories first (instant), then the RSS
  /// refresh merges over them; neither step blocks the
  /// other cards, and a failed refresh keeps the cache.
  bool _newsLoadRunning = false;

  Future<void> _loadNews({bool force = false}) async {
    // F77: entry prefetch + card reveal + resume can
    // all ask at once; one flight serves them all.
    if (_newsLoadRunning) return;
    _newsLoadRunning = true;
    try {
      await _loadNewsInner(force: force);
    } finally {
      _newsLoadRunning = false;
    }
  }

  Future<void> _loadNewsInner({bool force = false}) async {
    final String language = _appNewsLanguage;
    try {
      final Map<dynamic, dynamic>? cached =
          await LiveBridgePlatform.getNowBriefNews(language);
      if (cached != null && mounted && _appNewsLanguage == language) {
        _merge(<dynamic, dynamic>{'news': cached});
      }
    } catch (_) {}
    try {
      final Map<dynamic, dynamic>? fresh =
          await LiveBridgePlatform.refreshNowBriefNews(language, force: force);
      if (fresh != null && mounted && _appNewsLanguage == language) {
        _merge(<dynamic, dynamic>{'news': fresh});
      }
    } catch (_) {}
  }

  /// F43/F77 Energy watch. REA boundary: the Samsung
  /// Health Data SDK bundled in Smart Suggestions
  /// exposes readData/readChanges only — no observer /
  /// change-listener registration — so "catch it the
  /// moment Health has it" is bounded polling, honestly
  /// labelled: every 5s while today's score is still
  /// missing (waiting/no-data/error), every 30s once it
  /// is in (intraday revision only), and stopped for
  /// states polling cannot fix (no consent, denied,
  /// unauthorized, SDK/Health missing) so it never
  /// nags or burns battery. Runs from Brief entry, not
  /// card reveal; background/dispose stops it, resume
  /// re-reads at once. When the app is killed nothing
  /// polls — next entry/widget refresh catches up.
  void _startEnergyWatch() {
    _energyWatchTimer?.cancel();
    _energyWatchTimer = null;
    if (!mounted || !_appResumed) return;
    final Object? energy = _data?['energy'];
    final String state = energy is Map
        ? (energy['state']?.toString() ?? '')
        : '';
    final bool hasToday =
        energy is Map &&
        energy['score'] is num &&
        nowBriefEnergyIsToday(
          energy['scoreDate'],
          DateTime.now(),
        );
    final Duration? delay = nowBriefEnergyWatchDelay(
      state: state,
      hasTodayScore: hasToday,
    );
    if (delay == null) return;
    // F87: one timer, one chain. The timer only starts
    // a read; _loadEnergy's completion re-arms the
    // watch from the FRESH state. Before, tick()
    // scheduled the next timer from the pre-read state
    // and a stopped state at arm time (stale
    // unauthorized/permission_needed) returned without
    // any timer, so the watch stayed dead for the whole
    // visit even after the entry read landed in
    // waiting_today and Health then published.
    _energyWatchTimer = Timer(delay, () {
      _energyWatchTimer = null;
      if (!mounted || !_appResumed) return;
      unawaited(
        _loadEnergy(
          requestPermission: _sectionLoadsStarted
              .contains('energy'),
        ),
      );
    });
  }

  /// F69 amendment: feed scroll offsets to the
  /// direction gate. Only flips are published, so
  /// reveal wrappers are not woken per scroll tick.
  void _onScrollDirection() {
    if (!_scrollController.hasClients) return;
    final ScrollPosition position = _scrollController.position;
    final NowBriefScrollDirection next = _scrollDirectionTracker
        .update(position.pixels);
    if (next != _scrollDirection.value) {
      _scrollDirection.value = next;
    }
    // F77: bottom reached = the one reveal pass is
    // done for this entry.
    if (!_revealPassComplete.value &&
        nowBriefRevealPassComplete(
          pixels: position.pixels,
          maxScrollExtent: position.maxScrollExtent,
        )) {
      _revealPassComplete.value = true;
    }
  }

  /// F69/F83: capsule/widget tap over an already-open
  /// Brief. Only the top page route queues the token:
  /// a Brief covered by another page is uncovered by
  /// the destination popUntil, and its didPopNext
  /// queues the entry then; a duplicate Brief lower in
  /// the stack must not burn or later replay a stale
  /// token. Sheets/dialogs above Brief keep it the
  /// top *page* route, so the tap still replays.
  void _onEntranceReplay() {
    if (!mounted || !_routeIsTopPage) return;
    _maybeQueueEntrance(
      NowBriefScreen._entranceReplaySignal.value,
      visible: _appResumed,
    );
  }

  /// F88 amendment: retained-route return gate.
  /// Queue the entrance replay only when Brief was
  /// hidden for at least nowBriefEntranceReplayAfter
  /// (or an entry token is already pending, e.g. the
  /// first entry or a long-absence replay queued
  /// during bring-forward — duplicate signals merge
  /// into it and must never cancel it). A short exit
  /// queues nothing: no gate close, no jump to top,
  /// no epoch bump, so scroll position, revealed
  /// cards and the one-pass state stay exactly as
  /// left, and unrevealed sections still reveal on
  /// the next downward scroll. The absence clock is
  /// only cleared once Brief is actually visible, so
  /// an early signal during bring-forward cannot
  /// spend a long absence before the resume that
  /// would have replayed it.
  void _maybeQueueEntrance(
    int token, {
    required bool visible,
  }) {
    if (_entryGate.hasPending) {
      // Duplicate signal for an entry already queued:
      // merge into it, never cancel it.
      _queueEntrance(token);
    } else if (_hiddenSince == null) {
      // Already on screen (duplicate widget/pill tap
      // while looking at Brief): no-op, so a running
      // entrance is never settled or replayed by it.
      _entryRevealGate.value = true;
    } else if (nowBriefEntranceMode(
          freshRoute: false,
          hiddenSince: _hiddenSince,
          now: DateTime.now(),
        ) ==
        NowBriefEntranceMode.animate) {
      _queueEntrance(token);
    } else {
      // Short retained return: settle cleanly in place.
      // No gate close, no jump to top, no epoch bump,
      // so scroll position and revealed cards stay as
      // left; anything still mid-flight (Title
      // gradient, Subtitle/card delay, heading sweep)
      // completes synchronously before this frame
      // paints, and sections built during the entrance
      // window settle instead of staggering.
      _entranceSettledMode = true;
      _titleGradientArmed = false;
      _settleEntranceSignal.value++;
      _entryRevealGate.value = true;
      _armEntranceSettledExpiry();
      if (mounted) setState(() {});
    }
    if (visible) _hiddenSince = null;
  }

  /// Settled mode covers only the entrance
  /// window (Title 0 + Subtitle 500ms + cards 1500ms
  /// + 500ms reveal + buffer). After it, sections
  /// first built by scrolling reveal with the normal
  /// downward
  /// pass instead of settling forever.
  void _armEntranceSettledExpiry() {
    _entranceSettledTimer?.cancel();
    _entranceSettledTimer = Timer(
      const Duration(milliseconds: nowBriefEntranceWindowMs),
      () {
        _entranceSettledTimer = null;
        if (!mounted || !_entranceSettledMode) return;
        setState(() => _entranceSettledMode = false);
      },
    );
  }

  /// Queue one physical entry and reset the reveal
  /// pass for it. Duplicate signals for the same entry
  /// merge into the pending token without resetting
  /// twice. Data, section loads, frozen card order and
  /// simulation are untouched — presentation only, so
  /// replaying never reloads or janks on data work.
  void _queueEntrance(int token, {bool resetReveal = true}) {
    final bool hadPending = _entryGate.hasPending;
    if (!_entryGate.queue(token)) return;
    if (resetReveal && !hadPending) {
      // A replay is an animated entry by definition;
      // settled mode from a previous short retained
      // return must not leak into it.
      _entranceSettledMode = false;
      _entranceSettledTimer?.cancel();
      _entranceSettledTimer = null;
      _titleGradientArmed = true;
      _entryGateOpenedAt = null;
      _entryRevealGate.value = false;
      // The jump to the top is not an upward scroll:
      // reset the direction gate first so the replayed
      // entrance stagger animates instead of settling.
      _scrollDirectionTracker.reset();
      _scrollDirection.value = NowBriefScrollDirection.none;
      // A new entry re-arms the one reveal pass.
      _revealedCardKeys.clear();
      _revealPassComplete.value = false;
      if (_scrollController.hasClients) {
        _scrollController.jumpTo(0);
      }
      if (mounted) {
        setState(() {
          _revealEpoch++;
        });
      } else {
        _revealEpoch++;
      }
    }
    _scheduleEntryConsume();
    _armEntryGateWatchdog();
  }

  /// Gate actually opened on a visible frame: the
  /// Title/Subtitle/section sequence starts now.
  void _onEntryGateOpened() {
    // F93: anchor the entrance stagger here (see
    // _entryGateOpenedAt).
    _entryGateOpenedAt = DateTime.now();
    _entryRevealGate.value = true;
  }

  /// Consume the pending entry token on a visible
  /// frame. Two post-frame hops: the first lets the
  /// reset (epoch re-key + scroll to top) paint with
  /// cards held hidden, the second lets the resumed
  /// activity present that frame. An animated entry
  /// additionally waits for the push transition to
  /// complete before opening the gate, so the Title
  /// reveal/gradient and the Subtitle 500ms delay
  /// are seen in full instead of burning behind the
  /// slide. A settled short-retained entry has
  /// nothing to burn, so it consumes at once.
  /// Retained routes have a completed route
  /// animation and never wait. The F86 watchdog
  /// remains the blank-page fail-safe, but it too
  /// waits out a transition still in flight (bounded)
  /// instead of force-opening mid-slide.
  void _scheduleEntryConsume() {
    if (!_entryGate.hasPending) return;
    final int generation = ++_entryConsumeGeneration;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted || generation != _entryConsumeGeneration) {
        return;
      }
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (!mounted || generation != _entryConsumeGeneration) {
          return;
        }
        void attemptConsume() {
          if (!mounted ||
              generation != _entryConsumeGeneration ||
              !_entryGate.hasPending) {
            return;
          }
          final int? consumed = _entryGate.consume(
            resumed: _appResumed,
            topPageRoute: _routeIsTopPage,
          );
          if (consumed != null) {
            _entryGateWatchdog?.cancel();
            _onEntryGateOpened();
          } else {
            // F86: the hop missed — a cached flag said
            // not-visible. Never leave the token pending
            // with no retry: the watchdog re-checks with
            // ground truth and opens the gate once Brief
            // is provably on screen.
            _armEntryGateWatchdog(
              delay: const Duration(milliseconds: 400),
            );
          }
        }

        final Animation<double>? routeAnimation =
            ModalRoute.of(context)?.animation;
        if (_entranceSettledMode ||
            routeAnimation == null ||
            routeAnimation.status ==
                AnimationStatus.completed ||
            routeAnimation.status ==
                AnimationStatus.dismissed) {
          attemptConsume();
          return;
        }
        Timer? fallback;
        void onStatus(AnimationStatus status) {
          if (status != AnimationStatus.completed &&
              status != AnimationStatus.dismissed) {
            return;
          }
          routeAnimation.removeStatusListener(onStatus);
          fallback?.cancel();
          attemptConsume();
        }

        routeAnimation.addStatusListener(onStatus);
        // Bounded fail-safe only: a transition still
        // running keeps its status listener and the
        // gate stays closed until it lands; opening
        // early would burn the Title/Subtitle
        // sequence behind the slide. Only a route
        // animation that never reports completion is
        // forced after 2.5s so the page can never
        // stay blank behind the gate.
        fallback = Timer(
          const Duration(milliseconds: 2500),
          () {
            routeAnimation.removeStatusListener(onStatus);
            attemptConsume();
          },
        );
      });
    });
  }

  /// F86 fail-safe: while an entry token is pending,
  /// poll ground truth (binding lifecycle + route
  /// isCurrent, not the cached flags the one-shot hop
  /// trusted) and force-consume as soon as Brief is
  /// actually visible. The normal path consumes in
  /// ~2 frames, so the 900ms first check only ever
  /// fires on a stuck entry; the stagger then still
  /// plays in full, just late. While genuinely
  /// backgrounded or covered (sheet/dialog/page
  /// above) it keeps waiting instead of burning the
  /// animation off-screen.
  void _armEntryGateWatchdog({
    Duration delay = const Duration(milliseconds: 900),
  }) {
    if (!_entryGate.hasPending) return;
    _entryGateWatchdog?.cancel();
    _entryGateWatchdog = Timer(delay, () {
      if (!mounted || !_entryGate.hasPending) return;
      final AppLifecycleState? lifecycle =
          WidgetsBinding.instance.lifecycleState;
      final bool lifecycleResumed =
          lifecycle == null ||
          lifecycle == AppLifecycleState.resumed;
      final ModalRoute<dynamic>? route = ModalRoute.of(context);
      final bool routeCurrent = route == null || route.isCurrent;
      if (!nowBriefEntryGateForceOpen(
        hasPending: _entryGate.hasPending,
        lifecycleResumed: lifecycleResumed,
        routeCurrent: routeCurrent,
      )) {
        _armEntryGateWatchdog(
          delay: const Duration(milliseconds: 400),
        );
        return;
      }
      // A push transition still in flight is not a
      // stuck gate: opening now would burn the
      // Title/Subtitle sequence behind the slide.
      // Wait for it, bounded so a route animation
      // that never completes cannot blank the page.
      final Animation<double>? routeAnimation = route?.animation;
      if (!_entranceSettledMode &&
          routeAnimation != null &&
          routeAnimation.status == AnimationStatus.forward &&
          routeAnimation.value < 1 &&
          delay < const Duration(milliseconds: 2500)) {
        _armEntryGateWatchdog(
          delay: delay + const Duration(milliseconds: 400),
        );
        return;
      }
      // Ground truth says visible: repair the cached
      // flags the missed hop trusted, then consume.
      _appResumed = true;
      _routeIsTopPage = true;
      final int? consumed = _entryGate.consume(
        resumed: true,
        topPageRoute: true,
      );
      if (consumed != null) {
        _onEntryGateOpened();
      }
    });
  }

  @override
  void didPush() {
    _routeIsTopPage = true;
    _scheduleEntryConsume();
  }

  @override
  void didPushNext() {
    // The observer only reports PageRoutes, so only a
    // page covers Brief here; sheets and dialogs
    // opened inside Brief are part of the same entry
    // and must not re-arm the animation.
    _routeIsTopPage = false;
    _hiddenSince ??= DateTime.now();
    // Covered by a page — absence clock starts and
    // a mid-flight entrance settles unseen.
    _settleEntranceSignal.value++;
    _periodTimer?.cancel();
    _periodTimer = null;
  }

  @override
  void didPopNext() {
    _routeIsTopPage = true;
    _syncPeriodOnReturn();
    // Returning to Brief from a page above it (or a
    // destination popUntil uncovering it) replays
    // only after a long absence; a quick detour to
    // the page above keeps the page as left (F88).
    _maybeQueueEntrance(
      NowBriefScreen.issueEntryToken(),
      visible: _appResumed,
    );
  }

  @override
  void didPop() {
    _routeIsTopPage = false;
    // Route closed: this entry is over. Reopening
    // creates a fresh route and replays in full.
  }

  /// F69: drop a stale-day Energy map from the process
  /// cache in place (entry/resume). Simulation state is
  /// separate display-only state and is never touched.
  void _sanitizeEnergyDay() {
    final Map<dynamic, dynamic>? data = _data;
    final Object? energy = data?['energy'];
    if (data == null || energy is! Map) return;
    final Map<dynamic, dynamic> clean = nowBriefSanitizeEnergy(
      energy,
      DateTime.now(),
    );
    if (identical(clean, energy)) return;
    final Map<dynamic, dynamic> next = <dynamic, dynamic>{
      ...data,
      'energy': clean,
    };
    _data = next;
    _lastData = next;
  }

  /// F69: one timer to local midnight (+1s so the date
  /// has actually rolled), then re-arm for the next day.
  void _scheduleEnergyDayReset() {
    _energyDayTimer?.cancel();
    final DateTime now = DateTime.now();
    _energyDayTimer = Timer(
      nowBriefNextDayBoundary(now).difference(now) +
          const Duration(seconds: 1),
      () {
        if (!mounted) return;
        _resetEnergyForNewDay();
        _scheduleEnergyDayReset();
      },
    );
  }

  /// F69: at the date change yesterday's score, delta,
  /// mascot and advice leave the card at once — the
  /// honest waiting state shows instead — and the SDK
  /// is re-read for today's point. Only when the card
  /// has been seen: an unseen card must not pop the
  /// consent dialog at midnight; its reveal/entry read
  /// covers it, and the native statusMap gate already
  /// hides the stale score from the widget highlight.
  void _resetEnergyForNewDay() {
    final Object? energy = _data?['energy'];
    if (energy is Map) {
      final DateTime now = DateTime.now();
      final Map<dynamic, dynamic> clean = <dynamic, dynamic>{
        ...nowBriefSanitizeEnergy(energy, now),
        // Stamp the reset so a cached statusMap read
        // landing after it cannot resurrect yesterday.
        'fetchedAt': now.millisecondsSinceEpoch,
      };
      if (clean['score'] is! num && clean['state'] == 'ok') {
        clean['state'] = 'waiting_today';
      }
      _merge(<dynamic, dynamic>{'energy': clean});
    }
    if (_sectionLoadsStarted.contains('energy')) {
      unawaited(_loadEnergy());
    }
  }

  /// F62: warm the mascot poster + native video cache
  /// for the level a known score maps to, ahead of
  /// the card building, so the mascot paints with the
  /// score instead of trailing the other cards.
  void _preloadMascotFor(Object? energy) {
    // F69: never warm yesterday's mascot level.
    if (energy is Map &&
        energy['score'] is num &&
        nowBriefEnergyIsToday(energy['scoreDate'], DateTime.now())) {
      _EnergyMascotState.preload(
        _energyLevel((energy['score'] as num).toInt()),
      );
    }
  }

  /// F27/F43: cached Energy Score first (instant paint,
  /// only when it is not older than what is already on
  /// screen), then the SDK refresh merges over it, so a
  /// revised score updates number, delta, level and
  /// mascot together. Opening Brief is the consent entry
  /// point; [force] is the card tap after a
  /// denial/unauthorized state. Concurrent calls queue
  /// exactly one follow-up instead of being dropped, so
  /// a resume landing mid-read still gets a fresh read
  /// after it.
  Future<void> _loadEnergy({
    bool force = false,
    bool requestPermission = true,
  }) async {
    if (_energyLoadRunning) {
      _energyLoadPending = true;
      _energyLoadPendingForce = _energyLoadPendingForce || force;
      _energyLoadPendingRequestPermission =
          _energyLoadPendingRequestPermission ||
          requestPermission;
      return;
    }
    _energyLoadRunning = true;
    try {
      try {
        final Map<dynamic, dynamic>? cached =
            await LiveBridgePlatform.getNowBriefEnergy();
        if (cached != null && mounted) {
          final Object? current = _data?['energy'];
          final int cachedAt = (cached['fetchedAt'] as num?)?.toInt() ?? 0;
          final int currentAt = current is Map
              ? (current['fetchedAt'] as num?)?.toInt() ?? 0
              : 0;
          if (cachedAt >= currentAt) {
            _preloadMascotFor(cached);
            _merge(<dynamic, dynamic>{'energy': cached});
          }
        }
      } catch (_) {}
      try {
        final Map<dynamic, dynamic>? fresh =
            await LiveBridgePlatform.refreshNowBriefEnergy(
              requestPermission: requestPermission,
              force: force,
            );
        if (fresh != null && mounted) {
          _preloadMascotFor(fresh);
          _merge(<dynamic, dynamic>{'energy': fresh});
        }
      } catch (_) {}
    } finally {
      _energyLoadRunning = false;
      if (_energyLoadPending && mounted) {
        final bool pendingForce = _energyLoadPendingForce;
        final bool pendingRequest =
            _energyLoadPendingRequestPermission;
        _energyLoadPending = false;
        _energyLoadPendingForce = false;
        _energyLoadPendingRequestPermission = false;
        unawaited(
          _loadEnergy(
            force: pendingForce,
            requestPermission: pendingRequest,
          ),
        );
      } else {
        _energyLoadPending = false;
        _energyLoadPendingForce = false;
        _energyLoadPendingRequestPermission = false;
        // F87: re-arm the watch from the fresh state
        // after EVERY completed read (entry, resume,
        // card reveal, watch tick). This is what keeps
        // capture alive when the state that armed the
        // watch was stale-stopped, and what schedules
        // the next 5s/30s check without a second chain.
        if (mounted &&
            _appResumed &&
            _contentSettings.includes('energy')) {
          _startEnergyWatch();
        }
      }
    }
  }

  /// Evidenced per-period page gradient (a -> b) plus the
  /// topping glow colour, light and dark configs.
  ({Color a, Color b, Color topping}) _background(
    NowBriefPeriod period,
    bool dark, {
    bool weekend = false,
  }) {
    switch (period) {
      case NowBriefPeriod.morning:
        // F45 REA: meshGradientMorningWeekend exists
        // for light weekend mornings (a #FFD9DC,
        // b #C1EDFF, topping #FFF2C5); dark keeps
        // meshGradientMorningDark (no weekend dark
        // array in the APK).
        if (!dark && weekend) {
          return (
            a: const Color(0xFFFFD9DC),
            b: const Color(0xFFC1EDFF),
            topping: const Color(0xFFFFF2C5),
          );
        }
        return dark
            ? (
                a: const Color(0xFF2B374D),
                b: const Color(0xFF131929),
                topping: const Color(0xFF33535A),
              )
            : (
                a: const Color(0xFFF2FFEB),
                b: const Color(0xFFC7E6FF),
                topping: const Color(0xFFB4FFFC),
              );
      case NowBriefPeriod.midday:
      case NowBriefPeriod.afternoon:
        return dark
            ? (
                a: const Color(0xFF393620),
                b: const Color(0xFF0E1C1A),
                topping: const Color(0xFF484E32),
              )
            : (
                a: const Color(0xFFFFFFAF),
                b: const Color(0xFFE3FCCB),
                topping: const Color(0xFFFFECAF),
              );
      case NowBriefPeriod.evening:
      case NowBriefPeriod.night:
        return dark
            ? (
                a: const Color(0xFF482A39),
                b: const Color(0xFF171224),
                topping: const Color(0xFF4F3C60),
              )
            : (
                a: const Color(0xFFCFE7FF),
                b: const Color(0xFFE6DBFF),
                topping: const Color(0xFFFFEDCD),
              );
    }
  }

  /// F45 mesh approximation of SESL MeshGradientView:
  /// three full-screen radial fields in the exact REA
  /// colours — a top-left, topping top-right, b
  /// bottom — blended, no alpha dimming of the fields
  /// themselves.
  Widget _meshBackground(({Color a, Color b, Color topping}) bg) {
    Widget field(Color color, Alignment center) {
      return DecoratedBox(
        decoration: BoxDecoration(
          gradient: RadialGradient(
            center: center,
            radius: 1.35,
            colors: <Color>[color, color.withValues(alpha: 0)],
            stops: const <double>[0, 1],
          ),
        ),
      );
    }

    return Stack(
      fit: StackFit.expand,
      children: <Widget>[
        ColoredBox(color: bg.b),
        field(bg.a, const Alignment(-0.9, -1)),
        field(bg.topping, const Alignment(0.95, -0.85)),
        field(bg.b, const Alignment(0.2, 1.05)),
      ],
    );
  }

  /// F52 per-card reveal. Native REA boundary: Smart
  /// Suggestions has no generic-card scroll reveal; its
  /// moments_content_1..3_anim sets are container
  /// entrances inside Moments cards (500ms alpha 0->1
  /// accelerate-decelerate + translateY 15dp->0
  /// decelerate, offsets 0/200/300ms, no scale). The
  /// clone reuses those exact motion values, but the
  /// viewport trigger is Cường's requested behaviour,
  /// not a claimed native mechanism. Cards already on
  /// screen keep the 0/200/300ms stagger; a card first
  /// reached by scrolling down starts at once. F69
  /// amendment: scrolling back up never starts or
  /// replays a reveal — cards settle instantly.
  Widget _stagger(
    int index,
    Widget child, {
    String? id,
    VoidCallback? onVisible,
  }) {
    final String revealKey = '${id ?? index}';
    return _NowBriefReveal(
      // F69: epoch in the key is the widget-entry
      // replay mechanism; within one epoch keys are
      // stable across data merges as before.
      key: ValueKey<String>(
        'now-brief-reveal-$_revealEpoch-$revealKey',
      ),
      index: index,
      direction: _scrollDirection,
      entryGate: _entryRevealGate,
      // Short retained return settles the entrance
      // window; settle signal completes anything
      // still in flight when Brief hides/returns.
      entranceSettled: _entranceSettledMode,
      settleSignal: _settleEntranceSignal,
      // F93: late-built visible sections animate
      // now, not after a fresh stagger (see
      // nowBriefSectionRevealDelayMs).
      entranceGateOpenedAt: _entryGateOpenedAt,
      layoutSignal: _revealLayoutSignal,
      alreadyRevealed: _revealedCardKeys.contains(revealKey),
      passComplete: _revealPassComplete,
      onRevealStarted: () => _revealedCardKeys.add(revealKey),
      onVisible: onVisible,
      child: child,
    );
  }

  String _weatherDescription(AppStrings strings, Object? code) {
    if (code is! num) return strings.nowBriefWeatherTitle;
    final int c = code.toInt();
    if (c == 0) return strings.nowBriefWeatherClear;
    if (c == 1 || c == 2) return strings.nowBriefWeatherPartly;
    if (c == 3) return strings.nowBriefWeatherCloudy;
    if (c == 45 || c == 48) return strings.nowBriefWeatherFog;
    if (c >= 51 && c <= 57) return strings.nowBriefWeatherDrizzle;
    if ((c >= 61 && c <= 67) || (c >= 80 && c <= 82)) {
      return c >= 80
          ? strings.nowBriefWeatherShowers
          : strings.nowBriefWeatherRain;
    }
    if ((c >= 71 && c <= 77) || c == 85 || c == 86) {
      return strings.nowBriefWeatherSnow;
    }
    if (c >= 95) return strings.nowBriefWeatherThunder;
    return strings.nowBriefWeatherTitle;
  }

  Future<void> _requestWeather() async {
    // F62: repeat taps while permission/locating is
    // already running are ignored; the spinner on the
    // card is the feedback, not stacked dialogs.
    if (nowBriefWeatherTapBusy(_weatherTapPhase)) return;
    // F60: tapping a weather card with no ward is the
    // explicit precise-location request, even if the
    // user previously kept approximate permission.
    await _loadWeather(forceFine: true, tap: true);
  }

  // F55: page title/subtitle come from
  // now_brief_greeting.dart (BriefMessageRepository
  // REA: TimeType buckets + weekend lists + weather
  // matrix, verbatim greeting_*/insight_description_*
  // strings). The F5 headline/sub-headline pickers
  // that lived here froze one entry per period and
  // mis-mapped snow/thunder/fog to rainy/cloudy.


  /// Weather card colours (F56 REA, see
  /// now_brief_weather_card.dart): native background
  /// is weather_background_1 (blue) in a day brief and
  /// weather_background_9 (purple) in an evening
  /// brief, regardless of condition or dark mode. The
  /// PRECIPITATION background is chosen by card schema,
  /// not by rain, and the clone has no precipitation
  /// card. F55 composed Samsung Weather widget
  /// condition gradients over this, so an evening
  /// cloudy card stayed blue; that composition is gone.
  List<Color> _weatherCardGradient(NowBriefPeriod period) {
    List<Color> gradientFor(NowBriefPeriod p) =>
        nowBriefWeatherBlueBackground(p)
            ? const <Color>[Color(0xB36B92F9), Color(0xB351B6FA)]
            : const <Color>[Color(0xE58484C5), Color(0x998D75A3)];
    final NowBriefPeriod? from = _transitionFromPeriod;
    if (from == null || _periodTransitionT >= 1) {
      return gradientFor(period);
    }
    final List<Color> a = gradientFor(from);
    final List<Color> b = gradientFor(period);
    return <Color>[
      Color.lerp(a[0], b[0], _periodTransitionT)!,
      Color.lerp(a[1], b[1], _periodTransitionT)!,
    ];
  }

  /// F56 native insight row
  /// (suggestion_ui_view_weather_insight): title 13sp
  /// w400 #CCFCFCFF, description 13sp w600 #FCFCFF,
  /// description marginTop 1dp, row marginBottom 12dp.
  Widget _weatherInsightRow(String title, String description) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 12),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text(
            title,
            style: LbTextStyles.body.copyWith(
              fontFamily: _briefFontFamily,
              fontFamilyFallback: _briefFontFallback,
              fontSize: 13,
              fontWeight: FontWeight.w400,
              letterSpacing: 0,
              height: 1.25,
              color: const Color(0xCCFCFCFF),
            ),
          ),
          const SizedBox(height: 1),
          Text(
            description,
            style: LbTextStyles.body.copyWith(
              fontFamily: _briefFontFamily,
              fontFamilyFallback: _briefFontFallback,
              fontSize: 13,
              fontWeight: FontWeight.w600,
              letterSpacing: 0,
              height: 1.25,
              color: const Color(0xFFFCFCFF),
            ),
          ),
        ],
      ),
    );
  }


  /// Fallback glyph drawn only when the Samsung Weather
  /// package icon cannot be read at runtime. Shapes and
  /// colours measured from weather_ic_* vectors (REA):
  /// sun disc #FFCF50 with #D5BB75 rim, moon crescent
  /// #BFD6DE, cloud #FFFFFF/#F1F1F1, thunder bolt
  /// #FFEE57 over grey cloud #959595/#858383, snow
  /// #D3F2FF, rain streaks white. Unknown code falls back
  /// to the period sun/moon, never an invented condition.
  Widget _weatherGlyph(int code, bool isDay, {double size = 46}) {
    const Color white = Color(0xFFFFFFFF);
    const Color cloudShade = Color(0xFFF1F1F1);
    final Widget orb = isDay
        ? Container(
            width: size * 0.72,
            height: size * 0.72,
            decoration: const BoxDecoration(
              shape: BoxShape.circle,
              color: Color(0xFFFFCF50),
              border: Border.fromBorderSide(
                BorderSide(color: Color(0xFFD5BB75), width: 3),
              ),
            ),
          )
        : Icon(
            Icons.nightlight_round,
            size: size * 0.78,
            color: const Color(0xFFBFD6DE),
          );
    final bool fog = code == 45 || code == 48;
    final bool drizzle = code >= 51 && code <= 57;
    final bool rain = (code >= 61 && code <= 67) || (code >= 80 && code <= 82);
    final bool snow = (code >= 71 && code <= 77) || code == 85 || code == 86;
    final bool thunder = code >= 95;
    if (code <= 0 && !fog && !drizzle && !rain && !snow && !thunder) {
      return SizedBox(
        width: size,
        height: size,
        child: Center(child: orb),
      );
    }
    final IconData? under = thunder
        ? Icons.flash_on
        : snow
        ? Icons.ac_unit
        : (rain || drizzle)
        ? Icons.water_drop
        : fog
        ? Icons.foggy
        : null;
    return SizedBox(
      width: size,
      height: size,
      child: Stack(
        children: <Widget>[
          if (code <= 2) Positioned(left: 0, top: 0, child: orb),
          Positioned(
            left: code <= 2 ? size * 0.3 : size * 0.08,
            top: code <= 2 ? size * 0.34 : size * 0.05,
            child: Icon(
              Icons.cloud,
              // F23: WMO 1 mainly clear keeps a small
              // cloud under a dominant sun/moon, WMO 2
              // partly cloudy the larger cloud.
              size: size * (code == 1 ? 0.52 : 0.72),
              color: thunder ? const Color(0xFF959595) : white,
            ),
          ),
          if (code > 2 && !thunder)
            Positioned(
              left: size * 0.02,
              top: size * 0.22,
              child: Icon(Icons.cloud, size: size * 0.5, color: cloudShade),
            ),
          if (under != null)
            Positioned(
              left: size * 0.3,
              bottom: 0,
              child: Icon(
                under,
                size: size * 0.36,
                color: thunder
                    ? const Color(0xFFFFEE57)
                    : snow
                    ? const Color(0xFFD3F2FF)
                    : white,
              ),
            ),
        ],
      ),
    );
  }

  /// Samsung Weather runtime icon when readable, else the
  /// measured fallback glyph.
  Widget _weatherIcon(Object? png, int code, bool isDay, {double size = 46}) {
    if (png is Uint8List && png.isNotEmpty) {
      return Image.memory(
        png,
        width: size,
        height: size,
        cacheWidth: (size * 3).round(),
        cacheHeight: (size * 3).round(),
        fit: BoxFit.contain,
        gaplessPlayback: true,
      );
    }
    return _weatherGlyph(code, isDay, size: size);
  }

  Widget _hourlyColumn(AppStrings strings, Map<dynamic, dynamic> item) {
    const Color white = Color(0xFFFCFCFF);
    final String time = item['time']?.toString() ?? '';
    final String hour = time.length >= 16 ? time.substring(11, 16) : '';
    final Object? temp = item['temperature'];
    final int code = item['weatherCode'] is num
        ? (item['weatherCode'] as num).toInt()
        : -1;
    final bool isDay = item['isDay'] is bool ? item['isDay'] as bool : true;
    return Column(
      children: <Widget>[
        Text(
          hour,
          style: LbTextStyles.body.copyWith(
            fontFamily: _briefFontFamily,
            fontFamilyFallback: _briefFontFallback,
            fontSize: 11,
            fontWeight: FontWeight.w400,
            letterSpacing: 0,
            height: 1.2,
            color: white,
          ),
        ),
        const SizedBox(height: 6),
        _weatherIcon(item['iconPng'], code, isDay, size: 26),
        const SizedBox(height: 6),
        Text(
          temp is num ? '${nowBriefDisplayCurrentDegrees(temp)}°' : '—',
          style: LbTextStyles.body.copyWith(
            fontFamily: _briefNumFontFamily,
            fontFamilyFallback: _briefNumFontFallback,
            fontSize: 13,
            color: white,
            fontWeight: FontWeight.w600,
            letterSpacing: 0,
            height: 1.2,
          ),
        ),
      ],
    );
  }

  /// F60 amendment: sunrise/sunset column in the
  /// hourly strip, native reference format — event
  /// time on top, Samsung Weather sun icon
  /// (ic_widget_sunrise / ic_widget_sunset rendered at
  /// runtime), label truncated in the temperature row
  /// ("Hoàng…" in the reference). The twilight glyph
  /// is only the unreadable-package fallback, coloured
  /// with the REA sunset sun tone #F08E8E / sunrise
  /// disc tone #FFCF50.
  Widget _sunEventColumn(
    AppStrings strings,
    NowBriefWeatherStripSlot slot,
    Object? iconPng,
  ) {
    const Color white = Color(0xFFFCFCFF);
    final bool sunrise = slot.sunEvent == NowBriefSunEventKind.sunrise;
    final String time =
        '${slot.at.hour.toString().padLeft(2, '0')}:'
        '${slot.at.minute.toString().padLeft(2, '0')}';
    return Column(
      children: <Widget>[
        Text(
          time,
          style: LbTextStyles.body.copyWith(
            fontFamily: _briefFontFamily,
            fontFamilyFallback: _briefFontFallback,
            fontSize: 11,
            fontWeight: FontWeight.w400,
            letterSpacing: 0,
            height: 1.2,
            color: white,
          ),
        ),
        const SizedBox(height: 6),
        if (iconPng is Uint8List && iconPng.isNotEmpty)
          Image.memory(
            iconPng,
            width: 26,
            height: 26,
            cacheWidth: 78,
            cacheHeight: 78,
            fit: BoxFit.contain,
            gaplessPlayback: true,
          )
        else
          SizedBox(
            width: 26,
            height: 26,
            child: Icon(
              Icons.wb_twilight,
              size: 24,
              color: sunrise
                  ? const Color(0xFFFFCF50)
                  : const Color(0xFFF08E8E),
            ),
          ),
        const SizedBox(height: 6),
        Text(
          sunrise ? strings.nowBriefSunriseLabel : strings.nowBriefSunsetLabel,
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          textAlign: TextAlign.center,
          style: LbTextStyles.body.copyWith(
            fontFamily: _briefFontFamily,
            fontFamilyFallback: _briefFontFallback,
            fontSize: 13,
            color: white,
            fontWeight: FontWeight.w600,
            letterSpacing: 0,
            height: 1.2,
          ),
        ),
      ],
    );
  }

  Widget _weatherCard({
    required AppStrings strings,
    required bool dark,
    required NowBriefPeriod period,
    required Map<dynamic, dynamic>? weather,
  }) {
    final Object? temp = weather?['temperature'];
    final bool hasWeather = temp is num;
    final Object? high = weather?['high'];
    final Object? low = weather?['low'];
    final Object? uv = weather?['uvIndex'];
    final Object? aqi = weather?['usAqi'];
    // F59: render ward only. Any non-ward level (legacy
    // district/city snapshot) is treated as absent.
    final String place = weather?['placeLevel'] == 0
        ? (weather?['placeName']?.toString() ?? '').trim()
        : '';
    final int code = weather?['weatherCode'] is num
        ? (weather!['weatherCode'] as num).toInt()
        : -1;
    // F15: real is_day from Open-Meteo; period is only
    // the fallback for caches written before F15.
    final bool isDay = weather?['isDay'] is bool
        ? weather!['isDay'] as bool
        : period == NowBriefPeriod.morning ||
              period == NowBriefPeriod.midday ||
              period == NowBriefPeriod.afternoon;
    final List<Color> gradient = _weatherCardGradient(period);
    // F56/F58: Cường chose the detailed hourly design
    // for every period; the compact DAY variant REA
    // found is deliberately not rendered. Period still
    // controls only the blue/purple background.
    const Color white = Color(0xFFFCFCFF);
    final Widget glyph = _weatherIcon(weather?['iconPng'], code, isDay);
    // F18: the strip slides with the clock — entries from
    // earlier hours drop off and the next six show, even
    // before the hourly refresh lands (native now caches
    // 12 hours). Unparseable times are kept as-is.
    final DateTime nowForStrip = DateTime.now();
    final DateTime hourStart = DateTime(
      nowForStrip.year,
      nowForStrip.month,
      nowForStrip.day,
      nowForStrip.hour,
    );
    final List<dynamic> hourly = weather?['hourly'] is List
        ? weather!['hourly'] as List<dynamic>
        : const <dynamic>[];
    final String sunset = (weather?['sunset']?.toString() ?? '').trim();
    final DateTime? sunsetAt = DateTime.tryParse(sunset);
    // F60 amendment: real sunrise/sunset times (today
    // and tomorrow, so a strip crossing midnight still
    // catches tomorrow's sunrise) inserted
    // chronologically into the six columns; the last
    // hourly column drops off, total stays six.
    List<DateTime> sunTimes(List<String> keys) => <DateTime>[
      for (final String key in keys)
        if (DateTime.tryParse((weather?[key]?.toString() ?? '').trim())
            case final DateTime at)
          at,
    ];
    final List<NowBriefWeatherStripSlot> strip = nowBriefWeatherStrip(
      hourly: hourly,
      windowStart: hourStart,
      sunrises: sunTimes(<String>['sunrise', 'tomorrowSunrise']),
      sunsets: sunTimes(<String>['sunset', 'tomorrowSunset']),
    );
    final Object? sunriseIconPng = weather?['sunriseIconPng'];
    final Object? sunsetIconPng = weather?['sunsetIconPng'];
    final String sunsetTime =
        sunsetAt != null &&
            sunsetAt.isAfter(DateTime.now()) &&
            sunset.length >= 16
        ? sunset.substring(11, 16)
        : '';
    final Object? yesterdayHigh = weather?['yesterdayHigh'];
    final Object? tomorrowHigh = weather?['tomorrowHigh'];
    // F60 REA: UV is a native InsightType (8), but the
    // clone value is Open-Meteo daily-max UV. Showing it
    // as a current row at 21:27 was wrong. It is now a
    // daytime-only, explicitly maximum row; after sunset
    // current AQI, then tomorrow's range, fill the row.
    final bool showUv =
        uv is num &&
        nowBriefShowUvInsight(
          isDay: isDay,
          hasSunset: sunsetAt != null,
          sunsetAhead: sunsetTime.isNotEmpty,
        );
    // F67: the sun row names the next solar event
    // (sunrise before dawn, sunset in daytime,
    // tomorrow's sunrise after sunset), never
    // "don't miss sunset" at 00:53.
    final NowBriefWeatherStripSlot? nextSun =
        nowBriefNextSunEvent(
          now: DateTime.now(),
          sunrises: sunTimes(
            <String>['sunrise', 'tomorrowSunrise'],
          ),
          sunsets: sunTimes(
            <String>['sunset', 'tomorrowSunset'],
          ),
        );
    // F78: Cường's four insight groups, max two rows.
    // Priority rain -> health -> temperature -> solar
    // -> general; solar stays when no warning needs it.
    String insightTime(DateTime? at) => at == null
        ? ''
        : '${at.hour.toString().padLeft(2, '0')}:'
              '${at.minute.toString().padLeft(2, '0')}';
    Widget insightRow(NowBriefWeatherInsight insight) {
      // F81 amendment: native short title + short
      // sentence; no appended umbrella/advice text.
      final String rainTitle = insight.storm
          ? strings.nowBriefStormTitle
          : strings.nowBriefRainTitle;
      final (String title, String description) = switch (insight.kind) {
        NowBriefWeatherInsightKind.rainStart => (
          rainTitle,
          insight.storm
              ? strings.nowBriefStormStartAt(insightTime(insight.at))
              : strings.nowBriefRainStartAt(insightTime(insight.at)),
        ),
        NowBriefWeatherInsightKind.rainStop => (
          rainTitle,
          strings.nowBriefRainStopAt(insightTime(insight.at)),
        ),
        NowBriefWeatherInsightKind.rainScattered => (
          rainTitle,
          insight.storm
              ? strings.nowBriefStormScattered
              : strings.nowBriefRainScattered,
        ),
        NowBriefWeatherInsightKind.rainPossible => (
          rainTitle,
          insight.storm
              ? strings.nowBriefStormPossible
              : insight.genericPossible
              ? strings.nowBriefRainPossibleSoon
              : insight.evening
              ? strings.nowBriefRainPossibleEvening
              : strings.nowBriefRainPossibleAfternoon,
        ),
        NowBriefWeatherInsightKind.healthAqi => (
          strings.nowBriefAirQualityTitle,
          strings.nowBriefHealthAqi,
        ),
        NowBriefWeatherInsightKind.healthUv => (
          strings.nowBriefProtectSkinTitle,
          strings.nowBriefHealthUv((insight.value ?? 0).round()),
        ),
        NowBriefWeatherInsightKind.healthHeat => (
          strings.nowBriefHeatTitle,
          strings.nowBriefHealthHeat,
        ),
        NowBriefWeatherInsightKind.healthWind => (
          strings.nowBriefWindTitle,
          strings.nowBriefHealthWind,
        ),
        NowBriefWeatherInsightKind.healthHumidity => (
          strings.nowBriefHumidityTitle,
          strings.nowBriefHealthHumidity,
        ),
        NowBriefWeatherInsightKind.temperatureToday => (
          strings.nowBriefTodayTemperature,
          switch (insight.comparison) {
            NowBriefTempComparison.higher ||
            NowBriefTempComparison.aLittleHigher =>
              strings.nowBriefTempTodayHigher,
            NowBriefTempComparison.lower ||
            NowBriefTempComparison.aLittleLower =>
              strings.nowBriefTempTodayLower,
            _ => strings.nowBriefTempTodaySimilar,
          },
        ),
        NowBriefWeatherInsightKind.temperatureTomorrow => (
          strings.nowBriefTomorrowTemperature,
          switch (insight.comparison) {
            NowBriefTempComparison.higher ||
            NowBriefTempComparison.aLittleHigher =>
              strings.nowBriefTempTomorrowHigher,
            NowBriefTempComparison.lower ||
            NowBriefTempComparison.aLittleLower =>
              strings.nowBriefTempTomorrowLower,
            _ => strings.nowBriefTempTomorrowSimilar,
          },
        ),
        NowBriefWeatherInsightKind.solar => (
          insight.sunEvent == NowBriefSunEventKind.sunrise
              ? strings.nowBriefDontMissSunrise
              : strings.nowBriefDontMissSunset,
          insight.sunEvent == NowBriefSunEventKind.sunrise
              ? strings.nowBriefSunriseAt(insightTime(insight.at))
              : strings.nowBriefSunsetAt(insightTime(insight.at)),
        ),
        NowBriefWeatherInsightKind.generalSunny => (
          strings.nowBriefSunnyTitle,
          strings.nowBriefGeneralSunny,
        ),
        NowBriefWeatherInsightKind.generalCloudy => (
          strings.nowBriefCloudyTitle,
          strings.nowBriefGeneralCloudy,
        ),
        NowBriefWeatherInsightKind.generalIdeal => (
          strings.nowBriefOutdoorsTitle,
          strings.nowBriefGeneralIdeal,
        ),
      };
      return _weatherInsightRow(title, description);
    }

    final List<Widget> insights = nowBriefWeatherInsights(
      now: DateTime.now(),
      period: period,
      hourly: hourly,
      weatherCode: code,
      temperature: temp is num ? temp : null,
      high: high is num ? high : null,
      yesterdayHigh: yesterdayHigh is num ? yesterdayHigh : null,
      tomorrowHigh: tomorrowHigh is num ? tomorrowHigh : null,
      uvIndex: uv is num ? uv : null,
      usAqi: aqi is num ? aqi : null,
      humidity: weather?['humidity'] is num
          ? weather!['humidity'] as num
          : null,
      windSpeed: weather?['windSpeed'] is num
          ? weather!['windSpeed'] as num
          : null,
      apparentTemperature: weather?['apparentTemperature'] is num
          ? weather!['apparentTemperature'] as num
          : null,
      showUv: showUv,
      nextSun: nextSun,
    ).map(insightRow).toList();
    // F62: tap feedback row. Busy phases show a small
    // spinner with the current step; denied/error
    // phases name what happened and stay tappable.
    final NowBriefWeatherTapPhase tapPhase = _weatherTapPhase;
    final String? tapStatusText = switch (tapPhase) {
      NowBriefWeatherTapPhase.idle => null,
      NowBriefWeatherTapPhase.permission =>
        strings.nowBriefWeatherRequestingPermission,
      NowBriefWeatherTapPhase.locating =>
        strings.nowBriefWeatherLocating,
      NowBriefWeatherTapPhase.denied => strings.nowBriefWeatherDenied,
      NowBriefWeatherTapPhase.permanentDenied =>
        strings.nowBriefWeatherPermanentDenied,
      NowBriefWeatherTapPhase.error => strings.nowBriefWeatherLoadError,
      NowBriefWeatherTapPhase.openFailed =>
        strings.nowBriefWeatherOpenFailed,
    };
    final Widget? tapStatusRow = tapStatusText == null
        ? null
        : Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              if (nowBriefWeatherTapBusy(tapPhase)) ...<Widget>[
                const Padding(
                  padding: EdgeInsets.only(top: 2),
                  child: SizedBox(
                    width: 16,
                    height: 16,
                    child: CircularProgressIndicator(
                      strokeWidth: 2,
                      color: white,
                    ),
                  ),
                ),
                const SizedBox(width: 10),
              ],
              Expanded(
                child: Text(
                  tapStatusText,
                  style: LbTextStyles.body.copyWith(
                    fontFamily: _briefFontFamily,
                    fontFamilyFallback: _briefFontFallback,
                    fontSize: 14,
                    fontWeight: FontWeight.w400,
                    letterSpacing: 0,
                    height: 1.25,
                    color: white,
                  ),
                ),
              ),
            ],
          );
    final Widget card = Container(
      width: double.infinity,
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        gradient: LinearGradient(
          begin: Alignment.topCenter,
          end: Alignment.bottomCenter,
          colors: gradient,
        ),
        borderRadius: BorderRadius.circular(30),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          // F56/F58 detailed header for every period:
          // F15/F25 merged header (icon left, temp 28sp
          // w600, condition + high/low right-aligned
          // maxWidth 107dp).
          // Place name wraps in full, never ellipsis
          // (F11: native 91dp cap cut real ward names).
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              glyph,
              const SizedBox(width: 10),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text(
                      hasWeather ? '${nowBriefDisplayCurrentDegrees(temp)}°' : '—',
                      maxLines: 1,
                      softWrap: false,
                      style: LbTextStyles.display.copyWith(
                        fontFamily: _briefNumFontFamily,
                        fontFamilyFallback: _briefNumFontFallback,
                        fontSize: 28,
                        fontWeight: FontWeight.w600,
                        height: 1.15,
                        letterSpacing: -0.3,
                        color: white,
                      ),
                    ),
                    if (place.isNotEmpty)
                      Row(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: <Widget>[
                          const Padding(
                            padding: EdgeInsets.only(top: 1),
                            child: Icon(
                              Icons.place_outlined,
                              size: 14,
                              color: white,
                            ),
                          ),
                          const SizedBox(width: 2),
                          Expanded(
                            child: Text(
                              place,
                              maxLines: 2,
                              softWrap: true,
                              style: LbTextStyles.body.copyWith(
                                fontFamily: _briefFontFamily,
                                fontFamilyFallback: _briefFontFallback,
                                fontSize: 12,
                                fontWeight: FontWeight.w400,
                                letterSpacing: 0,
                                height: 1.25,
                                color: white,
                              ),
                            ),
                          ),
                        ],
                      ),
                  ],
                ),
              ),
              const SizedBox(width: 10),
              if (hasWeather)
                ConstrainedBox(
                  constraints: const BoxConstraints(maxWidth: 107),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.end,
                    children: <Widget>[
                      Text(
                        _weatherDescription(strings, weather?['weatherCode']),
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                        textAlign: TextAlign.right,
                        style: LbTextStyles.body.copyWith(
                          fontFamily: _briefFontFamily,
                          fontFamilyFallback: _briefFontFallback,
                          fontSize: 13,
                          fontWeight: FontWeight.w400,
                          letterSpacing: 0,
                          height: 1.25,
                          color: white,
                        ),
                      ),
                      if (high is num && low is num)
                        Text(
                          '↑${nowBriefDisplayDailyHighDegrees(high)}° / ↓${nowBriefDisplayDailyLowDegrees(low)}°',
                          maxLines: 1,
                          softWrap: false,
                          style: LbTextStyles.body.copyWith(
                            fontFamily: _briefNumFontFamily,
                            fontFamilyFallback: _briefNumFontFallback,
                            fontSize: 13,
                            fontWeight: FontWeight.w500,
                            letterSpacing: 0,
                            height: 1.25,
                            color: white,
                          ),
                        ),
                    ],
                  ),
                ),
            ],
          ),
          if (tapStatusRow != null) ...<Widget>[
            const SizedBox(height: 12),
            AnimatedSwitcher(
              duration: const Duration(milliseconds: 180),
              child: KeyedSubtree(
                key: ValueKey<NowBriefWeatherTapPhase>(tapPhase),
                child: tapStatusRow,
              ),
            ),
          ] else if (!hasWeather) ...<Widget>[
            const SizedBox(height: 12),
            Text(
              strings.nowBriefWeatherTapToGrant,
              style: LbTextStyles.body.copyWith(
                fontFamily: _briefFontFamily,
                fontFamilyFallback: _briefFontFallback,
                fontSize: 14,
                fontWeight: FontWeight.w400,
                letterSpacing: 0,
                height: 1.25,
                color: white,
              ),
            ),
          ],
          // F56 hourly detailed: divider + six-column
          // strip (hour, small icon, temp). F60
          // amendment: a sunrise/sunset inside the
          // window is inserted chronologically as its
          // own column (reference 17:41 "Hoàng…"),
          // dropping the last hourly column.
          if (hasWeather && strip.isNotEmpty) ...<Widget>[
            const SizedBox(height: 14),
            const Divider(color: Color(0x59FFFFFF), height: 1),
            const SizedBox(height: 12),
            Row(
              children: <Widget>[
                for (final NowBriefWeatherStripSlot slot in strip)
                  Expanded(
                    child: slot.isSunEvent
                        ? _sunEventColumn(
                            strings,
                            slot,
                            slot.sunEvent == NowBriefSunEventKind.sunrise
                                ? sunriseIconPng
                                : sunsetIconPng,
                          )
                        : _hourlyColumn(strings, slot.hourly!),
                  ),
              ],
            ),
          ],
          // F56 insight section:
          // divider, container marginTop 16dp, at most
          // two rows (comparison / sunset / UV / AQI).
          if (hasWeather && insights.isNotEmpty) ...<Widget>[
            const SizedBox(height: 14),
            const Divider(color: Color(0x59FFFFFF), height: 1),
            const SizedBox(height: 16),
            ...insights,
          ],
        ],
      ),
    );
    // F62 amendment: real weather data + location
    // permission present -> tap opens Samsung Weather.
    // Missing permission (even with cached weather) or
    // no data keeps the F62 permission/loading flow.
    final bool openWeatherApp =
        hasWeather && weather?['permissionGranted'] != false;
    return GestureDetector(
      onTap: () {
        unawaited(LiveBridgeHaptics.selection());
        if (!openWeatherApp) {
          unawaited(_requestWeather());
          return;
        }
        unawaited(() async {
          final bool opened =
              await LiveBridgePlatform.openNowBriefWeather();
          if (!opened && mounted) {
            _setWeatherTapPhase(
              NowBriefWeatherTapPhase.openFailed,
            );
          }
        }());
      },
      behavior: HitTestBehavior.opaque,
      child: card,
    );
  }

  // F12 native card layouts (FEATURE-REA sec. N).
  Color _cardFill(bool dark) =>
      dark ? const Color(0x38000000) : const Color(0x61FFFFFF);
  Color _cardStroke(bool dark) =>
      dark ? const Color(0x1AFFFFFF) : const Color(0x4DFFFFFF);
  Color _cardText(bool dark) =>
      dark ? const Color(0xFFFCFCFF) : const Color(0xFF010102);

  BoxDecoration _cardBox(bool dark) => BoxDecoration(
    color: _cardFill(dark),
    borderRadius: BorderRadius.circular(30),
    border: Border.all(color: _cardStroke(dark)),
  );

  /// F17/F25 shared battery tiers (Cường): charging
  /// blue wins every tier, else 0-15 red, 16-30 yellow,
  /// 31-100 green. (light, base) gradient pair; light
  /// variants darker so percent text stays readable on
  /// frost. Used by wearable rows and the phone card.
  (Color, Color) _batteryTierColors(bool dark, int level, bool charging) {
    if (charging) {
      return dark
          ? (const Color(0xFF7DB8FF), const Color(0xFF4DA3FF))
          : (const Color(0xFF4DA3FF), const Color(0xFF1B6FE0));
    }
    if (level <= 15) {
      return dark
          ? (const Color(0xFFFF8A8A), const Color(0xFFED5F64))
          : (const Color(0xFFED5F64), const Color(0xFFD93636));
    }
    if (level <= 30) {
      return dark
          ? (const Color(0xFFFFD97A), const Color(0xFFFFC94D))
          : (const Color(0xFFE8A812), const Color(0xFFB77900));
    }
    return dark
        ? (const Color(0xFF7AE2A8), const Color(0xFF3DD68C))
        : (const Color(0xFF34C759), const Color(0xFF1E9E4A));
  }

  /// Wearable battery card: title 17 w600 marginBottom 8,
  /// rows icon 24 + name 17 w400 marginStart 12, right
  /// percent 12 w600 + bar 30x9 radius 4.5, row padV 18.
  /// F17 colour tiers (Cường): 0-15 red, 16-30 yellow,
  /// 31-100 green; charging blue wins every tier, with
  /// the real Samsung SystemUI charging bolt before the
  /// percent (runtime lookup, never redrawn; unreadable
  /// keeps blue percent/bar only).
  static Future<Uint8List?>? _chargingBoltFuture;

  Widget _devicesCard({required bool dark, required AppStrings strings}) {
    final Color text = _cardText(dark);
    final Color tint = dark ? const Color(0xFFE4E4E7) : const Color(0xFF252528);
    final List<
      ({
        String name,
        String kind,
        String? model,
        List<({String label, int level, bool charging})> parts,
      })
    >
    rows =
        <
          ({
            String name,
            String kind,
            String? model,
            List<({String label, int level, bool charging})> parts,
          })
        >[];
    final Object? raw = _data?['devices'];
    if (raw is List) {
      for (final Object? entry in raw) {
        if (entry is! Map) continue;
        final List<({String label, int level, bool charging})> parts =
            <({String label, int level, bool charging})>[];
        final Object? left = entry['budsBatteryLeft'];
        final Object? right = entry['budsBatteryRight'];
        final Object? caseLevel = entry['budsBatteryCase'];
        if (left is num) {
          parts.add((
            label: 'L',
            level: left.toInt(),
            charging: entry['budsChargingLeft'] == true,
          ));
        }
        if (right is num) {
          parts.add((
            label: 'R',
            level: right.toInt(),
            charging: entry['budsChargingRight'] == true,
          ));
        }
        if (caseLevel is num) {
          parts.add((
            label: strings.nowBriefCaseLabel,
            level: caseLevel.toInt(),
            charging: entry['budsChargingCase'] == true,
          ));
        }
        if (parts.isEmpty && entry['batteryLevel'] is num) {
          parts.add((
            label: '',
            level: (entry['batteryLevel'] as num).toInt(),
            charging: entry['charging'] == true,
          ));
        }
        if (parts.isEmpty) continue;
        rows.add((
          name: entry['name']?.toString() ?? '',
          kind: entry['kind']?.toString() ?? '',
          model: entry['budsModel']?.toString(),
          parts: parts,
        ));
      }
    }
    (Color, Color) tierColors(int level, bool charging) =>
        _batteryTierColors(dark, level, charging);

    Widget bar(int level, bool charging) {
      final (Color light, Color base) = tierColors(level, charging);
      return Container(
        width: 30,
        height: 9,
        decoration: BoxDecoration(
          color: dark ? const Color(0x1AFFFFFF) : const Color(0x1A000000),
          borderRadius: BorderRadius.circular(4.5),
        ),
        child: FractionallySizedBox(
          alignment: Alignment.centerLeft,
          widthFactor: (level.clamp(0, 100)) / 100,
          child: Container(
            decoration: BoxDecoration(
              gradient: LinearGradient(colors: <Color>[light, base]),
              borderRadius: BorderRadius.circular(4.5),
            ),
          ),
        ),
      );
    }

    Widget partRow(({String label, int level, bool charging}) part) => Row(
      mainAxisSize: MainAxisSize.min,
      children: <Widget>[
        if (part.label.isNotEmpty) ...<Widget>[
          SizedBox(
            width: 16,
            child: Text(
              part.label,
              textAlign: TextAlign.center,
              style: LbTextStyles.body.copyWith(
                fontFamily: _briefFontFamily,
                fontFamilyFallback: _briefFontFallback,
                fontSize: 12,
                fontWeight: FontWeight.w400,
                letterSpacing: 0,
                color: text,
              ),
            ),
          ),
          const SizedBox(width: 4),
        ],
        if (part.charging) ...<Widget>[
          FutureBuilder<Uint8List?>(
            future: _chargingBoltFuture ??=
                LiveBridgePlatform.getBudsChargingBoltIcon(),
            builder:
                (BuildContext context, AsyncSnapshot<Uint8List?> snapshot) {
                  final Uint8List? bytes = snapshot.data;
                  if (bytes == null || bytes.isEmpty) {
                    return const SizedBox.shrink();
                  }
                  return Image.memory(
                    bytes,
                    width: 8,
                    height: 11,
                    cacheWidth: 24,
                    fit: BoxFit.contain,
                    color: tierColors(part.level, true).$2,
                    colorBlendMode: BlendMode.srcIn,
                  );
                },
          ),
          const SizedBox(width: 2),
        ],
        Text(
          '${part.level}%',
          style: LbTextStyles.body.copyWith(
            fontFamily: _briefFontFamily,
            fontFamilyFallback: _briefFontFallback,
            fontSize: 12,
            fontWeight: FontWeight.w600,
            letterSpacing: 0,
            color: tierColors(part.level, part.charging).$2,
          ),
        ),
        const SizedBox(width: 4),
        bar(part.level, part.charging),
      ],
    );
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.all(16),
      decoration: _cardBox(dark),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text(
            strings.nowBriefDevicesTitle,
            style: LbTextStyles.body.copyWith(
              fontFamily: _briefFontFamily,
              fontFamilyFallback: _briefFontFallback,
              fontSize: 17,
              fontWeight: FontWeight.w600,
              letterSpacing: 0,
              color: text,
            ),
          ),
          const SizedBox(height: 8),
          if (rows.isEmpty)
            Text(
              strings.nowBriefDevicesEmpty,
              style: LbTextStyles.body.copyWith(
                fontFamily: _briefFontFamily,
                fontFamilyFallback: _briefFontFallback,
                fontSize: 14,
                fontWeight: FontWeight.w400,
                letterSpacing: 0,
                color: text,
              ),
            )
          else
            for (final row in rows)
              Padding(
                padding: const EdgeInsets.symmetric(vertical: 18),
                child: Row(
                  children: <Widget>[
                    _BriefDeviceIcon(
                      kind: row.kind,
                      model: row.model,
                      name: row.name,
                      dark: dark,
                      tint: tint,
                    ),
                    const SizedBox(width: 12),
                    Expanded(
                      child: Text(
                        row.name,
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                        style: LbTextStyles.body.copyWith(
                          fontFamily: _briefFontFamily,
                          fontFamilyFallback: _briefFontFallback,
                          fontSize: 17,
                          fontWeight: FontWeight.w400,
                          letterSpacing: 0,
                          color: dark
                              ? const Color(0xFFFAFAFF)
                              : const Color(0xFF010102),
                        ),
                      ),
                    ),
                    const SizedBox(width: 12),
                    Column(
                      crossAxisAlignment: CrossAxisAlignment.end,
                      children: <Widget>[
                        for (final part in row.parts) partRow(part),
                      ],
                    ),
                  ],
                ),
              ),
        ],
      ),
    );
  }

  /// Phone battery card (travel battery layout): minH 141,
  /// pad 16, title 17 w600, spacer 16, percent 14 w600 +
  /// status 14 marginStart 8, bar full width h15 marginTop 6.
  /// F19: one status line only (the duplicate subtitle in
  /// Cường's 05:04 screenshot is gone), live via the
  /// battery broadcast stream; percent + bar follow
  /// the F17 tiers (F25), charging blue + Samsung bolt.
  Widget _phoneCard({
    required bool dark,
    required AppStrings strings,
    required num? level,
    required bool charging,
  }) {
    final Color text = _cardText(dark);
    final int percent = level?.toInt() ?? 0;
    // F25: phone percent + bar use the same F17 tiers
    // as wearable rows (0-15 red, 16-30 yellow, 31-100
    // green, charging blue + Samsung bolt), gradient
    // light -> base. Live F19 stream unchanged.
    final (Color tierLight, Color tierBase) = _batteryTierColors(
      dark,
      percent,
      charging,
    );
    final List<Color> gradient = <Color>[tierLight, tierBase];
    final Color accent = tierBase;
    return Container(
      width: double.infinity,
      constraints: const BoxConstraints(minHeight: 141),
      padding: const EdgeInsets.all(16),
      decoration: _cardBox(dark),
      // F25: title anchored to the same top padding as
      // the device/wellbeing cards (was end-aligned in
      // the min-height box, so the title sat lower).
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        mainAxisAlignment: MainAxisAlignment.start,
        children: <Widget>[
          Text(
            strings.nowBriefPhoneTitle,
            style: LbTextStyles.body.copyWith(
              fontFamily: _briefFontFamily,
              fontFamilyFallback: _briefFontFallback,
              fontSize: 17,
              fontWeight: FontWeight.w600,
              letterSpacing: 0,
              color: text,
            ),
          ),
          const SizedBox(height: 24),
          Row(
            children: <Widget>[
              if (charging) ...<Widget>[
                FutureBuilder<Uint8List?>(
                  future: _chargingBoltFuture ??=
                      LiveBridgePlatform.getBudsChargingBoltIcon(),
                  builder:
                      (
                        BuildContext context,
                        AsyncSnapshot<Uint8List?> snapshot,
                      ) {
                        final Uint8List? bytes = snapshot.data;
                        if (bytes == null || bytes.isEmpty) {
                          return const SizedBox.shrink();
                        }
                        return Image.memory(
                          bytes,
                          width: 10,
                          height: 14,
                          fit: BoxFit.contain,
                          color: accent,
                          colorBlendMode: BlendMode.srcIn,
                        );
                      },
                ),
                const SizedBox(width: 4),
              ],
              Text(
                level is num ? '$percent%' : '—',
                style: LbTextStyles.body.copyWith(
                  fontFamily: _briefFontFamily,
                  fontFamilyFallback: _briefFontFallback,
                  fontSize: 14,
                  fontWeight: FontWeight.w600,
                  letterSpacing: 0,
                  color: level is num ? accent : text,
                ),
              ),
              const SizedBox(width: 8),
              Text(
                charging
                    ? strings.nowBriefCharging
                    : strings.nowBriefNotCharging,
                style: LbTextStyles.body.copyWith(
                  fontFamily: _briefFontFamily,
                  fontFamilyFallback: _briefFontFallback,
                  fontSize: 14,
                  fontWeight: FontWeight.w400,
                  letterSpacing: 0,
                  color: text,
                ),
              ),
            ],
          ),
          const SizedBox(height: 6),
          Container(
            height: 15,
            decoration: BoxDecoration(
              color: dark ? const Color(0x4DC9C9CC) : const Color(0x33C9C9CC),
              borderRadius: BorderRadius.circular(7.5),
            ),
            child: FractionallySizedBox(
              alignment: Alignment.centerLeft,
              widthFactor: (percent.clamp(0, 100)) / 100,
              child: Container(
                decoration: BoxDecoration(
                  gradient: LinearGradient(colors: gradient),
                  borderRadius: BorderRadius.circular(7.5),
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }

  /// F19/F26 Digital Wellbeing card. Native layout REA
  /// sec. N3 (title 16 bold, big 24, detail 12, green
  /// #0FCF6E graph) restyled to Cường's reference image
  /// (image-387f02a9.png): advice line above the card
  /// with a blue phrase, white rounded card, bold title,
  /// large number, sub-line, long green pill bar with
  /// the percent at its end. Content stays today's real
  /// UsageStats (screen time + most-used app share); the
  /// image's walking screen time is NOT shown because
  /// LiveBridge does not measure it. Advice is
  /// rule-based on those real numbers (clone thresholds:
  /// top app >=50% and >=1 h, total >=6 h, >=4 h, else
  /// light), never invented. Without Usage Access the
  /// card is honest and tapping opens system settings.
  /// F79 Health & Wellness card: real Health Connect
  /// sleep/activity/hydration lines (selector in
  /// now_brief_health_insights.dart). Permission and
  /// empty states are honest; tap shows the Samsung
  /// Health connect guide (F83 route).
  Widget _healthCard({
    required bool dark,
    required AppStrings strings,
    required NowBriefPeriod period,
    required Map<dynamic, dynamic>? health,
  }) {
    final Color text = _cardText(dark);
    final Color accent = dark
        ? const Color(0xFF86C1C2)
        : const Color(0xFF3E85FB);
    final String state = health?['state']?.toString() ?? 'loading';
    final List<NowBriefHealthLine> lines = nowBriefHealthLines(
      period: period,
      health: health,
      now: DateTime.now(),
    );
    String duration(int minutes) =>
        strings.nowBriefDuration(minutes ~/ 60, minutes % 60);
    (IconData, String) render(NowBriefHealthLine line) =>
        switch (line.kind) {
          NowBriefHealthLineKind.sleepGood => (
            Icons.nightlight_round,
            strings.nowBriefHealthSleepGood(
              duration(line.value),
              line.extra > 0 ? duration(line.extra) : '',
            ),
          ),
          NowBriefHealthLineKind.sleepShort => (
            Icons.nightlight_round,
            strings.nowBriefHealthSleepShort(duration(line.value)),
          ),
          NowBriefHealthLineKind.sleepLate => (
            Icons.nightlight_round,
            strings.nowBriefHealthSleepLate(duration(line.value)),
          ),
          NowBriefHealthLineKind.sleepRegular => (
            Icons.nightlight_round,
            strings.nowBriefHealthSleepRegular(duration(line.value)),
          ),
          NowBriefHealthLineKind.activityGoal => (
            Icons.check,
            strings.nowBriefHealthActivityGoal(line.value, line.extra),
          ),
          NowBriefHealthLineKind.activityRemaining => (
            Icons.directions_walk,
            strings.nowBriefHealthActivityRemaining(
              line.value,
              line.extra,
            ),
          ),
          NowBriefHealthLineKind.activityBelowAverage => (
            Icons.directions_walk,
            strings.nowBriefHealthActivityBelow(line.value, line.extra),
          ),
          NowBriefHealthLineKind.activitySummary => (
            Icons.directions_walk,
            strings.nowBriefHealthActivitySummary(line.value, line.extra),
          ),
          NowBriefHealthLineKind.hydrationTip => (
            Icons.water_drop,
            strings.nowBriefHealthHydration(
              (line.value / 10).toStringAsFixed(1),
            ),
          ),
          NowBriefHealthLineKind.stretchTip => (
            Icons.favorite_border,
            strings.nowBriefHealthStretch,
          ),
        };
    final Widget body;
    if (state == 'permission_needed' || health == null) {
      body = Text(
        strings.nowBriefHealthPermission,
        style: _briefStyle(15, FontWeight.w400, text),
      );
    } else if (state == 'unavailable') {
      body = Text(
        strings.nowBriefHealthUnavailable,
        style: _briefStyle(15, FontWeight.w400, text),
      );
    } else if (lines.isEmpty) {
      body = Text(
        strings.nowBriefHealthNoData,
        style: _briefStyle(15, FontWeight.w400, text),
      );
    } else {
      body = Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          for (int i = 0; i < lines.length; i++) ...<Widget>[
            if (i > 0) const SizedBox(height: 14),
            Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Container(
                  width: 34,
                  height: 34,
                  decoration: BoxDecoration(
                    color: switch (lines[i].kind) {
                      NowBriefHealthLineKind.sleepGood ||
                      NowBriefHealthLineKind.sleepShort ||
                      NowBriefHealthLineKind.sleepLate ||
                      NowBriefHealthLineKind.sleepRegular =>
                        const Color(0xFF4DA3FF),
                      NowBriefHealthLineKind.hydrationTip =>
                        const Color(0xFF35B6D9),
                      NowBriefHealthLineKind.stretchTip =>
                        const Color(0xFFFF5C8A),
                      _ => const Color(0xFF35C759),
                    },
                    shape: BoxShape.circle,
                  ),
                  child: Icon(
                    render(lines[i]).$1,
                    size: 19,
                    color: Colors.white,
                  ),
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: Text(
                    render(lines[i]).$2,
                    style: _briefStyle(15, FontWeight.w400, text),
                  ),
                ),
              ],
            ),
          ],
        ],
      );
    }
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Padding(
          padding: const EdgeInsets.fromLTRB(2, 20, 2, 12),
          child: NowBriefGradientHeading(
            prefix: strings.nowBriefHealthIntroPrefix,
            topic: strings.nowBriefHealthIntroTopic,
            suffix: strings.nowBriefHealthIntroSuffix,
            kind: NowBriefHeadingKind.health,
            dark: dark,
            style: _briefStyle(21, FontWeight.w400, text),
          ),
        ),
        GestureDetector(
          behavior: HitTestBehavior.opaque,
          // F81/F83 REA: native health documents carry a
          // card tap action/deep link into Samsung Health,
          // but no proven visible "Tap to open" button once
          // data is shared. Keep the whole-card tap; every
          // other state opens the connect guide instead of
          // silently reloading.
          onTap: () {
            _recordInteraction(
              'health',
              NowBriefInteractionStats.tapWeight,
            );
            if (state == 'ok') {
              unawaited(() async {
                final bool opened =
                    await LiveBridgePlatform.openSamsungHealth();
                if (!opened && mounted) {
                  _showHealthGuide(strings, dark);
                }
              }());
            } else {
              _showHealthGuide(strings, dark);
            }
          },
          child: Container(
            width: double.infinity,
            padding: const EdgeInsets.all(20),
            decoration: BoxDecoration(
              color: dark
                  ? const Color(0x38000000)
                  : const Color(0xF2FFFFFF),
              borderRadius: BorderRadius.circular(30),
              border: Border.all(color: _cardStroke(dark)),
            ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Text(
                  strings.nowBriefHealthTitle,
                  style: _briefStyle(18, FontWeight.w700, text),
                ),
                const SizedBox(height: 16),
                body,
                // Once data is shared there is no visible
                // open button/hint, matching the native
                // health layouts/resources. The guide pill
                // remains only for states that still need
                // the Samsung Health connection steps.
                if (state != 'ok') ...<Widget>[
                  const SizedBox(height: 16),
                  Align(
                    alignment: Alignment.centerRight,
                    child: Container(
                      padding: const EdgeInsets.symmetric(
                        horizontal: 14,
                        vertical: 8,
                      ),
                      decoration: BoxDecoration(
                        color: text,
                        borderRadius: BorderRadius.circular(999),
                      ),
                      child: Text(
                        strings.nowBriefHealthGuideTitle,
                        style: _briefStyle(
                          13,
                          FontWeight.w600,
                          dark
                              ? const Color(0xFF010102)
                              : const Color(0xFFFAFAFF),
                        ),
                      ),
                    ),
                  ),
                ],
              ],
            ),
          ),
        ),
      ],
    );
  }

  /// F81/F83: visible Samsung Health connect guide.
  /// Cường proved the working route on his Flip5:
  /// Samsung Health → Cài đặt → Kết nối sức khỏe
  /// → LiveBridge → cho phép tất cả. There is no
  /// Health Connect button; the only destination is
  /// Samsung Health, and returning reloads the card
  /// (resumed handler in didChangeAppLifecycleState).
  void _showHealthGuide(AppStrings strings, bool dark) {
    final Color text = _cardText(dark);
    unawaited(LiveBridgeHaptics.selection());
    showDialog<void>(
      context: context,
      builder: (BuildContext dialogContext) => AlertDialog(
        title: Text(
          strings.nowBriefHealthGuideTitle,
          style: _briefStyle(18, FontWeight.w700, text),
        ),
        content: Text(
          strings.nowBriefHealthGuideBody,
          style: _briefStyle(15, FontWeight.w400, text),
        ),
        actions: <Widget>[
          TextButton(
            onPressed: () => Navigator.of(dialogContext).pop(),
            child: Text(strings.cancel),
          ),
          FilledButton(
            onPressed: () {
              Navigator.of(dialogContext).pop();
              unawaited(LiveBridgePlatform.openSamsungHealth());
            },
            child: Text(strings.nowBriefEnergyOpenHealth),
          ),
        ],
      ),
    );
  }

  Widget _wellbeingCard({
    required bool dark,
    required AppStrings strings,
    required Map<dynamic, dynamic>? wellbeing,
  }) {
    final Color text = _cardText(dark);
    final bool granted = wellbeing?['permissionGranted'] == true;
    final Object? screenMs = wellbeing?['screenTimeMs'];
    final Object? topMs = wellbeing?['topAppMs'];
    final Object? share = wellbeing?['topAppShare'];
    final String topName = wellbeing?['topAppName']?.toString() ?? '';
    String duration(Object? ms) {
      if (ms is! num) return '—';
      // F69 audit: elapsed time floors, never rounds
      // up (23:59:36 must not render as 24 h 0 min).
      final int minutes = ms ~/ 60000;
      return strings.nowBriefDuration(minutes ~/ 60, minutes % 60);
    }

    final double shareValue = share is num ? share.toDouble().clamp(0, 1) : 0;
    final double screenHours = screenMs is num ? screenMs / 3600000 : 0;
    final double topHours = topMs is num ? topMs / 3600000 : 0;
    final String advice;
    final String highlight;
    if (!granted) {
      advice = strings.nowBriefWellbeingAdvicePermission;
      highlight = strings.nowBriefWellbeingAdvicePermissionHighlight;
    } else if (topName.isNotEmpty && shareValue >= 0.5 && topHours >= 1) {
      advice = strings.nowBriefWellbeingAdviceTopApp(topName);
      highlight = topName;
    } else if (screenHours >= 6) {
      advice = strings.nowBriefWellbeingAdviceHigh;
      highlight = strings.nowBriefWellbeingAdviceHighHighlight;
    } else if (screenHours >= 4) {
      advice = strings.nowBriefWellbeingAdviceMid;
      highlight = strings.nowBriefWellbeingAdviceMidHighlight;
    } else {
      advice = strings.nowBriefWellbeingAdviceLow;
      highlight = strings.nowBriefWellbeingAdviceLowHighlight;
    }
    final int highlightAt = advice.indexOf(highlight);
    // F83: this advice line is a section intro too, so
    // its highlighted phrase carries the REA native
    // blue gradient shader instead of flat blue/teal.
    final Widget adviceHeading = highlightAt < 0
        ? Text(
            advice,
            style: _briefStyle(18, FontWeight.w600, text, height: 1.25),
          )
        : NowBriefGradientHeading(
            prefix: advice.substring(0, highlightAt),
            topic: highlight,
            suffix: advice.substring(highlightAt + highlight.length),
            kind: NowBriefHeadingKind.wellbeing,
            dark: dark,
            style: _briefStyle(18, FontWeight.w600, text, height: 1.25),
          );

    final Widget card = Container(
      width: double.infinity,
      padding: const EdgeInsets.fromLTRB(20, 20, 20, 20),
      decoration: BoxDecoration(
        color: dark ? const Color(0x38000000) : const Color(0xF2FFFFFF),
        borderRadius: BorderRadius.circular(30),
        border: Border.all(color: _cardStroke(dark)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text(
            strings.nowBriefWellbeingTodayTitle,
            style: _briefStyle(18, FontWeight.w700, text),
          ),
          const SizedBox(height: 28),
          Text(
            granted ? duration(screenMs) : '—',
            style: _briefStyle(34, FontWeight.w700, text),
          ),
          const SizedBox(height: 4),
          Text(
            !granted
                ? strings.nowBriefWellbeingEmpty
                : topName.isNotEmpty
                ? strings.nowBriefWellbeingTopApp(topName, duration(topMs))
                : '',
            style: _briefStyle(14, FontWeight.w400, text),
          ),
          const SizedBox(height: 14),
          Container(
            height: 22,
            decoration: BoxDecoration(
              color: dark ? const Color(0x33FFFFFF) : const Color(0xFFD8D8D8),
              borderRadius: BorderRadius.circular(11),
            ),
            child: Stack(
              children: <Widget>[
                FractionallySizedBox(
                  alignment: Alignment.centerLeft,
                  widthFactor: granted ? shareValue : 0,
                  child: Container(
                    decoration: BoxDecoration(
                      color: const Color(0xFF0FCF6E),
                      borderRadius: BorderRadius.circular(11),
                    ),
                  ),
                ),
                Align(
                  alignment: Alignment.centerRight,
                  child: Padding(
                    padding: const EdgeInsets.only(right: 12),
                    child: Text(
                      granted && share is num
                          ? '${(share * 100).round()}%'
                          : '',
                      style: _briefStyle(
                        13,
                        FontWeight.w600,
                        shareValue > 0.82 ? const Color(0xFFFFFFFF) : text,
                      ),
                    ),
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
    final Widget section = Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Padding(
          padding: const EdgeInsets.fromLTRB(2, 0, 2, 12),
          child: adviceHeading,
        ),
        card,
      ],
    );
    if (granted) return section;
    return GestureDetector(
      onTap: () {
        unawaited(LiveBridgeHaptics.selection());
        unawaited(LiveBridgePlatform.openNowBriefUsageAccess());
      },
      behavior: HitTestBehavior.opaque,
      child: section,
    );
  }

  TextStyle _briefStyle(
    double size,
    FontWeight weight,
    Color color, {
    double? height,
  }) => LbTextStyles.body.copyWith(
    fontFamily: _briefFontFamily,
    fontFamilyFallback: _briefFontFallback,
    fontSize: size,
    fontWeight: weight,
    height: height,
    letterSpacing: 0,
    color: color,
  );

  String _newsTime(AppStrings strings, Object? publishedAt) {
    if (publishedAt is! num || publishedAt <= 0) return '';
    final DateTime at = DateTime.fromMillisecondsSinceEpoch(
      publishedAt.toInt(),
    );
    final Duration age = DateTime.now().difference(at);
    if (age.inMinutes < 1) return strings.nowBriefNewsJustNow;
    if (age.inMinutes < 60) {
      return strings.nowBriefNewsMinutesAgo(age.inMinutes);
    }
    if (age.inHours < 24) {
      return strings.nowBriefNewsHoursAgo(age.inHours);
    }
    String two(int v) => v.toString().padLeft(2, '0');
    return '${two(at.hour)}:${two(at.minute)} '
        '${two(at.day)}/${two(at.month)}';
  }

  static const List<String> _newsTopicIds = <String>[
    'technology',
    'ai',
    'security',
    'markets',
    'business',
    'sports',
    'entertainment',
    'world',
  ];

  List<String> _itemTopics(Map<dynamic, dynamic> item) {
    final Object? raw = item['topics'];
    if (raw is! List) return const <String>[];
    return <String>[
      for (final Object? t in raw)
        if (t is String && _newsTopicIds.contains(t)) t,
    ];
  }

  void _openNewsItem(Map<dynamic, dynamic> item) {
    final String link = item['link']?.toString() ?? '';
    if (link.isEmpty) return;
    unawaited(LiveBridgeHaptics.selection());
    // F42 learning signal, on-device only.
    unawaited(
      LiveBridgePlatform.recordNowBriefNewsSignal(
        link: link,
        topics: _itemTopics(item),
        action: 'open',
      ),
    );
    unawaited(LiveBridgePlatform.openNowBriefNewsLink(link));
  }

  /// Long-press a story: hide it and teach the ranker
  /// to show less of its topics.
  void _dismissNewsItem(AppStrings strings, Map<dynamic, dynamic> item) {
    final String link = item['link']?.toString() ?? '';
    if (link.isEmpty) return;
    unawaited(LiveBridgeHaptics.selection());
    showModalBottomSheet<void>(
      context: context,
      builder: (BuildContext sheetContext) {
        return SafeArea(
          child: ListTile(
            leading: const Icon(Icons.visibility_off_outlined),
            title: Text(strings.nowBriefNewsLessLikeThis),
            onTap: () {
              Navigator.of(sheetContext).pop();
              unawaited(
                LiveBridgePlatform.recordNowBriefNewsSignal(
                  link: link,
                  topics: _itemTopics(item),
                  action: 'dismiss',
                ),
              );
              final Map<dynamic, dynamic>? data = _data;
              final Object? news = data?['news'];
              if (data != null && news is Map) {
                final Object? rawItems = news['items'];
                final List<dynamic> kept = <dynamic>[
                  if (rawItems is List)
                    for (final Object? it in rawItems)
                      if (it is Map && it['link']?.toString() != link) it,
                ];
                _merge(<dynamic, dynamic>{
                  'news': <dynamic, dynamic>{...news, 'items': kept},
                });
              }
            },
          ),
        );
      },
    );
  }

  /// F42 topic picker (native Manage content /
  /// interests spirit, FEATURE-REA sec. AA). Choice
  /// is stored natively; saving refetches sections.
  Future<void> _showNewsTopicsSheet(
    AppStrings strings,
    bool dark,
    List<String> selected,
  ) async {
    unawaited(LiveBridgeHaptics.selection());
    // Process cache from before F42 has no
    // selectedTopics; ask native so saving the sheet
    // can never wipe a real choice.
    List<String> current = selected;
    try {
      final Map<dynamic, dynamic>? status =
          await LiveBridgePlatform.getNowBriefNews(_appNewsLanguage);
      final Object? raw = status?['selectedTopics'];
      if (raw is List) {
        current = <String>[
          for (final Object? t in raw)
            if (t is String && _newsTopicIds.contains(t)) t,
        ];
      }
      if (status != null && mounted) {
        _merge(<dynamic, dynamic>{'news': status});
      }
    } catch (_) {}
    if (!mounted) return;
    final Set<String> draft = <String>{...current};
    showModalBottomSheet<void>(
      context: context,
      builder: (BuildContext sheetContext) {
        return StatefulBuilder(
          builder: (BuildContext context, StateSetter setSheet) {
            return SafeArea(
              child: Padding(
                padding: const EdgeInsets.fromLTRB(20, 16, 20, 24),
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text(
                      strings.nowBriefNewsTopicsTitle,
                      style: _briefStyle(17, FontWeight.w600, _cardText(dark)),
                    ),
                    const SizedBox(height: 6),
                    Text(
                      strings.nowBriefNewsTopicsHint,
                      style: _briefStyle(
                        13,
                        FontWeight.w400,
                        dark
                            ? const Color(0xFFB7B7BB)
                            : const Color(0xFF636368),
                      ),
                    ),
                    const SizedBox(height: 14),
                    Wrap(
                      spacing: 8,
                      runSpacing: 8,
                      children: <Widget>[
                        for (final String id in _newsTopicIds)
                          FilterChip(
                            label: Text(strings.nowBriefNewsTopic(id)),
                            selected: draft.contains(id),
                            onSelected: (bool on) {
                              setSheet(() {
                                if (on) {
                                  draft.add(id);
                                } else {
                                  draft.remove(id);
                                }
                              });
                            },
                          ),
                      ],
                    ),
                    const SizedBox(height: 16),
                    Align(
                      alignment: Alignment.centerRight,
                      child: FilledButton(
                        onPressed: () async {
                          Navigator.of(sheetContext).pop();
                          final List<String> topics = <String>[
                            for (final String id in _newsTopicIds)
                              if (draft.contains(id)) id,
                          ];
                          await LiveBridgePlatform.setNowBriefNewsTopics(
                            topics,
                          );
                          _sectionAt.remove('news_$_appNewsLanguage');
                          unawaited(_loadNews(force: true));
                        },
                        child: Text(strings.nowBriefNewsDone),
                      ),
                    ),
                  ],
                ),
              ),
            );
          },
        );
      },
    );
  }

  /// F47 content settings, opened from the gear inside
  /// Open Now Brief. Native Smart Suggestions keeps
  /// these as preference screens: "Content to include"
  /// is a hard include/exclude choice and "Interests"
  /// is the priority semantic (FEATURE-REA sec. E/M/AA).
  /// Only the eight cards LiveBridge can really render
  /// are listed; the other native items have no real
  /// data source here and get no fake switch.
  void _showContentSettingsSheet(AppStrings strings, bool dark) {
    unawaited(LiveBridgeHaptics.selection());
    final Color text = _cardText(dark);
    final Color subText = dark
        ? const Color(0xFFB7B7BB)
        : const Color(0xFF636368);
    IconData iconFor(String id) => switch (id) {
      'weather' => Icons.wb_sunny_outlined,
      'alarm' => Icons.alarm,
      'energy' => Icons.favorite_border,
      'health' => Icons.monitor_heart_outlined,
      'devices' => Icons.watch_outlined,
      'phone' => Icons.phone_android_outlined,
      'wellbeing' => Icons.hourglass_empty,
      'music' => Icons.music_note_outlined,
      'news' => Icons.newspaper_outlined,
      _ => Icons.article_outlined,
    };
    showModalBottomSheet<void>(
      context: context,
      isScrollControlled: true,
      builder: (BuildContext sheetContext) {
        return StatefulBuilder(
          builder: (BuildContext context, StateSetter setSheet) {
            Widget sectionTitle(String title, String description) => Padding(
              padding: const EdgeInsets.fromLTRB(20, 20, 20, 4),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  Text(title, style: _briefStyle(17, FontWeight.w600, text)),
                  const SizedBox(height: 4),
                  Text(
                    description,
                    style: _briefStyle(13, FontWeight.w400, subText),
                  ),
                ],
              ),
            );
            Widget row({
              required String id,
              required bool value,
              required bool enabled,
              required ValueChanged<bool> onChanged,
            }) => Opacity(
              opacity: enabled ? 1 : 0.45,
              child: SwitchListTile(
                contentPadding: const EdgeInsets.symmetric(horizontal: 20),
                secondary: Icon(iconFor(id), size: 22, color: text),
                title: Text(
                  strings.nowBriefContentCardTitle(id),
                  style: _briefStyle(16, FontWeight.w400, text),
                ),
                value: value,
                onChanged: enabled
                    ? (bool next) {
                        unawaited(LiveBridgeHaptics.toggle(next));
                        onChanged(next);
                        setSheet(() {});
                      }
                    : null,
              ),
            );
            return SafeArea(
              child: FractionallySizedBox(
                heightFactor: 0.88,
                child: ListView(
                  padding: const EdgeInsets.only(bottom: 24),
                  children: <Widget>[
                    Padding(
                      padding: const EdgeInsets.fromLTRB(20, 16, 20, 0),
                      child: Text(
                        strings.nowBriefContentSettingsTitle,
                        style: _briefStyle(20, FontWeight.w600, text),
                      ),
                    ),
                    sectionTitle(
                      strings.nowBriefContentToIncludeTitle,
                      strings.nowBriefContentToIncludeDescription,
                    ),
                    // F86: weather is fixed first and
                    // always shown, so it has no toggle
                    // row here at all.
                    for (final String id in nowBriefContentCardIds)
                      if (id != nowBriefFixedFirstCardId)
                        row(
                          id: id,
                          value: _contentSettings.includes(id),
                          enabled: true,
                          onChanged: (bool next) {
                            unawaited(
                              _saveContentSettings(
                                _contentSettings.withIncluded(id, next),
                              ),
                            );
                          },
                        ),
                    // F81: no drag-order list and no
                    // Interests section here any more.
                    // Long-press drag on the page itself
                    // sets the order (and the widget
                    // boost); this sheet only toggles
                    // cards and can reset to automatic.
                    sectionTitle(
                      strings.nowBriefCardOrderTitle,
                      strings.nowBriefCardOrderDescription,
                    ),
                    if (_contentSettings.customOrder)
                      Padding(
                        padding: const EdgeInsets.fromLTRB(
                          20,
                          4,
                          20,
                          0,
                        ),
                        child: Align(
                          alignment: Alignment.centerLeft,
                          child: TextButton(
                            onPressed: () {
                              unawaited(
                                _saveContentSettings(
                                  _contentSettings.resetOrder(),
                                ),
                              );
                              setSheet(() {});
                            },
                            child: Text(
                              strings.nowBriefCardOrderReset,
                            ),
                          ),
                        ),
                      ),
                  ],
                ),
              ),
            );
          },
        );
      },
    );
  }

  /// F27 Energy Score card. Native layout REA sec. Y
  /// (suggestion_ui_view_energy_score_detail): frosted
  /// card padding 16, title 17 w600, score row with the
  /// level mascot 89dp at the end, status 20 w500,
  /// description 14. Level colours are the APK tokens
  /// energy_score_level_text_color_*: excellent
  /// #4DA9FF, good #A0F116, fair #FFE257, attention
  /// #FF9028. Numeric cut-offs are NOT in the APK and
  /// secondary sources disagree by one point
  /// (85/75/60 vs 86/76/61), so the thresholds below
  /// are the clone's unverified choice, to be checked
  /// against Samsung Health on device. F35: the four
  /// level mascots are real looping alpha videos
  /// extracted from Cuong's source video (mascot only,
  /// no stars) in assets/energy/*.webm.b64. When a
  /// real score exists, the score branch below always
  /// builds _EnergyMascot, which plays the video.
  /// Without a real
  /// score the card states exactly why (SDK missing,
  /// consent, developer mode, no recorded data).
  static final Map<String, Future<Uint8List?>> _energyIconFutures =
      <String, Future<Uint8List?>>{};

  String _energyLevel(int score) {
    if (score >= 85) return 'excellent';
    if (score >= 75) return 'good';
    if (score >= 60) return 'fair';
    return 'attention';
  }

  Widget _energyCard({
    required bool dark,
    required AppStrings strings,
    required Map<dynamic, dynamic>? energy,
  }) {
    final Color text = _cardText(dark);
    final Color subText = dark
        ? const Color(0xFFB7B7BB)
        : const Color(0xFF636368);
    final String state = energy?['state']?.toString() ?? 'permission_needed';
    final Object? scoreRaw = energy?['score'];
    final int? realScore = scoreRaw is num ? scoreRaw.toInt() : null;
    final int? score = _energySimOn
        ? _energySimScore.round().clamp(0, 100)
        : realScore;
    final Object? prevRaw = energy?['prevScore'];
    final int? prev = _energySimOn
        ? null
        : (prevRaw is num ? prevRaw.toInt() : null);
    final String level = score == null ? 'good' : _energyLevel(score);
    final Color levelColor = switch (level) {
      'excellent' => const Color(0xFF4DA9FF),
      'good' => dark ? const Color(0xFFA0F116) : const Color(0xFF5C9400),
      'fair' => dark ? const Color(0xFFFFE257) : const Color(0xFFB77900),
      _ => const Color(0xFFFF9028),
    };
    final String levelLabel = switch (level) {
      'excellent' => strings.nowBriefEnergyExcellent,
      'good' => strings.nowBriefEnergyGood,
      'fair' => strings.nowBriefEnergyFair,
      _ => strings.nowBriefEnergyAttention,
    };
    // F60 amendment: advice inside the card frame
    // under the score row, native reference geometry.
    // Native text is LLM-generated upstream (REA
    // HEALTH_ENERGY_SCORE_IS_BY_LLM), unreadable here;
    // clone wording follows the real level only and
    // makes no medical claims.
    final (String adviceTitle, String adviceBody) =
        switch (level) {
          'excellent' => (
            strings.nowBriefEnergyAdviceExcellentTitle,
            strings.nowBriefEnergyAdviceExcellentBody,
          ),
          'good' => (
            strings.nowBriefEnergyAdviceGoodTitle,
            strings.nowBriefEnergyAdviceGoodBody,
          ),
          'fair' => (
            strings.nowBriefEnergyAdviceFairTitle,
            strings.nowBriefEnergyAdviceFairBody,
          ),
          _ => (
            strings.nowBriefEnergyAdviceAttentionTitle,
            strings.nowBriefEnergyAdviceAttentionBody,
          ),
        };
    final String emptyText = switch (state) {
      'sdk_missing' => strings.nowBriefEnergySdkMissing,
      'unauthorized' => strings.nowBriefEnergyUnauthorized,
      'health_missing' => strings.nowBriefEnergyHealthMissing,
      'health_old' => strings.nowBriefEnergyHealthOld,
      'denied' => strings.nowBriefEnergyDenied,
      'no_data' => strings.nowBriefEnergyNoData,
      'waiting_today' => strings.nowBriefEnergyWaitingToday,
      'error' => strings.nowBriefEnergyError,
      _ => strings.nowBriefEnergyPermission,
    };
    // F60: icon is only rendered in the no-score state;
    // do not spend a platform call on first frame when
    // a real score is already showing.
    final Future<Uint8List?>? iconFuture = score == null
        ? _energyIconFutures.putIfAbsent(
            level,
            () => LiveBridgePlatform.getNowBriefEnergyIcon(level),
          )
        : null;

    final Widget card = Container(
      width: double.infinity,
      padding: const EdgeInsets.all(16),
      decoration: _cardBox(dark),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Row(
            children: <Widget>[
              Expanded(
                // F36: hidden simulation entry, like Buds
                // home (Round 413): long-press the title.
                // The card itself stays clean like native.
                child: GestureDetector(
                  onLongPress: () => _showEnergySimSheet(strings, dark),
                  behavior: HitTestBehavior.opaque,
                  child: Text(
                    strings.nowBriefEnergyTitle,
                    style: _briefStyle(17, FontWeight.w600, text),
                  ),
                ),
              ),
              if (_energySimOn) ...<Widget>[
                Container(
                  padding: const EdgeInsets.symmetric(
                    horizontal: 8,
                    vertical: 3,
                  ),
                  decoration: BoxDecoration(
                    color: levelColor.withValues(alpha: 0.18),
                    borderRadius: BorderRadius.circular(999),
                    border: Border.all(color: levelColor),
                  ),
                  child: Text(
                    strings.nowBriefEnergySimulated,
                    style: _briefStyle(12, FontWeight.w700, levelColor),
                  ),
                ),
                const SizedBox(width: 8),
              ],
              // Samsung Health mark: the real app icon by
              // runtime lookup (native fallback path),
              // small beside the title like other cards'
              // source marks.
              FutureBuilder<Uint8List?>(
                future: iconFuture,
                builder:
                    (BuildContext context, AsyncSnapshot<Uint8List?> snapshot) {
                      final Uint8List? bytes = snapshot.data;
                      if (score != null || bytes == null || bytes.isEmpty) {
                        return const SizedBox.shrink();
                      }
                      return Image.memory(
                        bytes,
                        width: 24,
                        height: 24,
                        cacheWidth: 72,
                        fit: BoxFit.contain,
                      );
                    },
              ),
            ],
          ),
          const SizedBox(height: 8),
          if (score != null) ...<Widget>[
            Row(
              crossAxisAlignment: CrossAxisAlignment.center,
              children: <Widget>[
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: <Widget>[
                      Row(
                        crossAxisAlignment: CrossAxisAlignment.baseline,
                        textBaseline: TextBaseline.alphabetic,
                        children: <Widget>[
                          Text(
                            '$score',
                            style: LbTextStyles.body.copyWith(
                              fontFamily: _briefNumFontFamily,
                              fontFamilyFallback: _briefNumFontFallback,
                              fontSize: 44,
                              fontWeight: FontWeight.w600,
                              height: 1.1,
                              letterSpacing: 0,
                              color: text,
                            ),
                          ),
                          if (prev != null && prev != score) ...<Widget>[
                            const SizedBox(width: 8),
                            Icon(
                              score > prev
                                  ? Icons.arrow_upward
                                  : Icons.arrow_downward,
                              size: 16,
                              color: levelColor,
                            ),
                            Text(
                              '${(score - prev).abs()}',
                              style: _briefStyle(
                                14,
                                FontWeight.w600,
                                levelColor,
                              ),
                            ),
                          ],
                        ],
                      ),
                      const SizedBox(height: 4),
                      Text(
                        levelLabel,
                        style: _briefStyle(20, FontWeight.w500, levelColor),
                      ),
                    ],
                  ),
                ),
                const SizedBox(width: 12),
                _EnergyMascot(level: level),
              ],
            ),
            const SizedBox(height: 16),
            Text(
              adviceTitle,
              style: _briefStyle(17, FontWeight.w600, text),
            ),
            const SizedBox(height: 6),
            Text(
              adviceBody,
              style: _briefStyle(
                14,
                FontWeight.w400,
                subText,
                height: 1.35,
              ),
            ),
          ] else ...<Widget>[
            Text('—', style: _briefStyle(34, FontWeight.w700, text)),
            const SizedBox(height: 4),
            Text(emptyText, style: _briefStyle(14, FontWeight.w400, subText)),
            // F94: one-line Energy diagnostic from the
            // native refresh outcome, so the exact
            // failure path is visible on device.
            if (energy?['diagnostic'] is String &&
                (energy!['diagnostic'] as String)
                    .isNotEmpty) ...<Widget>[
              const SizedBox(height: 6),
              Text(
                energy['diagnostic'] as String,
                style: _briefStyle(
                  11,
                  FontWeight.w400,
                  subText,
                ),
              ),
            ],
            if (state == 'unauthorized') ...<Widget>[
              const SizedBox(height: 16),
              const Divider(height: 1),
              const SizedBox(height: 14),
              Text(
                strings.nowBriefEnergyGuideTitle,
                style: _briefStyle(15, FontWeight.w600, text),
              ),
              const SizedBox(height: 8),
              Text(
                strings.nowBriefEnergyGuideSteps,
                style: _briefStyle(
                  14,
                  FontWeight.w400,
                  subText,
                  height: 1.45,
                ),
              ),
              const SizedBox(height: 14),
              Align(
                alignment: Alignment.centerLeft,
                child: FilledButton(
                  onPressed: () async {
                    unawaited(LiveBridgeHaptics.selection());
                    _energyRecheckOnResume = true;
                    final bool opened = await LiveBridgePlatform
                        .openSamsungHealth();
                    if (!opened) {
                      _energyRecheckOnResume = false;
                      unawaited(_loadEnergy(force: true));
                    }
                  },
                  child: Text(strings.nowBriefEnergyOpenHealth),
                ),
              ),
            ],
          ],
        ],
      ),
    );
    return GestureDetector(
      onTap: () {
        if (_energySimOn) return;
        unawaited(LiveBridgeHaptics.selection());
        if (score != null) {
          unawaited(LiveBridgePlatform.openSamsungHealth());
        } else {
          unawaited(_loadEnergy(force: true));
        }
      },
      behavior: HitTestBehavior.opaque,
      child: card,
    );
  }

  /// F36: Energy simulation panel (long-press title,
  /// Buds-style). Switch, slider and the four levels
  /// live here only; the card shows no simulation UI.
  void _showEnergySimSheet(AppStrings strings, bool dark) {
    unawaited(LiveBridgeHaptics.selection());
    showModalBottomSheet<void>(
      context: context,
      builder: (BuildContext sheetContext) {
        return StatefulBuilder(
          builder: (BuildContext context, StateSetter setSheet) {
            void update(void Function() change) {
              setState(change);
              setSheet(() {});
            }

            return SafeArea(
              child: Padding(
                padding: const EdgeInsets.fromLTRB(20, 16, 20, 24),
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Row(
                      children: <Widget>[
                        Expanded(
                          child: Text(
                            strings.nowBriefEnergySimulated,
                            style: _briefStyle(
                              17,
                              FontWeight.w600,
                              _cardText(dark),
                            ),
                          ),
                        ),
                        Switch(
                          value: _energySimOn,
                          onChanged: (bool value) =>
                              update(() => _energySimOn = value),
                        ),
                      ],
                    ),
                    if (_energySimOn) ...<Widget>[
                      Slider(
                        value: _energySimScore,
                        min: 0,
                        max: 100,
                        divisions: 100,
                        label: '${_energySimScore.round()}',
                        onChanged: (double value) =>
                            update(() => _energySimScore = value),
                      ),
                      Wrap(
                        spacing: 8,
                        children: <Widget>[
                          for (final (int, String) preset in <(int, String)>[
                            (92, strings.nowBriefEnergyExcellent),
                            (80, strings.nowBriefEnergyGood),
                            (68, strings.nowBriefEnergyFair),
                            (45, strings.nowBriefEnergyAttention),
                          ])
                            ChoiceChip(
                              label: Text('${preset.$1} ${preset.$2}'),
                              selected: _energySimScore.round() == preset.$1,
                              onSelected: (_) => update(
                                () => _energySimScore = preset.$1.toDouble(),
                              ),
                            ),
                        ],
                      ),
                      const SizedBox(height: 8),
                      Text(
                        strings.nowBriefEnergySimNote,
                        style: _briefStyle(
                          12,
                          FontWeight.w400,
                          dark
                              ? const Color(0xFFB7B7BB)
                              : const Color(0xFF636368),
                        ),
                      ),
                    ],
                  ],
                ),
              ),
            );
          },
        );
      },
    );
  }

  /// F58: installed-platform picker. The choice only
  /// decides which app the empty state opens; a real
  /// session from any app still wins on the card.
  void _showMusicPlatformPicker({
    required bool dark,
    required AppStrings strings,
    required Map<dynamic, dynamic>? music,
  }) {
    unawaited(LiveBridgeHaptics.selection());
    final Color text = _cardText(dark);
    final Color subText = dark
        ? const Color(0xFFB7B7BB)
        : const Color(0xFF636368);
    final Object? rawPlatforms = music?['platforms'];
    final List<({String packageName, String appName})> platforms =
        <({String packageName, String appName})>[
          if (rawPlatforms is List)
            for (final Object? raw in rawPlatforms)
              if (raw is Map &&
                  (raw['packageName']?.toString() ?? '').isNotEmpty)
                (
                  packageName: raw['packageName'].toString(),
                  appName: (raw['appName']?.toString() ?? '').isNotEmpty
                      ? raw['appName'].toString()
                      : raw['packageName'].toString(),
                ),
        ];
    final String preferred = music?['preferredPackageName']?.toString() ?? '';
    final String selected = music?['selectedPackageName']?.toString() ?? '';
    final String selectedName = music?['selectedAppName']?.toString() ?? '';
    Future<void> choose(BuildContext sheetContext, String packageName) async {
      unawaited(LiveBridgeHaptics.selection());
      final Map<dynamic, dynamic>? next =
          await LiveBridgePlatform.setNowBriefMusicPlatform(packageName);
      if (next != null) {
        _merge(<dynamic, dynamic>{'music': next});
      }
      if (sheetContext.mounted) {
        Navigator.of(sheetContext).pop();
      }
    }

    showModalBottomSheet<void>(
      context: context,
      isScrollControlled: true,
      builder: (BuildContext sheetContext) {
        Widget row({
          required String title,
          required String subtitle,
          required bool checked,
          required VoidCallback onTap,
        }) => ListTile(
          contentPadding: const EdgeInsets.symmetric(horizontal: 20),
          leading: Icon(Icons.music_note_outlined, color: text),
          title: Text(title, style: _briefStyle(16, FontWeight.w400, text)),
          subtitle: subtitle.isEmpty
              ? null
              : Text(
                  subtitle,
                  style: _briefStyle(13, FontWeight.w400, subText),
                ),
          trailing: checked ? Icon(Icons.check, color: text) : null,
          onTap: onTap,
        );
        return SafeArea(
          child: ConstrainedBox(
            constraints: BoxConstraints(
              maxHeight: MediaQuery.sizeOf(sheetContext).height * 0.82,
            ),
            child: ListView(
              shrinkWrap: true,
              padding: const EdgeInsets.only(bottom: 16),
              children: <Widget>[
                Padding(
                  padding: const EdgeInsets.fromLTRB(20, 16, 20, 4),
                  child: Text(
                    strings.nowBriefMusicChooseApp,
                    style: _briefStyle(20, FontWeight.w600, text),
                  ),
                ),
                Padding(
                  padding: const EdgeInsets.fromLTRB(20, 0, 20, 8),
                  child: Text(
                    strings.nowBriefMusicChooseAppHint,
                    style: _briefStyle(13, FontWeight.w400, subText),
                  ),
                ),
                row(
                  title: strings.nowBriefMusicAutomatic,
                  subtitle: selectedName,
                  checked: preferred.isEmpty,
                  onTap: () => unawaited(choose(sheetContext, '')),
                ),
                for (final platform in platforms)
                  row(
                    title: platform.appName,
                    subtitle: '',
                    checked:
                        preferred == platform.packageName ||
                        (preferred.isNotEmpty &&
                            selected == platform.packageName &&
                            !platforms.any(
                              (item) => item.packageName == preferred,
                            )),
                    onTap: () =>
                        unawaited(choose(sheetContext, platform.packageName)),
                  ),
                if (platforms.isEmpty)
                  Padding(
                    padding: const EdgeInsets.fromLTRB(20, 12, 20, 8),
                    child: Text(
                      strings.nowBriefMusicNoApp,
                      style: _briefStyle(14, FontWeight.w400, subText),
                    ),
                  ),
              ],
            ),
          ),
        );
      },
    );
  }

  /// F60 morning-alarm card. Native family REA:
  /// TomorrowAlarmView / MorningAlarmTurnOffView /
  /// SleepScheduleAlarmView, alarm list item with a
  /// fixed 40dp alarm icon, title + time text column
  /// (FEATURE-REA sec. AG). Reference geometry
  /// (Cường 29/12): white frosted card, solid purple
  /// alarm disc, "Chuông báo buổi sáng", large
  /// time under it. Data is Samsung Clock only: the
  /// native side package-checks the public next-alarm
  /// API, so another app's alarm renders an honest
  /// state instead of a borrowed time. Tap opens
  /// Samsung Clock's alarm list.
  Widget _alarmCard({
    required bool dark,
    required AppStrings strings,
    required Map<dynamic, dynamic>? alarm,
  }) {
    final Color text = _cardText(dark);
    final Color subText = dark
        ? const Color(0xFFB7B7BB)
        : const Color(0xFF636368);
    final String state = alarm?['state']?.toString() ?? 'loading';
    final Object? triggerRaw = alarm?['triggerAt'];
    final DateTime? trigger = triggerRaw is num
        ? DateTime.fromMillisecondsSinceEpoch(triggerRaw.toInt())
        : null;
    final bool hasMorningAlarm =
        state == 'morning_alarm' && trigger != null;
    String two(int value) => value.toString().padLeft(2, '0');
    final String timeText = trigger == null
        ? ''
        : '${two(trigger.hour)}:${two(trigger.minute)}';
    final DateTime now = DateTime.now();
    final int dayOffset = trigger == null
        ? 0
        : DateTime(trigger.year, trigger.month, trigger.day)
              .difference(DateTime(now.year, now.month, now.day))
              .inDays;
    final String body = switch (state) {
      'loading' => strings.nowBriefAlarmLoading,
      'no_alarm' => strings.nowBriefAlarmNone,
      'next_alarm_other_app' => strings.nowBriefAlarmOtherApp,
      'next_alarm_not_morning' => strings.nowBriefAlarmNotMorning,
      'clock_missing' => strings.nowBriefAlarmClockMissing,
      _ => '',
    };
    return GestureDetector(
      onTap: () {
        unawaited(LiveBridgeHaptics.selection());
        unawaited(LiveBridgePlatform.openNowBriefAlarm());
      },
      behavior: HitTestBehavior.opaque,
      child: Container(
        width: double.infinity,
        padding: const EdgeInsets.all(16),
        decoration: _cardBox(dark),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            Container(
              width: 40,
              height: 40,
              decoration: const BoxDecoration(
                shape: BoxShape.circle,
                color: Color(0xFF7C6BD9),
              ),
              child: const Icon(
                Icons.alarm,
                size: 24,
                color: Colors.white,
              ),
            ),
            const SizedBox(width: 12),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  Text(
                    strings.nowBriefAlarmTitle,
                    style: _briefStyle(17, FontWeight.w600, text),
                  ),
                  const SizedBox(height: 4),
                  if (hasMorningAlarm) ...<Widget>[
                    Text(
                      timeText,
                      style: LbTextStyles.body.copyWith(
                        fontFamily: _briefNumFontFamily,
                        fontFamilyFallback: _briefNumFontFallback,
                        fontSize: 28,
                        fontWeight: FontWeight.w600,
                        height: 1.1,
                        letterSpacing: 0,
                        color: text,
                      ),
                    ),
                    const SizedBox(height: 2),
                    Text(
                      strings.nowBriefAlarmDayLabel(dayOffset),
                      style: _briefStyle(13, FontWeight.w400, subText),
                    ),
                  ] else
                    Text(
                      body,
                      style: _briefStyle(14, FontWeight.w400, subText),
                    ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }

  /// F24 music card: native suggestion_ui_view_music_
  /// single geometry (FEATURE-REA sec. T2) — header app
  /// name 17 w600 + 20dp logo slot, cover 110, title 14
  /// w600 max2, subtitle 12 subtext #636368/#B7B7BB,
  /// button minHeight 31 text 13 w600 "Open <app>".
  /// F47: a selected music card always builds. With a
  /// real session it shows that track; without one it
  /// says nothing is playing and offers to open the
  /// selected installed platform (F58: YouTube Music,
  /// Spotify, SoundCloud, Samsung Music or any other
  /// CATEGORY_APP_MUSIC app), or says no music app was
  /// found. No track is ever invented.
  /// F48: music == null is UNKNOWN (first frame, before
  /// the first patch) — native always sends a map once
  /// it has looked, so only a non-null map with an
  /// empty packageName may claim no app was found.
  Widget _musicCard({
    required bool dark,
    required AppStrings strings,
    required Map<dynamic, dynamic>? music,
  }) {
    final Color text = _cardText(dark);
    final Color subText = dark
        ? const Color(0xFFB7B7BB)
        : const Color(0xFF636368);
    final bool known = music != null;
    final String sessionTitle = music?['title']?.toString() ?? '';
    final bool hasSession =
        music?['hasSession'] == true || sessionTitle.isNotEmpty;
    final String title = hasSession
        ? sessionTitle
        : (known
              ? strings.nowBriefMusicNothingPlaying
              : strings.nowBriefMusicLoading);
    final String artist = music?['artist']?.toString() ?? '';
    final String appName = music?['appName']?.toString() ?? '';
    final String packageName = music?['packageName']?.toString() ?? '';
    final bool isPlaying = music?['isPlaying'] == true;
    final Object? artRaw = music?['artPng'];
    final Uint8List? art = hasSession && artRaw is Uint8List ? artRaw : null;
    final String subtitle = hasSession
        ? <String>[
            if (artist.isNotEmpty) artist,
            if (!isPlaying) strings.nowBriefMusicPaused,
          ].join(' · ')
        : (known && packageName.isEmpty ? strings.nowBriefMusicNoApp : '');
    void open() {
      if (packageName.isEmpty) return;
      unawaited(LiveBridgeHaptics.selection());
      unawaited(LiveBridgePlatform.openNowBriefMusicApp(packageName));
    }

    return GestureDetector(
      onTap: open,
      behavior: HitTestBehavior.opaque,
      child: Container(
        width: double.infinity,
        decoration: _cardBox(dark),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            Padding(
              padding: const EdgeInsets.fromLTRB(16, 16, 16, 0),
              child: Row(
                children: <Widget>[
                  Expanded(
                    child: Text(
                      appName.isNotEmpty ? appName : strings.nowBriefMusicTitle,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: _briefStyle(17, FontWeight.w600, text),
                    ),
                  ),
                  GestureDetector(
                    onTap: () => _showMusicPlatformPicker(
                      dark: dark,
                      strings: strings,
                      music: music,
                    ),
                    behavior: HitTestBehavior.opaque,
                    child: Semantics(
                      button: true,
                      label: strings.nowBriefMusicChooseApp,
                      child: Padding(
                        padding: const EdgeInsets.all(4),
                        child: Icon(Icons.tune, size: 20, color: text),
                      ),
                    ),
                  ),
                ],
              ),
            ),
            Padding(
              padding: const EdgeInsets.fromLTRB(16, 8, 16, 16),
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  ClipRRect(
                    borderRadius: BorderRadius.circular(12),
                    child: art != null
                        ? Image.memory(
                            art,
                            width: 132,
                            height: 132,
                            cacheWidth: 330,
                            fit: BoxFit.cover,
                            errorBuilder:
                                (
                                  BuildContext context,
                                  Object error,
                                  StackTrace? stack,
                                ) => _musicArtPlaceholder(dark, text),
                          )
                        : _musicArtPlaceholder(dark, text),
                  ),
                  const SizedBox(width: 16),
                  Expanded(
                    child: SizedBox(
                      height: 132,
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: <Widget>[
                          Expanded(
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              mainAxisAlignment: MainAxisAlignment.center,
                              children: <Widget>[
                                Text(
                                  title,
                                  maxLines: 2,
                                  overflow: TextOverflow.ellipsis,
                                  style: _briefStyle(18, FontWeight.w600, text),
                                ),
                                if (subtitle.isNotEmpty) ...<Widget>[
                                  const SizedBox(height: 2),
                                  Text(
                                    subtitle,
                                    maxLines: 1,
                                    overflow: TextOverflow.ellipsis,
                                    style: _briefStyle(
                                      12,
                                      FontWeight.w400,
                                      subText,
                                    ),
                                  ),
                                ],
                              ],
                            ),
                          ),
                          if (packageName.isNotEmpty)
                            GestureDetector(
                              onTap: open,
                              behavior: HitTestBehavior.opaque,
                              child: Align(
                                alignment: Alignment.centerRight,
                                child: Container(
                                padding: const EdgeInsets.symmetric(
                                  horizontal: 14,
                                ),
                                constraints: const BoxConstraints(
                                  minHeight: 34,
                                ),
                                alignment: Alignment.center,
                                decoration: BoxDecoration(
                                  color: text,
                                  borderRadius: BorderRadius.circular(16),
                                ),
                                child: Text(
                                  strings.nowBriefMusicOpenApp(
                                    appName.isNotEmpty
                                        ? appName
                                        : strings.nowBriefMusicTitle,
                                  ),
                                  maxLines: 1,
                                  overflow: TextOverflow.ellipsis,
                                  style: _briefStyle(
                                    13,
                                    FontWeight.w600,
                                    dark
                                        ? const Color(0xFF010102)
                                        : const Color(0xFFFAFAFF),
                                  ),
                                ),
                                ),
                              ),
                            )
                          else
                            const SizedBox(height: 34),
                        ],
                      ),
                    ),
                  ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _musicArtPlaceholder(bool dark, Color text) {
    return Container(
      width: 132,
      height: 132,
      color: dark ? const Color(0x1AFFFFFF) : const Color(0x1A000000),
      child: Icon(Icons.music_note, size: 40, color: text),
    );
  }

  /// F24 news card: native top-story hero + for-you
  /// rows (FEATURE-REA sec. T1) inside the frosted
  /// card. Hero image 16:9 with bottom gradient,
  /// publisher 12 w600, title 16 w600 max2, time 12;
  /// rows marginH 18, title 15 w600 max2, thumb 76
  /// radius 12, bottom margin 14. The 13dp opening
  /// line under row titles is a clone addition
  /// (native item has none); tap opens the original
  /// article. No stories at all = honest empty state.
  Widget _newsCard({
    required bool dark,
    required AppStrings strings,
    required List<dynamic> items,
    required List<String> selectedTopics,
  }) {
    final Color text = _cardText(dark);
    final Color subText = dark
        ? const Color(0xFFB7B7BB)
        : const Color(0xFF636368);
    if (items.isEmpty) {
      return Container(
        width: double.infinity,
        decoration: _cardBox(dark),
        padding: const EdgeInsets.fromLTRB(16, 14, 16, 16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            _newsCardHeader(strings, dark, text, selectedTopics),
            const SizedBox(height: 8),
            Text(
              strings.nowBriefNewsEmpty,
              style: _briefStyle(14, FontWeight.w400, subText),
            ),
          ],
        ),
      );
    }
    final Map<dynamic, dynamic> hero = items.first as Map<dynamic, dynamic>;
    final List<dynamic> rows = items.skip(1).take(4).toList();
    return Container(
      width: double.infinity,
      decoration: _cardBox(dark),
      clipBehavior: Clip.antiAlias,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 14, 16, 12),
            child: _newsCardHeader(strings, dark, text, selectedTopics),
          ),
          _newsHero(strings, hero),
          if (rows.isNotEmpty) const SizedBox(height: 14),
          for (final dynamic raw in rows)
            _newsRow(
              strings,
              raw as Map<dynamic, dynamic>,
              text,
              subText,
              dark,
            ),
          if (rows.isEmpty) const SizedBox(height: 4),
        ],
      ),
    );
  }

  Widget _newsCardHeader(
    AppStrings strings,
    bool dark,
    Color text,
    List<String> selectedTopics,
  ) {
    final Color subText = dark
        ? const Color(0xFFB7B7BB)
        : const Color(0xFF636368);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Row(
          children: <Widget>[
            Expanded(
              child: Text(
                strings.nowBriefNewsTitle,
                style: _briefStyle(17, FontWeight.w600, text),
              ),
            ),
            IconButton(
              icon: const Icon(Icons.tune, size: 20),
              color: subText,
              tooltip: strings.nowBriefNewsTopicsTitle,
              onPressed: () =>
                  _showNewsTopicsSheet(strings, dark, selectedTopics),
            ),
          ],
        ),
        if (selectedTopics.isEmpty)
          GestureDetector(
            onTap: () => _showNewsTopicsSheet(strings, dark, selectedTopics),
            child: Text(
              strings.nowBriefNewsTopicsHint,
              style: _briefStyle(13, FontWeight.w400, subText),
            ),
          )
        else
          Wrap(
            spacing: 6,
            runSpacing: 6,
            children: <Widget>[
              for (final String id in selectedTopics)
                Chip(
                  label: Text(
                    strings.nowBriefNewsTopic(id),
                    style: _briefStyle(12, FontWeight.w600, text),
                  ),
                  visualDensity: VisualDensity.compact,
                ),
            ],
          ),
      ],
    );
  }

  Widget _newsHero(AppStrings strings, Map<dynamic, dynamic> item) {
    final String imageUrl = item['imageUrl']?.toString() ?? '';
    final String source = item['source']?.toString() ?? '';
    final String time = _newsTime(strings, item['publishedAt']);
    const Color white = Color(0xFFFAFAFF);
    final Widget content = Padding(
      padding: const EdgeInsets.fromLTRB(18, 18, 18, 18),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        mainAxisAlignment: MainAxisAlignment.end,
        children: <Widget>[
          if (source.isNotEmpty) ...<Widget>[
            Text(
              source,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: _briefStyle(13, FontWeight.w600, white),
            ),
            const SizedBox(height: 8),
          ],
          Text(
            item['title']?.toString() ?? '',
            maxLines: 3,
            overflow: TextOverflow.ellipsis,
            style: _briefStyle(19, FontWeight.w600, white),
          ),
          const SizedBox(height: 12),
          Row(
            children: <Widget>[
              if (time.isNotEmpty)
                Text(
                  time,
                  style: _briefStyle(13, FontWeight.w400, white),
                ),
              const Spacer(),
              Container(
                padding: const EdgeInsets.symmetric(
                  horizontal: 12,
                  vertical: 7,
                ),
                decoration: BoxDecoration(
                  color: const Color(0x66000000),
                  borderRadius: BorderRadius.circular(999),
                  border: Border.all(
                    color: const Color(0x66FFFFFF),
                  ),
                ),
                child: Text(
                  strings.nowBriefNewsReadMore,
                  style: _briefStyle(12, FontWeight.w600, white),
                ),
              ),
            ],
          ),
        ],
      ),
    );
    return GestureDetector(
      onTap: () => _openNewsItem(item),
      onLongPress: () => _dismissNewsItem(strings, item),
      behavior: HitTestBehavior.opaque,
      child: AspectRatio(
        aspectRatio: 1.18,
        child: Stack(
          fit: StackFit.expand,
          children: <Widget>[
            if (imageUrl.isNotEmpty)
              Image.network(
                imageUrl,
                fit: BoxFit.cover,
                // F54: decode at display size, not the
                // publisher's full resolution; the solid
                // placeholder holds the hero while the
                // real image loads.
                cacheWidth: 720,
                filterQuality: FilterQuality.medium,
                loadingBuilder:
                    (
                      BuildContext context,
                      Widget child,
                      ImageChunkEvent? progress,
                    ) => progress == null
                    ? child
                    : const ColoredBox(color: Color(0xFF3662A4)),
                errorBuilder:
                    (BuildContext context, Object error, StackTrace? stack) =>
                        const ColoredBox(color: Color(0xFF3662A4)),
              )
            else
              const ColoredBox(color: Color(0xFF3662A4)),
            const DecoratedBox(
              decoration: BoxDecoration(
                gradient: LinearGradient(
                  begin: Alignment.topCenter,
                  end: Alignment.bottomCenter,
                  colors: <Color>[Color(0x00000000), Color(0xB3000000)],
                  stops: <double>[0.35, 1],
                ),
              ),
            ),
            content,
          ],
        ),
      ),
    );
  }

  Widget _newsRow(
    AppStrings strings,
    Map<dynamic, dynamic> item,
    Color text,
    Color subText,
    bool dark,
  ) {
    final String imageUrl = item['imageUrl']?.toString() ?? '';
    final String summary = item['summary']?.toString() ?? '';
    final String source = item['source']?.toString() ?? '';
    final String time = _newsTime(strings, item['publishedAt']);
    final String meta = <String>[
      if (source.isNotEmpty) source,
      if (time.isNotEmpty) time,
    ].join(' · ');
    return GestureDetector(
      onTap: () => _openNewsItem(item),
      onLongPress: () => _dismissNewsItem(strings, item),
      behavior: HitTestBehavior.opaque,
      child: Padding(
        padding: const EdgeInsets.fromLTRB(18, 0, 18, 14),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            Expanded(
              child: Padding(
                padding: const EdgeInsets.only(right: 10),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text(
                      item['title']?.toString() ?? '',
                      maxLines: 2,
                      overflow: TextOverflow.ellipsis,
                      style: _briefStyle(15, FontWeight.w600, text),
                    ),
                    if (summary.isNotEmpty) ...<Widget>[
                      const SizedBox(height: 2),
                      Text(
                        summary,
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                        style: _briefStyle(13, FontWeight.w400, subText),
                      ),
                    ],
                    if (meta.isNotEmpty) ...<Widget>[
                      const SizedBox(height: 4),
                      Text(
                        meta,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: _briefStyle(12, FontWeight.w400, subText),
                      ),
                    ],
                  ],
                ),
              ),
            ),
            ClipRRect(
              borderRadius: BorderRadius.circular(12),
              child: imageUrl.isNotEmpty
                  ? Image.network(
                      imageUrl,
                      width: 76,
                      height: 76,
                      cacheWidth: 152,
                      filterQuality: FilterQuality.low,
                      fit: BoxFit.cover,
                      errorBuilder:
                          (
                            BuildContext context,
                            Object error,
                            StackTrace? stack,
                          ) => _newsThumbPlaceholder(dark, text),
                    )
                  : _newsThumbPlaceholder(dark, text),
            ),
          ],
        ),
      ),
    );
  }

  Widget _newsThumbPlaceholder(bool dark, Color text) {
    return Container(
      width: 76,
      height: 76,
      color: dark ? const Color(0x1AFFFFFF) : const Color(0x1A000000),
      child: Icon(Icons.newspaper_outlined, size: 28, color: text),
    );
  }

  @override
  Widget build(BuildContext context) {
    final AppStrings strings = AppStrings.of(context);
    final bool dark = Theme.of(context).brightness == Brightness.dark;
    final DateTime now = _displayNow;
    final NowBriefPeriod period = _displayPeriod;
    final ({Color a, Color b, Color topping}) toBg = _background(
      period,
      dark,
      weekend: now.weekday >= DateTime.saturday,
    );
    final NowBriefPeriod? fromPeriod = _transitionFromPeriod;
    final ({Color a, Color b, Color topping}) bg =
        (fromPeriod == null || _periodTransitionT >= 1)
            ? toBg
            : () {
                final ({Color a, Color b, Color topping}) fromBg =
                    _background(
                      fromPeriod,
                      dark,
                      weekend: now.weekday >= DateTime.saturday,
                    );
                final double t = _periodTransitionT;
                return (
                  a: Color.lerp(fromBg.a, toBg.a, t)!,
                  b: Color.lerp(fromBg.b, toBg.b, t)!,
                  topping: Color.lerp(fromBg.topping, toBg.topping, t)!,
                );
              }();
    final Color headerPrimary = dark
        ? const Color(0xFFFCFCFF)
        : const Color(0xFF010102);

    final Object? phoneLevel = _data?['phoneBatteryLevel'];
    final bool phoneCharging = _data?['phoneCharging'] == true;
    final Object? wellbeingRaw = _data?['wellbeing'];
    final Map<dynamic, dynamic>? wellbeing = wellbeingRaw is Map
        ? wellbeingRaw
        : null;
    final Object? energyRaw = _data?['energy'];
    // F69: render only ever sees today's Energy, even
    // if a midnight slipped past every timer (suspended
    // process, clock change).
    final Map<dynamic, dynamic>? energy = energyRaw is Map
        ? nowBriefSanitizeEnergy(energyRaw, DateTime.now())
        : null;
    final Object? weatherRaw = _data?['weather'];
    final Map<dynamic, dynamic>? weather = weatherRaw is Map
        ? weatherRaw
        : null;
    final Object? weatherTemp = weather?['temperature'];
    final bool hasWeather = weatherTemp is num;
    final Object? weatherHigh = weather?['high'];
    final Object? weatherLow = weather?['low'];
    // F40: render only ever sees sanitised news,
    // including process-cached data from before a
    // language switch or an older build.
    final Map<dynamic, dynamic>? news = _sanitizeNewsCached(_data?['news']);
    final Object? newsItemsRaw = news?['items'];
    final List<dynamic> newsItems = newsItemsRaw is List
        ? newsItemsRaw
        : const <dynamic>[];
    final Object? healthRaw = _data?['health'];
    final Map<dynamic, dynamic>? health = healthRaw is Map
        ? healthRaw
        : null;
    final Object? alarmRaw = _data?['alarm'];
    final Map<dynamic, dynamic>? alarm = alarmRaw is Map
        ? alarmRaw
        : null;
    final Object? musicRaw = _data?['music'];
    final Map<dynamic, dynamic>? music = musicRaw is Map ? musicRaw : null;
    // F46: the line under the sub-headline is weather
    // only (condition + high/low, real values only).
    // No top-story or now-playing text joins it; the
    // news and music cards below are unchanged.
    final String summary = hasWeather && weatherHigh is num && weatherLow is num
        ? '${_weatherDescription(strings, weather?['weatherCode'])}. '
              '${strings.nowBriefSummaryHighLow(nowBriefDisplayDailyHighDegrees(weatherHigh), nowBriefDisplayDailyLowDegrees(weatherLow))}'
        : '';

    final double topInset = MediaQuery.paddingOf(context).top;
    final double bottomInset = MediaQuery.paddingOf(context).bottom;

    // F47: render exactly the included cards, with
    // prioritised cards first (base order preserved
    // inside each group). Music is included by default
    // and builds its honest no-playback state when
    // there is no session, instead of vanishing.
    bool sameSignature(List<Object?> a, List<Object?> b) {
      if (a.length != b.length) return false;
      for (int i = 0; i < a.length; i++) {
        if (!identical(a[i], b[i]) && a[i] != b[i]) return false;
      }
      return true;
    }

    Widget cardFor(String id) {
      final List<Object?> signature = <Object?>[
        dark,
        strings.locale.languageCode,
        switch (id) {
          // F62: tap phase is part of the weather
          // card's identity, else the F60 widget cache
          // would keep serving the pre-tap card and the
          // loading row would never paint.
          'weather' => (period, weather, _weatherTapPhase, (_periodTransitionT * 20).round()),
          'alarm' => alarm,
          'energy' => (energy, _energySimOn, _energySimScore),
          'health' => (period, health),
          'devices' => _data?['devices'],
          'phone' => (phoneLevel, phoneCharging),
          'wellbeing' => wellbeing,
          'music' => music,
          _ => news,
        },
      ];
      final ({List<Object?> signature, Widget widget})? cached =
          _cardWidgetCache[id];
      if (cached != null && sameSignature(cached.signature, signature)) {
        return cached.widget;
      }
      final Widget built = RepaintBoundary(
        child: switch (id) {
        'weather' => _weatherCard(
          strings: strings,
          dark: dark,
          period: period,
          weather: weather,
        ),
        'alarm' => _alarmCard(dark: dark, strings: strings, alarm: alarm),
        'energy' => _energyCard(dark: dark, strings: strings, energy: energy),
        'health' => _healthCard(
          dark: dark,
          strings: strings,
          period: period,
          health: health,
        ),
        'devices' => _devicesCard(dark: dark, strings: strings),
        'phone' => _phoneCard(
          dark: dark,
          strings: strings,
          level: phoneLevel is num ? phoneLevel : null,
          charging: phoneCharging,
        ),
        'wellbeing' => _wellbeingCard(
          dark: dark,
          strings: strings,
          wellbeing: wellbeing,
        ),
        'music' => _musicCard(dark: dark, strings: strings, music: music),
        _ => _newsCard(
          dark: dark,
          strings: strings,
          items: newsItems,
          selectedTopics: <String>[
            if (news?['selectedTopics'] is List)
              for (final Object? t in news!['selectedTopics'] as List)
                if (t is String && _newsTopicIds.contains(t)) t,
          ],
        ),
        },
      );
      _cardWidgetCache[id] = (signature: signature, widget: built);
      return built;
    }

    // F61: auto-promotion ranker, frozen per settings
    // state (see _frozenOrder). Manual priority wins,
    // excluded cards never render.
    final String orderKey = '${_contentSettings.toMap()}';
    if (_frozenOrderKey != orderKey) {
      _frozenOrderKey = orderKey;
      _frozenOrder = nowBriefRankedCardIds(
        settings: _contentSettings,
        context: _rankContext(now),
        stats: _interactionStats,
        now: now,
      );
    }
    final List<String> orderedCardIds = _frozenOrder;
    // F49/F57: a section intro names its own card, so
    // it follows that card alone. Other cards staying
    // enabled must not resurrect it, and priority
    // ordering moves intro and card together.
    final bool showDeviceIntro = orderedCardIds.contains('devices');
    final bool showEnergyIntro = orderedCardIds.contains('energy');
    // F60 reference: the alarm intro belongs to the
    // evening/late-night brief ("Bạn đã đặt ... chuông
    // báo buổi sáng tiếp theo") and only when a real
    // Samsung Clock morning alarm exists.
    final bool showAlarmIntro =
        orderedCardIds.contains('alarm') &&
        alarm?['state'] == 'morning_alarm' &&
        (period == NowBriefPeriod.evening ||
            period == NowBriefPeriod.night);
    // F54: the intro rides inside its card's item so
    // the sliver list can build items lazily; spacing
    // matches the old Column (28 before intro counting
    // the previous item's 16 bottom padding, 16 after).
    // F92: the intro has NO reveal wrapper of its own.
    // Heading, advice/insight lines and the whole card
    // content reveal as ONE section unit (see
    // cardItem), so a heading can never appear while
    // its card stays blank, and nothing animates twice.
    Widget sectionIntro(
      int index, {
      required String prefix,
      required String topic,
      required NowBriefHeadingKind kind,
      String suffix = '.',
    }) => Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        SizedBox(height: index == 0 ? 0 : 20),
        NowBriefGradientHeading(
            prefix: prefix,
            topic: topic,
            suffix: suffix,
            kind: kind,
            dark: dark,
            style: LbTextStyles.body.copyWith(
              fontFamily: _briefFontFamily,
              fontFamilyFallback: _briefFontFallback,
              // One UI 8.5 reference: narrative
              // heading, regular weight. F83: the
              // keyword carries the REA native blue
              // gradient shader in every period,
              // never one flat accent colour.
              fontSize: 21,
              fontWeight: FontWeight.w400,
              height: 1.28,
              letterSpacing: 0,
              color: headerPrimary,
            ),
        ),
        const SizedBox(height: 12),
      ],
    );

    // F86: weather is fixed first and not draggable.
    // It renders in its own sliver above the
    // reorderable list, so no drag can move or
    // displace it; only the movable cards below
    // reorder. Reveal indices keep weather at slot 0
    // (stagger index 1) and movable cards after it.
    final List<String> movableCardIds = <String>[
      for (final String id in orderedCardIds)
        if (id != nowBriefFixedFirstCardId) id,
    ];
    Widget cardItem(String id, int i) => Listener(
      onPointerDown: (_) {
        if (_tappedThisVisit.add(id)) {
          _recordInteraction(
            id,
            NowBriefInteractionStats.tapWeight,
          );
        }
      },
      child: Padding(
        padding: const EdgeInsets.only(bottom: 16),
        // F92: ONE reveal unit per section — intro
        // heading (with its sweep scope), advice/
        // insight lines and every inner card content
        // share this wrapper's opacity/rise, triggered
        // by the whole section intersecting the
        // viewport. No separate heading/card wrappers,
        // so no double animation and no heading shown
        // over a blank card.
        child: _stagger(
          i + 2,
          Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
            if (showAlarmIntro && id == 'alarm')
              sectionIntro(
                i,
                prefix: strings.nowBriefAlarmIntroPrefix,
                topic: strings.nowBriefAlarmIntroTopic,
                kind: NowBriefHeadingKind.alarm,
                suffix: strings.nowBriefAlarmIntroSuffix,
              ),
            if (showEnergyIntro && id == 'energy')
              sectionIntro(
                i,
                prefix: strings.nowBriefEnergyIntroPrefix,
                topic: strings.nowBriefEnergyIntroTopic,
                kind: NowBriefHeadingKind.energy,
                suffix: strings.nowBriefEnergyIntroSuffix,
              ),
            if (showDeviceIntro && id == 'devices')
              sectionIntro(
                i,
                prefix: strings.nowBriefSectionIntroPrefix,
                topic: strings.nowBriefSectionIntroTopic,
                kind: NowBriefHeadingKind.devices,
              ),
              cardFor(id),
            ],
          ),
          id: id,
          onVisible: () => _ensureCardLoaded(id),
        ),
      ),
    );

    return AnnotatedRegion<SystemUiOverlayStyle>(
      value: LbAppTheme.overlayStyle(dark ? Brightness.dark : Brightness.light),
      child: Scaffold(
        backgroundColor: Colors.transparent,
        body: LbSwipeDismissDetail(
          child: Stack(
            children: <Widget>[
              // F45 REA mesh background: native is
              // SESL MeshGradientView over the 3-colour
              // meshGradient<Period>[Dark] array
              // [a, b, topping], not a vertical linear
              // gradient with a dimmed topping band
              // (that read muddy/dark in Light and
              // washed in Dark). Light stays bright
              // period colours, Dark deep period
              // colours; cards/text already follow
              // [dark] (white frosted + black text in
              // Light, dark frosted + white text in
              // Dark). Geometry is the clone mesh
              // approximation, labelled as such.
              Positioned.fill(
                child: () {
                  final List<Object?> signature = <Object?>[
                    bg.a,
                    bg.b,
                    bg.topping,
                  ];
                  final ({List<Object?> signature, Widget widget})?
                  cached = _meshWidgetCache;
                  if (cached != null &&
                      sameSignature(cached.signature, signature)) {
                    return cached.widget;
                  }
                  final Widget built = RepaintBoundary(
                    child: _meshBackground(bg),
                  );
                  _meshWidgetCache = (
                    signature: signature,
                    widget: built,
                  );
                  return built;
                }(),
              ),
              // F54: lazy slivers instead of
              // SingleChildScrollView+Column, which
              // built every card (news images, music
              // art, Energy WebView) on the first frame
              // even below the fold. cacheExtent keeps
              // roughly one card of progressive
              // pre-build ahead of the viewport; the
              // reveal + section load still trigger on
              // real visibility, not on build.
              // F93: layout changes with no scroll
              // offset event (data merge shrinking a
              // card above, font scale, fold/rotate/
              // resize, light/dark rebuild) still move
              // sections into/out of the frame. Bump
              // the layout signal post-frame, coalesced,
              // so every unstarted section rechecks its
              // real geometry in this interface/layout
              // and a bottom-edge heading pulled into
              // view animates instead of settling.
              NotificationListener<ScrollMetricsNotification>(
                onNotification: (_) {
                  if (!_revealLayoutCheckQueued) {
                    _revealLayoutCheckQueued = true;
                    WidgetsBinding.instance
                        .addPostFrameCallback((_) {
                      _revealLayoutCheckQueued = false;
                      if (mounted) {
                        _revealLayoutSignal.value++;
                      }
                    });
                  }
                  return false;
                },
                child: CustomScrollView(
                // F69: explicit controller so a widget
                // entry replay can return to the top.
                controller: _scrollController,
                physics: const BouncingScrollPhysics(),
                cacheExtent: 120,
                slivers: <Widget>[
                  SliverPadding(
                    padding: EdgeInsets.fromLTRB(16, topInset + 20, 16, 24),
                    sliver: SliverToBoxAdapter(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: <Widget>[
                          Row(
                            mainAxisAlignment: MainAxisAlignment.spaceBetween,
                            children: <Widget>[
                              GestureDetector(
                                onTap: () {
                                  unawaited(LiveBridgeHaptics.selection());
                                  Navigator.of(context).maybePop();
                                },
                                behavior: HitTestBehavior.opaque,
                                child: SizedBox(
                                  width: 36,
                                  height: 36,
                                  child: Center(
                                    child: LbIcon(
                                      symbol: LbIconSymbol.back,
                                      size: 24,
                                      color: headerPrimary,
                                    ),
                                  ),
                                ),
                              ),
                              // F47: native content settings
                              // live inside Brief, behind this
                              // gear; no extra row is added to
                              // Experimental settings.
                              Tooltip(
                                message: strings.nowBriefContentSettingsTitle,
                                child: GestureDetector(
                                  onTap: () =>
                                      _showContentSettingsSheet(strings, dark),
                                  behavior: HitTestBehavior.opaque,
                                  child: SizedBox(
                                    width: 36,
                                    height: 36,
                                    child: Center(
                                      child: Icon(
                                        Icons.settings_outlined,
                                        size: 24,
                                        color: headerPrimary,
                                      ),
                                    ),
                                  ),
                                ),
                              ),
                            ],
                          ),
                          const SizedBox(height: 20),
                          () {
                              final List<Object?> signature = <Object?>[
                                dark,
                                strings.locale.languageCode,
                                _revealEpoch,
                                // Settled-mode entry/
                                // expiry must rebuild the
                                // Title/Subtitle wrappers,
                                // not serve the cached
                                // animated ones.
                                _entranceSettledMode,
                                now.year,
                                now.month,
                                now.day,
                                now.hour,
                                weather?['weatherCode'],
                                weatherTemp,
                                summary,
                              ];
                              final ({
                                List<Object?> signature,
                                Widget widget,
                              })? cached = _headerWidgetCache;
                              // F92 root cause: a cache hit
                              // used to return the bare
                              // Column while the first build
                              // returned AnimatedSwitcher>
                              // KeyedSubtree>Column. The
                              // structure swap disposed and
                              // recreated the Title/Subtitle
                              // reveal State on the first
                              // data-merge rebuild; a
                              // Subtitle still waiting out
                              // its 500ms delay was marked
                              // already-revealed and settled
                              // instantly, so its appearance
                              // effect never played. Cache
                              // hit and miss now return the
                              // SAME structure below.
                              final Widget built;
                              if (cached != null &&
                                  sameSignature(
                                    cached.signature,
                                    signature,
                                  )) {
                                built = cached.widget;
                              } else {
                                built = Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: <Widget>[
                                // F88 exact REA: Title
                                // MotionTextView USAGE_TITLE
                                // gradient sweep at 0ms,
                                // Subtitle USAGE_SUBTITLE
                                // after 500ms, then every
                                // section intersecting the
                                // viewport at 1500ms (F94
                                // device tuning; no
                                // card-count cap, any
                                // layout); sections wholly
                                // outside reveal on
                                // downward scroll.
                                _stagger(
                                  0,
                                  _NowBriefTitleMotion(
                                    entryGate: _entryRevealGate,
                                    settleSignal:
                                        _settleEntranceSignal,
                                    play: _titleGradientArmed,
                                    onStarted: () =>
                                        _titleGradientArmed =
                                            false,
                                    targetColor: headerPrimary,
                                    // APK
                                    // greeting_title_text_size
                                    // 34sp weight 600.
                                    child: Text(
                                  nowBriefGreetingTitle(
                                    now: now,
                                    language: strings.locale.languageCode,
                                    weather: nowBriefWeatherType(
                                      code: weather?['weatherCode'] is num
                                          ? (weather!['weatherCode'] as num)
                                                .toInt()
                                          : -1,
                                      temperature: weatherTemp is num
                                          ? nowBriefCalibratedCurrentTemperature(weatherTemp).toDouble()
                                          : null,
                                    ),
                                  ),
                                  style: LbTextStyles.display.copyWith(
                                    fontFamily: _briefFontFamily,
                                    fontFamilyFallback: _briefFontFallback,
                                    fontSize: 34,
                                    fontWeight: FontWeight.w600,
                                    height: 1.18,
                                    letterSpacing: 0,
                                    // F96: settled Title is
                                    // plain text in the exact
                                    // target colour (no mask);
                                    // the gradient ShaderMask
                                    // srcIn overrides this
                                    // only while it runs.
                                    color: headerPrimary,
                                  ),
                                    ),
                                  ),
                                  id: 'header-title',
                                ),
                                // greeting_subtitle 18sp w400,
                                // marginTop 4.
                                const SizedBox(height: 4),
                                _stagger(
                                  1,
                                  Column(
                                    crossAxisAlignment:
                                        CrossAxisAlignment.start,
                                    children: <Widget>[
                                Text(
                                  nowBriefGreetingSubtitle(
                                    now: now,
                                    language: strings.locale.languageCode,
                                    weather: nowBriefWeatherType(
                                      code: weather?['weatherCode'] is num
                                          ? (weather!['weatherCode'] as num)
                                                .toInt()
                                          : -1,
                                      temperature: weatherTemp is num
                                          ? nowBriefCalibratedCurrentTemperature(weatherTemp).toDouble()
                                          : null,
                                    ),
                                  ),
                                  style: LbTextStyles.body.copyWith(
                                    fontFamily: _briefFontFamily,
                                    fontFamilyFallback: _briefFontFallback,
                                    fontSize: 18,
                                    fontWeight: FontWeight.w400,
                                    height: 1.25,
                                    letterSpacing: 0,
                                    color: headerPrimary,
                                  ),
                                ),
                                if (summary.isNotEmpty) ...<Widget>[
                                  const SizedBox(height: 16),
                                  Text(
                                    summary,
                                    // TextAppearance.Description:
                                    // 15sp w400, lineSpacingExtra
                                    // 3dp, description colour.
                                    style: LbTextStyles.body.copyWith(
                                      fontFamily: _briefFontFamily,
                                      fontFamilyFallback: _briefFontFallback,
                                      fontSize: 15,
                                      fontWeight: FontWeight.w400,
                                      height: 1.2,
                                      letterSpacing: 0,
                                      color: headerPrimary,
                                    ),
                                  ),
                                ],
                                    ],
                                  ),
                                  id: 'header-subtitle',
                                ),
                              ],
                            );
                                _headerWidgetCache = (
                                  signature: signature,
                                  widget: built,
                                );
                              }
                              // F88: greeting crossfades
                              // with the period colours;
                              // reduced motion snaps.
                              return AnimatedSwitcher(
                                duration:
                                    (MediaQuery.maybeOf(context)
                                                ?.disableAnimations ??
                                            false)
                                        ? Duration.zero
                                        : const Duration(
                                            milliseconds: 600,
                                          ),
                                layoutBuilder:
                                    (
                                      Widget? current,
                                      List<Widget> previous,
                                    ) => Stack(
                                      // F96: Title glyph
                                      // guard paints above
                                      // the header column;
                                      // hard-edge clip cut
                                      // stacked tone marks.
                                      clipBehavior: Clip.none,
                                      alignment: Alignment.topLeft,
                                      children: <Widget>[
                                        ...previous,
                                        ?current,
                                      ],
                                    ),
                                child: KeyedSubtree(
                                  key: ValueKey<String>(
                                    'brief-header-$period-${now.hour}',
                                  ),
                                  child: built,
                                ),
                              );
                          }(),
                        ],
                      ),
                    ),
                  ),
                  // F86: weather fixed first, outside
                  // the reorderable list — long-press
                  // cannot drag it and no other card
                  // can be dropped above it.
                  SliverPadding(
                    padding: const EdgeInsets.symmetric(horizontal: 16),
                    sliver: SliverToBoxAdapter(
                      child: cardItem(nowBriefFixedFirstCardId, 0),
                    ),
                  ),
                  SliverPadding(
                    padding: const EdgeInsets.symmetric(horizontal: 16),
                    // F81: long-press a movable card and
                    // drag it directly on the page. The
                    // delayed drag listener wraps the
                    // whole card; inner long-presses
                    // (Energy title simulation, news
                    // dismiss) join the gesture arena
                    // first and keep theirs.
                    sliver: SliverReorderableList(
                      itemCount: movableCardIds.length,
                      onReorder: (int oldIndex, int newIndex) {
                        final List<String> next = <String>[
                          ...movableCardIds,
                        ];
                        if (newIndex > oldIndex) newIndex--;
                        final String moved = next.removeAt(oldIndex);
                        next.insert(newIndex, moved);
                        unawaited(LiveBridgeHaptics.selection());
                        unawaited(
                          _saveContentSettings(
                            _contentSettings.withVisibleOrder(next),
                          ),
                        );
                      },
                      proxyDecorator:
                          (
                            Widget child,
                            int index,
                            Animation<double> animation,
                          ) => Material(
                            color: Colors.transparent,
                            elevation: 12,
                            borderRadius: BorderRadius.circular(30),
                            child: child,
                          ),
                      itemBuilder: (BuildContext context, int i) {
                        final String id = movableCardIds[i];
                        return ReorderableDelayedDragStartListener(
                          key: ValueKey<String>('card-$id'),
                          index: i,
                          // +1: weather holds slot 0.
                          child: cardItem(id, i + 1),
                        );
                      },
                    ),
                  ),
                  SliverToBoxAdapter(child: SizedBox(height: 24 + bottomInset)),
                ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// F20 per-model device glyph for the Brief device card,
/// native layout size 24. Buds use the exact Samsung pair
/// icon for their model (SystemUI runtime lookup, the
/// same route as the Now Bar: bean pair for Buds/+/
/// Live/Pro/2/2 Pro/FE/Core, stem pair solid from Buds3
/// on, Buds4 solid pair), Watch/Fit/Ring use Samsung's
/// runtime glyphs, all tinted to the card text colour
/// for light/dark. UNKNOWN Buds and other headphones
/// keep a neutral Material fallback: no model icon is
/// guessed, no Samsung asset is copied or redrawn.
class _BriefDeviceIcon extends StatefulWidget {
  const _BriefDeviceIcon({
    required this.kind,
    required this.model,
    required this.name,
    required this.dark,
    required this.tint,
  });

  final String kind;
  final String? model;
  final String name;
  final bool dark;
  final Color tint;

  @override
  State<_BriefDeviceIcon> createState() => _BriefDeviceIconState();
}

class _BriefDeviceIconState extends State<_BriefDeviceIcon> {
  static final Map<String, Uint8List> _cache = <String, Uint8List>{};
  Uint8List? _bytes;

  String get _key =>
      '${widget.kind}|${widget.model}|${widget.name}|${widget.dark}';

  @override
  void initState() {
    super.initState();
    _bytes = _cache[_key];
    if (_bytes == null) _load();
  }

  @override
  void didUpdateWidget(_BriefDeviceIcon oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.kind != widget.kind ||
        oldWidget.model != widget.model ||
        oldWidget.name != widget.name ||
        oldWidget.dark != widget.dark) {
      _bytes = _cache[_key];
      if (_bytes == null) _load();
    }
  }

  Future<void> _load() async {
    final String key = _key;
    final Uint8List? bytes = await LiveBridgePlatform.getNowBriefDeviceIcon(
      kind: widget.kind,
      model: widget.model,
      name: widget.name,
      dark: widget.dark,
    );
    if (bytes != null && bytes.isNotEmpty) _cache[key] = bytes;
    if (mounted && bytes != null && _key == key) {
      setState(() => _bytes = bytes);
    }
  }

  @override
  Widget build(BuildContext context) {
    final Uint8List? bytes = _bytes;
    if (bytes != null && bytes.isNotEmpty) {
      return Image.memory(
        bytes,
        width: 24,
        height: 24,
        cacheWidth: 72,
        fit: BoxFit.contain,
        gaplessPlayback: true,
      );
    }
    return Icon(
      switch (widget.kind) {
        'WATCH' || 'BAND' => Icons.watch_outlined,
        'BUDS' => Icons.earbuds_outlined,
        _ => Icons.headphones_outlined,
      },
      size: 24,
      color: widget.tint,
    );
  }
}

/// F35: real mascot animation extracted frame-for-frame
/// from Cuong's video: 12s VP9 WebM with alpha, mascot
/// only (no companion stars), looped by the native
/// transparent WebView below. Android's native decoders
/// (MediaPlayer/ExoPlayer, hence Flutter video_player)
/// drop VP9 alpha, while Chromium WebView keeps it, so
/// playback goes through a platform view. No static
/// image and no synthetic transform animation.
class _EnergyMascot extends StatefulWidget {
  const _EnergyMascot({required this.level});

  final String level;

  @override
  State<_EnergyMascot> createState() => _EnergyMascotState();
}

class _EnergyMascotState extends State<_EnergyMascot> {
  // F62: the mascot used to trail every other card —
  // a fixed 850ms Dart delay, then WebView/Chromium
  // creation, then (first install) a multi-MB base64
  // decode, then video first frame, all behind a
  // blank 96dp box. Now: the real first frame of the
  // level's video (poster asset, alpha kept) paints
  // in the same frame as the score, the video file
  // is pre-decoded in the background when Brief opens
  // with a known score, a warm process creates the
  // platform view at once, and only the first-ever
  // creation waits a short beat past first frame so
  // entry raster/reveal is not competing with
  // Chromium init. The poster fades only when native
  // reports the video's first frame on screen, so
  // there is never a blank gap and never a static
  // mascot standing in for the animation.
  static bool _videoEverCreated = false;
  static final Map<String, Uint8List> _posterBytes =
      <String, Uint8List>{};
  static final Map<String, Future<Uint8List?>> _posterFutures =
      <String, Future<Uint8List?>>{};
  static final Set<String> _preloadedLevels = <String>{};
  static bool _readyHandlerRegistered = false;
  static final ValueNotifier<int> _readyGeneration =
      ValueNotifier<int>(0);
  static String? _readyLevel;

  bool _showVideo = false;
  bool _videoReady = false;
  Timer? _delayTimer;

  static String _safeLevel(String level) =>
      switch (level) {
        'excellent' || 'good' || 'fair' => level,
        _ => 'attention',
      };

  /// Warm poster bytes + native video cache for
  /// [level]; idempotent per level per process.
  static void preload(String level) {
    final String safe = _safeLevel(level);
    _posterFuture(safe);
    if (_preloadedLevels.add(safe)) {
      unawaited(
        LiveBridgePlatform.preloadNowBriefEnergyVideo(safe)
            .catchError((Object _) => false),
      );
    }
    if (!_readyHandlerRegistered) {
      _readyHandlerRegistered = true;
      const MethodChannel('livebridge/energy_video_events')
          .setMethodCallHandler((MethodCall call) async {
        if (call.method == 'energyVideoReady') {
          _readyLevel = call.arguments?.toString();
          _readyGeneration.value++;
        }
        return null;
      });
    }
  }

  static Future<Uint8List?> _posterFuture(String level) {
    return _posterFutures.putIfAbsent(level, () async {
      try {
        final String encoded = await rootBundle.loadString(
          'assets/energy/energy-$level-poster.png.b64',
        );
        final Uint8List bytes = base64Decode(
          encoded.replaceAll(RegExp(r'\s'), ''),
        );
        _posterBytes[level] = bytes;
        return bytes;
      } catch (_) {
        return null;
      }
    });
  }

  @override
  void initState() {
    super.initState();
    preload(widget.level);
    _readyGeneration.addListener(_onVideoReady);
    if (_videoEverCreated) {
      _showVideo = true;
    } else {
      // First-ever Chromium/WebView creation only:
      // let the entry frame + reveal paint, poster
      // already on screen, then join.
      _delayTimer = Timer(const Duration(milliseconds: 250), () {
        if (!mounted) return;
        _videoEverCreated = true;
        setState(() => _showVideo = true);
      });
    }
  }

  @override
  void didUpdateWidget(_EnergyMascot oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.level != widget.level) {
      preload(widget.level);
      _videoReady = false;
      _showVideo = true;
      _videoEverCreated = true;
      _delayTimer?.cancel();
    }
  }

  void _onVideoReady() {
    if (!mounted || _videoReady) return;
    if (_readyLevel == _safeLevel(widget.level)) {
      setState(() => _videoReady = true);
    }
  }

  @override
  void dispose() {
    _delayTimer?.cancel();
    _readyGeneration.removeListener(_onVideoReady);
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final bool reduceMotion =
        MediaQuery.maybeOf(context)?.disableAnimations ?? false;
    final String level = _safeLevel(widget.level);
    final Uint8List? poster = _posterBytes[level];
    // F38: ~13% smaller than the F35-F37 110dp box,
    // still balanced against the score column.
    return SizedBox(
      width: 96,
      height: 96,
      child: Stack(
        fit: StackFit.expand,
        children: <Widget>[
          if (_showVideo)
            AndroidView(
              key: ValueKey<String>('energy-video-$level'),
              viewType: 'livebridge/energy_video',
              creationParams: <String, Object?>{
                'level': level,
                'paused': reduceMotion,
              },
              creationParamsCodec: const StandardMessageCodec(),
            ),
          IgnorePointer(
            child: AnimatedOpacity(
              opacity: _videoReady ? 0 : 1,
              duration: const Duration(milliseconds: 200),
              child: poster != null
                  ? Image.memory(
                      poster,
                      width: 96,
                      height: 96,
                      cacheWidth: 288,
                      cacheHeight: 288,
                      fit: BoxFit.contain,
                      gaplessPlayback: true,
                    )
                  : FutureBuilder<Uint8List?>(
                      future: _posterFuture(level),
                      builder:
                          (
                            BuildContext context,
                            AsyncSnapshot<Uint8List?> snapshot,
                          ) {
                            final Uint8List? bytes = snapshot.data;
                            if (bytes == null) {
                              return const SizedBox.shrink();
                            }
                            return Image.memory(
                              bytes,
                              width: 96,
                              height: 96,
                              cacheWidth: 288,
                              cacheHeight: 288,
                              fit: BoxFit.contain,
                              gaplessPlayback: true,
                            );
                          },
                    ),
            ),
          ),
        ],
      ),
    );
  }
}

/// One-shot viewport reveal for a Now Brief card.
///
/// The page is a lazy CustomScrollView (F54), so a
/// card builds near the viewport; this wrapper keeps it
/// transparent until its top enters the viewport, then
/// plays the REA motion values once. Rebuilds from data
/// merges keep the same keyed state, so a revealed card
/// never replays while the page stays open. Leaving and
/// re-entering the page creates fresh state and replays,
/// matching the F40 entrance-on-entry behaviour.
///
/// F69 amendment: the animation runs only at entry or
/// while scrolling down (content moving up). A card
/// first reached while scrolling back up settles
/// instantly at full opacity, and flipping to an
/// upward scroll settles a reveal still in flight.

/// F88 Title gradient sweep, APK REA:
/// GreetingView.startTitleMotion (classes15.dex)
/// builds LinearGradientShimmerShaderConfig with
/// greeting_title_vi_gradient_color_1..5 + colour_1,
/// flow 1020ms and fade-out 1050ms, then
/// MotionTextView.startMotion(USAGE_TITLE). The
/// clone renders the same colours as a left-to-right
/// ShaderMask sweep that fades into the settled
/// greeting_title_color (black Light / #FCFCFF
/// Dark). Exact native shader geometry (angle 95 in
/// the config call) and per-character USAGE_TITLE
/// preset internals are not fully proven, so the
/// sweep is near-horizontal. Starts only when the
/// entry gate opens; short re-entry keeps the same
/// keyed state and does not replay.
class _NowBriefTitleMotion extends StatefulWidget {
  const _NowBriefTitleMotion({
    required this.entryGate,
    required this.settleSignal,
    required this.play,
    required this.onStarted,
    required this.targetColor,
    required this.child,
  });

  final ValueListenable<bool> entryGate;

  /// F91: completes a gradient still in flight when
  /// Brief hides or returns inside the cooldown, so
  /// the Title never resumes mid-sweep beside an
  /// already-settled Subtitle.
  final ValueListenable<int> settleSignal;
  final bool play;
  final VoidCallback onStarted;
  final Color targetColor;
  final Widget child;

  @override
  State<_NowBriefTitleMotion> createState() =>
      _NowBriefTitleMotionState();
}

class _NowBriefTitleMotionState
    extends State<_NowBriefTitleMotion>
    with SingleTickerProviderStateMixin, WidgetsBindingObserver {
  late final AnimationController _controller;
  bool _started = false;

  /// F97: Cường's F96 device kept the letter feet
  /// but the gradient stood still, then switched
  /// straight to white with no ending effect. The
  /// F96 wall-clock watchdog was the cause: a muted
  /// ticker (bring-forward cover, inactive
  /// lifecycle, TickerMode off) freezes the painted
  /// gradient while both ticker elapsed time and the
  /// watchdog keep running, so at flow+fade+50ms the
  /// static gradient snapped to plain settled.
  ///
  /// F97 never snaps on a deadline:
  /// - start is deferred until resumed with tickers
  ///   enabled, so the sweep is not burned muted;
  /// - muting mid-run stops the controller and
  ///   resuming continues from the current value,
  ///   instead of ticker elapsed time jumping it to
  ///   the end;
  /// - a ticker that makes no progress while the
  ///   page is resumed and tickers are enabled is
  ///   taken over by a manual drive advancing the
  ///   same controller in 16ms steps, so the sweep
  ///   and fade still move smoothly to the exact
  ///   settled colour (the F95 stuck-gradient case).
  Timer? _progressWatchdog;
  Timer? _manualDrive;
  bool _tickerEnabled = true;
  bool _pausedForVisibility = false;
  bool _manualDriving = false;
  double _lastProgressValue = 0;
  DateTime _lastProgressAt = DateTime.now();

  bool get _resumed {
    final AppLifecycleState? lifecycle =
        WidgetsBinding.instance.lifecycleState;
    return lifecycle == null ||
        lifecycle == AppLifecycleState.resumed;
  }

  bool get _canAnimate => _resumed && _tickerEnabled;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _controller = AnimationController(
      vsync: this,
      duration: const Duration(
        milliseconds: nowBriefTitleMotionMs,
      ),
    )..addListener(_onControllerProgress);
    widget.entryGate.addListener(_maybeStart);
    widget.settleSignal.addListener(_settleNow);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      _maybeStart();
    });
  }

  void _onControllerProgress() {
    if ((_controller.value - _lastProgressValue).abs() >
        0.0001) {
      _lastProgressValue = _controller.value;
      _lastProgressAt = DateTime.now();
    }
    if (_controller.value >= 1) _cancelTimers();
  }

  void _cancelTimers() {
    _progressWatchdog?.cancel();
    _progressWatchdog = null;
    _manualDrive?.cancel();
    _manualDrive = null;
    _manualDriving = false;
  }

  void _settleNow() {
    _cancelTimers();
    _pausedForVisibility = false;
    if (!mounted || !_started) return;
    if (_controller.value != 1) _controller.value = 1;
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    // F98: TickerMode.of (bool) is the API present
    // in Cường's Flutter; valuesOf only exists in
    // newer SDKs and broke his Windows build. It
    // registers the same dependency, so toggling
    // TickerMode still re-runs didChangeDependencies.
    _tickerEnabled = TickerMode.of(context);
    _syncVisibilityPause();
    _scheduleMaybeStart();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    _syncVisibilityPause();
    if (state == AppLifecycleState.resumed) {
      _scheduleMaybeStart();
    }
  }

  void _scheduleMaybeStart() {
    WidgetsBinding.instance.addPostFrameCallback((_) {
      _maybeStart();
    });
  }

  /// Pause out muted/inactive time instead of letting
  /// ticker elapsed time jump the gradient to its
  /// end unseen; resume from the current value so
  /// the remaining sweep/fade is still seen.
  void _syncVisibilityPause() {
    if (!_started ||
        _manualDriving ||
        _controller.value >= 1) {
      return;
    }
    if (!_canAnimate) {
      if (_controller.isAnimating) {
        _controller.stop();
        _pausedForVisibility = true;
      }
    } else if (_pausedForVisibility) {
      _pausedForVisibility = false;
      _lastProgressAt = DateTime.now();
      unawaited(
        _controller.forward(from: _controller.value),
      );
    }
  }

  @override
  void didUpdateWidget(_NowBriefTitleMotion oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.settleSignal != widget.settleSignal) {
      oldWidget.settleSignal.removeListener(_settleNow);
      widget.settleSignal.addListener(_settleNow);
    }
    if (oldWidget.entryGate != widget.entryGate) {
      oldWidget.entryGate.removeListener(_maybeStart);
      widget.entryGate.addListener(_maybeStart);
    }
    // A deferred start (muted/inactive at gate-open)
    // retries when play/gate state is rebuilt, e.g. a
    // short retained return flipping play to false
    // settles plain instead of replaying late.
    _scheduleMaybeStart();
  }

  void _maybeStart() {
    if (_started || !mounted || !widget.entryGate.value) {
      return;
    }
    if (!widget.play ||
        (MediaQuery.maybeOf(context)?.disableAnimations ??
            false)) {
      _started = true;
      _controller.value = 1;
      return;
    }
    // F97: do not burn the sweep while the ticker is
    // muted or the app is not resumed. The gradient
    // would paint static, ticker elapsed time would
    // keep accruing, and unmuting would jump straight
    // to settled with no ending effect. Stay armed;
    // lifecycle/TickerMode changes retry the start.
    if (!_canAnimate) return;
    _started = true;
    widget.onStarted();
    _lastProgressValue = 0;
    _lastProgressAt = DateTime.now();
    _armProgressWatchdog();
    unawaited(_controller.forward(from: 0));
  }

  /// Progress watchdog, not a deadline: it only
  /// notices a ticker that has made no progress
  /// while the page is resumed with tickers enabled.
  /// Muted/inactive time resets the stall clock, so
  /// it can never snap a static gradient to settled.
  void _armProgressWatchdog() {
    _progressWatchdog?.cancel();
    _progressWatchdog = Timer.periodic(
      const Duration(milliseconds: 100),
      (_) {
        if (!mounted ||
            !_started ||
            _manualDriving ||
            _controller.value >= 1) {
          _progressWatchdog?.cancel();
          _progressWatchdog = null;
          return;
        }
        if (!_canAnimate) {
          _lastProgressAt = DateTime.now();
          return;
        }
        final int sinceProgressMs = DateTime.now()
            .difference(_lastProgressAt)
            .inMilliseconds;
        if (nowBriefTitleTickerStalled(
          sinceProgressMs: sinceProgressMs,
          resumed: _resumed,
          tickerEnabled: _tickerEnabled,
        )) {
          _startManualDrive();
        }
      },
    );
  }

  /// Dead-ticker takeover: advance the same
  /// controller in small steps so the gradient
  /// window keeps sweeping and the colours keep
  /// fading to the exact settled colour, instead of
  /// the F96 snap. Pauses while muted/inactive.
  void _startManualDrive() {
    if (_manualDriving || _controller.value >= 1) return;
    _manualDriving = true;
    _progressWatchdog?.cancel();
    _progressWatchdog = null;
    _controller.stop();
    _manualDrive = Timer.periodic(
      const Duration(milliseconds: 16),
      (_) {
        if (!mounted || !_started) {
          _cancelTimers();
          return;
        }
        if (!_canAnimate) return;
        final double next = nowBriefTitleManualValue(
          value: _controller.value,
          elapsedMs: 16,
        );
        _controller.value = next;
        if (next >= 1) _cancelTimers();
      },
    );
  }

  @override
  void dispose() {
    _cancelTimers();
    WidgetsBinding.instance.removeObserver(this);
    widget.entryGate.removeListener(_maybeStart);
    widget.settleSignal.removeListener(_settleNow);
    _controller
      ..removeListener(_onControllerProgress)
      ..dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    // F94 (Cường screenshot 30/12/2026 19:00):
    // 'Trời tối rồi' letter feet lightly clipped.
    // The 34sp/height-1.18 line box is tighter than
    // sec font ascent+descent, and ShaderMask's
    // layer bounds equal that box, so glyph parts
    // outside it (Vietnamese below-marks/descenders,
    // stacked tone marks above; en/ru descenders
    // likewise) were cut. Guard padding inside the
    // mask expands its bounds; the render-object
    // guard subtracts the same padding from layout
    // size and offsets paint back, so native size,
    // baseline position and subtitle spacing are
    // unchanged in every period/language/font scale
    // (guard scales with the text scaler).
    final double guardScale =
        MediaQuery.maybeOf(context)?.textScaler.scale(1) ??
        1;
    final double guardTop = 6 * guardScale;
    final double guardBottom = 9 * guardScale;
    Widget guarded(Widget mask) => _TitleGlyphGuard(
      guardTop: guardTop,
      guardBottom: guardBottom,
      child: mask,
    );
    Widget paddedChild(Widget? child) => Padding(
      padding: EdgeInsets.only(
        top: guardTop,
        bottom: guardBottom,
      ),
      child: child,
    );
    return AnimatedBuilder(
      animation: _controller,
      builder: (BuildContext context, Widget? child) {
        final double t = _controller.value.clamp(0.0, 1.0);
        if (!_started || t >= 1) {
          // F96: settled is plain text in the exact
          // target colour, no ShaderMask at all, so
          // no mask/layer can hold a gradient tint or
          // clip glyph feet after the effect ends.
          // The guard padding stays so descenders
          // paint outside the tight line box.
          return guarded(paddedChild(child));
        }
        // F97: one tested phase helper drives both
        // the moving gradient window (flow) and the
        // smooth colour fade to settled (fade), so
        // neither can stand still or jump.
        final ({double flowT, double fadeT, double shift})
        phase = nowBriefTitleMotionPhase(t);
        final List<Color> colors = <Color>[
          for (final int argb in nowBriefTitleGradientArgb)
            Color.lerp(
              Color(argb),
              widget.targetColor,
              phase.fadeT,
            )!,
        ];
        final double shift = phase.shift;
        return guarded(
          ShaderMask(
            blendMode: BlendMode.srcIn,
            shaderCallback: (Rect bounds) => LinearGradient(
              begin: Alignment(shift - 1, -0.05),
              end: Alignment(shift + 1, 0.05),
              colors: colors,
            ).createShader(bounds),
            child: paddedChild(child),
          ),
        );
      },
      child: widget.child,
    );
  }
}

/// F94: layout size excludes the glyph guard
/// padding inside the Title ShaderMask; paint is
/// offset back by the top guard so the text sits
/// exactly where the unguarded line box put it,
/// while descenders/diacritics paint into the
/// guard area instead of being mask-clipped.
class _TitleGlyphGuard extends SingleChildRenderObjectWidget {
  const _TitleGlyphGuard({
    required this.guardTop,
    required this.guardBottom,
    required super.child,
  });

  final double guardTop;
  final double guardBottom;

  @override
  RenderObject createRenderObject(BuildContext context) =>
      _RenderTitleGlyphGuard(
        guardTop: guardTop,
        guardBottom: guardBottom,
      );

  @override
  void updateRenderObject(
    BuildContext context,
    _RenderTitleGlyphGuard renderObject,
  ) {
    renderObject
      ..guardTop = guardTop
      ..guardBottom = guardBottom;
  }
}

class _RenderTitleGlyphGuard extends RenderProxyBox {
  _RenderTitleGlyphGuard({
    required double guardTop,
    required double guardBottom,
  }) : _guardTop = guardTop,
       _guardBottom = guardBottom;

  double _guardTop;
  double get guardTop => _guardTop;
  set guardTop(double value) {
    if (_guardTop == value) return;
    _guardTop = value;
    markNeedsLayout();
  }

  double _guardBottom;
  double get guardBottom => _guardBottom;
  set guardBottom(double value) {
    if (_guardBottom == value) return;
    _guardBottom = value;
    markNeedsLayout();
  }

  @override
  void performLayout() {
    final RenderBox? child = this.child;
    if (child == null) {
      size = constraints.smallest;
      return;
    }
    child.layout(constraints, parentUsesSize: true);
    size = constraints.constrain(
      Size(
        child.size.width,
        math.max(
          0,
          child.size.height - _guardTop - _guardBottom,
        ),
      ),
    );
  }

  /// F96 root cause of the still-clipped feet on
  /// F95: the guard expanded the ShaderMask bounds,
  /// but this render object's paintBounds stayed
  /// the reduced layout size. Ancestor compositing
  /// layers (the reveal Opacity/Transform) size
  /// their layer from paintBounds, so they clipped
  /// exactly the guard area the padding created.
  /// Reporting the expanded bounds lets those
  /// layers include the full glyph paint area
  /// while layout size/baseline stay unchanged.
  @override
  Rect get paintBounds => Rect.fromLTRB(
    0,
    -_guardTop,
    size.width,
    size.height + _guardBottom,
  );

  @override
  void paint(PaintingContext context, Offset offset) {
    child?.paint(
      context,
      offset - Offset(0, _guardTop),
    );
  }

  @override
  bool hitTestChildren(
    BoxHitTestResult result, {
    required Offset position,
  }) {
    return child?.hitTest(
          result,
          position: position + Offset(0, _guardTop),
        ) ??
        false;
  }
}

class _NowBriefReveal extends StatefulWidget {
  const _NowBriefReveal({
    super.key,
    required this.index,
    required this.direction,
    required this.entryGate,
    required this.child,
    this.entranceSettled = false,
    this.settleSignal,
    this.entranceGateOpenedAt,
    this.layoutSignal,
    this.alreadyRevealed = false,
    this.passComplete,
    this.onRevealStarted,
    this.onVisible,
  });

  final int index;

  /// Page-level scroll direction gate.
  final ValueListenable<NowBriefScrollDirection> direction;

  /// F83 entry gate: closed until this entry's token
  /// is consumed on a resumed, top-route frame.
  final ValueListenable<bool> entryGate;

  /// Short retained return: a section intersecting
  /// the viewport on its first check settles at once;
  /// a section wholly outside stays armed for the
  /// downward scroll pass.
  final bool entranceSettled;

  /// Completes a reveal still in flight (or waiting
  /// out its stagger delay) when Brief hides or
  /// returns after a short absence. Sections that
  /// never started are untouched.
  final ValueListenable<int>? settleSignal;

  /// F93: when the entry gate opened; null while
  /// the gate is still closed. Anchors the entrance
  /// stagger so a late-built visible section (lazy
  /// sliver/cacheExtent, data merge) animates now
  /// instead of waiting a fresh full stagger, and
  /// lets first-frame coherence be judged at check
  /// time, not stale build time.
  final DateTime? entranceGateOpenedAt;

  int? get entranceElapsedMs => entranceGateOpenedAt == null
      ? null
      : DateTime.now()
            .difference(entranceGateOpenedAt!)
            .inMilliseconds;

  /// F93: bumped on scroll-metrics/layout changes
  /// with no scroll offset event (data merge, font
  /// scale, fold/rotate/resize); an unstarted
  /// section rechecks real geometry then.
  final ValueListenable<int>? layoutSignal;

  /// F77 one-pass gate: this card already revealed
  /// this entry, or the pass completed at the bottom.
  final bool alreadyRevealed;
  final ValueListenable<bool>? passComplete;
  final VoidCallback? onRevealStarted;
  final Widget child;

  /// F54: fired once when the card first reaches the
  /// viewport; starts that section's heavy load.
  final VoidCallback? onVisible;

  @override
  State<_NowBriefReveal> createState() => _NowBriefRevealState();
}

class _NowBriefRevealState extends State<_NowBriefReveal>
    with SingleTickerProviderStateMixin {
  late final AnimationController _controller;
  ScrollPosition? _position;
  bool _started = false;
  // F93: parent already-revealed marking. Fired only
  // when the animation actually starts or the
  // section settles visibly — never while merely
  // waiting out a stagger delay. Before, a section
  // built in the cache extent was marked revealed
  // at check time; if the lazy sliver disposed it
  // during the delay and rebuilt it in the frame
  // (bottom-edge heading, card below the fold), the
  // already-revealed path settled it with no
  // appearance effect ever seen.
  bool _markedRevealed = false;
  bool _firstCheck = true;
  bool _visibleNotified = false;
  Timer? _delayTimer;
  Timer? _sweepSettleTimer;
  // F88: narrative-heading sweep trigger for this
  // section. Pending below the fold, animate when
  // this reveal actually starts, settled when the
  // section must show final colours with no sweep
  // (short return / upward / pass complete / reduced
  // motion).
  final ValueNotifier<NowBriefHeadingSweep> _headingSweep =
      ValueNotifier<NowBriefHeadingSweep>(
        NowBriefHeadingSweep.pending,
      );

  @override
  void initState() {
    super.initState();
    _controller = AnimationController(
      vsync: this,
      duration: const Duration(milliseconds: 500),
    );
    // No completed-status setState. The old F60
    // layer-drop rebuilt build() into a different
    // widget structure (scope+child directly instead
    // of AnimatedBuilder>IgnorePointer>Opacity>
    // Transform>scope+child), so Flutter could not
    // reconcile the card subtree across the swap and
    // disposed/recreated its State — heading, mascot
    // WebView, images — the one visible jerk right
    // after the cards finished appearing (
    // card stagger + 500ms reveal). build() now
    // keeps one stable structure at every t; at t=1
    // opacity is 1 and offset is 0, so nothing moves.
    widget.direction.addListener(_onDirectionChanged);
    widget.entryGate.addListener(_onEntryGateChanged);
    widget.passComplete?.addListener(_onPassComplete);
    widget.settleSignal?.addListener(_onSettleSignal);
    widget.layoutSignal?.addListener(_onLayoutChanged);
    // F90: a card that already revealed this entry
    // (lazy sliver disposed it off-screen and rebuilt
    // it on the way back) or built after the pass
    // completed must NEVER paint blank again. The old
    // state restarted at opacity 0 and only settled
    // once its top crossed 92% of the viewport, so
    // scrolling up to the top and back down showed
    // disappearing cards that popped in unanimated.
    // Settle at full opacity from the first frame;
    // onVisible still fires from _checkVisible when
    // it actually enters the viewport.
    if ((widget.alreadyRevealed ||
            (widget.passComplete?.value ?? false)) &&
        // F93 first-frame coherence: never settle a
        // lower section before its entrance slot while
        // Title/Subtitle/upper sections are still in
        // sequence (one-frame flash, 18:40 recording).
        (widget.entranceSettled ||
            !nowBriefEntranceSlotPending(
              index: widget.index,
              entranceElapsedMs: widget.entranceElapsedMs,
            ))) {
      _started = true;
      _controller.value = 1;
      _headingSweep.value = NowBriefHeadingSweep.settled;
    }
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      _position = Scrollable.maybeOf(context)?.position;
      _position?.addListener(_checkVisible);
      _checkVisible();
    });
  }

  @override
  void didUpdateWidget(_NowBriefReveal oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.direction != widget.direction) {
      oldWidget.direction.removeListener(_onDirectionChanged);
      widget.direction.addListener(_onDirectionChanged);
    }
    if (oldWidget.entryGate != widget.entryGate) {
      oldWidget.entryGate.removeListener(_onEntryGateChanged);
      widget.entryGate.addListener(_onEntryGateChanged);
    }
    if (oldWidget.passComplete != widget.passComplete) {
      oldWidget.passComplete?.removeListener(_onPassComplete);
      widget.passComplete?.addListener(_onPassComplete);
    }
    if (oldWidget.settleSignal != widget.settleSignal) {
      oldWidget.settleSignal?.removeListener(_onSettleSignal);
      widget.settleSignal?.addListener(_onSettleSignal);
    }
    if (oldWidget.layoutSignal != widget.layoutSignal) {
      oldWidget.layoutSignal?.removeListener(_onLayoutChanged);
      widget.layoutSignal?.addListener(_onLayoutChanged);
    }
    if (!_started &&
        (widget.alreadyRevealed ||
            (widget.passComplete?.value ?? false)) &&
        (widget.entranceSettled ||
            !nowBriefEntranceSlotPending(
              index: widget.index,
              entranceElapsedMs: widget.entranceElapsedMs,
            ))) {
      _started = true;
      _settle();
      return;
    }
    if (_started) return;
    // A data merge can grow a card above and push this
    // one into view without any scroll event.
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) _checkVisible();
    });
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    // F93: viewport/font-scale/theme dependency
    // change (fold, rotate, split screen, display
    // size, light/dark) can move this section into
    // the frame with no scroll event; recheck real
    // geometry post-frame. Started sections are
    // untouched, so nothing replays or blanks.
    if (!_started) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) _checkVisible();
      });
    }
  }

  /// F93: scroll metrics changed without an offset
  /// event (data merge, layout/font/fold change).
  void _onLayoutChanged() {
    if (!mounted || _started) return;
    _checkVisible();
  }

  void _markRevealed() {
    if (_markedRevealed) return;
    _markedRevealed = true;
    widget.onRevealStarted?.call();
  }

  @override
  void dispose() {
    _delayTimer?.cancel();
    _sweepSettleTimer?.cancel();
    _headingSweep.dispose();
    widget.direction.removeListener(_onDirectionChanged);
    widget.entryGate.removeListener(_onEntryGateChanged);
    widget.passComplete?.removeListener(_onPassComplete);
    widget.settleSignal?.removeListener(_onSettleSignal);
    widget.layoutSignal?.removeListener(_onLayoutChanged);
    _position?.removeListener(_checkVisible);
    _controller.dispose();
    super.dispose();
  }

  /// F83: the entry token was consumed on a visible
  /// frame; cards already in the first screenful now
  /// start their stagger, below-fold cards stay armed
  /// for the downward scroll pass.
  void _onEntryGateChanged() {
    if (!mounted || !widget.entryGate.value) return;
    _checkVisible();
  }

  /// F69 amendment: flipping to an upward scroll
  /// settles this card now — a reveal still in flight
  /// (or waiting out its entrance stagger) completes
  /// instantly, and an unstarted card already in view
  /// appears without animation. Cards below the fold
  /// stay armed; if the user turns back down before
  /// reaching them, they still animate on entry.
  void _onDirectionChanged() {
    if (!mounted) return;
    if (widget.direction.value ==
        NowBriefScrollDirection.down) {
      // Downward scroll releases below-fold sections.
      if (!_started) _checkVisible();
      return;
    }
    if (widget.direction.value != NowBriefScrollDirection.up) {
      return;
    }
    if (_started) {
      _settle();
    } else {
      _checkVisible();
    }
  }

  /// F77: pass completed at the bottom — settle any
  /// reveal still in flight and any unstarted card
  /// already in view; below-fold cards settle on build
  /// via the gate in _checkVisible.
  void _onPassComplete() {
    if (!mounted || widget.passComplete?.value != true) return;
    // F93 first-frame coherence: pass-complete must
    // not settle a section before its entrance slot.
    if (!widget.entranceSettled &&
        nowBriefEntranceSlotPending(
          index: widget.index,
          entranceElapsedMs: widget.entranceElapsedMs,
        )) {
      return;
    }
    // F90: settle even below the fold — a pass-complete
    // card must not sit at opacity 0 in the cache
    // extent and pop in when scrolled back to.
    _started = true;
    _settle();
  }

  /// Brief hid mid-entrance or returned after a
  /// short absence. Complete only what already started
  /// (including a section still waiting out its
  /// stagger delay, whose Timer would otherwise fire
  /// unseen); below-fold sections stay armed.
  void _onSettleSignal() {
    if (!mounted || !_started) return;
    _settle();
  }

  void _settle() {
    // F93: settling is a visible end state, so the
    // one-pass marking belongs here (and in
    // startReveal), not at check time.
    _markRevealed();
    _headingSweep.value = NowBriefHeadingSweep.settled;
    _delayTimer?.cancel();
    _delayTimer = null;
    _sweepSettleTimer?.cancel();
    _sweepSettleTimer = null;
    if (_controller.value != 1) {
      _controller.value = 1;
    }
  }

  void _checkVisible() {
    if (!mounted) return;
    if (_started) {
      // F90: visually settled already (already-revealed
      // rebuild / pass complete); only the section-load
      // notification remains, fired once on real entry.
      if (!_visibleNotified && widget.entryGate.value) {
        final RenderObject? ro = context.findRenderObject();
        if (ro is RenderBox && ro.hasSize) {
          final Offset tl = ro.localToGlobal(Offset.zero);
          final Size viewport = MediaQuery.sizeOf(context);
          if (nowBriefSectionIntersectsViewport(
            left: tl.dx,
            top: tl.dy,
            right: tl.dx + ro.size.width,
            bottom: tl.dy + ro.size.height,
            viewportWidth: viewport.width,
            viewportHeight: viewport.height,
          )) {
            _visibleNotified = true;
            _position?.removeListener(_checkVisible);
            widget.onVisible?.call();
          }
        }
      }
      return;
    }
    // F83: held hidden until the entry token is
    // consumed; do not spend the first-check stagger
    // or mark the card revealed while off-screen.
    if (!widget.entryGate.value) return;
    final RenderObject? renderObject = context.findRenderObject();
    if (renderObject is! RenderBox || !renderObject.hasSize) {
      return;
    }
    final Offset topLeft = renderObject.localToGlobal(Offset.zero);
    final Size viewport = MediaQuery.sizeOf(context);
    // F92: real geometry, any layout/interface
    // (portrait, landscape, cover, split screen):
    // a section intersecting the viewport at all —
    // including peeking into the bottom edge — is
    // visible and owed the appearance effect. The
    // old 92%-of-height line left partly-visible
    // sections blank until scrolled, and a heading
    // could show over its still-hidden card. A
    // section wholly outside (cache extent) stays
    // armed for the downward scroll pass.
    final bool visible = nowBriefSectionIntersectsViewport(
      left: topLeft.dx,
      top: topLeft.dy,
      right: topLeft.dx + renderObject.size.width,
      bottom: topLeft.dy + renderObject.size.height,
      viewportWidth: viewport.width,
      viewportHeight: viewport.height,
    );
    final bool firstCheck = _firstCheck;
    _firstCheck = false;
    if (!visible) return;
    _started = true;
    _visibleNotified = true;
    _position?.removeListener(_checkVisible);
    // F93: do NOT mark revealed yet — the section
    // may still be waiting out its stagger delay
    // and be disposed/rebuilt in the frame; marking
    // here settled that rebuild with no effect.
    widget.onVisible?.call();
    final bool reduceMotion =
        MediaQuery.maybeOf(context)?.disableAnimations ?? false;
    // F69/F77: reached while scrolling back up, already
    // revealed this entry, or after the bottom
    // completed the pass: settle instantly. Entry and
    // the first downward pass keep the animation.
    final bool slotPending =
        !widget.entranceSettled &&
        nowBriefEntranceSlotPending(
          index: widget.index,
          entranceElapsedMs: widget.entranceElapsedMs,
        );
    if (reduceMotion ||
        (widget.entranceSettled && firstCheck) ||
        (!slotPending &&
            !nowBriefRevealOnceAnimates(
              direction: widget.direction.value,
              alreadyRevealed: widget.alreadyRevealed,
              passComplete: widget.passComplete?.value ?? false,
            ))) {
      _settle();
      return;
    }
    // Every section intersecting the viewport on the
    // entrance check keeps the entrance stagger,
    // however many there are in this layout;
    // scroll-reached sections start now. The heading
    // sweep fires with the reveal itself, so the plain
    // line is seen first and then coloured.
    final int delayMs = nowBriefSectionRevealDelayMs(
      index: widget.index,
      firstCheck: firstCheck,
      entranceElapsedMs: widget.entranceElapsedMs,
    );
    void startReveal() {
      _markRevealed();
      _headingSweep.value = NowBriefHeadingSweep.animate;
      // F90: once the sweep has run, mark it settled so
      // a heading rebuilt by a later data merge shows
      // final colours instead of replaying the sweep.
      _sweepSettleTimer?.cancel();
      _sweepSettleTimer = Timer(
        const Duration(
          milliseconds:
              nowBriefHeadingSweepPlainMs +
              nowBriefHeadingSweepMs +
              50,
        ),
        () {
          if (mounted &&
              _headingSweep.value ==
                  NowBriefHeadingSweep.animate) {
            _headingSweep.value =
                NowBriefHeadingSweep.settled;
          }
        },
      );
      unawaited(_controller.forward(from: 0));
    }

    if (delayMs == 0) {
      startReveal();
    } else {
      _delayTimer = Timer(Duration(milliseconds: delayMs), () {
        if (mounted) startReveal();
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    // F91: one stable structure for the whole life of
    // this reveal (see initState). Swapping to a bare
    // scope+child on completion recreated the card
    // subtree State and jerked once after the cards
    // finished appearing.
    return AnimatedBuilder(
      animation: _controller,
      builder: (BuildContext context, Widget? child) {
        final double t = _controller.value.clamp(0.0, 1.0);
        // Alpha: Android default accelerate-decelerate.
        final double alpha = (1 - math.cos(math.pi * t)) / 2;
        // Translate: decelerate_interpolator, 15dp -> 0.
        final double rise = 1 - (1 - t) * (1 - t);
        return IgnorePointer(
          ignoring: !_started,
          child: Opacity(
            opacity: alpha,
            child: Transform.translate(
              offset: Offset(0, 15 * (1 - rise)),
              child: child,
            ),
          ),
        );
      },
      child: NowBriefHeadingSweepScope(
        sweep: _headingSweep,
        child: widget.child,
      ),
    );
  }
}
