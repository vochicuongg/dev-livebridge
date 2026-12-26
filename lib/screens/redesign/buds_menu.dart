import '../../platform/livebridge_platform.dart';

/// Round 621: Tùy chỉnh Galaxy Buds regrouped like the
/// original Samsung Buds3 app (REA): main items in group
/// cards — Hiệu ứng và chất lượng âm thanh / Điều khiển
/// tai nghe / Điều khiển bằng giọng nói / Quản lý kết
/// nối / Tính năng nâng cao, then the Hỗ trợ group (Tìm
/// tai nghe của bạn), then Gợi ý và hướng dẫn sử dụng /
/// Thông tin tai nghe. Chẩn đoán, Nghe phát sóng âm
/// thanh (Auracast) and Cập nhật phần mềm tai nghe
/// (FOTA) have no real LiveBridge body, so they stay
/// hidden instead of becoming fake buttons; firmware
/// update is excluded by owner decision.
///
/// This file is the pure menu structure: which main/sub
/// items a model sees (native catalog features only, a
/// main item with no visible sub item is hidden, UNKNOWN
/// sees Thông tin tai nghe only) and their subtitles.
/// Subtitles report real state fields when the state
/// carries them; descriptive text is only the fallback.
/// Bodies and commands stay in buds_feature_screens.dart
/// and buds_eq_screen.dart, opened by sub id from
/// buds_home_screen.dart. Header/hero/battery/noise
/// slider above the menu are untouched.
class BudsMenuSub {
  const BudsMenuSub({
    required this.id,
    required this.title,
    required this.subtitle,
    this.subtitleAccent = false,
  });

  /// Catalog/entry id, also the Samsung runtime icon key
  /// (Round 617/618) and the body dispatch key.
  final String id;
  final String title;
  final String subtitle;

  /// Round 623: Samsung paints the selected Bộ chỉnh âm
  /// mode subtitle blue; every other subtitle stays grey.
  final bool subtitleAccent;
}

class BudsMenuMain {
  const BudsMenuMain({
    required this.id,
    required this.title,
    required this.subtitle,
    required this.iconEntry,
    required this.subs,
    this.direct = false,
  });

  final String id;
  final String title;
  final String subtitle;

  /// Proven Samsung entry-icon key for this main item
  /// (Round 617 map); no new drawable name is guessed.
  /// Tính năng nâng cao reuses the gaming glyph: every
  /// model that shows it has gaming mode.
  final String iconEntry;
  final List<BudsMenuSub> subs;

  /// Single-body main items (Quản lý kết nối, Tìm tai
  /// nghe của bạn, Gợi ý, Thông tin) open their body
  /// directly; the rest open a sub-item page.
  final bool direct;
}

class BudsMenuGroup {
  const BudsMenuGroup({this.header, required this.mains});

  /// Section header above the card (Hỗ trợ), or null.
  final String? header;
  final List<BudsMenuMain> mains;
}

/// Round 614: the touch-controls entry only advertises
/// the touch lock on models whose catalog actually has
/// it (tap generations). Pinch models have no lock row
/// inside (Round 613), so their subtitle must not
/// promise one.
String budsTouchControlsSubtitle(BudsHomeState state) =>
    state.hasFeature('TOUCH_LOCK')
    ? 'Nhấn giữ tai trái/phải, khóa cảm ứng'
    : 'Nhấn giữ tai trái/phải';

String _onOff(bool on) => on ? 'Đang bật' : 'Đang tắt';

