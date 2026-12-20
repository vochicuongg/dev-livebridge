import 'dart:async';

import 'package:flutter/material.dart';
import 'package:url_launcher/url_launcher.dart';

import '../../platform/livebridge_platform.dart';

/// Round 290: unlocked Galaxy Buds feature pages. Every control
/// sends a real SPP command (or, for in-ear detection, drives
/// LiveBridge's own pause/resume); nothing here is a fake button.
/// Which pages exist is decided by the native per-model
/// capability catalog, so Buds3 Pro / FE / other models get
/// their own supported set when connected.
class BudsFeatureScreen extends StatefulWidget {
  const BudsFeatureScreen({
    super.key,
    required this.title,
    required this.initial,
    required this.builder,
  });

  final String title;
  final BudsHomeState initial;
  final Widget Function(
    BudsHomeState state,
    Future<void> Function(String, {int value, int left, int right}) send,
  ) builder;

  @override
  State<BudsFeatureScreen> createState() => _BudsFeatureScreenState();
}

class _BudsFeatureScreenState extends State<BudsFeatureScreen> {
  late BudsHomeState _state = widget.initial;
  StreamSubscription<BudsHomeState>? _events;

  @override
  void initState() {
    super.initState();
    _events = LiveBridgePlatform.budsHomeEvents().listen(
      (BudsHomeState s) {
        if (mounted) setState(() => _state = s);
      },
      onError: (_) {},
    );
  }

  @override
  void dispose() {
    _events?.cancel();
    super.dispose();
  }

  Future<void> _send(
    String command, {
    int value = 0,
    int left = 0,
    int right = 0,
  }) async {
    final BudsHomeState s = await LiveBridgePlatform.budsFeatureCommand(
      command,
      value: value,
      left: left,
      right: right,
    );
    if (mounted) setState(() => _state = s);
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: Colors.black,
      body: SafeArea(
        child: SingleChildScrollView(
          physics: const BouncingScrollPhysics(),
          padding: const EdgeInsets.fromLTRB(20, 12, 20, 32),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Row(
                children: <Widget>[
                  GestureDetector(
                    onTap: () => Navigator.of(context).maybePop(),
                    behavior: HitTestBehavior.opaque,
                    child: const SizedBox(
                      width: 40,
                      height: 40,
                      child: Icon(
                        Icons.arrow_back_ios_new,
                        color: Colors.white,
                        size: 22,
                      ),
                    ),
                  ),
                  Expanded(
                    child: Text(
                      widget.title,
                      style: const TextStyle(
                        color: Colors.white,
                        fontSize: 26,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 20),
              widget.builder(_state, _send),
            ],
          ),
        ),
      ),
    );
  }
}

class BudsCard extends StatelessWidget {
  const BudsCard({super.key, required this.child});
  final Widget child;

  @override
  Widget build(BuildContext context) {
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.all(20),
      decoration: BoxDecoration(
        color: const Color(0xFF1C1C1E),
        borderRadius: BorderRadius.circular(28),
      ),
      child: child,
    );
  }
}

Widget budsSwitchRow({
  required String title,
  required String subtitle,
  required bool value,
  required ValueChanged<bool> onChanged,
}) {
  return Row(
    children: <Widget>[
      Expanded(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            Text(
              title,
              style: const TextStyle(
                color: Colors.white,
                fontSize: 16,
                fontWeight: FontWeight.w500,
              ),
            ),
            const SizedBox(height: 2),
            Text(
              subtitle,
              style: const TextStyle(
                color: Color(0xFF9E9EA7),
                fontSize: 13,
              ),
            ),
          ],
        ),
      ),
      Switch(
        value: value,
        onChanged: onChanged,
        activeThumbColor: Colors.white,
        activeTrackColor: const Color(0xFF2E7CF6),
      ),
    ],
  );
}

Widget budsChips({
  required Map<int, String> options,
  required int selected,
  required ValueChanged<int> onSelected,
}) {
  return Wrap(
    spacing: 10,
    runSpacing: 10,
    children: <Widget>[
      for (final MapEntry<int, String> e in options.entries)
        GestureDetector(
          onTap: () => onSelected(e.key),
          child: Container(
            padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 10),
            decoration: BoxDecoration(
              color: selected == e.key
                  ? const Color(0xFF2E7CF6)
                  : const Color(0xFF3A3A3C),
              borderRadius: BorderRadius.circular(24),
            ),
            child: Text(
              e.value,
              style: const TextStyle(
                color: Colors.white,
                fontSize: 14,
                fontWeight: FontWeight.w600,
              ),
            ),
          ),
        ),
    ],
  );
}

