import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/screens/redesign/buds_home_screen.dart';

void main() {
  test('ETA compact format mirrors native rounding', () {
    expect(budsEtaCompact(150, charging: false), '≈ 2h 30p');
    expect(budsEtaCompact(276, charging: false), '≈ 4h 30p');
    expect(budsEtaCompact(33, charging: true), '≈ 35p');
    expect(budsEtaCompact(1080, charging: false), '≈ 18h');
    expect(budsEtaCompact(87, charging: true), '≈ 1h 25p');
    expect(budsEtaCompact(3, charging: false), '≈ 5p');
    expect(budsEtaCompact(65, charging: true), '≈ 1h 5p');
  });
}
