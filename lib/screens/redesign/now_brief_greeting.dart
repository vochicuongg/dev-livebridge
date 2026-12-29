/// F55: Now Brief page greeting (title + subtitle),
/// REA of Smart Suggestions 7.3.31.4
/// (BriefMessageRepository + TimeType/WeatherType +
/// resources.arsc greeting_*/insight_description_*).
///
/// Native mechanism, proven in dex:
/// - The page title/subtitle are NOT chosen on the
///   page. GreetingView binds Greeting(title, subTitle)
///   built from the document's insight messages; when
///   the LLM path runs (SUPPORT_BRIEF_MESSAGE_LLM_BG,
///   BriefContentGenerator.getNowBriefMessage: "two
///   concise, insightful sentences" from the insight
///   list, cached by exact input) the wording is
///   GenAI and unknowable offline. The clone has no
///   LLM, so it uses the evidenced non-LLM candidate
///   pools below — never invented copy.
/// - BriefMessageRepository.getTitleMessages(timeType,
///   weatherType) = time-based list + weather-based
///   list (weather list empty when no weather type);
///   getInsightMessages likewise for the subtitle.
///   Which candidate native finally shows is decided
///   upstream (theme/document generation), not in the
///   repository; the clone picks deterministically by
///   day-of-year so the greeting rotates daily through
///   the proven pool instead of freezing on one entry.
///   That rotation is a clone choice, labelled as such.
/// - TimeType buckets (endTime in the enum): LateNight
///   under 4, Dawn under 6, EarlyMorning under 9,
///   LateMorning under 12, EarlyAfternoon under 15,
///   LateAfternoon under 18, Evening under 22, Night
///   under 24. This is the page-greeting clock;
///   the capsule period policy is separate and
///   unchanged.
/// - Weekend lists replace the time lists when
///   DateUtils.isWeekendForBrief (weekend, with the
///   LateNight hours counted to the starting day).
/// - Weather title matrix greeting_condition_daypart: sunny only
///   morning/afternoon, shower/hurricane morning only,
///   every other condition all four day parts. Weather
///   subtitle exists only for the morning conditions
///   (sunny/cloudy/rainy/snowy/windy) plus the generic
///   early_morning_1/evening_1/night_2 fallbacks for
///   fog/shower/thunder.
/// - Strings below are verbatim en/vi/ru resources;
///   %1$s/%2$s highlight markers are stripped (native
///   renders them as accent spans; the clone header is
///   plain text). Other app languages fall back to en,
///   matching AppStrings.tr behaviour for these keys.
library;

enum NowBriefTimeType {
  lateNight,
  dawn,
  earlyMorning,
  lateMorning,
  earlyAfternoon,
  lateAfternoon,
  evening,
  night,
}

NowBriefTimeType nowBriefTimeTypeAt(DateTime now) {
  final int hour = now.hour;
  if (hour < 4) return NowBriefTimeType.lateNight;
  if (hour < 6) return NowBriefTimeType.dawn;
  if (hour < 9) return NowBriefTimeType.earlyMorning;
  if (hour < 12) return NowBriefTimeType.lateMorning;
  if (hour < 15) return NowBriefTimeType.earlyAfternoon;
  if (hour < 18) return NowBriefTimeType.lateAfternoon;
  if (hour < 22) return NowBriefTimeType.evening;
  return NowBriefTimeType.night;
}

/// DateUtils.isWeekendForBrief: Saturday/Sunday, with
/// LateNight (00:00-04:00) counted to the day that is
/// ending, so early Saturday is still Friday's brief
/// and early Monday still Sunday's.
bool nowBriefIsWeekend(DateTime now) {
  final DateTime day = now.hour < 4
      ? now.subtract(const Duration(days: 1))
      : now;
  return day.weekday >= DateTime.saturday;
}

/// WeatherType subset the clone can prove from
/// Open-Meteo WMO code + temperature. Hot/cold use
/// temperature thresholds that are a clone choice
/// (native thresholds live in its weather pipeline,
/// not in BriefMessageRepository); dust/hail/
/// hurricane/windy have no Open-Meteo signal here and
/// are never claimed.
enum NowBriefWeatherType {
  sunny,
  cloudy,
  fog,
  rain,
  shower,
  thunder,
  snow,
  hot,
  cold,
}

NowBriefWeatherType? nowBriefWeatherType({
  required int code,
  required double? temperature,
}) {
  if (code < 0) return null;
  if (code >= 95) return NowBriefWeatherType.thunder;
  if ((code >= 71 && code <= 77) || code == 85 || code == 86) {
    return NowBriefWeatherType.snow;
  }
  if (code >= 80 && code <= 82) {
    return NowBriefWeatherType.shower;
  }
  if ((code >= 51 && code <= 67)) {
    return NowBriefWeatherType.rain;
  }
  if (code == 45 || code == 48) return NowBriefWeatherType.fog;
  if (temperature != null && temperature >= 35) {
    return NowBriefWeatherType.hot;
  }
  if (temperature != null && temperature <= 10) {
    return NowBriefWeatherType.cold;
  }
  if (code >= 2) return NowBriefWeatherType.cloudy;
  return NowBriefWeatherType.sunny;
}

