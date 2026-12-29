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
