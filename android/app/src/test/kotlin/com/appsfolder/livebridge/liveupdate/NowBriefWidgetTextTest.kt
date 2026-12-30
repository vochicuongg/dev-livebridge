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
        assertEquals("Cloudy. Highs 8° and lows 2°.", weather)
        assertEquals(
            "Start your day with this briefing. " +
                "Cloudy. Highs 8° and lows 2°.",
            NowBriefWidgetText.briefing(
                NowBriefPeriod.MORNING, "en", weather
            )
        )
    }

    @Test
    fun subtitleOpenerComplementsTitleNeverRepeatsRecap() {
        // F86 regression (Cường, 30/12): title "Tổng kết
        // đêm muộn" must not prefix a real headline with
        // "Đây là tổng kết đêm muộn của bạn." Native
        // pairs the late-night recap title with a
        // peaceful-night opener instead.
        val headline = "Tiêu đề bài báo | GIẢI MÃ"
        val night = NowBriefWidgetText.briefing(
            NowBriefPeriod.NIGHT, "vi", headline
        )
        assertEquals(
            "Hãy tận hưởng một đêm thật bình yên và thư giãn nhé. " +
                headline,
            night
        )
        assertEquals(
            false,
            night.contains("tổng kết đêm muộn của bạn")
        )
        assertEquals(
            "Enjoy a peaceful and restful night. $headline",
            NowBriefWidgetText.briefing(
                NowBriefPeriod.NIGHT, "en", headline
            )
        )
        // Afternoon title is a greeting, so the opener
        // wishes a great afternoon, not an afternoon
        // briefing repeat.
        assertEquals(
            "Chúc bạn có một buổi chiều tuyệt vời! $headline",
            NowBriefWidgetText.briefing(
                NowBriefPeriod.AFTERNOON, "vi", headline
            )
        )
        // Evening greeting title keeps the native recap
        // opener; it complements, not repeats.
        assertEquals(
            "Sau đây là tổng kết về ngày của bạn. $headline",
            NowBriefWidgetText.briefing(
                NowBriefPeriod.EVENING, "vi", headline
            )
        )
        // No real highlight: opener alone, no doubling.
        assertEquals(
            NowBriefWidgetText.periodSentence(
                NowBriefPeriod.NIGHT, "vi"
            ),
            NowBriefWidgetText.briefing(
                NowBriefPeriod.NIGHT, "vi",
                NowBriefWidgetText.periodSentence(
                    NowBriefPeriod.NIGHT, "vi"
                )
            )
        )
    }

    @Test
    fun vietnameseWeatherSentenceUsesRange() {
        assertEquals(
            "Nhiều mây. Cao nhất 33°, thấp nhất 25°.",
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
            "Currently 27°.",
            NowBriefWidgetText.weatherSentence(
                lang = "en", weatherCode = -1, temperature = 26.0,
                high = 34.0, low = 24.0, place = null
            )
        )
    }

    @Test
    fun displayDegreesCalibratesPerQuantityAndMatchesDart() {
        // F83: widget and Brief page must agree; the
        // old roundToInt() gave -1 for -1.5.
        assertEquals(26, NowBriefWidgetText.roundDegrees(26.4))
        assertEquals(27, NowBriefWidgetText.roundDegrees(26.5))
        assertEquals(-1, NowBriefWidgetText.roundDegrees(-1.4))
        assertEquals(-2, NowBriefWidgetText.roundDegrees(-1.5))
        assertEquals(27, NowBriefWidgetText.displayCurrentDegrees(26.4))
        assertEquals(28, NowBriefWidgetText.displayCurrentDegrees(26.5))
        assertEquals(-1, NowBriefWidgetText.displayCurrentDegrees(-1.5))
        // F87: no high offset (bias flipped sign
        // between Cường's two samples); low +1 holds.
        assertEquals(34, NowBriefWidgetText.displayDailyHighDegrees(34.0))
        assertEquals(33, NowBriefWidgetText.displayDailyHighDegrees(33.0))
        assertEquals(25, NowBriefWidgetText.displayDailyLowDegrees(24.0))
        assertEquals(
            "Currently 28°.",
            NowBriefWidgetText.weatherSentence(
                lang = "en", weatherCode = -1,
                temperature = 26.5,
                high = null, low = null, place = null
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
    fun highlightHoldExpiresAndChargingDeviceNeverHolds() {
        // F87 regression (Cường, 30/12): Watch FE 28%
        // held the widget with no expiry. After the
        // 2-hour cap the best candidate wins even when
        // the margin is small; before it, dwell rules.
        val candidates = listOf(
            NowBriefWidgetText.WidgetCandidate("news", 66),
            NowBriefWidgetText.WidgetCandidate("devices", 62)
        )
        assertEquals(
            "devices",
            NowBriefWidgetText.chooseWidgetHighlight(
                candidates, "devices", "d:AFTERNOON",
                "d:AFTERNOON", 0L, 31 * 60_000L
            )?.id
        )
        assertEquals(
            "news",
            NowBriefWidgetText.chooseWidgetHighlight(
                candidates, "devices", "d:AFTERNOON",
                "d:AFTERNOON", 0L,
                NowBriefWidgetText.HIGHLIGHT_MAX_HOLD_MS
            )?.id
        )
        // Charging lowest device is excluded; the next
        // non-charging device is the evidence.
        val lowest = NowBriefWidgetText.lowestDeviceBattery(
            listOf(
                NowBriefWidgetText.DeviceBattery(
                    "Watch FE của Chí Cường",
                    listOf(28), charging = true
                ),
                NowBriefWidgetText.DeviceBattery(
                    "Buds3", listOf(80, 34, 90),
                    charging = false
                )
            )
        )
        assertEquals("Buds3" to 34, lowest)
        // All charging / no levels: no candidate.
        assertNull(
            NowBriefWidgetText.lowestDeviceBattery(
                listOf(
                    NowBriefWidgetText.DeviceBattery(
                        "Watch", listOf(28), charging = true
                    ),
                    NowBriefWidgetText.DeviceBattery(
                        "Buds", emptyList(), charging = false
                    )
                )
            )
        )
        // Recovery above 35% is not a candidate.
        assertEquals(
            listOf("weather", "phone"),
            NowBriefWidgetText.widgetCandidates(
                signals(lowestDeviceBattery = 36)
            ).map { it.id }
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
        // A wide one-row span stays the capsule layout,
        // never the two-row 4x2 squeezed. F86 caps the
        // visible capsule width below.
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
        // F83: intermediate launcher spans snap to
        // one of the three allowed layouts only.
        // 3x1 and 4x1 are one-row capsule spans.
        assertEquals(
            R.layout.now_brief_widget_2x1,
            NowBriefWidget.layoutForSize(246, 95, fallback)
        )
        assertEquals(
            R.layout.now_brief_widget_2x1,
            NowBriefWidget.layoutForSize(332, 95, fallback)
        )
        // 3x2 snaps wide; a legacy 2x3/4x3 span
        // placed before the maxResize cap snaps by
        // width instead of inventing a taller layout.
        assertEquals(
            R.layout.now_brief_widget_4x2,
            NowBriefWidget.layoutForSize(246, 183, fallback)
        )
        assertEquals(
            R.layout.now_brief_widget_2x2,
            NowBriefWidget.layoutForSize(160, 278, fallback)
        )
        assertEquals(
            R.layout.now_brief_widget_4x2,
            NowBriefWidget.layoutForSize(332, 278, fallback)
        )
        // No size reported yet: provider default stands.
        assertEquals(
            fallback, NowBriefWidget.layoutForSize(0, 0, fallback)
        )
    }

    @Test
    fun contentTransitionOnlyOnRealChangeSameSize() {
        // F88 exact REA: AiSuggestionAbsWidget animates
        // OUT+IN only when background/title/subtitle
        // changed; unchanged is NONE, first placement
        // has no previous, resize is not the trigger.
        fun snap(
            layout: Int, title: String, subtitle: String,
            shape: Int = 0
        ) = NowBriefWidget.ContentSnapshot(
            layout = layout,
            period = NowBriefPeriod.EVENING,
            dark = false,
            cfg = NowBriefWidgetSettings(shape = shape),
            title = title,
            subtitle = subtitle
        )
        val base = snap(
            R.layout.now_brief_widget_2x2,
            "Chào buổi tối", "Tin cũ"
        )
        assertEquals(
            false, NowBriefWidget.shouldAnimateContent(null, base)
        )
        assertEquals(
            false, NowBriefWidget.shouldAnimateContent(base, base)
        )
        assertEquals(
            true,
            NowBriefWidget.shouldAnimateContent(
                base,
                snap(
                    R.layout.now_brief_widget_2x2,
                    "Chào buổi tối", "Tin mới"
                )
            )
        )
        // Background/shape change also triggers.
        assertEquals(
            true,
            NowBriefWidget.shouldAnimateContent(
                base,
                snap(
                    R.layout.now_brief_widget_2x2,
                    "Chào buổi tối", "Tin cũ", shape = 1
                )
            )
        )
        // Resize to another layout snaps, even with
        // different text; 3x1/4x1 stay capped 2x1 for
        // every shape (no wide pill in the APK enum).
        assertEquals(
            false,
            NowBriefWidget.shouldAnimateContent(
                base,
                snap(
                    R.layout.now_brief_widget_4x2,
                    "Chào buổi tối", "Tin mới"
                )
            )
        )
        val fallback = R.layout.now_brief_widget_2x2
        assertEquals(
            R.layout.now_brief_widget_2x1,
            NowBriefWidget.layoutForSize(246, 95, fallback)
        )
        assertEquals(
            R.layout.now_brief_widget_2x1,
            NowBriefWidget.layoutForSize(332, 88, fallback)
        )
    }

    @Test
    fun oneRowCapsuleWidthNeverStretchesPastTwoColumns() {
        // Flip5 two-column cell: 160dp span, 148dp
        // visible capsule inside the 6dp root inset.
        assertEquals(148, NowBriefWidget.capsuleWidthDp(160))
        // F86 regression: dragging to 3x1 or 4x1 must
        // not stretch background/content past 2x1.
        assertEquals(148, NowBriefWidget.capsuleWidthDp(246))
        assertEquals(148, NowBriefWidget.capsuleWidthDp(332))
        assertEquals(148, NowBriefWidget.capsuleWidthDp(430))
        // Denser grids narrow instead of clipping, and
        // an unreported width keeps the XML cap.
        assertEquals(98, NowBriefWidget.capsuleWidthDp(110))
        assertEquals(148, NowBriefWidget.capsuleWidthDp(0))
    }
}
