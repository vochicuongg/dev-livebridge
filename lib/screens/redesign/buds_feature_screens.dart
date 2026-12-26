import 'dart:async';

import 'package:flutter/material.dart';
import 'package:url_launcher/url_launcher.dart';

import '../../platform/livebridge_platform.dart';
import 'buds_official_image.dart';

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
    this.requiredFeatures = const <String>{},
  });

  final String title;
  final BudsHomeState initial;
  // Round 583: catalog features this page needs. If the
  // model/simulator changes under an open page, or a
  // required feature disappears, the page closes itself
  // instead of showing another model's controls.
  final Set<String> requiredFeatures;
  final Widget Function(
    BudsHomeState state,
    Future<BudsHomeState> Function(String, {int value, int left, int right})
    send,
  )
  builder;

  @override
  State<BudsFeatureScreen> createState() => _BudsFeatureScreenState();
}

/// One-shot actions have no persisted desired state; every
/// other command is a setting native persists and reapplies
/// on reconnect (Round 583), so feedback can say so.
const Set<String> budsOneShotCommands = <String>{
  'findStart',
  'findStop',
  'findMute',
  'findMuteLeft',
  'findMuteRight',
  'fitTest',
  'resetBuds',
  'bladeLightsOff',
  'gyroCalibration',
  'neckCalibration',
};

/// Round 614: feedback for a feature command that did not
/// reach the buds. "Saved, applies on reconnect" is only
/// honest when native really persisted the setting
/// (featureCommandSaved); a refused command — feature not
/// in this model's catalog, e.g. touch lock on a pinch
/// model — saved nothing and must say so.
String? budsFeatureCommandFeedback(String command, BudsHomeState s) {
  final bool oneShot = budsOneShotCommands.contains(command);
  if (s.simulatorEnabled && oneShot) {
    return 'Đang giả lập: lệnh này không gửi tới tai nghe thật.';
  }
  if (s.featureCommandSent) return null;
  if (oneShot) {
    return 'Chưa gửi được lệnh tới tai nghe. Kiểm tra kết nối rồi thử lại.';
  }
  if (s.featureCommandSaved) {
    return 'Đã lưu cài đặt, sẽ áp dụng khi tai nghe kết nối lại.';
  }
  return 'Cài đặt này không áp dụng cho tai nghe đang kết nối '
      'nên chưa được lưu.';
}

class _BudsFeatureScreenState extends State<BudsFeatureScreen> {
  late BudsHomeState _state = widget.initial;
  StreamSubscription<BudsHomeState>? _events;
  bool _closing = false;
  Future<void> _sendQueue = Future<void>.value();

