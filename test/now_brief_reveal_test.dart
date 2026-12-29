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

    test('exactly first two sections reveal on entry (F86)', () {
      bool allowed(int section, {double pixels = 0}) =>
          nowBriefSectionRevealAllowed(
            sectionIndex: section,
            pixels: pixels,
            maxScrollExtent: 1200,
            alreadyRevealed: false,
            passComplete: false,
          );
      // Weather + first movable card on entry; the
      // third section waits for a scroll even if its
      // top fits the first screenful.
      expect(allowed(0), isTrue);
      expect(allowed(1), isTrue);
      expect(allowed(2), isFalse);
      expect(allowed(8), isFalse);
      expect(allowed(2, pixels: 40), isTrue);
      // Unscrollable page releases so nothing is
      // unreachable; revealed/pass-complete settle.
      expect(
        nowBriefSectionRevealAllowed(
          sectionIndex: 2,
          pixels: 0,
          maxScrollExtent: 0,
          alreadyRevealed: false,
          passComplete: false,
        ),
        isTrue,
      );
      // Wiring: card and its intro heading share the
      // section index, so they appear together.
      final String screen = read(
        'lib/screens/redesign/now_brief_screen.dart',
      );
      expect(screen, contains('sectionIndex: i,'));
      expect(screen, contains('sectionIndex: index,'));
      expect(screen, contains('nowBriefSectionRevealAllowed'));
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
}