// REA jellymgr TouchAndHoldActivity.T(): pinch-hold options are
// 2 noise controls, 1 voice assistant, 3 Interpreter,
// 4 Mindfulness (Samsung Health), 5 Spotify. There is no
// pinch-hold volume on Buds3; volume is swipe up/down in
// MediaControlActivity (pinch play/pause, double pinch next,
// triple pinch previous, swipe volume).
Map<int, String> touchHoldActions(BudsHomeState state) => <int, String>{
      2: 'Điều khiển tiếng ồn',
      1: 'Trợ lý giọng nói',
      3: 'Interpreter',
      if (state.mindfulnessAvailable) 4: 'Mindfulness',
      if (state.spotifyAvailable) 5: 'Spotify',
    };

Widget touchControlsBody(
  BudsHomeState state,
  Future<void> Function(String, {int value, int left, int right}) send,
) {
  final Map<int, String> actions = touchHoldActions(state);
  Widget holdSection(String title, int selected, bool isLeft) {
    final bool on = selected > 0;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        budsSwitchRow(
          title: title,
          subtitle: on ? (actions[selected] ?? 'Điều khiển tiếng ồn') : 'Tắt',
          value: on,
          onChanged: (bool v) => unawaited(send(
            'touchHold',
            left: isLeft ? (v ? 2 : 0) : state.touchHoldLeft,
            right: isLeft ? state.touchHoldRight : (v ? 2 : 0),
          )),
        ),
        if (on) ...<Widget>[
          const SizedBox(height: 12),
          budsChips(
            options: actions,
            selected: selected,
            onSelected: (int v) => unawaited(send(
              'touchHold',
              left: isLeft ? v : state.touchHoldLeft,
              right: isLeft ? state.touchHoldRight : v,
            )),
          ),
        ],
      ],
    );
  }

  return Column(
    children: <Widget>[
      BudsCard(
        child: Column(
          children: <Widget>[
            budsSwitchRow(
              title: 'Điều khiển media',
              subtitle:
                  'Pinch phát/tạm dừng • Pinch hai lần bài tiếp • '
                  'Pinch ba lần bài trước • Vuốt lên/xuống âm lượng',
              value: state.mediaControls,
              onChanged: (bool v) =>
                  unawaited(send('mediaControls', value: v ? 1 : 0)),
            ),
            const SizedBox(height: 20),
            budsSwitchRow(
              title: 'Khóa cảm ứng',
              subtitle: 'Chặn pinch và vuốt trên tai nghe',
              value: state.touchLocked,
              onChanged: (bool v) =>
                  unawaited(send('touchLock', value: v ? 1 : 0)),
            ),
          ],
        ),
      ),
      const SizedBox(height: 16),
      BudsCard(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            holdSection('Pinch giữ tai trái', state.touchHoldLeft, true),
            const SizedBox(height: 20),
            holdSection('Pinch giữ tai phải', state.touchHoldRight, false),
          ],
        ),
      ),
      const SizedBox(height: 16),
      BudsCard(
        child: Column(
          children: <Widget>[
            budsSwitchRow(
              title: 'Cuộc gọi: pinch hai lần',
              subtitle: 'Trả lời / kết thúc cuộc gọi',
              value: state.callPinch,
              onChanged: (bool v) =>
                  unawaited(send('callPinch', value: v ? 1 : 0)),
            ),
            const SizedBox(height: 20),
            budsSwitchRow(
              title: 'Cuộc gọi: pinch giữ',
              subtitle: 'Từ chối cuộc gọi',
              value: state.callPinchHold,
              onChanged: (bool v) =>
                  unawaited(send('callPinchHold', value: v ? 1 : 0)),
            ),
          ],
        ),
      ),
    ],
  );
}

Widget inEarBody(
  BudsHomeState state,
  Future<void> Function(String, {int value, int left, int right}) send,
) {
  return BudsCard(
    child: budsSwitchRow(
      title: 'Nhận diện đeo tai',
      subtitle: 'Tháo cả hai tai thì tạm dừng nhạc, đeo lại thì phát tiếp',
      value: state.inEarDetection,
      onChanged: (bool v) =>
          unawaited(send('inEar', value: v ? 1 : 0)),
    ),
  );
}

