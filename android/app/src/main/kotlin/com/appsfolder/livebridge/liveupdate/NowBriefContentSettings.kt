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
 * eight cards it can really render. A missing store is
 * the pre-F47 state, so every existing card defaults
 * to included — music included — with no priority.
 * Once the user saves anything, the stored sets are
 * authoritative, including an intentionally empty
 * included set.
 */
internal object NowBriefContentSettings {
    private const val PREFS = "livebridge_now_brief_content"
    private const val KEY_CONFIGURED = "configured"
    private const val KEY_INCLUDED = "included"
    private const val KEY_PRIORITIZED = "prioritized"
    private const val KEY_ALARM_MIGRATED = "alarm_migrated"

    val CARD_IDS = listOf(
        "weather",
        "alarm",
        "energy",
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
                "prioritized" to emptyList<String>()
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
        val prioritized = sanitize(
            prefs.getStringSet(KEY_PRIORITIZED, emptySet())
        ).filter { it in included }
        return mapOf(
            "included" to included,
            "prioritized" to prioritized
        )
    }

    fun save(
        context: Context,
        included: Collection<String>?,
        prioritized: Collection<String>?
    ) {
        val cleanIncluded = sanitize(included)
        val cleanPrioritized = sanitize(prioritized)
            .filter { it in cleanIncluded }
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
}
