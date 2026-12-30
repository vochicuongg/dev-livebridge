package com.kakao.taxi.liveupdate

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.Log
import java.io.ByteArrayOutputStream
import java.lang.reflect.InvocationTargetException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/**
 * Feature F27: Samsung Health Energy Score card.
 *
 * REA (FEATURE-REA.md sec. X/Y): the native Now Brief
 * energy card reads the real score through the official
 * Samsung Health Data SDK (EnergyScoreType, read-only);
 * Health Connect has no Energy Score record type, so no
 * self-computed number is ever labelled Energy Score.
 *
 * The SDK ships only as a proprietary AAR from the
 * Samsung Developer portal (not on Maven, licence bars
 * redistribution), so it is an OPTIONAL local dependency:
 * android/app/libs/samsung-health-data-api-*.aar, picked
 * up by the fileTree in build.gradle.kts when present.
 * This bridge therefore talks to the SDK by reflection
 * only: the app compiles and runs without the AAR (the
 * card then honestly reports sdk_missing), and dropping
 * the official AAR in and rebuilding lights the real
 * read up with no code change. Signatures below are
 * evidenced from the SDK classes bundled in Smart
 * Suggestions 7.3.31.4 (dex method/field tables) plus
 * Samsung's public API reference, not guessed:
 * HealthDataService.getStore(Context),
 * Permission.of(DataTypes.ENERGY_SCORE, AccessType.READ),
 * HealthDataStore.getGrantedPermissionsAsync /
 * requestPermissionsAsync(Set, Activity) /
 * readDataAsync(ReadDataRequest) returning
 * AsyncSingleFuture (Future.get), the builder
 * DataTypes.ENERGY_SCORE.readDataRequestBuilder
 * .setLocalDateFilter(LocalDateFilter.of(start, end))
 * .setOrdering(Ordering.DESC).build(), and each
 * HealthDataPoint answering getStartTime() plus
 * getValue(DataType.EnergyScoreType.ENERGY_SCORE).
 *
 * Distribution gate (sec. X): reading on the owner's own
 * phone works with Samsung Health Developer Mode for
 * Data Read; other users need Samsung partnership
 * approval, otherwise the SDK throws
 * AuthorizationException, surfaced here as the honest
 * "unauthorized" state instead of a fake score.
 */
object NowBriefEnergy {
    private const val TAG = "LiveUpdateListener"
    private const val SHEALTH_PACKAGE =
        "com.sec.android.app.shealth"
    private const val SMART_SUGGESTIONS_PACKAGE =
        "com.samsung.android.smartsuggestions"
    private const val PREFS = "now_brief_energy"
    private const val KEY_SCORE = "score"
    private const val KEY_PREV_SCORE = "prev_score"
    private const val KEY_SCORE_DATE = "score_date"
    private const val KEY_STATE = "state"
    private const val KEY_FETCHED_AT = "fetched_at"
    private const val KEY_PERMISSION_ASKED_AT =
        "permission_asked_at"
    // F94: last refresh outcome in one line, shown
    // small on the empty card and logged, so the
    // exact failure path is visible on device
    // instead of inferred from the state wording.
    private const val KEY_DIAGNOSTIC = "diagnostic"
    // Samsung Health >= 6.30.2 is the SDK floor (sec. X).
    private const val MIN_HEALTH_VERSION = "6.30.2"
    private const val PERMISSION_REASK_MS =
        24L * 60 * 60 * 1000

    // F43: refresh callers queue instead of receiving
    // the stale cache. Before, a second refresh during
    // an in-flight read got statusMap() at once (the old
    // score), and Dart treated that as the fresh result.
    private val refreshLock = Any()
    private var refreshing = false
    private val pendingCallbacks =
        mutableListOf<(Map<String, Any?>) -> Unit>()

    // F87: last background (no-Activity) attempt, so
    // capsule sync / widget wakes cannot hammer the
    // SDK. In-memory only; process death resets it and
    // the next wake simply reads once.
    @Volatile
    private var lastBackgroundAttemptMs = 0L

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun sdkPresent(): Boolean = try {
        Class.forName(
            "com.samsung.android.sdk.health.data" +
                ".HealthDataService"
        )
        true
    } catch (_: Throwable) {
        false
    }