class FindEarbudsBody extends StatefulWidget {
  const FindEarbudsBody({super.key, required this.send});
  final Future<void> Function(String, {int value, int left, int right}) send;

  @override
  State<FindEarbudsBody> createState() => _FindEarbudsBodyState();
}

class _FindEarbudsBodyState extends State<FindEarbudsBody> {
  bool _playing = false;
  bool _muteLeft = false;
  bool _muteRight = false;

  @override
  void dispose() {
    if (_playing) unawaited(widget.send('findStop'));
    super.dispose();
  }

  Future<void> _toggle() async {
    if (_playing) {
      await widget.send('findStop');
    } else {
      await widget.send('findStart');
    }
    if (mounted) setState(() => _playing = !_playing);
  }

  Future<void> _mute() => widget.send(
        'findMute',
        left: _muteLeft ? 1 : 0,
        right: _muteRight ? 1 : 0,
      );

  @override
  Widget build(BuildContext context) {
    return BudsCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          const Text(
            'Không dùng khi đang đeo tai, tiếng phát rất lớn.',
            style: TextStyle(color: Color(0xFFFF9F0A), fontSize: 14),
          ),
          const SizedBox(height: 16),
          GestureDetector(
            onTap: () => unawaited(_toggle()),
            child: Container(
              height: 52,
              alignment: Alignment.center,
              decoration: BoxDecoration(
                color: const Color(0xFF2E7CF6),
                borderRadius: BorderRadius.circular(26),
              ),
              child: Text(
                _playing ? 'Dừng phát tiếng' : 'Phát tiếng tìm tai nghe',
                style: const TextStyle(
                  color: Colors.white,
                  fontSize: 16,
                  fontWeight: FontWeight.w600,
                ),
              ),
            ),
          ),
          if (_playing) ...<Widget>[
            const SizedBox(height: 16),
            budsSwitchRow(
              title: 'Tắt tiếng tai trái',
              subtitle: 'Chỉ phát tiếng tai phải',
              value: _muteLeft,
              onChanged: (bool v) {
                setState(() => _muteLeft = v);
                unawaited(_mute());
              },
            ),
            const SizedBox(height: 12),
            budsSwitchRow(
              title: 'Tắt tiếng tai phải',
              subtitle: 'Chỉ phát tiếng tai trái',
              value: _muteRight,
              onChanged: (bool v) {
                setState(() => _muteRight = v);
                unawaited(_mute());
              },
            ),
          ],
        ],
      ),
    );
  }
}

Widget gamingBody(
  BudsHomeState state,
  Future<void> Function(String, {int value, int left, int right}) send,
) {
  return BudsCard(
    child: budsSwitchRow(
      title: 'Chế độ chơi game',
      subtitle: 'Giảm độ trễ âm thanh khi chơi game',
      value: state.gamingMode,
      onChanged: (bool v) =>
          unawaited(send('gaming', value: v ? 1 : 0)),
    ),
  );
}

Widget notificationsBody(
  BudsHomeState state,
  Future<void> Function(String, {int value, int left, int right}) send,
) {
  return BudsCard(
    child: budsSwitchRow(
      title: 'Thông báo giọng nói',
      subtitle: 'Đọc thông báo là tính năng phía điện thoại (TTS), không qua SPP; tránh bật cùng lúc với Samsung để không đọc hai lần',
      value: state.voiceNotifications,
      onChanged: (bool v) =>
          unawaited(send('voiceNoti', value: v ? 1 : 0)),
    ),
  );
}

