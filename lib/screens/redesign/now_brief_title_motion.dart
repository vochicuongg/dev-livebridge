import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/foundation.dart' show ValueListenable;
import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';

import 'now_brief_reveal.dart';

/// F88 Title gradient sweep, APK REA:
/// GreetingView.startTitleMotion (classes15.dex)
/// builds LinearGradientShimmerShaderConfig with
/// greeting_title_vi_gradient_color_1..5 + colour_1,
/// flow 1020ms and fade-out 1050ms, then
/// MotionTextView.startMotion(USAGE_TITLE). The
/// clone renders the same colours as a left-to-right
/// foreground-gradient sweep that fades into the settled
/// greeting_title_color (black Light / #FCFCFF
/// Dark). Exact native shader geometry (angle 95 in
/// the config call) and per-character USAGE_TITLE
/// preset internals are not fully proven, so the
/// sweep is near-horizontal. Starts only when the
/// entry gate opens; short re-entry keeps the same
/// keyed state and does not replay.
class NowBriefTitleMotion extends StatefulWidget {
  const NowBriefTitleMotion({
    super.key,
    required this.entryGate,
    required this.settleSignal,
    required this.play,
    required this.onStarted,
    required this.targetColor,
    required this.text,
    required this.style,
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
  final String text;

  /// Settled text style; its colour is the exact
  /// settled colour. While the gradient runs the
  /// same style is painted with a foreground
  /// gradient paint instead (F99).
  final TextStyle style;

  @override
  State<NowBriefTitleMotion> createState() => _NowBriefTitleMotionState();
}

class _NowBriefTitleMotionState extends State<NowBriefTitleMotion>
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
    final AppLifecycleState? lifecycle = WidgetsBinding.instance.lifecycleState;
    return lifecycle == null || lifecycle == AppLifecycleState.resumed;
  }

