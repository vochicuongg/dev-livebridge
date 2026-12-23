package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Test

class BudsChipExpandedTextTest {

    @Test fun detailedBudsPercentFirstSubtitleSecondLine() {
        // Round 448: standby reads line one (percent),
        // lock pill gets both lines; no chipExpandedView.
        assertEquals(
            "L 82% · R 76% · Hộp 64%\n" +
                "Galaxy Buds3 Pro (Giả lập) · Tai nghe",
            BudsChipExpandedText.compose(
                chipText = "L 82% · R 76% · Hộp 64%",
                subtitle = "Galaxy Buds3 Pro (Giả lập) · Tai nghe",
                detailed = true
            )
        )
    }

    @Test fun nonDetailedCapsuleKeepsOneLine() {
        assertEquals(
            "Buds3 của Chí Cường",
            BudsChipExpandedText.compose(
                chipText = "Buds3 của Chí Cường",
                subtitle = "Tai nghe · Đang thiết lập Now Bar...",
                detailed = false
            )
        )
    }

    @Test fun blankSubtitleNeverAddsEmptySecondLine() {
        assertEquals(
            "L 82% · R 76%",
            BudsChipExpandedText.compose(
                chipText = "L 82% · R 76%",
                subtitle = "  ",
                detailed = true
            )
        )
    }
}
