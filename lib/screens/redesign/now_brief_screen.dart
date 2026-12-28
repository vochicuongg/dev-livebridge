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
      duration: const Duration(milliseconds: 800),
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
    // Feature F5: permissions are embedded in opening Brief
    // (single entry point; future permissions plug in there).
    // The page proceeds regardless of the answer; a permanent
    // denial returns at once and never nags.
    try {
      await LiveBridgePlatform.requestNowBriefPermissions();
    } catch (_) {}
    try {
      final Map<dynamic, dynamic>? data =
          await LiveBridgePlatform.getNowBriefData();
      if (!mounted) return;
      setState(() => _data = data);
    } catch (_) {}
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
    // F7 REA: anim/moments_content_1..3_anim = 500ms
    // fade+translate 15dp, startOffsets 0/200/300ms,
    // android decelerate interpolator.
    final double start =
        (index == 0 ? 0 : index == 1 ? 200 : 300) / 800;
    final Animation<double> animation = CurvedAnimation(
      parent: _entrance,
      curve: Interval(start, start + 500 / 800,
          curve: Curves.decelerate),
    );
    return AnimatedBuilder(
      animation: animation,
      builder: (BuildContext context, Widget? child) {
        final double t = animation.value;
        return Opacity(
          opacity: t,
          child: Transform.translate(
            offset: Offset(0, 15 * (1 - t)),
            child: child,
          ),
        );
      },
      child: child,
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
      await LiveBridgePlatform.requestNowBriefPermissions();
    } catch (_) {}
    await _load();
  }

  /// Headline from APK greeting_<condition>_<period> strings
  /// (FEATURE-REA.md); clear evening/night have no sunny
  /// variant in the APK, so the period greeting is used.
  String _headline(
    AppStrings strings,
    NowBriefPeriod period,
    Object? code,
  ) {
    final int c = code is num ? code.toInt() : -1;
    final bool rainy = (c >= 51 && c <= 67) ||
        (c >= 71 && c <= 86) ||
        c >= 95;
    final bool cloudy = c >= 2;
    switch (period) {
      case NowBriefPeriod.morning:
        if (rainy) return strings.nowBriefHeadlineRainyMorning;
        if (cloudy) return strings.nowBriefHeadlineCloudyMorning;
        return c >= 0
            ? strings.nowBriefHeadlineSunnyMorning
            : strings.nowBriefMorning;
      case NowBriefPeriod.day:
        if (rainy) return strings.nowBriefHeadlineRainyAfternoon;
        if (cloudy) {
          return strings.nowBriefHeadlineCloudyAfternoon;
        }
        return c >= 0
            ? strings.nowBriefHeadlineSunnyAfternoon
            : strings.nowBriefDay;
      case NowBriefPeriod.evening:
        if (rainy) return strings.nowBriefHeadlineRainyEvening;
        if (cloudy) return strings.nowBriefHeadlineCloudyEvening;
        return strings.nowBriefEvening;
      case NowBriefPeriod.night:
        if (rainy) return strings.nowBriefHeadlineRainyNight;
        if (cloudy) return strings.nowBriefHeadlineCloudyNight;
        return strings.nowBriefNight;
    }
  }

  String _subHeadline(AppStrings strings, NowBriefPeriod period) {
    switch (period) {
      case NowBriefPeriod.morning:
        return strings.nowBriefSubMorning;
      case NowBriefPeriod.day:
        return strings.nowBriefSubAfternoon;
      case NowBriefPeriod.evening:
        return strings.nowBriefSubEvening;
      case NowBriefPeriod.night:
        return strings.nowBriefSubNight;
    }
  }

  String _aqiLabel(AppStrings strings, int aqi) {
    if (aqi <= 50) return strings.nowBriefAqiGood;
    if (aqi <= 100) return strings.nowBriefAqiModerate;
    if (aqi <= 150) return strings.nowBriefAqiSensitive;
    return strings.nowBriefAqiUnhealthy;
  }

  /// Blue weather card, structure from Cường's native
  /// reference image: sun/cloud glyph, big temp, place name,
  /// right condition/AQI label + high/low, then UV/AQI lines
  /// only when Open-Meteo returned real values.
  Widget _weatherCard({
    required AppStrings strings,
    required bool dark,
    required Map<dynamic, dynamic>? weather,
  }) {
    final Object? temp = weather?['temperature'];
    final bool hasWeather = temp is num;
    final Object? high = weather?['high'];
    final Object? low = weather?['low'];
    final Object? uv = weather?['uvIndex'];
    final Object? aqi = weather?['usAqi'];
    // F6: blank/whitespace place hid the name but left
    // the pin; trim and treat blank as absent.
    final String place =
        (weather?['placeName']?.toString() ?? '').trim();
    final int code =
        weather?['weatherCode'] is num
            ? (weather!['weatherCode'] as num).toInt()
            : -1;
    final bool rainy = (code >= 51 && code <= 67) ||
        (code >= 80 && code <= 82) ||
        code >= 95;
    final Color cardColor =
        dark ? const Color(0xFF2456A6) : const Color(0xFF3E8FE0);
    const Color white = Color(0xFFFCFCFF);
    final Widget glyph = SizedBox(
      width: 46,
      height: 46,
      child: Stack(
        children: <Widget>[
          if (!rainy)
            const Positioned(
              left: 4,
              top: 0,
              child: Icon(
                Icons.circle,
                size: 36,
                color: Color(0xFFFFC94D),
              ),
            ),
          Positioned(
            left: rainy ? 6 : 14,
            top: rainy ? 2 : 16,
            child: Icon(
              rainy ? Icons.cloud : Icons.cloud,
              size: 34,
              color: white,
            ),
          ),
        ],
      ),
    );
    final List<Widget> advice = <Widget>[
      if (uv is num)
        Text(
          '${strings.nowBriefUvLabel}: ${uv.toStringAsFixed(0)}',
          style: LbTextStyles.body.copyWith(
            fontSize: 15,
            color: white,
            fontWeight: FontWeight.w600,
          ),
        ),
      if (aqi is num)
        Text(
          '${strings.nowBriefAqiLabel}: '
          '${_aqiLabel(strings, aqi.toInt())} (${aqi.toInt()})',
          style: LbTextStyles.body.copyWith(
            fontSize: 15,
            color: white,
            fontWeight: FontWeight.w600,
          ),
        ),
    ];
    final Widget card = Container(
      width: double.infinity,
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: cardColor,
        borderRadius: BorderRadius.circular(22),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              glyph,
              const SizedBox(width: 10),
              // F6 (native layout suggestion_ui_view_weather_
              // as_day): temperature column is wrap-content,
              // right block is the constrained one — F5 let
              // the AQI label squeeze '23°' into a vertical
              // stack. Temp never wraps; right label caps
              // at 150dp with ellipsis (native lower text
              // maxWidth 107dp, location maxWidth 91dp).
              Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  Text(
                    hasWeather ? '${temp.round()}°' : '—',
                    maxLines: 1,
                    softWrap: false,
                    // Native weather temp 48sp weight 300
                    // (weather_as_day_temperature_text_size).
                    style: LbTextStyles.display.copyWith(
                      fontSize: 48,
                      fontWeight: FontWeight.w300,
                      height: 1.1,
                      letterSpacing: 0,
                      color: white,
                    ),
                  ),
                  if (place.isNotEmpty)
                    Row(
                      mainAxisSize: MainAxisSize.min,
                      children: <Widget>[
                        const Icon(
                          Icons.place_outlined,
                          size: 14,
                          color: white,
                        ),
                        const SizedBox(width: 2),
                        ConstrainedBox(
                          constraints:
                              const BoxConstraints(maxWidth: 91),
                          child: Text(
                            place,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: LbTextStyles.body.copyWith(
                              fontSize: 12,
                              color: white,
                            ),
                          ),
                        ),
                      ],
                    ),
                ],
              ),
              const Spacer(),
              if (hasWeather)
                ConstrainedBox(
                  constraints: const BoxConstraints(maxWidth: 107),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.end,
                    children: <Widget>[
                      Text(
                      aqi is num
                          ? _aqiLabel(strings, aqi.toInt())
                          : _weatherDescription(
                              strings,
                              weather?['weatherCode'],
                            ),
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                        textAlign: TextAlign.right,
                        style: LbTextStyles.body.copyWith(
                          fontSize: 12,
                          color: white,
                        ),
                      ),
                      if (high is num && low is num)
                        Text(
                          '↑${high.round()}° / ↓${low.round()}°',
                          maxLines: 1,
                          softWrap: false,
                          style: LbTextStyles.body.copyWith(
                            fontSize: 14,
                            color: white,
                          ),
                        ),
                    ],
                  ),
                ),
            ],
          ),
          if (!hasWeather) ...<Widget>[
            const SizedBox(height: 12),
            Text(
              strings.nowBriefWeatherTapToGrant,
              style: LbTextStyles.body.copyWith(
                fontSize: 15,
                color: white,
              ),
            ),
          ],
          if (advice.isNotEmpty) ...<Widget>[
            const SizedBox(height: 16),
            for (int i = 0; i < advice.length; i++) ...<Widget>[
              if (i > 0) const SizedBox(height: 10),
              advice[i],
            ],
          ],
        ],
      ),
    );
    if (hasWeather) return card;
    return GestureDetector(
      onTap: () {
        unawaited(LiveBridgeHaptics.selection());
        unawaited(_requestWeather());
      },
      behavior: HitTestBehavior.opaque,
      child: card,
    );
  }

  /// Section card in the native sleep-card shape: big value,
  /// label under it, detail row, tinted icon blob right.
  /// Frosted fill/radius from APK moments tokens.
  Widget _sectionCard({
    required bool dark,
    required IconData icon,
    required Color blobColor,
    required String primary,
    required String label,
    required String detail,
  }) {
    // moments_card_root_background: #61FFFFFF /
    // night #38000000, stroke 1dp #4DFFFFFF / #1AFFFFFF.
    final Color fill = dark
        ? const Color(0x38000000)
        : const Color(0x61FFFFFF);
    final Color stroke =
        dark ? const Color(0x1AFFFFFF) : const Color(0x4DFFFFFF);
    final Color textPrimary =
        dark ? const Color(0xFFFCFCFF) : const Color(0xFF010102);
    final Color textSecondary =
        dark ? const Color(0xCCFCFCFF) : const Color(0xFF252528);
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: fill,
        borderRadius: BorderRadius.circular(22),
        border: Border.all(color: stroke),
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Text(
                  primary,
                  // health_score_score_text_size 44, w600.
                  style: LbTextStyles.display.copyWith(
                    fontSize: 44,
                    fontWeight: FontWeight.w600,
                    height: 1.1,
                    letterSpacing: 0,
                    color: textPrimary,
                  ),
                ),
                const SizedBox(height: 10),
                Text(
                  label,
                  // health_score_title 16, colour
                  // health_score_text_color.
                  style: LbTextStyles.body.copyWith(
                    fontSize: 16,
                    fontWeight: FontWeight.w400,
                    letterSpacing: 0,
                    color: dark
                        ? const Color(0xFFA3A3A7)
                        : const Color(0xFF848487),
                  ),
                ),
                const SizedBox(height: 16),
                Text(
                  detail,
                  // sleep item text 12sp.
                  style: LbTextStyles.body.copyWith(
                    fontSize: 12,
                    fontWeight: FontWeight.w400,
                    letterSpacing: 0,
                    color: textSecondary,
                  ),
                ),
              ],
            ),
          ),
          Container(
            width: 64,
            height: 64,
            decoration: BoxDecoration(
              color: blobColor,
              borderRadius: BorderRadius.circular(22),
            ),
            child: Icon(icon, size: 32, color: textPrimary),
          ),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final AppStrings strings = AppStrings.of(context);
    final bool dark = Theme.of(context).brightness == Brightness.dark;
    final DateTime now = DateTime.now();
    final NowBriefPeriod period = nowBriefPeriodAt(now);
    final ({Color a, Color b, Color topping}) bg =
        _background(period, dark);
    final Color headerPrimary =
        dark ? const Color(0xFFFCFCFF) : const Color(0xFF010102);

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
    final Object? weatherHigh = weather?['high'];
    final Object? weatherLow = weather?['low'];
    // Summary under the sub-headline: condition + high/low
    // in the APK listen-brief pattern, real values only.
    final String summary = hasWeather &&
            weatherHigh is num &&
            weatherLow is num
        ? '${_weatherDescription(strings, weather?['weatherCode'])}. '
              '${strings.nowBriefSummaryHighLow(weatherHigh.round(), weatherLow.round())}'
        : '';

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
                  // Card margin 16 (now_brief_card_default_
                  // horizontal_margin); top aligns headline
                  // near native full_view_margin_top 45 +
                  // four-star 32; bottom feedback margin 40.
                  padding: EdgeInsets.fromLTRB(
                    16,
                    topInset + 20,
                    16,
                    40 + bottomInset,
                  ),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: <Widget>[
                      Align(
                        alignment: Alignment.centerLeft,
                        child: GestureDetector(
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
                      ),
                      const SizedBox(height: 20),
                      _stagger(
                        0,
                        Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: <Widget>[
                            // APK greeting_title_text_size 34sp
                            // weight 600 (FEATURE-REA.md).
                            Text(
                              _headline(
                                strings,
                                period,
                                weather?['weatherCode'],
                              ),
                              style: LbTextStyles.display.copyWith(
                                fontSize: 34,
                                fontWeight: FontWeight.w600,
                                height: 1.18,
                                letterSpacing: 0,
                                color: headerPrimary,
                              ),
                            ),
                            // greeting_subtitle 18sp w400,
                            // marginTop 4.
                            const SizedBox(height: 4),
                            Text(
                              _subHeadline(strings, period),
                              style: LbTextStyles.body.copyWith(
                                fontSize: 18,
                                fontWeight: FontWeight.w400,
                                height: 1.25,
                                letterSpacing: 0,
                                color: headerPrimary,
                              ),
                            ),
                            if (summary.isNotEmpty) ...<Widget>[
                              const SizedBox(height: 16),
                              Text(
                                summary,
                                // TextAppearance.Description:
                                // 15sp w400, lineSpacingExtra
                                // 3dp, description colour.
                                style: LbTextStyles.body.copyWith(
                                  fontSize: 15,
                                  fontWeight: FontWeight.w400,
                                  height: 1.2,
                                  letterSpacing: 0,
                                  color: headerPrimary,
                                ),
                              ),
                            ],
                          ],
                        ),
                      ),
                      const SizedBox(height: 24),
                      _stagger(
                        1,
                        _weatherCard(
                          strings: strings,
                          dark: dark,
                          weather: weather,
                        ),
                      ),
                      const SizedBox(height: 28),
                      _stagger(
                        2,
                        RichText(
                          text: TextSpan(
                            style: LbTextStyles.body.copyWith(
                              fontSize: 18,
                              fontWeight: FontWeight.w400,
                              height: 1.25,
                              letterSpacing: 0,
                              color: headerPrimary,
                            ),
                            children: <TextSpan>[
                              TextSpan(
                                text: strings.nowBriefSectionIntroPrefix,
                              ),
                              TextSpan(
                                text: strings.nowBriefSectionIntroTopic,
                                // description highlight start
                                // #3E85FB / night #86C1C2.
                                style: TextStyle(
                                  color: dark
                                      ? const Color(0xFF86C1C2)
                                      : const Color(0xFF3E85FB),
                                ),
                              ),
                              const TextSpan(text: '.'),
                            ],
                          ),
                        ),
                      ),
                      const SizedBox(height: 16),
                      _stagger(
                        3,
                        _sectionCard(
                          dark: dark,
                          icon: Icons.watch_outlined,
                          blobColor: const Color(0xFFBFE8D8),
                          primary: devicesPrimary,
                          label: strings.nowBriefDevicesTitle,
                          detail: devicesBody,
                        ),
                      ),
                      const SizedBox(height: 16),
                      _stagger(
                        4,
                        _sectionCard(
                          dark: dark,
                          icon: Icons.smartphone_outlined,
                          blobColor: const Color(0xFFFFE3A3),
                          primary: phonePrimary,
                          label: strings.nowBriefPhoneTitle,
                          detail: phoneBody,
                        ),
                      ),
                      const SizedBox(height: 16),
                      _stagger(
                        5,
                        _sectionCard(
                          dark: dark,
                          icon: Icons.data_usage_outlined,
                          blobColor: const Color(0xFFD8D4FF),
                          primary: dataPrimary,
                          label: strings.nowBriefDataTitle,
                          detail: dataBody,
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
