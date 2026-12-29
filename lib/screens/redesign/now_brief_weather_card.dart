/// F56: native weather card types, REA of Smart
/// Suggestions 7.3.31.4 (dex + resources.arsc + binary
/// XML layouts, 29/12/2026).
///
/// Two card types in Cường's reference images:
/// - Compact summary = WeatherDayView
///   (layout/suggestion_ui_view_weather_as_day_insight):
///   temp 48sp w300 left, condition + high/low 12sp,
///   location 12sp under them, weather icon 46dp right,
///   divider, then insight rows
///   (layout/suggestion_ui_view_weather_insight: title
///   13sp w400 #CCFCFCFF, description 13sp w600
///   #FCFCFF, marginTop 1dp, row marginBottom 12dp,
///   container marginTop 16dp, horizontal padding
///   16dp).
/// - Hourly detailed = WeatherHourlyView
///   (layout/suggestion_ui_view_weather_as_time_insight):
///   "Hourly forecast" title 17sp, hourly item strip,
///   divider, same insight rows. The clone keeps its
///   merged current-weather header above the strip
///   (established F15 layout); the strip + insight
///   section follow the native hourly card.
///
/// Selection (WeatherUtils.decideWeatherUiType, dex):
/// WeatherUiType is DAY / HOURLY / DAILY. DAY when the
/// brief type is MORNING or the hour is 01:00-05:59
/// (TimeUtils.isEveningAfterMidnightForBrief) AND the
/// Samsung Weather insight list holds no insight whose
/// type is not 3 (the numeric InsightType name for 3
/// is not evidenced; do not invent it). DAILY when
/// 21:00-23:59 (isEveningToMidnight) and brief type
/// EVENING. HOURLY otherwise. Cường reviewed both
/// designs on device and chose the detailed hourly
/// design for every period, so the compact variant is
/// deliberately not rendered; this is a clone product
/// choice, not native selection behaviour.
///
/// Colour (WeatherDayView/WeatherHourlyView setup +
/// EditableCardMapper.resolveWeatherEditableBackground,
/// dex): the background is weather_background_1 in a
/// day brief and weather_background_9 in an evening
/// brief (isDayBriefType = brief type != EVENING),
/// regardless of condition. _1 = #B36B92F9 ->
/// #B351B6FA (blue), _9 = #E58484C5 -> #998D75A3
/// (purple), gradient angle 270. The only other
/// native background is PRECIPITATION, chosen by card
/// schema (WeatherPrecipitationData /
/// weather_precipitation_data), never by the current
/// condition; the clone has no precipitation card, so
/// rain/cloud/thunder must not recolour this card.
/// F55 wrongly composed Samsung Weather widget
/// condition gradients over the native background,
/// which is why an evening cloudy card stayed blue.
///
/// Insight rows (WeatherUtils.filterInsightsForDayCard,
/// dex): at most two rows, language-matched, type 3
/// excluded. F60 dex static values: type 3 is
/// SHORT_TERM_PRECIP; UV is a native InsightType (8),
/// AIR_QUALITY 13, SUNRISE_SUNSET 16,
/// TEMPERATURE_CHANGE 12, TOMORROW_COMMENT 20. Native
/// title/text come from the Samsung Weather Insight
/// API (WeatherInsightContentData title/text), not
/// resources, except the todays_temperature header
/// string. The clone builds rows from real Open-Meteo
/// data only. Its UV value is daily-max UV, so F60
/// shows it daytime-only as "today's maximum UV";
/// after sunset current AQI, then tomorrow's range,
/// fill the second row. Comparison thresholds and
/// wording are clone choices (Samsung's insight
/// thresholds are server-side and unknown).
library;

import 'now_brief_period.dart';

/// True for the blue weather_background_1; false for
/// the purple weather_background_9. Brief period only,
/// never condition, never dark mode (the dark-mode
/// gate in EditableCardContainerView belongs to the
/// custom-card wrapper, not this card type).
/// F66 automatic weather/location cadence. Entry and
/// foreground return always check the current place;
/// while Brief stays open the next check is 30 minutes
/// after the last fetched/checked/attempted activity.
const Duration nowBriefWeatherRefreshInterval = Duration(minutes: 30);

