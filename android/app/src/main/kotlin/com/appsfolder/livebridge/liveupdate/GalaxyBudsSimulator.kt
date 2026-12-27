package com.kakao.taxi.liveupdate

import android.content.Context

/**
 * Round 413: dev-only Galaxy Buds simulator.
 *
 * One fake pair replaces every real Buds entry on the Galaxy
 * Buds home and Now Bar surfaces while enabled, so all 13
 * models (2/3/4 noise buttons, L/R/case part icons, official
 * colour images, per-model feature catalog) can be tested
 * without owning the hardware. It never opens SPP/BLE, never
 * writes a real pair's settings/EQ, and turning it off drops
 * the fake entry so the real scan takes over again.
 */
internal object GalaxyBudsSimulator {
    const val ADDRESS = "SIMULATED-GALAXY-BUDS"
    private const val PREFS = "buds_simulator"

    /** Bundled official-image colours per model (Round 400). */
    val colorsByModel: Map<GalaxyBudsModel, List<String>> = mapOf(
        GalaxyBudsModel.BUDS to
            listOf("Black", "White", "Yellow", "Silver"),
        GalaxyBudsModel.BUDS_PLUS to
            listOf("Black", "White", "Blue", "Red", "Pink"),
        GalaxyBudsModel.BUDS_LIVE to listOf(
            "Mystic Bronze", "Mystic Black", "Mystic White",
            "Mystic Blue", "Mystic Red", "Black Onyx"
        ),
        GalaxyBudsModel.BUDS_PRO to listOf(
            "Phantom Black", "Phantom Silver", "Phantom Violet",
            "Phantom White"
        ),
        GalaxyBudsModel.BUDS2 to listOf(
            "Graphite", "White", "Lavender", "Olive", "Black Onyx"
        ),
        GalaxyBudsModel.BUDS2_PRO to
            listOf("Graphite", "White", "Bora Purple"),
        GalaxyBudsModel.BUDS_FE to listOf("Graphite", "White"),
        GalaxyBudsModel.BUDS_CORE to listOf("Black", "White"),
        GalaxyBudsModel.BUDS3 to listOf("Silver", "White"),
        GalaxyBudsModel.BUDS3_PRO to listOf("Silver", "White"),
        GalaxyBudsModel.BUDS3_FE to listOf("Black", "Gray"),
        GalaxyBudsModel.BUDS4 to listOf("Black", "White"),
        GalaxyBudsModel.BUDS4_PRO to
            listOf("Black", "White", "Pink Gold")
    )

    val models: List<GalaxyBudsModel> = colorsByModel.keys.toList()

    @Volatile var enabled: Boolean = false
        private set
    @Volatile var model: GalaxyBudsModel = GalaxyBudsModel.BUDS3_PRO
        private set
    @Volatile var colorName: String = "Silver"
        private set
    @Volatile var noiseMode: GalaxyBudsNoiseMode =
        GalaxyBudsNoiseMode.ANC
        private set