/// Round 623: selected Bộ chỉnh âm mode label, in the
/// same Samsung order as buds_eq_screen.dart (modern:
/// Cân bằng..Tăng âm bổng + Tùy chỉnh; legacy has no
/// Cân bằng and Tắt is its own state). Null when no
/// selection was ever saved here — never invent a mode.
String? budsEqSelectedLabel(BudsHomeState state) {
  if (!state.eqEnabled) return 'Tắt';
  final int? preset = state.eqPreset;
  if (preset == null) return null;
  if (preset == 6) {
    return state.hasFeature('CUSTOM_EQUALIZER') ? 'Tùy chỉnh' : null;
  }
  const List<String> modern = <String>[
    'Cân bằng',
    'Tăng âm trầm',
    'Mượt',
    'Động',
    'Rõ',
    'Tăng âm bổng',
  ];
  const List<String> legacy = <String>[
    'Tăng âm trầm',
    'Mượt',
    'Động',
    'Rõ',
    'Tăng âm bổng',
  ];
  final List<String> labels =
      state.eqPresetCount >= 6 || state.hasFeature('CUSTOM_EQUALIZER')
      ? modern
      : legacy;
  return preset >= 0 && preset < labels.length ? labels[preset] : null;
}

String _joinOn(List<String> onParts, String fallback) =>
    onParts.isEmpty ? fallback : '${onParts.join(', ')} đang bật';

