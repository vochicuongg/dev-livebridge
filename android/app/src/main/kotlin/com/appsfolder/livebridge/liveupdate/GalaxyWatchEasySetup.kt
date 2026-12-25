package com.kakao.taxi.liveupdate

import java.util.Locale

/**
 * Round 549: Galaxy Watch Easy Setup deviceCode.
 *
 * REA of watchmanager 2.2.72.26092361 (docs/rea-watch-color.md):
 * a Watch advertises Samsung manufacturer data (company
 * 0x0075) that Galaxy Wearable parses two ways, both fed the
 * same bytes with a 4-byte AD header prepended
 * (ManufacturerUtil.addHeaderFromScanResult). Offsets below
 * are into the payload Android returns from
 * ScanRecord.getManufacturerSpecificData(0x0075), i.e. the
 * watchmanager offsets minus that header:
 *
 * WatchMFFormat (Wear OS watches):
 *   [0]=1 version, [1]=0, [2]=2 service, [3]=0,
 *   [4]=1 plugin, [5]=purpose (1=setup, else auto-connect),
 *   [6]=type (0xFF = deviceId present), [9..10]=deviceId
 *   big-endian, [11]=category, [12]=OS version.
 * SamsungMFFormat SS_LE (type 3):
 *   [1]=9, [3]=2, [4]=feature bits; fields follow from [5]
 *   in bit order (packet 1B, proximity 2B, device 6B =
 *   category/iconIndex/status/..., connectivity 18B,
 *   associated-service-data: length byte then the same
 *   2-byte deviceId). Old type 1: [1]=0, [2]=2,
 *   deviceId at [3..4]. BR/EDR type 2: [1]=9, [3]=0,
 *   category [6], iconIndex [7], deviceId after the
 *   associated-data length byte at [27].
 *
 * WearableDevice.convertByteToInt makes the deviceCode
 * (deviceId[0]<<8)|deviceId[1]; the built-in DeviceNameManager
 * map (b7.d) keys it to a model name only - watchmanager
 * itself never decodes a colour from it. The low byte is a
 * per-variant index (model + size + case colour): e.g.
 * 0x4301..0x4303 are Watch4 Classic variants, 0x4331..0x4333
 * are the three Watch FE codes. Colour order is only proven
 * where the public Easy Setup catalog labels (scraped popup
 * names) agree with Samsung's model map; those codes live in
 * GalaxyWatchTheme.deviceCodeColorArgb, plus FE 17201 =
 * Black pinned by Cuong's black FE log (Round 554). Every
 * other code - 17202/17203, Watch7/8/Ultra included -
 * stays neutral and is logged raw so one device test can
 * pin it. No guessing.
 */
internal object GalaxyWatchEasySetup {

    internal data class Observation(
        val deviceCode: Int,
        val modelName: String,
        val purpose: Int?,
        val iconIndex: Int?,
        val frame: String,
        val address: String = "",
        val advertisedName: String? = null,
        val rssi: Int = 0,
        val atElapsedMs: Long = 0L,
        // Round 556: seen inside the capture window opened
        // by this owner's Watch ACL disconnect/reconnect or
        // pairing, so it can be trusted even when the Watch
        // was renamed and its name no longer says the model.
        val capturedInWindow: Boolean = false
    )

    // Union of watchmanager's built-in DeviceNameManager map
    // (b7.d) and Samsung's Cloud device-name catalog
    // (api.samsungcloud.com group 33, fetched 25/12/2026;
    // full catalog in docs/rea-watch-color.md). Neither is a
    // superset: the server alone has 17191 Ring, 17192-17194
    // Fit3 and 17207 Ultra, and it corrects 17185 to Watch6
    // Classic (built-in map wrongly says Golf). Watch/ring/
    // fit codes only; Buds codes (257..371) are deliberately
    // absent so a Buds advertisement can never be read as a
    // watch. Model per code is Samsung-proven; size/colour
    // order is not, except the labelled subset in
    // GalaxyWatchTheme.
    private val MODEL_NAMES: Map<Int, String> = buildMap {
        fun put(name: String, vararg codes: Int) =
            codes.forEach { put(it, name) }
        put("Galaxy Watch4 Classic", 17152, 17153, 17154, 17155, 17163)
        put(
            "Galaxy Watch4",
            17156, 17157, 17158, 17159, 17160, 17161, 17162, 17164
        )
        put("Galaxy Watch5", 17169, 17170, 17171, 17172, 17175)
        put("Galaxy Watch5 Pro", 17173, 17174)
        put("Galaxy Watch5 Golf Edition", 17176, 17177)
        put("Galaxy Watch6", 17179, 17180, 17181)
        put("Galaxy Watch6 Classic", 17182, 17183, 17185)
        put("Galaxy Watch6 Golf Edition", 17184)
        put("Galaxy Watch6 TB Edition", 17187)
        put("Galaxy Ring", 17188, 17189, 17190, 17191)
        put("Galaxy Fit3", 17192, 17193, 17194)
        put("Galaxy Watch7", 17197, 17198, 17199)
        put("Galaxy Watch FE", 17201, 17202, 17203)
        put("Galaxy Watch Ultra", 17204, 17205, 17206, 17207)
        put("Galaxy Watch8", 17208, 17209)
        put("Galaxy Watch8 Classic", 17210, 17211)
        put("Galaxy Watch9", 17213, 17214, 17215)
        put("Galaxy Watch Ultra2", 17217, 17218)
        put("Galaxy Fit4", 17220, 17221, 17222)
    }

