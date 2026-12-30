package com.kakao.taxi.liveupdate

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.BatteryManager
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.Switch
import android.widget.RemoteViews
import com.kakao.taxi.MainActivity
import com.kakao.taxi.R
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

/**
 * F68 Now Brief home widgets (2x1 / 2x2 / 4x2).
 *
 * Native reference images supplied 2026-12-30:
 * 2x1 fills its standard cell (icon + "Now brief");
 * 2x2 carries the period title ("Good evening") and a
 * recap/weather sentence under a top-left icon; 4x2
 * carries the period title ("Morning brief") and a
 * two-line briefing sentence. Standard Android cannot
 * reproduce Samsung's one multi-size Glance picker
 * entry, so three RemoteViews providers carry those
 * layouts. Content remains real cached data only;
 * Samsung policy ranking weights are not in the APK.
 */
internal data class NowBriefWidgetSettings(
    val background: Boolean = true,
    val dynamic: Boolean = true,
    val opacityStep: Int = 2,
    val shape: Int = 0
)

internal object NowBriefWidget {
    private const val PREFS = "now_brief_widget_settings"

    fun settings(context: Context, id: Int): NowBriefWidgetSettings {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return NowBriefWidgetSettings(
            background = p.getBoolean("$id.background", true),
            dynamic = p.getBoolean("$id.dynamic", true),
            opacityStep = p.getInt("$id.opacity", 2).coerceIn(0, 2),
            shape = p.getInt("$id.shape", 0).coerceIn(0, 4)
        )
    }

