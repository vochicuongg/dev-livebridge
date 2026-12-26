import 'dart:convert';
import 'dart:typed_data';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/services.dart' show rootBundle;

import '../../platform/livebridge_platform.dart';

/// Official Samsung product photos by connected model/color.
/// A known model always shows its own photo; UNKNOWN keeps
/// the neutral earbuds icon instead of another model's photo.
/// Assets are base64 text because the GitHub connector push only
/// carries UTF-8 files; decoding reproduces the exact WebP.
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
  /// earbud, cropped from its half of the official pair photo
  /// (left half = L, right half = R).
  final String? ear;

  /// Exact model|color wins whenever Samsung colour detection
  /// proves it. Round 431: a known real model whose colour is
  /// not proven yet still shows that model's representative
  /// official photo below instead of only an icon (real Buds
  /// Pro screenshot); this never changes colorName or claims
  /// the default is the pair's actual colour. UNKNOWN remains
  /// icon-only because even its model is not proven.
  static const Map<String, String> assetByModelColor =
      <String, String>{
    'BUDS|Black': 'assets/buds/galaxy-buds-black.webp.b64',
    'BUDS|White': 'assets/buds/galaxy-buds-white.webp.b64',
    'BUDS|Yellow': 'assets/buds/galaxy-buds-yellow.webp.b64',
    'BUDS|Silver': 'assets/buds/galaxy-buds-silver.webp.b64',
    'BUDS_PLUS|Black': 'assets/buds/galaxy-buds-plus-black.webp.b64',
    'BUDS_PLUS|White': 'assets/buds/galaxy-buds-plus-white.webp.b64',
    'BUDS_PLUS|Blue': 'assets/buds/galaxy-buds-plus-blue.webp.b64',
    'BUDS_PLUS|Cloud Blue': 'assets/buds/galaxy-buds-plus-blue.webp.b64',
    'BUDS_PLUS|Red': 'assets/buds/galaxy-buds-plus-red.webp.b64',
    'BUDS_PLUS|Pink': 'assets/buds/galaxy-buds-plus-pink.webp.b64',
    'BUDS_LIVE|Mystic Black':
        'assets/buds/galaxy-buds-live-mystic-black.webp.b64',
    'BUDS_LIVE|Mystic Bronze':
        'assets/buds/galaxy-buds-live-mystic-bronze.webp.b64',
    'BUDS_LIVE|Mystic White':
        'assets/buds/galaxy-buds-live-mystic-white.webp.b64',
    'BUDS_LIVE|Mystic Blue':
        'assets/buds/galaxy-buds-live-mystic-blue.webp.b64',
    'BUDS_LIVE|Mystic Red':
        'assets/buds/galaxy-buds-live-mystic-red.webp.b64',
    'BUDS_LIVE|White':
        'assets/buds/galaxy-buds-live-mystic-white.webp.b64',
    'BUDS_LIVE|Blue':
        'assets/buds/galaxy-buds-live-mystic-blue.webp.b64',
    'BUDS_LIVE|Red':
        'assets/buds/galaxy-buds-live-mystic-red.webp.b64',
    'BUDS_LIVE|Black Onyx':
        'assets/buds/galaxy-buds-live-black-onyx.webp.b64',
    'BUDS_LIVE|Matte Black':
        'assets/buds/galaxy-buds-live-black-onyx.webp.b64',
    'BUDS_PRO|Phantom Black':
        'assets/buds/galaxy-buds-pro-phantom-black.webp.b64',
    'BUDS_PRO|Phantom Silver':
        'assets/buds/galaxy-buds-pro-phantom-silver.webp.b64',
    'BUDS_PRO|Phantom Violet':
        'assets/buds/galaxy-buds-pro-phantom-violet.webp.b64',
    'BUDS_PRO|Phantom White':
        'assets/buds/galaxy-buds-pro-phantom-white.webp.b64',
    'BUDS2|Graphite': 'assets/buds/galaxy-buds2-graphite.webp.b64',
    'BUDS2|White': 'assets/buds/galaxy-buds2-white.webp.b64',
    'BUDS2|Lavender': 'assets/buds/galaxy-buds2-lavender.webp.b64',
    'BUDS2|Olive': 'assets/buds/galaxy-buds2-olive.webp.b64',
    'BUDS2|Black Onyx': 'assets/buds/galaxy-buds2-black-onyx.webp.b64',
    'BUDS2|Onyx': 'assets/buds/galaxy-buds2-black-onyx.webp.b64',
    'BUDS2_PRO|Graphite':
        'assets/buds/galaxy-buds2-pro-graphite.webp.b64',
    'BUDS2_PRO|White': 'assets/buds/galaxy-buds2-pro-white.webp.b64',
    'BUDS2_PRO|Bora Purple':
        'assets/buds/galaxy-buds2-pro-bora-purple.webp.b64',
    'BUDS_FE|Graphite': 'assets/buds/galaxy-buds-fe-graphite.webp.b64',
    'BUDS_FE|White': 'assets/buds/galaxy-buds-fe-white.webp.b64',
    'BUDS_FE|Mystic White': 'assets/buds/galaxy-buds-fe-white.webp.b64',
    'BUDS_CORE|Black': 'assets/buds/galaxy-buds-core-black.webp.b64',
    'BUDS_CORE|White': 'assets/buds/galaxy-buds-core-white.webp.b64',
    'BUDS3|Silver': 'assets/buds/galaxy-buds3.webp.b64',
    'BUDS3|White': 'assets/buds/galaxy-buds3-white.webp.b64',
    'BUDS3_PRO|Silver':
        'assets/buds/galaxy-buds3-pro-silver.webp.b64',
    'BUDS3_PRO|White': 'assets/buds/galaxy-buds3-pro-white.webp.b64',
    'BUDS3_FE|Black': 'assets/buds/galaxy-buds3-fe-black.webp.b64',
    'BUDS3_FE|Gray': 'assets/buds/galaxy-buds3-fe-gray.webp.b64',
    'BUDS3_FE|Grey': 'assets/buds/galaxy-buds3-fe-gray.webp.b64',
    'BUDS4|Black': 'assets/buds/galaxy-buds4-black.webp.b64',
    'BUDS4|White': 'assets/buds/galaxy-buds4-white.webp.b64',
    'BUDS4_PRO|Black': 'assets/buds/galaxy-buds4-pro-black.webp.b64',
    'BUDS4_PRO|White': 'assets/buds/galaxy-buds4-pro-white.webp.b64',
    'BUDS4_PRO|Pink Gold':
        'assets/buds/galaxy-buds4-pro-pink-gold.webp.b64',
    'BUDS4_PRO|Hồng Mơ':
        'assets/buds/galaxy-buds4-pro-pink-gold.webp.b64',
  };

  /// Representative official photo for every known model.
  /// Used only when colorName is absent or has no exact asset;
  /// an exact detected colour always overrides it.
  static const Map<String, String> defaultAssetByModel =
      <String, String>{
    'BUDS': 'assets/buds/galaxy-buds-black.webp.b64',
    'BUDS_PLUS': 'assets/buds/galaxy-buds-plus-black.webp.b64',
    'BUDS_LIVE':
        'assets/buds/galaxy-buds-live-mystic-bronze.webp.b64',
    'BUDS_PRO':
        'assets/buds/galaxy-buds-pro-phantom-black.webp.b64',
    'BUDS2': 'assets/buds/galaxy-buds2-graphite.webp.b64',
    'BUDS2_PRO':
        'assets/buds/galaxy-buds2-pro-graphite.webp.b64',
    'BUDS_FE': 'assets/buds/galaxy-buds-fe-graphite.webp.b64',
    'BUDS_CORE': 'assets/buds/galaxy-buds-core-black.webp.b64',
    'BUDS3': 'assets/buds/galaxy-buds3.webp.b64',
    'BUDS3_PRO':
        'assets/buds/galaxy-buds3-pro-silver.webp.b64',
    'BUDS3_FE': 'assets/buds/galaxy-buds3-fe-black.webp.b64',
    'BUDS4': 'assets/buds/galaxy-buds4-black.webp.b64',
    'BUDS4_PRO':
        'assets/buds/galaxy-buds4-pro-black.webp.b64',
  };

  static String? assetFor(String? model, String? colorName) {
    if (model == null) return null;
    return assetByModelColor['$model|${colorName ?? ''}'] ??
        defaultAssetByModel[model];
  }

  static final Map<String, Future<Uint8List>> _cache =
      <String, Future<Uint8List>>{};
  static final Map<String, Future<ui.Image>> _imageCache =
      <String, Future<ui.Image>>{};
  static final Map<String, Future<Rect>> _earSrcCache =
      <String, Future<Rect>>{};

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

  /// Round 332: tight alpha bounds of one earbud half, so
  /// the painted earbud is centred in its box and the L/R
  /// label under it lines up with the earbud itself, not
  /// with the transparent margin of the pair PNG half.
  static Future<Rect> _earSrc(String asset, bool left) =>
      _earSrcCache.putIfAbsent('$asset|${left ? 'L' : 'R'}', () async {
        final ui.Image image = await _loadImage(asset);
        final double halfWidth = image.width / 2;
        final Rect half = Rect.fromLTWH(
          left ? 0 : halfWidth,
          0,
          halfWidth,
          image.height.toDouble(),
        );
        final ByteData? data =
            await image.toByteData(format: ui.ImageByteFormat.rawRgba);
        if (data == null) return half;
        final Uint8List px = data.buffer.asUint8List();
        int minX = image.width, minY = image.height, maxX = -1, maxY = -1;
        final int x0 = half.left.floor();
        final int x1 = half.right.ceil();
        for (int y = 0; y < image.height; y++) {
          for (int x = x0; x < x1; x++) {
            if (px[(y * image.width + x) * 4 + 3] > 8) {
              if (x < minX) minX = x;
              if (x > maxX) maxX = x;
              if (y < minY) minY = y;
              if (y > maxY) maxY = y;
            }
          }
        }
        if (maxX < minX || maxY < minY) return half;
        return Rect.fromLTRB(
          minX.toDouble(),
          minY.toDouble(),
          (maxX + 1).toDouble(),
          (maxY + 1).toDouble(),
        );
      });

  @override
  Widget build(BuildContext context) {
    final String? asset = assetFor(state.model, state.colorName);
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
              // Round 602: constrain only the decoded width.
              // Setting cacheHeight too forced every pair
              // photo into this box's aspect ratio before
              // BoxFit.contain could preserve it, stretching
              // all 13 Buds lines. Width alone still gives
              // display-resolution pixels in both dimensions
              // for a contain fit inside this box.
              cacheWidth: (width *
                      MediaQuery.devicePixelRatioOf(context))
                  .round(),
              fit: BoxFit.contain,
              filterQuality: FilterQuality.medium,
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
    return FutureBuilder<(ui.Image, Rect)>(
      future: () async {
        final ui.Image image = await _loadImage(asset);
        final Rect src = await _earSrc(asset, ear == 'left');
        return (image, src);
      }(),
      builder: (BuildContext context,
          AsyncSnapshot<(ui.Image, Rect)> snapshot) {
        final (ui.Image, Rect)? data = snapshot.data;
        if (data == null) {
          return SizedBox(width: width, height: height, child: fallback);
        }
        return SizedBox(
          width: width,
          height: height,
          child: CustomPaint(
            size: Size(width, height),
            painter: _EarCropPainter(image: data.$1, src: data.$2),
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
  const _EarCropPainter({required this.image, required this.src});

  final ui.Image image;

  /// Tight alpha bounds of this earbud; never crosses the
  /// pair midline, and its centre is the earbud centre.
  final Rect src;

  @override
  void paint(Canvas canvas, Size size) {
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
      oldDelegate.image != image || oldDelegate.src != src;
}
