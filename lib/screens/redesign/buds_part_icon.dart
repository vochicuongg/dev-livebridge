import 'dart:typed_data';

import 'package:flutter/material.dart';

import '../../platform/livebridge_platform.dart';

/// Which Buds part a battery row/column describes.
enum BudsPart { left, right, chargingCase }

/// Round 335: exact Samsung left earbud / right earbud /
/// charging case battery icons. The bitmap is loaded
/// natively at runtime from SystemUI or the Samsung Buds
/// manager package (jellymgr ic_battery_left/right/case_
/// buds3, REA-proven), tinted white for the dark home card;
/// the vector painter below is only the fallback when no
/// Samsung package answers. Same icon set as Now Bar.
class BudsPartIcon extends StatefulWidget {
  const BudsPartIcon({
    super.key,
    required this.part,
    this.model,
    this.size = 26,
    this.color = Colors.white,
  });

  final BudsPart part;

  /// Native GalaxyBudsModel name (e.g. BUDS3), picks the
  /// exact Samsung generation icon set.
  final String? model;
  final double size;
  final Color color;

  @override
  State<BudsPartIcon> createState() => _BudsPartIconState();
}

class _BudsPartIconState extends State<BudsPartIcon> {
  Uint8List? _bytes;

  String get _nativePart => switch (widget.part) {
        BudsPart.left => 'LEFT',
        BudsPart.right => 'RIGHT',
        BudsPart.chargingCase => 'CASE',
      };

  @override
  void initState() {
    super.initState();
    _load();
  }

  @override
  void didUpdateWidget(BudsPartIcon oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.part != widget.part || oldWidget.model != widget.model) {
      _bytes = null;
      _load();
    }
  }

  Future<void> _load() async {
    final Uint8List? bytes =
        await LiveBridgePlatform.getBudsPartIcon(_nativePart, widget.model);
    if (mounted && bytes != null) {
      setState(() => _bytes = bytes);
    }
  }

  @override
  Widget build(BuildContext context) {
    final Uint8List? bytes = _bytes;
    if (bytes != null) {
      return Image.memory(
        bytes,
        width: widget.size,
        height: widget.size,
        fit: BoxFit.contain,
        gaplessPlayback: true,
      );
    }
    return SizedBox(
      width: widget.size,
      height: widget.size,
      child: CustomPaint(
        size: Size(widget.size, widget.size),
        painter: _BudsPartPainter(part: widget.part, color: widget.color),
      ),
    );
  }
}

/// Shapes in a 24x24 box, matching the Android vector
/// drawables: earbud bulb + stem (stem on the inner side,
/// mirrored per ear), case rounded box with lid slit and
/// LED dot cut out.
class _BudsPartPainter extends CustomPainter {
  const _BudsPartPainter({required this.part, required this.color});

  final BudsPart part;
  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    final double s = size.width / 24;
    canvas.scale(s, s);
    final Paint paint = Paint()..color = color;
    switch (part) {
      case BudsPart.left:
        canvas.drawCircle(const Offset(9, 7), 4.2, paint);
        canvas.drawRRect(
          RRect.fromRectAndRadius(
            const Rect.fromLTWH(10.6, 8.2, 3.2, 11),
            const Radius.circular(1.6),
          ),
          paint,
        );
      case BudsPart.right:
        canvas.drawCircle(const Offset(15, 7), 4.2, paint);
        canvas.drawRRect(
          RRect.fromRectAndRadius(
            const Rect.fromLTWH(10.2, 8.2, 3.2, 11),
            const Radius.circular(1.6),
          ),
          paint,
        );
      case BudsPart.chargingCase:
        canvas.saveLayer(const Rect.fromLTWH(0, 0, 24, 24), Paint());
        canvas.drawRRect(
          RRect.fromRectAndRadius(
            const Rect.fromLTWH(4, 4.5, 16, 16),
            const Radius.circular(4),
          ),
          paint,
        );
        final Paint clear = Paint()..blendMode = BlendMode.clear;
        canvas.drawRect(const Rect.fromLTWH(4, 10.8, 16, 1.3), clear);
        canvas.drawCircle(const Offset(12, 16.3), 1.1, clear);
        canvas.restore();
    }
  }

  @override
  bool shouldRepaint(_BudsPartPainter oldDelegate) =>
      oldDelegate.part != part || oldDelegate.color != color;
}

/// Round 336: exact Samsung noise-mode icon for a slider
/// circle (Off = person + 40% arc, ANC = person + solid
/// arc, Ambient/Adaptive siblings), loaded natively at
/// runtime from SystemUI or the Samsung Buds manager
/// package (jellymgr ic_buds3_anc_off / ic_buds3_anc_on /
/// ic_buds3_ambient_sound / ic_buds3_adaptive, REA-proven).
/// Same icon set as Now Bar; the Material person glyph is
/// only the fallback when no Samsung package answers.
class BudsNoiseIcon extends StatefulWidget {
  const BudsNoiseIcon({
    super.key,
    required this.mode,
    this.size = 36,
    this.fallbackAlpha = 1,
  });

