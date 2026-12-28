package com.kakao.taxi.liveupdate

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.BatteryManager
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.kakao.taxi.MainActivity
import com.kakao.taxi.R
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/**
 * Feature F1: Now Brief capsule.
 *
 * A greeting capsule in the Samsung Now Brief spirit, posted
 * through the same ongoing-activity extras the flashlight
 * capsule already proves on device. Deliberately quiet:
 * IMPORTANCE_LOW channel, PRIORITY_LOW and sortKey below
 * Buds/Watch/Fit/Charging/utility so it can never swallow or
 * outrank another Now Bar (Round 652 lesson). One notification
 * id, re-posting dedupes; opening Brief consumes the period.
 */
internal object NowBriefCapsule {
    const val CHANNEL_ID = "livebridge_now_brief"
    const val NOTIFICATION_ID = 41131
    const val DESTINATION = "now_brief"

    private const val SORT_KEY = "008_livebridge_brief"
    private const val SMART_SUGGESTIONS_PACKAGE =
        "com.samsung.android.smartsuggestions"
    private const val REQUEST_CODE_OPEN = 41131
    private const val REQUEST_CODE_ALARM = 41132

    private const val ONGOING_PREFIX = "android.ongoingActivityNoti."
    private const val KEY_STYLE = "${ONGOING_PREFIX}style"
    private const val KEY_PRIMARY_INFO = "${ONGOING_PREFIX}primaryInfo"
    private const val KEY_SECONDARY_INFO = "${ONGOING_PREFIX}secondaryInfo"
    private const val KEY_CHIP_BG_COLOR = "${ONGOING_PREFIX}chipBgColor"
    private const val KEY_CHIP_ICON = "${ONGOING_PREFIX}chipIcon"
    private const val KEY_CHIP_EXPANDED_TEXT =
        "${ONGOING_PREFIX}chipExpandedText"
    private const val KEY_FIRST_ICON = "${ONGOING_PREFIX}firstIcon"
    private const val KEY_NOWBAR_ICON = "${ONGOING_PREFIX}nowbarIcon"
    private const val KEY_NOWBAR_PRIMARY_INFO =
        "${ONGOING_PREFIX}nowbarPrimaryInfo"
    private const val KEY_NOWBAR_SECONDARY_INFO =
        "${ONGOING_PREFIX}nowbarSecondaryInfo"
    private const val KEY_SHOW_SMALL_ICON = "android.showSmallIcon"
    private const val STYLE_DEFAULT = 1

    /** Post, refresh or cancel the capsule to match prefs + policy. */
    fun sync(context: Context) {
        val appContext = context.applicationContext
        val prefs = ConverterPrefs(appContext)
        val now = LocalDateTime.now()
        if (!NowBriefPolicy.shouldPost(
                enabled = prefs.getNowBriefEnabled(),
                now = now,
                consumedKey = prefs.getNowBriefConsumedKey()
            )
        ) {
            cancel(appContext)
            if (!prefs.getNowBriefEnabled()) {
                cancelAlarm(appContext)
            } else {
                // Consumed for this period; wake at the next one.
                scheduleNextBoundary(appContext, now)
            }
            return
        }
        ensureChannel(appContext)
        val notification = build(appContext, now)
        runCatching {
            NotificationManagerCompat.from(appContext)
                .notify(NOTIFICATION_ID, notification)
        }
        prefs.setNowBriefPostedKey(NowBriefPolicy.periodKey(now))
        scheduleNextBoundary(appContext, now)
    }

