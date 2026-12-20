package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GalaxyBudsModelTest {

    @Test fun detectsEveryModelByBluetoothName() {
        val cases = mapOf(
            "Galaxy Buds (1234)" to GalaxyBudsModel.BUDS,
            "Galaxy Buds+ (1234)" to GalaxyBudsModel.BUDS_PLUS,
            "Galaxy Buds Live" to GalaxyBudsModel.BUDS_LIVE,
            "Galaxy Buds Pro" to GalaxyBudsModel.BUDS_PRO,
            "Galaxy Buds2" to GalaxyBudsModel.BUDS2,
            "Galaxy Buds2 Pro" to GalaxyBudsModel.BUDS2_PRO,
            "Galaxy Buds FE" to GalaxyBudsModel.BUDS_FE,
            "Galaxy Buds Core" to GalaxyBudsModel.BUDS_CORE,
            "Galaxy Buds3" to GalaxyBudsModel.BUDS3,
            "Galaxy Buds3 Pro" to GalaxyBudsModel.BUDS3_PRO,
            "Galaxy Buds3 FE" to GalaxyBudsModel.BUDS3_FE,
            "Galaxy Buds4" to GalaxyBudsModel.BUDS4,
            "Galaxy Buds4 Pro" to GalaxyBudsModel.BUDS4_PRO
        )
        for ((name, model) in cases) {
            assertEquals(name, model, GalaxyBudsModel.detect(name, emptyList()))
        }
    }

    @Test fun fitTestOnlyOnBuds3ProAndFe() {
        // Round 333: Samsung fit test is not available on
        // open-type Buds3 (firmware ignores msg 157, proven
        // on device 21/12/2026); Buds3 Pro/FE only here.
        assertFalse(
            GalaxyBudsFeature.FIT_TEST in
                GalaxyBudsModel.BUDS3.features
        )
        assertTrue(
            GalaxyBudsFeature.FIT_TEST in
                GalaxyBudsModel.BUDS3_PRO.features
        )
        assertTrue(
            GalaxyBudsFeature.FIT_TEST in
                GalaxyBudsModel.BUDS3_FE.features
        )
        assertFalse(
            GalaxyBudsFeature.FIT_TEST in
                GalaxyBudsModel.BUDS4.features
        )
        assertFalse(
            GalaxyBudsFeature.FIT_TEST in
                GalaxyBudsModel.UNKNOWN.features
        )
    }

    @Test fun proAndFeNamesNeverMatchTheBaseModel() {
        assertEquals(
            GalaxyBudsModel.BUDS3_PRO,
            GalaxyBudsModel.detect("Buds3 Pro của Cường", emptyList())
        )
        assertEquals(
            GalaxyBudsModel.BUDS2_PRO,
            GalaxyBudsModel.detect("Galaxy Buds2 Pro (AB12)", emptyList())
        )
        assertEquals(
            GalaxyBudsModel.BUDS3_FE,
            GalaxyBudsModel.detect("Galaxy Buds3 FE", emptyList())
        )
    }

    @Test fun detectsRenamedPairFromDeviceIdServiceUuid() {
        // Buds3 Pro white = device ID 341 (0x0155).
        val uuids = listOf(
            GalaxyBudsModel.SPP_NEW_UUID,
            "d908aab5-7a90-4cbe-8641-86a553db0155"
        )
        assertEquals(
            GalaxyBudsModel.BUDS3_PRO,
            GalaxyBudsModel.detect("Tai nghe của tôi", uuids)
        )
        // Byte-swapped suffix is accepted too.
        val swapped = listOf("d908aab5-7a90-4cbe-8641-86a553db5501")
        assertEquals(
            GalaxyBudsModel.BUDS3_PRO,
            GalaxyBudsModel.detect("Tai nghe của tôi", swapped)
        )
    }

    @Test fun detectsBuds3ColourFromDeviceIdUuid() {
        fun uuid(id: Int) =
            "d908aab5-7a90-4cbe-8641-86a553db" +
                id.toString(16).padStart(4, '0')
        assertEquals(
            "Silver",
            GalaxyBudsModel.detectIdentity("Buds3", listOf(uuid(333)))
                ?.colorName
        )
        assertEquals(
            "White",
            GalaxyBudsModel.detectIdentity("Buds3", listOf(uuid(334)))
                ?.colorName
        )
        assertEquals(
            "Graphite",
            GalaxyBudsModel.detectIdentity("Buds FE", listOf(uuid(330)))
                ?.colorName
        )
        // Name-only detection never guesses a colour.
        assertNull(
            GalaxyBudsModel.detectIdentity("Galaxy Buds3", emptyList())
                ?.colorName
        )
    }

    @Test fun samsungSppChannelWithoutReadableModelIsUnknown() {
        assertEquals(
            GalaxyBudsModel.UNKNOWN,
            GalaxyBudsModel.detect("Tai nghe", listOf(GalaxyBudsModel.SPP_NEW_UUID))
        )
        assertNull(GalaxyBudsModel.detect("Pixel Buds Pro", emptyList()))
        assertNull(GalaxyBudsModel.detect(null, emptyList()))
    }

    @Test fun noiseModesMatchEachModelsSettingsPage() {
        fun modes(model: GalaxyBudsModel) = model.noiseModes.toSet()
        val ancOff = setOf(GalaxyBudsNoiseMode.ANC, GalaxyBudsNoiseMode.OFF)
        val ambientOff = setOf(GalaxyBudsNoiseMode.AMBIENT, GalaxyBudsNoiseMode.OFF)
        val ancAmbientOff = ancOff + GalaxyBudsNoiseMode.AMBIENT
        val allFour = ancAmbientOff + GalaxyBudsNoiseMode.ADAPTIVE

        assertEquals(ambientOff, modes(GalaxyBudsModel.BUDS))
        assertEquals(ambientOff, modes(GalaxyBudsModel.BUDS_PLUS))
        assertEquals(ancOff, modes(GalaxyBudsModel.BUDS_LIVE))
        assertEquals(ancOff, modes(GalaxyBudsModel.BUDS3))
        for (model in listOf(
            GalaxyBudsModel.BUDS_PRO,
            GalaxyBudsModel.BUDS2,
            GalaxyBudsModel.BUDS2_PRO,
            GalaxyBudsModel.BUDS_FE,
            GalaxyBudsModel.BUDS_CORE,
            GalaxyBudsModel.BUDS3_FE
        )) {
            assertEquals(model.name, ancAmbientOff, modes(model))
        }
        for (model in listOf(
            GalaxyBudsModel.BUDS3_PRO,
            GalaxyBudsModel.BUDS4,
            GalaxyBudsModel.BUDS4_PRO
        )) {
            assertEquals(model.name, allFour, modes(model))
        }
    }

    @Test fun everyModelEndsItsSegmentWithOff() {
        for (model in GalaxyBudsModel.entries) {
            assertEquals(model.name, GalaxyBudsNoiseMode.OFF, model.noiseModes.last())
            assertTrue(model.name, model.noiseModes.size in 2..4)
            assertEquals(model.name, model.noiseModes.size, model.noiseModes.toSet().size)
        }
    }

    @Test fun sppChannelAndCommandMatchTheGeneration() {
        assertEquals(GalaxyBudsModel.SPP_LEGACY_UUID, GalaxyBudsModel.BUDS.sppUuid)
        assertTrue(GalaxyBudsModel.BUDS.legacyFrame)
        assertEquals(
            GalaxyBudsNoiseCommand.LEGACY_AMBIENT,
            GalaxyBudsModel.BUDS.noiseCommand
        )
        assertEquals(
            GalaxyBudsNoiseCommand.LEGACY_AMBIENT,
            GalaxyBudsModel.BUDS_PLUS.noiseCommand
        )
        assertEquals(
            GalaxyBudsNoiseCommand.LEGACY_ANC,
            GalaxyBudsModel.BUDS_LIVE.noiseCommand
        )
        for (model in GalaxyBudsModel.entries) {
            if (model.noiseCommand == GalaxyBudsNoiseCommand.MODERN) {
                assertTrue(model.name, GalaxyBudsNoiseMode.ANC in model.noiseModes)
            }
        }
    }

    @Test fun modeCodesMatchTheSppProtocol() {
        assertEquals(0, GalaxyBudsNoiseMode.OFF.code)
        assertEquals(1, GalaxyBudsNoiseMode.ANC.code)
        assertEquals(2, GalaxyBudsNoiseMode.AMBIENT.code)
        assertEquals(3, GalaxyBudsNoiseMode.ADAPTIVE.code)
        assertEquals(GalaxyBudsNoiseMode.ADAPTIVE, GalaxyBudsNoiseMode.fromCode(3))
        assertNull(GalaxyBudsNoiseMode.fromCode(4))
        assertNull(GalaxyBudsNoiseMode.fromCode(null))
    }

    // Round 329: Round 327 fixed span for every mode count
    // (no per-count auto spacing), edge inset 38dp so the
    // span is 8dp shorter. Now Bar canvas 330dp, home ~332dp.
    @Test fun noiseSliderFixedSpanEveryModeCount() {
        fun centers(width: Float, count: Int) =
            GalaxyBudsNoiseSliderGeometry.centersDp(width, count)

        assertEquals(listOf(38f, 292f), centers(330f, 2))
        assertEquals(listOf(38f, 165f, 292f), centers(330f, 3))
        val four = centers(330f, 4)
        assertEquals(38.0, four.first().toDouble(), 0.001)
        assertEquals(292.0, four.last().toDouble(), 0.001)
        assertEquals(84.667, (four[1] - four[0]).toDouble(), 0.001)

        assertEquals(listOf(38f, 294f), centers(332f, 2))
        assertEquals(listOf(38f, 166f, 294f), centers(332f, 3))
        val homeFour = centers(332f, 4)
        assertEquals(38.0, homeFour.first().toDouble(), 0.001)
        assertEquals(294.0, homeFour.last().toDouble(), 0.001)
        assertEquals(
            85.333,
            (homeFour[1] - homeFour[0]).toDouble(),
            0.001
        )
        // Every group is centred on the card.
        for (count in 2..4) {
            val group = centers(330f, count)
            assertEquals(
                165.0,
                ((group.first() + group.last()) / 2f).toDouble(),
                0.001
            )
        }
    }

    // Round 319 switch matrix, both surfaces share this policy:
    // Now Bar Tắt->ANC, home ANC->Tắt, Now Bar ANC->Tắt and
    // home Tắt->ANC all run the same pending/guard arbitration.
    @Test fun pendingMatchWinsOverPreviousAckGuardBothDirections() {
        val off = GalaxyBudsNoiseMode.OFF
        val anc = GalaxyBudsNoiseMode.ANC
        // ANC->Tắt while the ANC ACK guard is still active:
        // the buds' OFF report is the new truth, not stale.
        assertFalse(GalaxyBudsNoiseFramePolicy.isStale(off, off, anc))
        // A pre-switch ANC frame during that switch is stale.
        assertTrue(GalaxyBudsNoiseFramePolicy.isStale(anc, off, anc))
        // Tắt->ANC while the OFF ACK guard is still active.
        assertFalse(GalaxyBudsNoiseFramePolicy.isStale(anc, anc, off))
        assertTrue(GalaxyBudsNoiseFramePolicy.isStale(off, anc, off))
        // Late confirmation after the guard expired still wins.
        assertFalse(GalaxyBudsNoiseFramePolicy.isStale(off, off, null))
        assertFalse(GalaxyBudsNoiseFramePolicy.isStale(anc, anc, null))
    }

    @Test fun ackGuardArbitratesOnlyWithNoCommandInFlight() {
        val off = GalaxyBudsNoiseMode.OFF
        val anc = GalaxyBudsNoiseMode.ANC
        // External change (pinch-hold) inside the guard window:
        // a contradicting frame is treated as pre-ACK stale and
        // reconciled by the guard-expiry status request.
        assertTrue(GalaxyBudsNoiseFramePolicy.isStale(off, null, anc))
        assertFalse(GalaxyBudsNoiseFramePolicy.isStale(anc, null, anc))
        assertTrue(GalaxyBudsNoiseFramePolicy.isStale(anc, null, off))
        assertFalse(GalaxyBudsNoiseFramePolicy.isStale(off, null, off))
        // No command, no guard: every real report is accepted.
        assertFalse(GalaxyBudsNoiseFramePolicy.isStale(off, null, null))
        assertFalse(GalaxyBudsNoiseFramePolicy.isStale(anc, null, null))
    }

    @Test fun cooldownRestsReverseTapAndDuplicateTarget() {
        fun remaining(
            lastTapAt: Long?,
            now: Long,
            duplicate: Boolean
        ) = GalaxyBudsNoiseFramePolicy.cooldownRemainingMs(
            lastTapAt, now, cooldownMs = 1_000L,
            duplicateTarget = duplicate
        )
        // No accepted tap yet: either surface may switch.
        assertEquals(0L, remaining(null, 5_000L, duplicate = false))
        // Reverse tap 500ms after the accepted tap: rested.
        assertEquals(500L, remaining(1_000L, 1_500L, duplicate = false))
        // Reverse tap after the 1s rest: accepted, even while
        // the first command is still awaiting confirmation.
        assertEquals(0L, remaining(1_000L, 2_000L, duplicate = false))
        assertEquals(0L, remaining(1_000L, 2_500L, duplicate = false))
        // Duplicate tap on the mode already switching stays
        // rested past the cooldown until the switch resolves.
        assertEquals(500L, remaining(1_000L, 1_500L, duplicate = true))
        assertEquals(1L, remaining(1_000L, 2_500L, duplicate = true))
    }

    // Round 322: Now Bar posts coalesce under Android's
    // notification enqueue rate limit; the latest/final
    // ANC/Tắt frame is trailed, never silently dropped.
    @Test fun capsulePostsCoalesceAndTrailFinalNoiseState() {
        val post = GalaxyBudsCapsulePostPolicy.Decision.POST
        val defer = GalaxyBudsCapsulePostPolicy.Decision.DEFER
        val dedupe = GalaxyBudsCapsulePostPolicy.Decision.DEDUPE
        fun decision(
            lastPostAt: Long?,
            now: Long,
            changed: Boolean = true,
            force: Boolean = false
        ) = GalaxyBudsCapsulePostPolicy.decision(
            lastPostAt, now, changed, force
        )
        // First frame of either direction posts at once.
        assertEquals(post, decision(null, 1_000L))
        // 60-120Hz animation burst inside the window defers
        // and coalesces instead of flooding notify().
        assertEquals(defer, decision(1_000L, 1_008L))
        assertEquals(defer, decision(1_000L, 1_249L))
        assertEquals(
            242L,
            GalaxyBudsCapsulePostPolicy.delayRemainingMs(
                1_000L, 1_008L
            )
        )
        // Trailing latest/final frame posts at the boundary.
        assertEquals(post, decision(1_000L, 1_250L))
        assertEquals(
            0L,
            GalaxyBudsCapsulePostPolicy.delayRemainingMs(
                1_000L, 1_250L
            )
        )
        // Identical content dedupes; forced verification of
        // the final noise state still posts after the window.
        assertEquals(
            dedupe,
            decision(1_000L, 2_000L, changed = false)
        )
        assertEquals(
            post,
            decision(
                1_000L, 2_000L,
                changed = false, force = true
            )
        )
        assertEquals(
            defer,
            decision(
                1_000L, 1_100L,
                changed = false, force = true
            )
        )
    }

    // Round 320: earbud dropped into the open case shows
    // bolt + % beside case %, one or both earbuds.
    @Test fun inCaseEarbudChargesAndShowsLevelImmediately() {
        // Placement frame before charging byte settles.
        assertTrue(GalaxyBudsChargingPolicy.isCharging(false, 3, 90))
        assertTrue(GalaxyBudsChargingPolicy.isCharging(false, 4, 90))
        assertTrue(GalaxyBudsChargingPolicy.showsLevel(null, true, 3))
        // Both charging: neither hides the other.
        assertTrue(GalaxyBudsChargingPolicy.showsLevel(null, true, 4))
        // Full earbud in case: level shows, no derived bolt.
        assertFalse(GalaxyBudsChargingPolicy.isCharging(false, 3, 100))
        assertTrue(GalaxyBudsChargingPolicy.showsLevel(null, false, 3))
        // Worn earbud never derives charging.
        assertFalse(GalaxyBudsChargingPolicy.isCharging(false, 1, 90))
        assertFalse(GalaxyBudsChargingPolicy.isCharging(false, 2, 90))
    }

    // Round 321: case % stays beside a full in-case earbud.
    @Test fun caseLevelFollowsOpenCaseNotCharging() {
        // One worn, one full in the open case: case shows.
        assertTrue(
            GalaxyBudsChargingPolicy.showsCaseLevel(
                inCaseLeft = false, inCaseRight = true,
                batteryLeft = 98, batteryRight = 100
            )
        )
        // Both full inside the open case: case shows.
        assertTrue(
            GalaxyBudsChargingPolicy.showsCaseLevel(
                inCaseLeft = true, inCaseRight = true,
                batteryLeft = 100, batteryRight = 100
            )
        )
        // Both worn: case hides.
        assertFalse(
            GalaxyBudsChargingPolicy.showsCaseLevel(
                inCaseLeft = false, inCaseRight = false,
                batteryLeft = 98, batteryRight = 97
            )
        )
        // In case but no level reported: case hides.
        assertFalse(
            GalaxyBudsChargingPolicy.showsCaseLevel(
                inCaseLeft = true, inCaseRight = true,
                batteryLeft = null, batteryRight = null
            )
        )
    }

    // Round 325: BLE silence / LE-twin drop while SPP is
    // alive must not hide a charging earbud in the open case.
    @Test fun bleSilenceDoesNotCloseOpenCaseWhileSppAlive() {
        assertFalse(
            GalaxyBudsChargingPolicy.shouldMarkCaseClosed(
                sessionAlive = true, bleSilenceMs = 10_000L
            )
        )
        assertFalse(
            GalaxyBudsChargingPolicy.shouldMarkCaseClosed(
                sessionAlive = false, bleSilenceMs = 1_300L
            )
        )
        assertTrue(
            GalaxyBudsChargingPolicy.shouldMarkCaseClosed(
                sessionAlive = false, bleSilenceMs = 2_500L
            )
        )
    }
}
