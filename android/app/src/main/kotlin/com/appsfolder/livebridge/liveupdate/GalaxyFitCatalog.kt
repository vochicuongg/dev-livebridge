package com.kakao.taxi.liveupdate

import java.util.Locale

/**
 * Round 635: Galaxy Fit / Gear Fit catalog for Now Bar.
 *
 * The seven released lines Cường listed are first-class.
 * Galaxy Fit4 is recognised only from Samsung's Easy Setup
 * deviceCode/name evidence already in the tree; no capacity,
 * rated life or colour order is invented for it, so it uses
 * the conservative generic Fit prior until a real device log
 * proves otherwise.
 */
internal enum class GalaxyFitModel(
    val displayName: String,
    val capacityMah: Int?,
    val ratedDays: Double,
    val hasEasySetupDeviceCode: Boolean = false
) {
    FIT3("Galaxy Fit3", 208, 13.0, true),
    FIT2("Galaxy Fit2", 159, 15.0),
    FIT("Galaxy Fit", 120, 7.0),
    FIT_E("Galaxy Fit e", 70, 6.0),
    GEAR_FIT2_PRO("Gear Fit2 Pro", 200, 3.0),
    GEAR_FIT2("Gear Fit2", 200, 3.0),
    GEAR_FIT("Gear Fit", 210, 3.0),
    FIT4("Galaxy Fit4", null, 7.0, true);

    /** Conservative time-to-empty prior; learning replaces it. */
    val priorDrainRatePerHour: Double
        get() = 100.0 / (ratedDays * 24.0)

    val priorDrainMinutesPerPercent: Double
        get() = 60.0 / priorDrainRatePerHour
}

internal object GalaxyFitCatalog {
    fun fromDeviceCode(deviceCode: Int): GalaxyFitModel? =
        when (deviceCode) {
            17192, 17193, 17194 -> GalaxyFitModel.FIT3
            17220, 17221, 17222 -> GalaxyFitModel.FIT4
            else -> null
        }

    fun detect(vararg names: String?): GalaxyFitModel? {
        val joined = names.filterNotNull().joinToString(" ")
        if (joined.isBlank()) return null
        val upper = joined.uppercase(Locale.ROOT)
        // Fit3 retail SKU is proven in GalaxyWatchTheme.
        if (Regex("""SM-R390[A-Z0-9]*""").containsMatchIn(upper)) {
            return GalaxyFitModel.FIT3
        }
        val compact = joined.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]"), "")
        return when {
            "gearfit2pro" in compact ->
                GalaxyFitModel.GEAR_FIT2_PRO
            "gearfit2" in compact -> GalaxyFitModel.GEAR_FIT2
            "gearfit" in compact -> GalaxyFitModel.GEAR_FIT
            "galaxyfit4" in compact || compact == "fit4" ->
                GalaxyFitModel.FIT4
            "galaxyfit3" in compact || compact == "fit3" ->
                GalaxyFitModel.FIT3
            "galaxyfit2" in compact || compact == "fit2" ->
                GalaxyFitModel.FIT2
            "galaxyfite" in compact || compact == "fite" ->
                GalaxyFitModel.FIT_E
            "galaxyfit" in compact || compact == "fit" ->
                GalaxyFitModel.FIT
            else -> null
        }
    }

    /**
     * Samsung Battery widget label for a Fit entry. Generic
     * "band" is accepted only as the widget's own entry label;
     * percent attribution still requires the label window in
     * SamsungBatteryWidgetHost, never a lone nearby percent.
     */
    fun isWidgetLabel(text: String): Boolean {
        val lower = text.lowercase(Locale.ROOT)
        return "galaxy fit" in lower ||
            "gear fit" in lower ||
            "fit3" in lower || "fit2" in lower ||
            "fit e" in lower || "vòng đeo" in lower ||
            lower.trim() == "band" ||
            " band" in lower
    }
}
