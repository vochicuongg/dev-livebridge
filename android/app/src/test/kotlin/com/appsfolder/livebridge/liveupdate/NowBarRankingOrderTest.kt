package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import android.app.NotificationManager
import org.junit.Test

class NowBarRankingOrderTest {

    @Test fun budsWatchChargingSortInOwnerOrder() {
        // Round 549 audit: (a) Buds -> Watch -> Charging.
        val keys = listOf(
            LiveUpdateNotifier.NOWBAR_SORT_KEY_NOTIFICATION,
            LiveUpdateNotifier.NOWBAR_SORT_KEY_DEVICES,
            LiveUpdateNotifier.NOWBAR_SORT_KEY_CHARGING,
            LiveUpdateNotifier.NOWBAR_SORT_KEY_WATCH,
            LiveUpdateNotifier.NOWBAR_SORT_KEY_BUDS
        ).sorted()

        assertEquals(
            listOf(
                LiveUpdateNotifier.NOWBAR_SORT_KEY_BUDS,
                LiveUpdateNotifier.NOWBAR_SORT_KEY_WATCH,
                LiveUpdateNotifier.NOWBAR_SORT_KEY_CHARGING,
                LiveUpdateNotifier.NOWBAR_SORT_KEY_DEVICES,
                LiveUpdateNotifier.NOWBAR_SORT_KEY_NOTIFICATION
            ),
            keys
        )
    }

    @Test fun trioChannelImportanceOutranksOtherCapsules() {
        // Round 575: Buds/Watch/Charging share silent
        // IMPORTANCE_MAX so ordinary capsules cannot sit
        // between them; sortKeys order inside the tier.
        assertEquals(
            NotificationManager.IMPORTANCE_MAX,
            LiveUpdateNotifier.budsCapsuleChannelImportance()
        )
        assertEquals(
            NotificationManager.IMPORTANCE_DEFAULT,
            LiveUpdateNotifier.capsuleChannelImportance()
        )
        assertEquals(
            NotificationManager.IMPORTANCE_MAX,
            LiveUpdateNotifier.trioCapsuleChannelImportance()
        )
        assertTrue(
            LiveUpdateNotifier.trioCapsuleChannelImportance() >
                LiveUpdateNotifier.capsuleChannelImportance()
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
        // (c) Charging alone: no anchor, ranking time is now.
        assertEquals(
            2_000_000L,
            LiveUpdateNotifier.chargingInfoRankingWhenMs(
                nowMs = 2_000_000L,
                budsRankingWhenMs = 1_000_000L,
                budsCapsuleActive = false
            )
        )
    }

    @Test fun chargingTickStaysBelowWatchWithoutBuds() {
        // (b) Watch -> Charging: the 30s charging tick must
        // not outrank the Watch capsule it follows.
        val watchWhen = 1_000_000L
        val chargingWhen = LiveUpdateNotifier.chargingInfoRankingWhenMs(
            nowMs = watchWhen + 30_000L,
            budsRankingWhenMs = 0L,
            budsCapsuleActive = false,
            watchRankingWhenMs = watchWhen,
            watchCapsuleActive = true
        )
        assertEquals(watchWhen - 1L, chargingWhen)
        assertTrue(chargingWhen < watchWhen)
    }

    @Test fun watchEtaTickStaysBelowBudsInShade() {
        // Round 555: Watch reposts on its ETA tick while
        // Buds is deduped; its ranking time must stay
        // below Buds so the shade keeps Buds first.
        val budsWhen = 1_000_000L
        val watchWhen = LiveUpdateNotifier.watchCapsuleRankingWhenMs(
            nowMs = budsWhen + 60_000L,
            budsRankingWhenMs = budsWhen,
            budsCapsuleActive = true
        )
        assertEquals(budsWhen - 1L, watchWhen)
        assertTrue(watchWhen < budsWhen)
        // Charging then anchors below Watch in turn.
        val chargingWhen = LiveUpdateNotifier.chargingInfoRankingWhenMs(
            nowMs = budsWhen + 90_000L,
            budsRankingWhenMs = budsWhen,
            budsCapsuleActive = true,
            watchRankingWhenMs = watchWhen,
            watchCapsuleActive = true
        )
        assertTrue(chargingWhen < watchWhen)
    }

    @Test fun watchUsesNowWhenBudsCapsuleIsAbsent() {
        assertEquals(
            2_000_000L,
            LiveUpdateNotifier.watchCapsuleRankingWhenMs(
                nowMs = 2_000_000L,
                budsRankingWhenMs = 1_000_000L,
                budsCapsuleActive = false
            )
        )
    }

    @Test fun chargingAnchorsBelowOlderOfBudsAndWatch() {
        // (a) Buds -> Watch -> Charging even when Buds
        // reposted after Watch: anchor is the older post.
        val watchWhen = 1_000_000L
        val budsWhen = 1_060_000L
        val chargingWhen = LiveUpdateNotifier.chargingInfoRankingWhenMs(
            nowMs = budsWhen + 30_000L,
            budsRankingWhenMs = budsWhen,
            budsCapsuleActive = true,
            watchRankingWhenMs = watchWhen,
            watchCapsuleActive = true
        )
        assertEquals(watchWhen - 1L, chargingWhen)
        assertTrue(chargingWhen < watchWhen)
        assertTrue(chargingWhen < budsWhen)
    }
}