    private fun healthVersion(context: Context): String? =
        try {
            context.packageManager
                .getPackageInfo(SHEALTH_PACKAGE, 0).versionName
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }

    private fun versionAtLeast(
        version: String,
        minimum: String
    ): Boolean {
        fun parts(v: String) = v.split('.')
            .map { it.takeWhile { c -> c.isDigit() }
                .toIntOrNull() ?: 0 }
        val a = parts(version)
        val b = parts(minimum)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return true
    }

    /**
     * Instant cached status for first paint; the refresh
     * merges over it. F69: Energy resets at the local
     * date change like the native Brief — a cached score
     * stamped with any date but today is never exposed,
     * so the card, ranker and widget highlight cannot
     * show yesterday's number (or its delta) as today's.
     * An `ok` cache from a previous day reports the
     * honest `waiting_today` until the SDK returns
     * today's real point.
     */
    fun statusMap(context: Context): Map<String, Any?> =
        synchronized(refreshLock) { statusMapLocked(context) }

    private fun statusMapLocked(
        context: Context
    ): Map<String, Any?> {
        val p = prefs(context)
        val version = healthVersion(context)
        val scoreDate = p.getString(KEY_SCORE_DATE, null)
        val isToday = scoreDate == LocalDate.now().toString()
        val storedState = p.getString(KEY_STATE, null)
        val state = when {
            version == null -> "health_missing"
            !versionAtLeast(version, MIN_HEALTH_VERSION) ->
                "health_old"
            !sdkPresent() -> "sdk_missing"
            storedState == "ok" && !isToday -> "waiting_today"
            else -> storedState ?: "permission_needed"
        }
        val score = p.getInt(KEY_SCORE, -1)
        val prev = p.getInt(KEY_PREV_SCORE, -1)
        return mapOf(
            "state" to state,
            "score" to if (isToday && score in 0..100) {
                score
            } else {
                null
            },
            "prevScore" to if (isToday && prev in 0..100) {
                prev
            } else {
                null
            },
            "scoreDate" to scoreDate,
            "fetchedAt" to p.getLong(KEY_FETCHED_AT, 0L),
            "healthVersion" to version,
            "diagnostic" to p.getString(
                KEY_DIAGNOSTIC, null
            )
        )
    }

    /**
     * Refresh on a background thread. [requestPermission]
     * is the Open-Now-Brief entry (F5 rule: every Brief
     * permission plugs into opening Brief, no settings
     * row); a denied consent is not re-asked for 24h
     * unless [force] (card tap) so opening Brief never
     * nags. Callback runs on the refresh thread.
     */
    fun refresh(
        activity: Activity,
        requestPermission: Boolean,
        force: Boolean,
        callback: (Map<String, Any?>) -> Unit
    ) {
        refreshInternal(
            activity.applicationContext, activity,
            requestPermission, force, callback
        )
    }

    /**
     * F87: capture a just-published score without the
     * Brief page open. Called from capsule sync (app
     * resume, period boundary) and the 30-minute
     * widget wake. No Activity means no consent dialog
     * can ever appear from here: if permission is not
     * already granted the read reports
     * permission_needed and stops. Throttled: at most
     * one attempt a minute while today's score is
     * missing, and a today score younger than 30
     * minutes is left alone (the open page polls
     * revisions at 30s; background only needs to catch
     * publication). The SDK has no change listener, so
     * this is prompt-on-wake, never an instant promise.
     * Skipped entirely when Now Brief is off and no
     * widget is placed, and when the SDK/Health floor
     * cannot be met.
     */
    fun refreshBackground(context: Context) {
        val appContext = context.applicationContext
        val status = statusMap(appContext)
        val state = status["state"] as? String
        if (state == "sdk_missing" ||
            state == "health_missing" ||
            state == "health_old"
        ) {
            return
        }
        val nowMs = System.currentTimeMillis()
        val fetchedAt =
            (status["fetchedAt"] as? Number)?.toLong() ?: 0L
        val hasToday = state == "ok" &&
            status["score"] is Number &&
            status["scoreDate"] == LocalDate.now().toString()
        if (hasToday && nowMs - fetchedAt < 30 * 60_000L) {
            return
        }
        synchronized(refreshLock) {
            if (refreshing) return
            if (nowMs - lastBackgroundAttemptMs < 60_000L) {
                return
            }
            lastBackgroundAttemptMs = nowMs
        }
        val wanted = runCatching {
            ConverterPrefs(appContext).getNowBriefEnabled() ||
                listOf(
                    NowBriefWidget2x1::class.java,
                    NowBriefWidget2x2::class.java,
                    NowBriefWidget4x2::class.java
                ).any { cls ->
                    AppWidgetManager.getInstance(appContext)
                        .getAppWidgetIds(
                            ComponentName(appContext, cls)
                        ).isNotEmpty()
                }
        }.getOrDefault(false)
        if (!wanted) return
        refreshInternal(
            appContext, null,
            requestPermission = false, force = false
        ) { }
    }

