package com.kakao.taxi.liveupdate

import java.util.Locale

/**
 * Noise-control modes across the whole Galaxy Buds line (round 152).
 *
 * [code] is the value in the SPP noise-control messages
 * (NOISE_CONTROLS / NOISE_CONTROLS_UPDATE and byte 12 of the extended
 * status), as documented by the GalaxyBudsClient project. Legacy
 * models that predate the unified noise-control message map their
 * single ambient/ANC toggle onto these same modes.
 */
internal enum class GalaxyBudsNoiseMode(val code: Int) {
    OFF(0),
    ANC(1),
    AMBIENT(2),
    ADAPTIVE(3);

    companion object {
        fun fromCode(code: Int?): GalaxyBudsNoiseMode? =
            entries.firstOrNull { it.code == code }
    }
}

/**
 * Round 319: one stale-frame / cooldown policy for both
 * surfaces (Galaxy Buds home and Now Bar), kept pure so the
 * full switch matrix is unit-testable.
 *
 * A frame matching the in-flight command is the newest truth
 * and must win over the previous command's ACK guard: after
 * ANC was ACK-confirmed, the 5s guard still said ANC, so the
 * buds' own OFF report for the next switch was swallowed as
 * "stale", the cache stayed ANC and Now Bar kept showing ANC
 * (stuck at the 87% hold, then reverting) while Galaxy Buds
 * home's optimistic slider already showed Tắt. The guard only
 * arbitrates when no command is in flight.
 */
internal object GalaxyBudsNoiseFramePolicy {
    fun isStale(
        reported: GalaxyBudsNoiseMode,
        pendingMode: GalaxyBudsNoiseMode?,
        ackGuardMode: GalaxyBudsNoiseMode?
    ): Boolean = when {
        pendingMode != null -> reported != pendingMode
        ackGuardMode != null -> reported != ackGuardMode
        else -> false
    }

    /**
     * Rest interval between switches (Samsung): taps inside
     * [cooldownMs] of the accepted tap are ignored on either
     * surface; a duplicate tap on the mode already switching
     * stays rested until that switch resolves.
     */
    fun cooldownRemainingMs(
        lastTapAtElapsedMs: Long?,
        nowElapsedMs: Long,
        cooldownMs: Long,
        duplicateTarget: Boolean
    ): Long {
        val lastTapAt = lastTapAtElapsedMs ?: return 0L
        val remaining = cooldownMs - (nowElapsedMs - lastTapAt)
        return if (duplicateTarget) {
            remaining.coerceAtLeast(1L)
        } else {
            remaining.coerceAtLeast(0L)
        }
    }
}

/**
 * Round 329: one noise-slider geometry for Galaxy Buds home
 * and Now Bar, back to the Round 327 fixed span for every
 * mode count (no per-count auto spacing). Only tweak from
 * Round 327: edge inset 34dp -> 38dp, so the span is just
 * 8dp shorter, matching the slightly bigger 48dp circles.
 */
internal object GalaxyBudsNoiseSliderGeometry {
    const val EDGE_INSET_DP = 38f

    fun centersDp(widthDp: Float, modeCount: Int): List<Float> {
        require(widthDp >= 0f) { "widthDp must not be negative" }
        require(modeCount in 1..4) { "modeCount must be in 1..4" }
        if (modeCount == 1) return listOf(widthDp / 2f)
        val edgeInset = minOf(EDGE_INSET_DP, widthDp / 4f)
        val spacing = (widthDp - 2f * edgeInset) / (modeCount - 1)
        return List(modeCount) { index -> edgeInset + index * spacing }
    }
}

/**
 * Round 322: Now Bar is a notification, not a Flutter surface.
 * Android rate-limits notification enqueueing (about five
 * updates per second per package) and silently drops excess
 * updates. The old 60-120Hz bitmap flipbook therefore lost
 * intermediate and, critically, final confirmed frames; the
 * signature cache then believed that final state had posted,
 * so nothing repainted it while Galaxy Buds home (local
 * AnimatedContainer) already showed the real mode. Capsule
 * posts are coalesced to a safe cadence and the latest state
 * is always trailed after the window.
 */
