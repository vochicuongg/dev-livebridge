package com.kakao.taxi.liveupdate

import java.text.Normalizer
import java.util.Locale

/**
 * Round 548: Galaxy Watch Now Bar theme colour, no guessing.
 *
 * Deep REA + research (docs/rea-watch-color.md) proved the
 * physical case colour is NOT readable by a third-party app:
 * watchmanager has no colour field at all (the only colour
 * code is a dead SCSP catalog library with 0 callers), its
 * Device/dashboard providers are signature-gated and carry
 * no colour/model-code column, BluetoothDevice exposes no
 * colour/model/serial, BLE DIS/advertisement carry no SKU,
 * and the Wear Data Layer only talks to the same app.
 * Model alone cannot prove colour either (Watch FE ships
 * Black / Pink Gold / Silver), so Round 547's per-model
 * signature theme (FE = Pink Gold) was a guess and is gone.
 *
 * Automatic colour is now only what is proven, in order:
 *  1. a full retail SKU in the name/alias (SM-R861NZKA...)
 *     mapped per base model - the 2-letter colour code is
 *     NOT universal across generations, hence the table;
 *  2. an explicit colour word in the Bluetooth name/alias
 *     ("Galaxy Watch FE Black", "Watch7 xanh la", ...) -
 *     the owner's own naming of the real case;
 *  3. Round 549: the Easy Setup deviceCode variant byte
 *     (GalaxyWatchEasySetup), for the subset whose colour
 *     order is proven. FE/Watch7/8/Ultra codes are known
 *     per model but their colour order is not, so they stay
 *     neutral until a device log pins them.
 * Otherwise null: the caller keeps the neutral capsule blue,
 * which claims nothing about the case. A per-watch user
 * choice (ConverterPrefs) overrides everything.
 */
internal object GalaxyWatchTheme {
    // Explicit colour words, checked longest-first so
    // "pink gold" wins over "pink"/"gold". Names are
    // normalised (lowercase, diacritics stripped) first, so
    // Vietnamese spellings are listed without diacritics.
    private const val BLACK = 0xFF2B2D30.toInt()
    private const val PINK_GOLD = 0xFFB76E79.toInt()
    private const val SILVER = 0xFF8A8F96.toInt()
    private const val GRAPHITE = 0xFF4A4D52.toInt()
    private const val GRAY = 0xFF5A5E63.toInt()
    private const val GREEN = 0xFF3E6B4F.toInt()
    private const val GOLD = 0xFFB08D57.toInt()
    private const val CREAM = 0xFFB08D57.toInt()
    private const val SAPPHIRE = 0xFF2E4A7A.toInt()
    private const val WHITE = 0xFF9AA0A6.toInt()
    private const val TITANIUM_BLUE = 0xFF31577F.toInt()

