import 'package:flutter/material.dart';

/// Round 297: per-model Galaxy Buds artwork for the Buds home.
///
/// Samsung's manager APK keeps its product renders behind obfuscated
/// resource names, so the artwork is drawn here instead of copied.
/// Every one of the 13 catalog models gets its own silhouette:
/// stem models (Buds3/3 Pro/3 FE/4/4 Pro) with their blade light,
/// open vs sealed tip and stem proportions; bean (Buds Live);
/// pebble models (Buds/Buds+/Pro/2/2 Pro/FE/Core) with their wing,
/// tip and body proportions. UNKNOWN gets a dashed outline pair so
/// an unidentified model never masquerades as a known one.
class BudsModelImage extends StatelessWidget {
  const BudsModelImage({
    super.key,
    required this.model,
    required this.modelName,
  });

  final String? model;
  final String? modelName;

  @override
  Widget build(BuildContext context) {
    return Semantics(
      image: true,
      label: modelName ?? 'Galaxy Buds',
      child: SizedBox(
        width: 230,
        height: 132,
        child: CustomPaint(
          painter: _BudsModelPainter(model ?? 'UNKNOWN'),
        ),
      ),
    );
  }
}

enum _Shape { stem, bean, pebble }

class _Spec {
  const _Spec({
    required this.shape,
    this.stemLength = 0,
    this.stemWidth = 13,
    this.bladeLight = false,
    this.siliconeTip = false,
    this.wing = false,
    this.bodyScale = 1,
    this.bodyRoundness = 0.5,
    this.accent = const Color(0xFF2E7CF6),
    this.shell = const Color(0xFFF2F2F5),
    this.shade = const Color(0xFFC9C9D1),
    this.caseStyle = 0,
    this.dashed = false,
  });

  final _Shape shape;
  final double stemLength;
  final double stemWidth;
  final bool bladeLight;
  final bool siliconeTip;
  final bool wing;
  final double bodyScale;
  final double bodyRoundness;
  final Color accent;
  final Color shell;
  final Color shade;

  /// 0 rounded-square case, 1 pill case, 2 clear-lid stem case.
  final int caseStyle;
  final bool dashed;
}

_Spec _specFor(String model) => switch (model) {
      // Original Buds: round pebble, wing tip, silicone tip.
      'BUDS' => const _Spec(
          shape: _Shape.pebble,
          siliconeTip: true,
          wing: true,
          bodyScale: 0.94,
          accent: Color(0xFF8E8E93),
        ),
      // Buds+: same family, slightly larger body, blue accent dot.
      'BUDS_PLUS' => const _Spec(
          shape: _Shape.pebble,
          siliconeTip: true,
          wing: true,
          bodyScale: 1.02,
        ),
      // Buds Live: bean/kidney, no tip, pill case.
      'BUDS_LIVE' => const _Spec(
          shape: _Shape.bean,
          bodyScale: 1.05,
          accent: Color(0xFFD8A24A),
          shell: Color(0xFFF5E7CE),
          shade: Color(0xFFD9BE8C),
          caseStyle: 1,
        ),
      // Buds Pro: glossy teardrop pebble with tip, violet accent.
      'BUDS_PRO' => const _Spec(
          shape: _Shape.pebble,
          siliconeTip: true,
          bodyScale: 1.0,
          bodyRoundness: 0.38,
          accent: Color(0xFF7D5CFF),
          shell: Color(0xFF3A3A3C),
          shade: Color(0xFF1C1C1E),
        ),
      // Buds2: compact rounded-square pebble.
      'BUDS2' => const _Spec(
          shape: _Shape.pebble,
          siliconeTip: true,
          bodyScale: 0.9,
          bodyRoundness: 0.3,
          accent: Color(0xFF64D2A6),
        ),
      // Buds2 Pro: smallest matte ergonomic pebble, graphite.
      'BUDS2_PRO' => const _Spec(
          shape: _Shape.pebble,
          siliconeTip: true,
          bodyScale: 0.84,
          bodyRoundness: 0.42,
          accent: Color(0xFFB8A7E8),
          shell: Color(0xFF48484A),
          shade: Color(0xFF2C2C2E),
        ),
      // Buds FE: pebble with prominent wing, no case change.
      'BUDS_FE' => const _Spec(
          shape: _Shape.pebble,
          siliconeTip: true,
          wing: true,
          bodyScale: 0.98,
          bodyRoundness: 0.34,
          accent: Color(0xFFFF9F0A),
        ),
      // Buds Core: FE-family wing body, squarer shell.
      'BUDS_CORE' => const _Spec(
          shape: _Shape.pebble,
          siliconeTip: true,
          wing: true,
          bodyScale: 0.96,
          bodyRoundness: 0.22,
          accent: Color(0xFF30B0C7),
        ),
      // Buds3: open-fit stem, blade light, no silicone tip,
      // clear-lid case. The reference silhouette.
      'BUDS3' => const _Spec(
          shape: _Shape.stem,
          stemLength: 62,
          stemWidth: 13,
          bladeLight: true,
          caseStyle: 2,
        ),
      // Buds3 Pro: sealed stem with tip, blade light, metallic.
      'BUDS3_PRO' => const _Spec(
          shape: _Shape.stem,
          stemLength: 60,
          stemWidth: 14,
          bladeLight: true,
          siliconeTip: true,
          shell: Color(0xFFD8D8DE),
          shade: Color(0xFF9A9AA3),
          caseStyle: 2,
        ),
      // Buds3 FE: rounder stem, tip, no blade light.
      'BUDS3_FE' => const _Spec(
          shape: _Shape.stem,
          stemLength: 56,
          stemWidth: 15,
          siliconeTip: true,
          bodyRoundness: 0.62,
          accent: Color(0xFFFF6482),
          caseStyle: 2,
        ),
      // Buds4: refined open stem, slimmer blade.
      'BUDS4' => const _Spec(
          shape: _Shape.stem,
          stemLength: 66,
          stemWidth: 11,
          bladeLight: true,
          accent: Color(0xFF64D2FF),
          caseStyle: 2,
        ),
      // Buds4 Pro: sealed premium stem, widest blade light.
      'BUDS4_PRO' => const _Spec(
          shape: _Shape.stem,
          stemLength: 64,
          stemWidth: 15,
          bladeLight: true,
          siliconeTip: true,
          accent: Color(0xFFBF5AF2),
          shell: Color(0xFFE8E8EE),
          shade: Color(0xFFAEAEB8),
          caseStyle: 2,
        ),
      _ => const _Spec(
          shape: _Shape.pebble,
          siliconeTip: true,
          dashed: true,
          shell: Color(0xFF636366),
          shade: Color(0xFF48484A),
          accent: Color(0xFF9E9EA7),
        ),
    };