Widget aboutBody(
  BudsHomeState state, [
  Future<void> Function(String, {int value, int left, int right})? send,
]) {
  Widget row(String label, String value) => Padding(
        padding: const EdgeInsets.symmetric(vertical: 8),
        child: Row(
          children: <Widget>[
            Expanded(
              child: Text(
                label,
                style: const TextStyle(
                  color: Color(0xFF9E9EA7),
                  fontSize: 15,
                ),
              ),
            ),
            Text(
              value,
              style: const TextStyle(color: Colors.white, fontSize: 15),
            ),
          ],
        ),
      );
  return BudsCard(
    child: Column(
      children: <Widget>[
        row('Model', state.modelName ?? 'Galaxy Buds'),
        row('Tên thiết bị', state.deviceName ?? '--'),
        row('Kết nối', state.sessionConnected ? 'Đã kết nối' : 'Chưa kết nối'),
        const Divider(height: 24, color: Color(0xFF2C2C2E)),
        // REA: rename uses Samsung signature provider/metadata;
        // serial/case version messages unproven, so no fake
        // rows. Rename opens Samsung instead.
        _budsActionRow(
          'Đổi tên tai nghe',
          'Mở ứng dụng Samsung để đổi tên thật',
          () => unawaited(LiveBridgePlatform.openSamsungBudsApp()),
        ),
        if (state.model == 'BUDS3')
          _budsActionRow(
            'Hướng dẫn sử dụng SM-R530',
            'Mở manual chính thức của Samsung',
            () => unawaited(launchUrl(
              Uri.parse(
                  'https://www.samsung.com/m-manual/mod/SM-R530/nos'),
              mode: LaunchMode.externalApplication,
            )),
          ),
        if (state.model == 'BUDS3' && send != null)
          Builder(
            builder: (BuildContext context) => _budsActionRow(
              'Đặt lại tai nghe',
              'Xóa ghép nối và cài đặt, phải ghép lại từ đầu',
              () => unawaited(_confirmReset(context, state, send)),
              danger: true,
            ),
          ),
      ],
    ),
  );
}


Widget _budsActionRow(
  String title,
  String subtitle,
  VoidCallback onTap, {
  bool danger = false,
}) {
  return GestureDetector(
    onTap: onTap,
    behavior: HitTestBehavior.opaque,
    child: Padding(
      padding: const EdgeInsets.symmetric(vertical: 10),
      child: Row(
        children: <Widget>[
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Text(
                  title,
                  style: TextStyle(
                    color: danger
                        ? const Color(0xFFFF453A)
                        : Colors.white,
                    fontSize: 16,
                    fontWeight: FontWeight.w500,
                  ),
                ),
                Text(
                  subtitle,
                  style: const TextStyle(
                    color: Color(0xFF9E9EA7),
                    fontSize: 13,
                  ),
                ),
              ],
            ),
          ),
          const Icon(Icons.chevron_right, color: Color(0xFF9E9EA7)),
        ],
      ),
    ),
  );
}

Future<void> _confirmReset(
  BuildContext context,
  BudsHomeState state,
  Future<void> Function(String, {int value, int left, int right}) send,
) async {
  final int battery = state.batteryCase ??
      state.batteryLeft ??
      state.batteryRight ??
      0;
  final bool allowed = state.sessionConnected && battery >= 15;
  final bool? yes = await showDialog<bool>(
    context: context,
    builder: (BuildContext context) => AlertDialog(
      backgroundColor: const Color(0xFF1C1C1E),
      title: const Text(
        'Đặt lại tai nghe?',
        style: TextStyle(color: Colors.white),
      ),
      content: Text(
        allowed
            ? 'Tai nghe sẽ mất ghép nối và toàn bộ cài đặt, '
                'phải ghép lại từ đầu. Chỉ gửi một lần.'
            : 'Cần đang kết nối và pin từ 15% trở lên '
                '(hiện tại $battery%).',
        style: const TextStyle(color: Color(0xFF9E9EA7)),
      ),
      actions: <Widget>[
        TextButton(
          onPressed: () => Navigator.of(context).pop(false),
          child: const Text('Hủy'),
        ),
        if (allowed)
          TextButton(
            onPressed: () => Navigator.of(context).pop(true),
            child: const Text(
              'Đặt lại',
              style: TextStyle(color: Color(0xFFFF453A)),
            ),
          ),
      ],
    ),
  );
  if (yes == true) await send('resetBuds');
}