    private fun refreshInternal(
        context: Context,
        activity: Activity?,
        requestPermission: Boolean,
        force: Boolean,
        callback: (Map<String, Any?>) -> Unit
    ) {
        synchronized(refreshLock) {
            if (refreshing) {
                pendingCallbacks.add(callback)
                return
            }
            refreshing = true
        }
        saveDiagnostic(
            context,
            "attempt requestPermission=" +
                "$requestPermission force=$force " +
                "activity=${activity != null}"
        )
        Thread {
            // F69: widget highlight follows the score;
            // capture the visible triple so the widget is
            // redrawn only when it actually changes (the
            // 5s watch re-read must not churn widgets),
            // including the new-day reset to waiting.
            fun visible(m: Map<String, Any?>) = Triple(
                m["state"], m["score"], m["scoreDate"]
            )
            val before = visible(statusMap(context))
            val result = try {
                refreshBlocking(
                    context, activity, requestPermission, force
                )
            } catch (t: Throwable) {
                Log.w(TAG, "NowBrief energy refresh failed", t)
                statusMap(context)
            }
            if (visible(result) != before) {
                runCatching {
                    NowBriefWidget.updateAll(
                        context.applicationContext
                    )
                }
            }
            val callbacks = synchronized(refreshLock) {
                refreshing = false
                val all = listOf(callback) +
                    pendingCallbacks.toList()
                pendingCallbacks.clear()
                all
            }
            callbacks.forEach { it(result) }
        }.start()
    }

    private fun saveDiagnostic(
        context: Context,
        diagnostic: String
    ) {
        Log.i(TAG, "NowBrief energy diag $diagnostic")
        prefs(context).edit()
            .putString(KEY_DIAGNOSTIC, diagnostic)
            .apply()
    }

    private fun saveState(context: Context, state: String) {
        prefs(context).edit()
            .putString(KEY_STATE, state)
            .putLong(KEY_FETCHED_AT, System.currentTimeMillis())
            .apply()
    }

    private fun refreshBlocking(
        context: Context,
        activity: Activity?,
        requestPermission: Boolean,
        force: Boolean
    ): Map<String, Any?> {
        val version = healthVersion(context)
        if (version == null) return statusMap(context)
        if (!versionAtLeast(version, MIN_HEALTH_VERSION)) {
            return statusMap(context)
        }
        if (!sdkPresent()) return statusMap(context)
        return try {
            readScore(context, activity, requestPermission, force)
            statusMap(context)
        } catch (t: Throwable) {
            val cause =
                (t as? InvocationTargetException)?.targetException
                    ?: t
            val name = cause.javaClass.simpleName
            Log.w(
                TAG,
                "NowBrief energy read failed: $name " +
                    (cause.message ?: "")
            )
            saveDiagnostic(
                context,
                "error=${cause.javaClass.name} " +
                    (cause.message ?: "").take(120)
            )
            saveState(
                context,
                when {
                    name.contains("Authorization") ->
                        "unauthorized"
                    name.contains("Permission") -> "denied"
                    else -> "error"
                }
            )
            statusMap(context)
        }
    }

    private fun call(
        target: Any,
        method: String,
        vararg args: Any?
    ): Any? {
        val m = target.javaClass.methods.firstOrNull {
            it.name == method &&
                it.parameterCount == args.size
        } ?: throw NoSuchMethodException(
            "${target.javaClass.name}.$method/${args.size}"
        )
        return m.invoke(target, *args)
    }

