package com.kakao.taxi.liveupdate

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.Geocoder
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.util.Log
import androidx.core.content.ContextCompat
import android.graphics.Bitmap
import android.graphics.Canvas
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.time.LocalDateTime
import kotlin.math.round
import java.util.concurrent.ConcurrentHashMap

/**
 * Feature F4/F26: opt-in weather location for Now Brief.
 *
 * Fine location is requested only through 'Mở Now Brief'
 * so the card can name the real ward (Cường in Tân Thới
 * Hòa saw only 'Thành phố Hồ Chí Minh' from the old coarse
 * fix rounded to 2 decimals before geocoding). F59:
 * exact coordinates stay in memory only for on-device
 * reverse geocoding; Open-Meteo receives 2 decimals.
 * F66: every Brief entry checks the current location;
 * a moved rounded cell or 30-minute-old weather then
 * refetches weather + ward. Only the latest ward and
 * its 3-decimal cell (~110 m) are stored, never exact
 * coordinates or a location history, and there is no
 * district/city fallback. If Android cannot name the
 * ward, the card shows no place rather than a broader,
 * wrong-looking one. Approximate permission still
 * fetches weather, but never names a ward.
 *
 * Automatic 30-minute checks run while Brief is open,
 * on return to the foreground, and from an inexact
 * alarm / the widget's 30-minute update. Android does
 * not give a background receiver/widget foreground-only
 * location: without ACCESS_BACKGROUND_LOCATION (not
 * declared or requested here) or a location foreground
 * service, that wake can only use a genuinely fresh
 * fix if Android still allows one; otherwise it leaves
 * the cache untouched and the next entry catches up.
 * Doze/standby may also delay the inexact alarm.
 *
 * Samsung Weather REA (daemonapp 1.7.30.61): the
 * exported WeatherContentProvider has no manifest
 * readPermission, but query() runs
 * CheckCpCallerPermission (system uid or Samsung corp
 * app allowlist) before returning rows; the system
 * provider is signatureOrSystem-gated. Widgets are a
 * user-bound display surface, not a data API. There is
 * no legitimate third-party location/data route, so
 * LiveBridge does not query/scrape Samsung Weather;
 * Open-Meteo + Android Geocoder remain the fallback.
 */
internal object NowBriefWeather {
    private const val SAMSUNG_WEATHER_PACKAGE =
        "com.sec.android.daemonapp"
    private const val PREFS = "livebridge_now_brief_weather"
    private const val KEY_DENIED = "denied"
    private const val KEY_TEMP = "temp"
    private const val KEY_CODE = "code"
    private const val KEY_HIGH = "high"
    private const val KEY_LOW = "low"
    private const val KEY_FETCHED_AT = "fetched_at"
    private const val KEY_UV = "uv_index"
    private const val KEY_AQI = "us_aqi"
    private const val KEY_HUMIDITY = "humidity"
    private const val KEY_WIND = "wind_speed"
    private const val KEY_APPARENT = "apparent_temperature"
    // F60: v2 re-asks once on first F60 open for
    // coarse-only users whose earlier approximate choice
    // left the ward permanently blank (screenshot
    // 29/12 21:27). Keeping approximate again stops it.
    private const val KEY_FINE_UPGRADE_ASKED =
        "fine_upgrade_asked_v60"
    private const val KEY_PERMANENT_DENIED = "permanent_denied"
    private const val KEY_IS_DAY = "is_day"
    private const val KEY_HOURLY = "hourly_json"
    private const val KEY_SUNSET = "sunset"
    // F60 amendment: real sunrise/sunset today +
    // tomorrow for the six-column strip event columns.
    private const val KEY_SUNRISE = "sunrise"
    private const val KEY_TOMORROW_SUNRISE =
        "tomorrow_sunrise"
    private const val KEY_TOMORROW_SUNSET =
        "tomorrow_sunset"
    private const val KEY_SUN_TIMES_FETCHED =
        "sun_times_fetched"
    private const val KEY_TOMORROW_HIGH = "tomorrow_high"
    private const val KEY_TOMORROW_LOW = "tomorrow_low"
    private const val KEY_YESTERDAY_HIGH = "yesterday_high"
    private const val KEY_YESTERDAY_LOW = "yesterday_low"
    // F66 latest-location state only: rounded cell +
    // ward + timestamps. No exact coords, no history.
    private const val KEY_LOCATION_CELL =
        "location_cell"
    private const val KEY_WARD = "ward"
    private const val KEY_LOCATION_CHECKED_AT =
        "location_checked_at"
    private const val KEY_LOCATION_ATTEMPT_AT =
        "location_attempt_at"
    private const val STALE_MS = 30L * 60L * 1000L
    private const val REQUEST_CODE_PERIODIC = 41141

    // F59/F66: ward resolved from the current precise
    // fix; latest ward persists for widget/process
    // restart, never city-level.
    @Volatile private var currentWard: String? = null
    @Volatile private var currentWardSource: String? = null
    // F60 reverse-geocode cache: rounded 3dp cell ->
    // ward, memory only, 30 min. Fair-use + entry perf:
    // reopening Brief in the same place does not repeat
    // the external lookup.
    @Volatile private var wardCacheCell: String? = null
    @Volatile private var wardCacheName: String? = null
    @Volatile private var wardCacheAt: Long = 0L

    /**
     * F62 amendment: tapping a weather card that already
     * has real data opens Samsung Weather itself. This is
     * only a launcher open; the REA provider gate above
     * still forbids reading Samsung Weather data.
     * False = Samsung Weather absent/unopenable.
     */
    fun openSamsungWeather(context: Context): Boolean {
        // F65 REA (daemonapp 1.7.30.61 manifest + dex):
        // AppLauncherActivity carries MAIN/LAUNCHER but
        // enabled=false, so getLaunchIntentForPackage
        // returns null and the F62 tap silently failed.
        // The enabled external entry is
        // AppSearchableActivity (MAIN +
        // SEARCHABLE_ACTIVITY); it checks network/saved
        // locations, then clones the intent onto
        // com.sec.android.daemonapp.app.MainActivity with
        // action internal.DETAIL, externalFrom=273 and
        // NEW_TASK|CLEAR_TOP|SINGLE_TOP. MainActivity is
        // exported with no permission, so that direct
        // route is the first fallback; internal.APP and
        // the package launcher intent cover other builds.
        val searchable = Intent(Intent.ACTION_MAIN)
            .setComponent(
                ComponentName(
                    SAMSUNG_WEATHER_PACKAGE,
                    "com.samsung.android.weather.app." +
                        "AppSearchableActivity"
                )
            )
            .addCategory(
                "com.samsung.android.smartsuggestions." +
                    "search.category.SEARCHABLE_ACTIVITY"
            )
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (tryStart(context, searchable)) return true
        val detail = Intent(
            "com.samsung.android.weather.intent.action." +
                "internal.DETAIL"
        )
            .setComponent(
                ComponentName(
                    SAMSUNG_WEATHER_PACKAGE,
                    "com.sec.android.daemonapp.app.MainActivity"
                )
            )
            .putExtra("externalFrom", 273)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        if (tryStart(context, detail)) return true
        val app = Intent(
            "com.samsung.android.weather.intent.action." +
                "internal.APP"
        )
            .setPackage(SAMSUNG_WEATHER_PACKAGE)
            .addCategory(Intent.CATEGORY_DEFAULT)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (tryStart(context, app)) return true
        val launch = context.packageManager
            .getLaunchIntentForPackage(SAMSUNG_WEATHER_PACKAGE)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: return false
        return tryStart(context, launch)
    }