bool nowBriefWeatherRefreshDue({
  required DateTime now,
  required DateTime? lastActivity,
}) =>
    lastActivity == null ||
    now.difference(lastActivity) >= nowBriefWeatherRefreshInterval;

Duration nowBriefWeatherNextRefreshDelay({
  required DateTime now,
  required DateTime? lastActivity,
}) {
  if (nowBriefWeatherRefreshDue(now: now, lastActivity: lastActivity)) {
    return Duration.zero;
  }
  return nowBriefWeatherRefreshInterval - now.difference(lastActivity!);
}

bool nowBriefWeatherBlueBackground(NowBriefPeriod period) =>
    period != NowBriefPeriod.evening && period != NowBriefPeriod.night;

enum NowBriefTempComparison {
  higher,
  aLittleHigher,
  similar,
  aLittleLower,
  lower,
}

/// Today's high vs yesterday's high, rounded degrees.
/// Clone thresholds: 1-2 degrees is "a little",
/// 3+ is plain higher/lower, 0 is similar.
NowBriefTempComparison nowBriefTempComparison(
  num todayHigh,
  num yesterdayHigh,
) {
  final int delta = todayHigh.round() - yesterdayHigh.round();
  if (delta >= 3) return NowBriefTempComparison.higher;
  if (delta >= 1) return NowBriefTempComparison.aLittleHigher;
  if (delta <= -3) return NowBriefTempComparison.lower;
  if (delta <= -1) return NowBriefTempComparison.aLittleLower;
  return NowBriefTempComparison.similar;
}

/// F60: daily-max UV is a daytime row only. After
/// sunset it must not read as a current UV index.
bool nowBriefShowUvInsight({
  required bool isDay,
  required bool hasSunset,
  required bool sunsetAhead,
}) => isDay && (!hasSunset || sunsetAhead);

/// F62: tap-to-grant feedback phases for the weather
/// card. Tapping a card with no weather (or no ward)
/// must react in the same frame — permission dialog,
/// then GPS/geocode/Open-Meteo — instead of looking
/// frozen until data lands. Denied/error phases stay
/// on the card as honest, tappable retry states; they
/// never invent weather.
enum NowBriefWeatherTapPhase {
  idle,
  permission,
  locating,
  denied,
  permanentDenied,
  error,
  openFailed,
}

bool nowBriefWeatherTapBusy(NowBriefWeatherTapPhase phase) =>
    phase == NowBriefWeatherTapPhase.permission ||
    phase == NowBriefWeatherTapPhase.locating;

/// Phase after the native permission request returns
/// its status map: granted moves on to locating,
/// a permanent denial is named as such (the dialog
/// will not reappear), anything else is a plain
/// denial the user can retry by tapping again.
NowBriefWeatherTapPhase nowBriefWeatherPhaseAfterPermission(
  Map<dynamic, dynamic>? status,
) {
  if (status == null) return NowBriefWeatherTapPhase.error;
  if (status['permissionGranted'] == true) {
    return NowBriefWeatherTapPhase.locating;
  }
  if (status['permanentDenied'] == true) {
    return NowBriefWeatherTapPhase.permanentDenied;
  }
  return NowBriefWeatherTapPhase.denied;
}

/// Phase after the GPS/geocode/fetch refresh: a real
/// temperature ends the tap flow (ward may still be
/// absent — the card stays tappable for the precise
/// fix, F60); no temperature is an honest error.
NowBriefWeatherTapPhase nowBriefWeatherPhaseAfterRefresh(
  Map<dynamic, dynamic>? status,
) {
  if (status != null && status['temperature'] is num) {
    return NowBriefWeatherTapPhase.idle;
  }
  return NowBriefWeatherTapPhase.error;
}

enum NowBriefSunEventKind { sunrise, sunset }

/// One column of the six-slot hourly strip: either a
/// real hourly forecast item or a real sunrise/sunset
/// event inserted at its chronological position.
class NowBriefWeatherStripSlot {
  const NowBriefWeatherStripSlot.hourly(this.at, this.hourly) : sunEvent = null;

  const NowBriefWeatherStripSlot.sun(this.at, this.sunEvent) : hourly = null;

