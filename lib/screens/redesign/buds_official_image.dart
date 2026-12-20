import 'dart:convert';
import 'dart:typed_data';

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

  /// Null shows the pair; 'left'/'right' crops that earbud from
  /// the same official pair image (the two earbuds occupy the
  /// left and right halves of the Buds3 product PNG).
  final String? ear;

  static const Map<String, String> _assetByModelColor =
      <String, String>{
    'BUDS3|Silver': 'assets/buds/galaxy-buds3.png.b64',
    'BUDS3|White': 'assets/buds/galaxy-buds3-white.png.b64',
    'BUDS3|': 'assets/buds/galaxy-buds3.png.b64',
  };

  static final Map<String, Future<Uint8List>> _cache =
      <String, Future<Uint8List>>{};

  static Future<Uint8List> _load(String asset) =>
      _cache.putIfAbsent(asset, () async {
        final String encoded = await rootBundle.loadString(asset);
        return base64Decode(encoded.replaceAll(RegExp(r'\s'), ''));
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
    return FutureBuilder<Uint8List>(
      future: _load(asset),
      builder: (BuildContext context, AsyncSnapshot<Uint8List> snapshot) {
        final Uint8List? bytes = snapshot.data;
        if (bytes == null) {
          return SizedBox(width: width, height: height, child: fallback);
        }
        Widget image = Image.memory(
          bytes,
          width: ear == null ? width : width * 2,
          height: height,
          fit: BoxFit.contain,
          filterQuality: FilterQuality.high,
          semanticLabel: state.modelName ?? 'Galaxy Buds',
          errorBuilder: (_, __, ___) => fallback,
        );
        if (ear != null) {
          image = ClipRect(
            child: Align(
              alignment:
                  ear == 'left' ? Alignment.centerLeft : Alignment.centerRight,
              widthFactor: 0.5,
              child: image,
            ),
          );
        }
        return SizedBox(width: width, height: height, child: image);
      },
    );
  }
}