const Map<NowBriefTimeType, List<String>> _timeTitles =
    <NowBriefTimeType, List<String>>{
      NowBriefTimeType.dawn: <String>['greeting_dawn_1', 'greeting_dawn_2'],
      NowBriefTimeType.earlyMorning: <String>[
        'greeting_early_morning_1',
        'greeting_early_morning_2',
      ],
      NowBriefTimeType.lateMorning: <String>[
        'greeting_full_morning_1',
        'greeting_morning_1',
      ],
      NowBriefTimeType.earlyAfternoon: <String>[
        'greeting_early_afternoon_1',
        'greeting_early_afternoon_2',
        'greeting_early_afternoon_3',
      ],
      NowBriefTimeType.lateAfternoon: <String>[
        'greeting_afternoon_1',
        'greeting_afternoon_2',
        'greeting_afternoon_3',
      ],
      NowBriefTimeType.evening: <String>[
        'greeting_evening_1',
        'greeting_evening_2',
        'greeting_evening_3',
        'greeting_evening_4',
      ],
      NowBriefTimeType.night: <String>[
        'greeting_night_2',
        'greeting_night_3',
        'greeting_night_4',
      ],
      NowBriefTimeType.lateNight: <String>[
        'greeting_night_1',
        'greeting_late_night_1',
      ],
    };

const Map<NowBriefTimeType, List<String>> _weekendTitles =
    <NowBriefTimeType, List<String>>{
      NowBriefTimeType.dawn: <String>['greeting_weekend_dawn'],
      NowBriefTimeType.earlyMorning: <String>[
        'greeting_weekend_early_morning_1',
        'greeting_weekend_early_morning_2',
      ],
      NowBriefTimeType.lateMorning: <String>[
        'greeting_weekend_morning_1',
        'greeting_weekend_morning_2',
      ],
      NowBriefTimeType.earlyAfternoon: <String>[
        'greeting_weekend_ealry_afternoon_1',
        'greeting_weekend_early_afternoon_2',
      ],
      NowBriefTimeType.lateAfternoon: <String>[
        'greeting_weekend_afternoon_1',
        'greeting_weekend_afternoon_2',
      ],
      NowBriefTimeType.evening: <String>[
        'greeting_weekend_evening_1',
        'greeting_weekend_evening_2',
      ],
      NowBriefTimeType.night: <String>['greeting_weekend_night_1'],
      NowBriefTimeType.lateNight: <String>['greeting_weekend_night_2'],
    };

const Map<NowBriefTimeType, List<String>> _timeInsights =
    <NowBriefTimeType, List<String>>{
      NowBriefTimeType.dawn: <String>['insight_description_dawn_1'],
      NowBriefTimeType.earlyMorning: <String>[
        'insight_description_early_morning_1',
        'insight_description_early_morning_2',
        'insight_description_early_morning_3',
        'insight_description_full_morning_1',
      ],
      NowBriefTimeType.lateMorning: <String>[
        'insight_description_early_morning_1',
        'insight_description_full_morning_1',
        'insight_description_morning_base_1',
      ],
      NowBriefTimeType.earlyAfternoon: <String>[
        'insight_description_afternoon_3',
        'insight_description_early_afternoon_2',
        'insight_description_early_afternoon_3',
      ],
      NowBriefTimeType.lateAfternoon: <String>[
        'insight_description_afternoon_2',
        'insight_description_early_afternoon_1',
      ],
      NowBriefTimeType.evening: <String>[
        'insight_description_evening_1',
        'insight_description_evening_2',
        'insight_description_evening_3',
      ],
      NowBriefTimeType.night: <String>[
        'insight_description_night_1',
        'insight_description_night_2',
        'insight_description_night_3',
      ],
      NowBriefTimeType.lateNight: <String>[
        'insight_description_night_1',
        'insight_description_night_2',
        'insight_description_night_3',
      ],
    };

const Map<NowBriefTimeType, List<String>> _weekendInsights =
    <NowBriefTimeType, List<String>>{
      NowBriefTimeType.dawn: <String>['insight_description_weekend_dawn'],
      NowBriefTimeType.earlyMorning: <String>[
        'insight_description_weekend_fully_morning_2',
        'insight_description_weekend_early_morning_1',
        'insight_description_weekend_early_morning_2',
      ],
      NowBriefTimeType.lateMorning: <String>[
        'insight_description_weekend_fully_morning_2',
        'insight_description_weekend_morning_1',
      ],
      NowBriefTimeType.earlyAfternoon: <String>[
        'insight_description_weekend_fully_afternoon_1',
        'insight_description_weekend_early_afternoon_1',
        'insight_description_weekend_early_afternoon_2',
      ],
      NowBriefTimeType.lateAfternoon: <String>[
        'insight_description_weekend_fully_afternoon_1',
        'insight_description_weekend_afternoon_1',
        'insight_description_weekend_afternoon_2',
      ],
      NowBriefTimeType.evening: <String>['insight_description_weekend_night_1'],
      NowBriefTimeType.night: <String>[
        'greeting_weekend_night_3',
        'greeting_weekend_night_4',
      ],
      NowBriefTimeType.lateNight: <String>[
        'greeting_weekend_late_night_1',
        'greeting_weekend_late_night_2',
      ],
    };

