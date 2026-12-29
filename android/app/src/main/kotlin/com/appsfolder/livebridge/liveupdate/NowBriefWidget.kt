package com.kakao.taxi.liveupdate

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
import android.graphics.RectF
import android.graphics.Shader
import android.os.BatteryManager
import android.widget.RemoteViews
import com.kakao.taxi.MainActivity
import com.kakao.taxi.R
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.roundToInt

/**
 * F63 Now Brief home widgets (2x1 / 2x2 / 4x2).
 *
 * REA (FEATURE-REA sec. AH): native widget is a Glance
 * AiSuggestionAppWidget with policy-selected content;
 * picker sizes/layout from Cường's reference image.
 * Clone uses RemoteViews (no Glance dependency),
 * period gradient + measured sunrise disc, tap opens
 * the Brief page, highlight only from real cached
 * weather / Energy / next Samsung morning alarm /
 * phone battery. No data -> honest generic line.
 */
internal object NowBriefWidget {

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
                    id, build(context, layout)
                )
            }
        }
    }

    fun build(context: Context, layout: Int): RemoteViews {
        val period = NowBriefPolicy.periodAt(LocalDateTime.now())
        val dark = (context.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val views = RemoteViews(context.packageName, layout)
        views.setImageViewBitmap(
            R.id.now_brief_widget_bg,
            backgroundBitmap(period, dark, layout)
        )
        views.setImageViewBitmap(
            R.id.now_brief_widget_icon,
            discBitmap(period)
        )
        views.setTextViewText(
            R.id.now_brief_widget_title, "Now brief"
        )
        views.setTextColor(
            R.id.now_brief_widget_title,
            if (dark) Color.WHITE else 0xFF1B1B2F.toInt()
        )
        // 2x1 has no subtitle view; RemoteViews ignores
        // unknown ids only if absent from layout, so guard.
        if (layout != R.layout.now_brief_widget_2x1) {
            views.setTextViewText(
                R.id.now_brief_widget_subtitle,
                highlight(context)
            )
            views.setTextColor(
                R.id.now_brief_widget_subtitle,
                if (dark) 0xFFD8D8E8.toInt() else 0xFF3D3D55.toInt()
            )
        }
        val intent = Intent(context, MainActivity::class.java)
            .putExtra(
                MainActivity.EXTRA_DESTINATION,
                MainActivity.DESTINATION_NOW_BRIEF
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
            R.id.now_brief_widget_root, pending
        )
        return views
    }

    private fun highlight(context: Context): String {
        val lang = language(context)
        // Real cached weather (fresh within 3h).
        runCatching {
            val w = NowBriefWeather.statusMap(context)
            val temp = (w["temperature"] as? Number)?.toDouble()
            val fetched = (w["fetchedAt"] as? Number)?.toLong() ?: 0L
            if (temp != null && !temp.isNaN() &&
                System.currentTimeMillis() - fetched < 3 * 3600_000L
            ) {
                val place = (w["placeName"] as? String)
                    ?.takeIf { it.isNotBlank() }
                val t = "${temp.roundToInt()}°"
                return when (lang) {
                    "vi" -> if (place != null) {
                        "$place · $t"
                    } else {
                        "Thời tiết hiện tại $t"
                    }
                    "ru" -> if (place != null) {
                        "$place · $t"
                    } else {
                        "Сейчас $t"
                    }
                    else -> if (place != null) {
                        "$place · $t"
                    } else {
                        "Currently $t"
                    }
                }
            }
        }
        // Real cached Energy Score, today only.
        runCatching {
            val e = NowBriefEnergy.statusMap(context)
            val score = (e["score"] as? Number)?.toInt()
            val date = e["scoreDate"] as? String
            if (score != null && date == LocalDate.now().toString()) {
                return when (lang) {
                    "vi" -> "Điểm năng lượng $score"
                    "ru" -> "Энергия $score"
                    else -> "Energy score $score"
                }
            }
        }
        // Real next Samsung Clock morning alarm.
        runCatching {
            val a = NowBriefAlarm.statusMap(context)
            if (a["state"] == "morning_alarm") {
                val trigger = (a["triggerAt"] as? Number)?.toLong()
                if (trigger != null) {
                    val cal = java.util.Calendar.getInstance()
                        .apply { timeInMillis = trigger }
                    val time = String.format(
                        Locale.ROOT, "%02d:%02d",
                        cal.get(java.util.Calendar.HOUR_OF_DAY),
                        cal.get(java.util.Calendar.MINUTE)
                    )
                    return when (lang) {
                        "vi" -> "Chuông báo buổi sáng $time"
                        "ru" -> "Утренний будильник $time"
                        else -> "Morning alarm $time"
                    }
                }
            }
        }
        // Real phone battery.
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
                return when (lang) {
                    "vi" -> "Pin điện thoại $pct%"
                    "ru" -> "Батарея телефона $pct%"
                    else -> "Phone battery $pct%"
                }
            }
        }
        return when (lang) {
            "vi" -> "Tin nổi bật hôm nay"
            "ru" -> "Главное за сегодня"
            else -> "Get today's highlights"
        }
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
        NowBriefPeriod.MORNING -> if (dark) {
            intArrayOf(0xFF2B3A67.toInt(), 0xFF7A6A3A.toInt())
        } else {
            intArrayOf(0xFFBFE3F2.toInt(), 0xFFF7E7B4.toInt())
        }
        NowBriefPeriod.MIDDAY,
        NowBriefPeriod.AFTERNOON -> if (dark) {
            intArrayOf(0xFF243B55.toInt(), 0xFF3E5C50.toInt())
        } else {
            intArrayOf(0xFFBFE0F5.toInt(), 0xFFDFF3E2.toInt())
        }
        NowBriefPeriod.EVENING -> if (dark) {
            intArrayOf(0xFF3A2B5C.toInt(), 0xFF6B3A5C.toInt())
        } else {
            intArrayOf(0xFFD9CFF5.toInt(), 0xFFF5D9C8.toInt())
        }
        NowBriefPeriod.NIGHT -> if (dark) {
            intArrayOf(0xFF141B33.toInt(), 0xFF2B2350.toInt())
        } else {
            intArrayOf(0xFFC9D2F2.toInt(), 0xFFE2D9F5.toInt())
        }
    }

    private fun backgroundBitmap(
        period: NowBriefPeriod, dark: Boolean, layout: Int
    ): Bitmap {
        val w = if (layout == R.layout.now_brief_widget_4x2) 800 else 440
        val h = if (layout == R.layout.now_brief_widget_2x1) 200 else 440
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val colors = gradientColors(period, dark)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                colors[0], colors[1], Shader.TileMode.CLAMP
            )
        }
        val radius = if (layout == R.layout.now_brief_widget_2x1) {
            h / 2f
        } else {
            64f
        }
        canvas.drawRoundRect(
            RectF(0f, 0f, w.toFloat(), h.toFloat()),
            radius, radius, paint
        )
        return bitmap
    }

    /** Measured sunrise disc, same family as capsule. */
    private fun discBitmap(period: NowBriefPeriod): Bitmap {
        val size = 144
        val bitmap = Bitmap.createBitmap(
            size, size, Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(bitmap)
        val colors = when (period) {
            NowBriefPeriod.MORNING ->
                0xFF7B61E8.toInt() to 0xFFF2A65A.toInt()
            NowBriefPeriod.MIDDAY,
            NowBriefPeriod.AFTERNOON ->
                0xFF5B8DEF.toInt() to 0xFF7B61E8.toInt()
            NowBriefPeriod.EVENING ->
                0xFF6A4FD0.toInt() to 0xFFB45FD0.toInt()
            NowBriefPeriod.NIGHT ->
                0xFF3E3A8C.toInt() to 0xFF6A4FD0.toInt()
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, size.toFloat(), size.toFloat(),
                colors.first, colors.second, Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        // White sunrise dome + base line.
        val white = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
        }
        canvas.drawArc(
            RectF(size * 0.30f, size * 0.34f, size * 0.70f, size * 0.74f),
            180f, 180f, true, white
        )
        white.strokeWidth = size * 0.055f
        white.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(
            size * 0.24f, size * 0.68f,
            size * 0.76f, size * 0.68f, white
        )
        return bitmap
    }
}

internal abstract class NowBriefWidgetProvider(
    private val layout: Int
) : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        ids: IntArray
    ) {
        ids.forEach { id ->
            manager.updateAppWidget(
                id, NowBriefWidget.build(context, layout)
            )
        }
    }
}

class NowBriefWidget2x1 :
    NowBriefWidgetProvider(R.layout.now_brief_widget_2x1)

class NowBriefWidget2x2 :
    NowBriefWidgetProvider(R.layout.now_brief_widget_2x2)

class NowBriefWidget4x2 :
    NowBriefWidgetProvider(R.layout.now_brief_widget_4x2)