class _BudsModelPainter extends CustomPainter {
  const _BudsModelPainter(this.model);

  final String model;

  @override
  void paint(Canvas canvas, Size size) {
    final _Spec spec = _specFor(model);
    _drawCase(canvas, size, spec);
    // Left earbud, then the right one mirrored.
    _drawEarbud(canvas, size, spec, mirror: false);
    canvas.save();
    canvas.translate(size.width, 0);
    canvas.scale(-1, 1);
    _drawEarbud(canvas, size, spec, mirror: true);
    canvas.restore();
  }

  void _drawCase(Canvas canvas, Size size, _Spec spec) {
    final Paint fill = Paint()
      ..color = const Color(0xFF2C2C2E)
      ..style = PaintingStyle.fill;
    final Paint edge = Paint()
      ..color = const Color(0xFF48484A)
      ..style = PaintingStyle.stroke
      ..strokeWidth = 1.4;
    final double w = switch (spec.caseStyle) {
      1 => 150,
      2 => 132,
      _ => 142,
    };
    final double h = spec.caseStyle == 1 ? 62 : 76;
    final Rect rect = Rect.fromCenter(
      center: Offset(size.width / 2, size.height - h / 2 - 4),
      width: w,
      height: h,
    );
    final RRect rrect = RRect.fromRectAndRadius(
      rect,
      Radius.circular(spec.caseStyle == 1 ? 31 : 24),
    );
    canvas.drawRRect(rrect, fill);
    canvas.drawRRect(rrect, edge);
    if (spec.caseStyle == 2) {
      // Clear lid: translucent band across the top of the case.
      final Paint lid = Paint()
        ..color = const Color(0xFF8E8E93).withValues(alpha: 0.28)
        ..style = PaintingStyle.fill;
      final Rect lidRect = Rect.fromLTRB(
        rect.left + 6,
        rect.top + 5,
        rect.right - 6,
        rect.top + 24,
      );
      canvas.drawRRect(
        RRect.fromRectAndRadius(lidRect, const Radius.circular(16)),
        lid,
      );
    }
    // Case LED.
    canvas.drawCircle(
      Offset(size.width / 2, rect.bottom - 12),
      2.6,
      Paint()..color = spec.accent,
    );
  }