internal object GalaxyBudsCapsulePostPolicy {
    const val MIN_POST_INTERVAL_MS = 250L

    enum class Decision { POST, DEFER, DEDUPE }

    fun decision(
        lastPostAtElapsedMs: Long?,
        nowElapsedMs: Long,
        signatureChanged: Boolean,
        forceRepost: Boolean = false
    ): Decision = when {
        !signatureChanged && !forceRepost -> Decision.DEDUPE
        lastPostAtElapsedMs == null -> Decision.POST
        nowElapsedMs - lastPostAtElapsedMs >= MIN_POST_INTERVAL_MS ->
            Decision.POST
        else -> Decision.DEFER
    }

    fun delayRemainingMs(
        lastPostAtElapsedMs: Long?,
        nowElapsedMs: Long
    ): Long {
        val last = lastPostAtElapsedMs ?: return 0L
        return (MIN_POST_INTERVAL_MS - (nowElapsedMs - last))
            .coerceAtLeast(0L)
    }
}

/**
 * Round 320: an earbud dropped into the open case must show
 * its white bolt and % beside the case % at once. The old
 * parse only kept a charging earbud's level when the other
 * earbud was NOT charging, so both earbuds in the open case
 * vanished and Now Bar showed case % alone; and a plain
 * status frame arriving before the charging byte settled
 * hid the in-case earbud the same way. Placement in-case
 * (3/4) with a real SPP level below full is charging in the
 * open case; the level itself is always the SPP raw level,
 * never BLE, so no stale percent can return. A closed lid
 * still hides everything via lidClosed in mergeInto.
 */
internal object GalaxyBudsChargingPolicy {
    fun isCharging(
        chargingByteFlag: Boolean,
        placement: Int?,
        level: Int?
    ): Boolean = chargingByteFlag ||
        (placement in 3..4 && level != null && level in 1..99)

    fun showsLevel(
        wornLevel: Int?,
        charging: Boolean,
        placement: Int?
    ): Boolean = wornLevel != null || charging ||
        placement in 3..4

    // Round 321: case % follows the open case holding an
    // earbud, not the charging flags. A full (100%) in-case
    // earbud derives no charging, so the old merge rule
    // "both levels shown and neither charging hides case"
    // dropped case % exactly when the in-case earbud was
    // full, beside a worn earbud or with both inside.
    // Both worn means neither in case, so case still hides.
    fun showsCaseLevel(
        inCaseLeft: Boolean,
        inCaseRight: Boolean,
        batteryLeft: Int?,
        batteryRight: Int?
    ): Boolean = (inCaseLeft || inCaseRight) &&
        (batteryLeft != null || batteryRight != null)

    // Round 325 (owner report): one earbud charging in the
    // open case flickered on Now Bar, then charging earbud +
    // case hid although the lid was never closed. BLE
    // advertisements go sparse once an earbud settles in the
    // open case, and the LE twin ACL drops on its own; the
    // Round 304 watchdog read both as a closed lid, the next
    // SPP frame reopened it, and the cycle flickered until a
    // false close stuck. Neither signal proves a closed lid
    // while the SPP session is alive: its status frames are
    // authoritative, and a real lid close shows there as the
    // in-case earbud vanishing. Only with no live session may
    // long BLE silence close the case.
    fun shouldMarkCaseClosed(
        sessionAlive: Boolean,
        bleSilenceMs: Long
    ): Boolean = !sessionAlive && bleSilenceMs >= 2_500L
}

/**
 * User-facing Galaxy Buds features (Round 286). The home UI is
 * driven only by this catalog: a feature a model does not list
 * is hidden, never shown as a dead button. UNKNOWN lists only
 * About because guessing capabilities for an unidentified pair
 * would show controls its firmware may not have.
 */
internal enum class GalaxyBudsFeature {
    NOISE_CONTROL,
    EQUALIZER,
    CUSTOM_EQUALIZER,
    TOUCH_CONTROLS,
    IN_EAR_DETECTION,
    FIND_EARBUDS,
    AUDIO,
    GAMING_MODE,
    NOTIFICATIONS,
    EARBUD_LIGHTS,
    FIT_TEST,
    SEAMLESS_CONNECTION,
    VOICE_CONTROLS,
    TIPS,
    ABOUT
}

