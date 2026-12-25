package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchFullDockPolicyTest {
    private fun resolve(
        previousLevel: Int = 100,
        previousCharging: Boolean = false,
        evidenceFresh: Boolean = false,
        directCharging: Boolean? = false,
        chargingKeyword: Boolean = false,
        fullKeyword: Boolean = false,
        signature: String? = "dock",
        storedFullSignature: String? = null,
        explicitAtMs: Long = 0L,
        nowMs: Long = 1_000_000L
    ) = WatchFullDockPolicy.resolve(
        level = 100,
        previousLevel = previousLevel,
        previousCharging = previousCharging,
        evidenceFresh = evidenceFresh,
        directCharging = directCharging,
        chargingKeyword = chargingKeyword,
        fullKeyword = fullKeyword,
        signature = signature,
        storedFullSignature = storedFullSignature,
        explicitAtMs = explicitAtMs,
        nowMs = nowMs
    )

    @Test
    fun chargingIntoFullStaysChargingWithoutBolt() {
        // Owner device: 100% on the dock showed discharge
        // ETA in device colour because the bolt vanishes
        // once charging completes.
        val decision = resolve(
            previousLevel = 99,
            previousCharging = true,
            directCharging = false
        )
        assertTrue(decision.charging)
        assertEquals("dock", decision.fullSignature)
    }

    @Test
    fun fullSignatureHeldForHours() {
        val decision = resolve(
            previousCharging = true,
            signature = "dock",
            storedFullSignature = "dock",
            explicitAtMs = 1L,
            nowMs = 10L * 60L * 60L * 1000L
        )
        assertTrue(decision.charging)
    }

    @Test
    fun boltOffTransitionAdoptsThenRemovalClears() {
        val adopted = resolve(
            previousCharging = true,
            signature = "no-bolt",
            storedFullSignature = "bolt",
            explicitAtMs = 900_000L,
            nowMs = 1_000_000L
        )
        assertTrue(adopted.charging)
        assertEquals("no-bolt", adopted.fullSignature)

        val removed = resolve(
            previousCharging = true,
            signature = "worn",
            storedFullSignature = "no-bolt",
            explicitAtMs = 900_000L,
            nowMs = 900_000L +
                WatchFullDockPolicy.ADOPTION_WINDOW_MS + 1L
        )
        assertFalse(removed.charging)
        assertEquals(null, removed.fullSignature)
    }

    @Test
    fun richSignatureChangeAfterSettlingClears() {
        val decision = resolve(
            previousCharging = true,
            signature = "rich586|worn",
            storedFullSignature = "rich586|dock",
            explicitAtMs = 1L,
            nowMs = 10L * 60L * 1000L
        )
        assertFalse(decision.charging)
        assertEquals(null, decision.fullSignature)
    }

    @Test
    fun staleLegacySignatureDoesNotHoldTeal() {
        // Round 586 upgrade on a watch already removed
        // from its dock: the poor legacy signature must
        // not keep teal + bolt forever.
        val decision = resolve(
            previousCharging = true,
            signature = "rich586|worn",
            storedFullSignature = "legacy-dock",
            explicitAtMs = 1L,
            nowMs = 10L * 60L * 1000L
        )
        assertFalse(decision.charging)
    }

    @Test
    fun explicitFullDoesNotRefreshAdoptionClock() {
        val decision = resolve(
            previousCharging = true,
            directCharging = true,
            explicitAtMs = 123L,
            nowMs = 999_999L
        )
        assertTrue(decision.charging)
        assertEquals(123L, decision.explicitAtMs)
    }

    @Test
    fun wornFullWithoutEvidenceIsNotCharging() {
        assertFalse(resolve().charging)
    }

    @Test
    fun fullKeywordIsExplicitEvidence() {
        val decision = resolve(fullKeyword = true)
        assertTrue(decision.charging)
        assertEquals("explicit-full", decision.reason)
    }
}