    fun cancel(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context.applicationContext)
                .cancel(NOTIFICATION_ID)
        }
    }

    /**
     * Feature F2: re-arm this period's pill when the user
     * opens the settings preview. Clears the consumed mark
     * and re-posts immediately; preview never consumes.
     */
    fun reshow(context: Context) {
        val appContext = context.applicationContext
        val prefs = ConverterPrefs(appContext)
        prefs.setNowBriefEnabled(true)
        prefs.setNowBriefConsumedKey(null)
        sync(appContext)
    }

    /**
     * A capsule tap consumes this period's capsule. The
     * settings preview never calls this (Feature F2).
     */
    fun markOpened(context: Context) {
        val appContext = context.applicationContext
        val prefs = ConverterPrefs(appContext)
        prefs.setNowBriefConsumedKey(
            NowBriefPolicy.periodKey(LocalDateTime.now())
        )
        cancel(appContext)
        if (prefs.getNowBriefEnabled()) {
            scheduleNextBoundary(appContext, LocalDateTime.now())
        }
    }

    /**
     * Real data for the Brief page. Every value is read live;
     * unavailable sources come back null/empty so the UI can
     * show an honest empty state instead of invented numbers.
     */
    fun dataMap(context: Context): Map<String, Any?> {
        val appContext = context.applicationContext
        val battery = phoneBattery(appContext)
        val devices = runCatching {
            GalaxyBudsSppClient.mergeInto(
                ConnectedDeviceScanner.scan(appContext)
            )
        }.getOrDefault(emptyList())
        // Feature F2: Watch/Fit battery lives in the hidden
        // Samsung Battery widget host, not the Bluetooth
        // stack, so scanned Watch/Band entries arrive with a
        // null level. Merge the fresh widget value in; if
        // the scan missed the device entirely but the widget
        // is fresh, surface it under its generic name.
        val deviceMaps = devices.map { device ->
            val widgetKind = device.kind.takeIf {
                it == ConnectedDeviceKind.WATCH ||
                    it == ConnectedDeviceKind.BAND
            }
            mapOf<String, Any?>(
                "name" to device.name,
                "kind" to device.kind.name,
                "batteryLevel" to (device.batteryLevel
                    ?: widgetKind?.let {
                        SamsungBatteryWidgetHost.level(appContext, it)
                    }),
                "charging" to (widgetKind?.let {
                    SamsungBatteryWidgetHost.charging(appContext, it)
                } ?: false),
                "budsBatteryLeft" to device.budsBatteryLeft,
                "budsBatteryRight" to device.budsBatteryRight,
                "budsBatteryCase" to device.budsBatteryCase,
                "budsChargingLeft" to device.budsChargingLeft,
                "budsChargingRight" to device.budsChargingRight,
                "budsChargingCase" to device.budsChargingCase
            )
        }.toMutableList()
        for ((kind, genericName) in listOf(
            ConnectedDeviceKind.WATCH to "Galaxy Watch",
            ConnectedDeviceKind.BAND to "Galaxy Fit"
        )) {
            if (devices.any { it.kind == kind }) continue
            val level = SamsungBatteryWidgetHost.level(
                appContext, kind
            ) ?: continue
            deviceMaps.add(
                mapOf<String, Any?>(
                    "name" to genericName,
                    "kind" to kind.name,
                    "batteryLevel" to level,
                    "charging" to SamsungBatteryWidgetHost.charging(
                        appContext, kind
                    ),
                    "budsBatteryLeft" to null,
                    "budsBatteryRight" to null,
                    "budsBatteryCase" to null,
                    "budsChargingLeft" to false,
                    "budsChargingRight" to false,
                    "budsChargingCase" to false
                )
            )
        }
        val usage = dailyUsage(appContext)
        return mapOf(
            "phoneBatteryLevel" to battery?.first,
            "phoneCharging" to (battery?.second ?: false),
            "devices" to deviceMaps,
            "wifiBytesToday" to usage?.first,
            "mobileBytesToday" to usage?.second,
            "weather" to NowBriefWeather.statusMap(appContext)
                .also { NowBriefWeather.refreshIfStale(appContext) }
        )
    }

    private fun phoneBattery(context: Context): Pair<Int, Boolean>? {
        val intent = runCatching {
            context.registerReceiver(
                null,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            )
        }.getOrNull() ?: return null
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0) return null
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return (level * 100 / scale) to charging
    }

    private fun dailyUsage(context: Context): Pair<Long, Long>? {
        // Read-only peek at the network speed tracker's own
        // store; only meaningful for today, null otherwise.
        val prefs = context.getSharedPreferences(
            "live_bridge_network_daily_usage",
            Context.MODE_PRIVATE
        )
        val today = java.time.LocalDate.now().toString()
        if (prefs.getString("day", null) != today) return null
        return prefs.getLong("wifi_bytes", 0L) to
            prefs.getLong("mobile_bytes", 0L)
    }

    private fun build(context: Context, now: LocalDateTime): Notification {
        val period = NowBriefPolicy.periodAt(now)
        val title = greeting(context, period)
        val subtitle = subtitle(context, period)
        val contentIntent = PendingIntent.getActivity(
            context,
            REQUEST_CODE_OPEN,
            Intent(context, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
                putExtra(MainActivity.EXTRA_DESTINATION, DESTINATION)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )
        val chipIcon = capsuleIcon(context, period)
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_now_brief_sunrise)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(contentIntent)
            .setColor(chipColor(period))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSortKey(SORT_KEY)
            .setShortCriticalText("Now Brief")
            .setRequestPromotedOngoing(true)
        briefIconBitmap(context, period)?.let(builder::setLargeIcon)

        if (SamsungLiveUpdateReparser.isSamsungDevice()) {
            builder.addExtras(
                buildSamsungExtras(
                    context = context,
                    title = title,
                    subtitle = subtitle,
                    chipIcon = chipIcon,
                    chipBackgroundColor = chipColor(period)
                )
            )
        }
        val notification = builder.build()
        return if (SamsungLiveUpdateReparser.isSamsungDevice()) {
            SamsungOneUi7NowBarCompat.markEligible(notification)
        } else {
            notification
        }
    }

    private fun buildSamsungExtras(
        context: Context,
        title: String,
        subtitle: String,
        chipIcon: IconCompat,
        chipBackgroundColor: Int
    ): Bundle {
        val icon = runCatching { chipIcon.toIcon(context) }.getOrNull()
        return Bundle().apply {
            putInt(KEY_STYLE, STYLE_DEFAULT)
            putCharSequence(KEY_PRIMARY_INFO, title)
            putCharSequence(KEY_SECONDARY_INFO, subtitle)
            putCharSequence(KEY_CHIP_EXPANDED_TEXT, "Now Brief")
            putCharSequence(KEY_NOWBAR_PRIMARY_INFO, title)
            putCharSequence(KEY_NOWBAR_SECONDARY_INFO, subtitle)
            putInt(KEY_CHIP_BG_COLOR, chipBackgroundColor)
            putBoolean(KEY_SHOW_SMALL_ICON, true)
            icon?.let {
                putParcelable(KEY_CHIP_ICON, it)
                putParcelable(KEY_NOWBAR_ICON, it)
                putParcelable(KEY_FIRST_ICON, it)
            }
        }
    }

    /**
     * Feature F3 (REA 29/12/2026): the native Brief identity
     * is brief_activity_icon_<period> in Smart Suggestions —
     * a white sunrise glyph on a per-period gradient disc —
     * NOT the Smart Suggestions app icon (yellow bulb) F1/F2
     * wrongly used. Runtime lookup by evidenced resource
     * name, same no-copied-assets rule as the Buds icons;
     * LiveBridge's own sunrise vector is fallback only when
     * the package or resource is absent. One icon on every
     * surface: chipIcon, nowbarIcon, firstIcon, largeIcon.
     */
    private fun capsuleIcon(
        context: Context,
        period: NowBriefPeriod
    ): IconCompat {
        val bitmap = briefIconBitmap(context, period)
        return if (bitmap != null) {
            IconCompat.createWithBitmap(bitmap)
        } else {
            IconCompat.createWithResource(
                context,
                R.drawable.ic_now_brief_sunrise
            )
        }
    }

    private fun briefIconBitmap(
        context: Context,
        period: NowBriefPeriod
    ): Bitmap? {
        val name = when (period) {
            NowBriefPeriod.MORNING -> "brief_activity_icon_morning"
            NowBriefPeriod.DAY -> "brief_activity_icon_afternoon"
            NowBriefPeriod.EVENING,
            NowBriefPeriod.NIGHT -> "brief_activity_icon_evening"
        }
        val drawable = runCatching {
            val other = context.createPackageContext(
                SMART_SUGGESTIONS_PACKAGE,
                Context.CONTEXT_IGNORE_SECURITY
            )
            val id = other.resources.getIdentifier(
                name,
                "drawable",
                SMART_SUGGESTIONS_PACKAGE
            )
            if (id == 0) null else other.getDrawable(id)
        }.getOrNull() ?: return null
        return runCatching { drawableToBitmap(drawable) }.getOrNull()
    }

    private fun drawableToBitmap(drawable: Drawable): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return drawable.bitmap
        }
        val width = drawable.intrinsicWidth.coerceAtLeast(1).coerceAtMost(192)
        val height =
            drawable.intrinsicHeight.coerceAtLeast(1).coerceAtMost(192)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }

    private fun chipColor(period: NowBriefPeriod): Int = when (period) {
        NowBriefPeriod.MORNING -> 0xFF38B6F6.toInt()
        NowBriefPeriod.DAY -> 0xFF3EC6B8.toInt()
        NowBriefPeriod.EVENING -> 0xFFB07FE8.toInt()
        NowBriefPeriod.NIGHT -> 0xFF8B6FE8.toInt()
    }

    private fun isVietnamese(context: Context): Boolean {
        val tag = ConverterPrefs(context).getAppLanguageTag()
            ?.trim()
            ?.lowercase(Locale.ROOT)
            .orEmpty()
        if (tag.isNotBlank() && tag != "system") {
            return tag.startsWith("vi")
        }
        val device = context.resources.configuration.locales.get(0)
        return device?.language?.lowercase(Locale.ROOT)
            ?.startsWith("vi") == true
    }

    private fun greeting(context: Context, period: NowBriefPeriod): String {
        val vi = isVietnamese(context)
        return when (period) {
            NowBriefPeriod.MORNING ->
                if (vi) "Chào buổi sáng" else "Good morning"
            NowBriefPeriod.DAY ->
                if (vi) "Chào buổi trưa" else "Good afternoon"
            NowBriefPeriod.EVENING ->
                if (vi) "Bản tin buổi tối" else "Evening brief"
            NowBriefPeriod.NIGHT ->
                if (vi) "Chúc ngủ ngon" else "Good night"
        }
    }

    private fun subtitle(context: Context, period: NowBriefPeriod): String {
        val vi = isVietnamese(context)
        return when (period) {
            NowBriefPeriod.MORNING ->
                if (vi) {
                    "Điểm nổi bật hôm nay"
                } else {
                    "Get today's highlights"
                }
            NowBriefPeriod.DAY ->
                if (vi) "Cập nhật giữa ngày" else "Midday update"
            NowBriefPeriod.EVENING ->
                if (vi) "Tổng kết ngày của bạn" else "Here's your day recap"
            NowBriefPeriod.NIGHT ->
                if (vi) "Hẹn gặp bạn sáng mai" else "See you tomorrow"
        }
    }

    private fun ensureChannel(context: Context) {
        val manager = context.getSystemService(
            Context.NOTIFICATION_SERVICE
        ) as NotificationManager
        val vi = isVietnamese(context)
        val name = if (vi) "Now Brief" else "Now Brief"
        val description = if (vi) {
            "Bản tin theo buổi trên Now Bar"
        } else {
            "Per-period brief on the Now Bar"
        }
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) {
            existing.description = description
            existing.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            existing.setSound(null, null)
            existing.enableVibration(false)
            manager.createNotificationChannel(existing)
            return
        }
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                name,
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                this.description = description
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
        )
    }

    private fun alarmPendingIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_ALARM,
            Intent(context, NowBriefReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )

    private fun scheduleNextBoundary(context: Context, now: LocalDateTime) {
        val alarmManager = context.getSystemService(
            Context.ALARM_SERVICE
        ) as? AlarmManager ?: return
        val triggerAt = NowBriefPolicy.nextBoundary(now)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        // Inexact on purpose: no exact-alarm permission, a
        // brief a few minutes late is still a brief.
        runCatching {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAt,
                alarmPendingIntent(context)
            )
        }
    }

    private fun cancelAlarm(context: Context) {
        val alarmManager = context.getSystemService(
            Context.ALARM_SERVICE
        ) as? AlarmManager ?: return
        runCatching { alarmManager.cancel(alarmPendingIntent(context)) }
    }
}

/** Wakes at each period boundary to roll the capsule over. */
internal class NowBriefReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        NowBriefCapsule.sync(context)
    }
}
