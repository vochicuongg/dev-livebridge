package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import android.app.NotificationManager
import org.junit.Test

class NowBarRankingOrderTest {

    @Test fun externalDevicesSortBeforeChargingAndOtherCapsules() {
        val keys = listOf(
            LiveUpdateNotifier.NOWBAR_SORT_KEY_NOTIFICATION,
            LiveUpdateNotifier.NOWBAR_SORT_KEY_DEVICES,
            LiveUpdateNotifier.NOWBAR_SORT_KEY_CHARGING,
            LiveUpdateNotifier.NOWBAR_SORT_KEY_EXTERNAL_DEVICES,
            LiveUpdateNotifier.NOWBAR_SORT_KEY_MIRROR,
            LiveUpdateNotifier.NOWBAR_SORT_KEY_UTILITY
        ).sorted()

        assertEquals(
            listOf(
                LiveUpdateNotifier.NOWBAR_SORT_KEY_EXTERNAL_DEVICES,
                LiveUpdateNotifier.NOWBAR_SORT_KEY_CHARGING,
                LiveUpdateNotifier.NOWBAR_SORT_KEY_DEVICES,
                LiveUpdateNotifier.NOWBAR_SORT_KEY_NOTIFICATION,
                LiveUpdateNotifier.NOWBAR_SORT_KEY_MIRROR,
                LiveUpdateNotifier.NOWBAR_SORT_KEY_UTILITY
            ),
            keys
        )
    }

    @Test fun budsChannelImportanceOutranksCharging() {
        // Round 421/432: Android O+ ranking uses channel
        // importance, not notification priority. Buds keeps
        // its silent IMPORTANCE_MAX channel; charging and
        // every other capsule are IMPORTANCE_DEFAULT so they
        // cannot peek, and Buds remains first in the shade.
        assertEquals(
            NotificationManager.IMPORTANCE_MAX,
            LiveUpdateNotifier.budsCapsuleChannelImportance()
        )
        assertEquals(
            NotificationManager.IMPORTANCE_DEFAULT,
            LiveUpdateNotifier.capsuleChannelImportance()
        )
        assertTrue(
            LiveUpdateNotifier.budsCapsuleChannelImportance() >
                LiveUpdateNotifier.capsuleChannelImportance()
        )
    }

    @Test fun chargingTickStaysOneMillisecondBelowEarlierExternalDevice() {
        // Buds posted later, Watch earlier: charging anchors
        // below the earlier one so it cannot sit between them.
        val watchWhen = 1_000_000L
        val budsWhen = watchWhen + 60_000L
        val chargingWhen = LiveUpdateNotifier.chargingInfoRankingWhenMs(
            nowMs = budsWhen + 30_000L,
            externalRankingWhenMs = minOf(watchWhen, budsWhen),
            externalCapsuleActive = true
        )

        assertEquals(watchWhen - 1L, chargingWhen)
        assertTrue(chargingWhen < watchWhen)
        assertTrue(chargingWhen < budsWhen)
    }

    @Test fun chargingUsesNowWhenExternalCapsuleIsAbsent() {
        assertEquals(
            2_000_000L,
            LiveUpdateNotifier.chargingInfoRankingWhenMs(
                nowMs = 2_000_000L,
                externalRankingWhenMs = 1_000_000L,
                externalCapsuleActive = false
            )
        )
    }
}
