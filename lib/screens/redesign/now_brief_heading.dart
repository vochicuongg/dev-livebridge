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
const int nowBriefHeadingSweepPlainMs = 300;
const int nowBriefHeadingSweepMs = 800;
const Color nowBriefHeadingShimmerColor = Color(0xFFEDD452);

/// Sweep boundary stops at [elapsedMs] since the
/// reveal trigger: plain through the 300ms flow,
/// then gradient behind the moving boundary and
/// plain ahead of it through the 800ms fade.
List<double> nowBriefHeadingSweepStops(double elapsedMs) {
  final double sweep =
      ((elapsedMs - nowBriefHeadingSweepPlainMs) / nowBriefHeadingSweepMs)
          .clamp(0.0, 1.0);
  return <double>[
    0,
    sweep,
    (sweep + 0.04).clamp(0.0, 1.0),
    (sweep + 0.08).clamp(0.0, 1.0),
    1,
  ];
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
    if (!mounted || _sweepStarted) return;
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
    return LayoutBuilder(
      builder: (BuildContext context, BoxConstraints constraints) {
        final TextSpan plainSpan = TextSpan(
          style: widget.style,
          children: <TextSpan>[
            TextSpan(text: widget.prefix),
            TextSpan(text: widget.topic),
            TextSpan(text: widget.suffix),
          ],
        );
        final TextPainter painter = TextPainter(
          text: plainSpan,
          textDirection: Directionality.of(context),
          textScaler: MediaQuery.textScalerOf(context),
        )..layout(maxWidth: constraints.maxWidth);
        Rect? topicRect;
        for (final TextBox box in painter.getBoxesForSelection(
          TextSelection(
            baseOffset: widget.prefix.length,
            extentOffset: widget.prefix.length + widget.topic.length,
          ),
        )) {
          final Rect rect = box.toRect();
          topicRect = topicRect == null
              ? rect
              : topicRect.expandToInclude(rect);
        }
        painter.dispose();
        final Rect shaderRect =
            topicRect ??
            Rect.fromLTWH(
              0,
              0,
              constraints.maxWidth,
              widget.style.fontSize ?? 21,
            );
        return AnimatedBuilder(
          animation: _controller,
          builder: (BuildContext context, Widget? child) {
            // Plain settled colour for the proven 300ms
            // flow, then the 800ms sweep boundary moves
            // left-to-right: gradient behind it, a thin
            // shimmer band on it, plain ahead of it.
            final double elapsedMs =
                _controller.value *
                (nowBriefHeadingSweepPlainMs + nowBriefHeadingSweepMs);
            final List<double> stops = nowBriefHeadingSweepStops(elapsedMs);
            // Plain phase is fully plain: no gradient or
            // shimmer pixel on the keyword before the
            // sweep boundary starts moving.
            final Paint foreground = Paint();
            if (elapsedMs <= nowBriefHeadingSweepPlainMs) {
              foreground.color = plain;
            } else {
              foreground.shader = LinearGradient(
                begin: Alignment.centerLeft,
                end: Alignment.centerRight,
                colors: <Color>[
                  colors[0],
                  colors[1],
                  nowBriefHeadingShimmerColor,
                  plain,
                  plain,
                ],
                stops: stops,
              ).createShader(shaderRect);
            }
            return RichText(
              text: TextSpan(
                style: widget.style,
                children: <TextSpan>[
                  TextSpan(text: widget.prefix),
                  TextSpan(
                    text: widget.topic,
                    style: TextStyle(foreground: foreground),
                  ),
                  TextSpan(text: widget.suffix),
                ],
              ),
            );
          },
        );
      },
    );
  }
}