  void _maybeCloseForModelChange(BudsHomeState s) {
    if (_closing || !mounted) return;
    final bool modelChanged =
        s.model != widget.initial.model ||
        s.simulatorEnabled != widget.initial.simulatorEnabled;
    final bool featureGone = !widget.requiredFeatures.every(s.hasFeature);
    if (!modelChanged && !featureGone) return;
    _closing = true;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) Navigator.of(context).maybePop();
    });
  }

  @override
  void initState() {
    super.initState();
    _events = LiveBridgePlatform.budsHomeEvents().listen((BudsHomeState s) {
      if (!mounted) return;
      setState(() => _state = s);
      _maybeCloseForModelChange(s);
    }, onError: (_) {});
  }

  @override
  void dispose() {
    _events?.cancel();
    super.dispose();
  }

  Future<BudsHomeState> _send(
    String command, {
    int value = 0,
    int left = 0,
    int right = 0,
  }) {
    // Round 583: serialize feature commands so a second tap
    // never races the first tap's persist/reply; paired
    // controls additionally send single-side commands and
    // native merges the untouched side from persisted state.
    final Future<BudsHomeState> result = _sendQueue.then((_) async {
      final BudsHomeState s = await LiveBridgePlatform.budsFeatureCommand(
        command,
        value: value,
        left: left,
        right: right,
      );
      if (mounted) {
        setState(() => _state = s);
        _feedback(command, s);
        _maybeCloseForModelChange(s);
      }
      return s;
    });
    _sendQueue = result.then<void>((_) {}, onError: (_) {});
    return result;
  }

  void _feedback(String command, BudsHomeState s) {
    final String? message = budsFeatureCommandFeedback(command, s);
    if (message == null) return;
    ScaffoldMessenger.of(
      context,
    ).showSnackBar(SnackBar(content: Text(message)));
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
              style: const TextStyle(color: Color(0xFF9E9EA7), fontSize: 13),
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
Map<int, String> touchHoldActions(BudsHomeState state) {
  final bool pinch =
      state.touchProfile == 'PINCH' || state.touchProfile == 'PINCH_BUDS4';
  if (pinch) {
    return <int, String>{
      2: 'Điều khiển tiếng ồn',
      1: 'Trợ lý giọng nói',
      if (state.interpreterAvailable) 3: 'Phiên dịch',
      if (state.mindfulnessAvailable) 4: 'Mindfulness',
      if (state.spotifyAvailable) 5: 'Spotify',
    };
  }
  // Tap generations: hold codes are assistant / noise /
  // volume / Spotify. Original Buds assistant is code 0,
  // so it has no separate hold-off state.
  return switch (state.model) {
    'BUDS' => <int, String>{
      0: 'Trợ lý giọng nói',
      1: 'Ambient nhanh',
      2: 'Âm lượng',
      3: 'Ambient',
      if (state.spotifyAvailable) 4: 'Spotify',
    },
    'BUDS_LIVE' => <int, String>{
      1: 'Trợ lý giọng nói',
      2: 'ANC',
      3: 'Âm lượng',
      if (state.spotifyAvailable) 4: 'Spotify',
    },
    _ => <int, String>{
      1: 'Trợ lý giọng nói',
      2: state.model == 'BUDS_PLUS' ? 'Ambient' : 'Điều khiển tiếng ồn',
      3: 'Âm lượng',
      if (state.spotifyAvailable) 4: 'Spotify',
    },
  };
}

Widget touchControlsBody(
  BudsHomeState state,
  Future<BudsHomeState> Function(String, {int value, int left, int right}) send,
) {
  final Map<int, String> actions = touchHoldActions(state);
  Widget holdSection(String title, int selected, bool isLeft) {
    final bool pinch =
        state.touchProfile == 'PINCH' || state.touchProfile == 'PINCH_BUDS4';
    final bool originalBuds = state.model == 'BUDS';
    final bool on = originalBuds || selected > 0;
    final int defaultAction = pinch
        ? 2
        : originalBuds
        ? 1
        : 2;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        budsSwitchRow(
          title: title,
          // Original Buds code 0 is assistant, not off, so
          // its hold cannot be switched off; show the action
          // chips with a disabled switch instead of fake off.
          subtitle: originalBuds
              ? '${actions[selected] ?? 'Chưa đặt'} • luôn bật'
              : on
              ? (actions[selected] ?? 'Chưa đặt')
              : 'Tắt',
          value: on,
          enabled: !originalBuds,
          onChanged: (bool v) => unawaited(
            send(
              isLeft ? 'touchHoldLeft' : 'touchHoldRight',
              value: v ? defaultAction : 0,
            ),
          ),
        ),
        if (on) ...<Widget>[
          const SizedBox(height: 12),
          budsChips(
            options: actions,
            selected: selected,
            onSelected: (int v) => unawaited(
              send(isLeft ? 'touchHoldLeft' : 'touchHoldRight', value: v),
            ),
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
                  state.touchProfile == 'PINCH' ||
                      state.touchProfile == 'PINCH_BUDS4'
                  ? 'Bóp: phát/tạm dừng • Bóp hai lần: bài tiếp theo • '
                        'Bóp ba lần: bài trước • Vuốt lên/xuống: âm lượng'
                  : 'Chạm: phát/tạm dừng • Chạm hai lần: bài tiếp theo • '
                        'Chạm ba lần: bài trước',
              value: state.mediaControls,
              onChanged: (bool v) =>
                  unawaited(send('mediaControls', value: v ? 1 : 0)),
            ),
            if (state.hasFeature('TOUCH_LOCK')) ...<Widget>[
              const SizedBox(height: 20),
              budsSwitchRow(
                title: 'Khóa cảm ứng',
                subtitle: 'Chặn thao tác cảm ứng trên tai nghe',
                value: state.touchLocked,
                onChanged: (bool v) =>
                    unawaited(send('touchLock', value: v ? 1 : 0)),
              ),
            ],
          ],
        ),
      ),
      const SizedBox(height: 16),
      BudsCard(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            holdSection('Giữ tai trái', state.touchHoldLeft, true),
            const SizedBox(height: 20),
            holdSection('Giữ tai phải', state.touchHoldRight, false),
          ],
        ),
      ),
      if (state.hasFeature('TOUCH_CALL_CONTROLS')) ...<Widget>[
        const SizedBox(height: 16),
        BudsCard(
          child: Column(
            children: <Widget>[
              budsSwitchRow(
                title: 'Cuộc gọi: chạm/bóp hai lần',
                subtitle: 'Trả lời / kết thúc cuộc gọi',
                value: state.callPinch,
                onChanged: (bool v) =>
                    unawaited(send('callPinch', value: v ? 1 : 0)),
              ),
              const SizedBox(height: 20),
              budsSwitchRow(
                title: 'Cuộc gọi: giữ',
                subtitle: 'Từ chối cuộc gọi',
                value: state.callPinchHold,
                onChanged: (bool v) =>
                    unawaited(send('callPinchHold', value: v ? 1 : 0)),
              ),
            ],
          ),
        ),
      ],
    ],
  );
}

