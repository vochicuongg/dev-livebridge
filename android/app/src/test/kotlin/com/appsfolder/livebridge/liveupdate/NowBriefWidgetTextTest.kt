package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