    private val EXPLICIT_COLORS: List<Pair<String, Int>> = listOf(
        "pink gold" to 0xFFB76E79.toInt(),
        "rose gold" to 0xFFB76E79.toInt(),
        "vang hong" to 0xFFB76E79.toInt(),
        "hong vang" to 0xFFB76E79.toInt(),
        "titanium blue" to 0xFF31577F.toInt(),
        "titanium gray" to 0xFF5A5E63.toInt(),
        "titanium grey" to 0xFF5A5E63.toInt(),
        "titanium silver" to 0xFF8A8F96.toInt(),
        "titanium white" to 0xFF9AA0A6.toInt(),
        "titanium orange" to 0xFFC75B21.toInt(),
        "phantom black" to 0xFF2B2D30.toInt(),
        "phantom silver" to 0xFF8A8F96.toInt(),
        "mystic bronze" to 0xFF8C6239.toInt(),
        "bora purple" to 0xFF7B6BA6.toInt(),
        "xanh la" to 0xFF3E6B4F.toInt(),
        "xanh duong" to 0xFF31577F.toInt(),
        "xanh tim" to 0xFF5B5EA6.toInt(),
        "graphite" to 0xFF4A4D52.toInt(),
        "silver" to 0xFF8A8F96.toInt(),
        "bac" to 0xFF8A8F96.toInt(),
        "black" to 0xFF2B2D30.toInt(),
        "den" to 0xFF2B2D30.toInt(),
        "white" to 0xFF9AA0A6.toInt(),
        "trang" to 0xFF9AA0A6.toInt(),
        "cream" to 0xFFB08D57.toInt(),
        "kem" to 0xFFB08D57.toInt(),
        "green" to 0xFF3E6B4F.toInt(),
        "olive" to 0xFF5A6148.toInt(),
        "blue" to 0xFF31577F.toInt(),
        "orange" to 0xFFC75B21.toInt(),
        "cam" to 0xFFC75B21.toInt(),
        "gold" to 0xFFB08D57.toInt(),
        "vang" to 0xFFB08D57.toInt(),
        "bronze" to 0xFF8C6239.toInt(),
        "dong" to 0xFF8C6239.toInt(),
        "pink" to 0xFFC26D8A.toInt(),
        "hong" to 0xFFC26D8A.toInt(),
        "purple" to 0xFF7B6BA6.toInt(),
        "tim" to 0xFF7B6BA6.toInt(),
        "lavender" to 0xFF8B7BB8.toInt(),
        "red" to 0xFFB03A3A.toInt(),
        "do" to 0xFFB03A3A.toInt(),
        "gray" to 0xFF5A5E63.toInt(),
        "grey" to 0xFF5A5E63.toInt(),
        "xam" to 0xFF5A5E63.toInt(),
        "sapphire" to 0xFF2E4A7A.toInt(),
        "aqua" to 0xFF2E7D8A.toInt()
    )

    // Proven retail-SKU colour codes, keyed by base model
    // because the same 2 letters mean different colours on
    // different generations (ZK = Black on FE, Graphite on
    // Watch6; Pink Gold = ID on FE/Fit3, ZD on Watch4/5).
    // Sources: Samsung MSRP price files + Samsung store SKU
    // pages, see docs/rea-watch-color.md. Unknown base/code
    // pairs stay null (neutral), never guessed.
    private val SKU_COLORS: Map<String, Map<String, Int>> = mapOf(
        "R861" to mapOf("ZK" to BLACK, "ID" to PINK_GOLD, "ZS" to SILVER),
        "R866" to mapOf("ZK" to BLACK, "ID" to PINK_GOLD, "ZS" to SILVER),
        "R390" to mapOf("ZA" to GRAY, "ZS" to SILVER, "ID" to PINK_GOLD),
        "R860" to mapOf("ZK" to BLACK, "ZS" to SILVER, "ZD" to PINK_GOLD),
        "R870" to mapOf("ZK" to BLACK, "ZS" to SILVER, "ZG" to GREEN),
        "R900" to mapOf("ZA" to GRAPHITE, "ZS" to SILVER, "ZD" to PINK_GOLD),
        "R910" to mapOf("ZA" to GRAPHITE, "ZS" to SILVER, "ZB" to SAPPHIRE),
        "R930" to mapOf("ZK" to GRAPHITE, "ZE" to GOLD, "ZS" to SILVER),
        "R940" to mapOf("ZK" to GRAPHITE, "ZE" to GOLD, "ZS" to SILVER),
        "R950" to mapOf("ZK" to BLACK, "ZS" to SILVER),
        "R960" to mapOf("ZK" to BLACK, "ZS" to SILVER),
        "L300" to mapOf("ZE" to CREAM, "ZG" to GREEN, "ZS" to SILVER),
        "L310" to mapOf("ZE" to CREAM, "ZG" to GREEN, "ZS" to SILVER),
        "L320" to mapOf("DA" to GRAPHITE, "ZS" to SILVER),
        "L330" to mapOf("DA" to GRAPHITE, "ZS" to SILVER),
        "L500" to mapOf("ZK" to BLACK, "ZW" to WHITE),
        "L705" to mapOf(
            "DA" to GRAY, "ZA" to GRAY, "ZW" to WHITE,
            "ZT" to SILVER, "ZB" to TITANIUM_BLUE
        )
    )

