import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/platform/livebridge_platform.dart';
import 'package:livebridge/screens/redesign/buds_menu.dart';

// Round 621: menu snapshot for all 13 catalog models +
// UNKNOWN. Feature sets mirror GalaxyBudsModel.kt
// (KNOWN_BASE + per-model extras; revision-gated
// features are already filtered native-side before the
// state reaches Dart). If the Kotlin catalog changes,
// this snapshot must change with it — that is the point.
const Set<String> _base = <String>{
  'NOISE_CONTROL',
  'EQUALIZER',
  'TOUCH_CONTROLS',
  'IN_EAR_DETECTION',
  'FIND_EARBUDS',
  'NOTIFICATIONS',
  'TIPS',
  'RENAME',
  'RESET',
  'ABOUT',
};
const Set<String> _gamingSeamless = <String>{
  'GAMING_MODE',
  'SEAMLESS_CONNECTION',
};
const Set<String> _audioBalance = <String>{'AUDIO', 'SOUND_BALANCE'};
const Set<String> _oneEar = <String>{'ONE_EAR_NOISE'};
const Set<String> _callTouch = <String>{'TOUCH_CALL_CONTROLS'};
const Set<String> _touchLock = <String>{'TOUCH_LOCK'};
const Set<String> _voice = <String>{'VOICE_CONTROLS'};
const Set<String> _audio360 = <String>{'AUDIO_360'};

final Map<String, Set<String>> _catalog = <String, Set<String>>{
  'BUDS': <String>{..._base, ..._touchLock},
  'BUDS_PLUS': <String>{
    ..._base,
    ..._touchLock,
    ..._gamingSeamless,
    ..._voice,
  },
  'BUDS_LIVE': <String>{
    ..._base,
    ..._touchLock,
    ..._gamingSeamless,
    ..._audioBalance,
    ..._voice,
    ..._audio360,
    'HEARING_ENHANCEMENTS',
  },
  'BUDS_PRO': <String>{
    ..._base,
    ..._touchLock,
    ..._gamingSeamless,
    ..._audioBalance,
    ..._oneEar,
    ..._voice,
    ..._audio360,
    'VOICE_DETECT',
  },
  'BUDS2': <String>{
    ..._base,
    ..._touchLock,
    ..._gamingSeamless,
    ..._audioBalance,
    ..._oneEar,
    ..._callTouch,
    ..._voice,
    ..._audio360,
    'FIT_TEST',
  },
  'BUDS_FE': <String>{
    ..._base,
    ..._touchLock,
    ..._gamingSeamless,
    ..._audioBalance,
    ..._oneEar,
    ..._callTouch,
    ..._voice,
    'FIT_TEST',
    'HEARING_ENHANCEMENTS',
  },
  'BUDS_CORE': <String>{
    ..._base,
    ..._touchLock,
    ..._gamingSeamless,
    ..._audioBalance,
    ..._oneEar,
    ..._callTouch,
    ..._voice,
  },
  'BUDS3': <String>{
    ..._base,
    ..._gamingSeamless,
    ..._audioBalance,
    ..._oneEar,
    ..._callTouch,
    ..._voice,
    ..._audio360,
    'CUSTOM_EQUALIZER',
    'ADAPTIVE_EQ',
    'VOICE_BOOST',
    'NECK_STRETCH',
  },
  'BUDS3_PRO': <String>{
    ..._base,
    ..._gamingSeamless,
    ..._audioBalance,
    ..._oneEar,
    ..._callTouch,
    ..._voice,
    ..._audio360,
    'CUSTOM_EQUALIZER',
    'VOICE_DETECT',
    'ADAPTIVE_EQ',
    'HEARING_ENHANCEMENTS',
    'EARBUD_LIGHTS',
    'FIT_TEST',
    'NECK_STRETCH',
  },
  'BUDS3_FE': <String>{
    ..._base,
    ..._gamingSeamless,
    ..._audioBalance,
    ..._oneEar,
    ..._callTouch,
    ..._voice,
    ..._audio360,
    'FIT_TEST',
    'EARBUD_LIGHTS',
    'NECK_STRETCH',
  },
  'BUDS4': <String>{
    ..._base,
    ..._gamingSeamless,
    ..._audioBalance,
    ..._oneEar,
    ..._callTouch,
    ..._voice,
    ..._audio360,
    'CUSTOM_EQUALIZER',
    'ADAPTIVE_EQ',
    'NECK_STRETCH',
  },
  'UNKNOWN': <String>{'ABOUT'},
};

