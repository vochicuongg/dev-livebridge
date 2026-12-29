package com.kakao.taxi.liveupdate

import android.Manifest
import android.content.Context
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
 * The ward name is resolved fresh from the current
 * precise fix on every fetch and kept only in memory:
 * no place-name/coordinate cache and no district/city
 * fallback. If Android cannot name the ward, the card
 * shows no place rather than a broader, wrong-looking
 * one. Approximate permission still fetches weather,
 * but never names a ward.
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
    private const val PREFS = "livebridge_now_brief_weather"
    private const val KEY_DENIED = "denied"
    private const val KEY_TEMP = "temp"
    private const val KEY_CODE = "code"
    private const val KEY_HIGH = "high"
    private const val KEY_LOW = "low"
    private const val KEY_FETCHED_AT = "fetched_at"
    private const val KEY_UV = "uv_index"
    private const val KEY_AQI = "us_aqi"
    private const val KEY_FINE_UPGRADE_ASKED =
        "fine_upgrade_asked"
    private const val KEY_PERMANENT_DENIED = "permanent_denied"
    private const val KEY_IS_DAY = "is_day"
    private const val KEY_HOURLY = "hourly_json"
    private const val KEY_SUNSET = "sunset"
    private const val KEY_TOMORROW_HIGH = "tomorrow_high"
    private const val KEY_TOMORROW_LOW = "tomorrow_low"
    private const val KEY_YESTERDAY_HIGH = "yesterday_high"
    private const val KEY_YESTERDAY_LOW = "yesterday_low"
    private const val STALE_MS = 30L * 60L * 1000L

    // F59: ward resolved from the current precise fix,
    // memory only. Never persisted, never city-level.
    @Volatile private var currentWard: String? = null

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
            "placeName" to currentWard,
            "placeLevel" to if (currentWard == null) null else 0,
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
            "sunsetIconPng" to weatherIconByNamePng(
                context, "ic_widget_sunset"
            ),
            "permanentDenied" to isPermanentlyDenied(context)
        )
    }

    /** Refresh in the background when stale and permitted. */
    fun refreshIfStale(context: Context) {
        val appContext = context.applicationContext
        if (!hasPermission(appContext)) return
        val fetchedAt = prefs(appContext).getLong(KEY_FETCHED_AT, 0L)
        if (System.currentTimeMillis() - fetchedAt < STALE_MS) return
        fetch(appContext) { }
    }

    /**
     * One-shot location + Open-Meteo fetch. Callback runs on
     * a background thread; callers hop to UI as needed.
     */
    // F16: one fetch at a time; concurrent callers (page
    // open, stale refresh) share it instead of stacking
    // location + network round trips.
    private val fetchLock = Any()
    private var fetching = false
    private val fetchWaiters = mutableListOf<(Boolean) -> Unit>()

    fun fetch(context: Context, done: (Boolean) -> Unit) {
        val appContext = context.applicationContext
        if (!hasPermission(appContext)) {
            done(false)
            return
        }
        synchronized(fetchLock) {
            if (fetching) {
                fetchWaiters.add(done)
                return
            }
            fetching = true
        }
        val finish: (Boolean) -> Unit = { ok ->
            val waiters: List<(Boolean) -> Unit>
            synchronized(fetchLock) {
                fetching = false
                waiters = fetchWaiters.toList()
                fetchWaiters.clear()
            }
            done(ok)
            waiters.forEach { it(ok) }
        }
        prefs(appContext).edit()
            .putBoolean(KEY_DENIED, false)
            .putBoolean(KEY_PERMANENT_DENIED, false)
            .apply()
        // A new fetch is a new current location: the old
        // ward must not survive it, even in memory.
        currentWard = null
        currentLocation(appContext) { result ->
            if (result == null) {
                finish(false)
                return@currentLocation
            }
            Thread {
                val ok = runCatching {
                    fetchOpenMeteo(
                        appContext,
                        result.location.latitude,
                        result.location.longitude,
                        result.wardEligible
                    )
                }.getOrDefault(false)
                finish(ok)
            }.start()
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
     * accurate (<=50 m); otherwise it can still fetch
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
                System.currentTimeMillis() - location.time <=
                    60_000L &&
                location.hasAccuracy() &&
                location.accuracy <= 50f
        fun result(location: Location?): LocationResult? =
            location?.let { LocationResult(it, eligible(it)) }
        val lastKnown = candidates
            .filter {
                System.currentTimeMillis() - it.time <
                    30L * 60L * 1000L
            }
            .minByOrNull {
                if (it.hasAccuracy()) it.accuracy
                else Float.MAX_VALUE
            } ?: candidates.maxByOrNull { it.time }
        // Approximate-only: weather yes, ward never.
        // Pre-Android-11 has no getCurrentLocation; only a
        // fresh accurate last-known fix may name the ward.
        if (!hasFinePermission(context) ||
            Build.VERSION.SDK_INT < Build.VERSION_CODES.R
        ) {
            logLocation(context, lastKnown, "lastKnown")
            done(result(lastKnown))
            return
        }
        val provider = when {
            manager.isProviderEnabled(
                LocationManager.FUSED_PROVIDER
            ) -> LocationManager.FUSED_PROVIDER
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
                    // Prefer a ward-eligible fresh fix;
                    // else the more accurate of fresh /
                    // last-known for weather only.
                    val chosen = when {
                        eligible(location) -> location
                        eligible(lastKnown) -> lastKnown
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
        wardEligible: Boolean
    ): Boolean {
        // F59: exact coordinates are memory-only for
        // on-device reverse geocoding. Open-Meteo gets
        // 2 decimals; coordinates are not stored at all.
        val lat = round(exactLat * 100.0) / 100.0
        val lon = round(exactLon * 100.0) / 100.0
        val url = URL(
            "https://api.open-meteo.com/v1/forecast" +
                "?latitude=" + String.format(Locale.US, "%.2f", lat) +
                "&longitude=" + String.format(Locale.US, "%.2f", lon) +
                "&current=temperature_2m,weather_code,is_day" +
                "&hourly=temperature_2m,weather_code,is_day" +
                "&daily=temperature_2m_max,temperature_2m_min," +
                "uv_index_max,sunset" +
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
            // F15: hourly strip, sunset and tomorrow range
            // for the native-style card (Cường's reference
            // images); stored only when Open-Meteo really
            // returns them, never invented.
            runCatching {
                editor.putBoolean(
                    KEY_IS_DAY, current.optInt("is_day", 1) == 1
                )
                val hourly = root.getJSONObject("hourly")
                val times = hourly.getJSONArray("time")
                val temps = hourly.getJSONArray("temperature_2m")
                val codes = hourly.getJSONArray("weather_code")
                val days = hourly.getJSONArray("is_day")
                val nowHour = current.getString("time")
                    .substring(0, 13)
                // F18: cache 12 hours; the page shows the
                // next five from the current hour, so the
                // strip slides on the hour even while the
                // hourly refresh is still in flight.
                val strip = JSONArray()
                for (i in 0 until times.length()) {
                    if (strip.length() >= 12) break
                    val t = times.getString(i)
                    if (t.substring(0, 13) < nowHour) continue
                    strip.put(
                        JSONObject()
                            .put("time", t)
                            .put("temperature", temps.getDouble(i))
                            .put("weatherCode", codes.getInt(i))
                            .put("isDay", days.getInt(i) == 1)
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
            // F59: resolve the ward fresh, in memory
            // only, and only from a ward-eligible precise
            // fix. No cache, no district/city fallback:
            // unresolved means no place name on the card.
            currentWard = if (wardEligible) {
                wardName(context, exactLat, exactLon)
            } else {
                null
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
                    "?latitude=" + String.format(Locale.US, "%.2f", lat) +
                    "&longitude=" +
                    String.format(Locale.US, "%.2f", lon) +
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
     * F59 ward name only, or null. Android Geocoder
     * results are checked for a real ward field
     * (subLocality) or a real "Phường/Xã/Thị trấn X"
     * segment in any address line / premises /
     * featureName. District and city fields are logged
     * for diagnosis but NEVER returned: no broader
     * fallback, no invented ward, no coordinates logged.
     */
    @Suppress("DEPRECATION")
    private fun wardName(
        context: Context,
        lat: Double,
        lon: Double
    ): String? = runCatching {
        if (!Geocoder.isPresent()) return null
        val addresses = Geocoder(context, Locale.getDefault())
            .getFromLocation(lat, lon, 5)
            .orEmpty()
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
                        val ward = part
                            .substring(prefix.length).trim()
                        if (ward.isNotEmpty()) return ward
                    }
                }
            }
            return null
        }
        for (address in addresses) {
            address.subLocality?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { return wardFrom(it) ?: it }
        }
        for (address in addresses) {
            for (i in 0..address.maxAddressLineIndex) {
                wardFrom(address.getAddressLine(i))
                    ?.let { return it }
            }
            wardFrom(address.premises)?.let { return it }
            wardFrom(address.featureName)?.let { return it }
        }
        null
    }.getOrNull()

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
