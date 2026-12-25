import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/screens/redesign/settings_buy_me_a_coffee_screen.dart';

void main() {
  test('coffee item title and subtitle are locked', () {
    expect(SettingsBuyMeACoffeeScreen.title, 'Nuôi tác giả bằng cà phê');
    expect(SettingsBuyMeACoffeeScreen.subtitle, 'Buy me a coffee');
    expect(
      SettingsBuyMeACoffeeScreen.message,
      'LiveBridge vốn là ứng dụng nước ngoài, được mình mang về Việt hóa và phát triển thêm tính năng riêng cho người dùng Samsung tại Việt Nam. Vì còn phải đối diện với nhiều thứ khó khăn trong cuộc sống, đôi khi tính năng mới sẽ chậm hơn mong muốn. Và đặc biệt, mình lắng nghe ý kiến đóng góp để làm cho ứng dụng được tốt hơn, phát triển các tính năng "xịn" hơn để phù hợp với nhu cầu của mọi người.\n\nNếu những gì mình làm đã giúp bạn sử dụng tiện lợi hơn, thú vị hơn, một ly cà phê nhỏ sẽ là động lực lớn để mình tiếp tục. Cảm ơn bạn đã ở đây và đón chờ những tính năng mới từ mình nhé <3.',
    );
  });

  test('QR asset is registered and decodes to the supplied PNG', () {
    final String pubspec = File('pubspec.yaml').readAsStringSync();
    expect(
      pubspec,
      contains('assets/support/buy-me-a-coffee-qr.png.b64'),
    );
    final String encoded = File(
      'assets/support/buy-me-a-coffee-qr.png.b64',
    ).readAsStringSync();
    final List<int> bytes = base64Decode(
      encoded.replaceAll(RegExp(r'\s'), ''),
    );
    // PNG magic + the supplied 850x1100 VietQR image size.
    expect(bytes.sublist(0, 8), <int>[137, 80, 78, 71, 13, 10, 26, 10]);
    expect(bytes.length, 65433);
  });

  test('coffee item sits below backup and restore in settings', () {
    final String home = File(
      'lib/screens/redesign/home_redesign_screen.dart',
    ).readAsStringSync();
    final int backup = home.indexOf('title: strings.backupRestoreTitle');
    final int coffee = home.indexOf(
      'title: SettingsBuyMeACoffeeScreen.title',
    );
    expect(backup, greaterThanOrEqualTo(0));
    expect(coffee, greaterThan(backup));
  });
}
