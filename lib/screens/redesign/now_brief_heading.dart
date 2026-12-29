import 'package:flutter/material.dart';

/// F83: which narrative heading a keyword belongs to.
/// Kept as a type so call sites name their topic, but
/// REA of Smart Suggestions 7.3.31.4 proved the native
/// colour does not vary by topic or period: one
/// description highlight gradient for every heading.
enum NowBriefHeadingKind { energy, devices, wellbeing, alarm }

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

/// F83 heading: [prefix] and [suffix] keep the plain
/// heading colour; only [topic] carries the gradient
/// shader. The shader rect is measured from the
/// laid-out paragraph (the topic's own selection
/// boxes), so the full sweep lands on the keyword
/// wherever it sits and however it wraps, instead of
/// the keyword catching one flat slice of a
/// heading-wide gradient.
class NowBriefGradientHeading extends StatelessWidget {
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
  Widget build(BuildContext context) {
    final List<Color> colors = nowBriefHeadingGradientColors(kind, dark: dark);
    return LayoutBuilder(
      builder: (BuildContext context, BoxConstraints constraints) {
        final TextSpan plain = TextSpan(
          style: style,
          children: <TextSpan>[
            TextSpan(text: prefix),
            TextSpan(text: topic),
            TextSpan(text: suffix),
          ],
        );
        final TextPainter painter = TextPainter(
          text: plain,
          textDirection: Directionality.of(context),
          textScaler: MediaQuery.textScalerOf(context),
        )..layout(maxWidth: constraints.maxWidth);
        Rect? topicRect;
        for (final TextBox box in painter.getBoxesForSelection(
          TextSelection(
            baseOffset: prefix.length,
            extentOffset: prefix.length + topic.length,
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
            Rect.fromLTWH(0, 0, constraints.maxWidth, style.fontSize ?? 21);
        final Paint foreground = Paint()
          ..shader = LinearGradient(
            begin: Alignment.centerLeft,
            end: Alignment.centerRight,
            colors: colors,
          ).createShader(shaderRect);
        return RichText(
          text: TextSpan(
            style: style,
            children: <TextSpan>[
              TextSpan(text: prefix),
              TextSpan(
                text: topic,
                style: TextStyle(foreground: foreground),
              ),
              TextSpan(text: suffix),
            ],
          ),
        );
      },
    );
  }
}