    private fun futureGet(future: Any?): Any? {
        if (future == null) return null
        val get = future.javaClass.methods.firstOrNull {
            it.name == "get" && it.parameterCount == 2
        } ?: future.javaClass.methods.first {
            it.name == "get" && it.parameterCount == 0
        }
        return if (get.parameterCount == 2) {
            get.invoke(future, 30L, TimeUnit.SECONDS)
        } else {
            get.invoke(future)
        }
    }

    private fun staticField(
        className: String,
        field: String
    ): Any? =
        Class.forName(className).getField(field).get(null)

    private fun readScore(
        context: Context,
        activity: Activity?,
        requestPermission: Boolean,
        force: Boolean
    ) {
        val service = Class.forName(
            "com.samsung.android.sdk.health.data" +
                ".HealthDataService"
        )
        // HealthDataService is a Kotlin object: INSTANCE
        // holds the singleton, getStore is its method.
        val instance = try {
            service.getField("INSTANCE").get(null)
        } catch (_: Throwable) {
            null
        }
        val store = if (instance != null) {
            call(instance, "getStore", context)
        } else {
            service.methods.first {
                it.name == "getStore" &&
                    it.parameterCount == 1
            }.invoke(null, context)
        } ?: throw IllegalStateException("no store")

        val energyType = staticField(
            "com.samsung.android.sdk.health.data.request" +
                ".DataTypes",
            "ENERGY_SCORE"
        )
        val readAccess = staticField(
            "com.samsung.android.sdk.health.data" +
                ".permission.AccessType",
            "READ"
        )
        val permissionClass = Class.forName(
            "com.samsung.android.sdk.health.data" +
                ".permission.Permission"
        )
        val permission = permissionClass.methods.first {
            it.name == "of" && it.parameterCount == 2
        }.invoke(null, energyType, readAccess)
        val wanted = setOf(permission)

        var granted = futureGet(
            call(store, "getGrantedPermissionsAsync", wanted)
        ) as? Set<*> ?: emptySet<Any>()
        Log.i(
            TAG,
            "NowBrief energy granted=" +
                granted.contains(permission)
        )
        if (granted.contains(permission)) {
            // F90: consent is live; clear any stale
            // denial timestamp so a later revocation
            // can re-ask on entry instead of being
            // suppressed for 24h by an old ask.
            prefs(context).edit()
                .remove(KEY_PERMISSION_ASKED_AT).apply()
        }
        if (!granted.contains(permission)) {
            val lastAsk = prefs(context)
                .getLong(KEY_PERMISSION_ASKED_AT, 0L)
            // F87: no Activity (background wake) can
            // never ask; consent stays with opening
            // Brief / the card tap.
            val mayAsk = activity != null &&
                requestPermission && (force ||
                System.currentTimeMillis() - lastAsk >=
                    PERMISSION_REASK_MS)
            if (!mayAsk) {
                // F87: a background wake must not rewrite
                // unauthorized/denied into the generic
                // permission state; only a foreground
                // entry records permission_needed.
                saveDiagnostic(
                    context,
                    "granted=false mayAsk=false " +
                        "activity=${activity != null} " +
                        "requestPermission=" +
                        "$requestPermission force=$force"
                )
                if (activity != null) {
                    saveState(context, "permission_needed")
                }
                return
            }
            // F90: record the ask only on denial below.
            // Recording it before the request meant a
            // granted-then-revoked consent (or a request
            // that threw) suppressed re-asking for 24h
            // and the card stayed permission_needed.
            granted = futureGet(
                call(
                    store,
                    "requestPermissionsAsync",
                    wanted,
                    activity
                )
            ) as? Set<*> ?: emptySet<Any>()
            if (!granted.contains(permission)) {
                prefs(context).edit().putLong(
                    KEY_PERMISSION_ASKED_AT,
                    System.currentTimeMillis()
                ).apply()
                saveDiagnostic(
                    context, "granted=false afterRequest=true"
                )
                saveState(context, "denied")
                return
            }
            prefs(context).edit()
                .remove(KEY_PERMISSION_ASKED_AT).apply()
        }

        // F43: ask the SDK what changed since the last
        // successful read (readChangesAsync, evidenced
        // Samsung API reference: changedDataRequestBuilder
        // .setChangeTimeFilter(LocalTimeFilter.of(from, to))
        // .build(), Change.changeType UPSERT/DELETE with
        // upsertDataPoint). Best-effort by reflection: any
        // failure is logged and the full read below still
        // runs, because the delta row needs the previous
        // day anyway. The probe proves on device whether
        // an intraday revision (64 -> 70) arrives as an
        // UPSERT for today.
        val changedScores = probeChanges(store, energyType, context)

        // Last 7 days, newest first: today's score plus
        // the previous recorded day for the detail card's
        // delta row (native health_score_container).
        val builder = call(
            energyType!!, "getReadDataRequestBuilder"
        ) ?: throw IllegalStateException("no builder")
        val today = LocalDate.now()
        val filterClass = Class.forName(
            "com.samsung.android.sdk.health.data.request" +
                ".LocalDateFilter"
        )
        val filter = filterClass.methods.first {
            it.name == "of" && it.parameterCount == 2
        // F94: end boundary +1 day is safe either
        // way LocalDateFilter treats its end (today's
        // point can never be excluded by an exclusive
        // end; a future point is filtered out below).
        }.invoke(null, today.minusDays(6), today.plusDays(1))
        call(builder, "setLocalDateFilter", filter)
        val desc = staticField(
            "com.samsung.android.sdk.health.data.request" +
                ".Ordering",
            "DESC"
        )
        runCatching { call(builder, "setOrdering", desc) }
        // F49 REA: Smart Suggestions HealthApi.readData
        // sets Ordering.DESC + setLimit(10) and its
        // Energy provider takes the FIRST point. Mirror
        // that exact request shape.
        runCatching { call(builder, "setLimit", 10) }
        val request = call(builder, "build")
        val response = futureGet(
            call(store, "readDataAsync", request)
        )
        val points = extractPoints(response)
        // F48: an empty full read is only no_data when
        // readChanges also brought nothing. A real UPSERT
        // still carries a score for its own date, so it
        // must be used below instead of being discarded.
        if (points.isEmpty() && changedScores.isEmpty()) {
            saveDiagnostic(
                context,
                "granted=true points=0 changes=0 " +
                    "query=${today.minusDays(6)}.." +
                    "${today.plusDays(1)} today=$today"
            )
            saveState(context, "no_data")
            return
        }
        // F48: only the full-read points need the field;
        // the UPSERT-only path must not fail on its lookup.
        val field = if (points.isEmpty()) {
            null
        } else {
            staticField(
                "com.samsung.android.sdk.health.data.request" +
                    ".DataType\$EnergyScoreType",
                "ENERGY_SCORE"
            )
        }
        // F49: a same-day revision can return BOTH the
        // superseded and revised point (device: Brief
        // 64 while Health showed 70). F45 grouped by
        // date and took max getUpdateTime; when update
        // times tie or are absent that kept whichever
        // maximal element came first, which can be the
        // superseded 64. Native REA (Smart Suggestions
        // 7.3.31.4 HealthApi + Energy provider): DESC
        // ordering, limit 10, FIRST point wins. So per
        // local date the first point in SDK response
        // order wins here too; duplicates are logged
        // with score/start/update so the next device
        // test proves which point Samsung returned.
        data class Scored(
            val score: Int,
            val startMs: Long,
            val start: Instant?,
            val updateMs: Long,
            val endMs: Long = 0L,
            val localDate: String? = null
        )
        val byDate = points.mapNotNull { point ->
            val value = runCatching {
                call(point, "getValue", field)
            }.getOrNull() as? Number ?: return@mapNotNull null
            val start = runCatching {
                call(point, "getStartTime")
            }.getOrNull() as? Instant
            val update = runCatching {
                call(point, "getUpdateTime")
            }.getOrNull() as? Instant
            val end = runCatching {
                call(point, "getEndTime")
            }.getOrNull() as? Instant
            val localDate = runCatching {
                call(point, "getLocalDate")
            }.getOrNull()?.toString()
            Scored(
                value.toInt(),
                start?.toEpochMilli() ?: 0L,
                start,
                update?.toEpochMilli()
                    ?: start?.toEpochMilli() ?: 0L,
                end?.toEpochMilli() ?: 0L,
                localDate
            )
        }.also { all ->
            Log.i(
                TAG,
                "NowBrief energy points=" + all.joinToString(
                    ","
                ) {
                    "${it.score}@start=${it.startMs}" +
                        "/update=${it.updateMs}"
                }
            )
        }.groupBy {
            it.start
                ?.atZone(java.time.ZoneId.systemDefault())
                ?.toLocalDate()
        }.values.map { sameDay ->
            // SDK DESC order: first per date is the
            // current revision (native provider route).
            sameDay.first()
        }.sortedByDescending { it.startMs }
        // F45: readChanges UPSERT is the revision signal
        // itself; if the full read still returns the
        // superseded same-day point (SDK cache), the
        // changed score for that date wins.
        val scored = byDate.map { entry ->
            val date = entry.start
                ?.atZone(java.time.ZoneId.systemDefault())
                ?.toLocalDate()
            val changed = date?.let { changedScores[it] }
            if (changed != null && changed != entry.score) {
                Log.i(
                    TAG,
                    "NowBrief energy revision override " +
                        "date=$date ${entry.score} -> $changed"
                )
                entry.copy(score = changed)
            } else {
                entry
            }
        }.toMutableList()
        // F48: an UPSERT for a date the full read did not
        // return joins at ITS OWN date, never at the head:
        // inserting an older day's revision at index 0
        // made it pose as today's score. Re-sort newest
        // first so latest is always the newest real date
        // and prev is the day before it.
        val zone = java.time.ZoneId.systemDefault()
        val scoredDates = scored.mapNotNull {
            it.start?.atZone(zone)?.toLocalDate()
        }.toSet()
        for ((changedDate, changedScore) in changedScores) {
            if (changedDate in scoredDates) continue
            val start = changedDate
                .atStartOfDay(zone).toInstant()
            scored.add(
                Scored(
                    changedScore,
                    start.toEpochMilli(),
                    start,
                    System.currentTimeMillis()
                )
            )
        }
        scored.sortByDescending { it.startMs }
        // F94: never let a future-dated point (query
        // end is today+1) pose as the latest.
        scored.removeAll {
            val d = it.start
                ?.atZone(zone)?.toLocalDate()
            d != null && d.isAfter(today)
        }
        if (scored.isEmpty()) {
            saveDiagnostic(
                context,
                "granted=true points=${points.size} " +
                    "scored=0 today=$today"
            )
            saveState(context, "no_data")
            return
        }
        val latest = scored.first()
        val prev = scored.getOrNull(1)
        val date = latest.start
            ?.atZone(java.time.ZoneId.systemDefault())
            ?.toLocalDate()?.toString()
        // F69: the newest point the SDK has is not
        // today's (early morning, before Health records
        // the new day). Reset like the native Brief:
        // clear the stale snapshot and report
        // waiting_today instead of saving yesterday's
        // score as `ok`. A cached TODAY score is kept —
        // a transient read that only returned older
        // points must not erase it.
        if (date != today.toString()) {
            synchronized(refreshLock) {
                val p = prefs(context)
                if (p.getString(KEY_SCORE_DATE, null) !=
                    today.toString()
                ) {
                    p.edit()
                        .remove(KEY_SCORE)
                        .remove(KEY_PREV_SCORE)
                        .remove(KEY_SCORE_DATE)
                        .putString(KEY_STATE, "waiting_today")
                        .putLong(
                            KEY_FETCHED_AT,
                            System.currentTimeMillis()
                        )
                        .commit()
                }
            }
            saveDiagnostic(
                context,
                "granted=true points=${points.size} " +
                    "latestStart=${latest.start} " +
                    "latestEndMs=${latest.endMs} " +
                    "latestLocalDate=${latest.localDate} " +
                    "latestDate=$date today=$today"
            )
            Log.i(
                TAG,
                "NowBrief energy waiting for today " +
                    "latestDate=$date"
            )
            return
        }
        // F43: score, previous score and date are one
        // snapshot (delta = score - prev, device evidence
        // 29/12: Brief 64 +5 vs Health 70 +6). commit()
        // under the refresh lock so statusMap can never
        // read a torn pair (new score, old prev).
        synchronized(refreshLock) {
            prefs(context).edit()
                .putInt(KEY_SCORE, latest.score)
                .putInt(KEY_PREV_SCORE, prev?.score ?: -1)
                .putString(KEY_SCORE_DATE, date)
                .putString(KEY_STATE, "ok")
                .putLong(
                    KEY_FETCHED_AT,
                    System.currentTimeMillis()
                )
                .commit()
        }
        saveDiagnostic(
            context,
            "granted=true points=${points.size} " +
                "latestDate=$date today=$today ok=true"
        )
        Log.i(
            TAG,
            "NowBrief energy score read ok " +
                "score=${latest.score} date=$date " +
                "prev=${prev?.score}"
        )
    }

