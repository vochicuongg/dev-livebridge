package com.kakao.taxi.liveupdate

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.Geocoder
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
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

/**
 * Feature F4: opt-in weather location for Now Brief.
 *
 * Coarse location only, requested solely from the explicit
 * 'Vị trí thời tiết' settings row or a tap on the weather
 * card — never when Now Brief is toggled on, never in the
 * background. Coordinates are rounded to ~2 decimals before
 * storage and are sent nowhere except Open-Meteo (no API
 * key). Cached with a timestamp; refreshed at most every
 * 30 minutes while the Brief page loads.
 */
internal object NowBriefWeather {
    private const val PREFS = "livebridge_now_brief_weather"
    private const val KEY_DENIED = "denied"
    private const val KEY_LAT = "lat"
    private const val KEY_LON = "lon"
    private const val KEY_TEMP = "temp"
    private const val KEY_CODE = "code"
    private const val KEY_HIGH = "high"
    private const val KEY_LOW = "low"
    private const val KEY_FETCHED_AT = "fetched_at"
    private const val KEY_UV = "uv_index"
    private const val KEY_AQI = "us_aqi"
    private const val KEY_PLACE = "place_name"
    private const val KEY_PERMANENT_DENIED = "permanent_denied"
    private const val KEY_IS_DAY = "is_day"
    private const val KEY_HOURLY = "hourly_json"
    private const val KEY_SUNSET = "sunset"
    private const val KEY_TOMORROW_HIGH = "tomorrow_high"
    private const val KEY_TOMORROW_LOW = "tomorrow_low"
    private const val STALE_MS = 30L * 60L * 1000L

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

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
            "placeName" to prefs.getString(KEY_PLACE, null),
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
    fun fetch(context: Context, done: (Boolean) -> Unit) {
        val appContext = context.applicationContext
        if (!hasPermission(appContext)) {
            done(false)
            return
        }
        prefs(appContext).edit()
            .putBoolean(KEY_DENIED, false)
            .putBoolean(KEY_PERMANENT_DENIED, false)
            .apply()
        currentLocation(appContext) { location ->
            if (location == null) {
                done(false)
                return@currentLocation
            }
            val lat = round(location.latitude * 100.0) / 100.0
            val lon = round(location.longitude * 100.0) / 100.0
            Thread {
                val ok = runCatching {
                    fetchOpenMeteo(appContext, lat, lon)
                }.getOrDefault(false)
                done(ok)
            }.start()
        }
    }