  bool get _canAnimate => _resumed && _tickerEnabled;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _controller = AnimationController(
      vsync: this,
      duration: const Duration(milliseconds: nowBriefTitleMotionMs),
    )..addListener(_onControllerProgress);
    widget.entryGate.addListener(_maybeStart);
    widget.settleSignal.addListener(_settleNow);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      _maybeStart();
    });
  }

  void _onControllerProgress() {
    if ((_controller.value - _lastProgressValue).abs() > 0.0001) {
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
    if (!_started || _manualDriving || _controller.value >= 1) {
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
      unawaited(_controller.forward(from: _controller.value));
    }
  }

  @override
  void didUpdateWidget(NowBriefTitleMotion oldWidget) {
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
        (MediaQuery.maybeOf(context)?.disableAnimations ?? false)) {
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
    _progressWatchdog = Timer.periodic(const Duration(milliseconds: 100), (_) {
      if (!mounted || !_started || _manualDriving || _controller.value >= 1) {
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
    });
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
    _manualDrive = Timer.periodic(const Duration(milliseconds: 16), (_) {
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
    });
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
    // the sec font ascent+descent, so glyph parts
    // (Vietnamese below-marks/descenders, stacked
    // tone marks above; en/ru descenders likewise)
    // paint outside the line box. Guard padding
    // gives them room; the render-object guard
    // subtracts the same padding from layout size
    // and offsets paint back, so native size,
    // baseline position and subtitle spacing are
    // unchanged in every period/language/font scale
    // (guard scales with the text scaler).
    //
    // F99 root cause of the F98 device report
    // (feet clipped only while the gradient ran,
    // normal once settled): the gradient was a
    // ShaderMask. Its maskRect did cover the guard
    // area, but the reveal Opacity ancestor is a
    // repaint boundary whose paintBounds are just
    // the Title layout size — RenderProxyBox
    // paintBounds do not union the guard child's
    // expanded bounds, and neither do the
    // Transform/Column ancestors between them.
    // The ShaderMask saveLayer therefore rasterised
    // only inside the layout box and cut every
    // glyph part in the guard area, exactly the
    // letter feet. Settled plain text has no
    // saveLayer, so it painted the feet fine.
    // Expanding the guard's own paintBounds (F96)
    // could never fix that: the boundary above it
    // never sees them.
    //
    // F99 removes the ShaderMask entirely. The
    // gradient is the text foreground paint, so
    // animating glyphs go through the exact same
    // paint path as settled plain text — no mask,
    // no saveLayer, nothing that can clip the
    // guard area in any frame. One stable widget
    // structure for settled and animating alike;
    // only the paint changes.
    final double guardScale =
        MediaQuery.maybeOf(context)?.textScaler.scale(1) ?? 1;
    final double guardTop = 6 * guardScale;
    final double guardBottom = 9 * guardScale;
    final TextDirection textDirection = Directionality.of(context);
    final TextScaler textScaler =
        MediaQuery.maybeOf(context)?.textScaler ?? TextScaler.noScaling;
    final Locale? locale = Localizations.maybeLocaleOf(context);
    // Effective style exactly as a Text widget would
    // resolve it, so layout metrics are unchanged.
    final TextStyle effectiveStyle = DefaultTextStyle.of(
      context,
    ).style.merge(widget.style);
    return AnimatedBuilder(
      animation: _controller,
      builder: (BuildContext context, Widget? child) {
        final double t = _controller.value.clamp(0.0, 1.0);
        List<Color>? gradientColors;
        double shift = 0;
        if (_started && t < 1) {
          // F97: one tested phase helper drives both
          // the moving gradient window (flow) and the
          // smooth colour fade to settled (fade), so
          // neither can stand still or jump.
          final ({double flowT, double fadeT, double shift}) phase =
              nowBriefTitleMotionPhase(t);
          gradientColors = <Color>[
            for (final int argb in nowBriefTitleGradientArgb)
              Color.lerp(Color(argb), widget.targetColor, phase.fadeT)!,
          ];
          shift = phase.shift;
        }
        return _TitleGlyphGuard(
          guardTop: guardTop,
          guardBottom: guardBottom,
          child: Padding(
            padding: EdgeInsets.only(top: guardTop, bottom: guardBottom),
            child: _TitleGradientText(
              text: widget.text,
              style: effectiveStyle,
              gradientColors: gradientColors,
              shift: shift,
              guardTop: guardTop,
              guardBottom: guardBottom,
              textDirection: textDirection,
              textScaler: textScaler,
              locale: locale,
            ),
          ),
        );
      },
    );
  }
}

/// F94: layout size excludes the glyph guard
/// padding around the Title text; paint is offset
/// back by the top guard so the text sits exactly
/// where the unguarded line box put it, while
/// descenders/diacritics paint into the guard area.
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
      _RenderTitleGlyphGuard(guardTop: guardTop, guardBottom: guardBottom);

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
        math.max(0, child.size.height - _guardTop - _guardBottom),
      ),
    );
  }

  /// Expanded paint bounds covering the guard
  /// area, so any ancestor that does consult child
  /// paint bounds sees the full glyph paint area
  /// while layout size/baseline stay unchanged.
  /// (F99: the reveal Opacity boundary above does
  /// not consult them, which is why the gradient
  /// must not rely on a ShaderMask saveLayer.)
  @override
  Rect get paintBounds =>
      Rect.fromLTRB(0, -_guardTop, size.width, size.height + _guardBottom);

  @override
  void paint(PaintingContext context, Offset offset) {
    final RenderBox? child = this.child;
    if (child == null) return;
    // F99: must go through context.paintChild, not
    // child.paint directly. Direct paint bypasses
    // _paintWithContext, so the subtree's
    // _needsPaint flag was never cleared after the
    // first paint and every later markNeedsPaint
    // (new gradient colours/shift each frame) was
    // swallowed before reaching the reveal Opacity
    // boundary — the gradient only repainted while
    // the reveal opacity/transform above happened
    // to dirty the boundary, then stood still.
    context.paintChild(child, offset - Offset(0, _guardTop));
  }

  @override
  void applyPaintTransform(RenderObject child, Matrix4 transform) {
    transform.multiply(Matrix4.translationValues(0, -_guardTop, 0));
  }

  @override
  bool hitTestChildren(BoxHitTestResult result, {required Offset position}) {
    return child?.hitTest(result, position: position + Offset(0, _guardTop)) ??
        false;
  }
}

/// F99: Title text painted directly, with the
/// gradient as the foreground paint while the
/// motion runs and the plain settled colour
/// otherwise. Same TextPainter metrics and paint
/// path in both states, so glyph parts outside
/// the tight line box (letter feet, below-marks,
/// stacked tone marks) paint identically in every
/// frame — there is no ShaderMask saveLayer left
/// to clip them to the layout box.
class _TitleGradientText extends LeafRenderObjectWidget {
  const _TitleGradientText({
    required this.text,
    required this.style,
    required this.gradientColors,
    required this.shift,
    required this.guardTop,
    required this.guardBottom,
    required this.textDirection,
    required this.textScaler,
    required this.locale,
  });

  final String text;

  /// Effective settled style (exact settled colour).
  final TextStyle style;

  /// Null when settled/not started: plain text.
  final List<Color>? gradientColors;
  final double shift;
  final double guardTop;
  final double guardBottom;
  final TextDirection textDirection;
  final TextScaler textScaler;
  final Locale? locale;

  @override
  RenderObject createRenderObject(BuildContext context) =>
      _RenderTitleGradientText(
        text: text,
        style: style,
        gradientColors: gradientColors,
        shift: shift,
        guardTop: guardTop,
        guardBottom: guardBottom,
        textDirection: textDirection,
        textScaler: textScaler,
        locale: locale,
      );

  @override
  void updateRenderObject(
    BuildContext context,
    _RenderTitleGradientText renderObject,
  ) {
    renderObject
      ..text = text
      ..style = style
      ..gradientColors = gradientColors
      ..shift = shift
      ..guardTop = guardTop
      ..guardBottom = guardBottom
      ..textDirection = textDirection
      ..textScaler = textScaler
      ..locale = locale;
  }
}

