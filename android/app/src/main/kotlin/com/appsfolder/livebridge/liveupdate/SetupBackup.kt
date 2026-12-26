package com.kakao.taxi.liveupdate

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Round 577: complete, versioned LiveBridge setup backup.
 *
 * The structured v1 sections remain for compatibility. Schema v2
 * adds every user setup store that v1 missed: external-device
 * toggles and Watch colours (in live_bridge_prefs), real Buds
 * feature settings and Custom EQ, and simulator settings/EQ.
 * Real and simulator Buds stay in separate stores exactly as in
 * the app, so restoring one can never overwrite the other.
 *
 * Runtime state is deliberately excluded: Bluetooth addresses,
 * captured Watch device codes, snapshots, socket methods, ETA
 * learning, pending replies, usage counters and update caches.
 */
internal object SetupBackup {
    const val SCHEMA = "livebridge_settings_backup_v2"
    const val LEGACY_SCHEMA = "livebridge_settings_backup_v1"
    private const val MAX_RAW_CHARS = 5 * 1024 * 1024
    private const val MAX_ENTRIES_PER_STORE = 2_000
    private const val MAX_STRING_CHARS = 512 * 1024
    private const val MAX_SET_ENTRIES = 500

    val stores = listOf(
        "live_bridge_prefs",
        "buds_feature_settings",
        "buds_eq",
        "buds_simulator"
    )

    private val excludedLiveBridgeKeys = setOf(
        "watch_device_codes_v1",
        "update_last_check_at_ms",
        "update_cached_latest_version",
        "update_cached_available",
        "update_last_notified_version"
    )
    private val secretKeyPattern = Regex(
        "(?i)(token|secret|password|credential|cookie|session|auth|address|mac|serial|imei)"
    )
    private val realEqKeyPattern = Regex(
        "^[A-Z][A-Z0-9_]*\\|(ownership|bands|preset|enabled|presetTable)$"
    )
    private val featureKeyPattern = Regex(
        "^(SIM_)?[A-Z][A-Z0-9_]*_[A-Za-z][A-Za-z0-9_]*$"
    )

    fun isAllowedKey(store: String, key: String): Boolean {
        if (key.isBlank() || key.length > 256 ||
            secretKeyPattern.containsMatchIn(key)
        ) return false
        return when (store) {
            "live_bridge_prefs" -> key !in excludedLiveBridgeKeys
            "buds_feature_settings" -> featureKeyPattern.matches(key)
            "buds_eq" -> realEqKeyPattern.matches(key)
            "buds_simulator" -> true
            else -> false
        }
    }

    // Round 614: touchLocked is only a real setting on
    // tap-generation models (Round 613 catalog). A pinch,
    // UNKNOWN or unrecognised model's touchLocked entry is
    // stale, and a non-boolean one would crash the boolean
    // pref reads after import, so JSON import drops both
    // instead of rejecting the whole backup, and export
    // never writes them back out. Keys look like
    // BUDS2_touchLocked / SIM_BUDS3_touchLocked.
    internal fun isTouchLockedKey(store: String, key: String): Boolean =
        store == "buds_feature_settings" &&
            key.endsWith("_touchLocked")

    private fun touchLockedModel(key: String): GalaxyBudsModel? =
        GalaxyBudsModel.entries.firstOrNull {
            it.name == key.removeSuffix("_touchLocked")
                .removePrefix("SIM_")
        }

    private fun touchLockedSupported(
        store: String, key: String
    ): Boolean = isTouchLockedKey(store, key) &&
        touchLockedModel(key)?.hasFeature(
            GalaxyBudsFeature.TOUCH_LOCK
        ) == true

    /** Import: drop touchLocked for a wrong model or type. */
    internal fun shouldDropTouchLockedJson(
        store: String, key: String, type: String?, value: Any?
    ): Boolean = isTouchLockedKey(store, key) &&
        (!touchLockedSupported(store, key) ||
            type != "boolean" || value !is Boolean)

    /** Export: never write a stale/wrong-typed touchLocked. */
    internal fun shouldDropTouchLockedExport(
        store: String, key: String, value: Any?
    ): Boolean = isTouchLockedKey(store, key) &&
        (!touchLockedSupported(store, key) || value !is Boolean)

    fun export(context: Context, legacy: JSONObject): String {
        val setup = JSONObject()
        stores.forEach { store ->
            val values = JSONObject()
            prefs(context, store).all.toSortedMap().forEach { (key, value) ->
                if (isAllowedKey(store, key) &&
                    !shouldDropTouchLockedExport(store, key, value)
                ) {
                    encode(value)?.let { values.put(key, it) }
                }
            }
            setup.put(store, values)
        }
        return JSONObject()
            .put("schema", SCHEMA)
            .put("version", 2)
            .put("exported_at_ms", System.currentTimeMillis())
            .put("setup", setup)
            // Human-readable/legacy-compatible sections.
            .put("settings", legacy.optJSONObject("settings") ?: JSONObject())
            .put("rules", legacy.optJSONObject("rules") ?: JSONObject())
            .put("dictionary", legacy.optJSONObject("dictionary") ?: JSONObject())
            .put(
                "app_presentation",
                legacy.optJSONObject("app_presentation") ?: JSONObject()
            )
            .put(
                "additional_state",
                legacy.optJSONObject("additional_state") ?: JSONObject()
            )
            .toString(2)
    }

