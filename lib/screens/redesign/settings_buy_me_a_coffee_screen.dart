import 'dart:convert';
import 'dart:typed_data';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../../theme/livebridge_tokens.dart';
import '../../widgets/redesign/lb_detail_screen.dart';
import '../../widgets/redesign/lb_icon.dart';

/// Round 584: "Nuôi tác giả bằng cà phê" — the mod
/// author's VietQR, shown exactly as supplied. The PNG
/// ships as a base64 text asset (same route as the Buds
/// images) so it survives the push-files transport.
class SettingsBuyMeACoffeeScreen extends StatelessWidget {
  const SettingsBuyMeACoffeeScreen({super.key});

  static const String title = 'Nuôi tác giả bằng cà phê';
  static const String subtitle = 'Buy me a coffee';
  static const String message =
      'LiveBridge vốn là ứng dụng nước ngoài, được mình mang về Việt hóa và phát triển thêm tính năng riêng cho người dùng Samsung tại Việt Nam. Vì còn phải đối diện với nhiều thứ khó khăn trong cuộc sống, đôi khi tính năng mới sẽ chậm hơn mong muốn. Và đặc biệt, mình lắng nghe ý kiến đóng góp để làm cho ứng dụng được tốt hơn, phát triển các tính năng "xịn" hơn để phù hợp với nhu cầu của mọi người.\n\nNếu những gì mình làm đã giúp bạn sử dụng tiện lợi hơn, thú vị hơn, một ly cà phê nhỏ sẽ là động lực lớn để mình tiếp tục. Cảm ơn bạn đã ở đây và đón chờ những tính năng mới từ mình nhé <3.';
  static const String _qrAsset =
      'assets/support/buy-me-a-coffee-qr.png.b64';

  static Future<Uint8List> _loadQr() async {
    final String encoded = await rootBundle.loadString(_qrAsset);
    return base64Decode(encoded.replaceAll(RegExp(r'\s'), ''));
  }

  @override
  Widget build(BuildContext context) {
    final LbPalette palette = LbPalette.of(context);

    return LbDetailScreen(
      title: title,
      children: <Widget>[
        Container(
          width: double.infinity,
          padding: const EdgeInsets.all(LbSpacing.lg),
          decoration: BoxDecoration(
            color: palette.surface,
            borderRadius: BorderRadius.circular(LbRadius.card),
          ),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Row(
                children: <Widget>[
                  ClipOval(
                    child: ColoredBox(
                      color: palette.accent,
                      child: SizedBox.square(
                        dimension: LbSpacing.profileCardAvatarSize,
                        child: Center(
                          child: LbIcon(
                            symbol: LbIconSymbol.handHeart,
                            size: LbSpacing.profileCardIconSize,
                            color: palette.background,
                          ),
                        ),
                      ),
                    ),
                  ),
                  const SizedBox(width: LbSpacing.profileCardGap),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: <Widget>[
                        Text(
                          subtitle,
                          style: LbTextStyles.cardTitle.copyWith(
                            color: palette.textPrimary,
                          ),
                        ),
                        const SizedBox(height: LbSpacing.xs),
                        Text(
                          'Một ly cà phê nhỏ, một đêm code dài hơn một chút.',
                          style: LbTextStyles.body.copyWith(
                            color: palette.textSecondary,
                          ),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
              const SizedBox(height: LbSpacing.lg),
              Text(
                message,
                style: LbTextStyles.body.copyWith(
                  color: palette.textSecondary,
                  height: 1.55,
                ),
              ),
            ],
          ),
        ),
        const SizedBox(height: LbSpacing.md),
        Container(
          width: double.infinity,
          padding: const EdgeInsets.all(LbSpacing.md),
          decoration: BoxDecoration(
            color: Colors.white,
            borderRadius: BorderRadius.circular(LbRadius.card),
          ),
          child: FutureBuilder<Uint8List>(
            future: _loadQr(),
            builder:
                (BuildContext context, AsyncSnapshot<Uint8List> snapshot) {
                  final Uint8List? bytes = snapshot.data;
                  if (bytes == null) {
                    return const AspectRatio(
                      aspectRatio: 850 / 1100,
                      child: Center(child: CircularProgressIndicator()),
                    );
                  }
                  return ClipRRect(
                    borderRadius: BorderRadius.circular(LbRadius.card),
                    child: Image.memory(
                      bytes,
                      fit: BoxFit.contain,
                      filterQuality: FilterQuality.high,
                      semanticLabel: 'Mã VietQR Buy me a coffee',
                    ),
                  );
                },
          ),
        ),
        const SizedBox(height: LbSpacing.md),
        Center(
          child: Text(
            'Quét mã bằng app ngân hàng của bạn nhé. '
            'Không bắt buộc đâu, bạn dùng vui là tác giả vui rồi.',
            textAlign: TextAlign.center,
            style: LbTextStyles.body.copyWith(
              color: palette.textSecondary,
              height: 1.5,
            ),
          ),
        ),
      ],
    );
  }
}
