import 'package:flutter/foundation.dart' show ValueListenable;
import 'package:flutter/material.dart';

/// F83: which narrative heading a keyword belongs to.
/// Kept as a type so call sites name their topic, but
/// REA of Smart Suggestions 7.3.31.4 proved the native
/// colour does not vary by topic or period: one
/// description highlight gradient for every heading.
enum NowBriefHeadingKind { energy, devices, wellbeing, alarm, health }

/// F83 keyword gradient, REA-proven native tokens
/// `description_text_highlight_color_start/end`:
/// light #3E85FB -> #60B4FD, night #86C1C2 ->
/// #B4DABB. Blue in every period — the flat yellow
/// evening keyword and flat blue/teal day keyword in
/// F81 were clone inventions; native is this blue
/// gradient (dex MotionTextView textGradientColors).
/// [kind] is retained for call-site clarity and does
/// not change the stops.
List<Color> nowBriefHeadingGradientColors(
  NowBriefHeadingKind kind, {
  required bool dark,
}) {
  return dark
      ? const <Color>[Color(0xFF86C1C2), Color(0xFFB4DABB)]
      : const <Color>[Color(0xFF3E85FB), Color(0xFF60B4FD)];
}

/// F88 heading sweep, exact REA boundary.
///
/// Smart Suggestions 7.3.31.4 classes15.dex
/// `TextHighlightManager` first binds the description
/// as a MotionTextView in the plain settled colour
/// (`description_widget_text_color`: light #010102,
/// night #FCFCFF), then its highlight motion combines:
/// - a full-text LinearGradientShimmerShaderConfig
///   (reveal colour = settled colour; shimmer colours
///   #888888, #888888, #EDD452, #EAEA9D, transparent,
///   transparent; positions 0/.45/.5/.6/7/1; angle
///   -135; start -1; end .4; flow 300ms; fade 800ms);
/// - HighlightColorShaderParams for the keyword spans
///   (start delay field 1800ms, per-unit increment
///   200ms, shader fields 1000ms + 600ms) whose settled
///   keyword colours are the blue pair above.
/// Which of those fields the shipped animate() path
/// actually reaches is not proven from the APK (the
/// startHighlightMotion body exists but its caller was
/// not recovered), and Cường's video shows the keyword
/// colouring shortly after the plain line appears, so
/// the clone maps the proven 300ms flow + 800ms fade
/// onto the reveal trigger: plain first, then the
/// sweep colours the keyword left-to-right. That
/// mapping is inferred, not claimed as native timing.
/// F90: plain hold is 800ms from the reveal trigger:
/// the section fade itself takes 500ms, so the plain
/// line is fully visible for ~300ms before the sweep
/// starts. At the old 300ms the sweep ran underneath
/// the fade-in and was effectively invisible on device.
const int nowBriefHeadingSweepPlainMs = 800;
const int nowBriefHeadingSweepMs = 800;
const Color nowBriefHeadingShimmerColor = Color(0xFFEDD452);

/// Overall sweep progress at [elapsedMs] since the
/// reveal trigger: plain through the plain hold,
/// then 0 -> 1 across the sweep window.
double nowBriefHeadingSweepProgress(double elapsedMs) =>
    ((elapsedMs - nowBriefHeadingSweepPlainMs) / nowBriefHeadingSweepMs).clamp(
      0.0,
      1.0,
    );

/// Sweep boundary stops at [elapsedMs] since the
/// reveal trigger: plain through the plain hold,
/// then gradient behind the moving boundary and
/// plain ahead of it through the sweep window.
List<double> nowBriefHeadingSweepStops(double elapsedMs) {
  final double sweep = nowBriefHeadingSweepProgress(elapsedMs);
  return <double>[
    0,
    sweep,
    (sweep + 0.04).clamp(0.0, 1.0),
    (sweep + 0.08).clamp(0.0, 1.0),
    1,
  ];
}

/// F93: progress of one laid-out text line in the
/// heading sweep. The sweep follows reading order
/// line by line: line 1 sweeps first, only then does
/// it drop to line 2 (and so on), instead of one
/// horizontal shader crossing every line at the same
/// x at once. Each line's share of the sweep window
/// is weighted by its laid-out text width, so the
/// boundary travels at a constant speed across lines
/// of different lengths; a short last line finishes
/// proportionally sooner once reached.
double nowBriefHeadingLineProgress({
  required double elapsedMs,
  required List<double> lineWidths,
  required int lineIndex,
}) {
  if (lineWidths.isEmpty || lineIndex < 0 || lineIndex >= lineWidths.length) {
    return 0;
  }
  final double total = lineWidths.fold<double>(
    0,
    (double sum, double width) => sum + (width > 0 ? width : 0),
  );
  final double progress = nowBriefHeadingSweepProgress(elapsedMs);
  if (total <= 0) {
    // Degenerate layout (no measurable width): fall
    // back to equal shares per line, still sequential.
    return (progress * lineWidths.length - lineIndex).clamp(0.0, 1.0);
  }
  double before = 0;
  for (int i = 0; i < lineIndex; i++) {
    before += lineWidths[i] > 0 ? lineWidths[i] : 0;
  }
  final double width = lineWidths[lineIndex] > 0 ? lineWidths[lineIndex] : 0;
  if (width <= 0) return progress * total >= before ? 1 : 0;
  return ((progress * total - before) / width).clamp(0.0, 1.0);
}

