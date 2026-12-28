import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../../l10n/app_strings.dart';
import '../../platform/livebridge_platform.dart';
import '../../theme/livebridge_tokens.dart';
import '../../utils/livebridge_haptics.dart';
import '../../widgets/redesign/lb_icon.dart';
import '../../widgets/redesign/lb_swipe_dismiss_detail.dart';
import 'now_brief_period.dart';

export 'now_brief_period.dart' show NowBriefEntry;

/// Feature F1/F2: Now Brief page, native-style UI pass.
///
/// Design tokens evidenced from Smart Suggestions 7.3.31.4
/// resources.arsc (REA audit, 29/12/2026), not guessed:
/// - Page background is a per-period gradient
///   (ai_suggestion_background_<period>_a/_b, plus _dark_a/_b
///   and a _topping glow colour).
/// - Cards are frosted: #BFFCFCFF (75% white) with a 20%
///   white stroke in light theme, #4D010102 (30% black) with
///   a 20% black stroke in dark theme
///   (moments_nudge_card_bg_color / _stroke_color).
/// - Card radius 22-24dp (moments_card_root_background_radius
///   22, moments_weekly_card_corner_radius 24), card padding
///   16dp (moments_card_root_padding), horizontal/vertical
///   card margin 16dp (now_brief_card_default_*_margin).
/// - Text #252528 / #010102 on light, #FCFCFF on dark
///   (brief_help_description_text_color,
///   ai_suggestion_app_widget_text_color*).
/// - Per-category pastel tints from
///   custom_card_view_background_stop_0..4 (light and dark).
/// Every number is real data; a source with nothing to report
/// renders an honest empty state instead of invented values.
class NowBriefScreen extends StatefulWidget {
  const NowBriefScreen({
    super.key,
    this.entry = NowBriefEntry.preview,
  });

  /// Capsule taps consume the period; preview opens do not.
  final NowBriefEntry entry;

  @override
  State<NowBriefScreen> createState() => _NowBriefScreenState();
}

