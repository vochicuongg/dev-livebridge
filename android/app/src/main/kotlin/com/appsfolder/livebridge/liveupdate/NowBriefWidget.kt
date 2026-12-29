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
import kotlin.math.roundToInt

/**
 * F64 Now Brief home widgets (2x1 / 2x2 / 4x2).
 *
 * Deep REA (FEATURE-REA sec. AH/AI): native is one
 * Samsung multi-size Glance widget; standard Android
 * cannot reproduce that picker entry, so three
 * RemoteViews providers carry the native layouts,
 * vertical period gradients, typography, previews and
 * background settings as exactly as the platform
 * allows. Content remains real cached data only;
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
            .updateAppWidget(id, build(context, layout, id))
    }

    fun layoutForId(context: Context, id: Int): Int {
        val info = AppWidgetManager.getInstance(context)
            .getAppWidgetInfo(id)
        return when (info?.provider?.className) {
            NowBriefWidget2x2::class.java.name ->
                R.layout.now_brief_widget_2x2
            NowBriefWidget4x2::class.java.name ->
                R.layout.now_brief_widget_4x2
            else -> R.layout.now_brief_widget_2x1
        }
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
                    id, build(context, layout, id)
                )
            }
        }
    }

    fun build(
        context: Context, layout: Int,
        id: Int = AppWidgetManager.INVALID_APPWIDGET_ID
    ): RemoteViews {
        val period = NowBriefPolicy.periodAt(LocalDateTime.now())
        val dark = (context.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val views = RemoteViews(context.packageName, layout)
        val cfg = settings(context, id)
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
            if (lang == "ru") "Мой день" else "Now brief"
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
                    context,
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

    private fun highlight(context: Context, large: Boolean): String {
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
        if (large) {
            return when (lang) {
                "vi" -> "Nhận đề xuất cá nhân hóa thay đổi " +
                    "liên tục trong ngày."
                "ru" -> "Персонализированная в зависимости " +
                    "от времени суток сводка."
                else -> "Get a personalized briefing that " +
                    "changes throughout the day."
            }
        }
        return when (lang) {
            "vi" -> "Tin nổi bật hôm nay"
            "ru" -> "Главное за сегодня"
            else -> "Get today's highlights."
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
            intArrayOf(0xFF26486B.toInt(), 0xFF385D6B.toInt())
        } else {
            intArrayOf(0xFF9FC5FF.toInt(), 0xFFCDFFF4.toInt())
        }
        NowBriefPeriod.MIDDAY,
        NowBriefPeriod.AFTERNOON -> if (dark) {
            intArrayOf(0xFF26486B.toInt(), 0xFF4B4837.toInt())
        } else {
            intArrayOf(0xFFDCFFF0.toInt(), 0xFFFFE4C2.toInt())
        }
        NowBriefPeriod.EVENING,
        NowBriefPeriod.NIGHT -> if (dark) {
            intArrayOf(0xFF26486B.toInt(), 0xFF38386B.toInt())
        } else {
            intArrayOf(0xFFBAC7FF.toInt(), 0xFFFFD3E8.toInt())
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
        val large = layout == R.layout.now_brief_widget_4x2
        if (!cfg.dynamic || large) {
            // Native large preview/card is a translucent
            // solid; Basic uses the same surface treatment.
            val base = if (dark) 0xFF1C2733.toInt()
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
        // SESL preview radii scaled to actual widget:
        // medium 20dp, large 24.9dp, small 16.7dp,
        // capsule half-height. Shape order follows the
        // five native choices: default, capsule, leaf
        // bud 1/2, leaf sprout.
        val density = w / 220f
        val medium = 20f * density
        val big = 24.9f * density
        val small = 16.7f * density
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
    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        ids: IntArray
    ) {
        ids.forEach { id ->
            manager.updateAppWidget(
                id, NowBriefWidget.build(context, layout, id)
            )
        }
        // F66: Android's minimum widget period is
        // 30 minutes. This wake refreshes weather only
        // when due and Android allows a fresh location
        // fix; foreground-only permission in the
        // background normally does not, so the cache is
        // left honest until the next Brief entry.
        val pending = goAsync()
        NowBriefWeather.refreshPeriodic(context) {
            pending.finish()
        }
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
