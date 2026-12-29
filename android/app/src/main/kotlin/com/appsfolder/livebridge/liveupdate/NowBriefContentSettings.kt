package com.kakao.taxi.liveupdate

import android.content.Context

/**
 * Feature F47: persisted Now Brief content selection.
 *
 * Native Smart Suggestions separates "Content to
 * include" (selected categories appear when relevant,
 * unselected do not appear) from interests/priority
 * (selected interests appear more often); see
 * FEATURE-REA sec. E/M/AA. LiveBridge only stores the
 * cards it can really render. A missing store is
 * the pre-F47 state, so every existing card defaults
 * to included — music included — with no priority.
 * Once the user saves anything, the stored sets are
 * authoritative, including an intentionally empty
 * included set.
 *
 * F86: weather is the fixed first card — no toggle,
 * cannot be hidden or dragged. A pre-F86 stored
 * exclusion/order migrates on read and on save:
 * weather re-enters included, moves to the front of
 * the order, and leaves prioritized. Mirrors the
 * Dart model invariant.
 */
internal object NowBriefContentSettings {
    private const val PREFS = "livebridge_now_brief_content"
    private const val KEY_CONFIGURED = "configured"
    private const val KEY_INCLUDED = "included"
    private const val KEY_PRIORITIZED = "prioritized"
    private const val KEY_ALARM_MIGRATED = "alarm_migrated"
    private const val KEY_HEALTH_MIGRATED = "health_migrated"
    // F61: decayed interaction learning for the
    // auto-promotion ranker, encoded "id|score|epochMs".
    private const val KEY_INTERACTIONS = "interactions"
    // F77: drag order is a sequence, so it persists as
    // one comma-joined string (StringSet loses order).
    private const val KEY_ORDER = "order"
    private const val KEY_CUSTOM_ORDER = "custom_order"

    const val FIXED_FIRST_CARD_ID = "weather"

    val CARD_IDS = listOf(
        "weather",
        "alarm",
        "energy",
        "health",
        "devices",
        "phone",
        "wellbeing",
        "music",
        "news"
    )

    fun statusMap(context: Context): Map<String, Any> {
        val prefs = context.getSharedPreferences(
            PREFS,
            Context.MODE_PRIVATE
        )
        if (!prefs.getBoolean(KEY_CONFIGURED, false)) {
            return mapOf(
                "included" to CARD_IDS,
                "prioritized" to emptyList<String>(),
                "order" to CARD_IDS,
                "customOrder" to false,
                "interactions" to sanitizeInteractions(
                    prefs.getStringSet(KEY_INTERACTIONS, emptySet())
                )
            )
        }
        var included = sanitize(
            prefs.getStringSet(KEY_INCLUDED, emptySet())
        )
        // F60: the morning-alarm card is new. Users who
        // already configured content before it existed
        // get it included once (the new-card default);
        // after that their toggle choice is authoritative.
        if (!prefs.getBoolean(KEY_ALARM_MIGRATED, false)) {
            included = sanitize(included + "alarm")
            prefs.edit()
                .putBoolean(KEY_ALARM_MIGRATED, true)
                .putStringSet(KEY_INCLUDED, included.toSet())
                .apply()
        }
        // F79: same one-time inclusion for the new
        // Health & Wellness card.
        if (!prefs.getBoolean(KEY_HEALTH_MIGRATED, false)) {
            included = sanitize(included + "health")
            prefs.edit()
                .putBoolean(KEY_HEALTH_MIGRATED, true)
                .putStringSet(KEY_INCLUDED, included.toSet())
                .apply()
        }
        // F86 migration: weather cannot be hidden.
        if (FIXED_FIRST_CARD_ID !in included) {
            included = sanitize(included + FIXED_FIRST_CARD_ID)
            prefs.edit()
                .putStringSet(KEY_INCLUDED, included.toSet())
                .apply()
        }
        val prioritized = sanitize(
            prefs.getStringSet(KEY_PRIORITIZED, emptySet())
        ).filter { it in included && it != FIXED_FIRST_CARD_ID }
        return mapOf(
            "included" to included,
            "prioritized" to prioritized,
            "order" to sanitizeOrder(
                prefs.getString(KEY_ORDER, null)
                    ?.split(",")
            ),
            "customOrder" to prefs.getBoolean(
                KEY_CUSTOM_ORDER, false
            ),
            "interactions" to sanitizeInteractions(
                prefs.getStringSet(KEY_INTERACTIONS, emptySet())
            )
        )
    }

    fun save(
        context: Context,
        included: Collection<String>?,
        prioritized: Collection<String>?,
        interactions: Collection<String>? = null,
        order: Collection<String>? = null,
        customOrder: Boolean = false
    ) {
        // F86: weather always persists included/first.
        val cleanIncluded =
            sanitize((included ?: emptyList()) + FIXED_FIRST_CARD_ID)
        val cleanPrioritized = sanitize(prioritized)
            .filter {
                it in cleanIncluded && it != FIXED_FIRST_CARD_ID
            }
        context.getSharedPreferences(
            PREFS,
            Context.MODE_PRIVATE
        ).edit()
            .putBoolean(KEY_CONFIGURED, true)
            .putBoolean(KEY_ALARM_MIGRATED, true)
            .putStringSet(
                KEY_INCLUDED,
                cleanIncluded.toSet()
            )
            .putStringSet(
                KEY_PRIORITIZED,
                cleanPrioritized.toSet()
            )
            .putString(
                KEY_ORDER,
                sanitizeOrder(order).joinToString(",")
            )
            .putBoolean(KEY_CUSTOM_ORDER, customOrder)
            .apply {
                // Null means "keep learned stats": a
                // customize save must not erase them.
                if (interactions != null) {
                    putStringSet(
                        KEY_INTERACTIONS,
                        sanitizeInteractions(interactions).toSet()
                    )
                }
            }
            .apply()
    }

    /** Unknown ids never persist; order is the base
     * card order, matching the Dart model. */
    internal fun sanitize(
        ids: Collection<String>?
    ): List<String> {
        val wanted = ids?.toSet().orEmpty()
        return CARD_IDS.filter { it in wanted }
    }

    /** F61: only known card ids with numeric
     * score/timestamp persist; anything else is dropped
     * so a corrupt store can never rank a fake card. */
    internal fun sanitizeInteractions(
        raw: Collection<String>?
    ): List<String> {
        val byId = mutableMapOf<String, String>()
        for (item in raw.orEmpty()) {
            val parts = item.split("|")
            if (parts.size != 3) continue
            if (parts[0] !in CARD_IDS) continue
            val score = parts[1].toDoubleOrNull() ?: continue
            val atMs = parts[2].toLongOrNull() ?: continue
            if (score <= 0.0 || atMs <= 0L) continue
            byId[parts[0]] = item
        }
        return CARD_IDS.mapNotNull { byId[it] }
    }
    /** F77: drag order sanitised to a permutation of
     * the real cards; missing cards append in base
     * order, unknown/duplicate ids drop. F86: weather
     * is pinned first whatever a pre-F86 drag stored;
     * the rest keep their relative order. */
    internal fun sanitizeOrder(
        ids: Collection<String>?
    ): List<String> {
        val out = mutableListOf(FIXED_FIRST_CARD_ID)
        for (id in ids.orEmpty()) {
            if (id in CARD_IDS && id !in out) out.add(id)
        }
        for (id in CARD_IDS) {
            if (id !in out) out.add(id)
        }
        return out
    }
}
