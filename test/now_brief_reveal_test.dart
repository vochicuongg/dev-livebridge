import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/screens/redesign/now_brief_reveal.dart';

void main() {
  group('scroll direction tracker', () {
    test('starts at none so the entrance stagger animates', () {
      final NowBriefScrollDirectionTracker tracker =
          NowBriefScrollDirectionTracker();
      expect(tracker.direction, NowBriefScrollDirection.none);
      expect(tracker.update(0), NowBriefScrollDirection.none);
      expect(nowBriefRevealAnimates(NowBriefScrollDirection.none), isTrue);
    });

    test('offset increasing is down, decreasing is up', () {
      final NowBriefScrollDirectionTracker tracker =
          NowBriefScrollDirectionTracker();
      tracker.update(0);
      expect(tracker.update(120), NowBriefScrollDirection.down);
      expect(tracker.update(400), NowBriefScrollDirection.down);
      expect(tracker.update(260), NowBriefScrollDirection.up);
      expect(tracker.update(40), NowBriefScrollDirection.up);
      expect(tracker.update(90), NowBriefScrollDirection.down);
    });

    test('sub-threshold jitter does not flip the gate', () {
      final NowBriefScrollDirectionTracker tracker =
          NowBriefScrollDirectionTracker();
      tracker.update(100);
      expect(tracker.update(100.4), NowBriefScrollDirection.none);
      expect(tracker.update(99.7), NowBriefScrollDirection.none);
      // Slow travel still accumulates from the anchor.
      expect(tracker.update(101.2), NowBriefScrollDirection.down);
      expect(tracker.update(100.8), NowBriefScrollDirection.down);
      expect(tracker.update(99.9), NowBriefScrollDirection.up);
    });

    test('overscroll above the top reads as up', () {
      final NowBriefScrollDirectionTracker tracker =
          NowBriefScrollDirectionTracker();
      tracker.update(0);
      expect(tracker.update(-30), NowBriefScrollDirection.up);
    });

    test('reset returns to the entrance state', () {
      final NowBriefScrollDirectionTracker tracker =
          NowBriefScrollDirectionTracker();
      tracker.update(300);
      tracker.update(120);
      expect(tracker.direction, NowBriefScrollDirection.up);
      tracker.reset();
      expect(tracker.direction, NowBriefScrollDirection.none);
      // The replay jump lands at 0 without reading as up.
      expect(tracker.update(0), NowBriefScrollDirection.none);
    });
  });

  test('reveal animates except while scrolling up', () {
    expect(nowBriefRevealAnimates(NowBriefScrollDirection.down), isTrue);
    expect(nowBriefRevealAnimates(NowBriefScrollDirection.none), isTrue);
    expect(nowBriefRevealAnimates(NowBriefScrollDirection.up), isFalse);
  });
  group('one reveal pass per entry (F77)', () {
    test('first downward pass animates', () {
      expect(
        nowBriefRevealOnceAnimates(
          direction: NowBriefScrollDirection.down,
          alreadyRevealed: false,
          passComplete: false,
        ),
        isTrue,
      );
    });
    test('already revealed card never replays', () {
      expect(
        nowBriefRevealOnceAnimates(
          direction: NowBriefScrollDirection.down,
          alreadyRevealed: true,
          passComplete: false,
        ),
        isFalse,
      );
    });
    test('after bottom, unbuilt cards settle instantly', () {
      expect(
        nowBriefRevealOnceAnimates(
          direction: NowBriefScrollDirection.down,
          alreadyRevealed: false,
          passComplete: true,
        ),
        isFalse,
      );
    });
    test('bottom detection needs real scroll extent', () {
      expect(
        nowBriefRevealPassComplete(pixels: 900, maxScrollExtent: 900),
        isTrue,
      );
      expect(
        nowBriefRevealPassComplete(pixels: 100, maxScrollExtent: 900),
        isFalse,
      );
      expect(
        nowBriefRevealPassComplete(pixels: 0, maxScrollExtent: 0),
        isFalse,
      );
    });
  });

  group('entry token gate (F83)', () {
    test('each entry issues a fresh monotonic token', () {
      final NowBriefEntryTokenGate gate = NowBriefEntryTokenGate();
      final int first = gate.issue();
      final int second = gate.issue();
      final int third = gate.issue();
      expect(second, greaterThan(first));
      expect(third, greaterThan(second));
    });

    test(
      'retained-route widget token waits for resumed top route',
      () {
        final NowBriefEntryTokenGate gate = NowBriefEntryTokenGate();
        final int token = gate.issue();
        expect(gate.queue(token), isTrue);
        // Intent landed during bring-forward: not consumed
        // off-screen, so the animation cannot burn unseen.
        expect(
          gate.consume(resumed: false, topPageRoute: true),
          isNull,
        );
        expect(
          gate.consume(resumed: true, topPageRoute: false),
          isNull,
        );
        expect(gate.hasPending, isTrue);
        expect(
          gate.consume(resumed: true, topPageRoute: true),
          token,
        );
        expect(gate.hasPending, isFalse);
      },
    );

    test('consumed token never replays; next entry does', () {
      final NowBriefEntryTokenGate gate = NowBriefEntryTokenGate();
      final int first = gate.issue();
      gate.queue(first);
      expect(gate.consume(resumed: true, topPageRoute: true), first);
      expect(gate.queue(first), isFalse);
      final int second = gate.issue();
      expect(gate.queue(second), isTrue);
      expect(gate.consume(resumed: true, topPageRoute: true), second);
      final int third = gate.issue();
      expect(gate.queue(third), isTrue);
      expect(gate.consume(resumed: true, topPageRoute: true), third);
    });

    // F86 blank-page fail-safe: a pending token whose
    // one-shot consume hop missed must still open the
    // gate once Brief is provably visible, and must
    // keep waiting while genuinely hidden so the
    // stagger is not burned off-screen.
    test('watchdog force-opens only on ground-truth visible', () {
      expect(
        nowBriefEntryGateForceOpen(
          hasPending: true,
          lifecycleResumed: true,
          routeCurrent: true,
        ),
        isTrue,
      );
      expect(
        nowBriefEntryGateForceOpen(
          hasPending: true,
          lifecycleResumed: false,
          routeCurrent: true,
        ),
        isFalse,
      );
      expect(
        nowBriefEntryGateForceOpen(
          hasPending: true,
          lifecycleResumed: true,
          routeCurrent: false,
        ),
        isFalse,
      );
      expect(
        nowBriefEntryGateForceOpen(
          hasPending: false,
          lifecycleResumed: true,
          routeCurrent: true,
        ),
        isFalse,
      );
    });

    test('stuck pending token still consumes via watchdog path', () {
      final NowBriefEntryTokenGate gate = NowBriefEntryTokenGate();
      final int token = gate.issue();
      gate.queue(token);
      // The missed hop: cached flags said not visible.
      expect(
        gate.consume(resumed: false, topPageRoute: true),
        isNull,
      );
      expect(gate.hasPending, isTrue);
      // Watchdog ground truth says visible: force path
      // consumes the same token, animation plays once.
      expect(
        nowBriefEntryGateForceOpen(
          hasPending: gate.hasPending,
          lifecycleResumed: true,
          routeCurrent: true,
        ),
        isTrue,
      );
      expect(gate.consume(resumed: true, topPageRoute: true), token);
      expect(gate.hasPending, isFalse);
    });

    test('duplicate signals for one entry merge into one pass', () {
      final NowBriefEntryTokenGate gate = NowBriefEntryTokenGate();
      final int destination = gate.issue();
      final int resume = gate.issue();
      final int popReturn = gate.issue();
      expect(gate.queue(destination), isTrue);
      expect(gate.queue(resume), isTrue);
      expect(gate.queue(popReturn), isTrue);
      expect(gate.pendingToken, popReturn);
      expect(
        gate.consume(resumed: true, topPageRoute: true),
        popReturn,
      );
      expect(gate.hasPending, isFalse);
      // The merged-away signals cannot replay afterwards.
      expect(gate.queue(destination), isFalse);
      expect(gate.queue(resume), isFalse);
    });
  });

  group('every entry route carries a token (F83)', () {
    String read(String path) => File(path).readAsStringSync();

    test('capsule and widget retained routes both replay', () {
      final String main = read('lib/main.dart');
      expect(main, contains('NowBriefScreen.replayEntrance();'));
      expect(
        main,
        isNot(contains("if (destination == 'now_brief_widget')")),
      );
      expect(main, contains('entryToken: entryToken'));
      expect(main, contains('NowBriefScreen.routeObserver'));
      // Destination pending natively is consumed on resume.
      expect(main, contains('didChangeAppLifecycleState'));
      expect(main, contains('_consumeInitialDestination()'));
    });

    test('settings preview issues its own entry token', () {
      final String settings = read(
        'lib/screens/redesign/settings_experimental_screen.dart',
      );
      expect(settings, contains('NowBriefScreen.issueEntryToken()'));
      expect(settings, contains('entryToken: entryToken'));
    });

    test('screen resets reveal per token without data reload', () {
      final String screen = read(
        'lib/screens/redesign/now_brief_screen.dart',
      );
      expect(screen, contains('NowBriefEntryTokenGate _entryGate'));
      expect(screen, contains('_entryRevealGate.value = false'));
      expect(screen, contains('_revealedCardKeys.clear()'));
      expect(screen, contains('_scrollController.jumpTo(0)'));
      expect(screen, contains('_revealEpoch++'));
      // F84: RouteAware callbacks take no arguments;
      // the PageRoute-typed observer is the filter
      // that keeps sheets/dialogs from re-arming the
      // entry animation.
      expect(screen, contains('void didPushNext()'));
      expect(screen, contains('void didPopNext()'));
      expect(
        screen,
        contains('RouteObserver<PageRoute<dynamic>> routeObserver'),
      );
      expect(screen, isNot(contains('didPushNext(Route')));
      expect(screen, isNot(contains('didPopNext(Route')));
      expect(screen, contains('_backgroundedSinceEntry'));
      // F86 blank-page fail-safe: pending token arms a
      // watchdog that re-checks ground truth (binding
      // lifecycle + route isCurrent), force-opens the
      // gate, and is cancelled on consume/dispose so
      // content can never stay hidden behind the gate.
      expect(screen, contains('_armEntryGateWatchdog'));
      expect(screen, contains('nowBriefEntryGateForceOpen'));
      expect(
        screen,
        contains('WidgetsBinding.instance.lifecycleState'),
      );
      expect(screen, contains('route.isCurrent'));
      expect(screen, contains('_entryGateWatchdog?.cancel()'));
      // Reduced motion still settles instantly once the
      // entry gate opens; cards never stay hidden.
      expect(screen, contains('disableAnimations'));
      expect(screen, contains('entryGate: _entryRevealGate'));
    });

    test('no two-card cap: first-viewport sections reveal (F88)', () {
      // Cường correction: exactly-two was mistaken.
      // The gate helper is gone; every section inside
      // the first viewport reveals on entry and
      // below-fold sections reveal on downward scroll.
      final String reveal = read(
        'lib/screens/redesign/now_brief_reveal.dart',
      );
      final String screen = read(
        'lib/screens/redesign/now_brief_screen.dart',
      );
      expect(reveal, isNot(contains('nowBriefSectionRevealAllowed')));
      expect(screen, isNot(contains('nowBriefSectionRevealAllowed')));
      expect(screen, isNot(contains('sectionIndex')));
      expect(reveal, contains('exactly-two-card constraint'));
      // Entrance delay applies to any first-viewport
      // card section, not only indices 0-1.
      expect(nowBriefEntranceDelayMs(2), 1500);
      expect(nowBriefEntranceDelayMs(5), 1500);
      expect(nowBriefEntranceDelayMs(8), 1500);
    });

    test('native destination clears only after Dart receipt', () {
      final String activity = read(
        'android/app/src/main/kotlin/com/appsfolder/livebridge/'
        'MainActivity.kt',
      );
      expect(activity, contains('object : MethodChannel.Result'));
      expect(
        activity,
        contains('if (pendingDestination == destination)'),
      );
    });
  });

  group('entry title subtitle sequence (F88)', () {
    test('title, subtitle, then first-viewport sections', () {
      // APK REA: Title USAGE_TITLE delay 0,
      // Subtitle ANIMATION_START_DELAY 500ms. F90
      // device correction: cards only after Title +
      // Subtitle have appeared, then cards at
      // 1500ms (F94), no cap.
      expect(nowBriefEntranceDelayMs(0), 0);
      expect(nowBriefEntranceDelayMs(1), 500);
      expect(nowBriefTitleGradientArgb, <int>[
        0xFFFFE653,
        0xFFFEC088,
        0xFFBDFAA5,
        0xFF88E6E3,
        0xFF3E85FB,
        0xFFFFE653,
      ]);
      expect(nowBriefTitleFlowMs, 1020);
      expect(nowBriefTitleFadeMs, 1050);
      // Cường F94 device tuning: F93's 2000ms
      // card slot was too late. Subtitle starts
      // at 500ms, completes at 1000ms; cards
      // start at about 1500ms.
      expect(nowBriefCardEntranceDelayMs, 1500);
      expect(nowBriefCardEntranceDelayMs - 1000, 500);
      expect(nowBriefEntranceWindowMs, 2100);
      expect(nowBriefEntranceDelayMs(2), 1500);
      expect(nowBriefEntranceDelayMs(3), 1500);
      final String screen = File(
        'lib/screens/redesign/now_brief_screen.dart',
      ).readAsStringSync();
      expect(screen, contains("id: 'header-title'"));
      expect(screen, contains("id: 'header-subtitle'"));
      expect(screen, contains('_NowBriefTitleMotion'));
      expect(
        screen.indexOf("id: 'header-title'"),
        lessThan(screen.indexOf("id: 'header-subtitle'")),
      );
      // F90: fresh route starts with Title gradient
      // armed; already-revealed rebuilds settle at
      // full opacity from the first frame.
      expect(screen, contains('bool _titleGradientArmed = true;'));
      expect(screen, contains('widget.alreadyRevealed ||'));
      expect(screen, contains('_visibleNotified'));
    });

    test('F97 gradient window moves, then fades smoothly', () {
      // Flow phase: shift travels -1 -> 1 while the
      // colours are still full gradient (fadeT 0).
      final start = nowBriefTitleMotionPhase(0);
      final flowMid = nowBriefTitleMotionPhase(
        nowBriefTitleFlowMs / 2 / nowBriefTitleMotionMs,
      );
      final flowEnd = nowBriefTitleMotionPhase(
        nowBriefTitleFlowMs / nowBriefTitleMotionMs,
      );
      expect(start.shift, -1);
      expect(flowMid.shift, closeTo(0, 0.001));
      expect(flowEnd.shift, 1);
      expect(start.fadeT, 0);
      expect(flowMid.fadeT, 0);
      expect(flowEnd.fadeT, 0);
      // Fade phase: window holds, colours ease to
      // settled through intermediate values, never
      // jumping straight to the target.
      final fadeMid = nowBriefTitleMotionPhase(
        (nowBriefTitleFlowMs + nowBriefTitleFadeMs / 2) /
            nowBriefTitleMotionMs,
      );
      final end = nowBriefTitleMotionPhase(1);
      expect(fadeMid.shift, 1);
      expect(fadeMid.fadeT, closeTo(0.5, 0.001));
      expect(end.fadeT, 1);
      // Every sampled step moves shift or fade.
      double previousShift = -2;
      double previousFade = -1;
      for (int i = 0; i <= 20; i++) {
        final phase = nowBriefTitleMotionPhase(i / 20);
        expect(
          phase.shift > previousShift ||
              phase.fadeT > previousFade,
          isTrue,
        );
        previousShift = phase.shift;
        previousFade = phase.fadeT;
      }
    });

    test('F97 stall only counts resumed with tickers on', () {
      // Muted/inactive time must never trigger a
      // takeover or snap (the F96 static-then-white
      // defect); only a dead ticker while visible
      // counts as stalled.
      expect(
        nowBriefTitleTickerStalled(
          sinceProgressMs: 5000,
          resumed: false,
          tickerEnabled: true,
        ),
        isFalse,
      );
      expect(
        nowBriefTitleTickerStalled(
          sinceProgressMs: 5000,
          resumed: true,
          tickerEnabled: false,
        ),
        isFalse,
      );
      expect(
        nowBriefTitleTickerStalled(
          sinceProgressMs: nowBriefTitleStallMs - 1,
          resumed: true,
          tickerEnabled: true,
        ),
        isFalse,
      );
      expect(
        nowBriefTitleTickerStalled(
          sinceProgressMs: nowBriefTitleStallMs,
          resumed: true,
          tickerEnabled: true,
        ),
        isTrue,
      );
      // Manual drive advances in small steps and
      // clamps at the exact settled end.
      final double stepped = nowBriefTitleManualValue(
        value: 0,
        elapsedMs: 16,
      );
      expect(stepped, greaterThan(0));
      expect(stepped, lessThan(0.01));
      expect(
        nowBriefTitleManualValue(value: 0.999, elapsedMs: 16),
        1,
      );
    });
  });

  group('entrance replay absence gate (F88)', () {
    final DateTime now = DateTime(2026, 12, 30, 17, 0);
    test('never hidden never replays', () {
      expect(
        nowBriefShouldReplayEntrance(
          hiddenSince: null,
          now: now,
        ),
        isFalse,
      );
    });
    test('short exit does not replay', () {
      expect(
        nowBriefShouldReplayEntrance(
          hiddenSince: now.subtract(
            const Duration(seconds: 30),
          ),
          now: now,
        ),
        isFalse,
      );
      expect(
        nowBriefShouldReplayEntrance(
          hiddenSince: now.subtract(
            const Duration(minutes: 1, seconds: 59),
          ),
          now: now,
        ),
        isFalse,
      );
    });
    test('long absence replays at the threshold', () {
      expect(
        nowBriefShouldReplayEntrance(
          hiddenSince: now.subtract(
            nowBriefEntranceReplayAfter,
          ),
          now: now,
        ),
        isTrue,
      );
      expect(
        nowBriefShouldReplayEntrance(
          hiddenSince: now.subtract(
            const Duration(hours: 1),
          ),
          now: now,
        ),
        isTrue,
      );
    });
  });

  // F92 regression (Cường, severe/repeated):
  // Title/Subtitle still had NO appearance effect on
  // F91. Root causes in the actual code path:
  // (1) F91 process-wide cooldown settled a fresh
  // route opened seconds after fully closing Brief,
  // contradicting his fully-closed replay rule;
  // (2) header widget cache returned a bare Column
  // on cache hit vs AnimatedSwitcher>KeyedSubtree>
  // Column on miss, recreating Title/Subtitle reveal
  // State on the first data-merge rebuild and
  // settling a Subtitle still waiting out its 500ms
  // delay. These tests fail on F91: freshRoute did
  // not exist, quick reopen settled, cache was bare.
  group('fresh route always animates (F92)', () {
    final DateTime now = DateTime(2026, 12, 30, 18, 24);
    test('fully closed then reopened seconds later animates', () {
      expect(
        nowBriefEntranceMode(
          freshRoute: true,
          hiddenSince: now.subtract(
            const Duration(seconds: 5),
          ),
          now: now,
        ),
        NowBriefEntranceMode.animate,
      );
      expect(
        nowBriefEntranceMode(
          freshRoute: true,
          hiddenSince: null,
          now: now,
        ),
        NowBriefEntranceMode.animate,
      );
    });
    test('retained short settles, long absence replays', () {
      expect(
        nowBriefEntranceMode(
          freshRoute: false,
          hiddenSince: now.subtract(
            const Duration(seconds: 30),
          ),
          now: now,
        ),
        NowBriefEntranceMode.settled,
      );
      expect(
        nowBriefEntranceMode(
          freshRoute: false,
          hiddenSince: null,
          now: now,
        ),
        NowBriefEntranceMode.settled,
      );
      expect(
        nowBriefEntranceMode(
          freshRoute: false,
          hiddenSince: now.subtract(
            nowBriefEntranceReplayAfter,
          ),
          now: now,
        ),
        NowBriefEntranceMode.animate,
      );
    });
    test('no process-wide cooldown or bare header cache', () {
      final String screen = File(
        'lib/screens/redesign/now_brief_screen.dart',
      ).readAsStringSync();
      expect(
        screen,
        isNot(
          contains('static DateTime? _lastEntrancePlayedAt'),
        ),
      );
      expect(
        screen,
        isNot(
          contains('static DateTime? _lastBriefHiddenAt'),
        ),
      );
      expect(screen, contains('freshRoute: false'));
      expect(screen, contains('built = cached.widget;'));
      expect(screen, contains('_settleEntranceSignal.value++'));
      expect(
        screen,
        contains('routeAnimation.addStatusListener'),
      );
      expect(screen, contains('_armEntranceSettledExpiry()'));
      expect(screen, contains('one stable structure'));
    });
  });

  // F92: every section intersecting the screen in
  // the current layout gets the effect — heading,
  // advice/insight and card content as one unit.
  group('section viewport geometry (F92)', () {
    bool hit({
      double left = 16,
      double top = 100,
      double right = 344,
      double bottom = 300,
      double w = 360,
      double h = 800,
    }) => nowBriefSectionIntersectsViewport(
      left: left,
      top: top,
      right: right,
      bottom: bottom,
      viewportWidth: w,
      viewportHeight: h,
    );
    test('visible and bottom-peeking sections count', () {
      expect(hit(), isTrue);
      // Peeking 8px into an 800px portrait viewport:
      // the old 92% line left this blank.
      expect(hit(top: 792, bottom: 980), isTrue);
      // Landscape: short viewport, same rule.
      expect(
        hit(top: 352, bottom: 540, w: 800, h: 360),
        isTrue,
      );
      // Cover screen: small viewport, same rule.
      expect(
        hit(top: 330, bottom: 520, w: 340, h: 340),
        isTrue,
      );
    });
    test('wholly outside sections stay armed', () {
      expect(hit(top: 800, bottom: 990), isFalse);
      expect(hit(top: -220, bottom: 0), isFalse);
      expect(hit(left: 360, right: 700), isFalse);
      expect(hit(left: -340, right: 0), isFalse);
    });
    // F93 regression (Cường screenshot 30/12/2026
    // 18:38): 'Đây là tổng kết sức khỏe của bạn.'
    // inside the frame at the bottom edge, card
    // below the fold, no appearance effect. Causes:
    // late-built visible sections waited a fresh
    // full stagger, sections were marked revealed
    // at check time (dispose/rebuild during the
    // delay settled them unseen), and layout changes
    // with no scroll event never rechecked geometry.
    test('screenshot bottom-edge heading geometry', () {
      // 1080x2400 screenshot, heading ~2285..2370px;
      // logical ~411x914, heading top ~870, section
      // bottom far below the fold.
      expect(
        hit(
          left: 16,
          top: 870,
          right: 395,
          bottom: 1000,
          w: 411,
          h: 914,
        ),
        isTrue,
      );
      // One visible pixel row still counts, every
      // interface/layout.
      expect(hit(top: 913, bottom: 1000, w: 411, h: 914), isTrue);
      expect(hit(top: 359, bottom: 700, w: 800, h: 360), isTrue);
      expect(hit(top: 339, bottom: 700, w: 340, h: 340), isTrue);
      expect(hit(top: 914, bottom: 1000, w: 411, h: 914), isFalse);
    });
    test('late-built visible section animates now', () {
      // Built after the entrance window (data merge /
      // cache extent): no fresh stagger, no settle.
      expect(
        nowBriefSectionRevealDelayMs(
          index: 4,
          firstCheck: true,
          entranceElapsedMs: 2100,
        ),
        0,
      );
      expect(
        nowBriefSectionRevealDelayMs(
          index: 4,
          firstCheck: true,
          entranceElapsedMs: 1500,
        ),
        0,
      );
      // Built mid-window: only the slot remainder.
      expect(
        nowBriefSectionRevealDelayMs(
          index: 4,
          firstCheck: true,
          entranceElapsedMs: 600,
        ),
        900,
      );
      // On-time entrance keeps the sequence.
      expect(
        nowBriefSectionRevealDelayMs(
          index: 0,
          firstCheck: true,
          entranceElapsedMs: 0,
        ),
        0,
      );
      expect(
        nowBriefSectionRevealDelayMs(
          index: 1,
          firstCheck: true,
          entranceElapsedMs: 0,
        ),
        500,
      );
      expect(
        nowBriefSectionRevealDelayMs(
          index: 2,
          firstCheck: true,
          entranceElapsedMs: null,
        ),
        1500,
      );
      // Entry coherence (18:40 frame): a lower
      // section rebuilt mid-entrance waits its slot
      // remainder, so it cannot settle/show before
      // Subtitle/weather/Energy above it; rebuilt
      // after the window it animates at once, by
      // which time the upper sequence has started.
      expect(
        nowBriefSectionRevealDelayMs(
          index: 4,
          firstCheck: true,
          entranceElapsedMs: 200,
        ),
        1300,
      );
      expect(
        nowBriefSectionRevealDelayMs(
          index: 4,
          firstCheck: true,
          entranceElapsedMs: 800,
        ),
        700,
      );
      // Scroll-reached sections start at once.
      expect(
        nowBriefSectionRevealDelayMs(
          index: 4,
          firstCheck: false,
          entranceElapsedMs: 0,
        ),
        0,
      );
    });
    test('first-frame coherence, no one-frame flash', () {
      // 18:40 recording frame: lower Health section
      // settled while upper sequence invisible.
      // Before its slot, no settle shortcut applies.
      expect(
        nowBriefEntranceSlotPending(
          index: 4,
          entranceElapsedMs: 0,
        ),
        isTrue,
      );
      expect(
        nowBriefEntranceSlotPending(
          index: 4,
          entranceElapsedMs: 1499,
        ),
        isTrue,
      );
      expect(
        nowBriefEntranceSlotPending(
          index: 4,
          entranceElapsedMs: 1500,
        ),
        isFalse,
      );
      expect(
        nowBriefEntranceSlotPending(
          index: 1,
          entranceElapsedMs: 499,
        ),
        isTrue,
      );
      expect(
        nowBriefEntranceSlotPending(
          index: 0,
          entranceElapsedMs: 0,
        ),
        isFalse,
      );
      expect(
        nowBriefEntranceSlotPending(
          index: 4,
          entranceElapsedMs: null,
        ),
        isFalse,
      );
      final String screen = File(
        'lib/screens/redesign/now_brief_screen.dart',
      ).readAsStringSync();
      expect(
        screen,
        contains('nowBriefEntranceSlotPending('),
      );
      expect(screen, contains('first-frame coherence'));
    });
    test('marking and layout recheck paths (F93)', () {
      final String screen = File(
        'lib/screens/redesign/now_brief_screen.dart',
      ).readAsStringSync();
      // Marked only at animation start / visible
      // settle, never at check time.
      expect(screen, contains('void _markRevealed()'));
      expect(
        screen,
        contains('do NOT mark revealed yet'),
      );
      expect(
        screen,
        isNot(
          contains(
            '_position?.removeListener(_checkVisible);\n'
            '    widget.onRevealStarted?.call();',
          ),
        ),
      );
      // Layout/data-merge/font/fold recheck + anchored
      // stagger, all interfaces.
      expect(
        screen,
        contains(
          'NotificationListener<ScrollMetricsNotification>',
        ),
      );
      expect(screen, contains('_revealLayoutSignal'));
      expect(screen, contains('_entryGateOpenedAt'));
      expect(
        screen,
        contains('nowBriefSectionRevealDelayMs('),
      );
      expect(screen, contains('void didChangeDependencies()'));
    });
    test('one reveal unit per section, no double anim', () {
      final String screen = File(
        'lib/screens/redesign/now_brief_screen.dart',
      ).readAsStringSync();
      expect(
        screen,
        contains('ONE reveal unit per section'),
      );
      expect(
        screen,
        isNot(contains("revealId: 'energy-intro'")),
      );
      expect(
        screen,
        isNot(contains("revealId: 'device-intro'")),
      );
      expect(
        screen,
        isNot(contains("revealId: 'alarm-intro'")),
      );
      expect(
        screen,
        contains('nowBriefSectionIntersectsViewport('),
      );
      expect(
        screen,
        isNot(contains('viewportHeight * 0.92')),
      );
    });
  });
}