/// Visible menu for [state], empty groups dropped.
List<BudsMenuGroup> budsMenuGroups(BudsHomeState state) {
  bool has(String feature) => state.hasFeature(feature);
  final bool customEq = has('CUSTOM_EQUALIZER');
  final String modelName = state.modelName ?? 'Galaxy Buds';

  BudsMenuSub? sub(
    bool visible,
    String id,
    String title,
    String subtitle, {
    bool subtitleAccent = false,
  }) => visible
      ? BudsMenuSub(
          id: id,
          title: title,
          subtitle: subtitle,
          subtitleAccent: subtitleAccent,
        )
      : null;

  List<BudsMenuSub> subsOf(List<BudsMenuSub?> subs) =>
      subs.whereType<BudsMenuSub>().toList();

  // Âm thanh body contents, for its real-status subtitle.
  final List<String> audioOn = <String>[
    if (has('VOICE_DETECT') && state.voiceDetect) 'Nhận diện giọng nói',
    if (has('ADAPTIVE_EQ') && state.adaptiveEq) 'Adaptive EQ',
    if (has('ONE_EAR_NOISE') && state.oneEarNoise)
      'Điều khiển tiếng ồn một tai',
    if (has('VOICE_BOOST') && state.voiceBoostAvailable && state.voiceBoost)
      'Tăng giọng nói',
  ];
  final bool audioVisible =
      has('AUDIO') &&
      (has('VOICE_DETECT') ||
          has('ADAPTIVE_EQ') ||
          has('ONE_EAR_NOISE') ||
          has('SOUND_BALANCE') ||
          has('VOICE_BOOST'));

  final String? eqLabel = budsEqSelectedLabel(state);
  final List<BudsMenuSub> soundSubs = subsOf(<BudsMenuSub?>[
    sub(
      has('EQUALIZER'),
      'EQUALIZER',
      'Bộ chỉnh âm',
      eqLabel ??
          (customEq
              ? 'Cân bằng, Tăng âm trầm, Tùy chỉnh 9 dải tần'
              : 'Preset của $modelName'),
      subtitleAccent: eqLabel != null,
    ),
    sub(
      audioVisible,
      'AUDIO',
      'Âm thanh',
      _joinOn(audioOn, 'Âm thanh của $modelName'),
    ),
    sub(
      has('AUDIO_360'),
      'AUDIO_360',
      'Âm thanh 360',
      !state.spatialSupported && !state.spatialAudio
          ? 'Điện thoại này không hỗ trợ xử lý 360'
          : state.spatialAudio
          ? 'Đang bật${state.headTracking ? ' · Theo dõi đầu bật' : ''}'
          : 'Đang tắt',
    ),
    sub(
      has('HEARING_ENHANCEMENTS'),
      'HEARING_ENHANCEMENTS',
      'Tăng cường thính giác',
      '${_onOff(state.hearingAmbient)} · Xuyên âm theo từng tai',
    ),
  ]);

  final List<BudsMenuSub> controlSubs = subsOf(<BudsMenuSub?>[
    sub(
      has('TOUCH_CONTROLS'),
      'TOUCH_CONTROLS',
      'Điều khiển cảm ứng',
      budsTouchControlsSubtitle(state),
    ),
    sub(
      has('IN_EAR_DETECTION'),
      'IN_EAR_DETECTION',
      'Nhận diện đeo tai',
      '${_onOff(state.inEarDetection)} · Tự tạm dừng / phát nhạc',
    ),
    sub(
      has('EARBUD_LIGHTS'),
      'EARBUD_LIGHTS',
      'Đèn tai nghe',
      state.bladeLightsOn == null
          ? 'Blade Lights, kiểu sáng'
          : '${_onOff(state.bladeLightsOn!)} · Blade Lights',
    ),
  ]);

  final List<BudsMenuSub> voiceSubs = subsOf(<BudsMenuSub?>[
    sub(
      has('VOICE_CONTROLS'),
      'VOICE_CONTROLS',
      'Bixby và lệnh giọng nói',
      _joinOn(<String>[
        if (state.bixbyWakeUp) 'Đánh thức Bixby',
        if (state.hotCommand) 'Lệnh giọng nói',
      ], 'Bixby và lệnh giọng nói'),
    ),
    sub(
      has('NOTIFICATIONS'),
      'NOTIFICATIONS',
      'Thông báo giọng nói',
      '${_onOff(state.voiceNotifications)} · Đọc thông báo qua tai nghe',
    ),
  ]);

  String fitSubtitle() {
    String result(int value) => switch (value) {
      1 => 'vừa tai',
      2 => 'quá ồn',
      0 => 'chưa vừa',
      _ => 'chưa kiểm tra',
    };
    if (state.fitResultLeft < 0 && state.fitResultRight < 0) {
      return 'Đeo cả hai tai để kiểm tra';
    }
    return 'Trái: ${result(state.fitResultLeft)} · '
        'Phải: ${result(state.fitResultRight)}';
  }

  final List<BudsMenuSub> advancedSubs = subsOf(<BudsMenuSub?>[
    sub(
      has('GAMING_MODE'),
      'GAMING_MODE',
      'Chế độ chơi game',
      '${_onOff(state.gamingMode)} · Giảm độ trễ âm thanh',
    ),
    sub(
      has('NECK_STRETCH'),
      'NECK_STRETCH',
      'Giãn cổ',
      state.neckStretch
          ? 'Đang bật · Nhắc mỗi ${state.neckInterval} phút'
          : 'Đang tắt · Nhắc tư thế cổ',
    ),
    sub(
      has('FIT_TEST'),
      'FIT_TEST',
      'Kiểm tra độ vừa tai',
      fitSubtitle(),
    ),
  ]);

  BudsMenuMain? main(
    String id,
    String title,
    String subtitle,
    String iconEntry,
    List<BudsMenuSub> subs, {
    bool direct = false,
  }) => subs.isEmpty
      ? null
      : BudsMenuMain(
          id: id,
          title: title,
          subtitle: subtitle,
          iconEntry: iconEntry,
          subs: subs,
          direct: direct,
        );

  final List<BudsMenuGroup> groups = <BudsMenuGroup>[
    BudsMenuGroup(
      mains: <BudsMenuMain?>[
        main(
          'SOUND_QUALITY',
          'Hiệu ứng và chất lượng âm thanh',
          _joinOn(<String>[
            if (has('AUDIO_360') && state.spatialAudio) 'Âm thanh 360',
            if (has('HEARING_ENHANCEMENTS') && state.hearingAmbient)
              'Tăng cường thính giác',
            ...audioOn,
          ], 'Bộ chỉnh âm và hiệu ứng âm thanh'),
          'AUDIO',
          soundSubs,
        ),
        main(
          'EARBUDS_CONTROLS',
          'Điều khiển tai nghe',
          has('IN_EAR_DETECTION')
              ? 'Nhận diện đeo tai ${state.inEarDetection ? 'bật' : 'tắt'}'
                    ' · ${budsTouchControlsSubtitle(state)}'
              : budsTouchControlsSubtitle(state),
          'TOUCH_CONTROLS',
          controlSubs,
        ),
        main(
          'VOICE_CONTROLS_MAIN',
          'Điều khiển bằng giọng nói',
          _joinOn(<String>[
            if (has('VOICE_CONTROLS') && state.bixbyWakeUp)
              'Đánh thức Bixby',
            if (has('VOICE_CONTROLS') && state.hotCommand) 'Lệnh giọng nói',
            if (has('NOTIFICATIONS') && state.voiceNotifications)
              'Thông báo giọng nói',
          ], 'Bixby, lệnh và thông báo giọng nói'),
          'VOICE_CONTROLS',
          voiceSubs,
        ),
        main(
          'CONNECTIONS',
          'Quản lý kết nối',
          'Kết nối liền mạch ${state.seamlessConnection ? 'bật' : 'tắt'}'
              ' · Tự chuyển giữa thiết bị Samsung',
          'SEAMLESS_CONNECTION',
          subsOf(<BudsMenuSub?>[
            sub(
              has('SEAMLESS_CONNECTION'),
              'SEAMLESS_CONNECTION',
              'Kết nối liền mạch',
              '${_onOff(state.seamlessConnection)} · '
                  'Tự chuyển giữa thiết bị Samsung',
            ),
          ]),
          direct: true,
        ),
        main(
          'ADVANCED',
          'Tính năng nâng cao',
          _joinOn(<String>[
            if (has('GAMING_MODE') && state.gamingMode) 'Chế độ chơi game',
            if (has('NECK_STRETCH') && state.neckStretch) 'Giãn cổ',
          ], 'Chế độ chơi game và tính năng khác'),
          'GAMING_MODE',
          advancedSubs,
        ),
      ].whereType<BudsMenuMain>().toList(),
    ),
    // Hỗ trợ group: Chẩn đoán and Nghe phát sóng âm
    // thanh (Auracast) stay hidden — no real body.
    BudsMenuGroup(
      mains: <BudsMenuMain?>[
        main(
          'FIND',
          'Tìm tai nghe của bạn',
          state.findRinging
              ? 'Đang phát tiếng tìm tai nghe'
              : 'Phát tiếng tai trái / phải',
          'FIND_EARBUDS',
          subsOf(<BudsMenuSub?>[
            sub(
              has('FIND_EARBUDS'),
              'FIND_EARBUDS',
              'Tìm tai nghe của bạn',
              state.findRinging
                  ? 'Đang phát tiếng tìm tai nghe'
                  : 'Phát tiếng tai trái / phải',
            ),
          ]),
          direct: true,
        ),
      ].whereType<BudsMenuMain>().toList(),
    ),
    // Cập nhật phần mềm tai nghe (FOTA) stays hidden:
    // firmware update is excluded, never a fake button.
    BudsMenuGroup(
      mains: <BudsMenuMain?>[
        main(
          'TIPS_MAIN',
          'Gợi ý và hướng dẫn sử dụng',
          'Cử chỉ, ghép nối, manual',
          'TIPS',
          subsOf(<BudsMenuSub?>[
            sub(
              has('TIPS'),
              'TIPS',
              'Gợi ý và hướng dẫn sử dụng',
              'Cử chỉ, ghép nối, manual',
            ),
          ]),
          direct: true,
        ),
        main(
          'ABOUT_MAIN',
          'Thông tin tai nghe',
          modelName,
          'ABOUT',
          subsOf(<BudsMenuSub?>[
            sub(has('ABOUT'), 'ABOUT', 'Thông tin tai nghe', modelName),
          ]),
          direct: true,
        ),
      ].whereType<BudsMenuMain>().toList(),
    ),
  ];
  return groups.where((BudsMenuGroup g) => g.mains.isNotEmpty).toList();
}