Widget inEarBody(
  BudsHomeState state,
  Future<BudsHomeState> Function(String, {int value, int left, int right}) send,
) {
  return BudsCard(
    child: budsSwitchRow(
      title: 'Nhận diện đeo tai',
      subtitle: 'Tháo cả hai tai thì tạm dừng nhạc, đeo lại thì phát tiếp',
      value: state.inEarDetection,
      onChanged: (bool v) => unawaited(send('inEar', value: v ? 1 : 0)),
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
  final Future<BudsHomeState> Function(String, {int value, int left, int right})
  send;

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
      // Single-side command: native merges the other ear
      // from live state, never from this stale closure.
      await widget.send(
        left != null ? 'findMuteLeft' : 'findMuteRight',
        value: (left ?? right ?? false) ? 1 : 0,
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
  Future<BudsHomeState> Function(String, {int value, int left, int right}) send,
) {
  return BudsCard(
    child: budsSwitchRow(
      title: 'Chế độ chơi game',
      subtitle: 'Giảm độ trễ âm thanh khi chơi game',
      value: state.gamingMode,
      onChanged: (bool v) => unawaited(send('gaming', value: v ? 1 : 0)),
    ),
  );
}

Future<void> _renameBuds(BuildContext context, BudsHomeState state) async {
  final TextEditingController controller = TextEditingController(
    text: state.deviceName ?? '',
  );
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
        onSubmitted: (String v) => Navigator.of(dialogContext).pop(v.trim()),
      ),
      actions: <Widget>[
        TextButton(
          onPressed: () => Navigator.of(dialogContext).pop(),
          child: const Text('Hủy'),
        ),
        TextButton(
          onPressed: () =>
              Navigator.of(dialogContext).pop(controller.text.trim()),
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
  ScaffoldMessenger.of(
    context,
  ).showSnackBar(SnackBar(content: Text(result.message)));
}

Widget aboutBody(
  BudsHomeState state, [
  Future<BudsHomeState> Function(String, {int value, int left, int right})?
  send,
]) {
  Widget row(String label, String value) => Padding(
    padding: const EdgeInsets.symmetric(vertical: 8),
    child: Row(
      children: <Widget>[
        Expanded(
          child: Text(
            label,
            style: const TextStyle(color: Color(0xFF9E9EA7), fontSize: 15),
          ),
        ),
        Text(value, style: const TextStyle(color: Colors.white, fontSize: 15)),
      ],
    ),
  );
  return BudsCard(
    child: Column(
      children: <Widget>[
        row('Model', state.modelName ?? 'Galaxy Buds'),
        if (state.manualCode != null) row('Mã model', state.manualCode!),
        row('Tên thiết bị', state.deviceName ?? '--'),
        row('Kết nối', state.sessionConnected ? 'Đã kết nối' : 'Chưa kết nối'),
        const Divider(height: 24, color: Color(0xFF2C2C2E)),
        // REA: rename uses Samsung signature provider/metadata;
        // serial/case version messages unproven, so no fake
        // rows. Rename opens Samsung instead.
        if (state.hasFeature('RENAME'))
          Builder(
            builder: (BuildContext context) => _budsActionRow(
              'Đổi tên tai nghe',
              state.deviceName ?? 'Đặt tên mới cho tai nghe',
              () => unawaited(_renameBuds(context, state)),
            ),
          ),
        if (state.manualCode != null)
          _budsActionRow(
            'Hướng dẫn sử dụng ${state.manualCode}',
            'Mở manual chính thức của Samsung',
            () => unawaited(
              launchUrl(
                Uri.parse(
                  'https://www.samsung.com/m-manual/mod/${state.manualCode}/nos',
                ),
                mode: LaunchMode.externalApplication,
              ),
            ),
          ),
        if (state.hasFeature('RESET') && send != null)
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
                    color: danger ? const Color(0xFFFF453A) : Colors.white,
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
  Future<BudsHomeState> Function(String, {int value, int left, int right}) send,
) async {
  final int battery =
      state.batteryCase ?? state.batteryLeft ?? state.batteryRight ?? 0;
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
  Future<BudsHomeState> Function(String, {int value, int left, int right}) send,
) {
  final List<Widget> cards = <Widget>[];
  final List<Widget> switches = <Widget>[];
  void addSwitch(Widget row) {
    if (switches.isNotEmpty) {
      switches.add(const SizedBox(height: 18));
    }
    switches.add(row);
  }

  if (state.hasFeature('VOICE_DETECT')) {
    addSwitch(
      Column(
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
              onSelected: (int v) =>
                  unawaited(send('voiceDetectDuration', value: v)),
            ),
          ],
        ],
      ),
    );
  }
  if (state.hasFeature('ADAPTIVE_EQ')) {
    addSwitch(
      budsSwitchRow(
        title: 'Adaptive EQ',
        subtitle: 'Tự cân chỉnh EQ theo tai đeo',
        value: state.adaptiveEq,
        onChanged: (bool v) => unawaited(send('adaptiveEq', value: v ? 1 : 0)),
      ),
    );
  }
  if (state.hasFeature('ONE_EAR_NOISE')) {
    addSwitch(
      budsSwitchRow(
        title: 'Điều khiển tiếng ồn một tai',
        subtitle: 'Cho phép ANC khi chỉ đeo một tai',
        value: state.oneEarNoise,
        onChanged: (bool v) => unawaited(send('oneEarNoise', value: v ? 1 : 0)),
      ),
    );
  }
  if (switches.isNotEmpty) {
    cards.add(
      BudsCard(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: switches,
        ),
      ),
    );
  }
  if (state.hasFeature('SOUND_BALANCE')) {
    if (cards.isNotEmpty) cards.add(const SizedBox(height: 16));
    cards.add(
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
            _BalanceSlider(initial: state.soundBalance, send: send),
            const Row(
              mainAxisAlignment: MainAxisAlignment.spaceBetween,
              children: <Widget>[
                Text('Trái', style: TextStyle(color: Color(0xFF9E9EA7))),
                Text('Giữa', style: TextStyle(color: Color(0xFF9E9EA7))),
                Text('Phải', style: TextStyle(color: Color(0xFF9E9EA7))),
              ],
            ),
          ],
        ),
      ),
    );
  }
  if (state.voiceBoostAvailable && state.hasFeature('VOICE_BOOST')) {
    if (cards.isNotEmpty) cards.add(const SizedBox(height: 16));
    cards.add(
      BudsCard(
        child: Column(
          children: <Widget>[
            budsSwitchRow(
              title: 'Tăng giọng nói',
              subtitle: 'Làm rõ giọng trong cuộc gọi',
              value: state.voiceBoost,
              onChanged: (bool v) =>
                  unawaited(send('voiceBoost', value: v ? 1 : 0)),
            ),
            const SizedBox(height: 18),
            budsSwitchRow(
              title: 'Chuẩn hóa âm lượng',
              subtitle: 'Giữ âm lượng đều giữa các nội dung',
              value: state.loudnessNormalization,
              onChanged: (bool v) =>
                  unawaited(send('loudnessNormalization', value: v ? 1 : 0)),
            ),
          ],
        ),
      ),
    );
  }
  if (cards.isEmpty) return const SizedBox.shrink();
  return Column(children: cards);
}