    private fun tryStart(
        context: Context, intent: Intent
    ): Boolean = runCatching {
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    fun hasFinePermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

    fun hasCoarsePermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

    /** Either precision can fetch weather. */
    fun hasPermission(context: Context): Boolean =
        hasFinePermission(context) ||
            hasCoarsePermission(context)

    /**
     * F26: existing coarse-only users get one fine upgrade
     * prompt from 'Mở Now Brief'. If they keep approximate,
     * the asked flag stops the prompt nagging every open.
     */
    fun needsFineUpgrade(context: Context): Boolean =
        !hasFinePermission(context) &&
            !prefs(context).getBoolean(
                KEY_FINE_UPGRADE_ASKED, false
            )

    fun markFineUpgradeAsked(context: Context) {
        prefs(context).edit()
            .putBoolean(KEY_FINE_UPGRADE_ASKED, true)
            .apply()
    }

    fun markDenied(context: Context, permanent: Boolean = false) {
        prefs(context).edit()
            .putBoolean(KEY_DENIED, true)
            .putBoolean(KEY_PERMANENT_DENIED, permanent)
            .apply()
    }

    /** True after a denial with no rationale left: Open must
     * not nag again (Feature F5). */
    fun isPermanentlyDenied(context: Context): Boolean =
        !hasPermission(context) &&
            prefs(context).getBoolean(KEY_PERMANENT_DENIED, false)

    fun statusMap(context: Context): Map<String, Any?> {
        val prefs = prefs(context)
        val fetchedAt = prefs.getLong(KEY_FETCHED_AT, 0L)
        val placeName = if (hasPermission(context) &&
            fetchedAt > 0L
        ) {
            currentWard ?: prefs.getString(KEY_WARD, null)
        } else {
            null
        }
        return mapOf(
            "permissionGranted" to hasPermission(context),
            "finePermissionGranted" to
                hasFinePermission(context),
            "denied" to prefs.getBoolean(KEY_DENIED, false),
            "temperature" to if (fetchedAt > 0L) {
                prefs.getFloat(KEY_TEMP, Float.NaN).toDouble()
            } else {
                null
            },
            "weatherCode" to if (fetchedAt > 0L) {
                prefs.getInt(KEY_CODE, -1)
            } else {
                null
            },
            "high" to if (fetchedAt > 0L) {
                prefs.getFloat(KEY_HIGH, Float.NaN).toDouble()
            } else {
                null
            },
            "low" to if (fetchedAt > 0L) {
                prefs.getFloat(KEY_LOW, Float.NaN).toDouble()
            } else {
                null
            },
            "fetchedAt" to fetchedAt,
            "uvIndex" to if (fetchedAt > 0L &&
                prefs.contains(KEY_UV)
            ) {
                prefs.getFloat(KEY_UV, Float.NaN).toDouble()
            } else {
                null
            },
            "usAqi" to if (fetchedAt > 0L && prefs.contains(KEY_AQI)) {
                prefs.getInt(KEY_AQI, -1)
            } else {
                null
            },
            "humidity" to if (fetchedAt > 0L &&
                prefs.contains(KEY_HUMIDITY)
            ) prefs.getFloat(KEY_HUMIDITY, Float.NaN).toDouble() else null,
            "windSpeed" to if (fetchedAt > 0L &&
                prefs.contains(KEY_WIND)
            ) prefs.getFloat(KEY_WIND, Float.NaN).toDouble() else null,
            "apparentTemperature" to if (fetchedAt > 0L &&
                prefs.contains(KEY_APPARENT)
            ) prefs.getFloat(KEY_APPARENT, Float.NaN).toDouble() else null,
            "placeName" to placeName,
            "placeLevel" to if (placeName == null) null else 0,
            "locationCheckedAt" to
                prefs.getLong(KEY_LOCATION_CHECKED_AT, 0L),
            "locationAttemptAt" to
                prefs.getLong(KEY_LOCATION_ATTEMPT_AT, 0L),
            "placeSource" to currentWardSource,
            "isDay" to if (fetchedAt > 0L &&
                prefs.contains(KEY_IS_DAY)
            ) {
                prefs.getBoolean(KEY_IS_DAY, true)
            } else {
                null
            },
            "hourly" to hourlyList(context),
            "sunset" to if (fetchedAt > 0L) {
                prefs.getString(KEY_SUNSET, null)
            } else {
                null
            },
            "sunrise" to if (fetchedAt > 0L) {
                prefs.getString(KEY_SUNRISE, null)
            } else {
                null
            },
            "tomorrowSunrise" to if (fetchedAt > 0L) {
                prefs.getString(KEY_TOMORROW_SUNRISE, null)
            } else {
                null
            },
            "tomorrowSunset" to if (fetchedAt > 0L) {
                prefs.getString(KEY_TOMORROW_SUNSET, null)
            } else {
                null
            },
            "sunTimesFetched" to
                prefs.getBoolean(KEY_SUN_TIMES_FETCHED, false),
            "tomorrowHigh" to if (fetchedAt > 0L &&
                prefs.contains(KEY_TOMORROW_HIGH)
            ) {
                prefs.getFloat(KEY_TOMORROW_HIGH, Float.NaN)
                    .toDouble()
            } else {
                null
            },
            "tomorrowLow" to if (fetchedAt > 0L &&
                prefs.contains(KEY_TOMORROW_LOW)
            ) {
                prefs.getFloat(KEY_TOMORROW_LOW, Float.NaN)
                    .toDouble()
            } else {
                null
            },
            // F56: yesterday range for the native
            // "Today's temperature" comparison row.
            "yesterdayHigh" to if (fetchedAt > 0L &&
                prefs.contains(KEY_YESTERDAY_HIGH)
            ) {
                prefs.getFloat(KEY_YESTERDAY_HIGH, Float.NaN)
                    .toDouble()
            } else {
                null
            },
            "yesterdayLow" to if (fetchedAt > 0L &&
                prefs.contains(KEY_YESTERDAY_LOW)
            ) {
                prefs.getFloat(KEY_YESTERDAY_LOW, Float.NaN)
                    .toDouble()
            } else {
                null
            },
            // F15: real Samsung Weather icon rendered at
            // runtime from com.sec.android.daemonapp
            // (weather_ic_* vector, REA 1.7.30.61); null when
            // the package/resource is unreadable, Dart then
            // draws the measured fallback. No copied asset.
            "iconPng" to if (fetchedAt > 0L) {
                weatherIconPng(
                    context,
                    prefs.getInt(KEY_CODE, -1),
                    prefs.getBoolean(KEY_IS_DAY, true)
                )
            } else {
                null
            },
            // F60 perf: render a sun icon only when its
            // event is inside the six-hour strip window.
            "sunriseIconPng" to sunIconIfInWindow(
                context, prefs, KEY_SUNRISE,
                KEY_TOMORROW_SUNRISE, "ic_widget_sunrise"
            ),
            "sunsetIconPng" to sunIconIfInWindow(
                context, prefs, KEY_SUNSET,
                KEY_TOMORROW_SUNSET, "ic_widget_sunset"
            ),
            "permanentDenied" to isPermanentlyDenied(context)
        )
    }

    private enum class RefreshMode { FORCE, ENTRY, PERIODIC }

    /** F66: force a location + weather fetch (tap/grant). */
    fun fetch(context: Context, done: (Boolean) -> Unit) =
        refresh(context, RefreshMode.FORCE, done)

    /**
     * F66: every Now Brief entry checks where the user
     * is now. A moved 3dp cell, stale weather or a
     * missing ward refetches; the same cell with fresh
     * weather only re-arms the 30-minute timer, so
     * reopening Brief at home costs one location fix,
     * not a weather round trip.
     */
    fun refreshOnEntry(
        context: Context,
        done: (Boolean) -> Unit = {}
    ) = refresh(context, RefreshMode.ENTRY, done)

    /**
     * F66: 30-minute automatic check (page timer,
     * inexact alarm, widget update). Due only when the
     * last successful check / attempt is 30 minutes
     * old, so the three triggers cannot stack fetches.
     */
    fun refreshPeriodic(
        context: Context,
        done: (Boolean) -> Unit = {}
    ) {
        val appContext = context.applicationContext
        if (!hasPermission(appContext) || !isActive(appContext)) {
            cancelPeriodic(appContext)
            done(false)
            return
        }
        if (!isDue(appContext)) {
            schedulePeriodic(appContext)
            done(true)
            return
        }
        refresh(appContext, RefreshMode.PERIODIC, done)
    }

    private fun lastActivityAt(context: Context): Long {
        val prefs = prefs(context)
        return maxOf(
            prefs.getLong(KEY_FETCHED_AT, 0L),
            prefs.getLong(KEY_LOCATION_CHECKED_AT, 0L),
            prefs.getLong(KEY_LOCATION_ATTEMPT_AT, 0L)
        )
    }

    private fun isDue(context: Context): Boolean =
        System.currentTimeMillis() - lastActivityAt(context) >=
            STALE_MS

    /** Brief enabled or a home widget placed. */
    private fun isActive(context: Context): Boolean {
        if (ConverterPrefs(context).getNowBriefEnabled()) {
            return true
        }
        val manager = AppWidgetManager.getInstance(context)
        return listOf(
            "NowBriefWidget2x1",
            "NowBriefWidget2x2",
            "NowBriefWidget4x2"
        ).any { name ->
            runCatching {
                manager.getAppWidgetIds(
                    ComponentName(
                        context,
                        "com.kakao.taxi.liveupdate.$name"
                    )
                ).isNotEmpty()
            }.getOrDefault(false)
        }
    }

    private fun periodicPendingIntent(
        context: Context
    ): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE_PERIODIC,
        Intent(context, NowBriefWeatherReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or
            PendingIntent.FLAG_IMMUTABLE
    )

    /**
     * F66 inexact 30-minute wake. No exact-alarm or
     * background-location permission is requested;
     * Android may delay this under Doze/standby, and a
     * background wake still cannot read foreground-only
     * location (see class doc).
     */
    fun schedulePeriodic(context: Context) {
        val appContext = context.applicationContext
        if (!hasPermission(appContext) || !isActive(appContext)) {
            cancelPeriodic(appContext)
            return
        }
        val alarmManager = appContext.getSystemService(
            Context.ALARM_SERVICE
        ) as? AlarmManager ?: return
        val now = System.currentTimeMillis()
        val triggerAt = minOf(
            maxOf(
                lastActivityAt(appContext) + STALE_MS,
                now + 60_000L
            ),
            now + STALE_MS
        )
        runCatching {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAt,
                periodicPendingIntent(appContext)
            )
        }
    }