  void _drawEarbud(Canvas canvas, Size size, _Spec spec,
      {required bool mirror}) {
    final double cx = size.width * 0.36;
    final double cy = spec.shape == _Shape.stem ? 34 : 46;
    final Paint shell = Paint()
      ..color = spec.shell
      ..style = PaintingStyle.fill;
    final Paint shade = Paint()
      ..color = spec.shade
      ..style = PaintingStyle.fill;
    final Paint accent = Paint()
      ..color = spec.accent
      ..style = PaintingStyle.fill;

    switch (spec.shape) {
      case _Shape.stem:
        // Stem first, head overlapping its top.
        final RRect stem = RRect.fromRectAndRadius(
          Rect.fromLTWH(
            cx - spec.stemWidth / 2,
            cy,
            spec.stemWidth,
            spec.stemLength,
          ),
          Radius.circular(spec.stemWidth / 2),
        );
        canvas.drawRRect(stem, shell);
        canvas.drawRRect(
          RRect.fromRectAndRadius(
            Rect.fromLTWH(
              cx + spec.stemWidth * 0.12,
              cy,
              spec.stemWidth * 0.38,
              spec.stemLength,
            ),
            Radius.circular(spec.stemWidth / 2),
          ),
          shade,
        );
        if (spec.bladeLight) {
          // Blade light strip down the outer stem edge.
          final RRect blade = RRect.fromRectAndRadius(
            Rect.fromLTWH(
              cx - spec.stemWidth / 2 + 1.6,
              cy + 10,
              3,
              spec.stemLength - 24,
            ),
            const Radius.circular(1.5),
          );
          canvas.drawRRect(blade, accent);
        }
        // Head: angled bud body at the top of the stem.
        canvas.save();
        canvas.translate(cx, cy + 2);
        canvas.rotate(-0.32);
        final double r = 19 * spec.bodyScale;
        canvas.drawOval(
          Rect.fromCenter(center: Offset.zero, width: r * 1.55, height: r * 1.9),
          shell,
        );
        canvas.drawOval(
          Rect.fromCenter(
            center: Offset(r * 0.34, r * 0.18),
            width: r * 0.8,
            height: r * 1.25,
          ),
          shade,
        );
        if (spec.siliconeTip) {
          canvas.drawOval(
            Rect.fromCenter(
              center: Offset(-r * 0.78, -r * 0.42),
              width: r * 0.72,
              height: r * 0.95,
            ),
            shade,
          );
        } else {
          // Open-fit nozzle.
          canvas.drawCircle(Offset(-r * 0.62, -r * 0.5), r * 0.3, shade);
        }
        canvas.restore();
      case _Shape.bean:
        // Kidney bean: two lobes joined, rotated.
        canvas.save();
        canvas.translate(cx, cy + 6);
        canvas.rotate(-0.5);
        final double r = 21 * spec.bodyScale;
        final Path bean = Path()
          ..addOval(Rect.fromCenter(
              center: Offset(-r * 0.35, -r * 0.3),
              width: r * 1.5,
              height: r * 1.5))
          ..addOval(Rect.fromCenter(
              center: Offset(r * 0.4, r * 0.45),
              width: r * 1.25,
              height: r * 1.25));
        canvas.drawPath(bean, shell);
        canvas.drawCircle(Offset(r * 0.1, 0), r * 0.22, accent);
        canvas.restore();
      case _Shape.pebble:
        canvas.save();
        canvas.translate(cx, cy + 8);
        canvas.rotate(-0.22);
        final double r = 23 * spec.bodyScale;
        final Rect body = Rect.fromCenter(
          center: Offset.zero,
          width: r * 1.7,
          height: r * 1.95,
        );
        final RRect rrect = RRect.fromRectAndRadius(
          body,
          Radius.circular(r * 2 * spec.bodyRoundness),
        );
        if (spec.dashed) {
          final Paint dash = Paint()
            ..color = spec.shell
            ..style = PaintingStyle.stroke
            ..strokeWidth = 2;
          canvas.drawRRect(rrect, dash);
        } else {
          canvas.drawRRect(rrect, shell);
          canvas.drawOval(
            Rect.fromCenter(
              center: Offset(r * 0.42, r * 0.25),
              width: r * 0.85,
              height: r * 1.3,
            ),
            shade,
          );
        }
        if (spec.wing) {
          // Wing tip sweeping off the top outer edge.
          final Path wing = Path()
            ..moveTo(-r * 0.5, -r * 0.95)
            ..quadraticBezierTo(
                -r * 1.25, -r * 1.5, -r * 0.15, -r * 1.25)
            ..quadraticBezierTo(-r * 0.3, -r * 0.95, -r * 0.5, -r * 0.95)
            ..close();
          canvas.drawPath(wing, shade);
        }
        if (spec.siliconeTip) {
          canvas.drawOval(
            Rect.fromCenter(
              center: Offset(-r * 0.92, -r * 0.35),
              width: r * 0.7,
              height: r * 0.95,
            ),
            shade,
          );
        }
        // Touch surface dot in the model accent.
        canvas.drawCircle(Offset(r * 0.18, -r * 0.28), 3.2, accent);
        canvas.restore();
    }
  }

  @override
  bool shouldRepaint(_BudsModelPainter oldDelegate) =>
      oldDelegate.model != model;
}
