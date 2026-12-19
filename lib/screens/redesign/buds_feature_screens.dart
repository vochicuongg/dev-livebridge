import 'dart:async';

import 'package:flutter/material.dart';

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
      subtitle: 'Báo cho tai nghe sẵn sàng nhận thông báo đọc qua tai nghe',
      value: state.voiceNotifications,
      onChanged: (bool v) =>
          unawaited(send('voiceNoti', value: v ? 1 : 0)),
    ),
  );
}

Widget aboutBody(BudsHomeState state) {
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
      ],
    ),
  );
}