    fun cancelPeriodic(context: Context) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(
            Context.ALARM_SERVICE
        ) as? AlarmManager ?: return
        runCatching {
            alarmManager.cancel(periodicPendingIntent(appContext))
        }
    }

    /**
     * Rounded place cell: 3dp (~110 m) only for a
     * ward-grade fine fix; approximate/coarse fixes use
     * 2dp (~1.1 km) so obfuscation jitter cannot look
     * like moving on every entry.
     */
    private fun placeCell(
        context: Context, location: Location
    ): String {
        val precise = hasFinePermission(context) &&
            location.hasAccuracy() && location.accuracy <= 100f
        val scale = if (precise) 1000.0 else 100.0
        val format = if (precise) "%.3f,%.3f" else "%.2f,%.2f"
        return String.format(
            Locale.US, format,
            round(location.latitude * scale) / scale,
            round(location.longitude * scale) / scale
        )
    }

    // F16: one fetch at a time; concurrent callers (page
    // open, periodic alarm, widget) share it instead of
    // stacking location + network round trips.
    private val fetchLock = Any()
    private var fetching = false
    private val fetchWaiters =
        mutableListOf<Pair<RefreshMode, (Boolean) -> Unit>>()
    @Volatile private var lastEntryStartedAt: Long = 0L
    @Volatile private var wardAttemptCell: String? = null
    @Volatile private var wardAttemptAt: Long = 0L

    private fun refresh(
        context: Context,
        mode: RefreshMode,
        done: (Boolean) -> Unit
    ) {
        val appContext = context.applicationContext
        if (!hasPermission(appContext)) {
            cancelPeriodic(appContext)
            done(false)
            return
        }
        val now = System.currentTimeMillis()
        var throttledEntry = false
        synchronized(fetchLock) {
            if (fetching) {
                fetchWaiters.add(mode to done)
                return
            }
            // Entry + resume can land seconds apart for
            // one visit; one location check covers both.
            if (mode == RefreshMode.ENTRY &&
                now - lastEntryStartedAt < 10_000L &&
                lastActivityAt(appContext) > 0L
            ) {
                throttledEntry = true
            } else {
                fetching = true
                if (mode == RefreshMode.ENTRY) {
                    lastEntryStartedAt = now
                }
            }
        }
        if (throttledEntry) {
            done(true)
            return
        }
        val finish: (Boolean) -> Unit = { ok ->
            val waiters:
                List<Pair<RefreshMode, (Boolean) -> Unit>>
            synchronized(fetchLock) {
                fetching = false
                waiters = fetchWaiters.toList()
                fetchWaiters.clear()
            }
            // An entry/force caller queued behind a
            // background periodic check that Android
            // denied a fresh fix must retry in the
            // foreground, not inherit that failure.
            val stronger = waiters
                .map { it.first }
                .firstOrNull { it != RefreshMode.PERIODIC }
            if (!ok && mode == RefreshMode.PERIODIC &&
                stronger != null
            ) {
                refresh(appContext, stronger) { retryOk ->
                    done(retryOk)
                    waiters.forEach { it.second(retryOk) }
                }
            } else {
                // Widget bitmaps + status reads stay off
                // the location callback (main) thread;
                // callers still see updated cache/widget.
                Thread {
                    if (ok) {
                        runCatching {
                            NowBriefWidget.updateAll(appContext)
                        }
                    }
                    schedulePeriodic(appContext)
                    done(ok)
                    waiters.forEach { it.second(ok) }
                }.start()
            }
        }
        prefs(appContext).edit()
            .putBoolean(KEY_DENIED, false)
            .putBoolean(KEY_PERMANENT_DENIED, false)
            .putLong(KEY_LOCATION_ATTEMPT_AT, now)
            .apply()
        currentLocation(appContext) { result ->
            if (result == null) {
                finish(false)
                return@currentLocation
            }
            val location = result.location
            val checkedAt = System.currentTimeMillis()
            val fixAgeMs = checkedAt - location.time
            val freshFix = fixAgeMs in -60_000L..120_000L
            // A background alarm/widget wake must never
            // pass an old last-known point off as the new
            // place. Foreground-only permission normally
            // yields no fresh fix there; keep the cache
            // and let the next entry catch up.
            if (mode == RefreshMode.PERIODIC && !freshFix) {
                Log.i(
                    "LiveUpdateListener",
                    "NowBrief periodic skipped staleFix " +
                        "ageSec=" + (fixAgeMs / 1000L)
                )
                finish(false)
                return@currentLocation
            }
            val cell = placeCell(appContext, location)
            val prefs = prefs(appContext)
            val previousCell =
                prefs.getString(KEY_LOCATION_CELL, null)
            val moved = previousCell != null &&
                previousCell != cell
            val fetchedAt = prefs.getLong(KEY_FETCHED_AT, 0L)
            val stale = checkedAt - fetchedAt >= STALE_MS
            val knownWard = currentWard
                ?: prefs.getString(KEY_WARD, null)
            Log.i(
                "LiveUpdateListener",
                "NowBrief location check mode=$mode " +
                    "moved=$moved stale=$stale " +
                    "freshFix=$freshFix"
            )
            fun fetchWeather(wardMoved: Boolean) {
                if (moved || wardMoved) {
                    // The old ward must not label the new
                    // place while the fetch is in flight
                    // or if it fails.
                    currentWard = null
                    currentWardSource = null
                    prefs(appContext).edit()
                        .remove(KEY_WARD).apply()
                }
                Thread {
                    var ward: Pair<String?, String?> =
                        null to null
                    val wardThread = Thread {
                        ward = if (result.wardEligible) {
                            wardName(
                                appContext,
                                location.latitude,
                                location.longitude
                            )
                        } else {
                            null to null
                        }
                    }
                    wardThread.start()
                    val ok = runCatching {
                        fetchOpenMeteo(
                            appContext,
                            location.latitude,
                            location.longitude,
                            cell,
                            keepWard = if (moved || wardMoved) {
                                null
                            } else {
                                knownWard
                            }
                        ) {
                            wardThread.join(7_000L)
                            ward
                        }
                    }.getOrDefault(false)
                    if (ok) {
                        prefs(appContext).edit()
                            .putLong(
                                KEY_LOCATION_CHECKED_AT,
                                System.currentTimeMillis()
                            )
                            .apply()
                    }
                    finish(ok)
                }.start()
            }
            if (mode != RefreshMode.FORCE && !moved &&
                previousCell == cell && !stale &&
                fetchedAt > 0L
            ) {
                if (knownWard != null && result.wardEligible) {
                    // Same rounded cell can still cross a
                    // ward boundary. On-device Geocoder
                    // checks that on entry without a
                    // weather round trip; only a different
                    // ward refetches.
                    Thread {
                        val ward = androidWardName(
                            appContext,
                            location.latitude,
                            location.longitude
                        )
                        if (ward != null && ward != knownWard) {
                            fetchWeather(wardMoved = true)
                        } else {
                            prefs(appContext).edit()
                                .putLong(
                                    KEY_LOCATION_CHECKED_AT,
                                    checkedAt
                                )
                                .apply()
                            finish(true)
                        }
                    }.start()
                    return@currentLocation
                }
                if (knownWard != null || !result.wardEligible) {
                    prefs.edit()
                        .putLong(KEY_LOCATION_CHECKED_AT, checkedAt)
                        .apply()
                    finish(true)
                    return@currentLocation
                }
                // Same place, fresh weather, ward still
                // missing: resolve the ward only, at most
                // once per cell per 30 minutes.
                if (wardAttemptCell == cell &&
                    checkedAt - wardAttemptAt < STALE_MS
                ) {
                    prefs.edit()
                        .putLong(KEY_LOCATION_CHECKED_AT, checkedAt)
                        .apply()
                    finish(true)
                    return@currentLocation
                }
                wardAttemptCell = cell
                wardAttemptAt = checkedAt
                Thread {
                    val ward = wardName(
                        appContext,
                        location.latitude,
                        location.longitude
                    )
                    currentWard = ward.first
                    currentWardSource = ward.second
                    val editor = prefs(appContext).edit()
                        .putLong(KEY_LOCATION_CHECKED_AT, checkedAt)
                    if (ward.first != null) {
                        editor.putString(KEY_WARD, ward.first)
                    }
                    editor.apply()
                    finish(ward.first != null)
                }.start()
                return@currentLocation
            }
            fetchWeather(wardMoved = false)
        }
    }

    private data class LocationResult(
        val location: Location,
        val wardEligible: Boolean
    )

    /**
     * F59 current fix. With fine permission, always ask
     * for a fresh fused/GPS fix (8 s) instead of trusting
     * a 30-minute last-known city-grade point. A fix may
     * name the ward only when it is fresh (<=60 s) and
     * accurate (<=100 m); otherwise it can still fetch
     * weather, but placeName stays null. Exact
     * coordinates exist only in this in-memory result.
     */
    private fun currentLocation(
        context: Context,
        done: (LocationResult?) -> Unit
    ) {
        val manager = context.getSystemService(
            Context.LOCATION_SERVICE
        ) as? LocationManager
        if (manager == null) {
            done(null)
            return
        }
        val candidates = runCatching {
            listOf(
                LocationManager.FUSED_PROVIDER,
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER
            ).mapNotNull { provider ->
                runCatching {
                    manager.getLastKnownLocation(provider)
                }.getOrNull()
            }
        }.getOrDefault(emptyList())
        fun eligible(location: Location?): Boolean =
            location != null &&
                hasFinePermission(context) &&
                System.currentTimeMillis() - location.time in
                    -60_000L..120_000L &&
                location.hasAccuracy() &&
                location.accuracy <= 100f
        fun result(location: Location?): LocationResult? =
            location?.let { LocationResult(it, eligible(it)) }
        // F66 moved detection: a fresh point beats an
        // older precise point from the previous place.
        val lastKnown = candidates.filter { eligible(it) }
            .minByOrNull { it.accuracy }
            ?: candidates
                .filter {
                    System.currentTimeMillis() - it.time <
                        30L * 60L * 1000L
                }
                .maxByOrNull { it.time }
            ?: candidates.maxByOrNull { it.time }
        // Approximate-only: weather yes, ward never, but
        // still ask for a current approximate fix so a
        // moved user is detected. Pre-Android-11 has no
        // getCurrentLocation; only a fresh accurate
        // last-known fix may name the ward.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            logLocation(context, lastKnown, "lastKnown")
            done(result(lastKnown))
            return
        }
        val provider = when {
            manager.isProviderEnabled(
                LocationManager.FUSED_PROVIDER
            ) -> LocationManager.FUSED_PROVIDER
            hasFinePermission(context) &&
                manager.isProviderEnabled(
                    LocationManager.GPS_PROVIDER
                ) -> LocationManager.GPS_PROVIDER
            manager.isProviderEnabled(
                LocationManager.NETWORK_PROVIDER
            ) -> LocationManager.NETWORK_PROVIDER
            else -> null
        }
        if (provider == null) {
            logLocation(context, lastKnown, "noProvider")
            done(result(lastKnown))
            return
        }
        val signal = CancellationSignal()
        val finished =
            java.util.concurrent.atomic.AtomicBoolean(false)
        val handler = android.os.Handler(
            android.os.Looper.getMainLooper()
        )
        val timeout = Runnable {
            if (finished.compareAndSet(false, true)) {
                signal.cancel()
                logLocation(context, lastKnown, "timeout")
                done(result(lastKnown))
            }
        }
        handler.postDelayed(timeout, 8_000L)
        runCatching {
            manager.getCurrentLocation(
                provider,
                signal,
                context.mainExecutor
            ) { location ->
                if (finished.compareAndSet(false, true)) {
                    handler.removeCallbacks(timeout)
                    // Prefer a ward-eligible fix, then
                    // any genuinely fresh fix (moved
                    // detection), then last-known.
                    val fresh = location != null &&
                        System.currentTimeMillis() -
                            location.time in -60_000L..120_000L &&
                        (!hasFinePermission(context) ||
                            location.accuracyOrMax() <= 1000f)
                    val chosen = when {
                        eligible(location) -> location
                        eligible(lastKnown) -> lastKnown
                        fresh -> location
                        location == null -> lastKnown
                        lastKnown == null -> location
                        (location.accuracyOrMax()) <=
                            lastKnown.accuracyOrMax() ->
                            location
                        else -> lastKnown
                    }
                    logLocation(context, chosen, "fresh")
                    done(result(chosen))
                }
            }
        }.onFailure {
            if (finished.compareAndSet(false, true)) {
                handler.removeCallbacks(timeout)
                logLocation(context, lastKnown, "failure")
                done(result(lastKnown))
            }
        }
    }

    private fun Location.accuracyOrMax(): Float =
        if (hasAccuracy()) accuracy else Float.MAX_VALUE

    /** F26 diagnostic: provider/accuracy/age only,
     * never exact coordinates. */
    private fun logLocation(
        context: Context,
        location: Location?,
        source: String
    ) {
        if (location == null) {
            Log.i(
                "LiveUpdateListener",
                "NowBrief location source=$source none " +
                    "fine=" + hasFinePermission(context)
            )
            return
        }
        val ageSec =
            (System.currentTimeMillis() - location.time) / 1000L
        val accuracy = if (location.hasAccuracy()) {
            location.accuracy.toInt().toString()
        } else {
            "?"
        }
        Log.i(
            "LiveUpdateListener",
            "NowBrief location source=$source " +
                "provider=" + location.provider +
                " accuracyM=" + accuracy +
                " ageSec=" + ageSec +
                " fine=" + hasFinePermission(context)
        )
    }

    private fun fetchOpenMeteo(
        context: Context,
        exactLat: Double,
        exactLon: Double,
        cell: String,
        keepWard: String?,
        wardProvider: () -> Pair<String?, String?>
    ): Boolean {
        // F59/F83: exact coordinates are memory-only
        // for on-device reverse geocoding and are not
        // stored at all. Open-Meteo gets 3 decimals
        // (~110 m, the same precision the ward
        // fallback already receives): the old 2dp
        // point sat up to ~0.8 km away, in another
        // model cell than Samsung Weather's precise
        // fix, which alone can read 1 degree lower.
        val lat = round(exactLat * 1000.0) / 1000.0
        val lon = round(exactLon * 1000.0) / 1000.0
        val url = URL(
            "https://api.open-meteo.com/v1/forecast" +
                "?latitude=" + String.format(Locale.US, "%.3f", lat) +
                "&longitude=" + String.format(Locale.US, "%.3f", lon) +
                "&current=temperature_2m,weather_code,is_day," +
                "relative_humidity_2m,apparent_temperature," +
                "wind_speed_10m" +
                "&hourly=temperature_2m,weather_code,is_day," +
                "precipitation,precipitation_probability," +
                "relative_humidity_2m,wind_speed_10m" +
                "&daily=temperature_2m_max,temperature_2m_min," +
                "uv_index_max,sunrise,sunset" +
                "&timezone=auto&past_days=1&forecast_days=2"
        )
        val connection = url.openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                return false
            }
            val body = connection.inputStream.bufferedReader()
                .use { it.readText() }
            val root = JSONObject(body)
            val current = root.getJSONObject("current")
            val daily = root.getJSONObject("daily")
            val editor = prefs(context).edit()
                // F59: purge legacy coordinate/place cache.
                .remove("lat").remove("lon")
                .remove("place_name")
                .remove("place_lat_3dp")
                .remove("place_lon_3dp")
                .remove("place_level")
                .putFloat(
                    KEY_TEMP,
                    current.getDouble("temperature_2m").toFloat()
                )
                .putInt(KEY_CODE, current.getInt("weather_code"))
                .putFloat(
                    KEY_HIGH,
                    daily.getJSONArray("temperature_2m_max")
                        .getDouble(1).toFloat()
                )
                .putFloat(
                    KEY_LOW,
                    daily.getJSONArray("temperature_2m_min")
                        .getDouble(1).toFloat()
                )
                .putLong(KEY_FETCHED_AT, System.currentTimeMillis())
                .putBoolean(KEY_SUN_TIMES_FETCHED, true)
            // F15: hourly strip, sunset and tomorrow range
            // for the native-style card (Cường's reference
            // images); stored only when Open-Meteo really
            // returns them, never invented.
            runCatching {
                editor.putBoolean(
                    KEY_IS_DAY, current.optInt("is_day", 1) == 1
                )
                if (current.has("relative_humidity_2m")) {
                    editor.putFloat(KEY_HUMIDITY,
                        current.getDouble("relative_humidity_2m").toFloat())
                }
                if (current.has("wind_speed_10m")) {
                    editor.putFloat(KEY_WIND,
                        current.getDouble("wind_speed_10m").toFloat())
                }
                if (current.has("apparent_temperature")) {
                    editor.putFloat(KEY_APPARENT,
                        current.getDouble("apparent_temperature").toFloat())
                }
                val hourly = root.getJSONObject("hourly")
                val times = hourly.getJSONArray("time")
                val temps = hourly.getJSONArray("temperature_2m")
                val codes = hourly.getJSONArray("weather_code")
                val days = hourly.getJSONArray("is_day")
                val precips = hourly.optJSONArray("precipitation")
                val probs = hourly.optJSONArray(
                    "precipitation_probability")
                val humidities = hourly.optJSONArray(
                    "relative_humidity_2m")
                val winds = hourly.optJSONArray("wind_speed_10m")
                val nowHour = current.getString("time")
                    .substring(0, 13)
                // F18: cache 12 hours; the page shows the
                // next six from the current hour, so the
                // strip slides on the hour even while the
                // hourly refresh is still in flight.
                val strip = JSONArray()
                for (i in 0 until times.length()) {
                    if (strip.length() >= 24) break
                    val t = times.getString(i)
                    if (t.substring(0, 13) < nowHour) continue
                    strip.put(
                        JSONObject()
                            .put("time", t)
                            .put("temperature", temps.getDouble(i))
                            .put("weatherCode", codes.getInt(i))
                            .put("isDay", days.getInt(i) == 1)
                            .put("precipitation",
                                precips?.optDouble(i, 0.0) ?: 0.0)
                            .put("precipitationProbability",
                                probs?.optDouble(i, 0.0) ?: 0.0)
                            .put("humidity",
                                humidities?.optDouble(i, 0.0) ?: 0.0)
                            .put("windSpeed",
                                winds?.optDouble(i, 0.0) ?: 0.0)
                    )
                }
                if (strip.length() > 0) {
                    editor.putString(KEY_HOURLY, strip.toString())
                }
                // F56: past_days=1 shifts daily indices:
                // 0 yesterday, 1 today, 2 tomorrow.
                val sunsets = daily.getJSONArray("sunset")
                if (sunsets.length() > 1) {
                    editor.putString(KEY_SUNSET, sunsets.getString(1))
                }
                if (sunsets.length() > 2) {
                    editor.putString(
                        KEY_TOMORROW_SUNSET,
                        sunsets.getString(2)
                    )
                } else {
                    editor.remove(KEY_TOMORROW_SUNSET)
                }
                val sunrises = daily.getJSONArray("sunrise")
                if (sunrises.length() > 1) {
                    editor.putString(
                        KEY_SUNRISE, sunrises.getString(1)
                    )
                }
                if (sunrises.length() > 2) {
                    editor.putString(
                        KEY_TOMORROW_SUNRISE,
                        sunrises.getString(2)
                    )
                } else {
                    editor.remove(KEY_TOMORROW_SUNRISE)
                }
                val highs = daily.getJSONArray("temperature_2m_max")
                val lows = daily.getJSONArray("temperature_2m_min")
                if (highs.length() > 2 && lows.length() > 2) {
                    editor.putFloat(
                        KEY_YESTERDAY_HIGH,
                        highs.getDouble(0).toFloat()
                    ).putFloat(
                        KEY_YESTERDAY_LOW,
                        lows.getDouble(0).toFloat()
                    ).putFloat(
                        KEY_TOMORROW_HIGH,
                        highs.getDouble(2).toFloat()
                    ).putFloat(
                        KEY_TOMORROW_LOW,
                        lows.getDouble(2).toFloat()
                    )
                }
            }
            // Daily max UV, only when Open-Meteo returns it;
            // never invented (Feature F5, KHÔNG BỊA).
            runCatching {
                editor.putFloat(
                    KEY_UV,
                    daily.getJSONArray("uv_index_max")
                        .getDouble(1).toFloat()
                )
            }
            // F59/F66: resolve the ward fresh and only
            // from a ward-eligible precise fix. Latest
            // ward + rounded 3dp cell persist for the
            // widget; a transient unresolved ward in the
            // same cell keeps the known ward, a moved
            // cell never inherits the old one. No
            // district/city fallback.
            val resolvedWard = wardProvider()
            currentWard = resolvedWard.first ?: keepWard
            currentWardSource = resolvedWard.second
            editor.putString(KEY_LOCATION_CELL, cell)
            if (currentWard != null) {
                editor.putString(KEY_WARD, currentWard)
            } else {
                editor.remove(KEY_WARD)
            }
            editor.apply()
            // F16: AQI is a second network call; it must
            // not hold the weather card. It lands in prefs
            // for the next read.
            Thread { fetchAirQuality(context, lat, lon) }.start()
            return true
        } finally {
            connection.disconnect()
        }
    }

    /** US AQI from Open-Meteo air-quality API; optional. */
    private fun fetchAirQuality(
        context: Context,
        lat: Double,
        lon: Double
    ) {
        runCatching {
            val url = URL(
                "https://air-quality-api.open-meteo.com/v1/air-quality" +
                    "?latitude=" + String.format(Locale.US, "%.3f", lat) +
                    "&longitude=" +
                    String.format(Locale.US, "%.3f", lon) +
                    "&current=us_aqi"
            )
            val connection = url.openConnection() as HttpURLConnection
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            try {
                if (connection.responseCode !=
                    HttpURLConnection.HTTP_OK
                ) {
                    return
                }
                val body = connection.inputStream.bufferedReader()
                    .use { it.readText() }
                val aqi = JSONObject(body)
                    .getJSONObject("current")
                    .getInt("us_aqi")
                prefs(context).edit().putInt(KEY_AQI, aqi).apply()
            } finally {
                connection.disconnect()
            }
        }
    }

    /**
     * F60 ward name + source, or null. Diagnosis of the
     * 29/12 21:27 screenshot (weather loaded, no place):
     * F59 returned null whenever any one gate failed —
     * coarse-only permission (fine-upgrade already asked,
     * never re-asked), fix older than 60 s / worse than
     * 50 m indoors, or Android Geocoder returning only
     * district/city fields with no subLocality and no
     * "Phường X" segment. F60 keeps the no-city-fallback
     * rule but widens each legitimate route:
     * 1. Geocoder in vi-VN, default and en-US locales;
     *    subLocality, prefixed segments, and the bare
     *    ward segment of a structured address line
     *    (street, ward, district, city, country) when it
     *    differs from district/city fields.
     * 2. BigDataCloud free client-side reverse geocode
     *    (fresh device fix, client-side only, no key):
     *    administrative boundary lookup; the deepest
     *    adminLevel >= 6 entry, or locality when it is
     *    not the city. Coordinates sent rounded to
     *    3 decimals; result cached in memory per rounded
     *    cell for 30 min (fair use).
     * 3. Photon (komoot public instance, reasonable-use)
     *    locality/district only when it is not the
     *    city/county/state. Same 3dp rounding.
     * Exact coordinates never leave memory except to the
     * on-device Geocoder; nothing is stored or logged.
     */
    private fun cleanWard(raw: String?): String? {
        var ward = raw?.trim().orEmpty()
        if (ward.isEmpty()) return null
        for (prefix in listOf(
            "Phường ", "Xã ", "Thị trấn ", "Ward ",
            "Commune ", "Township "
        )) {
            if (ward.startsWith(prefix, ignoreCase = true)) {
                ward = ward.substring(prefix.length).trim()
                break
            }
        }
        return ward.takeIf { it.isNotEmpty() }
    }

    private fun wardName(
        context: Context,
        lat: Double,
        lon: Double
    ): Pair<String?, String?> {
        androidWardName(context, lat, lon)?.let {
            return it to "geocoder"
        }
        val cell = String.format(
            Locale.US, "%.3f,%.3f",
            round(lat * 1000.0) / 1000.0,
            round(lon * 1000.0) / 1000.0
        )
        if (cell == wardCacheCell &&
            System.currentTimeMillis() - wardCacheAt <
            30L * 60L * 1000L
        ) {
            wardCacheName?.let { return it to "cache" }
        }
        val resolved = bigDataCloudWard(lat, lon)
            ?.let { it to "bigdatacloud" }
            ?: photonWard(lat, lon)?.let { it to "photon" }
        if (resolved != null) {
            wardCacheCell = cell
            wardCacheName = resolved.first
            wardCacheAt = System.currentTimeMillis()
        }
        Log.i(
            "LiveUpdateListener",
            "NowBrief ward source=" + (resolved?.second ?: "none") +
                " name=" + resolved?.first
        )
        return resolved ?: (null to null)
    }

    @Suppress("DEPRECATION")
    private fun androidWardName(
        context: Context,
        lat: Double,
        lon: Double
    ): String? = runCatching {
        if (!Geocoder.isPresent()) return null
        val locales = listOf(
            Locale("vi", "VN"),
            Locale.getDefault(),
            Locale.US
        ).distinct()
        val addresses = locales.flatMap { locale ->
            runCatching {
                Geocoder(context, locale)
                    .getFromLocation(lat, lon, 5).orEmpty()
            }.getOrDefault(emptyList())
        }
        addresses.forEachIndexed { index, address ->
            Log.i(
                "LiveUpdateListener",
                "NowBrief geocoder[$index] " +
                    "subLocality=" + address.subLocality +
                    " subAdminArea=" + address.subAdminArea +
                    " locality=" + address.locality +
                    " adminArea=" + address.adminArea +
                    " featureName=" + address.featureName +
                    " premises=" + address.premises +
                    " addressLine=" +
                    address.getAddressLine(0)
            )
        }
        fun wardFrom(text: String?): String? {
            if (text.isNullOrBlank()) return null
            for (segment in text.split(",")) {
                val part = segment.trim()
                for (prefix in listOf(
                    "Phường ", "Xã ", "Thị trấn ",
                    "Ward ", "Commune "
                )) {
                    if (part.startsWith(
                            prefix, ignoreCase = true
                        )
                    ) {
                        cleanWard(part)?.let { return it }
                    }
                }
            }
            return null
        }
        for (address in addresses) {
            cleanWard(address.subLocality)?.let {
                return wardFrom(address.subLocality) ?: it
            }
        }
        for (address in addresses) {
            for (i in 0..address.maxAddressLineIndex) {
                wardFrom(address.getAddressLine(i))
                    ?.let { return it }
            }
            wardFrom(address.premises)?.let { return it }
            wardFrom(address.featureName)?.let { return it }
        }
        // Structured bare segment: "..., ward, district,
        // city, country". Accept only when the segment
        // before district/city differs from every broader
        // field Geocoder itself reported.
        for (address in addresses) {
            val broader = setOfNotNull(
                address.subAdminArea?.trim()?.lowercase(),
                address.locality?.trim()?.lowercase(),
                address.adminArea?.trim()?.lowercase(),
                address.countryName?.trim()?.lowercase()
            )
            for (i in 0..address.maxAddressLineIndex) {
                val segments = address.getAddressLine(i)
                    ?.split(",")?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?: continue
                if (segments.size < 4) continue
                val candidate =
                    segments[segments.size - 4]
                val next = segments[segments.size - 3]
                if (candidate.lowercase() in broader) {
                    continue
                }
                if (candidate.any { it.isDigit() }) continue
                if (next.lowercase() !in broader &&
                    segments[segments.size - 2]
                        .lowercase() !in broader
                ) {
                    continue
                }
                cleanWard(candidate)?.let { return it }
            }
        }
        null
    }.getOrNull()

    private fun httpGetJson(url: String): JSONObject? =
        runCatching {
            val connection =
                URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 6_000
            connection.readTimeout = 6_000
            connection.setRequestProperty(
                "User-Agent", "LiveBridge Now Brief"
            )
            try {
                if (connection.responseCode !=
                    HttpURLConnection.HTTP_OK
                ) {
                    return null
                }
                JSONObject(
                    connection.inputStream.bufferedReader()
                        .use { it.readText() }
                )
            } finally {
                connection.disconnect()
            }
        }.getOrNull()

    private fun bigDataCloudWard(
        lat: Double,
        lon: Double
    ): String? {
        val roundedLat = round(lat * 1000.0) / 1000.0
        val roundedLon = round(lon * 1000.0) / 1000.0
        val language = Locale.getDefault().language
            .takeIf { it in listOf("vi", "en", "ru") }
            ?: "en"
        val root = httpGetJson(
            "https://api.bigdatacloud.net/data/" +
                "reverse-geocode-client?latitude=" +
                String.format(Locale.US, "%.3f", roundedLat) +
                "&longitude=" +
                String.format(Locale.US, "%.3f", roundedLon) +
                "&localityLanguage=" + language
        ) ?: return null
        val city = root.optString("city").trim()
        val subdivision =
            root.optString("principalSubdivision").trim()
        val administrative = root.optJSONObject("localityInfo")
            ?.optJSONArray("administrative")
        var best: String? = null
        var bestLevel = -1
        if (administrative != null) {
            for (i in 0 until administrative.length()) {
                val entry = administrative.optJSONObject(i)
                    ?: continue
                val level = entry.optInt("adminLevel", -1)
                val name = cleanWard(entry.optString("name"))
                    ?: continue
                if (level >= 6 && level >= bestLevel &&
                    !name.equals(city, ignoreCase = true) &&
                    !name.equals(
                        subdivision, ignoreCase = true
                    )
                ) {
                    best = name
                    bestLevel = level
                }
            }
        }
        if (best != null) return best
        val locality = cleanWard(root.optString("locality"))
        return locality?.takeIf {
            !it.equals(city, ignoreCase = true) &&
                !it.equals(subdivision, ignoreCase = true)
        }
    }

    private fun photonWard(lat: Double, lon: Double): String? {
        val roundedLat = round(lat * 1000.0) / 1000.0
        val roundedLon = round(lon * 1000.0) / 1000.0
        val root = httpGetJson(
            "https://photon.komoot.io/reverse?lat=" +
                String.format(Locale.US, "%.3f", roundedLat) +
                "&lon=" +
                String.format(Locale.US, "%.3f", roundedLon) +
                "&limit=1"
        ) ?: return null
        val properties = root.optJSONArray("features")
            ?.optJSONObject(0)?.optJSONObject("properties")
            ?: return null
        val broader = listOf(
            "city", "county", "state", "country"
        ).map {
            properties.optString(it).trim().lowercase()
        }.filter { it.isNotEmpty() }.toSet()
        for (field in listOf("locality", "district")) {
            val candidate =
                cleanWard(properties.optString(field))
                    ?: continue
            if (candidate.lowercase() !in broader) {
                return candidate
            }
        }
        return null
    }

    /** Samsung sun icon only when today/tomorrow's
     * event falls in [current hour, +6h), matching the
     * Dart strip window; null otherwise. */
    private fun sunIconIfInWindow(
        context: Context,
        prefs: android.content.SharedPreferences,
        todayKey: String,
        tomorrowKey: String,
        iconName: String
    ): ByteArray? {
        val start = LocalDateTime.now()
            .withMinute(0).withSecond(0).withNano(0)
        val end = start.plusHours(6)
        val inWindow = listOf(todayKey, tomorrowKey).any { key ->
            val raw = prefs.getString(key, null)
                ?: return@any false
            val at = runCatching {
                LocalDateTime.parse(raw)
            }.getOrNull() ?: return@any false
            !at.isBefore(start) && at.isBefore(end)
        }
        return if (inWindow) {
            weatherIconByNamePng(context, iconName)
        } else {
            null
        }
    }

    /** Hourly strip with a runtime Samsung icon per hour. */
    private fun hourlyList(
        context: Context
    ): List<Map<String, Any?>> {
        val raw = prefs(context).getString(KEY_HOURLY, null)
            ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { i ->
                val item = array.getJSONObject(i)
                val code = item.optInt("weatherCode", -1)
                val isDay = item.optBoolean("isDay", true)
                mapOf<String, Any?>(
                    "time" to item.optString("time"),
                    "temperature" to item.optDouble("temperature"),
                    "weatherCode" to code,
                    "isDay" to isDay,
                    "precipitation" to item.optDouble("precipitation"),
                    "precipitationProbability" to
                        item.optDouble("precipitationProbability"),
                    "humidity" to item.optDouble("humidity"),
                    "windSpeed" to item.optDouble("windSpeed"),
                    "iconPng" to weatherIconPng(context, code, isDay)
                )
            }
        }.getOrDefault(emptyList())
    }

    /**
     * WMO code + day/night to the Samsung Weather
     * weather_ic_* drawable name (REA 1.7.30.61). Unknown
     * codes map to the clear icon of the period, matching
     * the Dart fallback rule.
     */
    // F23 REA (FEATURE-REA.md sec. S): every name below
    // is a real drawable in daemonapp 1.7.30.61
    // resources.arsc. WMO 1 = mainly clear, 2 = partly
    // cloudy, 3 = overcast; Samsung splits those into
    // mostly_clear / partly_cloud / cloudy (day) and
    // clear / partly_cloud_night / mostly_cloudy_night
    // (night), so day/night and cloud amount both pick
    // the glyph, like the widget.
    private fun weatherIconName(code: Int, isDay: Boolean): String =
        when {
            code == 96 || code == 99 -> "weather_ic_hail"
            code >= 95 -> "weather_ic_thunderstorm"
            code == 75 || code == 86 -> "weather_ic_heavy_snow"
            code == 71 || code == 85 -> "weather_ic_light_snow"
            code in 72..77 -> "weather_ic_snow"
            code == 65 || code == 67 || code == 82 ->
                "weather_ic_heavy_rain"
            code == 66 || code == 56 || code == 57 ->
                "weather_ic_rain_and_sleet"
            code in 61..64 || code == 80 || code == 81 ->
                "weather_ic_rain"
            code in 51..55 -> "weather_ic_shower"
            code == 45 || code == 48 -> "weather_ic_fog"
            code == 3 -> if (isDay) {
                "weather_ic_cloudy"
            } else {
                "weather_ic_mostly_cloudy_night"
            }
            code == 2 -> if (isDay) {
                "weather_ic_partly_cloud"
            } else {
                "weather_ic_partly_cloud_night"
            }
            code == 1 -> if (isDay) {
                "weather_ic_mostly_clear"
            } else {
                "weather_ic_clear"
            }
            isDay -> "weather_ic_sunny"
            else -> "weather_ic_clear"
        }

    private fun weatherIconPng(
        context: Context,
        code: Int,
        isDay: Boolean
    ): ByteArray? =
        weatherIconByNamePng(context, weatherIconName(code, isDay))

    /**
     * Render a Samsung Weather drawable at runtime; the
     * asset stays in Samsung's package, nothing is copied
     * into LiveBridge. Null when unreadable.
     */
    // F16: statusMap renders up to 7 Samsung icons; cache
    // the PNG bytes per drawable name instead of
    // re-rendering on every Brief open.
    private val iconPngCache =
        ConcurrentHashMap<String, ByteArray>()

    private fun weatherIconByNamePng(
        context: Context,
        name: String
    ): ByteArray? {
        iconPngCache[name]?.let { return it }
        val rendered = renderWeatherIconPng(context, name)
        if (rendered != null) iconPngCache[name] = rendered
        return rendered
    }

    // F23: the proven Samsung-glyph route (Rounds
    // 78/335, SamsungDeviceIcons) is
    // CONTEXT_IGNORE_SECURITY + resources.getDrawable;
    // flag 0 + context.getDrawable silently failed on
    // Cường's Flip5, so the Brief card showed the Dart
    // fallback cloud instead of the widget glyph.
    // Every outcome logs once per name under
    // LiveUpdateListener so the route is provable.
    private val iconLogSeen =
        ConcurrentHashMap.newKeySet<String>()

    private fun renderWeatherIconPng(
        context: Context,
        name: String
    ): ByteArray? = runCatching {
        val pkgContext = context.createPackageContext(
            "com.sec.android.daemonapp",
            Context.CONTEXT_IGNORE_SECURITY
        )
        val resources = pkgContext.resources
        val resId = resources.getIdentifier(
            name, "drawable", "com.sec.android.daemonapp"
        )
        if (iconLogSeen.add(name)) {
            val version = runCatching {
                context.packageManager.getPackageInfo(
                    "com.sec.android.daemonapp", 0
                ).versionName
            }.getOrNull()
            Log.i(
                "LiveUpdateListener",
                "NowBrief weather icon $name id=$resId " +
                    "daemonapp=$version"
            )
        }
        if (resId == 0) return null
        @Suppress("DEPRECATION")
        val drawable = resources.getDrawable(resId, null)
            ?: return null
        val size = 140
        val bitmap = Bitmap.createBitmap(
            size, size, Bitmap.Config.ARGB_8888
        )
        drawable.setBounds(0, 0, size, size)
        drawable.draw(Canvas(bitmap))
        ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
    }.getOrNull()

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** F66 inexact 30-minute weather/location wake. */
internal class NowBriefWeatherReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        NowBriefWeather.refreshPeriodic(context) {
            pending.finish()
        }
    }
}
