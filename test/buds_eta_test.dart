import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/screens/redesign/buds_home_screen.dart';

void main() {
  test('ETA compact format mirrors native rounding', () {
    expect(budsEtaCompact(150, charging: false), '≈ 2h 30p');
    // Round 348: discharge floors to 5 min.
    expect(budsEtaCompact(276, charging: false), '≈ 4h 35p');
    expect(budsEtaCompact(33, charging: true), '≈ 35p');
    expect(budsEtaCompact(1080, charging: false), '≈ 18h');
    expect(budsEtaCompact(87, charging: true), '≈ 1h 25p');
    expect(budsEtaCompact(3, charging: false), '≈ 5p');
    expect(budsEtaCompact(65, charging: true), '≈ 1h 5p');
  });

  test('near-full discharge stays below full-charge ETA', () {
    // Buds3 off spec-only: 98/99/100% = 353/356/360 min.
    expect(budsEtaCompact(353, charging: false), '≈ 5h 50p');
    expect(budsEtaCompact(356, charging: false), '≈ 5h 55p');
    expect(budsEtaCompact(360, charging: false), '≈ 6h');
    // Buds3 ANC spec-only: 98/99/100% = 294/297/300 min.
    expect(budsEtaCompact(294, charging: false), '≈ 4h 50p');
    expect(budsEtaCompact(297, charging: false), '≈ 4h 55p');
    expect(budsEtaCompact(300, charging: false), '≈ 5h');
  });

  test('battery bar is blue charging and white otherwise', () {
    expect(budsBatteryBarColor(true).toARGB32(), 0xFF2E7CF6);
    expect(budsBatteryBarColor(false).toARGB32(), 0xFFFFFFFF);
    expect(budsBatteryBarTrackColor.toARGB32(), isNot(0xFFFFFFFF));
  });

  test('learning label names the 7-day window', () {
    expect(budsEtaLearningText(0), 'Đang học thời gian pin · ngày 0/7');
    expect(budsEtaLearningText(3), 'Đang học thời gian pin · ngày 3/7');
    expect(budsEtaLearningText(9), 'Đang học thời gian pin · ngày 7/7');
  });
}
