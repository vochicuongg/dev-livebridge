import 'dart:convert';
import 'dart:typed_data';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

/// Round 637: Cường supplied this exact PNG as the one
/// shared icon for every Tai nghe khác line. It ships as a
/// base64 text asset (same route as the Buds images and the
/// coffee QR) so it survives the push-files transport; the
/// native Now Bar decodes the same PNG from its own asset.
class OtherHeadphonesIcon extends StatelessWidget {
  const OtherHeadphonesIcon({
    super.key,
    required this.size,
    required this.color,
  });

  final double size;
  final Color color;

  static const String _asset =
      'assets/icons/other-headphones.png.b64';
  static Future<Uint8List>? _bytesFuture;

  static Future<Uint8List> _loadBytes() {
    return _bytesFuture ??= () async {
      final String encoded = await rootBundle.loadString(_asset);
      return base64Decode(encoded.replaceAll(RegExp(r'\s'), ''));
    }();
  }

  @override
  Widget build(BuildContext context) {
    return FutureBuilder<Uint8List>(
      future: _loadBytes(),
      builder: (
        BuildContext context,
        AsyncSnapshot<Uint8List> snapshot,
      ) {
        final Uint8List? bytes = snapshot.data;
        if (bytes == null) {
          return Icon(Icons.earbuds, size: size, color: color);
        }
        return Image.memory(
          bytes,
          width: size,
          height: size,
          fit: BoxFit.contain,
          // The PNG is a white silhouette with transparent
          // details; tinting keeps its exact shape while
          // matching the island disc foreground.
          color: color,
          colorBlendMode: BlendMode.srcIn,
          filterQuality: FilterQuality.medium,
        );
      },
    );
  }
}
