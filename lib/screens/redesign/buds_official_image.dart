import 'dart:convert';
import 'dart:typed_data';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/services.dart' show rootBundle;

import '../../platform/livebridge_platform.dart';

/// Official Samsung product PNGs by connected model/color.
/// Models without an official PNG yet keep the neutral earbuds
/// icon instead of showing another model's photo. Assets are
/// base64 text because the GitHub connector snapshot push only
/// carries UTF-8 files; decoding reproduces the exact PNG.
class BudsOfficialImage extends StatelessWidget {
  const BudsOfficialImage({
    super.key,
    required this.state,
    this.width = 150,
    this.height = 100,
    this.ear,
  });

  final BudsHomeState state;
  final double width;
  final double height;

  /// Null shows the pair; 'left'/'right' shows only that one
  /// earbud, cropped from its half of the official pair PNG
  /// (left half = L, right half = R).
  final String? ear;

  static const Map<String, String> _assetByModelColor =
      <String, String>{
    'BUDS3|Silver': 'assets/buds/galaxy-buds3.png.b64',
    'BUDS3|White': 'assets/buds/galaxy-buds3-white.png.b64',
    'BUDS3|': 'assets/buds/galaxy-buds3.png.b64',
  };

  static final Map<String, Future<Uint8List>> _cache =
      <String, Future<Uint8List>>{};
  static final Map<String, Future<ui.Image>> _imageCache =
      <String, Future<ui.Image>>{};

  static Future<Uint8List> _load(String asset) =>
      _cache.putIfAbsent(asset, () async {
        final String encoded = await rootBundle.loadString(asset);
        return base64Decode(encoded.replaceAll(RegExp(r'\s'), ''));
      });

  static Future<ui.Image> _loadImage(String asset) =>
      _imageCache.putIfAbsent(asset, () async {
        final Uint8List bytes = await _load(asset);
        final ui.Codec codec = await ui.instantiateImageCodec(bytes);
        final ui.FrameInfo frame = await codec.getNextFrame();
        return frame.image;
      });

  @override
  Widget build(BuildContext context) {
    final String? asset =
        _assetByModelColor['${state.model}|${state.colorName ?? ''}'];
    final Widget fallback = Icon(
      Icons.earbuds,
      color: Colors.white,
      size: height * 0.72,
    );
    if (asset == null) {
      return SizedBox(width: width, height: height, child: fallback);
    }
    if (ear == null) {
      return FutureBuilder<Uint8List>(
        future: _load(asset),
        builder: (BuildContext context, AsyncSnapshot<Uint8List> snapshot) {
          final Uint8List? bytes = snapshot.data;
          if (bytes == null) {
            return SizedBox(width: width, height: height, child: fallback);
          }
          return SizedBox(
            width: width,
            height: height,
            child: Image.memory(
              bytes,
              width: width,
              height: height,
              fit: BoxFit.contain,
              filterQuality: FilterQuality.high,
              semanticLabel: state.modelName ?? 'Galaxy Buds',
              errorBuilder: (_, __, ___) => fallback,
            ),
          );
        },
      );
    }
    // Round 331: crop by painting only the earbud's half of
    // the PNG. The old ClipRect+Align(widthFactor: 0.5) crop
    // was defeated by the tight SizedBox around it, so each
    // side showed the whole pair again (owner screenshot:
    // pair under L and pair under R).
    return FutureBuilder<ui.Image>(
      future: _loadImage(asset),
      builder: (BuildContext context, AsyncSnapshot<ui.Image> snapshot) {
        final ui.Image? image = snapshot.data;
        if (image == null) {
          return SizedBox(width: width, height: height, child: fallback);
        }
        return SizedBox(
          width: width,
          height: height,
          child: CustomPaint(
            size: Size(width, height),
            painter: _EarCropPainter(image: image, left: ear == 'left'),
          ),
        );
      },
    );
  }
}

/// Paints one half (L or R) of the pair PNG, contain-fitted
/// and centred in the box. Nothing from the other half can
/// appear: the source rect never crosses the midline.
class _EarCropPainter extends CustomPainter {
  const _EarCropPainter({required this.image, required this.left});

  final ui.Image image;
  final bool left;

  @override
  void paint(Canvas canvas, Size size) {
    final double halfWidth = image.width / 2;
    final Rect src = Rect.fromLTWH(
      left ? 0 : halfWidth,
      0,
      halfWidth,
      image.height.toDouble(),
    );
    final double scale = (size.width / src.width < size.height / src.height)
        ? size.width / src.width
        : size.height / src.height;
    final Size dstSize = Size(src.width * scale, src.height * scale);
    final Rect dst = Rect.fromLTWH(
      (size.width - dstSize.width) / 2,
      (size.height - dstSize.height) / 2,
      dstSize.width,
      dstSize.height,
    );
    canvas.drawImageRect(
      image,
      src,
      dst,
      Paint()..filterQuality = FilterQuality.high,
    );
  }

  @override
  bool shouldRepaint(_EarCropPainter oldDelegate) =>
      oldDelegate.image != image || oldDelegate.left != left;
}
