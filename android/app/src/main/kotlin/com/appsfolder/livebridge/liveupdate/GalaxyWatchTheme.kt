package com.kakao.taxi.liveupdate

import java.text.Normalizer
import java.util.Locale

/**
 * Round 547: Galaxy Watch Now Bar theme colour.
 *
 * REA of Galaxy Wearable (watchmanager) found no case-colour
 * field reachable by a third-party app: the dashboard provider
 * has no colour column and is signature-gated, the Battery
 * widget carries only label + percent (+ charging bolt node),
 * and no Watch device-ID-to-colour UUID mapping like the Buds
 * one was found. Model alone cannot prove the case colour
 * either (Watch FE ships Black / Pink Gold / Silver).
 *
 * So the automatic colour is, in order:
 *  1. an explicit colour word in the Bluetooth name/alias
 *     ("Galaxy Watch FE Pink Gold", "Watch7 xanh lá", ...) —
 *     that is the owner's own naming of the real case;
 *  2. a signature theme colour for the recognised model —
 *     a model theme, NOT a claim about the physical case.
 * A per-watch user choice (ConverterPrefs) overrides both.
 * Colours are dark/saturated enough for white pill text.
 */
internal object GalaxyWatchTheme {
    // Explicit colour words, checked longest-first so
    // "pink gold" wins over "pink"/"gold". Names are
    // normalised (lowercase, diacritics stripped) first, so
    // Vietnamese spellings are listed without diacritics.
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

    // Signature theme per recognised model (same model set as
    // the ETA catalog in SamsungBatteryWidgetHost). This is a
    // model theme only; the physical case colour is not
    // readable, so the user choice always wins over it.
    private val MODEL_THEMES: List<Pair<String, Int>> = listOf(
        "watch ultra" to 0xFFC75B21.toInt(),
        "watch9" to 0xFF4A4D52.toInt(),
        "watch 9" to 0xFF4A4D52.toInt(),
        "watch8 classic" to 0xFF2B2D30.toInt(),
        "watch 8 classic" to 0xFF2B2D30.toInt(),
        "watch8" to 0xFF4A4D52.toInt(),
        "watch 8" to 0xFF4A4D52.toInt(),
        "watch7" to 0xFF3E6B4F.toInt(),
        "watch 7" to 0xFF3E6B4F.toInt(),
        "watch fe" to 0xFFB76E79.toInt(),
        "watch6 classic" to 0xFF8A8F96.toInt(),
        "watch 6 classic" to 0xFF8A8F96.toInt(),
        "watch6" to 0xFFB08D57.toInt(),
        "watch 6" to 0xFFB08D57.toInt(),
        "watch5 pro" to 0xFF4A4D52.toInt(),
        "watch 5 pro" to 0xFF4A4D52.toInt(),
        "watch5" to 0xFF2E4A7A.toInt(),
        "watch 5" to 0xFF2E4A7A.toInt(),
        "watch4 classic" to 0xFF8A8F96.toInt(),
        "watch 4 classic" to 0xFF8A8F96.toInt(),
        "watch4" to 0xFF2B2D30.toInt(),
        "watch 4" to 0xFF2B2D30.toInt(),
        "watch3" to 0xFF8C6239.toInt(),
        "watch 3" to 0xFF8C6239.toInt(),
        "watch active2" to 0xFF2E7D8A.toInt(),
        "watch active 2" to 0xFF2E7D8A.toInt(),
        "watch active" to 0xFF5B5EA6.toInt()
    )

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

    /** Signature theme colour for the recognised model. */
    fun modelThemeArgb(vararg names: String?): Int? {
        val haystack = " " + names
            .filterNotNull()
            .joinToString(" ") { normalize(it) } + " "
        if (haystack.isBlank()) return null
        return MODEL_THEMES.firstOrNull { (model, _) ->
            haystack.contains(" $model ") ||
                haystack.contains(" $model")
        }?.second
    }

    /**
     * Automatic theme: explicit colour in the name first,
     * then the model signature theme. Null for an
     * unrecognised watch with no colour word (caller keeps
     * the default capsule blue).
     */
    fun automaticColorArgb(vararg names: String?): Int? =
        explicitColorArgb(*names) ?: modelThemeArgb(*names)
}
