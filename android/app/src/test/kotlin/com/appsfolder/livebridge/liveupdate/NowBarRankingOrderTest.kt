package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import android.app.NotificationManager
import org.junit.Test

class NowBarRankingOrderTest {

    @Test fun budsWatchFitChargingSortInOwnerOrder() {
        // Round 635/636 corrections:
        // Buds/Headphones -> Watch/Fit -> Charging, with
        // Buds and other headphones in the same top tier
        // and Watch and Fit in the same middle tier.
        assertEquals(
            LiveUpdateNotifier.NOWBAR_SORT_KEY_BUDS,
            LiveUpdateNotifier.NOWBAR_SORT_KEY_HEADPHONES
        )
        assertEquals(
            LiveUpdateNotifier.NOWBAR_SORT_KEY_WATCH,
            LiveUpdateNotifier.NOWBAR_SORT_KEY_FIT
        )
        assertTrue(
            LiveUpdateNotifier.NOWBAR_SORT_KEY_HEADPHONES <
                LiveUpdateNotifier.NOWBAR_SORT_KEY_WATCH
        )
        assertTrue(
            LiveUpdateNotifier.NOWBAR_SORT_KEY_FIT <
                LiveUpdateNotifier.NOWBAR_SORT_KEY_CHARGING
        )
        val keys = listOf(
            LiveUpdateNotifier.NOWBAR_SORT_KEY_NOTIFICATION,
            LiveUpdateNotifier.NOWBAR_SORT_KEY_DEVICES,
            LiveUpdateNotifier.NOWBAR_SORT_KEY_CHARGING,
            LiveUpdateNotifier.NOWBAR_SORT_KEY_HEADPHONES,
            LiveUpdateNotifier.NOWBAR_SORT_KEY_FIT,
            LiveUpdateNotifier.NOWBAR_SORT_KEY_WATCH,
            LiveUpdateNotifier.NOWBAR_SORT_KEY_BUDS
        ).sorted()

        assertEquals(
            listOf(
                // Stable sort: equal-tier keys keep input
                // order; the tier order is what matters.
                LiveUpdateNotifier.NOWBAR_SORT_KEY_HEADPHONES,
                LiveUpdateNotifier.NOWBAR_SORT_KEY_BUDS,
                LiveUpdateNotifier.NOWBAR_SORT_KEY_FIT,
                LiveUpdateNotifier.NOWBAR_SORT_KEY_WATCH,
                LiveUpdateNotifier.NOWBAR_SORT_KEY_CHARGING,
                LiveUpdateNotifier.NOWBAR_SORT_KEY_DEVICES,
                LiveUpdateNotifier.NOWBAR_SORT_KEY_NOTIFICATION
            ),
            keys
        )
    }

    @Test fun lockPillRankingIsNeutralShadeKeepsTiers() {
        // Round 646: Buds/Headphones -> Watch/Fit ->
        // Charging is shade-only. While locked every
        // tier shares one neutral sortKey and keeps its
        // first-appearance time, so the lock pill stays
        // at Samsung's default placement and only moves
        // when the user manipulates it; unlocked, the
        // tiered shade keys and anchors return.
        val shadeKeys = listOf(
            LiveUpdateNotifier.NOWBAR_SORT_KEY_BUDS,
            LiveUpdateNotifier.NOWBAR_SORT_KEY_HEADPHONES,
            LiveUpdateNotifier.NOWBAR_SORT_KEY_WATCH,
            LiveUpdateNotifier.NOWBAR_SORT_KEY_FIT,
            LiveUpdateNotifier.NOWBAR_SORT_KEY_CHARGING
        )
        shadeKeys.forEach { shadeKey ->
            assertEquals(
                LiveUpdateNotifier
                    .NOWBAR_SORT_KEY_LOCK_NEUTRAL,
                LiveUpdateNotifier.nowBarSortKey(
                    shadeKey, locked = true
                )
            )
            assertEquals(
                shadeKey,
                LiveUpdateNotifier.nowBarSortKey(
                    shadeKey, locked = false
                )
            )
        }
        // Locked: the pill keeps its first-appearance
        // time (Samsung's default placement). A tick or
        // the lock-transition repost must not refresh
        // it to now and push it ahead of other pills,
        // and the shade anchor must not leak in either.
        assertEquals(
            1_500_000L,
            LiveUpdateNotifier.nowBarRankingWhenMs(
                locked = true,
                nowMs = 2_000_000L,
                shadeRankingWhenMs = 999_999L,
                existingWhenMs = 1_500_000L
            )
        )
        // Locked with no earlier appearance (capsule
        // first appears while locked): starts at now,
        // like any new notification.
        assertEquals(
            2_000_000L,
            LiveUpdateNotifier.nowBarRankingWhenMs(
                locked = true,
                nowMs = 2_000_000L,
                shadeRankingWhenMs = 999_999L,
                existingWhenMs = 0L
            )
        )
        // Unlocked: the shade anchor is kept.
        assertEquals(
            999_999L,
            LiveUpdateNotifier.nowBarRankingWhenMs(
                locked = false,
                nowMs = 2_000_000L,
                shadeRankingWhenMs = 999_999L
            )
        )
    }