    private val SKU_REGEX = Regex("SM-([RL][0-9]{3})[NFU]([A-Z]{2})[A-Z0-9]")

    private fun normalize(text: String): String {
        val decomposed = Normalizer.normalize(
            text.lowercase(Locale.ROOT),
            Normalizer.Form.NFD
        )
        return decomposed
            .replace(Regex("\\p{Mn}+"), "")
            .replace('đ', 'd')
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
    }

    /** Explicit colour word in the name/alias, or null. */
    fun explicitColorArgb(vararg names: String?): Int? {
        val haystack = " " + names
            .filterNotNull()
            .joinToString(" ") { normalize(it) } + " "
        if (haystack.isBlank()) return null
        return EXPLICIT_COLORS.firstOrNull { (word, _) ->
            haystack.contains(" $word ")
        }?.second
    }

    /**
     * Proven colour from a full retail SKU in the name/alias,
     * e.g. "SM-R861NZKAXXV" -> Black. Null when no SKU or the
     * base/code pair is not in the proven table.
     */
    fun skuColorArgb(vararg names: String?): Int? {
        val haystack = names.filterNotNull()
            .joinToString(" ") { it.uppercase(Locale.ROOT) }
        val match = SKU_REGEX.find(haystack) ?: return null
        val (base, code) = match.destructured
        return SKU_COLORS[base]?.get(code)
    }

    /**
     * Automatic theme: proven SKU colour first, then an
     * explicit colour word in the name. Null otherwise -
     * caller keeps the neutral capsule blue. No model
     * signature guessing.
     */
    fun automaticColorArgb(vararg names: String?): Int? =
        skuColorArgb(*names) ?: explicitColorArgb(*names)

    // Round 549: Easy Setup deviceCode colours, proven
    // subset only. A code is listed only where the public
    // Easy Setup catalog label (scraped Samsung popup name,
    // e.g. 0x01 = "White Watch4 Classic 44mm" -> code
    // 0x4301 = 17153) and watchmanager's own model map
    // agree on the model. Labels that conflict with the
    // Samsung map (Golf/TB editions, 0x0C, 0x20) and every
    // model with no label source (FE 17201-17203, Watch7
    // 17197-17199, Watch8/Classic, Ultra/Ultra2, Watch9,
    // Ring, Fit4) are absent on purpose: unknown code =
    // neutral, raw code logged for the device test.
    private val DEVICE_CODE_COLORS: Map<Int, Int> = mapOf(
        // Watch4 Classic: White 44 / Black 40 / White 40.
        17153 to WHITE, 17154 to BLACK, 17155 to WHITE,
        // Watch4: Black/Silver/Green 44, Black/White/Pink Gold 40.
        17156 to BLACK, 17157 to SILVER, 17158 to GREEN,
        17159 to BLACK, 17160 to WHITE, 17161 to PINK_GOLD,
        // Watch5: Black/Sapphire 44, Bora Purple/Pink Gold 40,
        // White 44; Watch5 Pro Black/Gray Titanium.
        17169 to BLACK, 17170 to SAPPHIRE,
        17171 to 0xFF7B6BA6.toInt(), 17172 to PINK_GOLD,
        17175 to WHITE, 17173 to BLACK, 17174 to GRAY,
        // Watch6: Graphite/Gold/Silver; Watch6 Classic Black.
        17179 to GRAPHITE, 17180 to GOLD, 17181 to SILVER,
        17182 to BLACK
    )

    /** Proven case colour for an Easy Setup deviceCode, or null. */
    fun deviceCodeColorArgb(deviceCode: Int): Int? =
        DEVICE_CODE_COLORS[deviceCode]
}