/// Round 295 REA audio page (Buds3 SM-R530 proven):
/// Voice detect 122/123, Adaptive EQ 218, sound balance
/// 143 (0..32, center 16), one-earbud noise 111, voice
/// boost + loudness pair 106 gated on ext revision >= 3.
/// 360 audio is phone-side ShtCore, not an SPP toggle, so
/// it is explained, never faked.
Widget audioBody(
  BudsHomeState state,
  Future<void> Function(String, {int value, int left, int right}) send,
) {
  return Column(
    children: <Widget>[
      BudsCard(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            budsSwitchRow(
              title: 'Nhận diện giọng nói',
              subtitle: 'Phát hiện hội thoại, tạm giảm tiếng ồn',
              value: state.voiceDetect,
              onChanged: (bool v) =>
                  unawaited(send('voiceDetect', value: v ? 1 : 0)),
            ),
            if (state.voiceDetect) ...<Widget>[
              const SizedBox(height: 14),
              budsChips(
                options: const <int, String>{
                  0: '5 giây',
                  1: '10 giây',
                  2: '15 giây',
                },
                selected: state.voiceDetectDuration,
                onSelected: (int v) => unawaited(
                    send('voiceDetectDuration', value: v)),
              ),
            ],
            const SizedBox(height: 18),
            budsSwitchRow(
              title: 'Adaptive EQ',
              subtitle: 'Tự cân chỉnh EQ theo tai đeo',
              value: state.adaptiveEq,
              onChanged: (bool v) =>
                  unawaited(send('adaptiveEq', value: v ? 1 : 0)),
            ),
            const SizedBox(height: 18),
            budsSwitchRow(
              title: 'Điều khiển tiếng ồn một tai',
              subtitle: 'Cho phép ANC khi chỉ đeo một tai',
              value: state.oneEarNoise,
              onChanged: (bool v) =>
                  unawaited(send('oneEarNoise', value: v ? 1 : 0)),
            ),
          ],
        ),
      ),
      const SizedBox(height: 16),
      BudsCard(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            const Text(
              'Cân bằng âm thanh trái / phải',
              style: TextStyle(
                color: Colors.white,
                fontSize: 16,
                fontWeight: FontWeight.w500,
              ),
            ),
            _BalanceSlider(
              initial: state.soundBalance,
              send: send,
            ),
            const Row(
              mainAxisAlignment: MainAxisAlignment.spaceBetween,
              children: <Widget>[
                Text('Trái',
                    style: TextStyle(color: Color(0xFF9E9EA7))),
                Text('Giữa',
                    style: TextStyle(color: Color(0xFF9E9EA7))),
                Text('Phải',
                    style: TextStyle(color: Color(0xFF9E9EA7))),
              ],
            ),
          ],
        ),
      ),
      if (state.voiceBoostAvailable) ...<Widget>[
        const SizedBox(height: 16),
        BudsCard(
          child: Column(
            children: <Widget>[
              budsSwitchRow(
                title: 'Tăng giọng nói',
                subtitle: 'Làm rõ giọng trong cuộc gọi',
                value: state.voiceBoost,
                onChanged: (bool v) => unawaited(send(
                  'voiceBoostPair',
                  left: v ? 1 : 0,
                  right: state.loudnessNormalization ? 1 : 0,
                )),
              ),
              const SizedBox(height: 18),
              budsSwitchRow(
                title: 'Chuẩn hóa âm lượng',
                subtitle: 'Giữ âm lượng đều giữa các nội dung',
                value: state.loudnessNormalization,
                onChanged: (bool v) => unawaited(send(
                  'voiceBoostPair',
                  left: state.voiceBoost ? 1 : 0,
                  right: v ? 1 : 0,
                )),
              ),
            ],
          ),
        ),
      ],
      const SizedBox(height: 16),
      const BudsCard(
        child: Text(
          '360 audio chạy bằng thư viện phía điện thoại Samsung '
          '(ShtCore), không phải công tắc trên tai nghe, nên '
          'LiveBridge không giả lập mục này.',
          style: TextStyle(color: Color(0xFF9E9EA7), fontSize: 14),
        ),
      ),
    ],
  );
}

class FitTestBody extends StatefulWidget {
  const FitTestBody({required this.state, required this.send});
  final BudsHomeState state;
  final Future<void> Function(String, {int value, int left, int right})
      send;
  @override
  State<FitTestBody> createState() => _FitTestBodyState();
}

class _FitTestBodyState extends State<FitTestBody> {
  bool _running = false;
  Timer? _timer;

  @override
  void dispose() {
    _timer?.cancel();
    if (_running) unawaited(widget.send('fitTest', value: 0));
    super.dispose();
  }

  Future<void> _start() async {
    setState(() => _running = true);
    await widget.send('fitTest', value: 1);
    // REA: Samsung runs ~4s progress + 5s result timeout.
    // Result frame layout is unproven, so no fake result:
    // stop after the window and log frames for capture.
    _timer = Timer(const Duration(seconds: 9), () {
      unawaited(widget.send('fitTest', value: 0));
      if (mounted) setState(() => _running = false);
    });
  }

