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

    @Test fun fitTestMatrixMatchesSamsungManuals() {
        // Round 333: open-type Buds3 firmware ignores msg
        // 157 (device proof 21/12/2026). Samsung lists fit
        // test for these sealed/Pro/FE models only; Buds4
        // (non-Pro) and Buds Core stay hidden.
        val expected = setOf(
            GalaxyBudsModel.BUDS2, GalaxyBudsModel.BUDS2_PRO,
            GalaxyBudsModel.BUDS_FE, GalaxyBudsModel.BUDS3_PRO,
            GalaxyBudsModel.BUDS3_FE, GalaxyBudsModel.BUDS4_PRO
        )
        for (model in GalaxyBudsModel.entries) {
            assertEquals(
                model.name, model in expected,
                GalaxyBudsFeature.FIT_TEST in model.features
            )
        }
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

    @Test fun renamedPairIdentityFromAdvertisedServiceUuid() {
        // Round 595 feedback: "văn thái" connected but
        // L/R/case -- disconnected, About only.
        val identity = GalaxyBudsModel.identityFromServiceUuids(
            listOf("d908aab5-7a90-4cbe-8641-86a553db014d")
        )
        assertEquals(GalaxyBudsModel.BUDS3, identity?.model)
        assertEquals("Silver", identity?.colorName)
        assertNull(
            GalaxyBudsModel.identityFromServiceUuids(
                listOf(GalaxyBudsModel.SPP_NEW_UUID)
            )
        )
    }

    @Test fun unknownProbeCoversAllThirteenLinesByChannel() {
        // Round 596/597 audit: every line can scan UNKNOWN
        // when fully renamed with no device-ID UUID. Nine
        // lines prove SPP_NEW, Buds+/Live/Pro prove
        // SPP_STANDARD, original Buds proves SPP_LEGACY.
        val expected = mapOf(
            GalaxyBudsModel.BUDS to
                GalaxyBudsUnknownProbeChannel.SPP_LEGACY,
            GalaxyBudsModel.BUDS_PLUS to
                GalaxyBudsUnknownProbeChannel.SPP_STANDARD,
            GalaxyBudsModel.BUDS_LIVE to
                GalaxyBudsUnknownProbeChannel.SPP_STANDARD,
            GalaxyBudsModel.BUDS_PRO to
                GalaxyBudsUnknownProbeChannel.SPP_STANDARD,
            GalaxyBudsModel.BUDS2 to
                GalaxyBudsUnknownProbeChannel.SPP_NEW,
            GalaxyBudsModel.BUDS2_PRO to
                GalaxyBudsUnknownProbeChannel.SPP_NEW,
            GalaxyBudsModel.BUDS_FE to
                GalaxyBudsUnknownProbeChannel.SPP_NEW,
            GalaxyBudsModel.BUDS_CORE to
                GalaxyBudsUnknownProbeChannel.SPP_NEW,
            GalaxyBudsModel.BUDS3 to
                GalaxyBudsUnknownProbeChannel.SPP_NEW,
            GalaxyBudsModel.BUDS3_PRO to
                GalaxyBudsUnknownProbeChannel.SPP_NEW,
            GalaxyBudsModel.BUDS3_FE to
                GalaxyBudsUnknownProbeChannel.SPP_NEW,
            GalaxyBudsModel.BUDS4 to
                GalaxyBudsUnknownProbeChannel.SPP_NEW,
            GalaxyBudsModel.BUDS4_PRO to
                GalaxyBudsUnknownProbeChannel.SPP_NEW
        )
        assertEquals(13, expected.size)
        for ((model, channel) in expected) {
            assertEquals(
                model.name, channel,
                GalaxyBudsUnknownProbePolicy.channelFor(
                    listOf(model.sppUuid)
                )
            )
            assertEquals(model.name, model.sppUuid, channel.sppUuid)
            assertEquals(
                model.name, model.legacyFrame,
                channel.legacyFrame
            )
            assertEquals(
                model.name, model.reportsCaseBattery,
                channel.reportsCaseBattery
            )
            // Fully renamed + only its SPP UUID in SDP:
            // UNKNOWN, but the probe channel is proven.
            assertEquals(
                model.name, GalaxyBudsModel.UNKNOWN,
                GalaxyBudsModel.detect(
                    "văn thái", listOf(model.sppUuid)
                )
            )
            assertTrue(
                GalaxyBudsUnknownProbePolicy.canReadBattery(
                    GalaxyBudsModel.UNKNOWN, channel
                )
            )
        }
        // Modern pairs may also advertise generic UUIDs;
        // the Samsung channel wins, then standard over
        // legacy. No SDP evidence = no guessed channel.
        assertEquals(
            GalaxyBudsUnknownProbeChannel.SPP_NEW,
            GalaxyBudsUnknownProbePolicy.channelFor(
                listOf(
                    GalaxyBudsModel.SPP_LEGACY_UUID,
                    GalaxyBudsModel.SPP_STANDARD_UUID,
                    GalaxyBudsModel.SPP_NEW_UUID
                )
            )
        )
        assertEquals(
            GalaxyBudsUnknownProbeChannel.SPP_STANDARD,
            GalaxyBudsUnknownProbePolicy.channelFor(
                listOf(
                    GalaxyBudsModel.SPP_LEGACY_UUID,
                    GalaxyBudsModel.SPP_STANDARD_UUID
                )
            )
        )
        assertNull(
            GalaxyBudsUnknownProbePolicy.channelFor(emptyList())
        )
        assertFalse(
            GalaxyBudsUnknownProbePolicy.canReadBattery(
                GalaxyBudsModel.UNKNOWN, null
            )
        )
        assertFalse(
            GalaxyBudsUnknownProbePolicy.canReadBattery(
                GalaxyBudsModel.BUDS2,
                GalaxyBudsUnknownProbeChannel.SPP_NEW
            )
        )
        assertEquals(
            36,
            GalaxyBudsUnknownProbePolicy.chargingByteIndex(
                GalaxyBudsModel.BUDS2, 37
            )
        )
        assertEquals(
            42,
            GalaxyBudsUnknownProbePolicy.chargingByteIndex(
                GalaxyBudsModel.BUDS2_PRO, 43
            )
        )
        assertEquals(
            43,
            GalaxyBudsUnknownProbePolicy.chargingByteIndex(
                GalaxyBudsModel.BUDS_FE, 44
            )
        )
        assertEquals(
            43,
            GalaxyBudsUnknownProbePolicy.chargingByteIndex(
                GalaxyBudsModel.BUDS_CORE, 44
            )
        )
        assertEquals(
            36,
            GalaxyBudsUnknownProbePolicy.chargingByteIndex(
                GalaxyBudsModel.UNKNOWN, 41
            )
        )
        assertNull(
            GalaxyBudsUnknownProbePolicy.chargingByteIndex(
                GalaxyBudsModel.UNKNOWN, 44
            )
        )
        // No guessed features/commands for UNKNOWN.
        assertEquals(
            setOf(GalaxyBudsFeature.ABOUT),
            GalaxyBudsModel.UNKNOWN.features
        )
        assertTrue(GalaxyBudsModel.UNKNOWN.noiseModes.isEmpty())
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

    @Test fun detectsProvenColourForEveryManagerDeviceId() {
        fun uuid(id: Int) =
            "d908aab5-7a90-4cbe-8641-86a553db" +
                id.toString(16).padStart(4, '0')
        // Round 431 Samsung manager REA. Buds Pro is the
        // real-device screenshot case: 298-301 must all
        // resolve, not fall through to colourless icon UI.
        val cases = mapOf(
            258 to "Blue", 259 to "Pink", 260 to "Black",
            261 to "White", 262 to "Thom Browne", 263 to "Red",
            264 to "Aura Blue", 265 to "Olympic",
            266 to "Purple",
            278 to "Mystic Black", 279 to "Mystic White",
            280 to "Mystic Bronze", 281 to "Mystic Red",
            282 to "Mystic Blue", 283 to "Thom Browne",
            284 to "Black Onyx",
            298 to "Phantom Black", 299 to "Phantom Silver",
            300 to "Phantom Violet", 301 to "Phantom White",
            313 to "White", 314 to "Graphite", 315 to "Yellow",
            316 to "Olive", 317 to "Lavender",
            318 to "Thom Browne", 319 to "Maison Kitsuné",
            320 to "Black Onyx", 321 to "Grey",
            322 to "Black", 323 to "White",
            326 to "Graphite", 327 to "White",
            328 to "Bora Purple",
            330 to "Graphite", 331 to "White",
            333 to "Silver", 334 to "White",
            340 to "Silver", 341 to "White",
            347 to "Black", 348 to "Gray",
            355 to "Black", 356 to "White",
            359 to "Black", 360 to "White", 361 to "Pink Gold"
        )
        for ((id, colour) in cases) {
            assertEquals(
                id.toString(), colour,
                GalaxyBudsModel.detectIdentity(
                    "Tai nghe", listOf(uuid(id))
                )?.colorName
            )
        }
        // No Samsung colour evidence: model only, no guess.
        for (id in listOf(257, 325, 14336, 14337)) {
            val identity = GalaxyBudsModel.detectIdentity(
                "Tai nghe", listOf(uuid(id))
            )
            assertTrue(id.toString(), identity != null)
            assertNull(id.toString(), identity?.colorName)
        }
    }

    @Test fun samsungSppChannelWithoutReadableModelIsUnknown() {
        assertEquals(
            GalaxyBudsModel.UNKNOWN,
            GalaxyBudsModel.detect("Tai nghe", listOf(GalaxyBudsModel.SPP_NEW_UUID))
        )
        assertNull(GalaxyBudsModel.detect("Pixel Buds Pro", emptyList()))
        assertNull(GalaxyBudsModel.detect("Redmi Buds 5", emptyList()))
        // Future Galaxy models are UNKNOWN read-only, never
        // an old model with legacy UUID/frame.
        assertEquals(
            GalaxyBudsModel.UNKNOWN,
            GalaxyBudsModel.detect("Galaxy Buds5", emptyList())
        )
        assertEquals(
            GalaxyBudsModel.UNKNOWN,
            GalaxyBudsModel.detect("Galaxy Buds4 FE", emptyList())
        )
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

    // Display order per count, same on home, Now Bar
    // and simulator; golden two-mode Off/ANC. Three
    // modes are per-model: Buds Pro/Buds2 keep the
    // legacy ANC/Off/Ambient, Buds2 Pro/FE/Core/Buds3
    // FE use the OneUI 8 Off/Ambient/ANC layout (REA
    // card_noise_control_oneui8x).
    @Test fun noiseSliderDisplayOrderPerModeCount() {
        val g = GalaxyBudsNoiseSliderGeometry
        val off = GalaxyBudsNoiseMode.OFF
        val anc = GalaxyBudsNoiseMode.ANC
        val ambient = GalaxyBudsNoiseMode.AMBIENT
        val adaptive = GalaxyBudsNoiseMode.ADAPTIVE
        assertEquals(
            listOf(off, ambient, adaptive, anc),
            g.orderedModes(listOf(anc, adaptive, ambient, off))
        )
        // Three modes preserve the model's own order.
        assertEquals(
            listOf(anc, off, ambient),
            g.orderedModes(listOf(anc, off, ambient))
        )
        assertEquals(
            listOf(off, ambient, anc),
            g.orderedModes(listOf(off, ambient, anc))
        )
        assertEquals(
            listOf(anc, off, ambient),
            GalaxyBudsModel.BUDS_PRO.noiseModes
        )
        assertEquals(
            listOf(anc, off, ambient),
            GalaxyBudsModel.BUDS2.noiseModes
        )
        for (model in listOf(
            GalaxyBudsModel.BUDS2_PRO,
            GalaxyBudsModel.BUDS_FE,
            GalaxyBudsModel.BUDS_CORE,
            GalaxyBudsModel.BUDS3_FE
        )) {
            assertEquals(
                model.name, listOf(off, ambient, anc),
                model.noiseModes
            )
        }
        assertEquals(listOf(off, anc), g.orderedModes(listOf(anc, off)))
        assertEquals(
            listOf(off, ambient),
            g.orderedModes(listOf(ambient, off))
        )
        for (model in GalaxyBudsModel.entries) {
            if (model == GalaxyBudsModel.UNKNOWN) continue
            assertEquals(
                model.name, model.noiseModes,
                g.orderedModes(model.noiseModes)
            )
            assertTrue(model.name, model.noiseModes.size in 2..4)
            assertEquals(model.name, model.noiseModes.size, model.noiseModes.toSet().size)
        }
    }

    // Round 414: liquid cap at tail entry (4: 1/2, 3: 1/3,
    // 2: full), fill only after head contact; arrival
    // variant by predicted host-bar position.
    @Test fun liquidCapAndArrivalVariantPerModeCount() {
        val g = GalaxyBudsNoiseSliderGeometry
        assertEquals(1.0, g.liquidCapFraction(2).toDouble(), 0.001)
        assertEquals(1.0 / 3, g.liquidCapFraction(3).toDouble(), 0.001)
        assertEquals(0.5, g.liquidCapFraction(4).toDouble(), 0.001)
        // Adjacent 4-mode span: empty before contact,
        // half at progress 1 (post-fill completes it).
        assertEquals(
            0.0,
            g.liquidFractions(0.5f, 84.667f, 4).second.toDouble(),
            0.001
        )
        assertEquals(
            0.5,
            g.liquidFractions(1f, 84.667f, 4).second.toDouble(),
            0.001
        )
        assertEquals(
            1.0 / 3,
            g.liquidFractions(1f, 127f, 3).second.toDouble(),
            0.001
        )
        assertEquals(
            1.0,
            g.liquidFractions(1f, 254f, 2).second.toDouble(),
            0.001
        )
        assertEquals(
            0.87f, g.arrivalVariantProgress(null, 5_000L), 0.001f
        )
        assertEquals(
            0.87f, g.arrivalVariantProgress(1_000L, 1_470L), 0.001f
        )
        assertEquals(
            0.55f, g.arrivalVariantProgress(1_000L, 1_280L), 0.001f
        )
        assertEquals(
            0f, g.arrivalVariantProgress(1_000L, 1_000L), 0.001f
        )
        // Round 418: continuous Hermite fill, monotonic
        // and eased at contact instead of linear steps.
        for (modeCount in 2..4) {
            var previous = 0f
            for (i in 0..20) {
                val value = g.smoothDestinationLiquid(
                    i / 20f, modeCount
                )
                assertTrue(value >= previous)
                previous = value
            }
            assertEquals(1f, previous, 0.001f)
        }
        assertTrue(g.smoothDestinationLiquid(0.25f, 4) < 0.25f)
        // Round 417: travel/arrival scale by travelled
        // steps on every surface; golden/full span keeps
        // 520+260ms, adjacent hops are snappier.
        assertEquals(520L, g.noiseTravelDurationMs(2, 1))
        assertEquals(260L, g.noiseArrivalDurationMs(2, 1))
        assertEquals(520L, g.noiseTravelDurationMs(4, 3))
        assertEquals(260L, g.noiseArrivalDurationMs(3, 2))
        assertEquals(329L, g.noiseTravelDurationMs(4, 1))
        assertEquals(164L, g.noiseArrivalDurationMs(4, 1))
        assertEquals(377L, g.noiseTravelDurationMs(3, 1))
        assertEquals(188L, g.noiseArrivalDurationMs(3, 1))
        // Round 428: far jumps at golden two-mode head
        // speed. 3-mode 1<->3 / 4-mode 1<->4 keep
        // 520+260ms above; 4-mode 1<->3 / 2<->4 run
        // 346+158ms; Round 430 decompresses arrival
        // to 194ms (station-entry surge).
        assertEquals(346L, g.noiseTravelDurationMs(4, 2))
        assertEquals(194L, g.noiseArrivalDurationMs(4, 2))
        assertEquals(520L, g.noiseTravelDurationMs(3, 2))
        // Round 428: 3/4-mode arrival end slope 1 (head
        // speed kept at tail entry) and post-fill starts
        // at cap velocity; golden two-mode end slope 0.
        val eps = 0.001f
        for ((modeCount, steps) in listOf(
            3 to 1, 3 to 2, 4 to 1, 4 to 2, 4 to 3
        )) {
            val endSlope = (1f - g.arrivalFraction(
                1f - eps, modeCount, steps
            )) / eps
            assertEquals(1.0, endSlope.toDouble(), 0.01)
            assertTrue(
                g.liquidPostFillFraction(eps, modeCount, steps) >
                    0.0005f
            )
            assertEquals(
                1f, g.liquidPostFillFraction(1f, modeCount, steps)
            )
        }
        val goldenEndSlope = (1f - g.arrivalFraction(
            1f - eps, 2, 1
        )) / eps
        assertEquals(0.0, goldenEndSlope.toDouble(), 0.01)
        // Arrival variant prediction uses the pair's
        // scaled travel duration: 279ms after an adjacent
        // 4-mode travel post (+50ms lead = 329ms travel)
        // the head is predicted at the hold.
        assertEquals(
            0.87f,
            g.arrivalVariantProgress(
                1_000L, 1_279L, g.noiseTravelDurationMs(4, 1)
            ),
            0.001f
        )
        // Round 430: four-mode two-step early swap
        // picks a75 at its post moment (travel 346ms,
        // post at +248ms, apply predicted +298ms);
        // without a75 allowed the same moment picks
        // the hold variant.
        assertEquals(
            0.75f,
            g.arrivalVariantProgress(
                1_000L, 1_248L, g.noiseTravelDurationMs(4, 2),
                allowA75 = true
            ),
            0.001f
        )
        assertEquals(
            0.87f,
            g.arrivalVariantProgress(
                1_000L, 1_248L, g.noiseTravelDurationMs(4, 2)
            ),
            0.001f
        )
        assertEquals(
            100L,
            GalaxyBudsNoiseSliderGeometry
                .TWO_STEP_ARRIVAL_POST_LEAD_MS
        )
        // Head-space liquid: source empties at contact,
        // destination still empty there, cap at progress 1.
        val fillStart = g.liquidFillStartProgress(84.667f)
        assertEquals(
            0.0,
            g.liquidFractions(fillStart, 84.667f, 4)
                .first.toDouble(),
            0.01
        )
        assertEquals(
            0.0,
            g.liquidFractions(fillStart, 84.667f, 4)
                .second.toDouble(),
            0.01
        )
        // Round 429: every count/selected index has a
        // distinct settled-layer slot; outside 2-4 none.
        for (count in 2..4) {
            val settled = GalaxyBudsNoiseAvd.settledSlotIds(count)
            assertEquals(count, settled.size)
            assertEquals(count, settled.toSet().size)
            for (index in 0 until count) {
                assertEquals(
                    settled[index],
                    GalaxyBudsNoiseAvd.settledSlotId(count, index)
                )
            }
            assertNull(
                GalaxyBudsNoiseAvd.settledSlotId(count, count)
            )
        }
        assertTrue(GalaxyBudsNoiseAvd.settledSlotIds(1).isEmpty())
        assertTrue(GalaxyBudsNoiseAvd.settledSlotIds(5).isEmpty())
        // Every 3/4 pair/phase has a host AVD slot.
        for (count in 3..4) {
            assertEquals(
                count * (count - 1) * 4,
                GalaxyBudsNoiseAvd.slotIds(count).size
            )
            for (from in 0 until count) {
                for (to in 0 until count) {
                    if (from == to) continue
                    for (arriving in listOf(false, true)) {
                        assertTrue(
                            GalaxyBudsNoiseAvd.slotId(
                                count, from, to, arriving, 0.87f
                            ) != null
                        )
                    }
                }
            }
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
            if (model != GalaxyBudsModel.UNKNOWN &&
                model.noiseCommand == GalaxyBudsNoiseCommand.MODERN) {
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

    // Round 376: arrival overshoots the destination by
    // one full continuous-bar length, so the tail
    // follows into the station and nothing blue is left
    // on the track.
    @Test fun noiseBlueBarTailFullyEntersStationBothDirections() {
        fun head(source: Float, destination: Float, progress: Float) =
            GalaxyBudsNoiseSliderGeometry.trainHeadDp(
                source, destination, progress
            )
        // Hold unchanged from Round 374.
        assertEquals(260.72, head(38f, 292f, 0.87f).toDouble(), 0.01)
        assertEquals(71.28, head(292f, 38f, 0.87f).toDouble(), 0.01)
        // Arrival: head front one bar length past the
        // destination centre, both directions.
        assertEquals(421.0, head(38f, 292f, 1f).toDouble(), 0.01)
        assertEquals(-91.0, head(292f, 38f, 1f).toDouble(), 0.01)
    }

    // Round 383/429/430: Now Bar host bar is clipped
    // to the tube between stations, flat ends tucked
    // button edges (62..268 on the 330dp; the
    // golden two-mode clip is not tucked, its liquid
    // circles sit under the train overlay)
    // canvas), head starts at the source edge, holds at
    // translate 196.98, touches the destination edge at
    // translate 206, and the 129dp tail ends inside the
    // station at translate 359. Constants mirror the
    // animator XML exactly (Round 429 sync).
    @Test fun nowBarTrainRunsEdgeToEdgeOnly() {
        val g = GalaxyBudsNoiseSliderGeometry
        assertEquals(62.0, g.NOW_BAR_TRAIN_CLIP_LEFT_DP.toDouble(), 0.001)
        assertEquals(
            268.0,
            (g.NOW_BAR_TRAIN_CLIP_LEFT_DP +
                g.NOW_BAR_TRAIN_CLIP_WIDTH_DP).toDouble(),
            0.001
        )
        assertEquals(
            9.02,
            (g.NOW_BAR_TRAIN_CONTACT_TRANSLATE_DP -
                g.NOW_BAR_TRAIN_HOLD_TRANSLATE_DP).toDouble(),
            0.001
        )
        assertEquals(
            230.0,
            (g.NOW_BAR_TRAIN_FINAL_TRANSLATE_DP -
                g.TRAIN_LENGTH_DP).toDouble(),
            0.001
        )
        // Round 392: grey track ends exactly at both
        // button edges, whichever direction was travelled.
        val centers = g.centersDp(330f, 2)
        assertEquals(62.0, g.trackLeftDp(centers).toDouble(), 0.001)
        assertEquals(268.0, g.trackRightDp(centers).toDouble(), 0.001)
    }

    // Round 376: arrival easing is smooth and monotonic
    // from the actual current progress, landing exactly
    // at 1 on activation in both switch directions.
    @Test fun noiseArrivalEasingSmoothMonotonic() {
        for (start in listOf(0.5f, 0.87f)) {
            var previous = start
            for (step in 0..20) {
                val progress = GalaxyBudsNoiseSliderGeometry
                    .arrivalProgress(start, step / 20f)
                assertTrue(progress >= previous)
                previous = progress
            }
            assertEquals(1.0, previous.toDouble(), 0.001)
            assertEquals(
                (start + 1f) / 2.0,
                GalaxyBudsNoiseSliderGeometry
                    .arrivalProgress(start, 0.5f).toDouble(),
                0.001
            )
        }
    }

    // Round 380: early confirmation carries travel
    // velocity into arrival (no zero-velocity stutter),
    // still monotonic and landing exactly at 1.
    @Test fun noiseArrivalCarriesTravelVelocity() {
        var previous = 0.5f
        for (step in 0..20) {
            val progress = GalaxyBudsNoiseSliderGeometry
                .arrivalProgress(0.5f, step / 20f, 3f)
            assertTrue(progress >= previous)
            previous = progress
        }
        assertEquals(1.0, previous.toDouble(), 0.001)
        // First 10% of arrival moves materially, unlike a
        // zero-velocity smootherstep restart.
        assertTrue(
            GalaxyBudsNoiseSliderGeometry
                .arrivalProgress(0.5f, 0.1f, 3f) > 0.55f
        )
    }

    // Round 378: destination button cannot turn blue
    // before the bar head touches its circle.
    @Test fun destinationBlueGatedByHeadContact() {
        fun fraction(progress: Float) =
            GalaxyBudsNoiseSliderGeometry
                .destinationBlueFraction(progress, 254f)
        assertEquals(0.0, fraction(0.87f).toDouble(), 0.001)
        assertEquals(0.0, fraction(0.876f).toDouble(), 0.001)
        assertTrue(fraction(0.89f) > 0f)
        assertEquals(1.0, fraction(1f).toDouble(), 0.001)
    }

    // Round 412: 3/4-mode train scaled + segment-clipped,
    // liquid destination empty before contact, nothing
    // left at progress 1; two-mode golden length intact.
    @Test fun multiModeTrainStaysInsideSegment() {
        val g = GalaxyBudsNoiseSliderGeometry
        assertEquals(129.0, g.trainLengthDp(254f).toDouble(), 0.001)
        assertTrue(g.trainLengthDp(84.667f) < 30f)
        for (count in 3..4) {
            val centers = g.centersDp(330f, count)
            for (from in centers.indices) {
                for (to in centers.indices) {
                    if (from == to) continue
                    val clipLeft = g.segmentClipLeftDp(
                        centers[from], centers[to]
                    )
                    val clipRight = g.segmentClipRightDp(
                        centers[from], centers[to]
                    )
                    // Round 430: 3dp tuck into each
                    // station, flat ends flush.
                    assertEquals(
                        minOf(centers[from], centers[to]) + 21f,
                        clipLeft
                    )
                    assertEquals(
                        maxOf(centers[from], centers[to]) - 21f,
                        clipRight
                    )
                    val head = g.trainHeadDp(
                        centers[from], centers[to], 1f
                    )
                    val length = g.trainLengthDp(
                        centers[to] - centers[from]
                    )
                    val rawLeft = if (to > from) head - length else head
                    val left = rawLeft.coerceIn(clipLeft, clipRight)
                    val right = (rawLeft + length)
                        .coerceIn(clipLeft, clipRight)
                    assertTrue(right <= left)
                }
            }
        }
        val span = 84.667f
        assertEquals(
            0.0, g.liquidFractions(0.5f, span).second.toDouble(), 0.001
        )
        assertEquals(
            1.0, g.liquidFractions(1f, span).second.toDouble(), 0.001
        )
        assertEquals(
            0.0, g.liquidFractions(1f, span).first.toDouble(), 0.001
        )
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
        // Round 382: bitmap animation frames (three/four
        // modes only; two modes animate in the host) post at
        // 200ms = 5/sec, the AOSP update rate limit.
        val animInterval =
            GalaxyBudsCapsulePostPolicy.NOISE_ANIMATION_POST_INTERVAL_MS
        assertEquals(200L, animInterval)
        // Round 385: two-mode host train posts travel +
        // arrival during a rapid switch; settled cleanup
        // is delayed one second and cancelled by next tap.
        assertTrue(
            GalaxyBudsCapsulePostPolicy
                .needsSettledVerification(2)
        )
        assertEquals(
            1_000L,
            GalaxyBudsCapsulePostPolicy
                .settledVerificationDelayMs(2)
        )
        assertTrue(
            GalaxyBudsCapsulePostPolicy
                .shouldHoldHostTrainSettled(
                    2, 1_000L, 1_780L, false
                )
        )
        assertFalse(
            GalaxyBudsCapsulePostPolicy
                .shouldHoldHostTrainSettled(
                    2, 1_000L, 2_000L, false
                )
        )
        assertFalse(
            GalaxyBudsCapsulePostPolicy
                .shouldHoldHostTrainSettled(
                    2, 1_000L, 1_780L, true
                )
        )
        assertTrue(
            GalaxyBudsCapsulePostPolicy
                .needsSettledVerification(3)
        )
        assertTrue(
            GalaxyBudsCapsulePostPolicy
                .needsSettledVerification(4)
        )
        // Round 414: 3/4 modes host-animate too, so the
        // settled cleanup delay/hold match two modes.
        for (count in 3..4) {
            assertEquals(
                1_000L,
                GalaxyBudsCapsulePostPolicy
                    .settledVerificationDelayMs(count)
            )
            assertTrue(
                GalaxyBudsCapsulePostPolicy
                    .shouldHoldHostTrainSettled(
                        count, 1_000L, 1_780L, false
                    )
            )
        }
        // Round 386: arrival post lead + variant by
        // predicted real head position; variant durations
        // keep one constant 780ms total run.
        assertEquals(
            50L,
            GalaxyBudsNoiseSliderGeometry.ARRIVAL_POST_LEAD_MS
        )
        assertEquals(
            780L,
            GalaxyBudsNoiseSliderGeometry.arrivalDurationMs(0f)
        )
        assertEquals(
            260L,
            GalaxyBudsNoiseSliderGeometry
                .arrivalDurationMs(202f)
        )
        // Round 387: the arrival animator's final hold
        // must outlast the delayed settled cleanup, or
        // the host ProgressBar restarts the finished
        // Animatable and arrival replays (~5x in 1s).
        assertTrue(
            GalaxyBudsNoiseSliderGeometry
                .ARRIVAL_FINAL_HOLD_MS >
                GalaxyBudsCapsulePostPolicy
                    .settledVerificationDelayMs(2)
        )
        // Posted 470ms after travel: with the 50ms lead
        // the head is predicted at the hold on apply.
        assertEquals(
            196.98f,
            GalaxyBudsNoiseSliderGeometry
                .predictedNowBarTranslateDp(1_000L, 1_470L),
            0.01f
        )
        assertEquals(
            196.98f,
            GalaxyBudsNoiseSliderGeometry
                .arrivalVariantStartDp(190f),
            0.01f
        )
        assertEquals(
            135.53f,
            GalaxyBudsNoiseSliderGeometry
                .arrivalVariantStartDp(130f),
            0.01f
        )
        // Round 391: liquid source empties exactly at
        // head contact; destination fill starts then and
        // completes with the tail at the final translate.
        assertEquals(
            0f,
            GalaxyBudsNoiseSliderGeometry
                .liquidSourceTranslateYDp(0f),
            0.01f
        )
        assertEquals(
            48f,
            GalaxyBudsNoiseSliderGeometry
                .liquidSourceTranslateYDp(206f),
            0.01f
        )
        assertEquals(
            14L,
            GalaxyBudsNoiseSliderGeometry
                .liquidContactDurationMs(196.98f)
        )
        assertEquals(
            246L,
            GalaxyBudsNoiseSliderGeometry
                .liquidFillDurationMs(196.98f)
        )
        assertEquals(
            780L,
            GalaxyBudsNoiseSliderGeometry
                .liquidContactDurationMs(0f) +
                GalaxyBudsNoiseSliderGeometry
                    .liquidFillDurationMs(0f)
        )
        // Round 381: slightly slower travel/arrival.
        assertEquals(
            520L,
            GalaxyBudsNoiseSliderGeometry.TRAVEL_DURATION_MS
        )
        assertEquals(
            260L,
            GalaxyBudsNoiseSliderGeometry.ARRIVAL_DURATION_MS
        )
        assertEquals(
            defer,
            GalaxyBudsCapsulePostPolicy.decision(
                1_000L, 1_199L, true, false, animInterval
            )
        )
        assertEquals(
            post,
            GalaxyBudsCapsulePostPolicy.decision(
                1_000L, 1_200L, true, false, animInterval
            )
        )
        assertEquals(
            192L,
            GalaxyBudsCapsulePostPolicy.delayRemainingMs(
                1_000L, 1_008L, animInterval
            )
        )
    }

    // Round 370: surviving Buds notification is cancelled
    // and reposted once per start/style change so Samsung
    // rebuilds the standby pill; scans never spam it.
    @Test fun budsCapsuleCleanRepostOncePerStartOrStyle() {
        fun needs(
            active: Boolean = true,
            cleaned: Boolean = false,
            lastStyle: Int? = null,
            style: Int = 370
        ) = GalaxyBudsCapsuleCleanRepostPolicy.needsCleanRepost(
            active, cleaned, lastStyle, style
        )
        // Service/process start with a surviving capsule.
        assertTrue(needs())
        // Style-version change re-arms it.
        assertTrue(needs(lastStyle = 369))
        // Already cleaned this start: ordinary dedupe.
        assertFalse(needs(cleaned = true))
        assertFalse(needs(cleaned = true, lastStyle = 370))
        // Nothing surviving to cancel: plain first post.
        assertFalse(needs(active = false))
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

    // Round 601: one status frame reporting 0/absent for
    // the case must not wipe its percent while both earbuds
    // remain in the open case.
    @Test fun caseLevelSurvivesZeroReportInOpenCase() {
        assertEquals(
            84,
            GalaxyBudsChargingPolicy.retainedCaseLevel(
                reported = null,
                previous = 84,
                placementLeft = 3,
                placementRight = 4,
                previousInCase = true
            )
        )
        // A newly reported level always wins.
        assertEquals(
            83,
            GalaxyBudsChargingPolicy.retainedCaseLevel(
                reported = 83,
                previous = 84,
                placementLeft = 3,
                placementRight = 4,
                previousInCase = true
            )
        )
        // Both earbuds out of the case: no stale case level.
        assertEquals(
            null,
            GalaxyBudsChargingPolicy.retainedCaseLevel(
                reported = null,
                previous = 84,
                placementLeft = 1,
                placementRight = 2,
                previousInCase = true
            )
        )
        // Short frame without placement keeps the open-case
        // level only when the previous snapshot was in-case.
        assertEquals(
            84,
            GalaxyBudsChargingPolicy.retainedCaseLevel(
                reported = null,
                previous = 84,
                placementLeft = null,
                placementRight = null,
                previousInCase = true
            )
        )
        assertEquals(
            null,
            GalaxyBudsChargingPolicy.retainedCaseLevel(
                reported = null,
                previous = 84,
                placementLeft = null,
                placementRight = null,
                previousInCase = false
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
        // Round 599: short silence is sparse advertising,
        // not a closed lid; only sustained silence closes.
        assertFalse(
            GalaxyBudsChargingPolicy.shouldMarkCaseClosed(
                sessionAlive = false, bleSilenceMs = 2_500L
            )
        )
        assertFalse(
            GalaxyBudsChargingPolicy.shouldMarkCaseClosed(
                sessionAlive = true,
                bleSilenceMs =
                    GalaxyBudsDisconnectPolicy
                        .BLE_SILENCE_CONFIRM_MS
            )
        )
        assertTrue(
            GalaxyBudsChargingPolicy.shouldMarkCaseClosed(
                sessionAlive = false,
                bleSilenceMs =
                    GalaxyBudsDisconnectPolicy
                        .BLE_SILENCE_CONFIRM_MS
            )
        )
    }

    // Round 396: open-lid ACL/scan flap holds the last
    // snapshot; only grace expiry without SPP/BLE confirms.
    @Test fun disconnectGraceHoldsOpenCaseSnapshot() {
        assertTrue(
            GalaxyBudsDisconnectPolicy.shouldHoldSnapshot(
                detailKnown = true,
                lidClosed = false,
                explicitDisconnect = false,
                hasLevel = true,
                anyConnected = true,
                anyInCase = true,
                anyWearing = false
            )
        )
        assertFalse(
            GalaxyBudsDisconnectPolicy.shouldHoldSnapshot(
                detailKnown = true,
                lidClosed = true,
                explicitDisconnect = false,
                hasLevel = true,
                anyConnected = false,
                anyInCase = true,
                anyWearing = false
            )
        )
        assertFalse(
            GalaxyBudsDisconnectPolicy.shouldConfirmDisconnect(
                elapsedMs = 1_000L,
                sessionAlive = false,
                bleAdvertisementAgeMs = null
            )
        )
        assertFalse(
            GalaxyBudsDisconnectPolicy.shouldConfirmDisconnect(
                elapsedMs = GalaxyBudsDisconnectPolicy.GRACE_MS,
                sessionAlive = false,
                bleAdvertisementAgeMs = 500L
            )
        )
        assertTrue(
            GalaxyBudsDisconnectPolicy.shouldConfirmDisconnect(
                elapsedMs = GalaxyBudsDisconnectPolicy.GRACE_MS,
                sessionAlive = false,
                bleAdvertisementAgeMs = 3_000L
            )
        )
        // Round 598: hold detailed open-case device entry
        // through scan flap, never after close/disconnect.
        assertTrue(
            GalaxyBudsDisconnectPolicy
                .shouldHoldOpenCaseDevice(
                    detailKnown = true,
                    lidClosed = false,
                    explicitDisconnect = false,
                    hasLevel = true,
                    anyInCase = true,
                    sessionAlive = false,
                    graceActive = true,
                    sessionLostAgeMs = 1_000L
                )
        )
        assertFalse(
            GalaxyBudsDisconnectPolicy
                .shouldHoldOpenCaseDevice(
                    detailKnown = true,
                    lidClosed = true,
                    explicitDisconnect = false,
                    hasLevel = true,
                    anyInCase = true,
                    sessionAlive = true,
                    graceActive = true,
                    sessionLostAgeMs = 0L
                )
        )
        assertFalse(
            GalaxyBudsDisconnectPolicy
                .shouldHoldOpenCaseDevice(
                    detailKnown = true,
                    lidClosed = false,
                    explicitDisconnect = false,
                    hasLevel = true,
                    anyInCase = true,
                    sessionAlive = false,
                    graceActive = false,
                    sessionLostAgeMs = 15_000L
                )
        )
    }

    // Round 599: fresh own-pair BLE holds the open case
    // with no total cap; another pair's advertisement,
    // lid-closed, explicit disconnect and sustained
    // silence never do. Identical snapshots never
    // republish, even forced.
    @Test fun freshOwnBleHoldsOpenCaseIndefinitely() {
        val policy = GalaxyBudsDisconnectPolicy
        // Per-address proof: LE twin counts, other pair
        // advertising right now does not.
        val advByAddress = mapOf(
            "AA:AA:AA:AA:AA:01" to 90_000L,
            "BB:BB:BB:BB:BB:02" to 119_900L
        )
        assertEquals(
            30_000L,
            policy.advertisementAgeMs(
                nowElapsedMs = 120_000L,
                candidateAddresses =
                    listOf("aa:aa:aa:aa:aa:01"),
                lastAdvertisementAtByAddress = advByAddress
            )
        )
        assertNull(
            policy.advertisementAgeMs(
                nowElapsedMs = 120_000L,
                candidateAddresses =
                    listOf("CC:CC:CC:CC:CC:03"),
                lastAdvertisementAtByAddress = advByAddress
            )
        )
        fun hold(
            bleAgeMs: Long?,
            lidClosed: Boolean = false,
            explicitDisconnect: Boolean = false
        ): Boolean = policy.shouldHoldOpenCaseDevice(
            detailKnown = true,
            lidClosed = lidClosed,
            explicitDisconnect = explicitDisconnect,
            hasLevel = true,
            anyInCase = true,
            sessionAlive = false,
            graceActive = false,
            // Session lost long past every old cap.
            sessionLostAgeMs = 3_600_000L,
            bleAdvertisementAgeMs = bleAgeMs
        )
        assertTrue(hold(bleAgeMs = 0L))
        assertTrue(
            hold(bleAgeMs = policy.BLE_FRESH_MS - 1L)
        )
        assertFalse(hold(bleAgeMs = policy.BLE_FRESH_MS))
        assertFalse(hold(bleAgeMs = null))
        assertFalse(hold(bleAgeMs = 0L, lidClosed = true))
        assertFalse(
            hold(bleAgeMs = 0L, explicitDisconnect = true)
        )
        // Confirm: fresh BLE never confirms however long
        // the flap has lasted; sustained silence does.
        assertFalse(
            policy.shouldConfirmDisconnect(
                elapsedMs = 3_600_000L,
                sessionAlive = false,
                bleAdvertisementAgeMs = 500L,
                openCase = true
            )
        )
        assertFalse(
            policy.shouldConfirmDisconnect(
                elapsedMs = policy.GRACE_MS,
                sessionAlive = false,
                bleAdvertisementAgeMs = null,
                openCase = true
            )
        )
        assertTrue(
            policy.shouldConfirmDisconnect(
                elapsedMs = policy.BLE_SILENCE_CONFIRM_MS,
                sessionAlive = false,
                bleAdvertisementAgeMs = null,
                openCase = true
            )
        )
        assertTrue(
            policy.shouldConfirmDisconnect(
                elapsedMs = 3_600_000L,
                sessionAlive = false,
                bleAdvertisementAgeMs =
                    policy.BLE_SILENCE_CONFIRM_MS,
                openCase = true
            )
        )
        assertFalse(
            policy.shouldConfirmDisconnect(
                elapsedMs = 3_600_000L,
                sessionAlive = true,
                bleAdvertisementAgeMs =
                    policy.BLE_SILENCE_CONFIRM_MS,
                openCase = true
            )
        )
        // Dedupe: identical state, forced or not, is not
        // a new surface state.
        assertFalse(
            policy.shouldPublishSnapshot(
                "same", "same", forcePublish = true
            )
        )
        assertFalse(
            policy.shouldPublishSnapshot(
                "same", "same", forcePublish = false
            )
        )
        assertTrue(
            policy.shouldPublishSnapshot(
                "same", "changed", forcePublish = false
            )
        )
        assertTrue(
            policy.shouldPublishSnapshot(
                null, "first", forcePublish = false
            )
        )
    }

    @Test fun unknownGuessesNoCapability() {
        val unknown = GalaxyBudsModel.UNKNOWN
        assertTrue(unknown.noiseModes.isEmpty())
        assertEquals(
            setOf(GalaxyBudsFeature.ABOUT), unknown.features
        )
        assertNull(unknown.manualCode)
        assertTrue(unknown.touchHoldOptions.isEmpty())
        for (mode in GalaxyBudsNoiseMode.entries) {
            assertFalse(
                GalaxyBudsCommandPolicy.allowsNoiseMode(
                    unknown, mode
                )
            )
        }
        for (command in listOf(
            "touchLock", "inEar", "gaming", "fitTest",
            "resetBuds", "findStart", "voiceNoti"
        )) {
            assertFalse(
                command,
                GalaxyBudsCommandPolicy.allows(unknown, command)
            )
        }
    }

    @Test fun featureMatrixSpotChecksWholeLine() {
        fun modelsWith(feature: GalaxyBudsFeature) =
            GalaxyBudsModel.entries
                .filter { feature in it.features }.toSet()
        // Round 625: Buds3 FE has no earbud blade LED
        // (case status LED only); lights are 3 Pro only.
        assertEquals(
            setOf(GalaxyBudsModel.BUDS3_PRO),
            modelsWith(GalaxyBudsFeature.EARBUD_LIGHTS)
        )
        assertEquals(
            setOf(
                GalaxyBudsModel.BUDS_PRO,
                GalaxyBudsModel.BUDS2_PRO,
                GalaxyBudsModel.BUDS3_PRO,
                GalaxyBudsModel.BUDS4_PRO
            ),
            modelsWith(GalaxyBudsFeature.VOICE_DETECT)
        )
        assertEquals(
            setOf(
                GalaxyBudsModel.BUDS3,
                GalaxyBudsModel.BUDS3_PRO,
                GalaxyBudsModel.BUDS4,
                GalaxyBudsModel.BUDS4_PRO
            ),
            modelsWith(GalaxyBudsFeature.ADAPTIVE_EQ)
        )
        assertEquals(
            setOf(
                GalaxyBudsModel.BUDS3,
                GalaxyBudsModel.BUDS3_PRO,
                GalaxyBudsModel.BUDS3_FE,
                GalaxyBudsModel.BUDS4,
                GalaxyBudsModel.BUDS4_PRO
            ),
            modelsWith(GalaxyBudsFeature.CUSTOM_EQUALIZER)
        )
        assertFalse(
            GalaxyBudsFeature.GAMING_MODE in
                GalaxyBudsModel.BUDS.features
        )
        assertFalse(
            GalaxyBudsFeature.SEAMLESS_CONNECTION in
                GalaxyBudsModel.BUDS.features
        )
        assertFalse(
            GalaxyBudsFeature.AUDIO_360 in
                GalaxyBudsModel.BUDS_FE.features
        )
        assertFalse(
            GalaxyBudsFeature.AUDIO_360 in
                GalaxyBudsModel.BUDS_CORE.features
        )
        // Round 613 REA: touch lock is tap-generation
        // only; pinch Buds3/4 families have no official
        // lock and the command must be refused.
        assertEquals(
            setOf(
                GalaxyBudsModel.BUDS, GalaxyBudsModel.BUDS_PLUS,
                GalaxyBudsModel.BUDS_LIVE,
                GalaxyBudsModel.BUDS_PRO, GalaxyBudsModel.BUDS2,
                GalaxyBudsModel.BUDS2_PRO, GalaxyBudsModel.BUDS_FE,
                GalaxyBudsModel.BUDS_CORE
            ),
            modelsWith(GalaxyBudsFeature.TOUCH_LOCK)
        )
        for (model in listOf(
            GalaxyBudsModel.BUDS3, GalaxyBudsModel.BUDS3_PRO,
            GalaxyBudsModel.BUDS3_FE, GalaxyBudsModel.BUDS4,
            GalaxyBudsModel.BUDS4_PRO
        )) {
            assertFalse(
                model.name,
                GalaxyBudsCommandPolicy.allows(
                    model, "touchLock", 1, 0, 0, 99
                )
            )
            // A stale locked preference must not gate
            // media/call fields on pinch payloads.
            val payload = GalaxyBudsCommandPolicy
                .touchOptionsPayload(
                    model, true, true, true, true, 99
                )
            assertEquals(model.name, 1, payload[0].toInt())
            assertEquals(model.name, 1, payload[1].toInt())
        }
        assertTrue(
            GalaxyBudsFeature.NECK_STRETCH in
                GalaxyBudsModel.BUDS2_PRO.features
        )
        // Round 626 whole-line audit (Samsung manuals/
        // specs): 3 FE no gyro -> no neck; Core fit yes,
        // Bixby wake no; Buds+ no wake; Live hearing was
        // balance only; original Buds no in-ear setting;
        // voice-boost pair on 3/3 Pro/3 FE.
        assertFalse(
            GalaxyBudsFeature.NECK_STRETCH in
                GalaxyBudsModel.BUDS3_FE.features
        )
        assertEquals(
            setOf(
                GalaxyBudsModel.BUDS2, GalaxyBudsModel.BUDS2_PRO,
                GalaxyBudsModel.BUDS_FE, GalaxyBudsModel.BUDS_CORE,
                GalaxyBudsModel.BUDS3_PRO,
                GalaxyBudsModel.BUDS3_FE,
                GalaxyBudsModel.BUDS4_PRO
            ),
            modelsWith(GalaxyBudsFeature.FIT_TEST)
        )
        assertEquals(
            setOf(
                GalaxyBudsModel.BUDS2_PRO, GalaxyBudsModel.BUDS_FE,
                GalaxyBudsModel.BUDS3_PRO,
                GalaxyBudsModel.BUDS4_PRO
            ),
            modelsWith(GalaxyBudsFeature.HEARING_ENHANCEMENTS)
        )
        assertEquals(
            setOf(
                GalaxyBudsModel.BUDS3, GalaxyBudsModel.BUDS3_PRO,
                GalaxyBudsModel.BUDS3_FE
            ),
            modelsWith(GalaxyBudsFeature.VOICE_BOOST)
        )
        for (model in listOf(
            GalaxyBudsModel.BUDS, GalaxyBudsModel.BUDS_PLUS,
            GalaxyBudsModel.BUDS_CORE
        )) {
            assertFalse(
                model.name,
                GalaxyBudsFeature.VOICE_CONTROLS in model.features
            )
            assertFalse(
                model.name,
                GalaxyBudsCommandPolicy.allows(
                    model, "bixbyWakeUp", 1, 0, 0, 99
                )
            )
        }
        assertFalse(
            GalaxyBudsFeature.IN_EAR_DETECTION in
                GalaxyBudsModel.BUDS.features
        )
        assertFalse(
            GalaxyBudsCommandPolicy.allows(
                GalaxyBudsModel.BUDS, "inEar", 1, 0, 0, 99
            )
        )
        // Every identified model has manual/rename/reset.
        for (model in GalaxyBudsModel.entries) {
            if (model == GalaxyBudsModel.UNKNOWN) continue
            assertTrue(model.name, model.manualCode != null)
            assertTrue(
                model.name,
                GalaxyBudsFeature.RENAME in model.features
            )
            assertTrue(
                model.name,
                GalaxyBudsFeature.RESET in model.features
            )
            assertTrue(
                model.name,
                GalaxyBudsFeature.EQUALIZER in model.features
            )
        }
    }

    @Test fun staleTouchLockMigrationOnlyForPinchModels() {
        // Round 614: only a pinch model carrying a stale
        // touchLocked pref migrates (full payload with
        // master=1, then the pref is deleted by the
        // caller). Tap models keep their real lock setting,
        // UNKNOWN never guesses, and no pref means no work.
        for (model in listOf(
            GalaxyBudsModel.BUDS3, GalaxyBudsModel.BUDS3_PRO,
            GalaxyBudsModel.BUDS3_FE, GalaxyBudsModel.BUDS4,
            GalaxyBudsModel.BUDS4_PRO
        )) {
            assertTrue(
                model.name,
                GalaxyBudsCommandPolicy
                    .needsStaleTouchLockMigration(model, true)
            )
            assertFalse(
                model.name,
                GalaxyBudsCommandPolicy
                    .needsStaleTouchLockMigration(model, false)
            )
            // The migration payload is the full touch
            // options with master forced back to 1 even
            // though the stale pref said locked.
            val payload = GalaxyBudsCommandPolicy
                .touchOptionsPayload(
                    model, locked = true, media = false,
                    callPinch = false, callHold = false,
                    extRevision = 99
                )
            assertEquals(model.name, 1, payload[0].toInt())
        }
        for (model in listOf(
            GalaxyBudsModel.BUDS, GalaxyBudsModel.BUDS2,
            GalaxyBudsModel.BUDS_CORE, GalaxyBudsModel.UNKNOWN
        )) {
            assertFalse(
                model.name,
                GalaxyBudsCommandPolicy
                    .needsStaleTouchLockMigration(model, true)
            )
        }
    }

    @Test fun round579FeaturesReachUiPerModel() {
        // Round 625: lights only 3 Pro; Buds3 FE has no
        // earbud blade LED. Round 626: Buds+/Core no
        // Bixby wake, 3 FE no neck, Buds3 no lights.
        assertTrue(GalaxyBudsModel.BUDS3_PRO.availableFeatures(99)
            .contains(GalaxyBudsFeature.EARBUD_LIGHTS))
        assertFalse(GalaxyBudsModel.BUDS3_FE.availableFeatures(99)
            .contains(GalaxyBudsFeature.EARBUD_LIGHTS))
        assertFalse(GalaxyBudsCommandPolicy.allows(
            GalaxyBudsModel.BUDS3_FE, "bladeLightStyle", 1, 0, 0, 99))
        assertFalse(GalaxyBudsCommandPolicy.allows(
            GalaxyBudsModel.BUDS3_FE, "bladeLightsOff", 0, 0, 0, 99))
        assertFalse(GalaxyBudsModel.BUDS3_FE.availableFeatures(99)
            .contains(GalaxyBudsFeature.NECK_STRETCH))
        assertFalse(GalaxyBudsModel.BUDS3.availableFeatures(99)
            .contains(GalaxyBudsFeature.EARBUD_LIGHTS))
        assertFalse(GalaxyBudsModel.BUDS_PLUS.availableFeatures(99)
            .contains(GalaxyBudsFeature.VOICE_CONTROLS))
        assertFalse(GalaxyBudsModel.BUDS_CORE.availableFeatures(99)
            .contains(GalaxyBudsFeature.VOICE_CONTROLS))
        assertEquals(
            setOf(GalaxyBudsFeature.ABOUT),
            GalaxyBudsModel.UNKNOWN.availableFeatures(99)
        )
        // Command policy: head tracking refused on 3 FE,
        // keyword refused on Buds2, hot refused on Live.
        assertFalse(GalaxyBudsCommandPolicy.allows(
            GalaxyBudsModel.BUDS3_FE, "headTracking", 1, 0, 0, 99))
        assertFalse(GalaxyBudsCommandPolicy.allows(
            GalaxyBudsModel.BUDS2, "bixbyKeyword", 1, 0, 0, 99))
        assertFalse(GalaxyBudsCommandPolicy.allows(
            GalaxyBudsModel.BUDS_LIVE, "hotCommand", 1, 0, 0, 99))
        assertTrue(GalaxyBudsCommandPolicy.allows(
            GalaxyBudsModel.BUDS3, "spatialAudio", 1, 0, 0, 99))
        // Lights touch payload is 10 bytes, style at [8].
        val payload = GalaxyBudsCommandPolicy.touchOptionsPayload(
            GalaxyBudsModel.BUDS3_PRO, false, true, true, true,
            99, lightingStyle = 2, doublePinchAdvanced = 1)
        assertEquals(10, payload.size)
        assertEquals(2, payload[8].toInt())
        assertEquals(1, payload[9].toInt())
        // Buds3 FE keeps the 10-byte touch payload, but its
        // unused lighting-style byte is forced to 0.
        val fePayload = GalaxyBudsCommandPolicy.touchOptionsPayload(
            GalaxyBudsModel.BUDS3_FE, false, true, true, true,
            99, lightingStyle = 2, doublePinchAdvanced = 1)
        assertEquals(10, fePayload.size)
        assertEquals(0, fePayload[8].toInt())
        assertEquals(1, fePayload[9].toInt())
    }

    @Test fun revisionGatesHideUntilProven() {
        assertFalse(
            GalaxyBudsModel.BUDS_PLUS.hasFeature(
                GalaxyBudsFeature.SEAMLESS_CONNECTION, null
            )
        )
        assertFalse(
            GalaxyBudsModel.BUDS_PLUS.hasFeature(
                GalaxyBudsFeature.SEAMLESS_CONNECTION, 10
            )
        )
        assertTrue(
            GalaxyBudsModel.BUDS_PLUS.hasFeature(
                GalaxyBudsFeature.SEAMLESS_CONNECTION, 11
            )
        )
        assertFalse(
            GalaxyBudsCommandPolicy.allows(
                GalaxyBudsModel.BUDS2, "callPinch",
                value = 1, extRevision = 6
            )
        )
        assertTrue(
            GalaxyBudsCommandPolicy.allows(
                GalaxyBudsModel.BUDS2, "callPinch",
                value = 1, extRevision = 7
            )
        )
        assertFalse(
            GalaxyBudsModel.BUDS3.hasFeature(
                GalaxyBudsFeature.VOICE_BOOST, 2
            )
        )
        assertTrue(
            GalaxyBudsModel.BUDS3.hasFeature(
                GalaxyBudsFeature.VOICE_BOOST, 3
            )
        )
    }

    @Test fun commandPolicyRefusesUnsupportedAndBadValues() {
        assertFalse(
            GalaxyBudsCommandPolicy.allows(
                GalaxyBudsModel.BUDS, "gaming", value = 1
            )
        )
        assertTrue(
            GalaxyBudsCommandPolicy.allows(
                GalaxyBudsModel.BUDS_PLUS, "gaming", value = 1
            )
        )
        assertFalse(
            GalaxyBudsCommandPolicy.allows(
                GalaxyBudsModel.BUDS3, "voiceDetect", value = 1
            )
        )
        assertTrue(
            GalaxyBudsCommandPolicy.allows(
                GalaxyBudsModel.BUDS3_PRO, "voiceDetect",
                value = 1
            )
        )
        assertFalse(
            GalaxyBudsCommandPolicy.allows(
                GalaxyBudsModel.BUDS3_PRO,
                "voiceDetectDuration", value = 3
            )
        )
        assertFalse(
            GalaxyBudsCommandPolicy.allows(
                GalaxyBudsModel.BUDS3, "soundBalance", value = 33
            )
        )
        assertFalse(
            GalaxyBudsCommandPolicy.allows(
                GalaxyBudsModel.BUDS3, "voiceNoti", value = 1
            )
        )
        // Original Buds hold 0 is assistant, not off; other
        // models accept 0 as off and reject pinch-only codes.
        assertTrue(
            GalaxyBudsCommandPolicy.allows(
                GalaxyBudsModel.BUDS, "touchHold",
                left = 0, right = 4
            )
        )
        assertFalse(
            GalaxyBudsCommandPolicy.allows(
                GalaxyBudsModel.BUDS, "touchHold",
                left = 5, right = 0
            )
        )
        assertTrue(
            GalaxyBudsCommandPolicy.allows(
                GalaxyBudsModel.BUDS3, "touchHold",
                left = 0, right = 5
            )
        )
        assertFalse(
            GalaxyBudsCommandPolicy.allows(
                GalaxyBudsModel.BUDS2, "touchHold",
                left = 5, right = 2, extRevision = 7
            )
        )
    }

    @Test fun touchPayloadAndGamingMessageByGeneration() {
        fun payload(
            model: GalaxyBudsModel,
            extRevision: Int? = null
        ) = GalaxyBudsCommandPolicy.touchOptionsPayload(
            model, locked = false, media = true,
            callPinch = true, callHold = false,
            extRevision = extRevision
        ).toList()
        assertEquals(
            listOf<Byte>(1, 1, 1, 1, 1),
            payload(GalaxyBudsModel.BUDS)
        )
        assertEquals(
            listOf<Byte>(1, 1, 1, 1, 1),
            payload(GalaxyBudsModel.BUDS2, extRevision = 6)
        )
        assertEquals(
            listOf<Byte>(1, 1, 1, 1, 1, 1, 0),
            payload(GalaxyBudsModel.BUDS2, extRevision = 7)
        )
        assertEquals(
            listOf<Byte>(1, 1, 1, 1, 1, 1, 0, 1, 0),
            payload(GalaxyBudsModel.BUDS3)
        )
        assertEquals(
            listOf<Byte>(1, 1, 1, 1, 1, 1, 0, 1, 1, 1),
            payload(GalaxyBudsModel.BUDS4_PRO)
        )
        assertEquals(
            135,
            GalaxyBudsCommandPolicy.gamingMessageId(
                GalaxyBudsModel.BUDS2_PRO
            )
        )
        assertEquals(
            133,
            GalaxyBudsCommandPolicy.gamingMessageId(
                GalaxyBudsModel.BUDS3
            )
        )
        assertEquals(
            133,
            GalaxyBudsCommandPolicy.gamingMessageId(
                GalaxyBudsModel.BUDS4
            )
        )
        assertEquals(
            listOf<Byte>(2),
            GalaxyBudsCommandPolicy.gamingPayload(
                GalaxyBudsModel.BUDS2, true
            ).toList()
        )
        assertEquals(
            listOf<Byte>(1),
            GalaxyBudsCommandPolicy.gamingPayload(
                GalaxyBudsModel.BUDS3, true
            ).toList()
        )
    }

    @Test fun eqPresetPayloadByGeneration() {
        fun payload(
            model: GalaxyBudsModel,
            preset: Int?,
            enabled: Boolean = true
        ) = GalaxyBudsCommandPolicy.eqPresetPayload(
            model, preset, enabled
        )?.toList()
        assertEquals(
            listOf<Byte>(1, 5),
            payload(GalaxyBudsModel.BUDS, 0)
        )
        assertEquals(
            listOf<Byte>(1, 9),
            payload(GalaxyBudsModel.BUDS, 4)
        )
        assertEquals(
            listOf<Byte>(0),
            payload(GalaxyBudsModel.BUDS2, null, false)
        )
        assertEquals(
            listOf<Byte>(1),
            payload(GalaxyBudsModel.BUDS2, 0)
        )
        assertEquals(
            listOf<Byte>(5),
            payload(GalaxyBudsModel.BUDS2_PRO, 4)
        )
        assertNull(payload(GalaxyBudsModel.BUDS2, 5))
        assertEquals(
            listOf<Byte>(0),
            payload(GalaxyBudsModel.BUDS3, 0)
        )
        assertEquals(
            listOf<Byte>(5),
            payload(GalaxyBudsModel.BUDS3, 5)
        )
        // Buds3 FE: Balanced preset generation + custom
        // (SM-R420 manual, Round 626).
        assertEquals(
            listOf<Byte>(0),
            payload(GalaxyBudsModel.BUDS3_FE, 0)
        )
        assertTrue(GalaxyBudsModel.BUDS3_FE.supportsCustomEq)
        assertNull(payload(GalaxyBudsModel.UNKNOWN, 0))
        assertEquals(
            5,
            GalaxyBudsCommandPolicy.eqPresetCount(
                GalaxyBudsModel.BUDS_FE
            )
        )
        assertEquals(
            6,
            GalaxyBudsCommandPolicy.eqPresetCount(
                GalaxyBudsModel.BUDS4_PRO
            )
        )
        assertEquals(
            6,
            GalaxyBudsCommandPolicy.eqPresetCount(
                GalaxyBudsModel.BUDS3_FE
            )
        )
    }
    @Test fun buds3EqWireSequenceAndCustom() {
        // Round 355 regression: every Buds3 pill maps to
        // its exact msg-134 byte in Samsung order, Custom
        // UI index 6 is wire 7, and preset-only models
        // refuse Custom instead of clamping it.
        val sequence = (0..6).map { preset ->
            GalaxyBudsCommandPolicy.eqWirePayload(
                GalaxyBudsModel.BUDS3, preset, true
            )?.single()
        }
        assertEquals(
            listOf<Byte>(0, 1, 2, 3, 4, 5, 7),
            sequence
        )
        assertEquals(
            7.toByte(),
            GalaxyBudsCommandPolicy.eqWirePayload(
                GalaxyBudsModel.BUDS3_FE, 6, true
            )?.single()
        )
        assertNull(
            GalaxyBudsCommandPolicy.eqWirePayload(
                GalaxyBudsModel.BUDS2, 6, true
            )
        )
        assertNull(
            GalaxyBudsCommandPolicy.eqWirePayload(
                GalaxyBudsModel.UNKNOWN, 2, true
            )
        )
    }

    @Test fun round583SingleSideCommandsAndOrphanRemoved() {
        val buds3 = GalaxyBudsModel.BUDS3
        // Single-side paired commands are policy-known.
        assertTrue(GalaxyBudsCommandPolicy.allows(
            buds3, "touchHoldLeft", 2))
        assertTrue(GalaxyBudsCommandPolicy.allows(
            buds3, "touchHoldRight", 2))
        assertTrue(GalaxyBudsCommandPolicy.allows(
            buds3, "findMuteLeft", 1))
        assertTrue(GalaxyBudsCommandPolicy.allows(
            GalaxyBudsModel.BUDS3_PRO, "hearingLeft", 4))
        assertFalse(GalaxyBudsCommandPolicy.allows(
            GalaxyBudsModel.BUDS3_PRO, "hearingRight", 5))
        // Hearing toggle is value-only now (levels merge
        // native-side); stale L/R args cannot block it.
        assertTrue(GalaxyBudsCommandPolicy.allows(
            GalaxyBudsModel.BUDS3_PRO, "hearingAmbient", 1, 9, 9))
        // Orphan with no UI/state/readback is gone.
        assertFalse(GalaxyBudsCommandPolicy.allows(
            buds3, "touchNoiseCycle", 1))
        // Buds2 Pro head tracking revision gate.
        assertFalse(GalaxyBudsCommandPolicy.allows(
            GalaxyBudsModel.BUDS2_PRO, "headTracking", 1, 0, 0, 7))
        assertTrue(GalaxyBudsCommandPolicy.allows(
            GalaxyBudsModel.BUDS2_PRO, "headTracking", 1, 0, 0, 8))
    }

    @Test fun round613SpatialPoseWireAndFusion() {
        // Exact ShtCore wire: Euler degrees x128,
        // pitch inverted, no trailing semicolon.
        assertEquals(
            "g_effect_headtracking_fx;position=5760,-1280,640",
            GalaxyBudsSpatialPose.formatPosition(
                GalaxyBudsSpatialEuler(45.0, 10.0, 5.0)
            )
        )
        // Identity buds-only pose is zero Euler.
        val identity = GalaxyBudsSpatialPose.relativeEuler(
            floatArrayOf(0f, 0f, 0f, 1f), null, false
        )!!
        assertEquals(0.0, identity.yawDeg, 0.001)
        assertEquals(0.0, identity.pitchDeg, 0.001)
        assertEquals(0.0, identity.rollDeg, 0.001)
        // Yaw +90 about Z (x,y,z,w) extracts yaw 90.
        val s = kotlin.math.sqrt(0.5).toFloat()
        val yaw90 = GalaxyBudsSpatialPose.relativeEuler(
            floatArrayOf(0f, 0f, s, s), null, false
        )!!
        assertEquals(90.0, yaw90.yawDeg, 0.01)
        // Malformed quaternion is refused, never posed.
        assertNull(GalaxyBudsSpatialPose.relativeEuler(
            floatArrayOf(0f, 0f, 0f, 0f), null, false
        ))
        // Smoother: yaw held zero until recenter ready,
        // then baseline-relative; pitch/roll pass EMA.
        val smoother = GalaxyBudsSpatialPose.Smoother()
        val held = smoother.next(
            GalaxyBudsSpatialEuler(30.0, 10.0, 0.0),
            recenterReady = false
        )
        assertEquals(0.0, held.yawDeg, 0.001)
        val based = smoother.next(
            GalaxyBudsSpatialEuler(30.0, 10.0, 0.0),
            recenterReady = true
        )
        assertEquals(0.0, based.yawDeg, 0.001)
        val turned = smoother.next(
            GalaxyBudsSpatialEuler(50.0, 10.0, 0.0),
            recenterReady = true
        )
        assertTrue(turned.yawDeg > 5.0)
        // Role constants are unit quaternions.
        for (q in listOf(
            GalaxyBudsSpatialPose.HEAD_TO_BUDS_ROLE_FALSE,
            GalaxyBudsSpatialPose.HEAD_TO_BUDS_ROLE_TRUE
        )) {
            assertTrue(
                GalaxyBudsSpatialPose.normalize(q) != null
            )
        }
    }

    @Test fun round615SpatialAuditGuards() {
        // Wire saturates at int16 instead of overflowing
        // after multiple accumulated turns; pitch sign
        // inverts for negative pitch too.
        assertEquals(
            "g_effect_headtracking_fx;position=32767,1280,-640",
            GalaxyBudsSpatialPose.formatPosition(
                GalaxyBudsSpatialEuler(720.0, -10.0, -5.0)
            )
        )
        // NaN / oversized quaternions never pose.
        assertNull(GalaxyBudsSpatialPose.relativeEuler(
            floatArrayOf(Float.NaN, 0f, 0f, 1f), null, false
        ))
        assertNull(GalaxyBudsSpatialPose.relativeEuler(
            floatArrayOf(0f, 0f, 0f, 2f), null, false
        ))
        // Phone fusion path: identity phone + identity
        // buds leaves exactly the head-to-buds constant,
        // a finite non-zero pose (not silently zero).
        val fused = GalaxyBudsSpatialPose.relativeEuler(
            floatArrayOf(0f, 0f, 0f, 1f),
            floatArrayOf(0f, 0f, 0f, 1f),
            role = false
        )!!
        assertTrue(fused.yawDeg.isFinite())
        assertTrue(kotlin.math.abs(fused.yawDeg) > 1.0)
        // Yaw unwrap: crossing +180/-180 accumulates a
        // small positive delta, never a -340 jump.
        val smoother = GalaxyBudsSpatialPose.Smoother()
        smoother.next(
            GalaxyBudsSpatialEuler(170.0, 0.0, 0.0),
            recenterReady = true
        )
        var out = smoother.next(
            GalaxyBudsSpatialEuler(179.0, 0.0, 0.0),
            recenterReady = true
        )
        repeat(6) {
            out = smoother.next(
                GalaxyBudsSpatialEuler(-179.0, 0.0, 0.0),
                recenterReady = true
            )
        }
        assertTrue(out.yawDeg > 0.0 && out.yawDeg < 30.0)
        // Boolean 360 commands refuse non-0/1 values.
        val buds3 = GalaxyBudsModel.BUDS3
        assertTrue(GalaxyBudsCommandPolicy.allows(
            buds3, "spatialAudio", 1))
        assertFalse(GalaxyBudsCommandPolicy.allows(
            buds3, "spatialAudio", 2))
        assertFalse(GalaxyBudsCommandPolicy.allows(
            buds3, "headTracking", -1))
        assertFalse(GalaxyBudsCommandPolicy.allows(
            buds3, "gyroCalibration", 2))
        // Revision-gated models: bare hasFeature is false
        // without ext revision, true at/above the gate.
        assertFalse(GalaxyBudsModel.BUDS_LIVE.hasFeature(
            GalaxyBudsFeature.AUDIO_360))
        assertFalse(GalaxyBudsModel.BUDS_LIVE.hasFeature(
            GalaxyBudsFeature.AUDIO_360, 8))
        assertTrue(GalaxyBudsModel.BUDS_LIVE.hasFeature(
            GalaxyBudsFeature.AUDIO_360, 9))
    }

    @Test fun round616SpatialSensitivityGain() {
        // REA: original gain is 1:1 with EMA alpha 0.5;
        // LiveBridge compensates fusion amplitude loss
        // with a modest 1.15 output gain, alpha unchanged.
        assertEquals(
            1.15, GalaxyBudsSpatialPose.SENSITIVITY_GAIN, 0.0
        )
        val smoother = GalaxyBudsSpatialPose.Smoother()
        smoother.next(
            GalaxyBudsSpatialEuler(0.0, 0.0, 0.0),
            recenterReady = true
        )
        var out = smoother.next(
            GalaxyBudsSpatialEuler(20.0, 10.0, -10.0),
            recenterReady = true
        )
        repeat(12) {
            out = smoother.next(
                GalaxyBudsSpatialEuler(20.0, 10.0, -10.0),
                recenterReady = true
            )
        }
        // Converged pose is the raw angle x 1.15.
        assertEquals(23.0, out.yawDeg, 0.2)
        assertEquals(11.5, out.pitchDeg, 0.2)
        assertEquals(-11.5, out.rollDeg, 0.2)
        // Yaw still held at zero before recenter, gain
        // or not.
        val held = GalaxyBudsSpatialPose.Smoother().next(
            GalaxyBudsSpatialEuler(40.0, 0.0, 0.0),
            recenterReady = false
        )
        assertEquals(0.0, held.yawDeg, 0.001)
    }
}