/// How a heading inside a reveal should colour its
/// keyword: [pending] while the section is still
/// below the fold / held by the entry gate, [animate]
/// when its reveal actually starts on a qualifying
/// entry or downward scroll, [settled] when it must
/// show the final gradient with no sweep (short
/// return, upward scroll, pass complete, reduced
/// motion, or no reveal scope at all).
enum NowBriefHeadingSweep { pending, animate, settled }

/// Carries the reveal trigger to narrative headings
/// inside a card section, so the sweep starts when
/// the section becomes visible — not when the lazy
/// sliver happens to build it below the fold.
class NowBriefHeadingSweepScope extends InheritedWidget {
  const NowBriefHeadingSweepScope({
    super.key,
    required this.sweep,
    required super.child,
  });

  final ValueListenable<NowBriefHeadingSweep> sweep;

  static ValueListenable<NowBriefHeadingSweep>? maybeOf(BuildContext context) =>
      context
          .dependOnInheritedWidgetOfExactType<NowBriefHeadingSweepScope>()
          ?.sweep;

  @override
  bool updateShouldNotify(NowBriefHeadingSweepScope oldWidget) =>
      sweep != oldWidget.sweep;
}

/// Narrative heading: [prefix] and [suffix] keep the
/// plain heading colour. [topic] first appears in
/// that same plain settled colour, then a sweep
/// passes and colours it with the gradient shader,
/// measured from the topic's own laid-out boxes so
/// the full sweep lands on the keyword wherever it
/// sits and however it wraps.
class NowBriefGradientHeading extends StatefulWidget {
  const NowBriefGradientHeading({
    super.key,
    required this.prefix,
    required this.topic,
    required this.suffix,
    required this.style,
    required this.kind,
    required this.dark,
  });

  final String prefix;
  final String topic;
  final String suffix;
  final TextStyle style;
  final NowBriefHeadingKind kind;
  final bool dark;

  @override
  State<NowBriefGradientHeading> createState() =>
      _NowBriefGradientHeadingState();
}

