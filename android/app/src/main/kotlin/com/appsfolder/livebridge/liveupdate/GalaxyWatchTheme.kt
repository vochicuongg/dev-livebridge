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
 *     order is proven. Round 554 pins FE 17201 = Black from
 *     Cuong's black FE log (25/12/2026, purpose=3 frame),
 *     plus the high-confidence inferred codes below whose
 *     order every Samsung source agrees on; split-evidence
 *     codes stay neutral - no guessing there.
 * Otherwise null: the caller keeps the neutral capsule blue,
 * which claims nothing about the case. A per-watch user
 * choice (ConverterPrefs) overrides everything.
 */
internal object GalaxyWatchTheme {
    // Round 558: whole palette brighter and, after Cuong
    // saw the demo, one more step vivid at his request
    // (Watch5 Bora Purple read too dark), applied
    // uniformly to every Watch line and every colour
    // source below. Saturation carries most of the lift
    // so contrast holds: black stays a true dark charcoal
    // (white contrast ~11:1), Bora Purple ~3.8:1, and the
    // lightest colours (silver, white, gold) lift least.
    // Light discs take a black icon (useBlackIcon below)
    // so the glyph never sinks into the case colour.
    // Explicit colour words, checked longest-first so
    // "pink gold" wins over "pink"/"gold". Names are
    // normalised (lowercase, diacritics stripped) first, so
    // Vietnamese spellings are listed without diacritics.
    private const val BLACK = 0xFF383D42.toInt()
    private const val PINK_GOLD = 0xFFD07482.toInt()
    private const val SILVER = 0xFF8F9BA8.toInt()
    private const val GRAPHITE = 0xFF575F6C.toInt()
    private const val GRAY = 0xFF66717D.toInt()
    private const val GREEN = 0xFF3DA164.toInt()
    private const val GOLD = 0xFFC79A55.toInt()
    private const val CREAM = 0xFFC79A55.toInt()
    private const val SAPPHIRE = 0xFF2B5DB1.toInt()
    private const val WHITE = 0xFF9FAAB5.toInt()
    private const val TITANIUM_BLUE = 0xFF2E71B7.toInt()
    // Round 590: Watch FE Silver case ships with a blue
    // band; owners recognise that variant as blue.
    private const val FE_BLUE = 0xFF6E9CC4.toInt()
    // Round 591: default-strap colours (owner request:
    // preview follows the manufacturer's in-box strap,
    // not the case, across all 18 lines).
    private const val STRAP_CREAM = 0xFFD6BE96.toInt()
    private const val BORA_PURPLE = 0xFF8C78C4.toInt()
    private const val ORANGE = 0xFFE86F28.toInt()
    private const val DARK_GRAY = 0xFF454B52.toInt()

    // Round 571: user colour is no longer free-form.
    // Only the official colours of the 18 Galaxy Watch
    // lines (strap colours Bora Purple / Orange included)
    // plus the default blue may be stored; anything else
    // (e.g. a free-form colour from an older build) is
    // ignored and the device colour applies. Keep this
    // set in sync with watchColorCatalog in
    // lib/widgets/watch_color_catalog_picker.dart.
    const val DEFAULT_BLUE = 0xFF2E7CF6.toInt()

    // Round 574 (owner request): battery state overrides
    // the case/custom colour on the Now Bar. Charging wins
    // over low battery (the bolt + teal say it is already
    // recovering); at 15% or below while discharging the
    // disc turns red. Deep red keeps the white glyph,
    // bright teal takes the black glyph via useBlackIcon.
    const val LOW_BATTERY_RED = 0xFFD32F2F.toInt()
    const val CHARGING_TEAL = 0xFF00BFA5.toInt()
    const val LOW_BATTERY_THRESHOLD = 15

    fun statusColorArgb(
        baseColorArgb: Int?,
        batteryLevel: Int?,
        charging: Boolean
    ): Int? = when {
        charging -> CHARGING_TEAL
        batteryLevel != null &&
            batteryLevel <= LOW_BATTERY_THRESHOLD ->
            LOW_BATTERY_RED
        else -> baseColorArgb
    }