BudsHomeState _state(
  String model,
  Set<String> features, {
  bool spatialAudio = false,
  bool spatialSupported = true,
  bool gamingMode = false,
  bool seamlessConnection = false,
  int eqPresetCount = 0,
  int? eqPreset,
  bool eqEnabled = true,
}) {
  return BudsHomeState(
    connected: true,
    deviceName: 'Galaxy Buds',
    model: model,
    modelName: 'Galaxy Buds',
    batteryLeft: 90,
    batteryRight: 90,
    batteryCase: 80,
    chargingLeft: false,
    chargingRight: false,
    chargingCase: false,
    reportsCaseBattery: true,
    noiseMode: 'OFF',
    noiseModes: const <String>['OFF', 'ANC'],
    features: features,
    spatialAudio: spatialAudio,
    spatialSupported: spatialSupported,
    gamingMode: gamingMode,
    seamlessConnection: seamlessConnection,
    eqPresetCount: eqPresetCount,
    eqPreset: eqPreset,
    eqEnabled: eqEnabled,
  );
}

String _snapshot(BudsHomeState state) {
  return budsMenuGroups(state)
      .map((BudsMenuGroup group) {
        final String mains = group.mains
            .map(
              (BudsMenuMain main) =>
                  '${main.id}(${main.subs.map((BudsMenuSub s) => s.id).join(',')})',
            )
            .join(' ');
        return group.header == null ? mains : '${group.header}: $mains';
      })
      .join(' | ');
}