class _NowBriefGradientHeadingState extends State<NowBriefGradientHeading>
    with SingleTickerProviderStateMixin {
  late final AnimationController _controller;
  ValueListenable<NowBriefHeadingSweep>? _sweep;
  bool _sweepStarted = false;

  @override
  void initState() {
    super.initState();
    _controller = AnimationController(
      vsync: this,
      duration: const Duration(
        milliseconds: nowBriefHeadingSweepPlainMs + nowBriefHeadingSweepMs,
      ),
    );
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final ValueListenable<NowBriefHeadingSweep>? sweep =
        NowBriefHeadingSweepScope.maybeOf(context);
    if (sweep != _sweep) {
      _sweep?.removeListener(_onSweepChanged);
      _sweep = sweep;
      _sweep?.addListener(_onSweepChanged);
    }
    _onSweepChanged();
  }

  void _onSweepChanged() {
    if (!mounted) return;
    // F91: a settled scope completes even a sweep
    // already in flight (Brief hid mid-sweep or
    // returned inside the entrance cooldown); the
    // old early return left the heading frozen
    // mid-sweep beside settled Title/Subtitle/cards.
    if (_sweep?.value == NowBriefHeadingSweep.settled) {
      _sweepStarted = true;
      if (_controller.value != 1) _controller.value = 1;
      return;
    }
    if (_sweepStarted) return;
    final bool reduceMotion =
        MediaQuery.maybeOf(context)?.disableAnimations ?? false;
    switch (_sweep?.value) {
      case null:
      case NowBriefHeadingSweep.settled:
        _sweepStarted = true;
        _controller.value = 1;
      case NowBriefHeadingSweep.animate:
        _sweepStarted = true;
        if (reduceMotion) {
          _controller.value = 1;
        } else {
          _controller.forward(from: 0);
        }
      case NowBriefHeadingSweep.pending:
        // Below the fold / entry gate still closed:
        // stay plain until the reveal trigger fires.
        _controller.value = 0;
    }
  }

  @override
  void dispose() {
    _sweep?.removeListener(_onSweepChanged);
    _controller.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final List<Color> colors = nowBriefHeadingGradientColors(
      widget.kind,
      dark: widget.dark,
    );
    final Color plain =
        widget.style.color ??
        (widget.dark ? const Color(0xFFFCFCFF) : const Color(0xFF010102));
    final TextDirection direction = Directionality.of(context);
    final TextScaler textScaler = MediaQuery.textScalerOf(context);
    final Locale? locale = Localizations.maybeLocaleOf(context);
    return LayoutBuilder(
      builder: (BuildContext context, BoxConstraints constraints) {
        // F93: lay the sentence out exactly as the
        // RichText below will (same style, scaler,
        // direction, locale, width) and split it at
        // the real line breaks. The sweep then runs
        // line by line in reading order — line 1,
        // then down to line 2 — on every layout,
        // language and font scale, instead of one
        // horizontal shader crossing all lines at
        // the same x simultaneously (F90). Splitting
        // spans at line breaks does not change the
        // laid-out text: same characters, same style.
        final String fullText = widget.prefix + widget.topic + widget.suffix;
        final int topicStart = widget.prefix.length;
        final int topicEnd = topicStart + widget.topic.length;
        final TextPainter painter =
            TextPainter(
              text: TextSpan(style: widget.style, text: fullText),
              textDirection: direction,
              textScaler: textScaler,
              locale: locale,
            )..layout(
              maxWidth: constraints.maxWidth.isFinite
                  ? constraints.maxWidth
                  : double.infinity,
            );
        final List<LineMetrics> metrics = painter.computeLineMetrics();
        final List<double> lineWidths = metrics.isEmpty
            ? <double>[painter.width]
            : <double>[for (final LineMetrics m in metrics) m.width];
        final List<double> lineLefts = metrics.isEmpty
            ? const <double>[0]
            : <double>[for (final LineMetrics m in metrics) m.left];
        // Line-start offsets from caret positions at
        // rune boundaries: the first offset whose
        // caret drops to a new y starts a new line.
        final List<int> lineStarts = <int>[0];
        double? currentY;
        int offset = 0;
        for (final int rune in fullText.runes) {
          if (offset > 0) {
            final double y = painter
                .getOffsetForCaret(TextPosition(offset: offset), Rect.zero)
                .dy;
            if (currentY == null) {
              currentY = y;
            } else if ((y - currentY).abs() > 0.5) {
              lineStarts.add(offset);
              currentY = y;
            }
          }
          offset += String.fromCharCode(rune).length;
        }
        final List<_HeadingSegment> segments = <_HeadingSegment>[];
        for (int line = 0; line < lineStarts.length; line++) {
          final int lineStart = lineStarts[line];
          final int lineEnd = line + 1 < lineStarts.length
              ? lineStarts[line + 1]
              : fullText.length;
          final int lineIndex = line < lineWidths.length
              ? line
              : lineWidths.length - 1;
          // Intersect this line with prefix/topic/
          // suffix so a keyword split across lines
          // becomes one segment per line, each
          // colouring only when the sweep reaches it.
          final List<(int, int, bool)> ranges = <(int, int, bool)>[
            (0, topicStart, false),
            (topicStart, topicEnd, true),
            (topicEnd, fullText.length, false),
          ];
          for (final (int rangeStart, int rangeEnd, bool isTopic) in ranges) {
            final int start = rangeStart > lineStart ? rangeStart : lineStart;
            final int end = rangeEnd < lineEnd ? rangeEnd : lineEnd;
            if (end <= start) continue;
            Rect? rect;
            for (final TextBox box in painter.getBoxesForSelection(
              TextSelection(baseOffset: start, extentOffset: end),
            )) {
              final Rect boxRect = box.toRect();
              rect = rect == null ? boxRect : rect.expandToInclude(boxRect);
            }
            segments.add(
              _HeadingSegment(
                text: fullText.substring(start, end),
                start: start,
                end: end,
                lineIndex: lineIndex,
                isTopic: isTopic,
                rect: rect ?? Rect.zero,
              ),
            );
          }
        }
        painter.dispose();
        if (segments.isEmpty) {
          segments.add(
            _HeadingSegment(
              text: fullText,
              start: 0,
              end: fullText.length,
              lineIndex: 0,
              isTopic: false,
              rect: Rect.zero,
            ),
          );
        }
        return AnimatedBuilder(
          animation: _controller,
          builder: (BuildContext context, Widget? child) {
            final double elapsedMs =
                _controller.value *
                (nowBriefHeadingSweepPlainMs + nowBriefHeadingSweepMs);
            Paint segmentPaint(_HeadingSegment segment) {
              final Paint paint = Paint();
              final double lineProgress = nowBriefHeadingLineProgress(
                elapsedMs: elapsedMs,
                lineWidths: lineWidths,
                lineIndex: segment.lineIndex,
              );
              final double lineWidth = lineWidths[segment.lineIndex];
              final double lineLeft = lineLefts[segment.lineIndex];
              // Boundary x on this line, in reading
              // direction; lines the sweep has not
              // reached yet keep progress 0, so their
              // keyword stays plain with no shimmer
              // pixel leaking ahead of the sweep.
              final double boundaryX = direction == TextDirection.rtl
                  ? lineLeft + (1 - lineProgress) * lineWidth
                  : lineLeft + lineProgress * lineWidth;
              final Rect rect = segment.rect;
              final double fraction;
              if (lineProgress >= 1) {
                // Line fully swept. (Segment rects can
                // include trailing-space width beyond
                // the line metric width, so deriving
                // this from the rect alone would leave
                // a settled line stuck mid-shimmer.)
                fraction = 1;
              } else if (lineProgress <= 0) {
                fraction = 0;
              } else if (rect.width <= 0) {
                fraction = lineProgress >= 1 ? 1 : 0;
              } else if (direction == TextDirection.rtl) {
                fraction = ((rect.right - boundaryX) / rect.width).clamp(
                  0.0,
                  1.0,
                );
              } else {
                fraction = ((boundaryX - rect.left) / rect.width).clamp(
                  0.0,
                  1.0,
                );
              }
              // Plain phase and not-yet-reached text:
              // fully plain, no shader at all.
              if (elapsedMs <= nowBriefHeadingSweepPlainMs || fraction <= 0) {
                paint.color = plain;
                return paint;
              }
              final Rect shaderRect = rect.width > 0
                  ? rect
                  : Rect.fromLTWH(rect.left, rect.top, 1, rect.height);
              final Alignment begin = direction == TextDirection.rtl
                  ? Alignment.centerRight
                  : Alignment.centerLeft;
              final Alignment end = direction == TextDirection.rtl
                  ? Alignment.centerLeft
                  : Alignment.centerRight;
              // Keyword gradient sampled by this
              // segment's share of the whole keyword,
              // so a keyword split across lines keeps
              // one continuous gradient in reading
              // order instead of restarting per line.
              Color topicColorAt(double segmentFraction) {
                if (widget.topic.isEmpty) return colors[0];
                final double topicFraction =
                    ((segment.start - topicStart) +
                        (segment.end - segment.start) * segmentFraction) /
                    widget.topic.length;
                return Color.lerp(
                  colors[0],
                  colors[1],
                  topicFraction.clamp(0.0, 1.0),
                )!;
              }

              if (fraction >= 1) {
                // Sweep has passed this segment:
                // settled keyword gradient, plain else.
                if (!segment.isTopic) {
                  paint.color = plain;
                  return paint;
                }
                paint.shader = LinearGradient(
                  begin: begin,
                  end: end,
                  colors: <Color>[topicColorAt(0), topicColorAt(1)],
                ).createShader(shaderRect);
                return paint;
              }
              // Boundary inside this segment: gradient
              // (or plain) behind it, the proven
              // shimmer band on it, plain ahead of it.
              final double bandPx = (lineWidth * 0.04).clamp(8.0, 24.0);
              final double band = rect.width > 0
                  ? (bandPx / rect.width).clamp(0.02, 0.45)
                  : 0.04;
              paint.shader = LinearGradient(
                begin: begin,
                end: end,
                colors: <Color>[
                  segment.isTopic ? topicColorAt(0) : plain,
                  segment.isTopic ? topicColorAt(fraction) : plain,
                  nowBriefHeadingShimmerColor,
                  plain,
                  plain,
                ],
                stops: <double>[
                  0,
                  (fraction - band).clamp(0.0, 1.0),
                  fraction,
                  (fraction + band).clamp(0.0, 1.0),
                  1,
                ],
              ).createShader(shaderRect);
              return paint;
            }

            return RichText(
              textDirection: direction,
              textScaler: textScaler,
              locale: locale,
              text: TextSpan(
                style: widget.style,
                children: <TextSpan>[
                  for (final _HeadingSegment segment in segments)
                    TextSpan(
                      text: segment.text,
                      style: TextStyle(foreground: segmentPaint(segment)),
                    ),
                ],
              ),
            );
          },
        );
      },
    );
  }
}

/// One line-local piece of a narrative heading: the
/// intersection of one laid-out line with the
/// prefix, keyword or suffix. The sweep colours
/// segments in line order, so a keyword wrapping
/// onto line 2 only gradients when the sweep drops
/// to that line.
class _HeadingSegment {
  const _HeadingSegment({
    required this.text,
    required this.start,
    required this.end,
    required this.lineIndex,
    required this.isTopic,
    required this.rect,
  });

  final String text;
  final int start;
  final int end;
  final int lineIndex;
  final bool isTopic;
  final Rect rect;
}