    fun modelName(deviceCode: Int): String? = MODEL_NAMES[deviceCode]

    // Round 550: the same deviceCode may also ride the
    // Samsung device-ID service UUID (proven for Buds,
    // Round 300; for Watch this is the hypothesis the
    // Round 550 probe logs settle):
    // d908aab5-7a90-4cbe-8641-86a553db + 16-bit code, e.g.
    // ...db4331 = 0x4331 = 17201 Watch FE. Unlike the BLE
    // Easy Setup advertisement - which a bonded watch may
    // only emit while disconnected/pairing - the SDP UUID
    // list is cached by the stack and readable while the
    // watch stays connected (BluetoothDevice.getUuids /
    // fetchUuidsWithSdp), and the same UUID can appear as a
    // GATT service. Accept either byte order, only when it
    // lands on a known Watch/Ring/Fit code, so a Buds UUID
    // (codes 257..371) can never read as a watch.
    private const val DEVICE_ID_UUID_PREFIX =
        "d908aab5-7a90-4cbe-8641-86a553db"

    fun deviceCodeFromServiceUuids(
        serviceUuids: Collection<String>
    ): Int? {
        for (uuid in serviceUuids) {
            val normalized = uuid.lowercase(Locale.ROOT)
            if (!normalized.startsWith(DEVICE_ID_UUID_PREFIX)) {
                continue
            }
            val raw = normalized
                .removePrefix(DEVICE_ID_UUID_PREFIX)
                .toIntOrNull(16) ?: continue
            val swapped = ((raw and 0xFF) shl 8) or (raw shr 8)
            for (code in listOf(raw, swapped)) {
                if (code in MODEL_NAMES) return code
            }
        }
        return null
    }

    /** Observation from a code read off SDP/GATT, not an adv. */
    fun observationFromCode(
        deviceCode: Int,
        frame: String,
        address: String,
        atElapsedMs: Long
    ): Observation? = MODEL_NAMES[deviceCode]?.let { model ->
        Observation(
            deviceCode = deviceCode,
            modelName = model,
            purpose = null,
            iconIndex = null,
            frame = frame,
            address = address,
            atElapsedMs = atElapsedMs
        )
    }

    private fun ByteArray.u8(index: Int): Int =
        this[index].toInt() and 0xFF

    private fun ByteArray.codeAt(index: Int): Int =
        (u8(index) shl 8) or u8(index + 1)

    private fun observation(
        code: Int,
        purpose: Int?,
        iconIndex: Int?,
        frame: String
    ): Observation? = MODEL_NAMES[code]?.let { model ->
        Observation(code, model, purpose, iconIndex, frame)
    }