    private fun probeChanges(
        store: Any,
        energyType: Any?,
        context: Context
    ): Map<LocalDate, Int> {
        try {
            // F49: do NOT gate the change window on
            // KEY_FETCHED_AT. Every refresh (even one
            // that read the stale 64) advanced that
            // timestamp, so a revision stamped before
            // the last fetch fell out of the 5-minute
            // overlap window forever and 70 could never
            // replace 64. Always ask for the last 48h
            // of changes; the newest UPSERT per date
            // wins below, so re-asking is idempotent.
            val lastFetch = prefs(context)
                .getLong(KEY_FETCHED_AT, 0L)
            val builder = call(
                energyType!!, "getChangedDataRequestBuilder"
            ) ?: return emptyMap()
            val zone = java.time.ZoneId.systemDefault()
            val nowMs = System.currentTimeMillis()
            val fromMs = nowMs - 48L * 60 * 60 * 1000
            val from = Instant.ofEpochMilli(fromMs)
                .atZone(zone).toLocalDateTime()
            Log.i(
                TAG,
                "NowBrief energy changes window " +
                    "from=$from lastFetch=$lastFetch"
            )
            val filterClass = Class.forName(
                "com.samsung.android.sdk.health.data" +
                    ".request.LocalTimeFilter"
            )
            val filter = filterClass.methods.first {
                it.name == "of" && it.parameterCount == 2
            }.invoke(null, from, LocalDateTime.now())
            call(builder, "setChangeTimeFilter", filter)
            val request = call(builder, "build")
            val response = futureGet(
                call(store, "readChangesAsync", request)
            )
            val changes = extractPoints(response)
            val field = staticField(
                "com.samsung.android.sdk.health.data" +
                    ".request.DataType\$EnergyScoreType",
                "ENERGY_SCORE"
            )
            val summary = changes.map { change ->
                val type = runCatching {
                    call(change, "getChangeType")
                }.getOrNull()
                val point = runCatching {
                    call(change, "getUpsertDataPoint")
                }.getOrNull()
                val value = point?.let {
                    runCatching {
                        call(it, "getValue", field)
                    }.getOrNull() as? Number
                }
                val start = point?.let {
                    runCatching {
                        call(it, "getStartTime")
                    }.getOrNull() as? Instant
                }
                val update = point?.let {
                    runCatching {
                        call(it, "getUpdateTime")
                    }.getOrNull() as? Instant
                }
                "$type=${value?.toInt()}" +
                    "@start=${start?.toEpochMilli()}" +
                    "/update=${update?.toEpochMilli()}"
            }
            Log.i(
                TAG,
                "NowBrief energy changes since last read: " +
                    "${changes.size} $summary"
            )
            // F45: newest UPSERT per local date, applied
            // over the full read in readScore.
            val zoneId = java.time.ZoneId.systemDefault()
            return changes.mapNotNull { change ->
                val type = runCatching {
                    call(change, "getChangeType")
                }.getOrNull()?.toString().orEmpty()
                if (!type.contains("UPSERT", true)) {
                    return@mapNotNull null
                }
                val point = runCatching {
                    call(change, "getUpsertDataPoint")
                }.getOrNull() ?: return@mapNotNull null
                val value = runCatching {
                    call(point, "getValue", field)
                }.getOrNull() as? Number
                    ?: return@mapNotNull null
                val start = runCatching {
                    call(point, "getStartTime")
                }.getOrNull() as? Instant
                    ?: return@mapNotNull null
                val update = runCatching {
                    call(point, "getUpdateTime")
                }.getOrNull() as? Instant
                Triple(
                    start.atZone(zoneId).toLocalDate(),
                    value.toInt(),
                    update?.toEpochMilli()
                        ?: start.toEpochMilli()
                )
            }.groupBy { it.first }
                .mapValues { (_, sameDay) ->
                    sameDay.maxByOrNull { it.third }!!.second
                }
        } catch (t: Throwable) {
            val cause =
                (t as? InvocationTargetException)
                    ?.targetException ?: t
            Log.w(
                TAG,
                "NowBrief energy readChanges probe failed: " +
                    cause.javaClass.simpleName + " " +
                    (cause.message ?: "")
            )
            return emptyMap()
        }
    }

