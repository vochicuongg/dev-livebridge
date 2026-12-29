package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import com.kakao.taxi.R
import org.junit.Test

class NowBriefWidgetTextTest {

    @Test
    fun periodTitlesMatchNativeImages() {
        assertEquals(
            "Morning brief",
            NowBriefWidgetText.periodTitle(NowBriefPeriod.MORNING, "en")
        )
        assertEquals(
            "Good evening",
            NowBriefWidgetText.periodTitle(NowBriefPeriod.EVENING, "en")
        )
        assertEquals(
            "Chào buổi tối",
            NowBriefWidgetText.periodTitle(NowBriefPeriod.EVENING, "vi")
        )
    }

    @Test
    fun largeBriefingIsIntroPlusRealWeather() {
        val weather = NowBriefWidgetText.weatherSentence(
            lang = "en", weatherCode = 3, temperature = 8.0,
            high = 9.0, low = 1.0, place = null
        )
        assertEquals("Cloudy. Highs 9° and lows 1°.", weather)
        assertEquals(
            "Start your day with this briefing. " +
                "Cloudy. Highs 9° and lows 1°.",
            NowBriefWidgetText.briefing(
                NowBriefPeriod.MORNING, "en", weather
            )
        )
    }

    @Test
    fun vietnameseWeatherSentenceUsesRange() {
        assertEquals(
            "Nhiều mây. Cao nhất 34°, thấp nhất 24°.",
            NowBriefWidgetText.weatherSentence(
                lang = "vi", weatherCode = 3, temperature = 26.0,
                high = 34.0, low = 24.0, place = "Tân Thới Hoà"
            )
        )
    }

    @Test
    fun unknownCodeFallsBackToCurrentTemperature() {
        assertNull(NowBriefWidgetText.conditionName("en", -1))
        assertEquals(
            "Currently 26°.",
            NowBriefWidgetText.weatherSentence(
                lang = "en", weatherCode = -1, temperature = 26.0,
                high = 34.0, low = 24.0, place = null
            )
        )
    }

    private fun signals(
        period: NowBriefPeriod = NowBriefPeriod.MORNING,
        weatherFresh: Boolean = true,
        weatherCode: Int? = 3,
        temperature: Double? = 26.0,
        energyScore: Int? = null,
        alarmInMinutes: Long? = null,
        phoneBattery: Int? = 80,
        phoneCharging: Boolean = false,
        lowestDeviceBattery: Int? = null,
        newsAgeMinutes: Long? = null,
        included: Set<String> = setOf(
            "weather", "alarm", "energy", "devices",
            "phone", "news"
        ),
        prioritized: Set<String> = emptySet()
    ) = NowBriefWidgetText.WidgetSignals(
        period = period,
        weatherFresh = weatherFresh,
        weatherCode = weatherCode,
        temperature = temperature,
        energyScore = energyScore,
        alarmInMinutes = alarmInMinutes,
        phoneBattery = phoneBattery,
        phoneCharging = phoneCharging,
        lowestDeviceBattery = lowestDeviceBattery,
        newsAgeMinutes = newsAgeMinutes,
        included = included,
        prioritized = prioritized
    )

    @Test
    fun freshNewsOutranksNormalWeather() {
        val ranked = NowBriefWidgetText.widgetCandidates(
            signals(newsAgeMinutes = 20)
        )
        assertEquals("news", ranked.first().id)
    }

    @Test
    fun severeWeatherForcesTop() {
        val ranked = NowBriefWidgetText.widgetCandidates(
            signals(weatherCode = 95, newsAgeMinutes = 20)
        )
        assertEquals("weather", ranked.first().id)
    }

    @Test
    fun lowBatteryAndImminentAlarmWin() {
        assertEquals(
            "phone",
            NowBriefWidgetText.widgetCandidates(
                signals(phoneBattery = 15)
            ).first().id
        )
        assertEquals(
            "alarm",
            NowBriefWidgetText.widgetCandidates(
                signals(
                    period = NowBriefPeriod.NIGHT,
                    alarmInMinutes = 120
                )
            ).first().id
        )
        assertEquals(
            "devices",
            NowBriefWidgetText.widgetCandidates(
                signals(lowestDeviceBattery = 18)
            ).first().id
        )
    }

