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
        nowMs: Long = 1_000_000L,
        candidateSignature: String? = null,
        candidateSinceMs: Long = 0L,
        chargingEvidenceAgeMs: Long = Long.MAX_VALUE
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
        nowMs = nowMs,
        candidateSignature = candidateSignature,
        candidateSinceMs = candidateSinceMs,
        chargingEvidenceAgeMs = chargingEvidenceAgeMs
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

        val candidateAt = 900_000L +
            WatchFullDockPolicy.ADOPTION_WINDOW_MS + 1L
        val candidate = resolve(
            previousCharging = true,
            signature = "worn",
            storedFullSignature = "no-bolt",
            explicitAtMs = 900_000L,
            nowMs = candidateAt
        )
        // One changed capture is not removal yet.
        assertTrue(candidate.charging)
        assertEquals("worn", candidate.candidateSignature)

        val removed = resolve(
            previousCharging = true,
            signature = "worn",
            storedFullSignature = "no-bolt",
            explicitAtMs = 900_000L,
            nowMs = candidateAt +
                WatchFullDockPolicy.REMOVAL_CONFIRM_MS,
            candidateSignature = "worn",
            candidateSinceMs = candidateAt
        )
        assertFalse(removed.charging)
        assertEquals(null, removed.fullSignature)
    }

    @Test
    fun richSignatureChangeAfterSettlingClears() {
        val candidate = resolve(
            previousCharging = true,
            signature = "rich587|worn",
            storedFullSignature = "rich587|dock",
            explicitAtMs = 1L,
            nowMs = 10L * 60L * 1000L
        )
        assertTrue(candidate.charging)
        val decision = resolve(
            previousCharging = true,
            signature = "rich587|worn",
            storedFullSignature = "rich587|dock",
            explicitAtMs = 1L,
            nowMs = 10L * 60L * 1000L +
                WatchFullDockPolicy.REMOVAL_CONFIRM_MS,
            candidateSignature = "rich587|worn",
            candidateSinceMs = 10L * 60L * 1000L
        )
        assertFalse(decision.charging)
        assertEquals(null, decision.fullSignature)
    }

    @Test
    fun signatureMigrationAfterLongDockAdopts() {
        // Owner device Round 586: Watch docked at 100%
        // for over three minutes upgraded and dropped
        // to the theme colour while still on its dock,
        // because migration was gated on the adoption
        // window measured from first-full.
        val decision = resolve(
            previousCharging = true,
            signature = "rich587|dock",
            storedFullSignature = "rich586|dock",
            explicitAtMs = 1L,
            nowMs = 60L * 60L * 1000L
        )
        assertTrue(decision.charging)
        assertEquals("rich587|dock", decision.fullSignature)
        assertEquals("rich-signature-adopted", decision.reason)
    }

    @Test
    fun clearedDockRecoversFromRecentEvidence() {
        // Round 586 already cleared the state before the
        // fix: no stored signature, not charging, but
        // charging evidence is recent at unchanged 100%.
        val decision = resolve(
            previousCharging = false,
            signature = "rich587|dock",
            storedFullSignature = null,
            chargingEvidenceAgeMs = 5L * 60L * 1000L
        )
        assertTrue(decision.charging)
        assertEquals("full-recovery-adopted", decision.reason)
    }

    @Test
    fun oldEvidenceDoesNotRecoverWornFull() {
        val decision = resolve(
            previousCharging = false,
            signature = "rich587|worn",
            storedFullSignature = null,
            chargingEvidenceAgeMs =
                WatchFullDockPolicy.RECOVERY_WINDOW_MS + 1L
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