    private fun extractPoints(response: Any?): List<Any> {
        if (response == null) return emptyList()
        if (response is List<*>) {
            return response.filterNotNull()
        }
        for (name in listOf(
            "getDataList", "getData", "getList"
        )) {
            val value = runCatching {
                call(response, name)
            }.getOrNull()
            if (value is List<*>) {
                return value.filterNotNull()
            }
        }
        Log.w(
            TAG,
            "NowBrief energy response shape unknown: " +
                response.javaClass.name + " methods=" +
                response.javaClass.methods
                    .map { it.name }.distinct()
                    .filter { it.startsWith("get") }
                    .joinToString(",")
        )
        return emptyList()
    }

    /**
     * Expression mascot for a level, runtime lookup from
     * Smart Suggestions (custom_card_health_energy_score_
     * excellent/good/fair/attention, 195px PNGs in
     * 7.3.31.4; REA sec. Y). His installed 7.3.22.4 may
     * lack them: then the Samsung Health app icon itself
     * is rendered, never a self-drawn mascot/logo.
     */
    fun iconPng(context: Context, level: String): ByteArray? {
        val mascot = drawablePng(
            context,
            SMART_SUGGESTIONS_PACKAGE,
            "custom_card_health_energy_score_$level"
        )
        if (mascot != null) return mascot
        val appIcon = try {
            context.packageManager
                .getApplicationIcon(SHEALTH_PACKAGE)
        } catch (_: Throwable) {
            null
        }
        return appIcon?.let { drawableToPng(it) }
    }