    @Test
    fun disabledNeverShowsAndPriorityBoosts() {
        val ranked = NowBriefWidgetText.widgetCandidates(
            signals(
                newsAgeMinutes = 10,
                included = setOf("weather", "phone"),
                prioritized = setOf("phone")
            )
        )
        assertEquals(listOf("phone", "weather"),
            ranked.map { it.id })
    }

    @Test
    fun staleNewsAndHealthyDevicesAreNotCandidates() {
        val ranked = NowBriefWidgetText.widgetCandidates(
            signals(
                newsAgeMinutes = 300,
                lowestDeviceBattery = 90
            )
        )
        assertEquals(
            listOf("weather", "phone"),
            ranked.map { it.id }
        )
    }

    @Test
    fun consistentDocumentDoesNotJumpOnRefresh() {
        val candidates = listOf(
            NowBriefWidgetText.WidgetCandidate("news", 60),
            NowBriefWidgetText.WidgetCandidate("weather", 55)
        )
        // Same period, inside dwell: previous stays.
        assertEquals(
            "weather",
            NowBriefWidgetText.chooseWidgetHighlight(
                candidates, "weather", "d:MORNING",
                "d:MORNING", 1_000L, 2_000L
            )?.id
        )
        // After dwell but margin too small: stays.
        assertEquals(
            "weather",
            NowBriefWidgetText.chooseWidgetHighlight(
                candidates, "weather", "d:MORNING",
                "d:MORNING", 0L, 31 * 60_000L
            )?.id
        )
        // Period change re-ranks.
        assertEquals(
            "news",
            NowBriefWidgetText.chooseWidgetHighlight(
                candidates, "weather", "d:MORNING",
                "d:EVENING", 1_000L, 2_000L
            )?.id
        )
        // Urgent challenger breaks dwell.
        val urgent = listOf(
            NowBriefWidgetText.WidgetCandidate("phone", 90),
            NowBriefWidgetText.WidgetCandidate("weather", 55)
        )
        assertEquals(
            "phone",
            NowBriefWidgetText.chooseWidgetHighlight(
                urgent, "weather", "d:MORNING",
                "d:MORNING", 1_000L, 2_000L
            )?.id
        )
    }

    @Test
    fun resizeChoosesLayoutByCellSize() {
        val fallback = R.layout.now_brief_widget_2x2
        // Standard dp cells and larger Flip5 cells.
        assertEquals(
            R.layout.now_brief_widget_2x1,
            NowBriefWidget.layoutForSize(110, 40, fallback)
        )
        assertEquals(
            R.layout.now_brief_widget_2x1,
            NowBriefWidget.layoutForSize(160, 70, fallback)
        )
        // F81 regression: One UI reports the Flip5
        // one-row span at ~85-95dp, above the old 75dp
        // threshold that squeezed the 2x2 layout into
        // the placed 2x1 cell.
        assertEquals(
            R.layout.now_brief_widget_2x1,
            NowBriefWidget.layoutForSize(160, 88, fallback)
        )
        assertEquals(
            R.layout.now_brief_widget_2x1,
            NowBriefWidget.layoutForSize(160, 95, fallback)
        )
        // A wide one-row span stays the capsule layout
        // stretched, never the two-row 4x2 squeezed.
        assertEquals(
            R.layout.now_brief_widget_2x1,
            NowBriefWidget.layoutForSize(332, 88, fallback)
        )
        assertEquals(
            R.layout.now_brief_widget_2x2,
            NowBriefWidget.layoutForSize(110, 110, fallback)
        )
        assertEquals(
            R.layout.now_brief_widget_2x2,
            NowBriefWidget.layoutForSize(160, 183, fallback)
        )
        assertEquals(
            R.layout.now_brief_widget_4x2,
            NowBriefWidget.layoutForSize(250, 110, fallback)
        )
        assertEquals(
            R.layout.now_brief_widget_4x2,
            NowBriefWidget.layoutForSize(332, 183, fallback)
        )
        // No size reported yet: provider default stands.
        assertEquals(
            fallback, NowBriefWidget.layoutForSize(0, 0, fallback)
        )
    }
}