  /// Native GalaxyBudsNoiseMode name: OFF, ANC, AMBIENT
  /// or ADAPTIVE.
  final String mode;
  final double size;

  /// Alpha for the fallback person glyph only; the Samsung
  /// icon carries its own alpha (Off arc at 40%).
  final double fallbackAlpha;

  @override
  State<BudsNoiseIcon> createState() => _BudsNoiseIconState();
}

class _BudsNoiseIconState extends State<BudsNoiseIcon> {
  // Round 381: cache Samsung icon bytes per mode for the
  // process, so slider rebuilds never refetch or flash the
  // fallback glyph while switching.
  static final Map<String, Uint8List> _cache =
      <String, Uint8List>{};

  Uint8List? _bytes;

  @override
  void initState() {
    super.initState();
    _bytes = _cache[widget.mode];
    if (_bytes == null) _load();
  }

  @override
  void didUpdateWidget(BudsNoiseIcon oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.mode != widget.mode) {
      _bytes = _cache[widget.mode];
      if (_bytes == null) _load();
    }
  }

  Future<void> _load() async {
    final String mode = widget.mode;
    final Uint8List? bytes =
        await LiveBridgePlatform.getBudsNoiseIcon(mode);
    if (bytes != null) _cache[mode] = bytes;
    if (mounted && bytes != null && widget.mode == mode) {
      setState(() => _bytes = bytes);
    }
  }

  @override
  Widget build(BuildContext context) {
    final Uint8List? bytes = _bytes;
    if (bytes != null) {
      return Image.memory(
        bytes,
        width: widget.size,
        height: widget.size,
        fit: BoxFit.contain,
        gaplessPlayback: true,
      );
    }
    return Icon(
      Icons.person,
      color: Colors.white.withValues(alpha: widget.fallbackAlpha),
      size: widget.size * 28 / 36,
    );
  }
}

/// Round 357: the small white Samsung charging bolt, as
/// drawn in the status-bar battery pill. The bitmap is
/// loaded natively at runtime from SystemUI or the Samsung
/// Buds manager package (jellymgr / budsunitemgr drawable
/// widget_ic_battery_charging_white, REA-proven). It is
/// never redrawn here: when no Samsung package answers,
/// the current text bolt stays in the same slot. Round
/// 358: the bolt is digit-height beside the 18sp percent
/// (13dp tall), not the old 16dp.
class BudsChargingBoltIcon extends StatefulWidget {
  const BudsChargingBoltIcon({super.key});

  @override
  State<BudsChargingBoltIcon> createState() =>
      _BudsChargingBoltIconState();
}

class _BudsChargingBoltIconState extends State<BudsChargingBoltIcon> {
  Uint8List? _bytes;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    final Uint8List? bytes =
        await LiveBridgePlatform.getBudsChargingBoltIcon();
    if (mounted && bytes != null) {
      setState(() => _bytes = bytes);
    }
  }

  @override
  Widget build(BuildContext context) {
    final Uint8List? bytes = _bytes;
    return SizedBox(
      width: 12,
      height: 13,
      child: bytes != null
          ? Image.memory(
              bytes,
              width: 9,
              height: 13,
              fit: BoxFit.contain,
            )
          : const Center(
              child: Text(
                '⚡︎',
                style: TextStyle(
                  color: Colors.white,
                  fontSize: 13,
                  height: 1,
                ),
              ),
            ),
    );
  }
}

/// Round 617: Samsung Galaxy Buds / Buds3 menu icon for
/// one Tùy chỉnh entry, loaded natively at runtime from
/// SystemUI / jellymgr / budsunitemgr. The Material icon
/// is only the fallback when no Samsung package answers.
class BudsEntryIcon extends StatefulWidget {
  const BudsEntryIcon({
    super.key,
    required this.entry,
    required this.fallback,
    this.size = 26,
    this.color = Colors.white,
  });

  final String entry;
  final IconData fallback;
  final double size;
  final Color color;

  @override
  State<BudsEntryIcon> createState() => _BudsEntryIconState();
}

class _BudsEntryIconState extends State<BudsEntryIcon> {
  static final Map<String, Uint8List> _cache = <String, Uint8List>{};
  Uint8List? _bytes;

  @override
  void initState() {
    super.initState();
    _bytes = _cache[widget.entry];
    if (_bytes == null) _load();
  }

  @override
  void didUpdateWidget(BudsEntryIcon oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.entry != widget.entry) {
      _bytes = _cache[widget.entry];
      if (_bytes == null) _load();
    }
  }

  Future<void> _load() async {
    final String entry = widget.entry;
    final Uint8List? bytes = await LiveBridgePlatform.getBudsEntryIcon(entry);
    if (bytes != null) _cache[entry] = bytes;
    if (mounted && bytes != null && widget.entry == entry) {
      setState(() => _bytes = bytes);
    }
  }

  @override
  Widget build(BuildContext context) {
    final Uint8List? bytes = _bytes;
    if (bytes != null) {
      return Image.memory(
        bytes,
        width: widget.size,
        height: widget.size,
        fit: BoxFit.contain,
        gaplessPlayback: true,
      );
    }
    return Icon(widget.fallback, color: widget.color, size: widget.size);
  }
}