    /** Validate without writing; returns preview JSON for the UI. */
    fun preview(raw: String): JSONObject {
        val parsed = parse(raw)
        val counts = JSONObject()
        var total = 0
        parsed.setup.keys().forEach { store ->
            val count = parsed.setup.getJSONObject(store).length()
            counts.put(store, count)
            total += count
        }
        return JSONObject()
            .put("valid", true)
            .put("schema", parsed.schema)
            .put("version", parsed.version)
            .put("exported_at_ms", parsed.exportedAtMs)
            .put("counts", counts)
            .put("total", total)
            .put("legacy_sections", parsed.legacySections)
    }

    /**
     * Validate the complete setup section before any write, then
     * replace allowed keys in each included store. Excluded
     * runtime keys already on this phone are preserved.
     */
    fun importSetup(context: Context, raw: String): Boolean {
        val parsed = runCatching { parse(raw) }.getOrNull() ?: return false
        if (parsed.version < 2) return true // legacy-only backup
        val editors = mutableListOf<SharedPreferences.Editor>()
        parsed.setup.keys().forEach { store ->
            val target = prefs(context, store)
            val editor = target.edit()
            target.all.keys
                .filter { isAllowedKey(store, it) }
                .forEach(editor::remove)
            val values = parsed.setup.getJSONObject(store)
            values.keys().forEach { key ->
                put(editor, key, values.getJSONObject(key))
            }
            editors += editor
        }
        return editors.all { it.commit() }
    }

    private data class Parsed(
        val schema: String,
        val version: Int,
        val exportedAtMs: Long,
        val setup: JSONObject,
        val legacySections: JSONArray
    )

    private fun parse(raw: String): Parsed {
        require(raw.length in 2..MAX_RAW_CHARS)
        val root = JSONObject(raw)
        val schema = root.optString("schema")
        val legacySections = JSONArray()
        listOf(
            "settings", "rules", "dictionary",
            "app_presentation", "additional_state"
        ).forEach { section ->
            root.opt(section)?.let {
                require(it is JSONObject)
                legacySections.put(section)
            }
        }
        if (schema == LEGACY_SCHEMA || schema.isBlank()) {
            require(legacySections.length() > 0)
            return Parsed(
                schema.ifBlank { LEGACY_SCHEMA }, 1,
                root.optLong("exported_at_ms", 0L),
                JSONObject(), legacySections
            )
        }
        require(schema == SCHEMA)
        require(root.optInt("version", -1) == 2)
        val setup = root.getJSONObject("setup")
        setup.keys().forEach { store ->
            require(store in stores)
            val values = setup.getJSONObject(store)
            require(values.length() <= MAX_ENTRIES_PER_STORE)
            // Snapshot the keys: stale touchLocked entries
            // are dropped below, mutating the object.
            values.keys().asSequence().toList().forEach { key ->
                require(isAllowedKey(store, key))
                if (isTouchLockedKey(store, key)) {
                    val entry = values.optJSONObject(key)
                    if (entry == null ||
                        shouldDropTouchLockedJson(
                            store, key,
                            entry.optString("type").ifBlank { null },
                            entry.opt("value")
                        )
                    ) {
                        values.remove(key)
                        return@forEach
                    }
                }
                validate(values.getJSONObject(key))
            }
        }
        require(setup.length() > 0)
        return Parsed(
            schema, 2, root.optLong("exported_at_ms", 0L),
            setup, legacySections
        )
    }

    private fun prefs(context: Context, store: String) =
        context.applicationContext
            .getSharedPreferences(store, Context.MODE_PRIVATE)

    private fun encode(value: Any?): JSONObject? = when (value) {
        is Boolean -> typed("boolean", value)
        is Int -> typed("int", value)
        is Long -> typed("long", value)
        is Float -> typed("float", value.toDouble())
        is String -> typed("string", value)
        is Set<*> -> JSONObject()
            .put("type", "string_set")
            .put("value", JSONArray(value.filterIsInstance<String>().sorted()))
        else -> null
    }

    private fun typed(type: String, value: Any) =
        JSONObject().put("type", type).put("value", value)

    private fun validate(entry: JSONObject) {
        when (entry.getString("type")) {
            "boolean" -> entry.getBoolean("value")
            "int" -> entry.getInt("value")
            "long" -> entry.getLong("value")
            "float" -> require(entry.getDouble("value").isFinite())
            "string" -> require(
                entry.getString("value").length <= MAX_STRING_CHARS
            )
            "string_set" -> {
                val values = entry.getJSONArray("value")
                require(values.length() <= MAX_SET_ENTRIES)
                for (i in 0 until values.length()) {
                    require(values.getString(i).length <= 1_024)
                }
            }
            else -> error("Unsupported setup value type")
        }
    }

    private fun put(
        editor: SharedPreferences.Editor,
        key: String,
        entry: JSONObject
    ) {
        when (entry.getString("type")) {
            "boolean" -> editor.putBoolean(key, entry.getBoolean("value"))
            "int" -> editor.putInt(key, entry.getInt("value"))
            "long" -> editor.putLong(key, entry.getLong("value"))
            "float" -> editor.putFloat(
                key, entry.getDouble("value").toFloat()
            )
            "string" -> editor.putString(key, entry.getString("value"))
            "string_set" -> {
                val values = entry.getJSONArray("value")
                editor.putStringSet(
                    key,
                    (0 until values.length())
                        .map { values.getString(it) }
                        .toSet()
                )
            }
        }
    }
}