    private val CATALOG_COLORS: Set<Int> = setOf(
        BLACK, 0xFF2F343A.toInt(), PINK_GOLD, SILVER,
        0xFF3FA58A.toInt(), 0xFFA7B4BE.toInt(),
        0xFF35424A.toInt(), GOLD, 0xFFC57C35.toInt(),
        0xFF98A3AD.toInt(), GREEN, 0xFFCBB79A.toInt(),
        0xFFB8C0C8.toInt(), GRAPHITE, SAPPHIRE,
        0xFF8C78C4.toInt(), 0xFF3A3F45.toInt(), GRAY,
        0xFFD6BE96.toInt(), WHITE, TITANIUM_BLUE,
        0xFFE86F28.toInt(), FE_BLUE,
        // Round 591 default-strap additions. Older case
        // colours above stay allowed so a stored choice
        // from an earlier build is never silently dropped.
        0xFFE3A6B8.toInt(), 0xFF7B6FD6.toInt(),
        0xFF8A5A33.toInt(), 0xFF7E914D.toInt(), DARK_GRAY,
        // Round 635 Galaxy Fit/Gear Fit catalog colours.
        0xFFC93A3A.toInt(), 0xFFD64545.toInt(),
        0xFFE3C341.toInt(), 0xFF4A7FC7.toInt(),
        0xFFD86F95.toInt(), 0xFF9FAAB5.toInt()
    )

    /** True for a catalog colour or the default blue. */
    fun isAllowedUserColor(argb: Int): Boolean {
        val opaque = argb or 0xFF000000.toInt()
        return opaque == DEFAULT_BLUE || opaque in CATALOG_COLORS
    }

    private val EXPLICIT_COLORS: List<Pair<String, Int>> = listOf(
        "pink gold" to 0xFFD07482.toInt(),
        "rose gold" to 0xFFD07482.toInt(),
        "vang hong" to 0xFFD07482.toInt(),
        "hong vang" to 0xFFD07482.toInt(),
        "titanium blue" to 0xFF2E71B7.toInt(),
        "titanium gray" to 0xFF66717D.toInt(),
        "titanium grey" to 0xFF66717D.toInt(),
        "titanium silver" to 0xFF8F9BA8.toInt(),
        "titanium white" to 0xFF9FAAB5.toInt(),
        "titanium orange" to 0xFFE86F28.toInt(),
        "phantom black" to 0xFF383D42.toInt(),
        "phantom silver" to 0xFF8F9BA8.toInt(),
        "mystic bronze" to 0xFFC57C35.toInt(),
        "bora purple" to 0xFF8C78C4.toInt(),
        "xanh la" to 0xFF3DA164.toInt(),
        "xanh duong" to 0xFF2E71B7.toInt(),
        "xanh tim" to 0xFF666AC3.toInt(),
        "graphite" to 0xFF575F6C.toInt(),
        "silver" to 0xFF8F9BA8.toInt(),
        "bac" to 0xFF8F9BA8.toInt(),
        "black" to 0xFF383D42.toInt(),
        "den" to 0xFF383D42.toInt(),
        "white" to 0xFF9FAAB5.toInt(),
        "trang" to 0xFF9FAAB5.toInt(),
        "cream" to 0xFFC79A55.toInt(),
        "kem" to 0xFFC79A55.toInt(),
        "green" to 0xFF3DA164.toInt(),
        "olive" to 0xFF7E914D.toInt(),
        "blue" to 0xFF2E71B7.toInt(),
        "orange" to 0xFFE86F28.toInt(),
        "cam" to 0xFFE86F28.toInt(),
        "gold" to 0xFFC79A55.toInt(),
        "vang" to 0xFFC79A55.toInt(),
        "bronze" to 0xFFC57C35.toInt(),
        "dong" to 0xFFC57C35.toInt(),
        "pink" to 0xFFD86F95.toInt(),
        "hong" to 0xFFD86F95.toInt(),
        "purple" to 0xFF8C78C4.toInt(),
        "tim" to 0xFF8C78C4.toInt(),
        "lavender" to 0xFF9783D0.toInt(),
        "red" to 0xFFDA4646.toInt(),
        "do" to 0xFFDA4646.toInt(),
        "gray" to 0xFF66717D.toInt(),
        "grey" to 0xFF66717D.toInt(),
        "xam" to 0xFF66717D.toInt(),
        "sapphire" to 0xFF2B5DB1.toInt(),
        "aqua" to 0xFF1F9DB2.toInt(),
        "scarlet" to 0xFFC93A3A.toInt(),
        "yellow" to 0xFFE3C341.toInt()
    )