/// Round 330: Earbud fit test, REA of jellymgr
/// FitTestActivity (Buds3 SM-R530) end to end.
/// Samsung states TUTORIAL -> READY -> CHECKING -> RESULT:
/// tutorial shows the pair and Start (both worn starts at
/// once, otherwise READY); READY shows each earbud image at
/// full/0.4 alpha with Trong tai/Không trong tai and the
/// button disabled until both are worn; CHECKING sends SPP
/// msg 157 [1] as the 4 s progress starts, Stop sends [0]
/// and returns to tutorial, removing an earbud returns to
/// READY, a call blocks/aborts with a toast, an early msg
/// 158 result is held until progress ends and a late one is
/// awaited 5 s more before timing out to tutorial with no
/// message; either result byte 2 shows the too-noisy dialog
/// and returns to tutorial; RESULT colours each earbud/label
/// normal (good, byte 1) or loose (poor, any other byte),
/// hides the button when both are good and otherwise offers
/// Retry. fitTest 0 is sent exactly once when checking ends.
/// No result is ever faked.
enum _FitPhase { tutorial, ready, checking, result }

class FitTestBody extends StatefulWidget {
  const FitTestBody({super.key, required this.state, required this.send});
  final BudsHomeState state;
  final Future<BudsHomeState> Function(String, {int value, int left, int right})
  send;
  @override
  State<FitTestBody> createState() => _FitTestBodyState();
}

