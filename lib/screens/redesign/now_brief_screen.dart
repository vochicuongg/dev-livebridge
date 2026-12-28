import 'dart:async';
import 'dart:typed_data';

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

  /// Weather card (F15): Samsung Weather widget REA
  /// (com.sec.android.daemonapp 1.7.30.61, FEATURE-REA
  /// sec. P) + Cường's native Brief reference images.
  /// Gradient stops are the widget_bg_gradient_* vector
  /// colours (bottom offset 0 to top offset 1 in the APK;
  /// listed here top to bottom): sunny #3B7FDB->#68A5DB,
  /// clear night #172B62->#294B79->#17458E, cloudy
  /// #3662A4->#838CB7, rain #528E8C->#4AB6C1, rain night
  /// #313B6A->#5F6A9F, thunderstorm
  /// #2B4766->#536498->#576C8F, cold/snow
  /// #547F9C->#8AC2D6 (widget_card_bg_cold over the cold
  /// gradient end, white text stays readable). Partly
  /// cloudy day reuses the sunny gradient (its solid token
  /// partly_cloudy_day_bg #5397E2 sits between the stops);
  /// partly night reuses clear-night (card token
  /// #323D73). Fog uses cloudy.
  List<Color> _weatherCardGradient(int code, bool isDay) {
    if (code >= 95) {
      return const <Color>[
        Color(0xFF2B4766),
        Color(0xFF536498),
        Color(0xFF576C8F),
      ];
    }
    if (code >= 71 && code <= 77 || code == 85 || code == 86) {
      return const <Color>[Color(0xFF547F9C), Color(0xFF8AC2D6)];
    }
    if (code >= 51 && code <= 67 || code >= 80 && code <= 82) {
      return isDay
          ? const <Color>[Color(0xFF528E8C), Color(0xFF4AB6C1)]
          : const <Color>[Color(0xFF313B6A), Color(0xFF5F6A9F)];
    }
    if (code == 3 || code == 45 || code == 48) {
      return const <Color>[Color(0xFF3662A4), Color(0xFF838CB7)];
    }
    if (!isDay) {
      return const <Color>[
        Color(0xFF172B62),
        Color(0xFF294B79),
        Color(0xFF17458E),
      ];
    }
    return const <Color>[Color(0xFF3B7FDB), Color(0xFF68A5DB)];
  }

  /// Fallback glyph drawn only when the Samsung Weather
  /// package icon cannot be read at runtime. Shapes and
  /// colours measured from weather_ic_* vectors (REA):
  /// sun disc #FFCF50 with #D5BB75 rim, moon crescent
  /// #BFD6DE, cloud #FFFFFF/#F1F1F1, thunder bolt
  /// #FFEE57 over grey cloud #959595/#858383, snow
  /// #D3F2FF, rain streaks white. Unknown code falls back
  /// to the period sun/moon, never an invented condition.
  Widget _weatherGlyph(int code, bool isDay, {double size = 46}) {
    const Color white = Color(0xFFFFFFFF);
    const Color cloudShade = Color(0xFFF1F1F1);
    final Widget orb = isDay
        ? Container(
            width: size * 0.72,
            height: size * 0.72,
            decoration: const BoxDecoration(
              shape: BoxShape.circle,
              color: Color(0xFFFFCF50),
              border: Border.fromBorderSide(
                BorderSide(color: Color(0xFFD5BB75), width: 3),
              ),
            ),
          )
        : Icon(
            Icons.nightlight_round,
            size: size * 0.78,
            color: const Color(0xFFBFD6DE),
          );
    final bool fog = code == 45 || code == 48;
    final bool drizzle = code >= 51 && code <= 57;
    final bool rain = (code >= 61 && code <= 67) ||
        (code >= 80 && code <= 82);
    final bool snow = (code >= 71 && code <= 77) ||
        code == 85 ||
        code == 86;
    final bool thunder = code >= 95;
    if (code <= 0 && !fog && !drizzle && !rain && !snow && !thunder) {
      return SizedBox(
        width: size,
        height: size,
        child: Center(child: orb),
      );
    }
    final IconData? under = thunder
        ? Icons.flash_on
        : snow
            ? Icons.ac_unit
            : (rain || drizzle)
                ? Icons.water_drop
                : fog
                    ? Icons.foggy
                    : null;
    return SizedBox(
      width: size,
      height: size,
      child: Stack(
        children: <Widget>[
          if (code <= 2)
            Positioned(left: 0, top: 0, child: orb),
          Positioned(
            left: code <= 2 ? size * 0.3 : size * 0.08,
            top: code <= 2 ? size * 0.34 : size * 0.05,
            child: Icon(
              Icons.cloud,
              size: size * 0.72,
              color: thunder
                  ? const Color(0xFF959595)
                  : white,
            ),
          ),
          if (code > 2 && !thunder)
            Positioned(
              left: size * 0.02,
              top: size * 0.22,
              child: Icon(
                Icons.cloud,
                size: size * 0.5,
                color: cloudShade,
              ),
            ),
          if (under != null)
            Positioned(
              left: size * 0.3,
              bottom: 0,
              child: Icon(
                under,
                size: size * 0.36,
                color: thunder
                    ? const Color(0xFFFFEE57)
                    : snow
                        ? const Color(0xFFD3F2FF)
                        : white,
              ),
            ),
        ],
      ),
    );
  }

  /// Samsung Weather runtime icon when readable, else the
  /// measured fallback glyph.
  Widget _weatherIcon(
    Object? png,
    int code,
    bool isDay, {
    double size = 46,
  }) {
    if (png is Uint8List && png.isNotEmpty) {
      return Image.memory(
        png,
        width: size,
        height: size,
        fit: BoxFit.contain,
      );
    }
    return _weatherGlyph(code, isDay, size: size);
  }

  Widget _hourlyColumn(
    AppStrings strings,
    Map<dynamic, dynamic> item,
  ) {
    const Color white = Color(0xFFFCFCFF);
    final String time = item['time']?.toString() ?? '';
    final String hour =
        time.length >= 16 ? time.substring(11, 16) : '';
    final Object? temp = item['temperature'];
    final int code = item['weatherCode'] is num
        ? (item['weatherCode'] as num).toInt()
        : -1;
    final bool isDay = item['isDay'] is bool
        ? item['isDay'] as bool
        : true;
    return Column(
      children: <Widget>[
        Text(
          hour,
          style: LbTextStyles.body.copyWith(
            fontSize: 12,
            color: white,
          ),
        ),
        const SizedBox(height: 6),
        _weatherIcon(item['iconPng'], code, isDay, size: 26),
        const SizedBox(height: 6),
        Text(
          temp is num ? '${temp.round()}°' : '—',
          style: LbTextStyles.body.copyWith(
            fontSize: 14,
            color: white,
            fontWeight: FontWeight.w600,
          ),
        ),
      ],
    );
  }

  Widget _weatherCard({
    required AppStrings strings,
    required bool dark,
    required NowBriefPeriod period,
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
    // F15: real is_day from Open-Meteo; period is only
    // the fallback for caches written before F15.
    final bool isDay = weather?['isDay'] is bool
        ? weather!['isDay'] as bool
        : period == NowBriefPeriod.morning ||
            period == NowBriefPeriod.day;
    final List<Color> gradient = _weatherCardGradient(code, isDay);
    const Color white = Color(0xFFFCFCFF);
    final Widget glyph =
        _weatherIcon(weather?['iconPng'], code, isDay);
    final List<dynamic> hourly = weather?['hourly'] is List
        ? weather!['hourly'] as List<dynamic>
        : const <dynamic>[];
    final String sunset =
        (weather?['sunset']?.toString() ?? '').trim();
    final DateTime? sunsetAt = DateTime.tryParse(sunset);
    final String sunsetTime = sunsetAt != null &&
            sunsetAt.isAfter(DateTime.now()) &&
            sunset.length >= 16
        ? sunset.substring(11, 16)
        : '';
    final Object? tomorrowHigh = weather?['tomorrowHigh'];
    final Object? tomorrowLow = weather?['tomorrowLow'];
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
        gradient: LinearGradient(
          begin: Alignment.topCenter,
          end: Alignment.bottomCenter,
          colors: gradient,
        ),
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
              // as_day): temp never wraps (F5 let the AQI
              // label squeeze '23°' vertical); right block
              // caps at native maxWidth 107dp. F11: the
              // native location maxWidth 91dp cut real names
              // ('Thành phố Hồ C…'), so the temp/place column
              // takes the remaining width and the place name
              // wraps in full, never ellipsis.
              Expanded(
                child: Column(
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
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: <Widget>[
                        const Padding(
                          padding: EdgeInsets.only(top: 1),
                          child: Icon(
                            Icons.place_outlined,
                            size: 14,
                            color: white,
                          ),
                        ),
                        const SizedBox(width: 2),
                        Expanded(
                          child: Text(
                            place,
                            maxLines: 2,
                            softWrap: true,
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
              ),
              const SizedBox(width: 10),
              if (hasWeather)
                ConstrainedBox(
                  constraints: const BoxConstraints(maxWidth: 107),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.end,
                    children: <Widget>[
                      Text(
                        _weatherDescription(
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
          // F15 reference layout: divider, hourly strip
          // (hour, small icon, temp) with sunset as the
          // last column; sunset/tomorrow lines when there
          // is no strip. Real Open-Meteo values only.
          if (hasWeather && hourly.isNotEmpty) ...<Widget>[
            const SizedBox(height: 14),
            const Divider(color: Color(0x59FFFFFF), height: 1),
            const SizedBox(height: 12),
            Row(
              children: <Widget>[
                for (final dynamic item in hourly)
                  if (item is Map)
                    Expanded(
                      child: _hourlyColumn(strings, item),
                    ),
                if (sunsetTime.isNotEmpty)
                  Expanded(
                    child: Column(
                      children: <Widget>[
                        Text(
                          sunsetTime,
                          style: LbTextStyles.body.copyWith(
                            fontSize: 12,
                            color: white,
                          ),
                        ),
                        const SizedBox(height: 6),
                        _weatherIcon(
                          weather?['sunsetIconPng'],
                          -1,
                          true,
                          size: 26,
                        ),
                        const SizedBox(height: 6),
                        Text(
                          strings.nowBriefSunsetLabel,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: LbTextStyles.body.copyWith(
                            fontSize: 13,
                            color: white,
                          ),
                        ),
                      ],
                    ),
                  ),
              ],
            ),
          ] else if (hasWeather && sunsetTime.isNotEmpty) ...<Widget>[
            const SizedBox(height: 14),
            const Divider(color: Color(0x59FFFFFF), height: 1),
            const SizedBox(height: 12),
            Text(
              strings.nowBriefSunsetAt(sunsetTime),
              style: LbTextStyles.body.copyWith(
                fontSize: 15,
                color: white,
                fontWeight: FontWeight.w600,
              ),
            ),
          ],
          if (hasWeather &&
              tomorrowHigh is num &&
              tomorrowLow is num) ...<Widget>[
            const SizedBox(height: 10),
            Text(
              strings.nowBriefTomorrowRange(
                tomorrowHigh.round(),
                tomorrowLow.round(),
              ),
              style: LbTextStyles.body.copyWith(
                fontSize: 15,
                color: white,
                fontWeight: FontWeight.w600,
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

  // F12 native card layouts (FEATURE-REA sec. N).
  Color _cardFill(bool dark) =>
      dark ? const Color(0x38000000) : const Color(0x61FFFFFF);
  Color _cardStroke(bool dark) =>
      dark ? const Color(0x1AFFFFFF) : const Color(0x4DFFFFFF);
  Color _cardText(bool dark) =>
      dark ? const Color(0xFFFCFCFF) : const Color(0xFF010102);

  BoxDecoration _cardBox(bool dark) => BoxDecoration(
        color: _cardFill(dark),
        borderRadius: BorderRadius.circular(22),
        border: Border.all(color: _cardStroke(dark)),
      );

  /// Wearable battery card: title 17 w600 marginBottom 8,
  /// rows icon 24 + name 17 w400 marginStart 12, right
  /// percent 12 w600 #ED5F64 + bar 30x9 gradient
  /// #FF9160 -> #FFAE71 radius 4.5, row padV 18.
  Widget _devicesCard({
    required bool dark,
    required AppStrings strings,
  }) {
    final Color text = _cardText(dark);
    final Color tint =
        dark ? const Color(0xFFE4E4E7) : const Color(0xFF252528);
    final List<({String name, IconData icon, List<({String label, int level})> parts})>
        rows = <({String name, IconData icon, List<({String label, int level})> parts})>[];
    final Object? raw = _data?['devices'];
    if (raw is List) {
      for (final Object? entry in raw) {
        if (entry is! Map) continue;
        final List<({String label, int level})> parts =
            <({String label, int level})>[];
        final Object? left = entry['budsBatteryLeft'];
        final Object? right = entry['budsBatteryRight'];
        final Object? caseLevel = entry['budsBatteryCase'];
        if (left is num) parts.add((label: 'L', level: left.toInt()));
        if (right is num) {
          parts.add((label: 'R', level: right.toInt()));
        }
        if (caseLevel is num) {
          parts.add((
            label: strings.nowBriefCaseLabel,
            level: caseLevel.toInt(),
          ));
        }
        if (parts.isEmpty && entry['batteryLevel'] is num) {
          parts.add((
            label: '',
            level: (entry['batteryLevel'] as num).toInt(),
          ));
        }
        if (parts.isEmpty) continue;
        final Object? kind = entry['kind'];
        rows.add((
          name: entry['name']?.toString() ?? '',
          icon: kind == 'WATCH'
              ? Icons.watch_outlined
              : kind == 'BAND'
                  ? Icons.watch_outlined
                  : Icons.headphones_outlined,
          parts: parts,
        ));
      }
    }
    Widget bar(int level) => Container(
          width: 30,
          height: 9,
          decoration: BoxDecoration(
            color: dark
                ? const Color(0x1AFFFFFF)
                : const Color(0x1A000000),
            borderRadius: BorderRadius.circular(4.5),
          ),
          child: FractionallySizedBox(
            alignment: Alignment.centerLeft,
            widthFactor: (level.clamp(0, 100)) / 100,
            child: Container(
              decoration: BoxDecoration(
                gradient: const LinearGradient(
                  colors: <Color>[
                    Color(0xFFFF9160),
                    Color(0xFFFFAE71),
                  ],
                ),
                borderRadius: BorderRadius.circular(4.5),
              ),
            ),
          ),
        );
    Widget partRow(({String label, int level}) part) => Row(
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            if (part.label.isNotEmpty) ...<Widget>[
              SizedBox(
                width: 16,
                child: Text(
                  part.label,
                  textAlign: TextAlign.center,
                  style: LbTextStyles.body.copyWith(
                    fontSize: 12,
                    fontWeight: FontWeight.w400,
                    letterSpacing: 0,
                    color: text,
                  ),
                ),
              ),
              const SizedBox(width: 4),
            ],
            Text(
              '${part.level}%',
              style: LbTextStyles.body.copyWith(
                fontSize: 12,
                fontWeight: FontWeight.w600,
                letterSpacing: 0,
                color: const Color(0xFFED5F64),
              ),
            ),
            const SizedBox(width: 4),
            bar(part.level),
          ],
        );
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.all(16),
      decoration: _cardBox(dark),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text(
            strings.nowBriefDevicesTitle,
            style: LbTextStyles.body.copyWith(
              fontSize: 17,
              fontWeight: FontWeight.w600,
              letterSpacing: 0,
              color: text,
            ),
          ),
          const SizedBox(height: 8),
          if (rows.isEmpty)
            Text(
              strings.nowBriefDevicesEmpty,
              style: LbTextStyles.body.copyWith(
                fontSize: 14,
                fontWeight: FontWeight.w400,
                letterSpacing: 0,
                color: text,
              ),
            )
          else
            for (final row in rows)
              Padding(
                padding: const EdgeInsets.symmetric(vertical: 18),
                child: Row(
                  children: <Widget>[
                    Icon(row.icon, size: 24, color: tint),
                    const SizedBox(width: 12),
                    Expanded(
                      child: Text(
                        row.name,
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                        style: LbTextStyles.body.copyWith(
                          fontSize: 17,
                          fontWeight: FontWeight.w400,
                          letterSpacing: 0,
                          color: dark
                              ? const Color(0xFFFAFAFF)
                              : const Color(0xFF010102),
                        ),
                      ),
                    ),
                    const SizedBox(width: 12),
                    Column(
                      crossAxisAlignment: CrossAxisAlignment.end,
                      children: <Widget>[
                        for (final part in row.parts) partRow(part),
                      ],
                    ),
                  ],
                ),
              ),
        ],
      ),
    );
  }

  /// Phone battery card (travel battery layout): minH 141,
  /// pad 16, title 17 w600, subtitle 14 marginTop 8,
  /// spacer 16, percent 14 w600 + status 14 marginStart 8,
  /// bar full width h15 marginTop 6, gradient
  /// #6ECA4B -> #0AC165 on #33C9C9CC (night #4DC9C9CC).
  Widget _phoneCard({
    required bool dark,
    required AppStrings strings,
    required num? level,
    required bool charging,
  }) {
    final Color text = _cardText(dark);
    final int percent = level?.toInt() ?? 0;
    final bool low = level is num && percent <= 20 && !charging;
    return Container(
      width: double.infinity,
      constraints: const BoxConstraints(minHeight: 141),
      padding: const EdgeInsets.all(16),
      decoration: _cardBox(dark),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        mainAxisAlignment: MainAxisAlignment.end,
        children: <Widget>[
          Text(
            strings.nowBriefPhoneTitle,
            style: LbTextStyles.body.copyWith(
              fontSize: 17,
              fontWeight: FontWeight.w600,
              letterSpacing: 0,
              color: text,
            ),
          ),
          const SizedBox(height: 8),
          Text(
            charging
                ? strings.nowBriefCharging
                : strings.nowBriefNotCharging,
            style: LbTextStyles.body.copyWith(
              fontSize: 14,
              fontWeight: FontWeight.w400,
              letterSpacing: 0,
              color: text,
            ),
          ),
          const SizedBox(height: 16),
          Row(
            children: <Widget>[
              Text(
                level is num ? '$percent%' : '—',
                style: LbTextStyles.body.copyWith(
                  fontSize: 14,
                  fontWeight: FontWeight.w600,
                  letterSpacing: 0,
                  color: text,
                ),
              ),
              const SizedBox(width: 8),
              Text(
                charging
                    ? strings.nowBriefCharging
                    : strings.nowBriefNotCharging,
                style: LbTextStyles.body.copyWith(
                  fontSize: 14,
                  fontWeight: FontWeight.w400,
                  letterSpacing: 0,
                  color: text,
                ),
              ),
            ],
          ),
          const SizedBox(height: 6),
          Container(
            height: 15,
            decoration: BoxDecoration(
              color: dark
                  ? const Color(0x4DC9C9CC)
                  : const Color(0x33C9C9CC),
              borderRadius: BorderRadius.circular(7.5),
            ),
            child: FractionallySizedBox(
              alignment: Alignment.centerLeft,
              widthFactor: (percent.clamp(0, 100)) / 100,
              child: Container(
                decoration: BoxDecoration(
                  gradient: LinearGradient(
                    colors: low
                        ? const <Color>[
                            Color(0xFFE15F4F),
                            Color(0xFFE15F4F),
                          ]
                        : const <Color>[
                            Color(0xFF6ECA4B),
                            Color(0xFF0AC165),
                          ],
                  ),
                  borderRadius: BorderRadius.circular(7.5),
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }

  /// Data card: no native data-usage card exists, so the
  /// Digital Wellbeing layout is the evidenced template:
  /// title 16 bold marginTop 14, big value 24 bold,
  /// detail 12, graph box margin 14, percent 12,
  /// graph bg #1A000000/#1AFFFFFF active #0FCF6E.
  Widget _dataCard({
    required bool dark,
    required AppStrings strings,
    required num? wifi,
    required num? mobile,
  }) {
    final Color text = _cardText(dark);
    final num total = (wifi ?? 0) + (mobile ?? 0);
    final bool hasData = wifi is num || mobile is num;
    final double wifiShare =
        total > 0 ? (wifi ?? 0) / total : 0;
    return Container(
      width: double.infinity,
      decoration: _cardBox(dark),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 14, 16, 0),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Text(
                  strings.nowBriefDataTitle,
                  style: LbTextStyles.body.copyWith(
                    fontSize: 16,
                    fontWeight: FontWeight.w700,
                    letterSpacing: 0,
                    color: text,
                  ),
                ),
                const SizedBox(height: 27),
                Text(
                  hasData ? _formatBytes(total) : '—',
                  style: LbTextStyles.body.copyWith(
                    fontSize: 24,
                    fontWeight: FontWeight.w700,
                    letterSpacing: 0,
                    color: text,
                  ),
                ),
                const SizedBox(height: 6),
                Text(
                  hasData
                      ? 'Wi-Fi ${_formatBytes(wifi ?? 0)} · '
                            'Mobile ${_formatBytes(mobile ?? 0)}'
                      : strings.nowBriefDataEmpty,
                  style: LbTextStyles.body.copyWith(
                    fontSize: 12,
                    fontWeight: FontWeight.w700,
                    letterSpacing: 0,
                    color: text,
                  ),
                ),
              ],
            ),
          ),
          Padding(
            padding: const EdgeInsets.fromLTRB(14, 14, 14, 14),
            child: Container(
              height: 28,
              decoration: BoxDecoration(
                color: dark
                    ? const Color(0x1AFFFFFF)
                    : const Color(0x1A000000),
                borderRadius: BorderRadius.circular(8),
              ),
              child: Stack(
                children: <Widget>[
                  FractionallySizedBox(
                    alignment: Alignment.centerLeft,
                    widthFactor: wifiShare.clamp(0, 1),
                    child: Container(
                      decoration: BoxDecoration(
                        color: const Color(0xFF0FCF6E),
                        borderRadius: BorderRadius.circular(8),
                      ),
                    ),
                  ),
                  Align(
                    alignment: Alignment.centerRight,
                    child: Padding(
                      padding: const EdgeInsets.only(right: 12),
                      child: Text(
                        hasData
                            ? 'Wi-Fi ${(wifiShare * 100).round()}%'
                            : '',
                        style: LbTextStyles.body.copyWith(
                          fontSize: 12,
                          fontWeight: FontWeight.w700,
                          letterSpacing: 0,
                          color: text,
                        ),
                      ),
                    ),
                  ),
                ],
              ),
            ),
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
    // Real daily usage from NowBriefCapsule.dataMap
    // (wifiBytesToday / mobileBytesToday), null when the
    // tracker has nothing to report.
    final Object? wifi = _data?['wifiBytesToday'];
    final Object? mobile = _data?['mobileBytesToday'];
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
                          period: period,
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
                        _devicesCard(dark: dark, strings: strings),
                      ),
                      const SizedBox(height: 16),
                      _stagger(
                        4,
                        _phoneCard(
                          dark: dark,
                          strings: strings,
                          level: phoneLevel is num ? phoneLevel : null,
                          charging: phoneCharging,
                        ),
                      ),
                      const SizedBox(height: 16),
                      _stagger(
                        5,
                        _dataCard(
                          dark: dark,
                          strings: strings,
                          wifi: wifi is num ? wifi : null,
                          mobile: mobile is num ? mobile : null,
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