    private fun prefs(context: Context) =
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context) {
        val p = prefs(context)
        enabled = p.getBoolean("enabled", false)
        model = GalaxyBudsModel.entries.firstOrNull {
            it.name == p.getString("model", null)
        }?.takeIf { it in colorsByModel } ?: GalaxyBudsModel.BUDS3_PRO
        colorName = p.getString("color", null)
            ?.takeIf { it in colorsByModel.getValue(model) }
            ?: colorsByModel.getValue(model).first()
        noiseMode = GalaxyBudsNoiseMode.entries.firstOrNull {
            it.name == p.getString("noiseMode", null)
        }?.takeIf { it in model.noiseModes }
            // Round 414: noiseModes is display order now;
            // keep ANC as the simulator default mode.
            ?: model.noiseModes.firstOrNull {
                it == GalaxyBudsNoiseMode.ANC
            }
            ?: model.noiseModes.firstOrNull()
            ?: GalaxyBudsNoiseMode.OFF
    }

    fun configure(
        context: Context,
        newEnabled: Boolean,
        newModel: GalaxyBudsModel?,
        newColor: String?
    ) {
        load(context)
        enabled = newEnabled
        if (newModel != null && newModel in colorsByModel) {
            model = newModel
        }
        val colors = colorsByModel.getValue(model)
        colorName = newColor?.takeIf { it in colors }
            ?: colorName.takeIf { it in colors }
            ?: colors.first()
        if (noiseMode !in model.noiseModes) {
            noiseMode = model.noiseModes.firstOrNull {
                it == GalaxyBudsNoiseMode.ANC
            } ?: model.noiseModes.firstOrNull()
                ?: GalaxyBudsNoiseMode.OFF
        }
        prefs(context).edit()
            .putBoolean("enabled", enabled)
            .putString("model", model.name)
            .putString("color", colorName)
            .putString("noiseMode", noiseMode.name)
            .apply()
    }

    fun setNoiseMode(context: Context, mode: GalaxyBudsNoiseMode) {
        if (mode !in model.noiseModes) return
        noiseMode = mode
        prefs(context).edit()
            .putString("noiseMode", mode.name).apply()
    }

    fun isSimulated(address: String?): Boolean = address == ADDRESS

    /** Fake scan entry; null while the simulator is off. */
    fun device(context: Context): ConnectedDeviceInfo? {
        load(context)
        if (!enabled) return null
        return ConnectedDeviceInfo(
            address = ADDRESS,
            name = "${model.displayName} (Giả lập)",
            kind = ConnectedDeviceKind.BUDS,
            batteryLevel = 82,
            budsModel = model,
            budsColorName = colorName,
            budsBatteryLeft = 82,
            budsBatteryRight = 76,
            budsBatteryCase = if (model.reportsCaseBattery) 64 else null,
            budsNoiseMode = noiseMode,
            budsChargingCase = model.reportsCaseBattery,
            budsEtaLearningLeftDay = 1,
            budsEtaLearningRightDay = 1,
            budsEtaLearningCaseDay =
                if (model.reportsCaseBattery) 1 else null,
            budsConnectedLeft = true,
            budsConnectedRight = true,
            budsConnectedCase = model.reportsCaseBattery,
            budsWearingLeft = true,
            budsWearingRight = true,
            budsSessionConnected = true,
            budsDetailKnown = true,
            audioProfileConnected = true,
            budsFitResultLeft = 1,
            budsFitResultRight = 1
        )
    }

    /**
     * While enabled the fake pair is the only Buds entry;
     * real Buds entries are hidden (not touched), other
     * devices (Watch etc.) pass through unchanged.
     */
    fun inject(
        context: Context,
        devices: List<ConnectedDeviceInfo>
    ): List<ConnectedDeviceInfo> {
        val fake = device(context) ?: return devices
        return devices.filter { it.budsModel == null } + fake
    }

    // Fake EQ state, kept in simulator prefs so a real pair's
    // saved Custom EQ/preset is never read or overwritten.
    fun eqBands(context: Context): List<Int> =
        prefs(context).getString("eqBands_${model.name}", null)
            ?.split(",")?.mapNotNull { it.toIntOrNull() }
            ?.takeIf { it.size == 9 }
            ?: List(9) { 0 }

    fun setEqBands(
        context: Context,
        bands: List<Int>,
        explicitCustomSelection: Boolean = false
    ) {
        // Round 583 catalog guard: preset-only simulated
        // models have no Custom table to write, exactly
        // like the real pair; malformed band lists too.
        if (!model.supportsCustomEq || bands.size != 9) return
        // Round 577: a slider edit outside Custom is a no-op;
        // only explicitly selecting Custom may switch/write it.
        if (!explicitCustomSelection && eqPreset(context) != 6) return
        prefs(context).edit()
            .putString(
                "eqBands_${model.name}",
                bands.map { it.coerceIn(-10, 10) }.joinToString(",")
            )
            .putInt("eqPreset_${model.name}", 6)
            .putBoolean("eqEnabled_${model.name}", true)
            .apply()
    }

    fun eqPreset(context: Context): Int =
        prefs(context).getInt("eqPreset_${model.name}", 0)
            .let { if (it == 7) 6 else it }

    fun eqEnabled(context: Context): Boolean =
        prefs(context).getBoolean("eqEnabled_${model.name}", true)

    fun setEqPreset(context: Context, preset: Int?) {
        // Round 583 catalog guard: Custom (6) only where
        // the model has a custom table, presets only inside
        // the model's preset count; null is legacy EQ off
        // and is stored as enabled=false, not preset 0.
        val count = GalaxyBudsCommandPolicy.eqPresetCount(model)
        val valid = preset == null ||
            (preset == 6 && model.supportsCustomEq) ||
            preset in 0 until count
        if (!valid) return
        prefs(context).edit()
            .putInt("eqPreset_${model.name}", preset ?: 0)
            .putBoolean("eqEnabled_${model.name}", preset != null)
            .apply()
    }
}