  final DateTime at;
  final Map<dynamic, dynamic>? hourly;
  final NowBriefSunEventKind? sunEvent;

  bool get isSunEvent => sunEvent != null;
}

/// F60 amendment (Cường + native reference): the strip
/// always holds six columns. A sunrise/sunset whose
/// real time falls inside the six-hour window starting
/// at [windowStart] (the current hour) is inserted
/// chronologically — time on top, Samsung sun icon,
/// truncated label in the temperature row, exactly as
/// the reference 17:41 "Hoàng…" column — and the last
/// hourly column drops off so the total stays six.
/// Events outside the window never appear; an event in
/// the current hour still shows even minutes after it
/// passed, because its hour column is on screen. On an
/// exact-hour tie the event column precedes that hour.
List<NowBriefWeatherStripSlot> nowBriefWeatherStrip({
  required List<dynamic> hourly,
  required DateTime windowStart,
  required Iterable<DateTime> sunrises,
  required Iterable<DateTime> sunsets,
  int slotCount = 6,
}) {
  final DateTime windowEnd = windowStart.add(Duration(hours: slotCount));
  bool inWindow(DateTime at) =>
      !at.isBefore(windowStart) && at.isBefore(windowEnd);

  final List<NowBriefWeatherStripSlot> events =
      <NowBriefWeatherStripSlot>[
        for (final DateTime at in sunrises)
          if (inWindow(at))
            NowBriefWeatherStripSlot.sun(at, NowBriefSunEventKind.sunrise),
        for (final DateTime at in sunsets)
          if (inWindow(at))
            NowBriefWeatherStripSlot.sun(at, NowBriefSunEventKind.sunset),
      ]..sort(
        (NowBriefWeatherStripSlot a, NowBriefWeatherStripSlot b) =>
            a.at.compareTo(b.at),
      );
  final List<NowBriefWeatherStripSlot> keptEvents = events
      .take(slotCount)
      .toList();

  final List<NowBriefWeatherStripSlot> hours = <NowBriefWeatherStripSlot>[];
  for (final dynamic item in hourly) {
    if (item is! Map) continue;
    final DateTime? at = DateTime.tryParse(item['time']?.toString() ?? '');
    if (at == null || at.isBefore(windowStart)) continue;
    hours.add(NowBriefWeatherStripSlot.hourly(at, item));
  }
  hours.sort(
    (NowBriefWeatherStripSlot a, NowBriefWeatherStripSlot b) =>
        a.at.compareTo(b.at),
  );

  final List<NowBriefWeatherStripSlot> slots =
      <NowBriefWeatherStripSlot>[
        ...hours.take(slotCount - keptEvents.length),
        ...keptEvents,
      ]..sort((NowBriefWeatherStripSlot a, NowBriefWeatherStripSlot b) {
        final int byTime = a.at.compareTo(b.at);
        if (byTime != 0) return byTime;
        if (a.isSunEvent == b.isSunEvent) return 0;
        return a.isSunEvent ? -1 : 1;
      });
  return slots;
}

/// F67: the sun insight names the NEXT solar event,
/// not always today's sunset. At 00:53 today's sunset
/// (17:40) is still ahead, so the old sunset-only row
/// read "don't miss sunset" all night; the next event
/// then is sunrise. Before sunrise -> sunrise, daytime
/// -> sunset, after sunset -> tomorrow's sunrise.
/// Only real Open-Meteo times; null when none is ahead.
NowBriefWeatherStripSlot? nowBriefNextSunEvent({
  required DateTime now,
  required Iterable<DateTime> sunrises,
  required Iterable<DateTime> sunsets,
}) {
  NowBriefWeatherStripSlot? next;
  void consider(DateTime at, NowBriefSunEventKind kind) {
    if (!at.isAfter(now)) return;
    if (next == null || at.isBefore(next!.at)) {
      next = NowBriefWeatherStripSlot.sun(at, kind);
    }
  }

  for (final DateTime at in sunrises) {
    consider(at, NowBriefSunEventKind.sunrise);
  }
  for (final DateTime at in sunsets) {
    consider(at, NowBriefSunEventKind.sunset);
  }
  return next;
}
