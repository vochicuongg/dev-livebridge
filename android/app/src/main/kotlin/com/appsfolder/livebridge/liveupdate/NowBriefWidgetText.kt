package com.kakao.taxi.liveupdate

import kotlin.math.floor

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

    /**
     * F83 source audit: daily index 1 is today with
     * past_days=1; cache stays raw and rounding is
     * nearest/half away from zero. Cường compared
     * Samsung Weather 33/25 with clone 34/24 and
     * current 1° low; his 16:43 sample flipped the
     * high bias sign, so F87 drops the high -1.
     * Calibration is per quantity: current +1, daily
     * high 0, daily low +1. Apply
     * exactly once at display/ranking thresholds.
     */
    const val CURRENT_TEMPERATURE_CALIBRATION_C = 1.0
    const val DAILY_HIGH_CALIBRATION_C = 0.0
    const val DAILY_LOW_CALIBRATION_C = 1.0

    fun calibratedCurrentTemperature(value: Double): Double =
        value + CURRENT_TEMPERATURE_CALIBRATION_C
    fun calibratedDailyHigh(value: Double): Double =
        value + DAILY_HIGH_CALIBRATION_C
    fun calibratedDailyLow(value: Double): Double =
        value + DAILY_LOW_CALIBRATION_C

    /** Raw nearest degree, half away from zero. */
    fun roundDegrees(value: Double): Int =
        if (value >= 0) floor(value + 0.5).toInt()
        else -floor(-value + 0.5).toInt()

    fun displayCurrentDegrees(value: Double): Int =
        roundDegrees(calibratedCurrentTemperature(value))
    fun displayDailyHighDegrees(value: Double): Int =
        roundDegrees(calibratedDailyHigh(value))
    fun displayDailyLowDegrees(value: Double): Int =
        roundDegrees(calibratedDailyLow(value))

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


    /**
     * F86 subtitle topic logic, native REA: the title
     * carries the period and this opener complements
     * it, never repeats it. Native pairs are "Good
     * evening" -> "Here's a recap of your day." and
     * "Late night recap" -> "Enjoy a peaceful and
     * restful night."; the clone previously prefixed
     * a real highlight with "Đây là tổng kết đêm
     * muộn của bạn." under the title "Tổng kết đêm
     * muộn", repeating the recap before the document.
     * Strings are the verbatim native
     * insight_description_* lines (early_morning_1,
     * early_afternoon_3, evening_1, night_1) with
     * their vi/ru resource translations.
     */
    fun periodSentence(period: NowBriefPeriod, lang: String): String =
        when (period) {
            NowBriefPeriod.MORNING -> when (lang) {
                "vi" -> "Khởi đầu ngày mới với đề xuất này."
                "ru" -> "Начинайте день с просмотра сводки."
                else -> "Start your day with this briefing."
            }
            NowBriefPeriod.MIDDAY,
            NowBriefPeriod.AFTERNOON -> when (lang) {
                "vi" -> "Chúc bạn có một buổi chiều tuyệt vời!"
                "ru" -> "Надеемся, у вас отличный день!"
                else -> "Hope you're having a great afternoon!"
            }
            NowBriefPeriod.EVENING -> when (lang) {
                "vi" -> "Sau đây là tổng kết về ngày của bạn."
                "ru" -> "Вот сводка за день."
                else -> "Here's a recap of your day."
            }
            NowBriefPeriod.NIGHT -> when (lang) {
                "vi" ->
                    "Hãy tận hưởng một đêm thật bình yên và thư giãn nhé."
                "ru" ->
                    "Желаем спокойного и приятного ночного отдыха."
                else -> "Enjoy a peaceful and restful night."
            }
        }

    /**
     * 4x2 subtitle: complementary period opener + the
     * real highlight document. 2x2 shows the document
     * only; with no real highlight both sizes show
     * the opener alone (the dedupe below).
     */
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
            val hi = displayDailyHighDegrees(high)
            val lo = displayDailyLowDegrees(low)
            return when (lang) {
                "vi" -> "$condition. Cao nhất $hi°, thấp nhất $lo°."
                "ru" -> "$condition. Максимум $hi°, минимум $lo°."
                else -> "$condition. Highs $hi° and lows $lo°."
            }
        }
        val t = displayCurrentDegrees(temperature)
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

    // ---- F74 widget highlight ranker ----
    //
    // REA: native widget content is one document picked
    // by the same ranker as the Brief page
    // (WidgetNowBarSelector.getSelectedWidgetDocument,
    // setConsistentDocument), refreshed on briefType
    // change, data events and preference change; Samsung
    // weights are not in the APK. The weights below are
    // labelled clone choices mirroring the F61 page
    // ranker. Normal weather no longer wins by fixed
    // order: fresh news, low Energy, an imminent alarm
    // or a low battery can outrank it, while severe
    // weather still forces its way up.

    data class WidgetSignals(
        val period: NowBriefPeriod,
        val weatherFresh: Boolean = false,
        val weatherCode: Int? = null,
        val temperature: Double? = null,
        val energyScore: Int? = null,
        val alarmInMinutes: Long? = null,
        val phoneBattery: Int? = null,
        val phoneCharging: Boolean = false,
        val lowestDeviceBattery: Int? = null,
        val newsAgeMinutes: Long? = null,
        val included: Set<String> = emptySet(),
        val prioritized: Set<String> = emptySet()
    )

    data class WidgetCandidate(val id: String, val score: Int)

    /** One scanned device's battery evidence. */
    data class DeviceBattery(
        val name: String,
        val levels: List<Int>,
        val charging: Boolean
    )

    /**
     * F87: lowest non-charging device battery. A
     * device on the charger is recovering, so its low
     * percent must not hold the highlight; disconnect
     * removes the entry upstream and recovery above
     * 35% fails the candidate gate in widgetCandidates.
     */
    fun lowestDeviceBattery(
        devices: List<DeviceBattery>
    ): Pair<String, Int>? {
        var best: Pair<String, Int>? = null
        for (device in devices) {
            if (device.charging) continue
            val low = device.levels.minOrNull() ?: continue
            if (best == null || low < best.second) {
                best = device.name to low
            }
        }
        return best
    }

    /** F87: consistent-document maximum hold. */
    const val HIGHLIGHT_MAX_HOLD_MS = 2 * 60 * 60_000L

    private val widgetBaseOrder = listOf(
        "weather", "alarm", "energy", "devices",
        "phone", "news"
    )

    /** Ranked real-data candidates; disabled cards and
     * cards with no real signal never appear. */
    fun widgetCandidates(s: WidgetSignals): List<WidgetCandidate> {
        val out = mutableListOf<WidgetCandidate>()
        fun add(id: String, score: Int) {
            if (id !in s.included) return
            val boost = if (id in s.prioritized) 35 else 0
            out.add(WidgetCandidate(id, score + boost))
        }
        if (s.weatherFresh && s.temperature != null) {
            var score = when (s.period) {
                NowBriefPeriod.MORNING -> 48
                NowBriefPeriod.MIDDAY -> 44
                NowBriefPeriod.AFTERNOON -> 40
                NowBriefPeriod.EVENING -> 34
                NowBriefPeriod.NIGHT -> 30
            }
            val code = s.weatherCode
            if (code != null && code >= 95) {
                score += 45 // thunderstorm
            } else if (code != null &&
                ((code in 51..82) || code >= 85)
            ) {
                score += 24 // drizzle/rain/snow/showers
            }
            if (calibratedCurrentTemperature(s.temperature) >= 35 ||
                calibratedCurrentTemperature(s.temperature) <= 10) {
                score += 24
            }
            add("weather", score)
        }
        s.alarmInMinutes?.takeIf { it >= 0 }?.let { mins ->
            var score = 40
            if (s.period == NowBriefPeriod.EVENING ||
                s.period == NowBriefPeriod.NIGHT
            ) {
                score += 20
            }
            if (mins <= 180) {
                score += 35
            } else if (mins <= 720) {
                score += 18
            }
            add("alarm", score)
        }
        s.energyScore?.let { energy ->
            var score = 42
            if (s.period == NowBriefPeriod.MORNING) score += 14
            if (energy < 60) {
                score += 30
            } else if (energy < 75) {
                score += 14
            }
            add("energy", score)
        }
        s.lowestDeviceBattery?.takeIf { it <= 35 }?.let { low ->
            add("devices", 40 + if (low <= 20) 40 else 22)
        }
        s.phoneBattery?.let { level ->
            var score = 22
            if (!s.phoneCharging && level <= 20) {
                score += 60
            } else if (!s.phoneCharging && level <= 35) {
                score += 34
            }
            add("phone", score)
        }
        s.newsAgeMinutes?.takeIf { it in 0..120 }?.let { age ->
            var score = 44 + when (s.period) {
                NowBriefPeriod.MORNING -> 8
                NowBriefPeriod.MIDDAY -> 6
                NowBriefPeriod.AFTERNOON -> 2
                NowBriefPeriod.EVENING -> 0
                NowBriefPeriod.NIGHT -> -8
            }
            score += if (age <= 30) 14 else 7
            add("news", score)
        }
        return out.sortedWith(
            compareByDescending<WidgetCandidate> { it.score }
                .thenBy { widgetBaseOrder.indexOf(it.id) }
        )
    }

    /**
     * Consistent-document pick (native
     * setConsistentDocument): the previous highlight
     * stays unless it vanished/was disabled, the period
     * changed, a challenger beats it by the margin, or
     * an urgent challenger arrives after the minimum
     * dwell. Refreshes alone never make the widget
     * jump. F87: the hold is capped at
     * [HIGHLIGHT_MAX_HOLD_MS] — before, a 28% Watch
     * (score 62) could hold the whole 6-7h period
     * because no challenger beat it by 15; after the
     * cap the best current candidate wins outright.
     */
    fun chooseWidgetHighlight(
        candidates: List<WidgetCandidate>,
        previousId: String?,
        previousPeriodKey: String?,
        periodKey: String,
        chosenAtMs: Long,
        nowMs: Long
    ): WidgetCandidate? {
        val best = candidates.firstOrNull() ?: return null
        if (previousId == null ||
            previousPeriodKey != periodKey
        ) {
            return best
        }
        val previous = candidates.firstOrNull {
            it.id == previousId
        } ?: return best
        if (nowMs - chosenAtMs >= HIGHLIGHT_MAX_HOLD_MS) {
            return best
        }
        if (previous.id == best.id) return previous
        val dwellMs = 30 * 60_000L
        val urgent = best.score >= 85
        if (nowMs - chosenAtMs < dwellMs && !urgent) {
            return previous
        }
        return if (best.score - previous.score >= 15) {
            best
        } else {
            previous
        }
    }
}