class _FitTestBodyState extends State<FitTestBody>
    with SingleTickerProviderStateMixin {
  _FitPhase _phase = _FitPhase.tutorial;
  late final AnimationController _progress;
  Timer? _timeoutTimer;
  Timer? _wearingLossTimer;
  int _baselineAtMs = 0;
  int? _pendingLeft;
  int? _pendingRight;
  int _resultLeft = -1;
  int _resultRight = -1;
  bool _testActive = false;

  @override
  void initState() {
    super.initState();
    _progress =
        AnimationController(vsync: this, duration: const Duration(seconds: 4))
          ..addStatusListener((AnimationStatus status) {
            if (status != AnimationStatus.completed ||
                !mounted ||
                _phase != _FitPhase.checking) {
              return;
            }
            if (_pendingLeft != null) {
              _showPending();
            } else {
              // Samsung: no result in 4 s, wait 5 s more, then
              // silently back to tutorial.
              _timeoutTimer?.cancel();
              _timeoutTimer = Timer(const Duration(seconds: 5), () {
                if (mounted && _phase == _FitPhase.checking) {
                  // Round 332: never fail silently; no msg 158 in
                  // 9 s means the buds ignored the start.
                  ScaffoldMessenger.of(context).showSnackBar(
                    const SnackBar(
                      content: Text(
                        'Tai nghe không phản hồi kiểm tra độ vừa tai. '
                        'Đeo cả hai tai, bật ANC rồi thử lại.',
                      ),
                    ),
                  );
                  _endChecking(_FitPhase.tutorial);
                }
              });
            }
          });
  }

  bool get _bothInEar =>
      widget.state.connected &&
      widget.state.wearingLeft &&
      widget.state.wearingRight;

  @override
  void didUpdateWidget(FitTestBody oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (_phase != _FitPhase.checking) return;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted || _phase != _FitPhase.checking) return;
      // Round 331: a landed msg-158 result wins over every
      // other transition. The old order checked wearing
      // first, so one flickered wearing=false event (twin /
      // liveDetail recompute in the native event path)
      // cancelled the test with fitTest 0 and threw the
      // real result away: checking, then nothing.
      final BudsHomeState state = widget.state;
      if (state.fitResultAtMs != _baselineAtMs && state.fitResultAtMs != 0) {
        _wearingLossTimer?.cancel();
        _pendingLeft = state.fitResultLeft;
        _pendingRight = state.fitResultRight;
        if (!_progress.isAnimating) _showPending();
        return;
      }
      if (state.callActive) {
        _toastCall();
        _endChecking(_FitPhase.tutorial);
        return;
      }
      if (_bothInEar) {
        _wearingLossTimer?.cancel();
        _wearingLossTimer = null;
        return;
      }
      // Round 331: Samsung cancels on a status update with
      // an earbud out, but our wearing flags can flicker for
      // one event while both earbuds stay in. Only a
      // sustained loss (1 s, no recovery, no result) is a
      // real removal and returns to READY.
      _wearingLossTimer ??= Timer(const Duration(seconds: 1), () {
        _wearingLossTimer = null;
        if (mounted && _phase == _FitPhase.checking && !_bothInEar) {
          _endChecking(_FitPhase.ready);
        }
      });
    });
  }

  @override
  void dispose() {
    _timeoutTimer?.cancel();
    _wearingLossTimer?.cancel();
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

  void _toastCall() {
    ScaffoldMessenger.of(context).showSnackBar(
      const SnackBar(
        content: Text('Không thể kiểm tra độ vừa tai trong khi gọi điện.'),
      ),
    );
  }

  Future<void> _start() async {
    if (_phase == _FitPhase.checking) return;
    if (widget.state.simulatorEnabled) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text('Đang giả lập: không kiểm tra độ vừa tai thật.'),
        ),
      );
      return;
    }
    if (widget.state.callActive) {
      _toastCall();
      return;
    }
    setState(() {
      _phase = _FitPhase.checking;
      _pendingLeft = null;
      _pendingRight = null;
      _baselineAtMs = widget.state.fitResultAtMs;
      _testActive = true;
    });
    _timeoutTimer?.cancel();
    _wearingLossTimer?.cancel();
    _wearingLossTimer = null;
    _progress
      ..reset()
      ..forward();
    try {
      BudsHomeState sent = await widget.send('fitTest', value: 1);
      if (!sent.featureCommandSent) {
        // Round 331: no live SPP session meant msg 157 never
        // left the phone, yet the old code ran the full
        // checking phase and silently timed out. Native now
        // restarts the session on this path; retry once.
        await Future<void>.delayed(const Duration(milliseconds: 1500));
        if (!mounted || _phase != _FitPhase.checking) return;
        sent = await widget.send('fitTest', value: 1);
      }
      if (!sent.featureCommandSent && mounted && _phase == _FitPhase.checking) {
        _testActive = false;
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(
            content: Text(
              'Chưa kết nối được tai nghe để kiểm tra. Thử lại sau.',
            ),
          ),
        );
        _endChecking(_FitPhase.tutorial);
      }
    } catch (_) {
      if (mounted && _phase == _FitPhase.checking) {
        _testActive = false;
        _endChecking(_FitPhase.tutorial);
      }
    }
  }

  void _endChecking(_FitPhase next) {
    _timeoutTimer?.cancel();
    _wearingLossTimer?.cancel();
    _wearingLossTimer = null;
    _progress.stop();
    _sendStopOnce();
    if (!mounted) return;
    setState(() {
      _phase = next;
      _pendingLeft = null;
      _pendingRight = null;
    });
  }

  void _showPending() {
    if (!mounted || _phase != _FitPhase.checking || _pendingLeft == null) {
      return;
    }
    final int left = _pendingLeft!;
    final int right = _pendingRight!;
    _timeoutTimer?.cancel();
    _progress.stop();
    _sendStopOnce();
    if (left == 2 || right == 2) {
      setState(() {
        _phase = _FitPhase.tutorial;
        _pendingLeft = null;
        _pendingRight = null;
      });
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (!mounted) return;
        unawaited(
          showDialog<void>(
            context: context,
            builder: (BuildContext context) => AlertDialog(
              backgroundColor: const Color(0xFF1C1C1E),
              title: const Text(
                'Không thể kiểm tra độ vừa tai',
                style: TextStyle(color: Colors.white),
              ),
              content: const Text(
                'Có quá nhiều tiếng ồn.',
                style: TextStyle(color: Color(0xFF9E9EA7)),
              ),
              actions: <Widget>[
                TextButton(
                  onPressed: () => Navigator.of(context).pop(),
                  child: const Text('Đã hiểu'),
                ),
              ],
            ),
          ),
        );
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

  void _primary() {
    switch (_phase) {
      case _FitPhase.tutorial:
        if (_bothInEar) {
          unawaited(_start());
        } else {
          setState(() => _phase = _FitPhase.ready);
        }
      case _FitPhase.ready:
        unawaited(_start());
      case _FitPhase.checking:
        _endChecking(_FitPhase.tutorial);
      case _FitPhase.result:
        if (_bothInEar) {
          unawaited(_start());
        } else {
          setState(() => _phase = _FitPhase.ready);
        }
    }
  }

  String get _title => switch (_phase) {
    _FitPhase.tutorial => 'Kiểm tra độ vừa tai của tai nghe',
    _FitPhase.ready => 'Đến nơi yên tĩnh và đeo tai nghe vào',
    _FitPhase.checking => 'Giữ tai nghe trong tai',
    _FitPhase.result => _resultTitle,
  };

  String get _resultTitle {
    final bool leftGood = _resultLeft == 1;
    final bool rightGood = _resultRight == 1;
    if (leftGood && rightGood) return 'Bạn đã đeo vừa tai';
    if (leftGood) return 'Tai trái vừa, tai phải chưa vừa';
    if (rightGood) return 'Tai trái chưa vừa, tai phải vừa';
    return 'Cả hai tai đều chưa vừa';
  }

  Widget _ear(String side, String label) {
    final BudsHomeState state = widget.state;
    final bool inEar = side == 'left' ? state.wearingLeft : state.wearingRight;
    final int result = side == 'left' ? _resultLeft : _resultRight;
    final bool good = result == 1;
    final Color statusColor = _phase == _FitPhase.result
        ? (good ? Colors.white : const Color(0xFFFF9F0A))
        : Colors.white;
    Widget image = BudsOfficialImage(
      state: state,
      ear: side,
      width: 104,
      height: 132,
    );
    if (_phase == _FitPhase.result && !good) {
      image = ColorFiltered(
        colorFilter: const ColorFilter.mode(
          Color(0xFFFF9F0A),
          BlendMode.modulate,
        ),
        child: image,
      );
    }
    return Expanded(
      child: Column(
        // Round 332: L/R label centred under its earbud.
        crossAxisAlignment: CrossAxisAlignment.center,
        children: <Widget>[
          Opacity(
            opacity: _phase == _FitPhase.ready && !inEar ? 0.4 : 1,
            child: image,
          ),
          const SizedBox(height: 8),
          Text(
            label,
            textAlign: TextAlign.center,
            style: const TextStyle(
              color: Color(0xFF9E9EA7),
              fontSize: 14,
              fontWeight: FontWeight.w600,
            ),
          ),
          if (_phase == _FitPhase.ready || _phase == _FitPhase.result) ...[
            const SizedBox(height: 2),
            Text(
              _phase == _FitPhase.result
                  ? (good ? 'Vừa tai' : 'Chưa vừa')
                  : (inEar ? 'Trong tai' : 'Không trong tai'),
              style: TextStyle(
                color: statusColor,
                fontSize: 15,
                fontWeight: FontWeight.w600,
              ),
            ),
          ],
        ],
      ),
    );
  }

  Widget _button() {
    final bool bothGood =
        _phase == _FitPhase.result && _resultLeft == 1 && _resultRight == 1;
    if (bothGood) return const SizedBox.shrink();
    final bool enabled = _phase != _FitPhase.ready || _bothInEar;
    final String label = switch (_phase) {
      _FitPhase.tutorial => 'Bắt đầu',
      _FitPhase.ready => 'Tiếp theo',
      _FitPhase.checking => 'Dừng',
      _FitPhase.result => 'Thử lại',
    };
    return Opacity(
      opacity: enabled ? 1 : 0.4,
      child: GestureDetector(
        onTap: enabled ? _primary : null,
        child: Container(
          height: 52,
          alignment: Alignment.center,
          decoration: BoxDecoration(
            color: _phase == _FitPhase.checking
                ? const Color(0xFF3A3A3C)
                : const Color(0xFF2E7CF6),
            borderRadius: BorderRadius.circular(26),
          ),
          child: Text(
            label,
            style: const TextStyle(
              color: Colors.white,
              fontSize: 16,
              fontWeight: FontWeight.w600,
            ),
          ),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return BudsCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text(
            _title,
            style: const TextStyle(
              color: Colors.white,
              fontSize: 20,
              fontWeight: FontWeight.w600,
            ),
          ),
          const SizedBox(height: 24),
          if (_phase == _FitPhase.tutorial)
            // Round 331 (owner request): no pair PNG here;
            // the left half is the single L earbud and the
            // right half the single R earbud, cropped apart.
            Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[_ear('left', 'L'), _ear('right', 'R')],
            )
          else
            Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[_ear('left', 'L'), _ear('right', 'R')],
            ),
          if (_phase == _FitPhase.checking) ...<Widget>[
            const SizedBox(height: 24),
            AnimatedBuilder(
              animation: _progress,
              builder: (BuildContext context, Widget? child) => ClipRRect(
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
          ],
          const SizedBox(height: 24),
          _button(),
        ],
      ),
    );
  }
}

Widget seamlessBody(
  BudsHomeState state,
  Future<BudsHomeState> Function(String, {int value, int left, int right}) send,
) {
  return BudsCard(
    child: budsSwitchRow(
      title: 'Kết nối liền mạch',
      subtitle:
          'Cài đặt trên tai nghe; tự chuyển thiết bị còn phụ thuộc tài khoản Samsung và máy kia',
      value: state.seamlessConnection,
      onChanged: (bool v) => unawaited(send('seamless', value: v ? 1 : 0)),
    ),
  );
}

Widget tipsBody(
  BudsHomeState state,
  Future<BudsHomeState> Function(String, {int value, int left, int right}) send,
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
          style: const TextStyle(color: Color(0xFF9E9EA7), fontSize: 14),
        ),
      ],
    ),
  );
  return BudsCard(
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        tip(
          'Cử chỉ cảm ứng',
          state.touchProfile == 'PINCH' || state.touchProfile == 'PINCH_BUDS4'
              ? 'Bóp để phát/tạm dừng, bóp hai lần để chuyển '
                    'bài tiếp theo, bóp ba lần để về bài trước, '
                    'vuốt lên/xuống để chỉnh âm lượng.'
              : 'Chạm để phát/tạm dừng, chạm hai lần để '
                    'chuyển bài tiếp theo, chạm ba lần để về '
                    'bài trước. Giữ tai để dùng hành động đã '
                    'chọn trong Điều khiển cảm ứng.',
        ),
        tip(
          'Ghép nối',
          'Mở hộp, giữ nút ghép nối tới khi đèn nhấp nháy rồi chọn tai nghe trong Bluetooth.',
        ),
        if (state.manualCode != null)
          _budsActionRow(
            'Hướng dẫn sử dụng ${state.manualCode}',
            'Manual chính thức của Samsung',
            () => unawaited(
              launchUrl(
                Uri.parse(
                  'https://www.samsung.com/m-manual/mod/${state.manualCode}/nos',
                ),
                mode: LaunchMode.externalApplication,
              ),
            ),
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
  final Future<BudsHomeState> Function(String, {int value, int left, int right})
  send;
  @override
  State<_BalanceSlider> createState() => _BalanceSliderState();
}

class _BalanceSliderState extends State<_BalanceSlider> {
  late double _value = widget.initial.toDouble();
  bool _dragging = false;

  @override
  void didUpdateWidget(_BalanceSlider oldWidget) {
    super.didUpdateWidget(oldWidget);
    // Round 583: follow native/model changes when not
    // dragging; the old slider kept its first value forever.
    if (!_dragging && widget.initial != oldWidget.initial) {
      _value = widget.initial.toDouble();
    }
  }

  @override
  Widget build(BuildContext context) {
    return Slider(
      value: _value.clamp(0, 32).toDouble(),
      min: 0,
      max: 32,
      divisions: 32,
      activeColor: const Color(0xFF2E7CF6),
      onChangeStart: (_) => _dragging = true,
      onChanged: (double v) => setState(() => _value = v),
      onChangeEnd: (double v) {
        _dragging = false;
        unawaited(widget.send('soundBalance', value: v.round()));
      },
    );
  }
}

// Round 579: six formerly hidden features, independent control.
typedef BudsSend =
    Future<BudsHomeState> Function(String, {int value, int left, int right});

Widget _note(String text) => Padding(
  padding: const EdgeInsets.only(top: 12),
  child: Text(
    text,
    style: const TextStyle(color: Color(0xFF9E9EA7), fontSize: 13),
  ),
);

class _StepSlider extends StatefulWidget {
  const _StepSlider({
    required this.title,
    required this.initial,
    required this.max,
    required this.onEnd,
  });
  final String title;
  final int initial;
  final int max;
  final ValueChanged<int> onEnd;
  @override
  State<_StepSlider> createState() => _StepSliderState();
}

class _StepSliderState extends State<_StepSlider> {
  late double _v = widget.initial.toDouble();
  bool _dragging = false;

  @override
  void didUpdateWidget(_StepSlider oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (!_dragging &&
        (widget.initial != oldWidget.initial || widget.max != oldWidget.max)) {
      _v = widget.initial.clamp(0, widget.max).toDouble();
    }
  }

  @override
  Widget build(BuildContext context) => Column(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: <Widget>[
      Text(
        '${widget.title}: ${_v.round()}',
        style: const TextStyle(color: Colors.white, fontSize: 15),
      ),
      Slider(
        value: _v.clamp(0, widget.max.toDouble()).toDouble(),
        min: 0,
        max: widget.max.toDouble(),
        divisions: widget.max,
        activeColor: const Color(0xFF2E7CF6),
        onChangeStart: (_) => _dragging = true,
        onChanged: (double v) => setState(() => _v = v),
        onChangeEnd: (double v) {
          _dragging = false;
          widget.onEnd(v.round());
        },
      ),
    ],
  );
}

Widget bladeLightsBody(BudsHomeState state, BudsSend send) {
  final bool lowBattery =
      (state.batteryLeft ?? 100) < 30 || (state.batteryRight ?? 100) < 30;
  return BudsCard(
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Text(
          state.bladeLightsOn == null
              ? 'Đèn tai nghe: chưa rõ trạng thái'
              : state.bladeLightsOn!
              ? 'Đèn tai nghe: đang bật'
              : 'Đèn tai nghe: đang tắt',
          style: const TextStyle(
            color: Colors.white,
            fontSize: 16,
            fontWeight: FontWeight.w600,
          ),
        ),
        const SizedBox(height: 16),
        budsChips(
          options: const <int, String>{
            1: 'Sáng đều',
            2: 'Nhấp nháy',
            3: 'Mờ dần',
          },
          selected: state.bladeLightStyle,
          onSelected: (int v) => unawaited(send('bladeLightStyle', value: v)),
        ),
        const SizedBox(height: 16),
        Builder(
          builder: (BuildContext context) => _budsActionRow(
            'Tắt đèn',
            state.simulatorEnabled
                ? 'Đang giả lập, không gửi lệnh thật'
                : state.bladeLightsOn == true
                ? 'Gửi lệnh tắt đèn tới tai nghe'
                : 'Chỉ tắt được khi đèn đang bật',
            state.bladeLightsOn == true && !state.simulatorEnabled
                ? () => unawaited(send('bladeLightsOff'))
                : () {
                    ScaffoldMessenger.of(context).showSnackBar(
                      SnackBar(
                        content: Text(
                          state.simulatorEnabled
                              ? 'Đang giả lập: không tắt đèn tai nghe thật.'
                              : 'Đèn chưa bật nên không có gì để tắt.',
                        ),
                      ),
                    );
                  },
          ),
        ),
        _note(
          lowBattery
              ? 'Mỗi tai cần pin từ 30% trở lên để bật đèn.'
              : 'Bật/tắt đèn: tháo tai nghe, bóp giữ cả hai tai '
                    'cùng lúc. Kiểu đèn chọn ở trên được lưu '
                    'trên tai nghe.',
        ),
      ],
    ),
  );
}

