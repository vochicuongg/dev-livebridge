package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GalaxyWatchEasySetupTest {

    private fun bytes(vararg values: Int): ByteArray =
        ByteArray(values.size) { values[it].toByte() }

    @Test fun watchMfFrameParsesDeviceCode() {
        // Public Easy Setup watch frame: header bytes plus
        // variant byte; 0x43 0x01 = 17153 Watch4 Classic.
        val observation = GalaxyWatchEasySetup.parse(
            bytes(
                0x01, 0x00, 0x02, 0x00, 0x01, 0x01,
                0xFF, 0x00, 0x00, 0x43, 0x01, 0x21, 0x05
            )
        )
        assertEquals(17153, observation?.deviceCode)
        assertEquals("Galaxy Watch4 Classic", observation?.modelName)
        assertEquals(1, observation?.purpose)
        assertEquals("watchmf", observation?.frame)
    }

    @Test fun watchFeCodesAreModelKnownColourUnknown() {
        // FE codes 17201-17203 are proven per model, but
        // their Black/Pink Gold/Silver order is not: neutral.
        for (variant in listOf(0x31, 0x32, 0x33)) {
            val observation = GalaxyWatchEasySetup.parse(
                bytes(
                    0x01, 0x00, 0x02, 0x00, 0x01, 0x02,
                    0xFF, 0x00, 0x00, 0x43, variant
                )
            )
            assertEquals("Galaxy Watch FE", observation?.modelName)
            assertNull(
                GalaxyWatchTheme.deviceCodeColorArgb(
                    observation!!.deviceCode
                )
            )
        }
    }

    @Test fun provenSubsetColours() {
        assertEquals(
            0xFF9AA0A6.toInt(),
            GalaxyWatchTheme.deviceCodeColorArgb(17153)
        )
        assertEquals(
            0xFF2B2D30.toInt(),
            GalaxyWatchTheme.deviceCodeColorArgb(17159)
        )
        assertEquals(
            0xFF4A4D52.toInt(),
            GalaxyWatchTheme.deviceCodeColorArgb(17179)
        )
        // Conflicting/unlabelled codes stay neutral.
        assertNull(GalaxyWatchTheme.deviceCodeColorArgb(17152))
        assertNull(GalaxyWatchTheme.deviceCodeColorArgb(17176))
        assertNull(GalaxyWatchTheme.deviceCodeColorArgb(17197))
        assertNull(GalaxyWatchTheme.deviceCodeColorArgb(17208))
    }

    @Test fun serverCatalogCodesAreModelKnownColourUnknown() {
        // Samsung Cloud catalog (group 33) codes missing from
        // watchmanager's built-in map, plus its 17185 fix.
        // Model is proven; colour order is not: neutral.
        val expected = mapOf(
            17185 to "Galaxy Watch6 Classic",
            17191 to "Galaxy Ring",
            17192 to "Galaxy Fit3",
            17193 to "Galaxy Fit3",
            17194 to "Galaxy Fit3",
            17207 to "Galaxy Watch Ultra"
        )
        for ((code, model) in expected) {
            assertEquals(model, GalaxyWatchEasySetup.modelName(code))
            assertNull(GalaxyWatchTheme.deviceCodeColorArgb(code))
        }
        // Unassigned gaps stay unknown, never guessed.
        for (gap in listOf(17178, 17195, 17196, 17200, 17212)) {
            assertNull(GalaxyWatchEasySetup.modelName(gap))
        }
    }

    @Test fun ssLeFrameParsesAssocDeviceCode() {
        // Type 3, features device(0x04)+assoc(0x10):
        // device field 6B (category 33, icon 0x31, ...),
        // assoc length then deviceId 0x4331 = FE.
        val observation = GalaxyWatchEasySetup.parse(
            bytes(
                0x00, 0x09, 0x00, 0x02, 0x14,
                0x21, 0x31, 0x00, 0x00, 0x00, 0x00,
                0x05, 0x43, 0x31, 0x00, 0x00, 0x00
            )
        )
        assertEquals(17201, observation?.deviceCode)
        assertEquals(0x31, observation?.iconIndex)
        assertEquals("ss-le", observation?.frame)
    }

    @Test fun budsPayloadIsNotAWatch() {
        assertNull(
            GalaxyWatchEasySetup.parse(
                bytes(
                    0x42, 0x09, 0x81, 0x02, 0x14, 0x15,
                    0x03, 0x21, 0x01, 0x00, 0x00, 0x43, 0x01
                )
            )
        )
        assertNull(GalaxyWatchEasySetup.parse(null))
        assertNull(GalaxyWatchEasySetup.parse(bytes(0x01, 0x02)))
    }

    @Test fun deviceCodeFromSdpUuidTail() {
        // Round 550: SDP/GATT device-ID UUID tail is the
        // deviceCode, readable while connected. FE codes
        // parse; colour order still unproven, so neutral.
        for ((tail, code) in listOf(
            "4331" to 17201, "4332" to 17202, "4333" to 17203
        )) {
            assertEquals(
                code,
                GalaxyWatchEasySetup.deviceCodeFromServiceUuids(
                    listOf(
                        "0000111e-0000-1000-8000-00805f9b34fb",
                        "d908aab5-7a90-4cbe-8641-86a553db$tail"
                    )
                )
            )
            assertNull(
                GalaxyWatchTheme.deviceCodeColorArgb(code)
            )
        }
        // Byte-swapped tail lands on the same known code.
        assertEquals(
            17201,
            GalaxyWatchEasySetup.deviceCodeFromServiceUuids(
                listOf("d908aab5-7a90-4cbe-8641-86a553db3143")
            )
        )
        // Proven subset colour flows from an SDP code too.
        assertEquals(
            17179,
            GalaxyWatchEasySetup.deviceCodeFromServiceUuids(
                listOf("D908AAB5-7A90-4CBE-8641-86A553DB431B")
            )
        )
        // Buds device-ID UUID (small code) is never a watch,
        // and unrelated UUIDs yield nothing.
        assertNull(
            GalaxyWatchEasySetup.deviceCodeFromServiceUuids(
                listOf("d908aab5-7a90-4cbe-8641-86a553db0165")
            )
        )
        assertNull(
            GalaxyWatchEasySetup.deviceCodeFromServiceUuids(
                listOf("0000180a-0000-1000-8000-00805f9b34fb")
            )
        )
        assertNull(
            GalaxyWatchEasySetup.deviceCodeFromServiceUuids(
                emptyList()
            )
        )
    }

    @Test fun chooseObservationMatchingRules() {
        val fe = GalaxyWatchEasySetup.Observation(
            deviceCode = 17201,
            modelName = "Galaxy Watch FE",
            purpose = 2,
            iconIndex = null,
            frame = "watchmf",
            address = "AA:BB",
            advertisedName = null,
            rssi = -60,
            atElapsedMs = 1_000L
        )
        // Exact address always matches.
        assertEquals(
            fe,
            GalaxyWatchEasySetup.chooseObservation(
                listOf(fe), "AA:BB", "Watch FE của Chí Cường",
                allowModelFallback = false, nowElapsedMs = 2_000L
            )
        )
        // Single bonded watch + same model + fresh + strong.
        assertEquals(
            fe,
            GalaxyWatchEasySetup.chooseObservation(
                listOf(fe), "CC:DD", "Galaxy Watch FE (G0RV)",
                allowModelFallback = true, nowElapsedMs = 2_000L
            )
        )
        // Round 552: persisted code matches forever under
        // single-watch fallback, age/RSSI do not expire it.
        val persisted = fe.copy(
            frame = "persisted", rssi = 0, atElapsedMs = 0L
        )
        assertEquals(
            persisted,
            GalaxyWatchEasySetup.chooseObservation(
                listOf(persisted), "CC:DD", "Watch FE của Chí Cường",
                allowModelFallback = true,
                nowElapsedMs = 999_999_999L
            )
        )
        // No fallback permission: neighbour stays unmatched.
        assertNull(
            GalaxyWatchEasySetup.chooseObservation(
                listOf(fe), "CC:DD", "Galaxy Watch FE (G0RV)",
                allowModelFallback = false, nowElapsedMs = 2_000L
            )
        )
        // Stale observation does not match by model.
        assertNull(
            GalaxyWatchEasySetup.chooseObservation(
                listOf(fe), "CC:DD", "Galaxy Watch FE (G0RV)",
                allowModelFallback = true,
                nowElapsedMs = 1_000L + 16 * 60_000L
            )
        )
    }
}