    /** Parse one 0x0075 manufacturer payload; null if not a watch frame. */
    fun parse(payload: ByteArray?): Observation? {
        if (payload == null || payload.size < 5) return null
        val p = payload
        // WatchMFFormat first: it is the more specific frame
        // and SamsungMFFormat's old-type check ([1]=0,[2]=2)
        // also matches its head.
        if (p.size >= 11 && p.u8(0) == 1 && p.u8(1) == 0 &&
            p.u8(2) == 2 && p.u8(3) == 0 && p.u8(4) == 1 &&
            p.u8(6) == 0xFF
        ) {
            return observation(
                code = p.codeAt(9),
                purpose = p.u8(5),
                iconIndex = null,
                frame = "watchmf"
            )
        }
        // SamsungMFFormat SS_LE, type 3.
        if (p.u8(1) == 9 && p.u8(3) == 2) {
            val features = p.u8(4)
            var offset = 5
            var iconIndex: Int? = null
            if (features and 0x01 != 0) offset += 1
            if (features and 0x02 != 0) offset += 2
            if (features and 0x04 != 0) {
                if (offset + 1 < p.size) iconIndex = p.u8(offset + 1)
                offset += 6
            }
            if (features and 0x08 != 0) offset += 18
            if (features and 0x10 != 0 &&
                offset + 2 < p.size
            ) {
                // Associated service data: length byte, then
                // the 2-byte deviceId.
                return observation(
                    code = p.codeAt(offset + 1),
                    purpose = null,
                    iconIndex = iconIndex,
                    frame = "ss-le"
                )
            }
            return null
        }
        // SamsungMFFormat BR/EDR, type 2.
        if (p.u8(1) == 9 && p.u8(3) == 0 && p.size > 29) {
            val assocLength = p.u8(27)
            if (assocLength > 0 && p.size > 29) {
                return observation(
                    code = p.codeAt(28),
                    purpose = null,
                    iconIndex = p.u8(7),
                    frame = "ss-bredr"
                )
            }
            return null
        }
        // SamsungMFFormat old type 1.
        if (p.u8(1) == 0 && p.u8(2) == 2) {
            return observation(
                code = p.codeAt(3),
                purpose = null,
                iconIndex = null,
                frame = "ss-old"
            )
        }
        return null
    }

    private fun baseName(name: String?): String =
        name.orEmpty()
            .replace(Regex("\\([^)]*\\)"), " ")
            .replace(Regex("(?i)\\bLE\\b"), " ")
            .trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")

    private fun compact(name: String?): String =
        baseName(name).replace(Regex("[^a-z0-9]"), "")

    // Model named by a device name, longest model first so
    // "Galaxy Watch5 Pro" is Pro, never plain Watch5.
    // Spacing is ignored: "Watch 5" and "Watch5" agree.
    private fun namedModel(deviceName: String?): String? {
        val compactName = compact(deviceName)
        if (compactName.isEmpty()) return null
        return MODEL_NAMES.values.distinct()
            .sortedByDescending { compact(it).length }
            .firstOrNull {
                compactName.contains(
                    compact(it.removePrefix("Galaxy "))
                )
            }
    }

    /**
     * Which observation belongs to this bonded watch, if any.
     * Exact address wins, then an advertised-name match, then
     * - only when the caller allows it (exactly one physical
     * watch) - a same-model observation, a persisted code, or
     * a code captured in this owner's disconnect/reconnect
     * window. Round 556: the last two must not require the
     * model in the name, because a renamed Watch5 ("Dong ho
     * cua toi") otherwise stays neutral blue forever even
     * though its code was captured and persisted. A name
     * that identifies a different model still blocks them,
     * and anything else is a neighbour's watch: no colour.
     */
    fun chooseObservation(
        observations: List<Observation>,
        address: String,
        deviceName: String?,
        allowModelFallback: Boolean,
        nowElapsedMs: Long
    ): Observation? {
        observations.firstOrNull { it.address == address }
            ?.let { return it }
        val base = baseName(deviceName)
        if (base.isNotEmpty()) {
            observations.firstOrNull {
                baseName(it.advertisedName) == base
            }?.let { return it }
        }
        if (!allowModelFallback) return null
        val named = namedModel(deviceName)
        return observations
            .filter { observation ->
                val modelAgrees = named == null ||
                    named == observation.modelName
                if (!modelAgrees) return@filter false
                // Round 552: a persisted code was captured
                // from this owner's watch in an earlier
                // disconnect window; age/RSSI do not apply.
                observation.frame == "persisted" ||
                    (nowElapsedMs - observation.atElapsedMs in
                        0..MODEL_FALLBACK_MAX_AGE_MS &&
                        observation.rssi >=
                            MODEL_FALLBACK_MIN_RSSI &&
                        (named == observation.modelName ||
                            observation.capturedInWindow))
            }
            .maxByOrNull { it.atElapsedMs }
    }

    private const val MODEL_FALLBACK_MAX_AGE_MS = 15 * 60_000L
    private const val MODEL_FALLBACK_MIN_RSSI = -85
}