Widget hearingBody(BudsHomeState state, BudsSend send) {
  // Toggle sends no levels and each slider sends only its
  // own ear; native merges the rest from persisted state,
  // so a stale page closure cannot overwrite the other ear.
  void ambient(bool on) => unawaited(send('hearingAmbient', value: on ? 1 : 0));
  return BudsCard(
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        budsSwitchRow(
          title: 'Tăng cường thính giác',
          subtitle: 'Tùy chỉnh âm thanh xung quanh theo từng tai',
          value: state.hearingAmbient,
          onChanged: (bool v) => ambient(v),
        ),
        if (state.hearingAmbient) ...<Widget>[
          const SizedBox(height: 16),
          _StepSlider(
            title: 'Mức xuyên âm trái',
            initial: state.hearingLeft,
            max: 4,
            onEnd: (int v) => unawaited(send('hearingLeft', value: v)),
          ),
          _StepSlider(
            title: 'Mức xuyên âm phải',
            initial: state.hearingRight,
            max: 4,
            onEnd: (int v) => unawaited(send('hearingRight', value: v)),
          ),
          budsSwitchRow(
            title: 'Tăng âm thanh đến',
            subtitle: 'Khuếch đại âm thanh từ phía trước',
            value: state.hearingBoost,
            onChanged: (bool v) =>
                unawaited(send('hearingBoost', value: v ? 1 : 0)),
          ),
          const SizedBox(height: 8),
          _StepSlider(
            title: 'Giảm tiếng ồn xung quanh',
            initial: state.hearingNoiseReduction,
            max: 14,
            onEnd: (int v) =>
                unawaited(send('hearingNoiseReduction', value: v)),
          ),
        ],
        _note('Bật mục này sẽ chuyển tai nghe sang chế độ Xuyên âm.'),
      ],
    ),
  );
}