class _NowBriefScreenState extends State<NowBriefScreen>
    with SingleTickerProviderStateMixin {
  Map<dynamic, dynamic>? _data;
  late final AnimationController _entrance;

  @override
  void initState() {
    super.initState();
    _entrance = AnimationController(
      vsync: this,
      duration: const Duration(milliseconds: 720),
    );
    WidgetsBinding.instance.addPostFrameCallback((_) {
      unawaited(_load());
      unawaited(_entrance.forward());
    });
  }

  @override
  void dispose() {
    _entrance.dispose();
    super.dispose();
  }

  Future<void> _load() async {
    // Only a capsule tap consumes this period's capsule,
    // like the Samsung original. The settings preview is a
    // look, not a read (Feature F2).
    if (nowBriefShouldConsume(widget.entry)) {
      unawaited(LiveBridgePlatform.markNowBriefOpened());
    }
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

  /// Evidenced per-period page gradient (a -> b) plus the
  /// topping glow colour, light and dark configs.
  ({Color a, Color b, Color topping}) _background(
    NowBriefPeriod period,
    bool dark,
  ) {
    switch (period) {
      case NowBriefPeriod.morning:
        return dark
            ? (
                a: const Color(0xFF2B374D),
                b: const Color(0xFF131929),
                topping: const Color(0xFF33535A),
              )
            : (
                a: const Color(0xFFF2FFEB),
                b: const Color(0xFFC7E6FF),
                topping: const Color(0xFFB4FFFC),
              );
      case NowBriefPeriod.day:
        return dark
            ? (
                a: const Color(0xFF393620),
                b: const Color(0xFF0E1C1A),
                topping: const Color(0xFF484E32),
              )
            : (
                a: const Color(0xFFFFFFAF),
                b: const Color(0xFFE3FCCB),
                topping: const Color(0xFFFFECAF),
              );
      case NowBriefPeriod.evening:
      case NowBriefPeriod.night:
        return dark
            ? (
                a: const Color(0xFF482A39),
                b: const Color(0xFF171224),
                topping: const Color(0xFF4F3C60),
              )
            : (
                a: const Color(0xFFCFE7FF),
                b: const Color(0xFFE6DBFF),
                topping: const Color(0xFFFFEDCD),
              );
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

  /// Big value for the devices card: Watch/Fit percent
  /// first (the glanceable one), then Buds left, else dash.
  String _devicesPrimary() {
    final Object? raw = _data?['devices'];
    if (raw is! List) return '—';
    num? budsLeft;
    for (final Object? entry in raw) {
      if (entry is! Map) continue;
      final Object? kind = entry['kind'];
      final Object? level = entry['batteryLevel'];
      if ((kind == 'WATCH' || kind == 'BAND') && level is num) {
        return '${level.toInt()}%';
      }
      if (budsLeft == null && entry['budsBatteryLeft'] is num) {
        budsLeft = entry['budsBatteryLeft'] as num;
      }
    }
    return budsLeft == null ? '—' : 'L ${budsLeft.toInt()}%';
  }

  /// Staggered fade + rise, the native card entrance feel.
  Widget _stagger(int index, Widget child) {
    final double start = (index * 0.12).clamp(0.0, 0.6);
    final Animation<double> animation = CurvedAnimation(
      parent: _entrance,
      curve: Interval(start, (start + 0.4).clamp(0.0, 1.0),
          curve: Curves.easeOutCubic),
    );
    return AnimatedBuilder(
      animation: animation,
      builder: (BuildContext context, Widget? child) {
        final double t = animation.value;
        return Opacity(
          opacity: t,
          child: Transform.translate(
            offset: Offset(0, 18 * (1 - t)),
            child: child,
          ),
        );
      },
      child: child,
    );
  }

  Widget _card({
    required Color tintLight,
    required Color tintDark,
    required IconData icon,
    required String title,
    required String primary,
    required String body,
    required bool dark,
    VoidCallback? onTap,
  }) {
    // Frosted native card: evidenced 75% white / 30% black
    // fill over the category pastel tint, 20% stroke.
    final Color tint = dark ? tintDark : tintLight;
    final Color fill = dark
        ? Color.alphaBlend(
            const Color(0x4D010102),
            tint.withValues(alpha: 0.55),
          )
        : Color.alphaBlend(
            const Color(0xBFFCFCFF),
            tint,
          );
    final Color stroke =
        dark ? const Color(0x33000000) : const Color(0x33FFFFFF);
    final Color textPrimary =
        dark ? const Color(0xFFFCFCFF) : const Color(0xFF010102);
    final Color textSecondary =
        dark ? const Color(0xCCFCFCFF) : const Color(0xFF252528);
    final Widget card = Container(
      width: double.infinity,
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: fill,
        borderRadius: BorderRadius.circular(24),
        border: Border.all(color: stroke),
        boxShadow: <BoxShadow>[
          BoxShadow(
            color: const Color(0x08000000),
            blurRadius: 16,
            offset: const Offset(0, 4),
          ),
        ],
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Row(
            children: <Widget>[
              Container(
                width: 32,
                height: 32,
                decoration: BoxDecoration(
                  color: tint.withValues(alpha: dark ? 0.9 : 0.75),
                  shape: BoxShape.circle,
                ),
                child: Icon(icon, size: 18, color: textPrimary),
              ),
              const SizedBox(width: 10),
              Text(
                title,
                style: LbTextStyles.body.copyWith(
                  fontSize: 14,
                  color: textSecondary,
                  fontWeight: FontWeight.w600,
                ),
              ),
            ],
          ),
          const SizedBox(height: 12),
          Text(
            primary,
            style: LbTextStyles.display.copyWith(
              fontSize: 36,
              color: textPrimary,
            ),
          ),
          const SizedBox(height: 6),
          Text(
            body,
            style: LbTextStyles.body.copyWith(
              fontSize: 15,
              color: textSecondary,
            ),
          ),
        ],
      ),
    );
    if (onTap == null) return card;
    return GestureDetector(
      onTap: onTap,
      behavior: HitTestBehavior.opaque,
      child: card,
    );
  }

  String _weatherDescription(AppStrings strings, Object? code) {
    if (code is! num) return strings.nowBriefWeatherTitle;
    final int c = code.toInt();
    if (c == 0) return strings.nowBriefWeatherClear;
    if (c == 1 || c == 2) return strings.nowBriefWeatherPartly;
    if (c == 3) return strings.nowBriefWeatherCloudy;
    if (c == 45 || c == 48) return strings.nowBriefWeatherFog;
    if (c >= 51 && c <= 57) return strings.nowBriefWeatherDrizzle;
    if ((c >= 61 && c <= 67) || (c >= 80 && c <= 82)) {
      return c >= 80
          ? strings.nowBriefWeatherShowers
          : strings.nowBriefWeatherRain;
    }
    if ((c >= 71 && c <= 77) || c == 85 || c == 86) {
      return strings.nowBriefWeatherSnow;
    }
    if (c >= 95) return strings.nowBriefWeatherThunder;
    return strings.nowBriefWeatherTitle;
  }

  Future<void> _requestWeather() async {
    try {
      await LiveBridgePlatform.requestNowBriefWeatherLocation();
    } catch (_) {}
    await _load();
  }

  @override
  Widget build(BuildContext context) {
    final AppStrings strings = AppStrings.of(context);
    final bool dark = Theme.of(context).brightness == Brightness.dark;
    final DateTime now = DateTime.now();
    final NowBriefPeriod period = nowBriefPeriodAt(now);
    final String dateText =
        '${now.day.toString().padLeft(2, '0')}/'
        '${now.month.toString().padLeft(2, '0')}/${now.year}';
    final ({Color a, Color b, Color topping}) bg =
        _background(period, dark);
    final Color headerPrimary =
        dark ? const Color(0xFFFCFCFF) : const Color(0xFF010102);
    final Color headerSecondary =
        dark ? const Color(0xCCFCFCFF) : const Color(0xFF252528);

    final Object? phoneLevel = _data?['phoneBatteryLevel'];
    final bool phoneCharging = _data?['phoneCharging'] == true;
    final String phonePrimary =
        phoneLevel is num ? '${phoneLevel.toInt()}%' : '—';
    final String phoneBody = phoneCharging
        ? strings.nowBriefCharging
        : strings.nowBriefNotCharging;

    final List<String> deviceLines = _deviceLines(strings);
    final String devicesBody = deviceLines.isEmpty
        ? strings.nowBriefDevicesEmpty
        : deviceLines.join('\n');
    final String devicesPrimary = _devicesPrimary();

    final Object? wifi = _data?['wifiBytesToday'];
    final Object? mobile = _data?['mobileBytesToday'];
    final bool hasData = wifi is num || mobile is num;
    final String dataPrimary = hasData
        ? _formatBytes(
            (wifi is num ? wifi : 0) + (mobile is num ? mobile : 0),
          )
        : '—';
    final String dataBody = hasData
        ? 'Wi-Fi ${_formatBytes(wifi is num ? wifi : 0)} · '
              'Mobile ${_formatBytes(mobile is num ? mobile : 0)}'
        : strings.nowBriefDataEmpty;

    final Object? weatherRaw = _data?['weather'];
    final Map<dynamic, dynamic>? weather =
        weatherRaw is Map ? weatherRaw : null;
    final Object? weatherTemp = weather?['temperature'];
    final bool hasWeather = weatherTemp is num;
    final String weatherPrimary =
        hasWeather ? '${weatherTemp.round()}°C' : '—';
    final Object? weatherHigh = weather?['high'];
    final Object? weatherLow = weather?['low'];
    final String weatherBody = hasWeather
        ? '${_weatherDescription(strings, weather?['weatherCode'])}'
              '${weatherHigh is num && weatherLow is num ? ' · ${weatherLow.round()}° / ${weatherHigh.round()}°' : ''}'
        : strings.nowBriefWeatherTapToGrant;

    // One-line summary under the greeting, native spirit,
    // composed only from real values already on the cards.
    final List<String> summaryParts = <String>[
      if (hasWeather)
        '${strings.nowBriefWeatherTitle} $weatherPrimary',
      if (phoneLevel is num)
        '${strings.nowBriefPhoneTitle} ${phoneLevel.toInt()}%',
      if (devicesPrimary != '—')
        '${strings.nowBriefDevicesTitle} $devicesPrimary',
      if (hasData) '${strings.nowBriefDataTitle} $dataPrimary',
    ];
    final String summary = summaryParts.isEmpty
        ? strings.nowBriefDevicesEmpty
        : summaryParts.join(' · ');

    final double topInset = MediaQuery.paddingOf(context).top;
    final double bottomInset = MediaQuery.paddingOf(context).bottom;

    return AnnotatedRegion<SystemUiOverlayStyle>(
      value: LbAppTheme.overlayStyle(
        dark ? Brightness.dark : Brightness.light,
      ),
      child: Scaffold(
        backgroundColor: Colors.transparent,
        body: LbSwipeDismissDetail(
          child: DecoratedBox(
            decoration: BoxDecoration(
              gradient: LinearGradient(
                begin: Alignment.topCenter,
                end: Alignment.bottomCenter,
                colors: <Color>[bg.a, bg.b],
              ),
            ),
            child: Stack(
              children: <Widget>[
                // Topping glow at the top, evidenced colour.
                Positioned(
                  top: -140,
                  left: -60,
                  right: -60,
                  height: 320,
                  child: DecoratedBox(
                    decoration: BoxDecoration(
                      gradient: RadialGradient(
                        colors: <Color>[
                          bg.topping.withValues(alpha: dark ? 0.55 : 0.7),
                          bg.topping.withValues(alpha: 0),
                        ],
                      ),
                    ),
                  ),
                ),
                SingleChildScrollView(
                  physics: const BouncingScrollPhysics(),
                  padding: EdgeInsets.fromLTRB(
                    16,
                    topInset + 10,
                    16,
                    48 + bottomInset,
                  ),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: <Widget>[
                      Row(
                        children: <Widget>[
                          GestureDetector(
                            onTap: () {
                              unawaited(LiveBridgeHaptics.selection());
                              Navigator.of(context).maybePop();
                            },
                            behavior: HitTestBehavior.opaque,
                            child: SizedBox(
                              width: 36,
                              height: 36,
                              child: Center(
                                child: LbIcon(
                                  symbol: LbIconSymbol.back,
                                  size: 24,
                                  color: headerPrimary,
                                ),
                              ),
                            ),
                          ),
                          const SizedBox(width: 8),
                          Text(
                            strings.nowBriefTitle,
                            style: LbTextStyles.title.copyWith(
                              color: headerPrimary,
                            ),
                          ),
                        ],
                      ),
                      const SizedBox(height: 28),
                      _stagger(
                        0,
                        Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: <Widget>[
                            Text(
                              '${_briefTitle(strings, period)} · '
                              '$dateText',
                              style: LbTextStyles.caption.copyWith(
                                fontSize: 13,
                                color: headerSecondary,
                                fontWeight: FontWeight.w600,
                              ),
                            ),
                            const SizedBox(height: 6),
                            Text(
                              _greeting(strings, period),
                              style: LbTextStyles.display.copyWith(
                                fontSize: 40,
                                color: headerPrimary,
                              ),
                            ),
                            const SizedBox(height: 10),
                            Text(
                              summary,
                              style: LbTextStyles.body.copyWith(
                                fontSize: 16,
                                color: headerSecondary,
                              ),
                            ),
                          ],
                        ),
                      ),
                      const SizedBox(height: 24),
                      _stagger(
                        1,
                        _card(
                          tintLight: const Color(0xFFE7F7FF),
                          tintDark: const Color(0xFF547291),
                          icon: Icons.wb_sunny_outlined,
                          title: strings.nowBriefWeatherTitle,
                          primary: weatherPrimary,
                          body: weatherBody,
                          dark: dark,
                          onTap: hasWeather
                              ? null
                              : () {
                                  unawaited(
                                    LiveBridgeHaptics.selection(),
                                  );
                                  unawaited(_requestWeather());
                                },
                        ),
                      ),
                      const SizedBox(height: 16),
                      _stagger(
                        2,
                        _card(
                          tintLight: const Color(0xFFE2FFF4),
                          tintDark: const Color(0xFF618C7C),
                          icon: Icons.watch_outlined,
                          title: strings.nowBriefDevicesTitle,
                          primary: devicesPrimary,
                          body: devicesBody,
                          dark: dark,
                        ),
                      ),
                      const SizedBox(height: 16),
                      _stagger(
                        3,
                        _card(
                          tintLight: const Color(0xFFFFF2C5),
                          tintDark: const Color(0xFF8A7A4D),
                          icon: Icons.smartphone_outlined,
                          title: strings.nowBriefPhoneTitle,
                          primary: phonePrimary,
                          body: phoneBody,
                          dark: dark,
                        ),
                      ),
                      const SizedBox(height: 16),
                      _stagger(
                        4,
                        _card(
                          tintLight: const Color(0xFFEEEDFF),
                          tintDark: const Color(0xFF58638B),
                          icon: Icons.data_usage_outlined,
                          title: strings.nowBriefDataTitle,
                          primary: dataPrimary,
                          body: dataBody,
                          dark: dark,
                        ),
                      ),
                    ],
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