    private fun currentLocation(
        context: Context,
        done: (Location?) -> Unit
    ) {
        val manager = context.getSystemService(
            Context.LOCATION_SERVICE
        ) as? LocationManager
        if (manager == null) {
            done(null)
            return
        }
        val lastKnown = runCatching {
            listOf(
                LocationManager.FUSED_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.GPS_PROVIDER,
                LocationManager.PASSIVE_PROVIDER
            ).mapNotNull { provider ->
                runCatching {
                    manager.getLastKnownLocation(provider)
                }.getOrNull()
            }.maxByOrNull { it.time }
        }.getOrNull()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            done(lastKnown)
            return
        }
        val provider = when {
            manager.isProviderEnabled(LocationManager.FUSED_PROVIDER) ->
                LocationManager.FUSED_PROVIDER
            manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) ->
                LocationManager.NETWORK_PROVIDER
            else -> null
        }
        if (provider == null) {
            done(lastKnown)
            return
        }
        runCatching {
            manager.getCurrentLocation(
                provider,
                CancellationSignal(),
                context.mainExecutor
            ) { location -> done(location ?: lastKnown) }
        }.onFailure { done(lastKnown) }
    }

    private fun fetchOpenMeteo(
        context: Context,
        lat: Double,
        lon: Double
    ): Boolean {
        val url = URL(
            "https://api.open-meteo.com/v1/forecast" +
                "?latitude=" + String.format(Locale.US, "%.2f", lat) +
                "&longitude=" + String.format(Locale.US, "%.2f", lon) +
                "&current=temperature_2m,weather_code,is_day" +
                "&hourly=temperature_2m,weather_code,is_day" +
                "&daily=temperature_2m_max,temperature_2m_min," +
                "uv_index_max,sunset" +
                "&timezone=auto&forecast_days=2"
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
                .putFloat(KEY_LAT, lat.toFloat())
                .putFloat(KEY_LON, lon.toFloat())
                .putFloat(
                    KEY_TEMP,
                    current.getDouble("temperature_2m").toFloat()
                )
                .putInt(KEY_CODE, current.getInt("weather_code"))
                .putFloat(
                    KEY_HIGH,
                    daily.getJSONArray("temperature_2m_max")
                        .getDouble(0).toFloat()
                )
                .putFloat(
                    KEY_LOW,
                    daily.getJSONArray("temperature_2m_min")
                        .getDouble(0).toFloat()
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
                val strip = JSONArray()
                for (i in 0 until times.length()) {
                    if (strip.length() >= 5) break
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
                val sunsets = daily.getJSONArray("sunset")
                if (sunsets.length() > 0) {
                    editor.putString(KEY_SUNSET, sunsets.getString(0))
                }
                val highs = daily.getJSONArray("temperature_2m_max")
                val lows = daily.getJSONArray("temperature_2m_min")
                if (highs.length() > 1 && lows.length() > 1) {
                    editor.putFloat(
                        KEY_TOMORROW_HIGH,
                        highs.getDouble(1).toFloat()
                    ).putFloat(
                        KEY_TOMORROW_LOW,
                        lows.getDouble(1).toFloat()
                    )
                }
            }
            // Daily max UV, only when Open-Meteo returns it;
            // never invented (Feature F5, KHÔNG BỊA).
            runCatching {
                editor.putFloat(
                    KEY_UV,
                    daily.getJSONArray("uv_index_max")
                        .getDouble(0).toFloat()
                )
            }
            // F6: blank place left a lone pin on the card;
            // store only a real name, clear stale blanks.
            val place = placeName(context, lat, lon)
            if (place.isNullOrBlank()) {
                editor.remove(KEY_PLACE)
            } else {
                editor.putString(KEY_PLACE, place.trim())
            }
            editor.apply()
            fetchAirQuality(context, lat, lon)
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
     * Short real place name for the weather card, or null.
     * F11: prefer the ward/district the user is actually in
     * (subLocality, then subAdminArea — e.g. Tân Phú) over
     * the long city locality that the card used to cut off
     * ('Thành phố Hồ C…'). Only real Geocoder fields, in
     * that order; blank fields are skipped.
     */
    @Suppress("DEPRECATION")
    private fun placeName(
        context: Context,
        lat: Double,
        lon: Double
    ): String? = runCatching {
        if (!Geocoder.isPresent()) return null
        val addresses = Geocoder(context, Locale.getDefault())
            .getFromLocation(lat, lon, 1)
        val address = addresses?.firstOrNull() ?: return null
        listOf(
            address.subLocality,
            address.subAdminArea,
            address.locality,
            address.adminArea
        ).firstOrNull { !it.isNullOrBlank() }?.trim()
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
    private fun weatherIconName(code: Int, isDay: Boolean): String =
        when {
            code >= 95 -> "weather_ic_thunderstorm"
            code in 71..77 || code == 85 || code == 86 ->
                "weather_ic_snow"
            code in 61..67 || code in 80..82 -> "weather_ic_rain"
            code in 51..57 -> "weather_ic_shower"
            code == 45 || code == 48 -> "weather_ic_fog"
            code == 3 -> "weather_ic_cloudy"
            code == 1 || code == 2 -> if (isDay) {
                "weather_ic_partly_cloud"
            } else {
                "weather_ic_partly_cloud_night"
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
    private fun weatherIconByNamePng(
        context: Context,
        name: String
    ): ByteArray? = runCatching {
        val pkgContext = context.createPackageContext(
            "com.sec.android.daemonapp", 0
        )
        val resId = pkgContext.resources.getIdentifier(
            name, "drawable", "com.sec.android.daemonapp"
        )
        if (resId == 0) return null
        val drawable = pkgContext.getDrawable(resId) ?: return null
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