Widget spatialBody(BudsHomeState state, BudsSend send) {
  // Native catalog+revision gate (Buds2 Pro needs ext
  // revision >= 8); model name alone is not enough.
  final bool headSupported = state.headTrackingAvailable;
  return BudsCard(
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        budsSwitchRow(
          title: 'Âm thanh 360',
          subtitle: state.spatialSupported
              ? 'Âm thanh vòm theo hướng đầu'
              : 'Điện thoại này không hỗ trợ xử lý 360',
          value: state.spatialAudio,
          // Round 615: turning off must stay possible
          // even when the phone gate closes (route
          // change); only turning on needs support.
          enabled: state.spatialSupported || state.spatialAudio,
          onChanged: (bool v) =>
              unawaited(send('spatialAudio', value: v ? 1 : 0)),
        ),
        if (headSupported) ...<Widget>[
          const SizedBox(height: 16),
          budsSwitchRow(
            title: 'Theo dõi đầu',
            subtitle: 'Âm thanh cố định theo hướng nhìn',
            value: state.headTracking,
            enabled: state.spatialAudio,
            onChanged: (bool v) =>
                unawaited(send('headTracking', value: v ? 1 : 0)),
          ),
        ],
        const SizedBox(height: 16),
        _budsActionRow(
          'Hiệu chuẩn con quay',
          state.gyroBiasPresent == true
              ? 'Đã có dữ liệu hiệu chuẩn'
              : 'Đặt tai nghe yên trong hộp mở rồi bấm',
          () => unawaited(send('gyroCalibration', value: 1)),
        ),
        _note(
          '360 chỉ chạy khi đang phát media, đeo tai nghe '
          'và âm thanh đi qua đúng tai nghe này. '
          'LiveBridge tự xử lý hướng đầu trên điện thoại; '
          'Dolby/SoundAlive là quyền nội bộ của Samsung '
          'nên có thể bị chặn, khi đó 360 có thể không chạy.',
        ),
      ],
    ),
  );
}

