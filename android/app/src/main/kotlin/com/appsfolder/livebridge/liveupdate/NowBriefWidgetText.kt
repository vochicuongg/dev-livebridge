package com.kakao.taxi.liveupdate

import kotlin.math.roundToInt

/**
 * F68 widget copy, pure logic for unit tests.
 *
 * Native reference images (2026-12-30): the 2x2 title is
 * the period greeting ("Good evening") over a recap
 * sentence; the 4x2 title is "Morning brief" over
 * "Start your day with this briefing. Cloudy with rain.
 * Highs 7 to 9C and lows -1 to 1C." So the medium/large
 * title follows the period and the subtitle is a real
 * sentence, not "Now brief / ward · 26°".
 */
internal object NowBriefWidgetText {

    fun periodTitle(period: NowBriefPeriod, lang: String): String =
        when (period) {
            NowBriefPeriod.MORNING -> when (lang) {
                "vi" -> "Tóm tắt buổi sáng"
                "ru" -> "Утренний брифинг"
                else -> "Morning brief"
            }
            NowBriefPeriod.MIDDAY,
            NowBriefPeriod.AFTERNOON -> when (lang) {
                "vi" -> "Chiều vui vẻ"
                "ru" -> "Добрый день"
                else -> "Good afternoon"
            }
            NowBriefPeriod.EVENING -> when (lang) {
                "vi" -> "Chào buổi tối"
                "ru" -> "Добрый вечер"
                else -> "Good evening"
            }
            NowBriefPeriod.NIGHT -> when (lang) {
                "vi" -> "Tổng kết đêm muộn"
                "ru" -> "Итоги поздней ночи"
                else -> "Late night recap"
            }
        }

    /** Native-style recap line when no real highlight is cached. */
    fun periodSentence(period: NowBriefPeriod, lang: String): String =
        when (period) {
            NowBriefPeriod.MORNING -> when (lang) {
                "vi" -> "Bắt đầu ngày mới với bản tóm tắt này."
                "ru" -> "Начните день с этой сводки."
                else -> "Start your day with this briefing."
            }
            NowBriefPeriod.MIDDAY,
            NowBriefPeriod.AFTERNOON -> when (lang) {
                "vi" -> "Đây là tóm tắt buổi chiều của bạn."
                "ru" -> "Вот ваша сводка на вторую половину дня."
                else -> "Here's your afternoon briefing."
            }
            NowBriefPeriod.EVENING -> when (lang) {
                "vi" -> "Đây là tổng kết ngày của bạn."
                "ru" -> "Вот итоги вашего дня."
                else -> "Here's a recap of your day."
            }
            NowBriefPeriod.NIGHT -> when (lang) {
                "vi" -> "Đây là tổng kết đêm muộn của bạn."
                "ru" -> "Вот итоги поздней ночи."
                else -> "Here's your late night recap."
            }
        }

    /** 4x2: period intro sentence + real highlight sentence. */
    fun briefing(
        period: NowBriefPeriod, lang: String, highlight: String
    ): String {
        val intro = periodSentence(period, lang)
        return if (highlight == intro) intro else "$intro $highlight"
    }

    fun weatherSentence(
        lang: String,
        weatherCode: Int?,
        temperature: Double,
        high: Double?,
        low: Double?,
        place: String?
    ): String {
        val condition = conditionName(lang, weatherCode)
        val hasRange = high != null && !high.isNaN() &&
            low != null && !low.isNaN()
        if (condition != null && hasRange) {
            val hi = high.roundToInt()
            val lo = low.roundToInt()
            return when (lang) {
                "vi" -> "$condition. Cao nhất $hi°, thấp nhất $lo°."
                "ru" -> "$condition. Максимум $hi°, минимум $lo°."
                else -> "$condition. Highs $hi° and lows $lo°."
            }
        }
        val t = temperature.roundToInt()
        return when (lang) {
            "vi" -> if (place != null) {
                "$place hiện $t°."
            } else {
                "Hiện tại $t°."
            }
            "ru" -> if (place != null) {
                "$place: сейчас $t°."
            } else {
                "Сейчас $t°."
            }
            else -> if (place != null) {
                "$place is currently $t°."
            } else {
                "Currently $t°."
            }
        }
    }

    /** WMO weather-code names; null when unknown, never guessed. */
    fun conditionName(lang: String, code: Int?): String? {
        val en = when (code) {
            0 -> "Clear"
            1 -> "Mainly clear"
            2 -> "Partly cloudy"
            3 -> "Cloudy"
            45, 48 -> "Foggy"
            51, 53, 55 -> "Drizzle"
            56, 57 -> "Freezing drizzle"
            61, 63, 65 -> "Rain"
            66, 67 -> "Freezing rain"
            71, 73, 75, 77 -> "Snow"
            80, 81, 82 -> "Rain showers"
            85, 86 -> "Snow showers"
            95 -> "Thunderstorm"
            96, 99 -> "Thunderstorm with hail"
            else -> return null
        }
        return when (lang) {
            "vi" -> when (code) {
                0 -> "Trời quang"
                1 -> "Chủ yếu quang"
                2 -> "Ít mây"
                3 -> "Nhiều mây"
                45, 48 -> "Sương mù"
                51, 53, 55 -> "Mưa phùn"
                56, 57 -> "Mưa phùn đóng băng"
                61, 63, 65 -> "Mưa"
                66, 67 -> "Mưa đóng băng"
                71, 73, 75, 77 -> "Tuyết"
                80, 81, 82 -> "Mưa rào"
                85, 86 -> "Tuyết rào"
                95 -> "Giông"
                else -> "Giông kèm mưa đá"
            }
            "ru" -> when (code) {
                0 -> "Ясно"
                1 -> "Преимущественно ясно"
                2 -> "Переменная облачность"
                3 -> "Облачно"
                45, 48 -> "Туман"
                51, 53, 55 -> "Морось"
                56, 57 -> "Ледяная морось"
                61, 63, 65 -> "Дождь"
                66, 67 -> "Ледяной дождь"
                71, 73, 75, 77 -> "Снег"
                80, 81, 82 -> "Ливни"
                85, 86 -> "Снежные заряды"
                95 -> "Гроза"
                else -> "Гроза с градом"
            }
            else -> en
        }
    }
}