class _RenderTitleGradientText extends RenderBox {
  _RenderTitleGradientText({
    required String text,
    required TextStyle style,
    required List<Color>? gradientColors,
    required double shift,
    required double guardTop,
    required double guardBottom,
    required TextDirection textDirection,
    required TextScaler textScaler,
    required Locale? locale,
  }) : _text = text,
       _style = style,
       _gradientColors = gradientColors,
       _shift = shift,
       _guardTop = guardTop,
       _guardBottom = guardBottom,
       _textDirection = textDirection,
       _textScaler = textScaler,
       _locale = locale;

  String _text;
  set text(String value) {
    if (_text == value) return;
    _text = value;
    markNeedsLayout();
    markNeedsSemanticsUpdate();
  }

  TextStyle _style;
  set style(TextStyle value) {
    if (_style == value) return;
    _style = value;
    markNeedsLayout();
  }

  List<Color>? _gradientColors;
  set gradientColors(List<Color>? value) {
    // New list every animation frame by design;
    // repaint only, metrics never change.
    _gradientColors = value;
    markNeedsPaint();
  }

  double _shift;
  set shift(double value) {
    if (_shift == value) return;
    _shift = value;
    markNeedsPaint();
  }

  double _guardTop;
  set guardTop(double value) {
    if (_guardTop == value) return;
    _guardTop = value;
    markNeedsPaint();
  }

  double _guardBottom;
  set guardBottom(double value) {
    if (_guardBottom == value) return;
    _guardBottom = value;
    markNeedsPaint();
  }

  TextDirection _textDirection;
  set textDirection(TextDirection value) {
    if (_textDirection == value) return;
    _textDirection = value;
    markNeedsLayout();
  }

  TextScaler _textScaler;
  set textScaler(TextScaler value) {
    if (_textScaler == value) return;
    _textScaler = value;
    markNeedsLayout();
  }

  Locale? _locale;
  set locale(Locale? value) {
    if (_locale == value) return;
    _locale = value;
    markNeedsLayout();
  }

  final TextPainter _painter = TextPainter();
  double _layoutMaxWidth = double.infinity;

  void _layoutPainter(double maxWidth) {
    _layoutMaxWidth = maxWidth;
    _painter
      ..text = TextSpan(text: _text, style: _style)
      ..textDirection = _textDirection
      ..textScaler = _textScaler
      ..locale = _locale
      ..layout(maxWidth: maxWidth);
  }

  @override
  void performLayout() {
    _layoutPainter(constraints.maxWidth);
    size = constraints.constrain(_painter.size);
  }

  @override
  double? computeDistanceToActualBaseline(TextBaseline baseline) {
    if (!hasSize) {
      _layoutPainter(constraints.maxWidth);
    }
    return _painter.computeDistanceToActualBaseline(baseline);
  }

  @override
  Rect get paintBounds =>
      Rect.fromLTRB(0, -_guardTop, size.width, size.height + _guardBottom);

  @override
  bool hitTestSelf(Offset position) => true;

  @override
  void paint(PaintingContext context, Offset offset) {
    final List<Color>? colors = _gradientColors;
    if (colors == null) {
      // Settled: plain text, exact settled colour,
      // the identical paint path the gradient uses.
      _layoutPainter(_layoutMaxWidth);
      _painter.paint(context.canvas, offset);
      return;
    }
    // Gradient as foreground paint. The shader rect
    // is in text-local coordinates (canvas
    // translated to the text origin) and spans the
    // guard area too, so the sweep covers the full
    // glyph paint area, feet and marks included.
    final Rect shaderRect = Rect.fromLTRB(
      0,
      -_guardTop,
      size.width,
      size.height + _guardBottom,
    );
    final Paint foreground = Paint()
      ..shader = LinearGradient(
        begin: Alignment(_shift - 1, -0.05),
        end: Alignment(_shift + 1, 0.05),
        colors: colors,
      ).createShader(shaderRect);
    final TextPainter gradientPainter = TextPainter(
      text: TextSpan(
        text: _text,
        style: _style.copyWith(foreground: foreground),
      ),
      textDirection: _textDirection,
      textScaler: _textScaler,
      locale: _locale,
    )..layout(maxWidth: _layoutMaxWidth);
    context.canvas.save();
    context.canvas.translate(offset.dx, offset.dy);
    gradientPainter.paint(context.canvas, Offset.zero);
    context.canvas.restore();
    gradientPainter.dispose();
  }

  @override
  void describeSemanticsConfiguration(SemanticsConfiguration config) {
    super.describeSemanticsConfiguration(config);
    config
      ..isSemanticBoundary = true
      ..label = _text
      ..textDirection = _textDirection;
  }

  @override
  void dispose() {
    _painter.dispose();
    super.dispose();
  }
}