void main() {
  // BUDS2_PRO / BUDS4_PRO derive from BUDS2 / BUDS4 in
  // the Kotlin catalog, same as here.
  _catalog['BUDS2_PRO'] = <String>{
    ..._catalog['BUDS2']!,
    'VOICE_DETECT',
    'HEARING_ENHANCEMENTS',
    'NECK_STRETCH',
  };
  _catalog['BUDS4_PRO'] = <String>{
    ..._catalog['BUDS4']!,
    'VOICE_DETECT',
    'HEARING_ENHANCEMENTS',
    'FIT_TEST',
  };

  const Map<String, String> expected = <String, String>{
    'BUDS':
        'SOUND_QUALITY(EQUALIZER) '
        'EARBUDS_CONTROLS(TOUCH_CONTROLS,IN_EAR_DETECTION) '
        'VOICE_CONTROLS_MAIN(NOTIFICATIONS) | '
        'FIND(FIND_EARBUDS) | '
        'TIPS_MAIN(TIPS) ABOUT_MAIN(ABOUT)',
    'BUDS_PLUS':
        'SOUND_QUALITY(EQUALIZER) '
        'EARBUDS_CONTROLS(TOUCH_CONTROLS,IN_EAR_DETECTION) '
        'VOICE_CONTROLS_MAIN(VOICE_CONTROLS,NOTIFICATIONS) '
        'CONNECTIONS(SEAMLESS_CONNECTION) ADVANCED(GAMING_MODE) | '
        'FIND(FIND_EARBUDS) | '
        'TIPS_MAIN(TIPS) ABOUT_MAIN(ABOUT)',
    'BUDS_LIVE':
        'SOUND_QUALITY(EQUALIZER,AUDIO,AUDIO_360,HEARING_ENHANCEMENTS) '
        'EARBUDS_CONTROLS(TOUCH_CONTROLS,IN_EAR_DETECTION) '
        'VOICE_CONTROLS_MAIN(VOICE_CONTROLS,NOTIFICATIONS) '
        'CONNECTIONS(SEAMLESS_CONNECTION) ADVANCED(GAMING_MODE) | '
        'FIND(FIND_EARBUDS) | '
        'TIPS_MAIN(TIPS) ABOUT_MAIN(ABOUT)',
    'BUDS_PRO':
        'SOUND_QUALITY(EQUALIZER,AUDIO,AUDIO_360) '
        'EARBUDS_CONTROLS(TOUCH_CONTROLS,IN_EAR_DETECTION) '
        'VOICE_CONTROLS_MAIN(VOICE_CONTROLS,NOTIFICATIONS) '
        'CONNECTIONS(SEAMLESS_CONNECTION) ADVANCED(GAMING_MODE) | '
        'FIND(FIND_EARBUDS) | '
        'TIPS_MAIN(TIPS) ABOUT_MAIN(ABOUT)',
    'BUDS2':
        'SOUND_QUALITY(EQUALIZER,AUDIO,AUDIO_360) '
        'EARBUDS_CONTROLS(TOUCH_CONTROLS,IN_EAR_DETECTION) '
        'VOICE_CONTROLS_MAIN(VOICE_CONTROLS,NOTIFICATIONS) '
        'CONNECTIONS(SEAMLESS_CONNECTION) ADVANCED(GAMING_MODE,FIT_TEST) | '
        'FIND(FIND_EARBUDS) | '
        'TIPS_MAIN(TIPS) ABOUT_MAIN(ABOUT)',
    'BUDS2_PRO':
        'SOUND_QUALITY(EQUALIZER,AUDIO,AUDIO_360,HEARING_ENHANCEMENTS) '
        'EARBUDS_CONTROLS(TOUCH_CONTROLS,IN_EAR_DETECTION) '
        'VOICE_CONTROLS_MAIN(VOICE_CONTROLS,NOTIFICATIONS) '
        'CONNECTIONS(SEAMLESS_CONNECTION) '
        'ADVANCED(GAMING_MODE,NECK_STRETCH,FIT_TEST) | '
        'FIND(FIND_EARBUDS) | '
        'TIPS_MAIN(TIPS) ABOUT_MAIN(ABOUT)',
    'BUDS_FE':
        'SOUND_QUALITY(EQUALIZER,AUDIO,HEARING_ENHANCEMENTS) '
        'EARBUDS_CONTROLS(TOUCH_CONTROLS,IN_EAR_DETECTION) '
        'VOICE_CONTROLS_MAIN(VOICE_CONTROLS,NOTIFICATIONS) '
        'CONNECTIONS(SEAMLESS_CONNECTION) ADVANCED(GAMING_MODE,FIT_TEST) | '
        'FIND(FIND_EARBUDS) | '
        'TIPS_MAIN(TIPS) ABOUT_MAIN(ABOUT)',
    'BUDS_CORE':
        'SOUND_QUALITY(EQUALIZER,AUDIO) '
        'EARBUDS_CONTROLS(TOUCH_CONTROLS,IN_EAR_DETECTION) '
        'VOICE_CONTROLS_MAIN(VOICE_CONTROLS,NOTIFICATIONS) '
        'CONNECTIONS(SEAMLESS_CONNECTION) ADVANCED(GAMING_MODE) | '
        'FIND(FIND_EARBUDS) | '
        'TIPS_MAIN(TIPS) ABOUT_MAIN(ABOUT)',
    // Buds3: no fit test, no Blade Lights, no hearing.
    'BUDS3':
        'SOUND_QUALITY(EQUALIZER,AUDIO,AUDIO_360) '
        'EARBUDS_CONTROLS(TOUCH_CONTROLS,IN_EAR_DETECTION) '
        'VOICE_CONTROLS_MAIN(VOICE_CONTROLS,NOTIFICATIONS) '
        'CONNECTIONS(SEAMLESS_CONNECTION) '
        'ADVANCED(GAMING_MODE,NECK_STRETCH) | '
        'FIND(FIND_EARBUDS) | '
        'TIPS_MAIN(TIPS) ABOUT_MAIN(ABOUT)',
    'BUDS3_PRO':
        'SOUND_QUALITY(EQUALIZER,AUDIO,AUDIO_360,HEARING_ENHANCEMENTS) '
        'EARBUDS_CONTROLS(TOUCH_CONTROLS,IN_EAR_DETECTION,EARBUD_LIGHTS) '
        'VOICE_CONTROLS_MAIN(VOICE_CONTROLS,NOTIFICATIONS) '
        'CONNECTIONS(SEAMLESS_CONNECTION) '
        'ADVANCED(GAMING_MODE,NECK_STRETCH,FIT_TEST) | '
        'FIND(FIND_EARBUDS) | '
        'TIPS_MAIN(TIPS) ABOUT_MAIN(ABOUT)',
    'BUDS3_FE':
        'SOUND_QUALITY(EQUALIZER,AUDIO,AUDIO_360) '
        'EARBUDS_CONTROLS(TOUCH_CONTROLS,IN_EAR_DETECTION,EARBUD_LIGHTS) '
        'VOICE_CONTROLS_MAIN(VOICE_CONTROLS,NOTIFICATIONS) '
        'CONNECTIONS(SEAMLESS_CONNECTION) '
        'ADVANCED(GAMING_MODE,NECK_STRETCH,FIT_TEST) | '
        'FIND(FIND_EARBUDS) | '
        'TIPS_MAIN(TIPS) ABOUT_MAIN(ABOUT)',
    'BUDS4':
        'SOUND_QUALITY(EQUALIZER,AUDIO,AUDIO_360) '
        'EARBUDS_CONTROLS(TOUCH_CONTROLS,IN_EAR_DETECTION) '
        'VOICE_CONTROLS_MAIN(VOICE_CONTROLS,NOTIFICATIONS) '
        'CONNECTIONS(SEAMLESS_CONNECTION) '
        'ADVANCED(GAMING_MODE,NECK_STRETCH) | '
        'FIND(FIND_EARBUDS) | '
        'TIPS_MAIN(TIPS) ABOUT_MAIN(ABOUT)',
    'BUDS4_PRO':
        'SOUND_QUALITY(EQUALIZER,AUDIO,AUDIO_360,HEARING_ENHANCEMENTS) '
        'EARBUDS_CONTROLS(TOUCH_CONTROLS,IN_EAR_DETECTION) '
        'VOICE_CONTROLS_MAIN(VOICE_CONTROLS,NOTIFICATIONS) '
        'CONNECTIONS(SEAMLESS_CONNECTION) '
        'ADVANCED(GAMING_MODE,NECK_STRETCH,FIT_TEST) | '
        'FIND(FIND_EARBUDS) | '
        'TIPS_MAIN(TIPS) ABOUT_MAIN(ABOUT)',
    'UNKNOWN': 'ABOUT_MAIN(ABOUT)',
  };

  test('menu snapshot for 13 models + UNKNOWN', () {
    expect(_catalog.length, 14);
    for (final MapEntry<String, String> entry in expected.entries) {
      expect(
        _snapshot(_state(entry.key, _catalog[entry.key]!)),
        entry.value,
        reason: entry.key,
      );
    }
  });

  test('Samsung main titles in order, locked items hidden', () {
    final List<BudsMenuGroup> groups = budsMenuGroups(
      _state('BUDS3', _catalog['BUDS3']!),
    );
    final List<String> titles = <String>[
      for (final BudsMenuGroup group in groups) ...<String>[
        if (group.header != null) group.header!,
        for (final BudsMenuMain main in group.mains) main.title,
      ],
    ];
    expect(titles, <String>[
      'Hiệu ứng và chất lượng âm thanh',
      'Điều khiển tai nghe',
      'Điều khiển bằng giọng nói',
      'Quản lý kết nối',
      'Tính năng nâng cao',
      'Tìm tai nghe của bạn',
      'Gợi ý và hướng dẫn sử dụng',
      'Thông tin tai nghe',
    ]);
    // Chẩn đoán / Auracast / FOTA: no fake buttons.
    expect(titles, isNot(contains('Chẩn đoán')));
    expect(titles, isNot(contains('Nghe phát sóng âm thanh')));
    expect(titles, isNot(contains('Cập nhật phần mềm tai nghe')));
  });

  test('UNKNOWN sees Thông tin tai nghe only', () {
    final List<BudsMenuGroup> groups = budsMenuGroups(
      _state('UNKNOWN', _catalog['UNKNOWN']!),
    );
    expect(groups.length, 1);
    expect(groups.single.header, isNull);
    expect(groups.single.mains.single.title, 'Thông tin tai nghe');
  });

  test('subtitles report real state fields', () {
    final List<BudsMenuGroup> groups = budsMenuGroups(
      _state(
        'BUDS3',
        _catalog['BUDS3']!,
        spatialAudio: true,
        gamingMode: true,
        seamlessConnection: true,
      ),
    );
    final Map<String, BudsMenuMain> mains = <String, BudsMenuMain>{
      for (final BudsMenuGroup group in groups)
        for (final BudsMenuMain main in group.mains) main.id: main,
    };
    expect(mains['SOUND_QUALITY']!.subtitle, contains('Âm thanh 360'));
    expect(mains['SOUND_QUALITY']!.subtitle, contains('đang bật'));
    expect(mains['ADVANCED']!.subtitle, contains('Chế độ chơi game'));
    expect(mains['CONNECTIONS']!.subtitle, contains('bật'));
    final BudsMenuSub spatial = mains['SOUND_QUALITY']!.subs.firstWhere(
      (BudsMenuSub s) => s.id == 'AUDIO_360',
    );
    expect(spatial.subtitle, 'Đang bật');
  });

  test('Bộ chỉnh âm subtitle is selected mode, accent blue', () {
    BudsMenuSub eqSub(BudsHomeState state) => budsMenuGroups(state)
        .expand((BudsMenuGroup g) => g.mains)
        .expand((BudsMenuMain m) => m.subs)
        .firstWhere((BudsMenuSub s) => s.id == 'EQUALIZER');

    // Buds3 Custom selected: title + blue Tùy chỉnh.
    final BudsMenuSub custom = eqSub(
      _state(
        'BUDS3',
        _catalog['BUDS3']!,
        eqPresetCount: 6,
        eqPreset: 6,
      ),
    );
    expect(custom.title, 'Bộ chỉnh âm');
    expect(custom.subtitle, 'Tùy chỉnh');
    expect(custom.subtitleAccent, isTrue);

    // Modern preset + legacy order/off state.
    expect(
      eqSub(
        _state('BUDS3', _catalog['BUDS3']!, eqPresetCount: 6, eqPreset: 1),
      ).subtitle,
      'Tăng âm trầm',
    );
    expect(
      eqSub(
        _state('BUDS', _catalog['BUDS']!, eqPresetCount: 5, eqPreset: 0),
      ).subtitle,
      'Tăng âm trầm',
    );
    final BudsMenuSub off = eqSub(
      _state(
        'BUDS',
        _catalog['BUDS']!,
        eqPresetCount: 5,
        eqEnabled: false,
      ),
    );
    expect(off.subtitle, 'Tắt');
    expect(off.subtitleAccent, isTrue);

    // No saved selection: descriptive fallback, not blue,
    // never an invented mode.
    final BudsMenuSub unknown = eqSub(_state('BUDS3', _catalog['BUDS3']!));
    expect(unknown.title, 'Bộ chỉnh âm');
    expect(unknown.subtitle, contains('Tùy chỉnh 9 dải tần'));
    expect(unknown.subtitleAccent, isFalse);
  });
}