String _dayPart(NowBriefTimeType type) {
  switch (type) {
    case NowBriefTimeType.dawn:
    case NowBriefTimeType.earlyMorning:
    case NowBriefTimeType.lateMorning:
      return 'morning';
    case NowBriefTimeType.earlyAfternoon:
    case NowBriefTimeType.lateAfternoon:
      return 'afternoon';
    case NowBriefTimeType.evening:
      return 'evening';
    case NowBriefTimeType.night:
    case NowBriefTimeType.lateNight:
      return 'night';
  }
}

List<String> _weatherTitles(
  NowBriefTimeType type,
  NowBriefWeatherType? weather,
) {
  if (weather == null) return const <String>[];
  final String part = _dayPart(type);
  switch (weather) {
    case NowBriefWeatherType.sunny:
      // Native: sunny has morning/afternoon only;
      // evening/night fall back to the time list.
      if (part == 'morning') {
        return const <String>['greeting_sunny_morning'];
      }
      if (part == 'afternoon') {
        return const <String>['greeting_sunny_afternoon'];
      }
      return const <String>[];
    case NowBriefWeatherType.shower:
      return part == 'morning'
          ? const <String>['greeting_shower_morning']
          : const <String>[];
    case NowBriefWeatherType.cloudy:
      return <String>['greeting_cloudy_$part'];
    case NowBriefWeatherType.fog:
      return <String>['greeting_foggy_$part'];
    case NowBriefWeatherType.rain:
      return <String>['greeting_rainy_$part'];
    case NowBriefWeatherType.thunder:
      return <String>['greeting_thunder_$part'];
    case NowBriefWeatherType.snow:
      return <String>['greeting_snowy_$part'];
    case NowBriefWeatherType.hot:
      return <String>['greeting_hot_$part'];
    case NowBriefWeatherType.cold:
      return <String>['greeting_cold_$part'];
  }
}

List<String> _weatherInsights(
  NowBriefTimeType type,
  NowBriefWeatherType? weather,
) {
  if (weather == null) return const <String>[];
  final String part = _dayPart(type);
  switch (weather) {
    case NowBriefWeatherType.sunny:
      return part == 'morning'
          ? const <String>['insight_description_sunny_morning']
          : const <String>[];
    case NowBriefWeatherType.cloudy:
      return part == 'morning'
          ? const <String>['insight_description_cloudy_morning']
          : const <String>[];
    case NowBriefWeatherType.rain:
    case NowBriefWeatherType.shower:
      if (part == 'morning') {
        return const <String>['insight_description_rainy_morning'];
      }
      return _genericWeatherInsight(part);
    case NowBriefWeatherType.snow:
      return part == 'morning'
          ? const <String>['insight_description_snowy_morning']
          : const <String>[];
    case NowBriefWeatherType.fog:
    case NowBriefWeatherType.thunder:
      return _genericWeatherInsight(part);
    case NowBriefWeatherType.hot:
    case NowBriefWeatherType.cold:
      return const <String>[];
  }
}

/// Native generic weather-insight fallbacks, proven
/// for fog/shower/thunder (and rain outside morning):
/// morning early_morning_1, evening evening_1, night
/// night_2, afternoon none.
List<String> _genericWeatherInsight(String part) {
  switch (part) {
    case 'morning':
      return const <String>['insight_description_early_morning_1'];
    case 'evening':
      return const <String>['insight_description_evening_1'];
    case 'night':
      return const <String>['insight_description_night_2'];
    default:
      return const <String>[];
  }
}

String _pick(List<String> pool, DateTime now, String language) {
  final int dayOfYear = now.difference(DateTime(now.year)).inDays;
  final String key = pool[dayOfYear % pool.length];
  final ({String en, String vi, String ru})? entry = _greetingStrings[key];
  if (entry == null) return key;
  if (language.startsWith('vi')) return entry.vi;
  if (language.startsWith('ru')) return entry.ru;
  return entry.en;
}

/// Page title: time/weekend pool + weather pool,
/// exactly BriefMessageRepository.getTitleMessages
/// composition. Daily rotation is the clone choice
/// documented at the top of this file.
String nowBriefGreetingTitle({
  required DateTime now,
  required String language,
  required NowBriefWeatherType? weather,
}) {
  final NowBriefTimeType type = nowBriefTimeTypeAt(now);
  final List<String> pool = <String>[
    ...(nowBriefIsWeekend(now) ? _weekendTitles[type]! : _timeTitles[type]!),
    ..._weatherTitles(type, weather),
  ];
  return _pick(pool, now, language);
}

