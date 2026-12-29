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
}