    // Proven retail-SKU colour codes, keyed by base model
    // because the same 2 letters mean different colours on
    // different generations (ZK = Black on FE, Graphite on
    // Watch6; Pink Gold = ID on FE/Fit3, ZD on Watch4/5).
    // Sources: Samsung MSRP price files + Samsung store SKU
    // pages, see docs/rea-watch-color.md. Unknown base/code
    // pairs stay null (neutral), never guessed.
    private val SKU_COLORS: Map<String, Map<String, Int>> = mapOf(
        "R861" to mapOf("ZK" to BLACK, "ID" to PINK_GOLD, "ZS" to FE_BLUE),
        "R866" to mapOf("ZK" to BLACK, "ID" to PINK_GOLD, "ZS" to FE_BLUE),
        "R390" to mapOf("ZA" to GRAY, "ZS" to SILVER, "ID" to PINK_GOLD),
        "R860" to mapOf("ZK" to BLACK, "ZS" to WHITE, "ZD" to PINK_GOLD),
        "R870" to mapOf("ZK" to BLACK, "ZS" to SILVER, "ZG" to GREEN),
        "R900" to mapOf("ZA" to GRAPHITE, "ZS" to BORA_PURPLE, "ZD" to PINK_GOLD),
        "R910" to mapOf("ZA" to GRAPHITE, "ZS" to WHITE, "ZB" to SAPPHIRE),
        "R930" to mapOf("ZK" to GRAPHITE, "ZE" to STRAP_CREAM, "ZS" to SILVER),
        "R940" to mapOf("ZK" to GRAPHITE, "ZE" to STRAP_CREAM, "ZS" to SILVER),
        "R950" to mapOf("ZK" to BLACK, "ZS" to SILVER),
        "R960" to mapOf("ZK" to BLACK, "ZS" to SILVER),
        "L300" to mapOf("ZE" to CREAM, "ZG" to GREEN, "ZS" to SILVER),
        "L310" to mapOf("ZE" to CREAM, "ZG" to GREEN, "ZS" to SILVER),
        "L320" to mapOf("DA" to GRAPHITE, "ZS" to WHITE),
        "L330" to mapOf("DA" to GRAPHITE, "ZS" to WHITE),
        "L500" to mapOf("ZK" to BLACK, "ZW" to WHITE),
        // Ultra: Gray ships orange Marine band, Silver
        // ships dark-gray Marine band (Samsung support
        // table), Blue/White match their case.
        "L705" to mapOf(
            "DA" to ORANGE, "ZA" to ORANGE, "ZW" to WHITE,
            "ZT" to DARK_GRAY, "ZB" to TITANIUM_BLUE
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

    // Round 549: Easy Setup deviceCode colours. Proven
    // subset: public Easy Setup catalog label (scraped
    // Samsung popup name, e.g. 0x01 = "White Watch4 Classic
    // 44mm" -> code 0x4301 = 17153) agreeing with
    // watchmanager's own model map, plus FE 17201 = Black
    // pinned by direct device evidence (Cuong's black
    // Watch FE advertised deviceCode=17201, 25/12/2026).
    //
    // Round 554 inference, high-confidence only: no public
    // labelled catalog exists past Watch6, so remaining
    // codes were tested against every ordering source -
    // plugin WatchImageType/WatchFrameModel enum order
    // (watchuniteplugin REA), Samsung Newsroom launch
    // order, store prose, support FAQ, MSRP/SKU order.
    // No source matches all proven orders (plugin enums
    // and Newsroom each match 3/4, failing Watch5 middle
    // pair / Watch6 Gold-Silver respectively; MSRP is SKU
    // lexicographic and fails FE). A code below marked
    // inferred is listed only where all sources that
    // cover it agree AND it fits the proven pattern
    // (darkest/hero colour first in every proven model).
    // Split-evidence codes stay absent = neutral, raw
    // code logged: Watch7 17198/17199 Cream vs Silver,
    // Ultra 17205/17206 Silver vs White, Ring 17188-17191
    // (4 codes, 3 colours), Fit3 17193/17194, Watch9,
    // Ultra2, Fit4. See docs/rea-watch-color.md.
    private val DEVICE_CODE_COLORS: Map<Int, Int> = mapOf(
        // Watch4 Classic: Black 46 (inferred: size-descending
        // block head, darkest first, MSRP order), then proven
        // White 46 / Black 42 / White 42.
        17152 to BLACK,
        17153 to WHITE, 17154 to BLACK, 17155 to WHITE,
        // Watch4: Black/Silver/Green 44, Black/White/Pink Gold 40.
        17156 to BLACK, 17157 to SILVER, 17158 to GREEN,
        17159 to BLACK, 17160 to WHITE, 17161 to PINK_GOLD,
        // Watch5: Black/Sapphire 44, Bora Purple/Pink Gold 40,
        // White 44; Watch5 Pro Black/Gray Titanium.
        17169 to BLACK, 17170 to SAPPHIRE,
        17171 to 0xFF8C78C4.toInt(), 17172 to PINK_GOLD,
        17175 to WHITE, 17173 to BLACK, 17174 to GRAY,
        // Watch6: Graphite/Gold (cream default band,
        // Round 591)/Silver; Watch6 Classic Black
        // proven, Silver inferred (only other case colour,
        // launch/MSRP Black-then-Silver in both sizes).
        17179 to GRAPHITE, 17180 to STRAP_CREAM, 17181 to SILVER,
        17182 to BLACK, 17183 to SILVER,
        // Fit3 Gray inferred (darkest first + launch order
        // "gray, silver and pink gold"); 17193/17194 split.
        17192 to GRAY,
        // Watch7 Green inferred (darkest/hero, both sizes,
        // every source first); 17198/17199 Cream/Silver split.
        17197 to GREEN,
        // Watch FE: 17201 Black device-pinned; Pink Gold /
        // Silver inferred (Newsroom, store and both plugin
        // enums agree "Black, Pink Gold, Silver"). Round
        // 590: the Silver variant's band is blue and that
        // is how owners recognise it, so its device colour
        // previews blue (strap colour, like Bora Purple).
        17201 to BLACK, 17202 to PINK_GOLD, 17203 to FE_BLUE,
        // Watch Ultra: Titanium Gray inferred first (both
        // Round 591: its default Marine band is orange, so
        // the preview is orange, not gray.
        // enums, FAQ, store, darkest first), Titanium Blue
        // inferred last (2025 addition, Cloud-catalog only,
        // last in both enums); 17205/17206 Silver/White split.
        17204 to ORANGE, 17207 to TITANIUM_BLUE,
        // Watch8 Graphite/Silver (Silver ships a white
        // Sport band, Round 591) and Watch8 Classic
        // Black/White inferred (unanimous: Newsroom, both
        // enums, FAQ, darkest first).
        17208 to GRAPHITE, 17209 to WHITE,
        17210 to BLACK, 17211 to WHITE
    )

    /** Proven case colour for an Easy Setup deviceCode, or null. */
    fun deviceCodeColorArgb(deviceCode: Int): Int? =
        DEVICE_CODE_COLORS[deviceCode]

    // Round 558 (owner request): on the brighter, more
    // vivid palette the white SystemUI watch glyph sinks
    // into light discs (silver, white, gold, pink gold),
    // so a light theme colour gets a black icon instead.
    // The switch point is the WCAG contrast crossover:
    // above relative luminance ~0.179 black contrasts
    // more than white, below it white wins. That keeps
    // the original white/gray glyph on black, graphite,
    // gray, sapphire and titanium blue, and turns it
    // black on every lighter case colour and on any
    // light colour the user picks by hand. Pill/card
    // text sits on the dark capsule, never on the disc,
    // so it stays white and readable either way.
    private const val BLACK_ICON_LUMINANCE_THRESHOLD = 0.179

    /** True when [themeColorArgb] needs a black icon. */
    fun useBlackIcon(themeColorArgb: Int): Boolean =
        relativeLuminance(themeColorArgb) >
            BLACK_ICON_LUMINANCE_THRESHOLD

    /** sRGB relative luminance (WCAG), 0.0 black to 1.0 white. */
    internal fun relativeLuminance(argb: Int): Double {
        fun linear(channel: Int): Double {
            val srgb = channel / 255.0
            return if (srgb <= 0.03928) {
                srgb / 12.92
            } else {
                Math.pow((srgb + 0.055) / 1.055, 2.4)
            }
        }
        return 0.2126 * linear(argb shr 16 and 0xFF) +
            0.7152 * linear(argb shr 8 and 0xFF) +
            0.0722 * linear(argb and 0xFF)
    }
}
