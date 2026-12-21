package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NowBarRankingOrderTest {

    @Test fun budsSortsBeforeChargingAndOtherCapsules() {
        val keys = listOf(
            LiveUpdateNotifier.NOWBAR_SORT_KEY_NOTIFICATION,
            LiveUpdateNotifier.NOWBAR_SORT_KEY_DEVICES,
            LiveUpdateNotifier.NOWBAR_SORT_KEY_CHARGING,
            LiveUpdateNotifier.NOWBAR_SORT_KEY_BUDS
        ).sorted()

        assertEquals(
            listOf(
                LiveUpdateNotifier.NOWBAR_SORT_KEY_BUDS,
                LiveUpdateNotifier.NOWBAR_SORT_KEY_CHARGING,
                LiveUpdateNotifier.NOWBAR_SORT_KEY_DEVICES,
                LiveUpdateNotifier.NOWBAR_SORT_KEY_NOTIFICATION
            ),
            keys
        )
    }

    @Test fun chargingTickStaysOneMillisecondBelowBuds() {
        val budsWhen = 1_000_000L
        val chargingWhen = LiveUpdateNotifier.chargingInfoRankingWhenMs(
            nowMs = budsWhen + 30_000L,
            budsRankingWhenMs = budsWhen,
            budsCapsuleActive = true
        )

        assertEquals(budsWhen - 1L, chargingWhen)
        assertTrue(chargingWhen < budsWhen)
    }

    @Test fun chargingUsesNowWhenBudsCapsuleIsAbsent() {
        assertEquals(
            2_000_000L,
            LiveUpdateNotifier.chargingInfoRankingWhenMs(
                nowMs = 2_000_000L,
                budsRankingWhenMs = 1_000_000L,
                budsCapsuleActive = false
            )
        )
    }
}