  @override
  Widget build(BuildContext context) {
    final bool bothWorn =
        widget.state.wearingLeft && widget.state.wearingRight;
    return BudsCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text(
            bothWorn
                ? 'Đeo cả hai tai, giữ yên nơi ít tiếng ồn rồi bắt đầu.'
                : 'Cần đeo cả hai tai mới kiểm tra được độ vừa.',
            style: const TextStyle(
                color: Color(0xFF9E9EA7), fontSize: 14),
          ),
          const SizedBox(height: 16),
          GestureDetector(
            onTap: bothWorn && !_running
                ? () => unawaited(_start())
                : null,
            child: Container(
              height: 52,
              alignment: Alignment.center,
              decoration: BoxDecoration(
                color: bothWorn
                    ? const Color(0xFF2E7CF6)
                    : const Color(0xFF3A3A3C),
                borderRadius: BorderRadius.circular(26),
              ),
              child: Text(
                _running
                    ? 'Đang kiểm tra, giữ yên...'
                    : 'Bắt đầu kiểm tra độ vừa',
                style: const TextStyle(
                  color: Colors.white,
                  fontSize: 16,
                  fontWeight: FontWeight.w600,
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }
}

Widget seamlessBody(
  BudsHomeState state,
  Future<void> Function(String, {int value, int left, int right}) send,
) {
  return BudsCard(
    child: budsSwitchRow(
      title: 'Kết nối liền mạch',
      subtitle:
          'Cài đặt trên tai nghe; tự chuyển thiết bị còn phụ thuộc tài khoản Samsung và máy kia',
      value: state.seamlessConnection,
      onChanged: (bool v) =>
          unawaited(send('seamless', value: v ? 1 : 0)),
    ),
  );
}

Widget voiceControlsBody(
  BudsHomeState state,
  Future<void> Function(String, {int value, int left, int right}) send,
) {
  return BudsCard(
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        const Text(
          'Bixby và điều khiển giọng nói cần cài đặt, gói ngôn ngữ '
          'và dịch vụ đánh thức của Samsung. LiveBridge không giả '
          'lập công tắc này để tránh lệch trạng thái.',
          style: TextStyle(color: Color(0xFF9E9EA7), fontSize: 14),
        ),
        const SizedBox(height: 16),
        _budsActionRow(
          'Mở ứng dụng Samsung',
          'Cài Bixby / điều khiển giọng nói tại đó',
          () => unawaited(LiveBridgePlatform.openSamsungBudsApp()),
        ),
      ],
    ),
  );
}

Widget tipsBody(
  BudsHomeState state,
  Future<void> Function(String, {int value, int left, int right}) send,
) {
  Widget tip(String title, String body) => Padding(
        padding: const EdgeInsets.only(bottom: 18),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            Text(
              title,
              style: const TextStyle(
                color: Colors.white,
                fontSize: 16,
                fontWeight: FontWeight.w600,
              ),
            ),
            const SizedBox(height: 4),
            Text(
              body,
              style: const TextStyle(
                  color: Color(0xFF9E9EA7), fontSize: 14),
            ),
          ],
        ),
      );
  return BudsCard(
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        tip('Cử chỉ cảm ứng',
            'Pinch phát/tạm dừng, pinch hai lần bài tiếp, pinch ba lần bài trước, vuốt lên/xuống chỉnh âm lượng.'),
        tip('Ghép nối',
            'Mở hộp, giữ nút ghép nối tới khi đèn nhấp nháy rồi chọn tai nghe trong Bluetooth.'),
        if (state.model == 'BUDS3')
          _budsActionRow(
            'Hướng dẫn sử dụng SM-R530',
            'Manual chính thức của Samsung',
            () => unawaited(launchUrl(
              Uri.parse(
                  'https://www.samsung.com/m-manual/mod/SM-R530/nos'),
              mode: LaunchMode.externalApplication,
            )),
          ),
      ],
    ),
  );
}


/// REA: Samsung debounces balance sends (~200 ms); send on
/// release instead of flooding SPP while dragging.
class _BalanceSlider extends StatefulWidget {
  const _BalanceSlider({required this.initial, required this.send});
  final int initial;
  final Future<void> Function(String, {int value, int left, int right})
      send;
  @override
  State<_BalanceSlider> createState() => _BalanceSliderState();
}

class _BalanceSliderState extends State<_BalanceSlider> {
  late double _value = widget.initial.toDouble();
  @override
  Widget build(BuildContext context) {
    return Slider(
      value: _value,
      min: 0,
      max: 32,
      divisions: 32,
      activeColor: const Color(0xFF2E7CF6),
      onChanged: (double v) => setState(() => _value = v),
      onChangeEnd: (double v) =>
          unawaited(widget.send('soundBalance', value: v.round())),
    );
  }
}
