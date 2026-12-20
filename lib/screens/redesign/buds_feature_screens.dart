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
  bool enabled = true,
}) {
  return Row(
    children: <Widget>[
      Expanded(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            Text(
              title,
              style: TextStyle(
                color: enabled ? Colors.white : const Color(0xFF636366),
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
        onChanged: enabled ? onChanged : null,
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
      3: 'Phiên dịch',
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
                  'Nhấn: phát/tạm dừng • Nhấn hai lần: bài tiếp theo • '
                  'Nhấn ba lần: bài trước • Vuốt lên/xuống: âm lượng',
              value: state.mediaControls,
              onChanged: (bool v) =>
                  unawaited(send('mediaControls', value: v ? 1 : 0)),
            ),
            const SizedBox(height: 20),
            budsSwitchRow(
              title: 'Khóa cảm ứng',
              subtitle: 'Chặn thao tác nhấn và vuốt trên tai nghe',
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
            holdSection('Nhấn giữ tai trái', state.touchHoldLeft, true),
            const SizedBox(height: 20),
            holdSection('Nhấn giữ tai phải', state.touchHoldRight, false),
          ],
        ),
      ),
      const SizedBox(height: 16),
      BudsCard(
        child: Column(
          children: <Widget>[
            budsSwitchRow(
              title: 'Cuộc gọi: nhấn hai lần',
              subtitle: 'Trả lời / kết thúc cuộc gọi',
              value: state.callPinch,
              onChanged: (bool v) =>
                  unawaited(send('callPinch', value: v ? 1 : 0)),
            ),
            const SizedBox(height: 20),
            budsSwitchRow(
              title: 'Cuộc gọi: nhấn giữ',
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

/// Round 296: Find my earbuds, Samsung style. Ringing and
/// per-ear mute come from native state (findRinging /
/// findMuteLeft / findMuteRight), never from local guesses,
/// so leaving and re-entering shows the real state. Phone
/// volume handling stays on the native side.
class FindEarbudsBody extends StatefulWidget {
  const FindEarbudsBody({super.key, required this.state, required this.send});
  final BudsHomeState state;
  final Future<void> Function(String, {int value, int left, int right}) send;

  @override
  State<FindEarbudsBody> createState() => _FindEarbudsBodyState();
}

class _FindEarbudsBodyState extends State<FindEarbudsBody> {
  bool _busy = false;

  @override
  void dispose() {
    // Only stop a ring that is really running; leaving the
    // page while idle must not send anything.
    if (widget.state.findRinging) {
      unawaited(() async {
        try {
          await widget.send('findStop');
        } catch (_) {}
      }());
    }
    super.dispose();
  }

  Future<void> _start() async {
    if (_busy) return;
    // Samsung warns before ringing earbuds that are being
    // worn: the find sound is very loud in-ear.
    if (widget.state.wearingLeft || widget.state.wearingRight) {
      final bool? yes = await showDialog<bool>(
        context: context,
        builder: (BuildContext context) => AlertDialog(
          backgroundColor: const Color(0xFF1C1C1E),
          title: const Text(
            'Phát tiếng tìm tai nghe?',
            style: TextStyle(color: Colors.white),
          ),
          content: const Text(
            'Bạn đang đeo tai nghe. Âm thanh phát ra rất lớn '
            'và có thể làm đau tai. Hãy tháo tai nghe trước '
            'khi phát tiếng.',
            style: TextStyle(color: Color(0xFF9E9EA7)),
          ),
          actions: <Widget>[
            TextButton(
              onPressed: () => Navigator.of(context).pop(false),
              child: const Text('Hủy'),
            ),
            TextButton(
              onPressed: () => Navigator.of(context).pop(true),
              child: const Text(
                'Vẫn phát tiếng',
                style: TextStyle(color: Color(0xFFFF9F0A)),
              ),
            ),
          ],
        ),
      );
      if (yes != true || !mounted) return;
    }
    setState(() => _busy = true);
    try {
      await widget.send('findStart');
    } catch (_) {
      // State stays as native reports it.
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _stop() async {
    if (_busy) return;
    setState(() => _busy = true);
    try {
      await widget.send('findStop');
    } catch (_) {
      // State stays as native reports it.
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _mute({bool? left, bool? right}) async {
    try {
      await widget.send(
        'findMute',
        left: (left ?? widget.state.findMuteLeft) ? 1 : 0,
        right: (right ?? widget.state.findMuteRight) ? 1 : 0,
      );
    } catch (_) {
      // Switches reflect native state, so a failed send
      // simply leaves them where they were.
    }
  }

  @override
  Widget build(BuildContext context) {
    final BudsHomeState state = widget.state;
    final bool ringing = state.findRinging;
    final bool anyConnected =
        state.connectedLeft || state.connectedRight || state.sessionConnected;
    return BudsCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          const Text(
            'Âm thanh phát ra rất lớn. Không đeo tai nghe '
            'khi đang tìm.',
            style: TextStyle(color: Color(0xFFFF9F0A), fontSize: 14),
          ),
          const SizedBox(height: 16),
          GestureDetector(
            onTap: _busy || (!ringing && !anyConnected)
                ? null
                : () => unawaited(ringing ? _stop() : _start()),
            child: Container(
              height: 52,
              alignment: Alignment.center,
              decoration: BoxDecoration(
                color: ringing || anyConnected
                    ? const Color(0xFF2E7CF6)
                    : const Color(0xFF3A3A3C),
                borderRadius: BorderRadius.circular(26),
              ),
              child: Text(
                ringing ? 'Dừng' : 'Phát tiếng',
                style: const TextStyle(
                  color: Colors.white,
                  fontSize: 16,
                  fontWeight: FontWeight.w600,
                ),
              ),
            ),
          ),
          if (ringing) ...<Widget>[
            const SizedBox(height: 16),
            budsSwitchRow(
              title: 'Tắt tiếng tai trái',
              subtitle: state.connectedLeft
                  ? 'Chỉ phát tiếng tai phải'
                  : 'Tai trái đã ngắt kết nối',
              value: state.findMuteLeft,
              enabled: state.connectedLeft,
              onChanged: (bool v) => unawaited(_mute(left: v)),
            ),
            const SizedBox(height: 12),
            budsSwitchRow(
              title: 'Tắt tiếng tai phải',
              subtitle: state.connectedRight
                  ? 'Chỉ phát tiếng tai trái'
                  : 'Tai phải đã ngắt kết nối',
              value: state.findMuteRight,
              enabled: state.connectedRight,
              onChanged: (bool v) => unawaited(_mute(right: v)),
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


Future<void> _openSamsung(BuildContext context) async {
  final bool ok = await LiveBridgePlatform.openSamsungBudsApp();
  if (!ok && context.mounted) {
    ScaffoldMessenger.of(context).showSnackBar(
      const SnackBar(
        content: Text('Không mở được ứng dụng Samsung'),
      ),
    );
  }
}

Future<void> _renameBuds(
  BuildContext context,
  BudsHomeState state,
) async {
  final TextEditingController controller =
      TextEditingController(text: state.deviceName ?? '');
  controller.selection = TextSelection(
    baseOffset: 0,
    extentOffset: controller.text.length,
  );
  final String? name = await showDialog<String>(
    context: context,
    builder: (BuildContext dialogContext) => AlertDialog(
      backgroundColor: const Color(0xFF1C1C1E),
      title: const Text(
        'Đổi tên tai nghe',
        style: TextStyle(color: Colors.white),
      ),
      content: TextField(
        controller: controller,
        autofocus: true,
        maxLength: 51,
        style: const TextStyle(color: Colors.white),
        decoration: const InputDecoration(
          hintText: 'Tên tai nghe',
          hintStyle: TextStyle(color: Color(0xFF9E9EA7)),
        ),
        onSubmitted: (String v) =>
            Navigator.of(dialogContext).pop(v.trim()),
      ),
      actions: <Widget>[
        TextButton(
          onPressed: () => Navigator.of(dialogContext).pop(),
          child: const Text('Hủy'),
        ),
        TextButton(
          onPressed: () => Navigator.of(dialogContext)
              .pop(controller.text.trim()),
          child: const Text('Đổi tên'),
        ),
      ],
    ),
  );
  if (name == null || name.isEmpty || !context.mounted) return;
  final ({bool ok, String message}) result =
      await LiveBridgePlatform.renameBuds(name);
  if (!context.mounted) return;
  // Round 305: a rename failure only reports; it must not
  // yank the user into the Samsung app unasked.
  ScaffoldMessenger.of(context).showSnackBar(
    SnackBar(content: Text(result.message)),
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
        Builder(
          builder: (BuildContext context) => _budsActionRow(
            'Đổi tên tai nghe',
            state.deviceName ?? 'Đặt tên mới cho tai nghe',
            () => unawaited(_renameBuds(context, state)),
          ),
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

/// Round 296: Earbud fit test, Samsung style.
/// READY (quiet place, per-ear in-ear status, Start only
/// when both earbuds are connected and worn) -> CHECKING
/// (4 s progress, keep earbuds in, Stop; a result arriving
/// early is held until the progress finishes, then up to
/// 5 s more waiting) -> RESULT (good/poor per ear, Retry).
/// A fresh result is recognised by fitResultAtMs changing
/// from the value captured at Start, so a stale result
/// from an earlier test is never shown. Value 2 means the
/// surroundings were too noisy. fitTest 0 is sent exactly
/// once when the test ends: result, timeout, Stop, ear
/// removed, or leaving the page. No result is ever faked:
/// on timeout the page returns to READY with a message.
enum _FitPhase { ready, checking, result }

class FitTestBody extends StatefulWidget {
  const FitTestBody({super.key, required this.state, required this.send});
  final BudsHomeState state;
  final Future<void> Function(String, {int value, int left, int right})
      send;
  @override
  State<FitTestBody> createState() => _FitTestBodyState();
}

class _FitTestBodyState extends State<FitTestBody>
    with SingleTickerProviderStateMixin {
  _FitPhase _phase = _FitPhase.ready;
  late final AnimationController _progress;
  Timer? _holdTimer;
  Timer? _timeoutTimer;
  DateTime? _startedAt;
  int _baselineAtMs = 0;
  int? _pendingLeft;
  int? _pendingRight;
  int _resultLeft = -1;
  int _resultRight = -1;
  bool _progressDone = false;
  bool _testActive = false;
  String? _message;

  @override
  void initState() {
    super.initState();
    _progress = AnimationController(
      vsync: this,
      duration: const Duration(seconds: 4),
    );
  }

  bool get _bothReady =>
      widget.state.connectedLeft &&
      widget.state.connectedRight &&
      widget.state.wearingLeft &&
      widget.state.wearingRight;

  @override
  void didUpdateWidget(FitTestBody oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (_phase != _FitPhase.checking) return;
    if (!_bothReady) {
      // Deferred: didUpdateWidget runs inside the parent's
      // build, and rechecking next frame also rides out a
      // one-frame wearing flicker.
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted && _phase == _FitPhase.checking && !_bothReady) {
          _endTest(
            message:
                'Tai nghe đã bị tháo ra nên kiểm tra đã dừng. '
                'Đeo lại cả hai tai rồi thử lại.',
          );
        }
      });
      return;
    }
    final BudsHomeState state = widget.state;
    // Only a result stamped after Start counts; the stamp
    // captured at Start marks everything older as stale.
    if (state.fitResultAtMs == _baselineAtMs) return;
    final int left = state.fitResultLeft;
    final int right = state.fitResultRight;
    final bool noisy = left == 2 || right == 2;
    final bool complete =
        (left == 0 || left == 1) && (right == 0 || right == 1);
    if (!noisy && !complete) return; // partial, keep waiting
    _pendingLeft = left;
    _pendingRight = right;
    final DateTime? started = _startedAt;
    if (started != null &&
        DateTime.now().difference(started) >=
            const Duration(seconds: 4)) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) _showPending();
      });
    }
    // Otherwise the 4 s hold timer shows it when the
    // progress finishes, like Samsung.
  }

  @override
  void dispose() {
    _holdTimer?.cancel();
    _timeoutTimer?.cancel();
    _progress.dispose();
    _sendStopOnce();
    super.dispose();
  }

  void _sendStopOnce() {
    if (!_testActive) return;
    _testActive = false;
    unawaited(() async {
      try {
        await widget.send('fitTest', value: 0);
      } catch (_) {}
    }());
  }

  Future<void> _start() async {
    if (_phase == _FitPhase.checking || !_bothReady) return;
    setState(() {
      _phase = _FitPhase.checking;
      _message = null;
      _pendingLeft = null;
      _pendingRight = null;
      _progressDone = false;
      _baselineAtMs = widget.state.fitResultAtMs;
      _startedAt = DateTime.now();
      _testActive = true;
    });
    _progress
      ..reset()
      ..forward();
    _holdTimer?.cancel();
    _holdTimer = Timer(const Duration(seconds: 4), () {
      if (!mounted || _phase != _FitPhase.checking) return;
      if (_pendingLeft != null) {
        _showPending();
      } else {
        setState(() => _progressDone = true);
      }
    });
    _timeoutTimer?.cancel();
    _timeoutTimer = Timer(const Duration(seconds: 9), () {
      if (!mounted || _phase != _FitPhase.checking) return;
      if (_pendingLeft != null) {
        _showPending();
      } else {
        _endTest(
          message:
              'Chưa nhận được kết quả kiểm tra. '
              'Hãy thử lại ở nơi yên tĩnh hơn.',
        );
      }
    });
    try {
      await widget.send('fitTest', value: 1);
    } catch (_) {
      if (mounted && _phase == _FitPhase.checking) {
        _endTest(message: 'Không bắt đầu được kiểm tra. Hãy thử lại.');
      }
    }
  }

  /// Ends the test without a result: back to READY.
  void _endTest({String? message}) {
    _holdTimer?.cancel();
    _timeoutTimer?.cancel();
    _progress.stop();
    _sendStopOnce();
    if (!mounted) return;
    setState(() {
      _phase = _FitPhase.ready;
      _pendingLeft = null;
      _pendingRight = null;
      _message = message;
    });
  }

  void _showPending() {
    if (!mounted || _phase != _FitPhase.checking || _pendingLeft == null) {
      return;
    }
    final int left = _pendingLeft!;
    final int right = _pendingRight!;
    _holdTimer?.cancel();
    _timeoutTimer?.cancel();
    _progress.stop();
    _sendStopOnce();
    if (left == 2 || right == 2) {
      setState(() {
        _phase = _FitPhase.ready;
        _pendingLeft = null;
        _pendingRight = null;
        _message =
            'Môi trường xung quanh quá ồn nên chưa kiểm tra '
            'được. Hãy thử lại ở nơi yên tĩnh hơn.';
      });
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (!mounted) return;
        unawaited(showDialog<void>(
          context: context,
          builder: (BuildContext context) => AlertDialog(
            backgroundColor: const Color(0xFF1C1C1E),
            title: const Text(
              'Môi trường quá ồn',
              style: TextStyle(color: Colors.white),
            ),
            content: const Text(
              'Tiếng ồn xung quanh quá lớn nên chưa kiểm tra '
              'được độ vừa tai. Hãy đến nơi yên tĩnh hơn rồi '
              'thử lại.',
              style: TextStyle(color: Color(0xFF9E9EA7)),
            ),
            actions: <Widget>[
              TextButton(
                onPressed: () => Navigator.of(context).pop(),
                child: const Text('Đã hiểu'),
              ),
            ],
          ),
        ));
      });
      return;
    }
    setState(() {
      _phase = _FitPhase.result;
      _resultLeft = left;
      _resultRight = right;
      _pendingLeft = null;
      _pendingRight = null;
    });
  }

  String get _resultTitle {
    final bool leftGood = _resultLeft == 1;
    final bool rightGood = _resultRight == 1;
    if (leftGood && rightGood) return 'Đeo vừa cả hai tai';
    if (leftGood) return 'Tai phải chưa vừa';
    if (rightGood) return 'Tai trái chưa vừa';
    return 'Cả hai tai đều chưa vừa';
  }

  Widget _earStatus(String label, bool connected, bool wearing) {
    return Opacity(
      opacity: wearing ? 1 : 0.35,
      child: Column(
        children: <Widget>[
          const Icon(Icons.earbuds, color: Colors.white, size: 44),
          const SizedBox(height: 8),
          Text(
            label,
            style: const TextStyle(
              color: Colors.white,
              fontSize: 15,
              fontWeight: FontWeight.w600,
            ),
          ),
          const SizedBox(height: 2),
          Text(
            !connected
                ? 'Đã ngắt kết nối'
                : wearing
                    ? 'Đang đeo'
                    : 'Chưa đeo',
            style: const TextStyle(
              color: Color(0xFF9E9EA7),
              fontSize: 13,
            ),
          ),
        ],
      ),
    );
  }

  Widget _earResult(String label, int result) {
    final bool good = result == 1;
    return Expanded(
      child: Column(
        children: <Widget>[
          Icon(
            good ? Icons.check_circle : Icons.error,
            color: good
                ? const Color(0xFF2E7CF6)
                : const Color(0xFFFF9F0A),
            size: 44,
          ),
          const SizedBox(height: 8),
          Text(
            label,
            style: const TextStyle(
              color: Colors.white,
              fontSize: 15,
              fontWeight: FontWeight.w600,
            ),
          ),
          const SizedBox(height: 2),
          Text(
            good ? 'Vừa tai' : 'Chưa vừa',
            style: TextStyle(
              color: good
                  ? const Color(0xFF2E7CF6)
                  : const Color(0xFFFF9F0A),
              fontSize: 14,
              fontWeight: FontWeight.w600,
            ),
          ),
        ],
      ),
    );
  }

  Widget _button(String label, VoidCallback? onTap, {bool primary = true}) {
    return GestureDetector(
      onTap: onTap,
      child: Container(
        height: 52,
        alignment: Alignment.center,
        decoration: BoxDecoration(
          color: onTap == null
              ? const Color(0xFF3A3A3C)
              : primary
                  ? const Color(0xFF2E7CF6)
                  : const Color(0xFF3A3A3C),
          borderRadius: BorderRadius.circular(26),
        ),
        child: Text(
          label,
          style: TextStyle(
            color: onTap == null ? const Color(0xFF9E9EA7) : Colors.white,
            fontSize: 16,
            fontWeight: FontWeight.w600,
          ),
        ),
      ),
    );
  }

  Widget _earsRow() {
    final BudsHomeState state = widget.state;
    return Row(
      children: <Widget>[
        Expanded(
          child: _earStatus(
              'Tai trái', state.connectedLeft, state.wearingLeft),
        ),
        Expanded(
          child: _earStatus(
              'Tai phải', state.connectedRight, state.wearingRight),
        ),
      ],
    );
  }

  @override
  Widget build(BuildContext context) {
    switch (_phase) {
      case _FitPhase.ready:
        return BudsCard(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              const Text(
                'Tìm nơi yên tĩnh, đeo cả hai tai nghe rồi '
                'bắt đầu kiểm tra.',
                style: TextStyle(
                  color: Color(0xFF9E9EA7),
                  fontSize: 14,
                ),
              ),
              const SizedBox(height: 24),
              _earsRow(),
              if (_message != null) ...<Widget>[
                const SizedBox(height: 20),
                Text(
                  _message!,
                  style: const TextStyle(
                    color: Color(0xFFFF9F0A),
                    fontSize: 14,
                  ),
                ),
              ],
              const SizedBox(height: 24),
              _button(
                'Bắt đầu',
                _bothReady ? () => unawaited(_start()) : null,
              ),
            ],
          ),
        );
      case _FitPhase.checking:
        return BudsCard(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Text(
                _progressDone
                    ? 'Đang chờ kết quả...'
                    : 'Giữ nguyên tai nghe trong tai và giữ yên '
                        'trong giây lát.',
                style: const TextStyle(
                  color: Color(0xFF9E9EA7),
                  fontSize: 14,
                ),
              ),
              const SizedBox(height: 24),
              _earsRow(),
              const SizedBox(height: 24),
              AnimatedBuilder(
                animation: _progress,
                builder: (BuildContext context, Widget? child) =>
                    ClipRRect(
                  borderRadius: BorderRadius.circular(3),
                  child: LinearProgressIndicator(
                    value: _progress.value,
                    minHeight: 6,
                    backgroundColor: const Color(0xFF3A3A3C),
                    valueColor: const AlwaysStoppedAnimation<Color>(
                      Color(0xFF2E7CF6),
                    ),
                  ),
                ),
              ),
              const SizedBox(height: 24),
              _button('Dừng', () => _endTest(), primary: false),
            ],
          ),
        );
      case _FitPhase.result:
        final bool anyPoor = _resultLeft != 1 || _resultRight != 1;
        return BudsCard(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Text(
                _resultTitle,
                style: const TextStyle(
                  color: Colors.white,
                  fontSize: 20,
                  fontWeight: FontWeight.w600,
                ),
              ),
              const SizedBox(height: 24),
              Row(
                children: <Widget>[
                  _earResult('Tai trái', _resultLeft),
                  _earResult('Tai phải', _resultRight),
                ],
              ),
              if (anyPoor) ...<Widget>[
                const SizedBox(height: 20),
                const Text(
                  'Hãy xoay nhẹ tai nghe hoặc đổi đầu tai khác '
                  'kích cỡ rồi kiểm tra lại.',
                  style: TextStyle(
                    color: Color(0xFF9E9EA7),
                    fontSize: 14,
                  ),
                ),
              ],
              const SizedBox(height: 24),
              _button(
                'Kiểm tra lại',
                _bothReady ? () => unawaited(_start()) : null,
              ),
              const SizedBox(height: 12),
              _button(
                'Xong',
                () => setState(() => _phase = _FitPhase.ready),
                primary: false,
              ),
            ],
          ),
        );
    }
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
        Builder(
          builder: (BuildContext context) => _budsActionRow(
            'Mở ứng dụng Samsung',
            'Cài Bixby / điều khiển giọng nói tại đó',
            () => unawaited(_openSamsung(context)),
          ),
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
            'Nhấn để phát/tạm dừng, nhấn hai lần để chuyển bài '
            'tiếp theo, nhấn ba lần để về bài trước, vuốt '
            'lên/xuống để chỉnh âm lượng.'),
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
