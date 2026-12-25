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

    @Test fun watchFeBlackPinnedOthersInferred() {
        // Round 554: Cuong's black Watch FE advertised
        // deviceCode=17201 on device (25/12/2026), pinning
        // 17201 = Black proven. 17202 Pink Gold / 17203
        // Silver are high-confidence inference: Newsroom,
        // store prose and both plugin enums agree on
        // "Black, Pink Gold, Silver".
        val expected = mapOf(
            0x31 to 0xFF2B2D30.toInt(),
            0x32 to 0xFFB76E79.toInt(),
            0x33 to 0xFF8A8F96.toInt()
        )
        for ((variant, colour) in expected) {
            val observation = GalaxyWatchEasySetup.parse(
                bytes(
                    0x01, 0x00, 0x02, 0x00, 0x01, 0x03,
                    0xFF, 0x00, 0x00, 0x43, variant
                )
            )
            assertEquals("Galaxy Watch FE", observation?.modelName)
            assertEquals(
                colour,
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
        // Split-evidence codes stay neutral, never guessed:
        // Watch7 Cream/Silver, Ultra Silver/White, Ring.
        assertNull(GalaxyWatchTheme.deviceCodeColorArgb(17176))
        assertNull(GalaxyWatchTheme.deviceCodeColorArgb(17188))
        assertNull(GalaxyWatchTheme.deviceCodeColorArgb(17198))
        assertNull(GalaxyWatchTheme.deviceCodeColorArgb(17199))
        assertNull(GalaxyWatchTheme.deviceCodeColorArgb(17205))
        assertNull(GalaxyWatchTheme.deviceCodeColorArgb(17206))
        // High-confidence inferred codes (Round 554).
        assertEquals(
            0xFF2B2D30.toInt(),
            GalaxyWatchTheme.deviceCodeColorArgb(17152)
        )
        assertEquals(
            0xFF8A8F96.toInt(),
            GalaxyWatchTheme.deviceCodeColorArgb(17183)
        )
        assertEquals(
            0xFF5A5E63.toInt(),
            GalaxyWatchTheme.deviceCodeColorArgb(17192)
        )
        assertEquals(
            0xFF3E6B4F.toInt(),
            GalaxyWatchTheme.deviceCodeColorArgb(17197)
        )
        assertEquals(
            0xFF5A5E63.toInt(),
            GalaxyWatchTheme.deviceCodeColorArgb(17204)
        )
        assertEquals(
            0xFF31577F.toInt(),
            GalaxyWatchTheme.deviceCodeColorArgb(17207)
        )
        assertEquals(
            0xFF4A4D52.toInt(),
            GalaxyWatchTheme.deviceCodeColorArgb(17208)
        )
        assertEquals(
            0xFF2B2D30.toInt(),
            GalaxyWatchTheme.deviceCodeColorArgb(17210)
        )
        assertEquals(
            0xFF9AA0A6.toInt(),
            GalaxyWatchTheme.deviceCodeColorArgb(17211)
        )
    }

    @Test fun serverCatalogCodesAreModelKnownColourUnknown() {
        // Samsung Cloud catalog (group 33) codes missing from
        // watchmanager's built-in map, plus its 17185 fix.
        // Model is proven. Colour: 17192 Gray and 17207
        // Titanium Blue are Round 554 high-confidence
        // inference; the rest stay neutral.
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
        }
        assertNull(GalaxyWatchTheme.deviceCodeColorArgb(17185))
        assertNull(GalaxyWatchTheme.deviceCodeColorArgb(17191))
        assertNull(GalaxyWatchTheme.deviceCodeColorArgb(17193))
        assertNull(GalaxyWatchTheme.deviceCodeColorArgb(17194))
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
        // parse; 17201 Black proven, 17202/17203 inferred.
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
            assertEquals(
                when (code) {
                    17201 -> 0xFF2B2D30.toInt()
                    17202 -> 0xFFB76E79.toInt()
                    else -> 0xFF8A8F96.toInt()
                },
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