    fun saveSettings(
        context: Context, id: Int, value: NowBriefWidgetSettings
    ) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("$id.background", value.background)
            .putBoolean("$id.dynamic", value.dynamic)
            .putInt("$id.opacity", value.opacityStep.coerceIn(0, 2))
            .putInt("$id.shape", value.shape.coerceIn(0, 4))
            .apply()
    }

    fun deleteSettings(context: Context, ids: IntArray) {
        val e = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        ids.forEach { id ->
            e.remove("$id.background").remove("$id.dynamic")
                .remove("$id.opacity").remove("$id.shape")
        }
        e.apply()
    }

    fun updateOne(context: Context, layout: Int, id: Int) {
        AppWidgetManager.getInstance(context)
            .updateAppWidget(
                id, build(context, layoutForId(context, id, layout), id)
            )
    }

    /**
     * F76: one placed widget can be drag-resized
     * between 2x1, 2x2 and 4x2. The provider only
     * supplies the starting layout; the current cell
     * size from AppWidgetManager options decides which
     * layout is drawn, so resizing a 2x1 up shows the
     * 2x2/4x2 content (ranked highlight included) and
     * shrinking back shows the 2x1 capsule. Settings
     * stay keyed by widget id, untouched by resizing.
     * F81: the F76 height threshold (75dp) broke the
     * placed 2x1 on the Flip5: One UI reports a one-row
     * span well above the 40dp standard minimum (the
     * F75-proven 2x2 span is ~183dp tall, so one row is
     * ~85-95dp), and the 2x2 layout was drawn squeezed
     * into the 2x1 cell. Rows are therefore decided by
     * height AND aspect together: a one-row span is
     * either short (<105dp, under the 110dp two-row
     * standard minimum) or clearly wider than tall
     * while staying under the 4-column width. A 4x2
     * span is wide (>=240dp: 250dp standard, ~332dp
     * Flip5) and two rows tall. Missing/zero options
     * fall back to the provider default, keeping
     * picker/first placement stable.
     * F83 size constraint: Android/One UI provider
     * metadata only supports a rectangular resize
     * envelope, not a discrete size list. All three
     * providers therefore declare the exact nominal
     * envelope minResize 110x40dp (2x1) to maxResize
     * 250x110dp (4x2), with target cells 2x1/2x2/4x2.
     * A launcher may still stop on an intermediate
     * cell (3x1/3x2/4x1); this function snaps every
     * reported span to one of the three layouts only:
     * one row -> 2x1, narrow two rows -> 2x2, wide
     * two rows -> 4x2. No fourth layout can render.
     * F86: snapping the layout alone still stretched
     * the 2x1 background/content across a physical
     * 3x1/4x1 span. The 2x1 XML therefore caps the
     * visible capsule at 148dp (the measured Flip5
     * two-column background; 160dp with root inset),
     * anchored to the start edge, leaving extra cells
     * transparent. This is the strongest constraint
     * Android allows while one provider must still
     * reach both 2x2 and 4x2: provider metadata has
     * no discrete size list and cannot forbid 3x1/4x1
     * without also forbidding the 4-column width.
     */
    fun layoutForSize(
        widthDp: Int, heightDp: Int, fallback: Int
    ): Int {
        if (widthDp <= 0 || heightDp <= 0) return fallback
        val wide = widthDp >= 240
        val oneRow = heightDp < 105 ||
            (!wide && widthDp * 2 >= heightDp * 3)
        return when {
            oneRow -> R.layout.now_brief_widget_2x1
            wide -> R.layout.now_brief_widget_4x2
            else -> R.layout.now_brief_widget_2x2
        }
    }

    /**
     * F86 visible 2x1 capsule width in dp. The XML
     * default is the 148dp cap; this only narrows it
     * when a launcher reports a span below the 160dp
     * Flip5 two-column cell (148dp capsule + 6dp root
     * inset on each side), so the fixed capsule is
     * never clipped on a denser grid. Wider one-row
     * spans (3x1/4x1) always return the same 148dp.
     */
    fun capsuleWidthDp(widthDp: Int): Int =
        if (widthDp <= 0) 148
        else minOf(widthDp - 12, 148).coerceAtLeast(1)

    fun layoutForId(
        context: Context, id: Int,
        fallback: Int = R.layout.now_brief_widget_2x1
    ): Int {
        val manager = AppWidgetManager.getInstance(context)
        val providerLayout = when (
            manager.getAppWidgetInfo(id)?.provider?.className
        ) {
            NowBriefWidget2x2::class.java.name ->
                R.layout.now_brief_widget_2x2
            NowBriefWidget4x2::class.java.name ->
                R.layout.now_brief_widget_4x2
            NowBriefWidget2x1::class.java.name ->
                R.layout.now_brief_widget_2x1
            else -> fallback
        }
        val options = runCatching {
            manager.getAppWidgetOptions(id)
        }.getOrNull() ?: return providerLayout
        return layoutForSize(
            options.getInt(
                AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH
            ),
            options.getInt(
                AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT
            ),
            providerLayout
        )
    }

    fun updateAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        listOf(
            NowBriefWidget2x1::class.java to R.layout.now_brief_widget_2x1,
            NowBriefWidget2x2::class.java to R.layout.now_brief_widget_2x2,
            NowBriefWidget4x2::class.java to R.layout.now_brief_widget_4x2
        ).forEach { (cls, layout) ->
            val ids = manager.getAppWidgetIds(
                ComponentName(context, cls)
            )
            ids.forEach { id ->
                manager.updateAppWidget(
                    id,
                    build(
                        context,
                        layoutForId(context, id, layout), id
                    )
                )
            }
        }
    }

    fun build(
        context: Context, layout: Int,
        id: Int = AppWidgetManager.INVALID_APPWIDGET_ID,
        reportedWidthDp: Int? = null
    ): RemoteViews {
        val period = NowBriefPolicy.periodAt(LocalDateTime.now())
        val dark = (context.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val views = RemoteViews(context.packageName, layout)
        val cfg = settings(context, id)
        if (layout == R.layout.now_brief_widget_2x1) {
            val reportedWidth = reportedWidthDp ?: if (
                id != AppWidgetManager.INVALID_APPWIDGET_ID
            ) {
                runCatching {
                    AppWidgetManager.getInstance(context)
                        .getAppWidgetOptions(id)
                        .getInt(
                            AppWidgetManager
                                .OPTION_APPWIDGET_MIN_WIDTH
                        )
                }.getOrDefault(0)
            } else {
                0
            }
            views.setViewLayoutWidth(
                R.id.now_brief_widget_capsule,
                capsuleWidthDp(reportedWidth).toFloat(),
                TypedValue.COMPLEX_UNIT_DIP
            )
        }
        views.setImageViewBitmap(
            R.id.now_brief_widget_bg,
            backgroundBitmap(period, dark, layout, cfg)
        )
        views.setImageViewBitmap(
            R.id.now_brief_widget_icon,
            NowBriefCapsule.widgetIconBitmap(context, period)
        )
        val lang = language(context)
        views.setTextViewText(
            R.id.now_brief_widget_title,
            if (layout == R.layout.now_brief_widget_2x1) {
                if (lang == "ru") "Мой день" else "Now brief"
            } else {
                NowBriefWidgetText.periodTitle(period, lang)
            }
        )
        val textColor = if (dark) {
            0xFFFCFCFF.toInt()
        } else {
            0xFF010102.toInt()
        }
        views.setTextColor(R.id.now_brief_widget_title, textColor)
        // 2x1 has no subtitle view; RemoteViews ignores
        // unknown ids only if absent from layout, so guard.
        if (layout != R.layout.now_brief_widget_2x1) {
            views.setTextViewText(
                R.id.now_brief_widget_subtitle,
                highlight(
                    context, period, lang,
                    large = layout == R.layout.now_brief_widget_4x2
                )
            )
            views.setTextColor(
                R.id.now_brief_widget_subtitle, textColor
            )
        }
        val intent = Intent(context, MainActivity::class.java)
            .putExtra(
                MainActivity.EXTRA_DESTINATION,
                MainActivity.DESTINATION_NOW_BRIEF_WIDGET
            )
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        val pending = PendingIntent.getActivity(
            context, 41140 + layout, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(
            if (layout == R.layout.now_brief_widget_2x1) {
                R.id.now_brief_widget_capsule
            } else {
                R.id.now_brief_widget_root
            },
            pending
        )
        return views
    }

    /**
     * F74: ranked highlight instead of fixed order.
     * Every candidate is real cached/live data; the
     * ranker (NowBriefWidgetText) weighs period, severe
     * weather, low Energy, imminent alarm, low phone /
     * wearable battery and fresh news, respecting the
     * content customization (disabled never shows,
     * prioritized boosted). The chosen document is
     * stored so refreshes do not make it jump.
     */
    private fun highlight(
        context: Context, period: NowBriefPeriod,
        lang: String, large: Boolean
    ): String {
        fun sentence(value: String): String = if (large) {
            NowBriefWidgetText.briefing(period, lang, value)
        } else {
            value
        }
        val texts = mutableMapOf<String, String>()
        var weatherFresh = false
        var weatherCode: Int? = null
        var temperature: Double? = null
        runCatching {
            val w = NowBriefWeather.statusMap(context)
            val temp = (w["temperature"] as? Number)?.toDouble()
            val fetched = (w["fetchedAt"] as? Number)?.toLong() ?: 0L
            if (temp != null && !temp.isNaN() &&
                System.currentTimeMillis() - fetched < 3 * 3600_000L
            ) {
                weatherFresh = true
                temperature = temp
                weatherCode = (w["weatherCode"] as? Number)?.toInt()
                texts["weather"] =
                    NowBriefWidgetText.weatherSentence(
                        lang = lang,
                        weatherCode = weatherCode,
                        temperature = temp,
                        high = (w["high"] as? Number)?.toDouble(),
                        low = (w["low"] as? Number)?.toDouble(),
                        place = (w["placeName"] as? String)
                            ?.takeIf { it.isNotBlank() }
                    )
            }
        }
        var energyScore: Int? = null
        runCatching {
            val e = NowBriefEnergy.statusMap(context)
            val score = (e["score"] as? Number)?.toInt()
            val date = e["scoreDate"] as? String
            if (score != null &&
                date == LocalDate.now().toString()
            ) {
                energyScore = score
                texts["energy"] = when (lang) {
                    "vi" -> "Điểm năng lượng $score"
                    "ru" -> "Энергия $score"
                    else -> "Energy score $score"
                }
            }
        }
        var alarmInMinutes: Long? = null
        runCatching {
            val a = NowBriefAlarm.statusMap(context)
            if (a["state"] == "morning_alarm") {
                val trigger = (a["triggerAt"] as? Number)?.toLong()
                if (trigger != null &&
                    trigger > System.currentTimeMillis()
                ) {
                    alarmInMinutes =
                        (trigger - System.currentTimeMillis()) /
                            60_000L
                    val cal = java.util.Calendar.getInstance()
                        .apply { timeInMillis = trigger }
                    val time = String.format(
                        Locale.ROOT, "%02d:%02d",
                        cal.get(java.util.Calendar.HOUR_OF_DAY),
                        cal.get(java.util.Calendar.MINUTE)
                    )
                    texts["alarm"] = when (lang) {
                        "vi" -> "Chuông báo buổi sáng $time"
                        "ru" -> "Утренний будильник $time"
                        else -> "Morning alarm $time"
                    }
                }
            }
        }
        var phoneBattery: Int? = null
        var phoneCharging = false
        runCatching {
            val sticky = context.registerReceiver(
                null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            )
            val level = sticky?.getIntExtra(
                BatteryManager.EXTRA_LEVEL, -1
            ) ?: -1
            val scale = sticky?.getIntExtra(
                BatteryManager.EXTRA_SCALE, 100
            ) ?: 100
            if (level >= 0 && scale > 0) {
                val pct = level * 100 / scale
                phoneBattery = pct
                val status = sticky?.getIntExtra(
                    BatteryManager.EXTRA_STATUS, -1
                ) ?: -1
                val plugged = sticky?.getIntExtra(
                    BatteryManager.EXTRA_PLUGGED, 0
                ) ?: 0
                phoneCharging =
                    status == BatteryManager.BATTERY_STATUS_CHARGING ||
                        status == BatteryManager.BATTERY_STATUS_FULL ||
                        plugged != 0
                texts["phone"] = when (lang) {
                    "vi" -> "Pin điện thoại $pct%"
                    "ru" -> "Батарея телефона $pct%"
                    else -> "Phone battery $pct%"
                }
            }
        }
        var lowestDevice: Int? = null
        runCatching {
            // F87: freshness-gated device evidence only
            // (see NowBriefCapsule.widgetDevices), and a
            // charging device never holds the highlight.
            val devices = NowBriefCapsule
                .widgetDevices(context)
                .mapNotNull { map ->
                    val name = map["name"] as? String
                        ?: return@mapNotNull null
                    NowBriefWidgetText.DeviceBattery(
                        name = name,
                        levels = listOf(
                            "batteryLevel", "budsBatteryLeft",
                            "budsBatteryRight",
                            "budsBatteryCase"
                        ).mapNotNull {
                            (map[it] as? Number)?.toInt()
                        },
                        charging = map["charging"] == true
                    )
                }
            val lowest = NowBriefWidgetText
                .lowestDeviceBattery(devices)
            if (lowest != null) {
                lowestDevice = lowest.second
                texts["devices"] = when (lang) {
                    "vi" -> "${lowest.first} còn ${lowest.second}% pin"
                    "ru" -> "${lowest.first}: заряд ${lowest.second}%"
                    else -> "${lowest.first} battery ${lowest.second}%"
                }
            }
        }
        var newsAgeMinutes: Long? = null
        runCatching {
            val news = NowBriefNews.statusMap(context, lang)
            val items = news["items"] as? List<*>
                ?: emptyList<Any>()
            val now = System.currentTimeMillis()
            for (entry in items) {
                val map = entry as? Map<*, *> ?: continue
                val title = (map["title"] as? String)
                    ?.trim().orEmpty()
                val published =
                    (map["publishedAt"] as? Number)?.toLong()
                        ?: 0L
                if (title.isBlank() || published <= 0L) continue
                val ageMin = (now - published) / 60_000L
                if (ageMin in 0..120) {
                    newsAgeMinutes = ageMin
                    texts["news"] = title
                    break
                }
            }
        }
        val settings = NowBriefContentSettings.statusMap(context)
        @Suppress("UNCHECKED_CAST")
        val included = (settings["included"] as? List<String>)
            ?.toSet() ?: NowBriefContentSettings.CARD_IDS.toSet()
        @Suppress("UNCHECKED_CAST")
        val prioritized =
            (settings["prioritized"] as? List<String>)
                ?.toSet() ?: emptySet()
        val candidates = NowBriefWidgetText.widgetCandidates(
            NowBriefWidgetText.WidgetSignals(
                period = period,
                weatherFresh = weatherFresh,
                weatherCode = weatherCode,
                temperature = temperature,
                energyScore = energyScore,
                alarmInMinutes = alarmInMinutes,
                phoneBattery = phoneBattery,
                phoneCharging = phoneCharging,
                lowestDeviceBattery = lowestDevice,
                newsAgeMinutes = newsAgeMinutes,
                included = included,
                prioritized = prioritized
            )
        ).filter { it.id in texts }
        val prefs = context.getSharedPreferences(
            PREFS, Context.MODE_PRIVATE
        )
        val periodKey = NowBriefPolicy.periodKey(
            LocalDateTime.now()
        )
        val nowMs = System.currentTimeMillis()
        val chosen = NowBriefWidgetText.chooseWidgetHighlight(
            candidates = candidates,
            previousId = prefs.getString("highlight.id", null),
            previousPeriodKey =
                prefs.getString("highlight.period", null),
            periodKey = periodKey,
            chosenAtMs = prefs.getLong("highlight.at", 0L),
            nowMs = nowMs
        )
        if (chosen == null) {
            // No real highlight (or all disabled): the
            // complementary period opener alone, never
            // invented data and never a repeated recap.
            return sentence(
                NowBriefWidgetText.periodSentence(period, lang)
            )
        }
        if (prefs.getString("highlight.id", null) != chosen.id ||
            prefs.getString("highlight.period", null) != periodKey ||
            nowMs - prefs.getLong("highlight.at", 0L) >=
                NowBriefWidgetText.HIGHLIGHT_MAX_HOLD_MS
        ) {
            prefs.edit()
                .putString("highlight.id", chosen.id)
                .putString("highlight.period", periodKey)
                .putLong("highlight.at", nowMs)
                .apply()
        }
        return sentence(texts.getValue(chosen.id))
    }

    /** F74: preference change re-ranks immediately,
     * like native updateAiSuggestionRankerForPreferenceChange. */
    fun onPreferenceChanged(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove("highlight.id")
            .remove("highlight.period")
            .remove("highlight.at")
            .apply()
        updateAll(context)
    }

    private fun language(context: Context): String {
        val tag = ConverterPrefs(context).getAppLanguageTag()
            ?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val code = if (tag.isNotBlank() && tag != "system") {
            tag
        } else {
            context.resources.configuration.locales.get(0)
                ?.language?.lowercase(Locale.ROOT).orEmpty()
        }
        return when {
            code.startsWith("vi") -> "vi"
            code.startsWith("ru") -> "ru"
            else -> "en"
        }
    }

    private fun gradientColors(
        period: NowBriefPeriod, dark: Boolean
    ): IntArray = when (period) {
        // F68: light surfaces are the pastel period
        // gradients in the supplied native images
        // (pale cyan morning, cream evening), not the
        // saturated blue/purple that read as a dark
        // empty card on the home screen. Dark surfaces
        // stay period-tinted and bright enough that the
        // card never collapses to near-black.
        NowBriefPeriod.MORNING -> if (dark) {
            intArrayOf(0xFF315C7D.toInt(), 0xFF356B63.toInt())
        } else {
            intArrayOf(0xFFD8EEFF.toInt(), 0xFFEFFFF8.toInt())
        }
        NowBriefPeriod.MIDDAY -> if (dark) {
            intArrayOf(0xFF315C7D.toInt(), 0xFF5F6B4A.toInt())
        } else {
            intArrayOf(0xFFDFF7FF.toInt(), 0xFFFFF3D6.toInt())
        }
        NowBriefPeriod.AFTERNOON -> if (dark) {
            intArrayOf(0xFF315C7D.toInt(), 0xFF6B6242.toInt())
        } else {
            intArrayOf(0xFFE3FFF1.toInt(), 0xFFFFE9C7.toInt())
        }
        NowBriefPeriod.EVENING -> if (dark) {
            intArrayOf(0xFF5C567E.toInt(), 0xFF7A5A6E.toInt())
        } else {
            intArrayOf(0xFFFFF3CF.toInt(), 0xFFFFE3EC.toInt())
        }
        NowBriefPeriod.NIGHT -> if (dark) {
            intArrayOf(0xFF354B78.toInt(), 0xFF514B7D.toInt())
        } else {
            intArrayOf(0xFFDDE7FF.toInt(), 0xFFF3E6FF.toInt())
        }
    }

    private fun withOpacity(color: Int, step: Int): Int {
        val alpha = when (step) {
            0 -> 179 // 70%
            1 -> 217 // 85%
            else -> 255
        }
        return (alpha shl 24) or (color and 0x00FFFFFF)
    }

    fun previewBitmap(
        context: Context, layout: Int,
        cfg: NowBriefWidgetSettings
    ): Bitmap {
        val period = NowBriefPolicy.periodAt(LocalDateTime.now())
        val dark = (context.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        return backgroundBitmap(period, dark, layout, cfg)
    }

    private fun backgroundBitmap(
        period: NowBriefPeriod, dark: Boolean, layout: Int,
        cfg: NowBriefWidgetSettings
    ): Bitmap {
        val w = if (layout == R.layout.now_brief_widget_4x2) 800 else 440
        val h = if (layout == R.layout.now_brief_widget_2x1) 200 else 440
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        if (!cfg.background) return bitmap
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (!cfg.dynamic) {
            // Basic: translucent frosted solid. Dynamic
            // (default) is the period gradient at every
            // size, including 4x2 — F64 forced the large
            // card to a dark solid, which is the dark
            // empty 4x2 in the 2026-12-30 screenshot.
            val base = if (dark) 0xFF334155.toInt()
                else 0xFFFCFCFF.toInt()
            val alpha = when (cfg.opacityStep) {
                0 -> 134 // 75% of native BF alpha
                1 -> 162
                else -> 191
            }
            paint.color = (alpha shl 24) or (base and 0x00FFFFFF)
        } else {
            val colors = gradientColors(period, dark)
            paint.shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                withOpacity(colors[0], cfg.opacityStep),
                withOpacity(colors[1], cfg.opacityStep),
                Shader.TileMode.CLAMP
            )
        }
        // F68 radii in dp, scaled by each bitmap's
        // px-per-dp: card corner 20dp as in the native
        // images, pill half-height. Shape order follows
        // the five native choices: default, capsule,
        // leaf bud 1/2, leaf sprout.
        val density = when (layout) {
            R.layout.now_brief_widget_4x2 -> w / 310f
            R.layout.now_brief_widget_2x1 -> h / 64f
            else -> w / 150f
        }
        val medium = 20f * density
        val big = 28f * density
        val small = 14f * density
        val radii = when (cfg.shape) {
            1 -> FloatArray(8) { h / 2f }
            2 -> floatArrayOf(big, big, small, small,
                small, small, big, big)
            3 -> floatArrayOf(small, small, big, big,
                big, big, small, small)
            4 -> floatArrayOf(small, small, big, big,
                small, small, small, small)
            else -> FloatArray(8) {
                if (layout == R.layout.now_brief_widget_2x1) {
                    h / 2f
                } else {
                    medium
                }
            }
        }
        val path = Path().apply {
            addRoundRect(
                RectF(0f, 0f, w.toFloat(), h.toFloat()),
                radii, Path.Direction.CW
            )
        }
        canvas.drawPath(path, paint)
        return bitmap
    }

}

abstract class NowBriefWidgetProvider(
    private val layout: Int
) : AppWidgetProvider() {
    // F74 event triggers, native-style: a changed next
    // alarm clock, battery-low/okay and power plug
    // events re-rank the highlight immediately instead
    // of waiting for the 30-minute widget period.
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            android.app.AlarmManager
                .ACTION_NEXT_ALARM_CLOCK_CHANGED,
            Intent.ACTION_BATTERY_LOW,
            Intent.ACTION_BATTERY_OKAY,
            Intent.ACTION_POWER_CONNECTED,
            Intent.ACTION_POWER_DISCONNECTED ->
                runCatching {
                    NowBriefWidget.updateAll(
                        context.applicationContext
                    )
                }
            else -> super.onReceive(context, intent)
        }
    }

    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        ids: IntArray
    ) {
        ids.forEach { id ->
            manager.updateAppWidget(
                id,
                NowBriefWidget.build(
                    context,
                    NowBriefWidget.layoutForId(context, id, layout),
                    id
                )
            )
        }
        // F66: Android's minimum widget period is
        // 30 minutes. This wake refreshes weather only
        // when due and Android allows a fresh location
        // fix; foreground-only permission in the
        // background normally does not, so the cache is
        // left honest until the next Brief entry.
        // F87: the 30-minute wake also captures a
        // just-published Energy Score and rescans
        // device batteries; both are throttled and
        // redraw the widget when their value changes.
        runCatching {
            NowBriefEnergy.refreshBackground(
                context.applicationContext
            )
        }
        runCatching {
            NowBriefCapsule.refreshDevicesForWidget(
                context.applicationContext
            )
        }
        val pending = goAsync()
        NowBriefWeather.refreshPeriodic(context) {
            pending.finish()
        }
    }

    // F76: drag-resize swaps 2x1/2x2/4x2 layout
    // immediately, using the size the launcher just
    // reported rather than waiting for the next update.
    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        id: Int,
        newOptions: Bundle
    ) {
        val resized = NowBriefWidget.layoutForSize(
            newOptions.getInt(
                AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH
            ),
            newOptions.getInt(
                AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT
            ),
            layout
        )
        manager.updateAppWidget(
            id,
            NowBriefWidget.build(
                context, resized, id,
                reportedWidthDp = newOptions.getInt(
                    AppWidgetManager
                        .OPTION_APPWIDGET_MIN_WIDTH
                )
            )
        )
    }

    override fun onEnabled(context: Context) {
        // F66: first widget placed arms the 30-minute
        // check even when the Brief capsule is off.
        NowBriefWeather.refreshPeriodic(context)
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        NowBriefWidget.deleteSettings(context, ids)
    }
}