private val BUDS_BASE_FEATURES = setOf(
    GalaxyBudsFeature.NOISE_CONTROL,
    GalaxyBudsFeature.EQUALIZER,
    GalaxyBudsFeature.TOUCH_CONTROLS,
    GalaxyBudsFeature.IN_EAR_DETECTION,
    GalaxyBudsFeature.FIND_EARBUDS,
    GalaxyBudsFeature.NOTIFICATIONS,
    GalaxyBudsFeature.ABOUT
)
private val BUDS_GAMING_FEATURES =
    BUDS_BASE_FEATURES + GalaxyBudsFeature.GAMING_MODE
private val BUDS_AUDIO_FEATURES =
    BUDS_GAMING_FEATURES + GalaxyBudsFeature.AUDIO
private val BUDS_CUSTOM_EQ_FEATURES =
    BUDS_AUDIO_FEATURES + GalaxyBudsFeature.CUSTOM_EQUALIZER
// Round 295 REA (jellymgr): seamless, voice-controls entry
// and tips are proven for Buds3. Earbud lights are absent
// from the Buds3 manager and unproven elsewhere, so no
// model lists them (no fake button).
//
// Round 333: FIT_TEST is NOT a Buds3 feature. jellymgr
// ships FitTestActivity (msg 157 [1/0], result 158) because
// it also manages Buds3 Pro, and Samsung states the earbud
// fit test is not available for the open-type Buds3, only
// Buds3 Pro / Buds3 FE. Device log 21/12/2026 proved it:
// 157 written twice with both earbuds worn and ANC on, no
// ACK (66/157) and no result (158) ever returned, while
// the ANC command itself was ACKed (66 payload 7801).
// Buds2/Buds2 Pro/Buds4 Pro also offer a fit test per
// Samsung, but their manager protocol is unaudited here
// (budsunitemgr has no FitTest class), so they stay off
// until proven (no fake button).
private val BUDS3_FEATURES = BUDS_CUSTOM_EQ_FEATURES + setOf(
    GalaxyBudsFeature.SEAMLESS_CONNECTION,
    GalaxyBudsFeature.VOICE_CONTROLS,
    GalaxyBudsFeature.TIPS
)
private val BUDS3_FIT_TEST_FEATURES =
    BUDS_CUSTOM_EQ_FEATURES + GalaxyBudsFeature.FIT_TEST

/** How a model accepts a noise-mode command over SPP. */
internal enum class GalaxyBudsNoiseCommand {
    /** Unified NOISE_CONTROLS (120) with the mode code: Buds Pro and later. */
    MODERN,

    /** SET_AMBIENT_MODE (128) with 1/0: Galaxy Buds and Buds+. */
    LEGACY_AMBIENT,

    /** SET_NOISE_REDUCTION (152) with 1/0: Galaxy Buds Live. */
    LEGACY_ANC
}

// Samsung SPP service UUIDs by generation (GalaxyBudsClient).
private const val SPP_LEGACY = "00001102-0000-1000-8000-00805f9b34fd"
private const val SPP_STANDARD = "00001101-0000-1000-8000-00805f9b34fb"
private const val SPP_NEW = "2e73a4ad-332d-41fc-90e2-16bef06523f2"

private val ANC_AMBIENT_OFF = listOf(
    GalaxyBudsNoiseMode.ANC,
    GalaxyBudsNoiseMode.AMBIENT,
    GalaxyBudsNoiseMode.OFF
)
private val ANC_ADAPTIVE_AMBIENT_OFF = listOf(
    GalaxyBudsNoiseMode.ANC,
    GalaxyBudsNoiseMode.ADAPTIVE,
    GalaxyBudsNoiseMode.AMBIENT,
    GalaxyBudsNoiseMode.OFF
)