Widget neckBody(BudsHomeState state, BudsSend send) {
  return BudsCard(
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        budsSwitchRow(
          title: 'Nhắc giãn cổ',
          subtitle: 'Nhắc khi đeo lâu hoặc cúi đầu lâu',
          value: state.neckStretch,
          onChanged: (bool v) =>
              unawaited(send('neckStretch', value: v ? 1 : 0)),
        ),
        const SizedBox(height: 16),
        budsChips(
          options: const <int, String>{
            10: '10 phút',
            20: '20 phút',
            30: '30 phút',
          },
          selected: state.neckInterval,
          onSelected: (int v) => unawaited(send('neckInterval', value: v)),
        ),
        const SizedBox(height: 16),
        _budsActionRow(
          'Hiệu chuẩn tư thế',
          state.neckCalibrated
              ? 'Đã hiệu chuẩn, bấm để làm lại'
              : 'Đeo cả hai tai, nhìn thẳng, giữ yên vài giây',
          () => unawaited(send('neckCalibration', value: 1)),
        ),
        _note(
          'Cảm biến tai nghe đo góc cúi đầu; LiveBridge tự '
          'nhắc giãn cổ trên điện thoại.',
        ),
      ],
    ),
  );
}

Widget voiceControlsBody(BudsHomeState state, BudsSend send) {
  final bool hotSupported = !<String>{
    'BUDS_PLUS',
    'BUDS_LIVE',
    'BUDS_PRO',
  }.contains(state.model);
  final bool keywordSupported = !<String>{
    'BUDS_PLUS',
    'BUDS_LIVE',
    'BUDS_PRO',
    'BUDS2',
  }.contains(state.model);
  return BudsCard(
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        budsSwitchRow(
          title: 'Đánh thức Bixby bằng giọng nói',
          subtitle: state.bixbySupported
              ? 'Nói câu đánh thức để gọi Bixby'
              : 'Điện thoại chưa có dịch vụ Bixby',
          value: state.bixbyWakeUp,
          enabled: state.bixbySupported,
          onChanged: (bool v) =>
              unawaited(send('bixbyWakeUp', value: v ? 1 : 0)),
        ),
        if (keywordSupported) ...<Widget>[
          const SizedBox(height: 16),
          budsChips(
            options: const <int, String>{0: 'Hi Bixby', 1: 'Bixby'},
            selected: state.bixbyKeyword,
            onSelected: (int v) => unawaited(send('bixbyKeyword', value: v)),
          ),
        ],
        const SizedBox(height: 16),
        budsChips(
          // Full native locale table (GalaxyBudsAdvanced
          // .bixbyLocaleIndex): 0 = system default/unknown,
          // then de/en-GB/en-US/es/fr/it/ko/pt-BR/zh/es-MX.
          // The old five chips left most selected values
          // with no selected chip at all.
          options: const <int, String>{
            0: 'Mặc định',
            1: 'Deutsch',
            2: 'English (UK)',
            3: 'English (US)',
            4: 'Español (ES)',
            5: 'Français',
            6: 'Italiano',
            7: '한국어',
            8: 'Português (BR)',
            9: '中文 (简体)',
            10: 'Español (MX)',
          },
          selected: state.bixbyLanguage,
          onSelected: (int v) => unawaited(send('bixbyLanguage', value: v)),
        ),
        if (hotSupported) ...<Widget>[
          const SizedBox(height: 20),
          budsSwitchRow(
            title: 'Điều khiển bằng giọng nói',
            subtitle:
                'Trả lời/từ chối cuộc gọi, phát/dừng nhạc, '
                'chuyển bài, tăng/giảm âm lượng',
            value: state.hotCommand,
            onChanged: (bool v) =>
                unawaited(send('hotCommand', value: v ? 1 : 0)),
          ),
          const SizedBox(height: 16),
          budsChips(
            options: const <int, String>{0: 'English (US)', 1: '한국어'},
            selected: state.hotCommandLanguage,
            onSelected: (int v) =>
                unawaited(send('hotCommandLanguage', value: v)),
          ),
        ],
      ],
    ),
  );
}

Widget voiceNotificationsBody(BudsHomeState state, BudsSend send) {
  return BudsCard(
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        budsSwitchRow(
          title: 'Thông báo giọng nói',
          subtitle: 'Đọc thông báo qua tai nghe khi đang đeo',
          value: state.voiceNotifications,
          onChanged: (bool v) =>
              unawaited(send('voiceNotifications', value: v ? 1 : 0)),
        ),
        const SizedBox(height: 16),
        budsSwitchRow(
          title: 'Không đọc khi màn hình bật',
          subtitle: 'Chỉ đọc khi điện thoại đang khóa/màn hình tắt',
          value: state.voiceNotiIgnoreScreen,
          enabled: state.voiceNotifications,
          onChanged: (bool v) =>
              unawaited(send('voiceNotiIgnoreScreen', value: v ? 1 : 0)),
        ),
        _note(
          'LiveBridge tự đọc bằng giọng nói của điện thoại; '
          'thông báo gốc vẫn giữ nguyên.',
        ),
      ],
    ),
  );
}