/// Page subtitle: insight pool, same composition.
String nowBriefGreetingSubtitle({
  required DateTime now,
  required String language,
  required NowBriefWeatherType? weather,
}) {
  final NowBriefTimeType type = nowBriefTimeTypeAt(now);
  final List<String> pool = <String>[
    ...(nowBriefIsWeekend(now)
        ? _weekendInsights[type]!
        : _timeInsights[type]!),
    ..._weatherInsights(type, weather),
  ];
  return _pick(pool, now, language);
}

const Map<String, ({String en, String vi, String ru})>
_greetingStrings = <String, ({String en, String vi, String ru})>{
  'greeting_afternoon_1': (
    en: 'The day rolls on',
    vi: 'Đã hết nửa ngày',
    ru: 'День продолжается',
  ),
  'greeting_afternoon_2': (
    en: 'Wishing you well',
    vi: 'Chúc bạn may mắn',
    ru: 'Всего наилучшего',
  ),
  'greeting_afternoon_3': (
    en: 'Have a good day',
    vi: 'Một ngày tốt lành',
    ru: 'Хорошего дня',
  ),
  'greeting_cloudy_afternoon': (
    en: 'Cloudy afternoon',
    vi: 'Chiều mây mù',
    ru: 'Облачность днем',
  ),
  'greeting_cloudy_day': (
    en: 'Cloudy day',
    vi: 'Ngày mây mù',
    ru: 'Пасмурн. день',
  ),
  'greeting_cloudy_evening': (
    en: 'Cloudy evening',
    vi: 'Tối mây mù',
    ru: 'Пасмурн. вечер',
  ),
  'greeting_cloudy_morning': (
    en: 'Cloudy morning',
    vi: 'Buổi sáng âm u',
    ru: 'Облачное утро',
  ),
  'greeting_cloudy_night': (
    en: 'Cloudy night',
    vi: 'Đêm mây mù',
    ru: 'Пасмурн. ночь',
  ),
  'greeting_cold_afternoon': (
    en: 'Cold afternoon',
    vi: 'Chiều se lạnh',
    ru: 'Холод днем',
  ),
  'greeting_cold_day': (en: 'Cold day', vi: 'Ngày se lạnh', ru: 'Холодн. день'),
  'greeting_cold_evening': (
    en: 'Cold evening',
    vi: 'Tối se lạnh',
    ru: 'Холодный вечер',
  ),
  'greeting_cold_morning': (
    en: 'Cold morning',
    vi: 'Sáng se lạnh',
    ru: 'Холодное утро',
  ),
  'greeting_cold_night': (
    en: 'Cold night',
    vi: 'Đêm se lạnh',
    ru: 'Холодная ночь',
  ),
  'greeting_dawn_1': (
    en: 'Hello early bird',
    vi: 'Chào mừng dậy sớm',
    ru: 'Привет, ранняя пташка',
  ),
  'greeting_dawn_2': (
    en: 'A new days here',
    vi: 'Ngày mới đã đến',
    ru: 'Новый день настал',
  ),
  'greeting_dust_afternoon': (
    en: 'Dust afternoon',
    vi: 'Chiều nhiều bụi',
    ru: 'Запыленность днем',
  ),
  'greeting_dust_day': (en: 'Dust day', vi: 'Ngày bụi bặm', ru: 'Пыльный день'),
  'greeting_dust_evening': (
    en: 'Dust evening',
    vi: 'Tối nhiều bụi',
    ru: 'Пыльный вечер',
  ),
  'greeting_dust_morning': (
    en: 'Dust morning',
    vi: 'Sáng bụi bặm',
    ru: 'Пыльное утро',
  ),
  'greeting_dust_night': (
    en: 'Dust night',
    vi: 'Đêm nhiều bụi',
    ru: 'Пыльная ночь',
  ),
  'greeting_early_afternoon_1': (
    en: 'Good afternoon',
    vi: 'Chiều vui vẻ',
    ru: 'Добрый день',
  ),
  'greeting_early_afternoon_2': (
    en: 'Midday brief',
    vi: 'Gợi ý trưa',
    ru: 'Днев. сводка',
  ),
  'greeting_early_afternoon_3': (
    en: 'Afternoon energy',
    vi: 'Năng lượng chiều',
    ru: 'Энергичный день',
  ),
  'greeting_early_morning_1': (
    en: 'Good morning',
    vi: 'Trời đã sáng',
    ru: 'Доброе утро',
  ),
  'greeting_early_morning_2': (
    en: 'Fresh start today',
    vi: 'Bắt đầu ngày mới',
    ru: 'Начало нового дня',
  ),
  'greeting_evening_1': (
    en: 'Good evening',
    vi: 'Trời đã tối',
    ru: 'Добрый вечер',
  ),
  'greeting_evening_2': (
    en: 'Evening brief',
    vi: 'Tóm tắt buổi tối',
    ru: 'Вечерняя сводка',
  ),
  'greeting_evening_3': (
    en: 'Evening check-in',
    vi: 'Điểm tin buổi tối',
    ru: 'Вечерняя проверка',
  ),
  'greeting_evening_4': (
    en: 'Evening is here',
    vi: 'Trời tối rồi',
    ru: 'Вечер начался',
  ),
  'greeting_foggy_afternoon': (
    en: 'Foggy afternoon',
    vi: 'Chiều sương mù',
    ru: 'Туман днем',
  ),
  'greeting_foggy_day': (
    en: 'Foggy day',
    vi: 'Ngày sương mù',
    ru: 'Туманный день',
  ),
  'greeting_foggy_evening': (
    en: 'Foggy evening',
    vi: 'Tối sương mù',
    ru: 'Туманн. вечер',
  ),
  'greeting_foggy_morning': (
    en: 'Foggy morning',
    vi: 'Sáng sương mù',
    ru: 'Туманное утро',
  ),
  'greeting_foggy_night': (
    en: 'Foggy night',
    vi: 'Đêm sương mù',
    ru: 'Туманн. ночь',
  ),
  'greeting_full_morning_1': (
    en: 'Time to shine',
    vi: 'Đón nắng nào',
    ru: 'Пора вставать',
  ),
  'greeting_hail_afternoon': (
    en: 'Frosty afternoon',
    vi: 'Chiều giá lạnh',
    ru: 'Мороз днем',
  ),
  'greeting_hail_day': (
    en: 'Frosty day',
    vi: 'Ngày giá lạnh',
    ru: 'Морозный день',
  ),
  'greeting_hail_evening': (
    en: 'Frosty evening',
    vi: 'Tối giá lạnh',
    ru: 'Морозн. вечер',
  ),
  'greeting_hail_morning': (
    en: 'Frosty morning',
    vi: 'Sáng giá lạnh',
    ru: 'Морозное утро',
  ),
  'greeting_hail_night': (
    en: 'Frosty night',
    vi: 'Đêm giá lạnh',
    ru: 'Морозная ночь',
  ),
  'greeting_hot_afternoon': (
    en: 'Hot afternoon',
    vi: 'Chiều nóng nực',
    ru: 'Жара днем',
  ),
  'greeting_hot_day': (en: 'Hot day', vi: 'Ngày nóng nực', ru: 'Жаркий день'),
  'greeting_hot_evening': (
    en: 'Hot evening',
    vi: 'Tối nóng nực',
    ru: 'Жаркий вечер',
  ),
  'greeting_hot_morning': (
    en: 'Hot morning',
    vi: 'Sáng nóng nực',
    ru: 'Жаркое утро',
  ),
  'greeting_hot_night': (
    en: 'Hot night',
    vi: 'Đêm nóng nực',
    ru: 'Жаркая ночь',
  ),
  'greeting_hurricane_morning': (
    en: 'Strong winds',
    vi: 'Gió mạnh',
    ru: 'Сильный ветер',
  ),
  'greeting_late_night_1': (
    en: 'Late night brief',
    vi: 'Gợi ý đêm khuya',
    ru: 'Ночная сводка',
  ),
  'greeting_morning_1': (
    en: 'Morning brief',
    vi: 'Tóm tắt buổi sáng',
    ru: 'Утренняя сводка',
  ),
  'greeting_new_updates': (
    en: 'New updates',
    vi: 'Cập nhật mới',
    ru: 'Обновления',
  ),
  'greeting_new_years_day': (
    en: 'Happy new year!',
    vi: 'Chúc mừng năm mới!',
    ru: 'С Новым годом!',
  ),
  'greeting_new_years_eve': (
    en: 'Goodbye %s!',
    vi: 'Tạm biệt %s!',
    ru: 'Прощай, %s!',
  ),
  'greeting_night_1': (
    en: 'Late night recap',
    vi: 'Tổng kết đêm muộn',
    ru: 'Ночной обзор',
  ),
  'greeting_night_2': (
    en: 'Tonight\'s brief',
    vi: 'Gợi ý buổi tối',
    ru: 'Кратко о ночи',
  ),
  'greeting_night_3': (en: 'End of the day', vi: 'Cuối ngày', ru: 'Конец дня'),
  'greeting_night_4': (
    en: 'It\'s getting late',
    vi: 'Trời đã muộn rồi',
    ru: 'Становится поздно',
  ),
  'greeting_rainy_afternoon': (
    en: 'Rainy afternoon',
    vi: 'Chiều có mưa',
    ru: 'Дождь днем',
  ),
  'greeting_rainy_day': (
    en: 'Rainy day',
    vi: 'Ngày có mưa',
    ru: 'Дождлив. день',
  ),
  'greeting_rainy_evening': (
    en: 'Rainy evening',
    vi: 'Tối có mưa',
    ru: 'Дождл. вечер',
  ),
  'greeting_rainy_morning': (
    en: 'Rainy morning',
    vi: 'Sáng có mưa',
    ru: 'Дождл. утро',
  ),
  'greeting_rainy_night': (
    en: 'Rainy night',
    vi: 'Đêm có mưa',
    ru: 'Дождлив. ночь',
  ),
  'greeting_recall_list': (
    en: '오늘 꼭 기억할 것들',
    vi: '오늘 꼭 기억할 것들',
    ru: '오늘 꼭 기억할 것들',
  ),
  'greeting_shower_morning': (en: 'Rain showers', vi: 'Mưa rào', ru: 'Ливни'),
  'greeting_snowy_afternoon': (
    en: 'Snowy afternoon',
    vi: 'Chiều tuyết rơi',
    ru: 'Снег днем',
  ),
  'greeting_snowy_day': (
    en: 'Snowy day',
    vi: 'Ngày có tuyết',
    ru: 'Снежный день',
  ),
  'greeting_snowy_evening': (
    en: 'Snowy evening',
    vi: 'Tối tuyết rơi',
    ru: 'Снежный вечер',
  ),
  'greeting_snowy_morning': (
    en: 'Snowy morning',
    vi: 'Sáng có tuyết',
    ru: 'Снежное утро',
  ),
  'greeting_snowy_night': (
    en: 'Snowy night',
    vi: 'Đêm tuyết rơi',
    ru: 'Снежная ночь',
  ),
  'greeting_sunny_afternoon': (
    en: 'Sunny afternoon',
    vi: 'Chiều có nắng',
    ru: 'Солнце днем',
  ),
  'greeting_sunny_day': (
    en: 'Sunny day',
    vi: 'Ngày có nắng',
    ru: 'Солнечн. день',
  ),
  'greeting_sunny_morning': (
    en: 'Sunny morning',
    vi: 'Sáng nắng ấm',
    ru: 'Солнечн. утро',
  ),
  'greeting_thunder_afternoon': (
    en: 'Stormy afternoon',
    vi: 'Chiều có giông',
    ru: 'Гроза днем',
  ),
  'greeting_thunder_day': (
    en: 'Stormy day',
    vi: 'Ngày có giông',
    ru: 'Грозовой день',
  ),
  'greeting_thunder_evening': (
    en: 'Stormy evening',
    vi: 'Tối có giông',
    ru: 'Грозовой вечер',
  ),
  'greeting_thunder_morning': (
    en: 'Stormy morning',
    vi: 'Sáng có giông',
    ru: 'Шторм утром',
  ),
  'greeting_thunder_night': (
    en: 'Stormy night',
    vi: 'Đêm có giông',
    ru: 'Грозовая ночь',
  ),
  'greeting_transportation': (
    en: 'Need a ride to %s?',
    vi: 'Bạn cần chở đến %s?',
    ru: 'Нужно доехать до события “%s”?',
  ),
  'greeting_ttl_1': (en: 'Time to go', vi: 'Đã tới giờ', ru: 'Выходите'),
  'greeting_ttl_2': (en: 'Leave now', vi: 'Rời ngay', ru: 'Выйти'),
  'greeting_view_briefing': (
    en: 'View briefing',
    vi: 'Xem đề xuất',
    ru: 'Сводка',
  ),
  'greeting_wake_up_brief': (
    en: 'Wake-up brief',
    vi: 'Gợi ý khi ngủ dậy',
    ru: 'Сводка пробужд.',
  ),
  'greeting_weekend_afternoon_1': (
    en: 'Enjoy the weekend',
    vi: 'Cuối tuần vui vẻ',
    ru: 'Хороших выходных',
  ),
  'greeting_weekend_afternoon_2': (
    en: 'Weekend continues',
    vi: 'Cuối tuần lại đến',
    ru: 'Выходн. в разгаре',
  ),
  'greeting_weekend_dawn': (
    en: 'Weekend vibes',
    vi: 'Không khí cuối tuần',
    ru: 'Настр. выходных',
  ),
  'greeting_weekend_ealry_afternoon_1': (
    en: 'Weekend afternoon',
    vi: 'Chiều cuối tuần',
    ru: 'Выходные: день',
  ),
  'greeting_weekend_early_afternoon_2': (
    en: 'Weekend energy',
    vi: 'N.lượng cuối tuần',
    ru: 'Выходные: энергия',
  ),
  'greeting_weekend_early_morning_1': (
    en: 'Weekend morning',
    vi: 'Sáng cuối tuần',
    ru: 'Выходные: утро',
  ),
  'greeting_weekend_early_morning_2': (
    en: 'Weekend wake-up',
    vi: 'Dậy vào cuối tuần',
    ru: 'Выходн.: пробужд.',
  ),
  'greeting_weekend_evening_1': (
    en: 'Weekend evening',
    vi: 'Tối cuối tuần',
    ru: 'Выходные: вечер',
  ),
  'greeting_weekend_evening_2': (
    en: 'Weekend check-in',
    vi: 'Đi chơi cuối tuần',
    ru: 'Выходные: места',
  ),
  'greeting_weekend_late_night_1': (
    en: 'Have a pleasant weekend.',
    vi: 'Chúc bạn cuối tuần trọn vẹn.',
    ru: 'Хороших выходных.',
  ),
  'greeting_weekend_late_night_2': (
    en: 'Enjoy this weekend night.',
    vi: 'Buổi tối cuối tuần vui vẻ nhé.',
    ru: 'Насладитесь ночью выходного.',
  ),
  'greeting_weekend_morning_1': (
    en: 'Weekend time',
    vi: 'Ngày cuối tuần',
    ru: 'Выходные',
  ),
  'greeting_weekend_morning_2': (
    en: 'It\'s the weekend',
    vi: 'Đến cuối tuần rồi',
    ru: 'Время выходных',
  ),
  'greeting_weekend_night_1': (
    en: 'Weekend night',
    vi: 'Đêm cuối tuần',
    ru: 'Выходные: ночь',
  ),
  'greeting_weekend_night_2': (
    en: 'Weekend nightcap',
    vi: 'Nhâm nhi c.tuần',
    ru: 'Выходные: поздно',
  ),
  'greeting_weekend_night_3': (
    en: 'Enjoy this weekend night.',
    vi: 'Buổi tối cuối tuần vui vẻ nhé.',
    ru: 'Насладитесь ночью выходного.',
  ),
  'greeting_weekend_night_4': (
    en: 'Wishing you a great weekend night.',
    vi: 'Chúc bạn buổi tối cuối tuần thật tuyệt.',
    ru: 'Желаем приятной ночи выходного.',
  ),
  'greeting_weekend_scenario_1': (
    en: 'Weekend brief',
    vi: 'Đề xuất cuối tuần',
    ru: 'Выходные: сводка',
  ),
  'greeting_weekend_scenario_2': (
    en: 'Weekend insights',
    vi: 'Ch.tiết cuối tuần',
    ru: 'Выходные: аналитика',
  ),
  'greeting_windy_afternoon': (
    en: 'Windy afternoon',
    vi: 'Chiều lộng gió',
    ru: 'Ветер днем',
  ),
  'greeting_windy_day': (en: 'Windy day', vi: 'Ngày gió', ru: 'Ветреный день'),
  'greeting_windy_evening': (
    en: 'Windy evening',
    vi: 'Tối lộng gió',
    ru: 'Ветрен. вечер',
  ),
  'greeting_windy_morning': (
    en: 'Windy morning',
    vi: 'Sáng có gió',
    ru: 'Ветреное утро',
  ),
  'greeting_windy_night': (
    en: 'Windy night',
    vi: 'Đêm lộng gió',
    ru: 'Ветрен. ночь',
  ),
  'insight_description_afternoon_2': (
    en: 'Hope your day is going as planned.',
    vi: 'Chúc bạn một ngày như ý.',
    ru: 'Надеемся, ваш день идет по плану.',
  ),
  'insight_description_afternoon_3': (
    en: 'Have a special day.',
    vi: 'Chúc bạn có một ngày đặc biệt.',
    ru: 'Хорошего дня.',
  ),
  'insight_description_cloudy_morning': (
    en: 'Clouds bring a tranquil vibe.',
    vi: 'Trời mây khiến không khí thật yên ả.',
    ru: 'Облака создают безмятежное настроение.',
  ),
  'insight_description_dawn_1': (
    en: 'Get ready for the new day.',
    vi: 'Sẵn sàng chào đón ngày mới.',
    ru: 'Подготовьтесь к новому дню.',
  ),
  'insight_description_early_afternoon_1': (
    en: 'Enjoy the rest of your day.',
    vi: 'Tận hưởng quãng thời gian còn lại trong ngày nhé.',
    ru: 'Наслаждайтесь остатком дня.',
  ),
  'insight_description_early_afternoon_2': (
    en: 'Wishing you good vibes today!',
    vi: 'Chúc ngày hôm nay của bạn thật tốt lành!',
    ru: 'Желаем хорошего дня!',
  ),
  'insight_description_early_afternoon_3': (
    en: 'Hope you\'re having a great afternoon!',
    vi: 'Chúc bạn có một buổi chiều tuyệt vời!',
    ru: 'Надеемся, у вас отличный день!',
  ),
  'insight_description_early_morning_1': (
    en: 'Start your day with this briefing.',
    vi: 'Khởi đầu ngày mới với đề xuất này.',
    ru: 'Начинайте день с просмотра сводки.',
  ),
  'insight_description_early_morning_2': (
    en: 'Have a refreshing morning.',
    vi: 'Chúc bạn buổi sáng tươi tỉnh.',
    ru: 'Проведите утро энергично.',
  ),
  'insight_description_early_morning_3': (
    en: 'Have a fantastic morning!',
    vi: 'Chúc bạn buổi sáng tuyệt vời!',
    ru: 'Проведите это утро великолепно!',
  ),
  'insight_description_evening_1': (
    en: 'Here\'s a recap of your day.',
    vi: 'Sau đây là tổng kết về ngày của bạn.',
    ru: 'Вот сводка за день.',
  ),
  'insight_description_evening_2': (
    en: 'Here\'s what happened today.',
    vi: 'Sau đây là tình hình ngày hôm nay.',
    ru: 'Вот что сегодня произошло.',
  ),
  'insight_description_evening_3': (
    en: 'Have a wonderful night.',
    vi: 'Chúc bạn một đêm thật đẹp.',
    ru: 'Спокойной ночи.',
  ),
  'insight_description_full_morning_1': (
    en: 'Hope your day is off to a good start.',
    vi: 'Chúc bạn ngày mới khởi đầu thuận lợi.',
    ru: 'Надеемся, ваш день начался хорошо.',
  ),
  'insight_description_morning_base_1': (
    en: 'Hope you\'re making the most of your day.',
    vi: 'Chúc bạn hết mình trong hôm nay.',
    ru: 'Надеемся, ваш день проходит максимально хорошо.',
  ),
  'insight_description_night_1': (
    en: 'Enjoy a peaceful and restful night.',
    vi: 'Hãy tận hưởng một đêm thật bình yên và thư giãn nhé.',
    ru: 'Желаем спокойного и приятного ночного отдыха.',
  ),
  'insight_description_night_2': (
    en: 'Time to wrap up the day. Sweet dreams.',
    vi: 'Đến lúc khép lại ngày hôm nay rồi. Chúc bạn mơ đẹp.',
    ru: 'День подходит к концу. Сладких снов.',
  ),
  'insight_description_night_3': (
    en: 'Have a restful night.',
    vi: 'Chúc bạn có một đêm nghỉ ngơi thoải mái.',
    ru: 'Желаем хорошо выспаться.',
  ),
  'insight_description_rainy_morning': (
    en: 'Don\'t forget to bring an umbrella.',
    vi: 'Nhớ mang ô bạn nhé.',
    ru: 'Не забудьте взять зонт.',
  ),
  'insight_description_snowy_morning': (
    en: 'It\'s snowing. Stay warm and be careful.',
    vi: 'Đang có tuyết. Mặc ấm và cẩn thận nhé.',
    ru: 'Снег. Не замерзните и будьте осторожны.',
  ),
  'insight_description_sunny_morning': (
    en: 'Enjoy a bright start to your day.',
    vi: 'Chúc khởi đầu một ngày thật rạng rỡ.',
    ru: 'Отличного начала дня!',
  ),
  'insight_description_weekend_afternoon_1': (
    en: 'Hope your weekend is going as planned.',
    vi: 'Chúc bạn cuối tuần như ý.',
    ru: 'Надеемся, выходной идет по плану.',
  ),
  'insight_description_weekend_afternoon_2': (
    en: 'Have a special weekend.',
    vi: 'Chúc bạn có một ngày cuối tuần đặc biệt.',
    ru: 'Хороших выходных.',
  ),
  'insight_description_weekend_dawn': (
    en: 'Get ready for the weekend.',
    vi: 'Sẵn sàng đón cuối tuần.',
    ru: 'Приготовьтесь к выходным.',
  ),
  'insight_description_weekend_early_afternoon_1': (
    en: 'Wishing you good vibes this weekend!',
    vi: 'Chúc bạn có một cuối tuần vui vẻ!',
    ru: 'Желаем хороших выходных!',
  ),
  'insight_description_weekend_early_afternoon_2': (
    en: 'Hope you\'re having a great weekend!',
    vi: 'Chúc bạn có một cuối tuần tuyệt vời!',
    ru: 'Надеемся, вы прекрасно проводите выходные!',
  ),
  'insight_description_weekend_early_morning_1': (
    en: 'Enjoy this weekend morning.',
    vi: 'Sáng cuối tuần vui vẻ nhé.',
    ru: 'Насладитесь утром выходного дня.',
  ),
  'insight_description_weekend_early_morning_2': (
    en: 'Have a wonderful weekend.',
    vi: 'Chúc bạn có một cuối tuần tuyệt vời.',
    ru: 'Хороших выходных.',
  ),
  'insight_description_weekend_fully_afternoon_1': (
    en: 'Enjoy the rest of your weekend.',
    vi: 'Tận hưởng quãng thời gian còn lại dịp cuối tuần nhé.',
    ru: 'Наслаждайтесь остатком выходных.',
  ),
  'insight_description_weekend_fully_morning_1': (
    en: 'Start your weekend with this briefing.',
    vi: 'Bắt đầu cuối tuần với đề xuất này.',
    ru: 'Начните выходные с просмотра сводки.',
  ),
  'insight_description_weekend_fully_morning_2': (
    en: 'Hope your weekend is off to a good start.',
    vi: 'Chúc bạn cuối tuần bắt đầu vui vẻ.',
    ru: 'Надеемся, ваши выходные начались хорошо.',
  ),
  'insight_description_weekend_morning_1': (
    en: 'Make the most of your weekend.',
    vi: 'Tận hưởng trọn cuối tuần nhé.',
    ru: 'Наслаждайтесь выходными.',
  ),
  'insight_description_weekend_night_1': (
    en: 'Make the most of this weekend evening.',
    vi: 'Tận hưởng trọn vẹn tối cuối tuần này nhé.',
    ru: 'Насладитесь вечером выходного дня.',
  ),
  'insight_description_weekend_night_2': (
    en: 'Have a good weekend evening.',
    vi: 'Chúc bạn tối cuối tuần vui vẻ.',
    ru: 'Хорошего вечера.',
  ),
  'insight_description_windy_morning': (
    en: 'Let the breezes energize your day.',
    vi: 'Hóng gió để ngày mới thêm hào hứng.',
    ru: 'Освежающий бриз наполнит вас энергией.',
  ),
};