    @Test fun lockSurfaceNeedsKeyguardShowing() {
        // Round 650: credential state alone is not the
        // lock surface. Smart Lock / dismissed keyguard
        // must return standby/shade to Round 648, while
        // a showing keyguard keeps the lock form.
        assertEquals(
            false,
            LiveUpdateNotifier.lockSurfaceShowing(
                isKeyguardLocked = false,
                isDeviceLocked = true
            )
        )
        assertEquals(
            true,
            LiveUpdateNotifier.lockSurfaceShowing(
                isKeyguardLocked = true,
                isDeviceLocked = false
            )
        )
        assertEquals(
            false,
            LiveUpdateNotifier.lockSurfaceShowing(
                isKeyguardLocked = false,
                isDeviceLocked = false
            )
        )
    }

    @Test fun lockToShadeFlipCleanRepostsOnce() {
        // Round 647: unlocking clean-reposts each tier
        // once so the Samsung shade host resorts
        // Buds/Headphones -> Watch/Fit -> Charging
        // instead of keeping the neutral lock rows.
        // Buds keeps the top sortKey and a fresh when,
        // so it cannot sink below the lower tiers.
        assertTrue(
            LiveUpdateNotifier
                .nowBarRankingTransitionCleanRepost(
                    locked = false,
                    previousSignature =
                        "ranking=lock|budsStyle=639",
                    activeSortKey =
                        LiveUpdateNotifier
                            .NOWBAR_SORT_KEY_LOCK_NEUTRAL
                )
        )
        // Process restart: signature cache is gone, but
        // the surviving neutral sortKey still proves
        // the lock -> shade flip.
        assertTrue(
            LiveUpdateNotifier
                .nowBarRankingTransitionCleanRepost(
                    locked = false,
                    previousSignature = null,
                    activeSortKey =
                        LiveUpdateNotifier
                            .NOWBAR_SORT_KEY_LOCK_NEUTRAL
                )
        )
        // Already in shade ranking: no clean repost,
        // no flicker on ordinary battery ticks.
        assertTrue(
            !LiveUpdateNotifier
                .nowBarRankingTransitionCleanRepost(
                    locked = false,
                    previousSignature =
                        "ranking=shade|budsStyle=639",
                    activeSortKey =
                        LiveUpdateNotifier
                            .NOWBAR_SORT_KEY_BUDS
                )
        )
        // Shade -> lock never clean-reposts: the lock
        // pill updates in place at Samsung's default /
        // user-chosen placement and does not move.
        assertTrue(
            !LiveUpdateNotifier
                .nowBarRankingTransitionCleanRepost(
                    locked = true,
                    previousSignature =
                        "ranking=shade|budsStyle=639",
                    activeSortKey =
                        LiveUpdateNotifier
                            .NOWBAR_SORT_KEY_BUDS
                )
        )
        assertTrue(
            LiveUpdateNotifier.NOWBAR_SORT_KEY_BUDS <
                LiveUpdateNotifier.NOWBAR_SORT_KEY_WATCH
        )
        assertTrue(
            LiveUpdateNotifier.NOWBAR_SORT_KEY_BUDS <
                LiveUpdateNotifier.NOWBAR_SORT_KEY_CHARGING
        )
    }