class NowBriefWidget2x1 :
    NowBriefWidgetProvider(R.layout.now_brief_widget_2x1)

class NowBriefWidget2x2 :
    NowBriefWidgetProvider(R.layout.now_brief_widget_2x2)

class NowBriefWidget4x2 :
    NowBriefWidgetProvider(R.layout.now_brief_widget_4x2)

/**
 * F64 native-style widget background settings.
 * REA: NowBriefWidgetSettingActivity exposes background
 * on/off, Basic/Dynamic color (Dynamic default),
 * 70/85/100 opacity and five SESL shapes.
 */
class NowBriefWidgetSettingActivity : Activity() {
    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private var layout = R.layout.now_brief_widget_2x1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        widgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        layout = NowBriefWidget.layoutForId(this, widgetId)
        setContentView(R.layout.now_brief_widget_setting)
        val initial = NowBriefWidget.settings(this, widgetId)
        val background = findViewById<Switch>(
            R.id.now_brief_widget_setting_background
        )
        val basic = findViewById<RadioButton>(
            R.id.now_brief_widget_setting_basic
        )
        val dynamic = findViewById<RadioButton>(
            R.id.now_brief_widget_setting_dynamic
        )
        val opacity = findViewById<SeekBar>(
            R.id.now_brief_widget_setting_opacity
        )
        val shapes = findViewById<RadioGroup>(
            R.id.now_brief_widget_setting_shape_group
        )
        val preview = findViewById<ImageView>(
            R.id.now_brief_widget_setting_preview
        )
        background.isChecked = initial.background
        basic.isChecked = !initial.dynamic
        dynamic.isChecked = initial.dynamic
        opacity.progress = initial.opacityStep
        val shapeButtons = (0..4).map { index ->
            RadioButton(this).apply {
                id = View.generateViewId()
                text = (index + 1).toString()
                isChecked = index == initial.shape
            }.also { shapes.addView(it) }
        }
        fun current() = NowBriefWidgetSettings(
            background = background.isChecked,
            dynamic = dynamic.isChecked,
            opacityStep = opacity.progress,
            shape = shapeButtons.indexOfFirst { it.isChecked }
                .coerceAtLeast(0)
        )
        fun refresh() {
            preview.setImageBitmap(
                NowBriefWidget.previewBitmap(this, layout, current())
            )
        }
        background.setOnCheckedChangeListener { _, _ -> refresh() }
        basic.setOnCheckedChangeListener { _, _ -> refresh() }
        dynamic.setOnCheckedChangeListener { _, _ -> refresh() }
        opacity.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(
                    bar: SeekBar?, value: Int, fromUser: Boolean
                ) = refresh()
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) {}
            }
        )
        shapes.setOnCheckedChangeListener { _, _ -> refresh() }
        findViewById<Button>(
            R.id.now_brief_widget_setting_cancel
        ).setOnClickListener { finish() }
        findViewById<Button>(
            R.id.now_brief_widget_setting_save
        ).setOnClickListener {
            NowBriefWidget.saveSettings(this, widgetId, current())
            NowBriefWidget.updateOne(this, layout, widgetId)
            setResult(
                RESULT_OK,
                Intent().putExtra(
                    AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId
                )
            )
            finish()
        }
        refresh()
    }
}
