import 'dart:async';

import 'package:flutter/material.dart';

import '../../l10n/app_strings.dart';
import '../../platform/livebridge_platform.dart';
import '../../theme/livebridge_tokens.dart';
import '../../widgets/redesign/lb_detail_screen.dart';
import 'now_brief_period.dart';

/// Feature F1: Now Brief page.
///
/// Greeting by period, then pastel rounded cards in the Samsung
/// Now Brief spirit. Every number is real data read through the
/// platform channel; a source with nothing to report renders an
/// honest empty state instead of invented values.
class NowBriefScreen extends StatefulWidget {
  const NowBriefScreen({super.key});

  @override
  State<NowBriefScreen> createState() => _NowBriefScreenState();
}

class _NowBriefScreenState extends State<NowBriefScreen> {
  Map<dynamic, dynamic>? _data;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      unawaited(_load());
    });
  }

  Future<void> _load() async {
    // Opening Brief consumes this period's capsule, like the
    // Samsung original.
    unawaited(LiveBridgePlatform.markNowBriefOpened());
    try {
      final Map<dynamic, dynamic>? data =
          await LiveBridgePlatform.getNowBriefData();
      if (!mounted) return;
      setState(() => _data = data);
    } catch (_) {}
  }

  String _greeting(AppStrings strings, NowBriefPeriod period) {
    switch (period) {
      case NowBriefPeriod.morning:
        return strings.nowBriefGreetingMorning;
      case NowBriefPeriod.day:
        return strings.nowBriefGreetingDay;
      case NowBriefPeriod.evening:
        return strings.nowBriefGreetingEvening;
      case NowBriefPeriod.night:
        return strings.nowBriefGreetingNight;
    }
  }

  String _briefTitle(AppStrings strings, NowBriefPeriod period) {
    switch (period) {
      case NowBriefPeriod.morning:
        return strings.nowBriefMorning;
      case NowBriefPeriod.day:
        return strings.nowBriefDay;
      case NowBriefPeriod.evening:
        return strings.nowBriefEvening;
      case NowBriefPeriod.night:
        return strings.nowBriefNight;
    }
  }

  String _formatBytes(Object? value) {
    if (value is! num) return '';
    final double bytes = value.toDouble();
    if (bytes < 1024) return '${bytes.toInt()} B';
    if (bytes < 1024 * 1024) {
      return '${(bytes / 1024).toStringAsFixed(1)} KB';
    }
    if (bytes < 1024 * 1024 * 1024) {
      return '${(bytes / (1024 * 1024)).toStringAsFixed(1)} MB';
    }
    return '${(bytes / (1024 * 1024 * 1024)).toStringAsFixed(2)} GB';
  }

  List<String> _deviceLines(AppStrings strings) {
    final Object? raw = _data?['devices'];
    if (raw is! List) return const <String>[];
    final List<String> lines = <String>[];
    for (final Object? entry in raw) {
      if (entry is! Map) continue;
      final String name = entry['name']?.toString() ?? '';
      final List<String> parts = <String>[];
      final Object? left = entry['budsBatteryLeft'];
      final Object? right = entry['budsBatteryRight'];
      final Object? caseLevel = entry['budsBatteryCase'];
      if (left is num) parts.add('L ${left.toInt()}%');
      if (right is num) parts.add('R ${right.toInt()}%');
      if (caseLevel is num) {
        parts.add('${strings.nowBriefCaseLabel} ${caseLevel.toInt()}%');
      }
      if (parts.isEmpty && entry['batteryLevel'] is num) {
        parts.add('${(entry['batteryLevel'] as num).toInt()}%');
      }
      if (parts.isEmpty) continue;
      lines.add(
        name.isEmpty ? parts.join(' · ') : '$name · ${parts.join(' · ')}',
      );
    }
    return lines;
  }

  Widget _card({
    required Color color,
    required String title,
    required String body,
    required LbPalette palette,
  }) {
    final bool dark = palette.background.computeLuminance() < 0.5;
    final Color cardColor = dark
        ? Color.alphaBlend(color.withValues(alpha: 0.28), palette.surface)
        : color;
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.all(LbSpacing.md),
      decoration: BoxDecoration(
        color: cardColor,
        borderRadius: BorderRadius.circular(24),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text(
            title,
            style: LbTextStyles.body.copyWith(
              color: palette.textPrimary,
              fontWeight: FontWeight.w600,
            ),
          ),
          const SizedBox(height: LbSpacing.xs),
          Text(
            body,
            style: LbTextStyles.body.copyWith(
              color: palette.textSecondary,
            ),
          ),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final AppStrings strings = AppStrings.of(context);
    final LbPalette palette = LbPalette.of(context);
    final DateTime now = DateTime.now();
    final NowBriefPeriod period = nowBriefPeriodAt(now);
    final String dateText =
        '${now.day.toString().padLeft(2, '0')}/'
        '${now.month.toString().padLeft(2, '0')}/${now.year}';

    final Object? phoneLevel = _data?['phoneBatteryLevel'];
    final bool phoneCharging = _data?['phoneCharging'] == true;
    final String phoneBody = phoneLevel is num
        ? '${phoneLevel.toInt()}%'
              '${phoneCharging ? ' · ${strings.nowBriefCharging}' : ''}'
        : '—';

    final List<String> deviceLines = _deviceLines(strings);
    final String devicesBody = deviceLines.isEmpty
        ? strings.nowBriefDevicesEmpty
        : deviceLines.join('\n');

    final Object? wifi = _data?['wifiBytesToday'];
    final Object? mobile = _data?['mobileBytesToday'];
    final String dataBody = (wifi is num || mobile is num)
        ? 'Wi-Fi ${_formatBytes(wifi)} · Mobile ${_formatBytes(mobile)}'
        : strings.nowBriefDataEmpty;

    return LbDetailScreen(
      title: strings.nowBriefTitle,
      children: <Widget>[
        Text(
          _greeting(strings, period),
          style: LbTextStyles.display.copyWith(
            color: palette.textPrimary,
          ),
        ),
        const SizedBox(height: LbSpacing.xs),
        Text(
          '${_briefTitle(strings, period)} · $dateText',
          style: LbTextStyles.body.copyWith(
            color: palette.textSecondary,
          ),
        ),
        const SizedBox(height: LbSpacing.lg),
        _card(
          color: const Color(0xFFCFE6FB),
          title: strings.nowBriefWeatherTitle,
          body: strings.nowBriefWeatherEmpty,
          palette: palette,
        ),
        const SizedBox(height: LbSpacing.md),
        _card(
          color: const Color(0xFFD9F2E2),
          title: strings.nowBriefDevicesTitle,
          body: devicesBody,
          palette: palette,
        ),
        const SizedBox(height: LbSpacing.md),
        _card(
          color: const Color(0xFFFDEEDA),
          title: strings.nowBriefPhoneTitle,
          body: phoneBody,
          palette: palette,
        ),
        const SizedBox(height: LbSpacing.md),
        _card(
          color: const Color(0xFFE9E2FB),
          title: strings.nowBriefDataTitle,
          body: dataBody,
          palette: palette,
        ),
      ],
    );
  }
}