    @Test fun trioChannelImportanceOutranksOtherCapsules() {
        // Round 575/635/636: Buds/Headphones, Watch/Fit
        // and Charging share silent IMPORTANCE_MAX so
        // ordinary capsules cannot sit between the tiers;
        // sortKeys order the shared Buds/headphones tier,
        // then the shared Watch/Fit tier, then Charging.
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

    @Test fun fitSharesWatchTierBelowBudsAndAboveCharging() {
        val watchWhen = LiveUpdateNotifier.watchCapsuleRankingWhenMs(
            nowMs = 2_000_000L,
            budsRankingWhenMs = 1_000_000L,
            budsCapsuleActive = true
        )
        val fitWhen = LiveUpdateNotifier.fitCapsuleRankingWhenMs(
            nowMs = 2_000_000L,
            budsRankingWhenMs = 1_000_000L,
            budsCapsuleActive = true
        )
        assertEquals(999_999L, watchWhen)
        assertEquals(watchWhen, fitWhen)
        val chargingWhen = LiveUpdateNotifier.chargingInfoRankingWhenMs(
            nowMs = 2_000_000L,
            budsRankingWhenMs = 1_000_000L,
            budsCapsuleActive = true,
            watchRankingWhenMs = watchWhen,
            watchCapsuleActive = true,
            fitRankingWhenMs = fitWhen,
            fitCapsuleActive = true
        )
        assertEquals(999_998L, chargingWhen)
        assertTrue(chargingWhen < watchWhen)
        assertTrue(chargingWhen < fitWhen)
    }

    @Test fun fitUsesNowWhenBudsAbsent() {
        assertEquals(
            2_000_000L,
            LiveUpdateNotifier.fitCapsuleRankingWhenMs(
                nowMs = 2_000_000L,
                budsRankingWhenMs = 0L,
                budsCapsuleActive = false
            )
        )
    }

    @Test fun headphonesShareBudsTierAboveWatchFit() {
        // Round 636 correction:
        // Buds/Headphones -> Watch/Fit -> Charging.
        // Headphones rank at now like Buds; Watch and Fit
        // anchor below them even with no Galaxy Buds, and
        // charging anchors below the Watch/Fit tier.
        val headphonesWhen =
            LiveUpdateNotifier.headphonesCapsuleRankingWhenMs(
                nowMs = 1_000_000L
            )
        assertEquals(1_000_000L, headphonesWhen)
        val watchWhen = LiveUpdateNotifier.watchCapsuleRankingWhenMs(
            nowMs = headphonesWhen + 60_000L,
            budsRankingWhenMs = 0L,
            budsCapsuleActive = false,
            headphonesRankingWhenMs = headphonesWhen,
            headphonesCapsuleActive = true
        )
        val fitWhen = LiveUpdateNotifier.fitCapsuleRankingWhenMs(
            nowMs = headphonesWhen + 60_000L,
            budsRankingWhenMs = 0L,
            budsCapsuleActive = false,
            headphonesRankingWhenMs = headphonesWhen,
            headphonesCapsuleActive = true
        )
        assertEquals(headphonesWhen - 1L, watchWhen)
        assertEquals(watchWhen, fitWhen)
        val chargingWhen =
            LiveUpdateNotifier.chargingInfoRankingWhenMs(
                nowMs = headphonesWhen + 90_000L,
                budsRankingWhenMs = 0L,
                budsCapsuleActive = false,
                watchRankingWhenMs = watchWhen,
                watchCapsuleActive = true,
                fitRankingWhenMs = fitWhen,
                fitCapsuleActive = true,
                headphonesRankingWhenMs = headphonesWhen,
                headphonesCapsuleActive = true
            )
        assertEquals(watchWhen - 1L, chargingWhen)
        assertTrue(chargingWhen < watchWhen)
        assertTrue(watchWhen < headphonesWhen)
    }

    @Test fun watchFitAnchorBelowOlderOfBudsAndHeadphones() {
        // Both top-tier capsules active: Watch/Fit must
        // stay below the older one, whichever it is.
        val headphonesWhen = 1_000_000L
        val budsWhen = 1_060_000L
        val watchWhen = LiveUpdateNotifier.watchCapsuleRankingWhenMs(
            nowMs = budsWhen + 60_000L,
            budsRankingWhenMs = budsWhen,
            budsCapsuleActive = true,
            headphonesRankingWhenMs = headphonesWhen,
            headphonesCapsuleActive = true
        )
        assertEquals(headphonesWhen - 1L, watchWhen)
        assertTrue(watchWhen < headphonesWhen)
        assertTrue(watchWhen < budsWhen)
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