    private fun drawablePng(
        context: Context,
        pkg: String,
        name: String
    ): ByteArray? = try {
        val pkgContext = context.createPackageContext(
            pkg, Context.CONTEXT_IGNORE_SECURITY
        )
        val res = pkgContext.resources
        val id = res.getIdentifier(name, "drawable", pkg)
        Log.i(
            TAG,
            "NowBrief energy icon $name id=$id pkg=$pkg"
        )
        if (id == 0) {
            null
        } else {
            res.getDrawable(id, null)?.let { drawableToPng(it) }
        }
    } catch (t: Throwable) {
        Log.w(TAG, "NowBrief energy icon lookup failed", t)
        null
    }

    private fun drawableToPng(drawable: Drawable): ByteArray? {
        val bitmap = if (drawable is BitmapDrawable &&
            drawable.bitmap != null
        ) {
            drawable.bitmap
        } else {
            val w = drawable.intrinsicWidth
                .takeIf { it > 0 } ?: 192
            val h = drawable.intrinsicHeight
                .takeIf { it > 0 } ?: 192
            Bitmap.createBitmap(
                w, h, Bitmap.Config.ARGB_8888
            ).also { bmp ->
                val canvas = Canvas(bmp)
                drawable.setBounds(0, 0, w, h)
                drawable.draw(canvas)
            }
        }
        val out = ByteArrayOutputStream()
        return if (bitmap.compress(
                Bitmap.CompressFormat.PNG, 100, out
            )
        ) {
            out.toByteArray()
        } else {
            null
        }
    }

    fun openSamsungHealth(context: Context): Boolean =
        try {
            val intent = context.packageManager
                .getLaunchIntentForPackage(SHEALTH_PACKAGE)
            if (intent == null) {
                false
            } else {
                intent.addFlags(
                    android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                )
                context.startActivity(intent)
                true
            }
        } catch (_: Throwable) {
            false
        }
}