/**
 * Every Galaxy Buds model Samsung has shipped, with the noise modes
 * its own settings page offers, the SPP service UUID its manager
 * channel listens on, and the frame format it speaks.
 *
 * Mode sets follow Samsung's manuals, not just the protocol: the
 * open-fit Buds3 exposes ANC on/off only (no ambient/adaptive in its
 * settings), while Buds3 Pro / Buds4 / Buds4 Pro add ambient and
 * adaptive, the sealed models (Buds Pro, Buds2, Buds2 Pro, Buds FE,
 * Buds Core, Buds3 FE) offer ANC + ambient, Buds Live is ANC-only,
 * and the original Buds / Buds+ are ambient-only.
 */
internal enum class GalaxyBudsModel(
    val displayName: String,
    /** Modes in segment order, most isolating first. */
    val noiseModes: List<GalaxyBudsNoiseMode>,
    val sppUuid: String,
    val noiseCommand: GalaxyBudsNoiseCommand,
    /** Original Buds: 0xFE/0xEE frames with a type+size header. */
    val legacyFrame: Boolean = false,
    /** Original Buds never reports a case battery. */
    val reportsCaseBattery: Boolean = true,
    /** Bluetooth-name fragments, matched most-specific model first. */
    val nameFragments: List<String> = emptyList(),
    /** Samsung device IDs (colour variants) from the SPP service UUID. */
    val deviceIds: Set<Int> = emptySet(),
    /** Round 300: proven device-ID -> colour name. Only IDs
     * with evidence are listed (GalaxyBudsClient DeviceIds:
     * Buds FE 330 Graphite/331 White, Buds3 333 Silver/334
     * White, Buds3 Pro 340 Silver/341 White; jellymgr REA
     * has getEarBudsColorCode/COLOR_SILVER/home_image_silver).
     * Unlisted IDs stay unknown, never guessed. */
    val colorByDeviceId: Map<Int, String> = emptyMap(),
    /** Round 278: 9-band custom EQ (Buds3 generation and later,
     * GalaxyBudsClient PR #722). Pre-Buds3 models and Buds Core
     * are presets-only; UNKNOWN stays off (never guess). */
    val supportsCustomEq: Boolean = false,
    /** Round 286 capability catalog driving the Buds home UI. */
    val features: Set<GalaxyBudsFeature> = BUDS_BASE_FEATURES
) {
    BUDS(
        displayName = "Galaxy Buds",
        noiseModes = listOf(GalaxyBudsNoiseMode.AMBIENT, GalaxyBudsNoiseMode.OFF),
        sppUuid = SPP_LEGACY,
        noiseCommand = GalaxyBudsNoiseCommand.LEGACY_AMBIENT,
        legacyFrame = true,
        reportsCaseBattery = false,
        nameFragments = listOf("galaxy buds (", "galaxy buds"),
        deviceIds = setOf(257, 14336)
    ),
    BUDS_PLUS(
        displayName = "Galaxy Buds+",
        noiseModes = listOf(GalaxyBudsNoiseMode.AMBIENT, GalaxyBudsNoiseMode.OFF),
        sppUuid = SPP_STANDARD,
        noiseCommand = GalaxyBudsNoiseCommand.LEGACY_AMBIENT,
        nameFragments = listOf("buds+", "buds plus"),
        deviceIds = (258..266).toSet(),
        features = BUDS_GAMING_FEATURES
    ),
    BUDS_LIVE(
        displayName = "Galaxy Buds Live",
        noiseModes = listOf(GalaxyBudsNoiseMode.ANC, GalaxyBudsNoiseMode.OFF),
        sppUuid = SPP_STANDARD,
        noiseCommand = GalaxyBudsNoiseCommand.LEGACY_ANC,
        nameFragments = listOf("buds live"),
        deviceIds = (278..284).toSet(),
        features = BUDS_GAMING_FEATURES
    ),
    BUDS_PRO(
        displayName = "Galaxy Buds Pro",
        noiseModes = ANC_AMBIENT_OFF,
        sppUuid = SPP_STANDARD,
        noiseCommand = GalaxyBudsNoiseCommand.MODERN,
        // "buds pro" alone would also match Pixel Buds Pro.
        nameFragments = listOf("galaxy buds pro"),
        deviceIds = (298..301).toSet(),
        features = BUDS_AUDIO_FEATURES
    ),
    BUDS2(
        displayName = "Galaxy Buds2",
        noiseModes = ANC_AMBIENT_OFF,
        sppUuid = SPP_NEW,
        noiseCommand = GalaxyBudsNoiseCommand.MODERN,
        nameFragments = listOf("buds2"),
        deviceIds = (313..321).toSet() + 14337,
        features = BUDS_GAMING_FEATURES
    ),
    BUDS2_PRO(
        displayName = "Galaxy Buds2 Pro",
        noiseModes = ANC_AMBIENT_OFF,
        sppUuid = SPP_NEW,
        noiseCommand = GalaxyBudsNoiseCommand.MODERN,
        nameFragments = listOf("buds2 pro"),
        deviceIds = (325..328).toSet(),
        features = BUDS_AUDIO_FEATURES
    ),
    BUDS_FE(
        displayName = "Galaxy Buds FE",
        noiseModes = ANC_AMBIENT_OFF,
        sppUuid = SPP_NEW,
        noiseCommand = GalaxyBudsNoiseCommand.MODERN,
        nameFragments = listOf("buds fe"),
        deviceIds = setOf(330, 331),
        colorByDeviceId = mapOf(330 to "Graphite", 331 to "White"),
        features = BUDS_GAMING_FEATURES
    ),
    BUDS_CORE(
        displayName = "Galaxy Buds Core",
        noiseModes = ANC_AMBIENT_OFF,
        sppUuid = SPP_NEW,
        noiseCommand = GalaxyBudsNoiseCommand.MODERN,
        nameFragments = listOf("buds core"),
        deviceIds = setOf(322, 323),
        features = BUDS_GAMING_FEATURES
    ),
    BUDS3(
        displayName = "Galaxy Buds3",
        noiseModes = listOf(GalaxyBudsNoiseMode.ANC, GalaxyBudsNoiseMode.OFF),
        sppUuid = SPP_NEW,
        noiseCommand = GalaxyBudsNoiseCommand.MODERN,
        nameFragments = listOf("buds3"),
        deviceIds = setOf(333, 334),
        colorByDeviceId = mapOf(333 to "Silver", 334 to "White"),
        supportsCustomEq = true,
        features = BUDS3_FEATURES
    ),
    BUDS3_PRO(
        displayName = "Galaxy Buds3 Pro",
        noiseModes = ANC_ADAPTIVE_AMBIENT_OFF,
        sppUuid = SPP_NEW,
        noiseCommand = GalaxyBudsNoiseCommand.MODERN,
        nameFragments = listOf("buds3 pro"),
        deviceIds = setOf(340, 341),
        colorByDeviceId = mapOf(340 to "Silver", 341 to "White"),
        supportsCustomEq = true,
        features = BUDS3_FIT_TEST_FEATURES
    ),
    BUDS3_FE(
        displayName = "Galaxy Buds3 FE",
        noiseModes = ANC_AMBIENT_OFF,
        sppUuid = SPP_NEW,
        noiseCommand = GalaxyBudsNoiseCommand.MODERN,
        nameFragments = listOf("buds3 fe"),
        deviceIds = setOf(347, 348),
        supportsCustomEq = true,
        features = BUDS3_FIT_TEST_FEATURES
    ),
    BUDS4(
        displayName = "Galaxy Buds4",
        noiseModes = ANC_ADAPTIVE_AMBIENT_OFF,
        sppUuid = SPP_NEW,
        noiseCommand = GalaxyBudsNoiseCommand.MODERN,
        nameFragments = listOf("buds4"),
        deviceIds = setOf(355, 356),
        supportsCustomEq = true,
        features = BUDS_CUSTOM_EQ_FEATURES
    ),
    BUDS4_PRO(
        displayName = "Galaxy Buds4 Pro",
        noiseModes = ANC_ADAPTIVE_AMBIENT_OFF,
        sppUuid = SPP_NEW,
        noiseCommand = GalaxyBudsNoiseCommand.MODERN,
        nameFragments = listOf("buds4 pro"),
        deviceIds = (359..361).toSet(),
        supportsCustomEq = true,
        features = BUDS_CUSTOM_EQ_FEATURES
    ),

    /**
     * A buds-shaped device whose exact model could not be read
     * (renamed pair, future model). Assumes the modern SPP channel
     * and the full mode set; the segment still only ever shows the
     * mode the buds themselves report as current, and a mode the
     * firmware does not have simply goes unacknowledged.
     */
    UNKNOWN(
        displayName = "Galaxy Buds",
        noiseModes = ANC_ADAPTIVE_AMBIENT_OFF,
        sppUuid = SPP_NEW,
        noiseCommand = GalaxyBudsNoiseCommand.MODERN,
        features = setOf(
            GalaxyBudsFeature.NOISE_CONTROL,
            GalaxyBudsFeature.ABOUT
        )
    );

    companion object {
        // Exposed for tests / callers checking the modern channel.
        const val SPP_LEGACY_UUID = SPP_LEGACY
        const val SPP_STANDARD_UUID = SPP_STANDARD
        const val SPP_NEW_UUID = SPP_NEW

        // Renamable models (>= Buds2) advertise a device-ID service
        // UUID: this prefix plus the 16-bit Samsung device ID, so
        // the model survives a rename that hides it from the name.
        private const val DEVICE_ID_UUID_PREFIX = "d908aab5-7a90-4cbe-8641-86a553db"

        // Most specific first, so "Buds3 Pro" never matches Buds3
        // and "Buds2 Pro" never matches Buds2.
        private val BY_NAME = listOf(
            BUDS4_PRO, BUDS3_PRO, BUDS2_PRO, BUDS3_FE, BUDS_FE,
            BUDS_CORE, BUDS_LIVE, BUDS_PLUS, BUDS_PRO,
            BUDS4, BUDS3, BUDS2, BUDS
        )

        /**
         * Identifies the model from the raw Bluetooth name and the
         * advertised service UUIDs. Returns null when neither says
         * this is a Galaxy Buds at all.
         */
        fun detect(name: String?, serviceUuids: Collection<String>): GalaxyBudsModel? =
            detectIdentity(name, serviceUuids)?.model

        /** Round 300: model + colour. Colour comes only from
         * the device-ID service UUID (Samsung colour variant);
         * name/SPP-only detection leaves colour null. */
        fun detectIdentity(
            name: String?,
            serviceUuids: Collection<String>
        ): GalaxyBudsIdentity? {
            val uuids = serviceUuids.map { it.lowercase(Locale.ROOT) }
            fromDeviceIdUuid(uuids)?.let { return it }
            val normalized = name?.lowercase(Locale.ROOT).orEmpty()
            BY_NAME.firstOrNull { model ->
                model.nameFragments.any { normalized.contains(it) }
            }?.let { return GalaxyBudsIdentity(it, null, null) }
            // Samsung SPP channel present but no readable model:
            // a renamed or future pair on the modern channel.
            if (SPP_NEW in uuids || SPP_STANDARD in uuids || SPP_LEGACY in uuids) {
                return GalaxyBudsIdentity(UNKNOWN, null, null)
            }
            return null
        }

        private fun fromDeviceIdUuid(
            uuids: List<String>
        ): GalaxyBudsIdentity? {
            for (uuid in uuids) {
                if (!uuid.startsWith(DEVICE_ID_UUID_PREFIX)) continue
                val suffix = uuid.removePrefix(DEVICE_ID_UUID_PREFIX)
                val raw = suffix.toIntOrNull(16) ?: continue
                // The ID is a 16-bit value; accept either byte order
                // and only when it lands on a known device ID.
                val swapped = ((raw and 0xFF) shl 8) or (raw shr 8)
                for (id in listOf(raw, swapped)) {
                    entries.firstOrNull { id in it.deviceIds }?.let { model ->
                        return GalaxyBudsIdentity(
                            model, model.colorByDeviceId[id], id
                        )
                    }
                }
            }
            return null
        }
    }
}

/** Round 300: detected model plus proven colour, if any. */
internal data class GalaxyBudsIdentity(
    val model: GalaxyBudsModel,
    val colorName: String?,
    val deviceId: Int?
)
