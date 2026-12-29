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
/// excluded. Native title/text come from the Samsung
/// Weather Insight API (WeatherInsightContentData
/// title/text), not resources, except the
/// todays_temperature header string. The clone builds
/// the same two rows from real Open-Meteo data:
/// today's high vs yesterday's high, and sunset while
/// it is still ahead. Comparison thresholds and
/// wording are clone choices (Samsung's insight
/// thresholds are server-side and unknown).
library;

import 'now_brief_period.dart';

/// True for the blue weather_background_1; false for
/// the purple weather_background_9. Brief period only,
/// never condition, never dark mode (the dark-mode
/// gate in EditableCardContainerView belongs to the
/// custom-card wrapper, not this card type).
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
