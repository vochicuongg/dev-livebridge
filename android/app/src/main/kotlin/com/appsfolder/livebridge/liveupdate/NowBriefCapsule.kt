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
import android.graphics.drawable.Icon
import android.util.Log
import android.os.BatteryManager
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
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
    private const val REQUEST_CODE_DISMISS = 41133
    const val EXTRA_PERIOD_KEY = "now_brief_period_key"

    private const val ONGOING_PREFIX = "android.ongoingActivityNoti."
    private const val KEY_STYLE = "${ONGOING_PREFIX}style"
    private const val KEY_PRIMARY_INFO = "${ONGOING_PREFIX}primaryInfo"
    private const val KEY_SECONDARY_INFO = "${ONGOING_PREFIX}secondaryInfo"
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
    private const val TAG = "LiveUpdateListener"
    private const val STYLE_DEFAULT = 1

    /**
     * Feature F7: bump whenever the capsule's rendering
     * changes shape (F5 custom gradient RemoteView -> F6/F7
     * Samsung-drawn pill + native resource icon). Same-id
     * notify() updates in place, but Samsung may cache the
     * old RemoteView across an overlay install; sync()
     * therefore clean-reposts once (cancel + notify, same
     * id 41131) when the stored version differs, so the
     * new pill replaces the old one on first app open/sync
     * with no kill and no swipe needed. Programmatic
     * cancel() never fires deleteIntent, and the consumed
     * key is untouched, so the period is not consumed.
     */
    private const val CAPSULE_STYLE_VERSION = 7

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
            prefs.setNowBriefStyleVersion(CAPSULE_STYLE_VERSION)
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
        if (prefs.getNowBriefStyleVersion() !=
            CAPSULE_STYLE_VERSION
        ) {
            // One clean repost after a style change (e.g.
            // overlay-installing F6/F7 over the F5 gradient
            // pill): cancel drops Samsung's cached RemoteView,
            // notify re-posts under the same id. No dismiss
            // fires, no period is consumed.
            Log.i(
                TAG,
                "NowBrief clean repost: style " +
                    "${prefs.getNowBriefStyleVersion()} -> " +
                    CAPSULE_STYLE_VERSION
            )
            cancel(appContext)
        }
        runCatching {
            NotificationManagerCompat.from(appContext)
                .notify(NOTIFICATION_ID, notification)
        }
        prefs.setNowBriefStyleVersion(CAPSULE_STYLE_VERSION)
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
     * Feature F5b: user swipe-dismissed the capsule.
     * Samsung behaviour: dismissing consumes the period
     * exactly like opening it — no reappearance until the
     * next period; the settings preview still re-arms it
     * (reshow) for testing. Android fires deleteIntent
     * only on user dismissal, never on programmatic
     * cancel() (toggle off, consume on open, repost), so
     * this cannot self-trigger; the posted-key guard in
     * NowBriefPolicy also stops a stale intent from
     * consuming a newer period.
     */
    fun markDismissed(context: Context, dismissedKey: String?) {
        val appContext = context.applicationContext
        val prefs = ConverterPrefs(appContext)
        if (!NowBriefPolicy.shouldConsumeDismiss(
                dismissedKey = dismissedKey,
                postedKey = prefs.getNowBriefPostedKey(),
                consumedKey = prefs.getNowBriefConsumedKey()
            )
        ) {
            return
        }
        prefs.setNowBriefConsumedKey(dismissedKey)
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
        // Feature F5 (FEATURE-REA.md): pill line is the APK
        // greeting string per period (Morning brief / Good
        // Afternoon / Evening brief / Late night recap); the
        // expanded card head is 'Now Brief' + greeting_sub_title
        // ('Tin nổi bật hôm nay'), exactly Cường's reference.
        val pillText = pillText(context, period)
        val subtitle = highlightSubtitle(context)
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
            .setContentTitle("Now Brief")
            .setContentText(subtitle)
            .setContentIntent(contentIntent)
            // Feature F5b: swipe-dismiss consumes this
            // period. The period key rides the intent so a
            // stale dismissal can never consume a newer
            // period (guard in markDismissed).
            .setDeleteIntent(
                PendingIntent.getBroadcast(
                    context,
                    REQUEST_CODE_DISMISS,
                    Intent(
                        context,
                        NowBriefDismissReceiver::class.java
                    ).putExtra(
                        EXTRA_PERIOD_KEY,
                        NowBriefPolicy.periodKey(now)
                    ),
                    PendingIntent.FLAG_UPDATE_CURRENT or
                        PendingIntent.FLAG_IMMUTABLE
                )
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSortKey(SORT_KEY)
            .setShortCriticalText(pillText)
            .setRequestPromotedOngoing(true)
            // Feature F6: Samsung draws pill and shade card
            // itself (system Now Bar colour, Cường 29/12);
            // the F5 custom gradient views double-rendered
            // over the default head on device, so they are
            // gone. No setColor/chipBgColor forcing either.
        // Feature F8: core-ktx 1.17 NotificationCompat has
        // no setLargeIcon(IconCompat) and IconCompat has no
        // createWithIcon, so IconCompat is gone entirely.
        // The shade-card large icon is a Bitmap decoded
        // from the native drawable itself (untinted,
        // gradient disc intact); setLargeIcon(Bitmap) is
        // the overload this core version provides.
        chipIcon.bitmap?.let { builder.setLargeIcon(it) }
        val notification = builder.build()
        if (SamsungLiveUpdateReparser.isSamsungDevice()) {
            // Samsung reads the ongoing-activity slots from
            // notification.extras; write them directly after
            // build() with the framework Icon.
            notification.extras.putAll(
                buildSamsungExtras(
                    pillText = pillText,
                    subtitle = subtitle,
                    icon = chipIcon.icon
                )
            )
        }
        return if (SamsungLiveUpdateReparser.isSamsungDevice()) {
            SamsungOneUi7NowBarCompat.markEligible(notification)
        } else {
            notification
        }
    }

    private fun buildSamsungExtras(
        pillText: String,
        subtitle: String,
        icon: Icon
    ): Bundle {
        return Bundle().apply {
            putInt(KEY_STYLE, STYLE_DEFAULT)
            // Shade/lock card head: 'Now Brief' + highlight
            // subtitle, per the reference image.
            putCharSequence(KEY_PRIMARY_INFO, "Now Brief")
            putCharSequence(KEY_SECONDARY_INFO, subtitle)
            // Standby chip: short text, never truncated.
            putCharSequence(KEY_CHIP_EXPANDED_TEXT, "Now Brief")
            // Lock pill: period greeting + highlight line,
            // drawn by Samsung in system Now Bar colour.
            putCharSequence(KEY_NOWBAR_PRIMARY_INFO, pillText)
            putCharSequence(KEY_NOWBAR_SECONDARY_INFO, subtitle)
            putBoolean(KEY_SHOW_SMALL_ICON, true)
            // F7/F8 icon slot audit: ONE native resource
            // icon (brief_activity_icon_<period> via
            // Icon.createWithResource, no tint) feeds every
            // Samsung slot — chipIcon (standby chip),
            // nowbarIcon (lock pill), firstIcon (shade card
            // head) — and a Bitmap decoded from that same
            // drawable is setLargeIcon (shade card).
            // secondaryInfoIcon stays absent (native has
            // none; F2's small bulb came from it). No
            // setColor/chipBgColor, so nothing tints or
            // masks the gradient disc. The only masked
            // slot is setSmallIcon (status-bar alpha mask,
            // platform convention; own sunrise glyph).
            putParcelable(KEY_CHIP_ICON, icon)
            putParcelable(KEY_NOWBAR_ICON, icon)
            putParcelable(KEY_FIRST_ICON, icon)
        }
    }

    /**
     * Feature F3/F6 (REA 29/12/2026): native Brief identity
     * is brief_activity_icon_<period> in Smart Suggestions —
     * white sunrise glyph on a per-period gradient disc
     * (114x114 PNG in the APK) — NOT the app icon (yellow
     * bulb). F5 device test showed our blue-squircle
     * fallback on the shade card and a black disc on the
     * pill: the lookup silently failed (no <queries>
     * package visibility for Smart Suggestions in the
     * manifest, added in F6) and the bitmap route let
     * slots tint the disc. F6 passes the resource itself
     * via Icon.createWithResource(package, resId) so
     * SystemUI renders the native disc untinted; own
     * sunrise glyph on the system disc is fallback only
     * when package/resource is truly absent. Lookup result
     * is logged (LiveUpdateListener) to prove the route.
     */
    /** Framework icon for Samsung slots + large-icon bitmap. */
    private class CapsuleIcon(
        val icon: Icon,
        val bitmap: Bitmap?
    )

    private fun capsuleIcon(
        context: Context,
        period: NowBriefPeriod
    ): CapsuleIcon {
        val names = when (period) {
            NowBriefPeriod.MORNING -> listOf(
                "brief_activity_icon_morning",
                "brief_activity_icon_afternoon",
                "brief_activity_icon_evening"
            )
            NowBriefPeriod.DAY -> listOf(
                "brief_activity_icon_afternoon",
                "brief_activity_icon_morning",
                "brief_activity_icon_evening"
            )
            NowBriefPeriod.EVENING,
            NowBriefPeriod.NIGHT -> listOf(
                "brief_activity_icon_evening",
                "brief_activity_icon_afternoon",
                "brief_activity_icon_morning"
            )
        }
        val resources = runCatching {
            context.createPackageContext(
                SMART_SUGGESTIONS_PACKAGE,
                Context.CONTEXT_IGNORE_SECURITY
            ).resources
        }.onFailure {
            Log.i(TAG, "NowBrief icon: package context failed: $it")
        }.getOrNull()
        if (resources != null) {
            for (name in names) {
                val id = resources.getIdentifier(
                    name, "drawable", SMART_SUGGESTIONS_PACKAGE
                )
                Log.i(
                    TAG,
                    "NowBrief icon lookup period=$period " +
                        "$name id=$id slots=chip/nowbar/" +
                        "first/large"
                )
                if (id != 0) {
                    return CapsuleIcon(
                        icon = Icon.createWithResource(
                            SMART_SUGGESTIONS_PACKAGE, id
                        ),
                        bitmap = runCatching {
                            drawableToBitmap(
                                resources.getDrawable(id, null)
                            )
                        }.getOrNull()
                    )
                }
            }
        }
        Log.i(TAG, "NowBrief icon: native absent, glyph fallback")
        return CapsuleIcon(
            icon = Icon.createWithResource(
                context.packageName,
                R.drawable.ic_now_brief_sunrise
            ),
            bitmap = runCatching {
                drawableToBitmap(
                    context.getDrawable(
                        R.drawable.ic_now_brief_sunrise
                    )
                )
            }.getOrNull()
        )
    }

    /**
     * Untinted bitmap of [drawable] for setLargeIcon: the
     * native PNG's own bitmap when it is one, otherwise a
     * straight render at intrinsic size (fallback glyph).
     */
    private fun drawableToBitmap(drawable: Drawable?): Bitmap? {
        if (drawable == null) return null
        if (drawable is BitmapDrawable) {
            drawable.bitmap?.let { return it }
        }
        val width = drawable.intrinsicWidth.coerceAtLeast(1)
        val height = drawable.intrinsicHeight.coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(
            width, height, Bitmap.Config.ARGB_8888
        )
        drawable.setBounds(0, 0, width, height)
        drawable.draw(Canvas(bitmap))
        return bitmap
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

    /**
     * APK greeting strings verbatim (FEATURE-REA.md):
     * greeting_morning_1, greeting_early_afternoon_1,
     * greeting_evening_2, greeting_night_1.
     */
    private fun pillText(
        context: Context,
        period: NowBriefPeriod
    ): String {
        val vi = isVietnamese(context)
        val ru = isRussian(context)
        return when (period) {
            NowBriefPeriod.MORNING -> when {
                vi -> "Tóm tắt buổi sáng"
                ru -> "Утренняя сводка"
                else -> "Morning brief"
            }
            NowBriefPeriod.DAY -> when {
                vi -> "Chiều vui vẻ"
                ru -> "Добрый день"
                else -> "Good Afternoon"
            }
            NowBriefPeriod.EVENING -> when {
                vi -> "Tóm tắt buổi tối"
                ru -> "Вечерняя сводка"
                else -> "Evening brief"
            }
            NowBriefPeriod.NIGHT -> when {
                vi -> "Tổng kết đêm muộn"
                ru -> "Ночной итог"
                else -> "Late night recap"
            }
        }
    }

    /** APK greeting_sub_title verbatim. */
    private fun highlightSubtitle(context: Context): String = when {
        isVietnamese(context) -> "Tin nổi bật hôm nay"
        isRussian(context) -> "Главное на сегодня"
        else -> "Get today's highlight"
    }

    private fun isRussian(context: Context): Boolean {
        val tag = ConverterPrefs(context).getAppLanguageTag()
            ?.trim()
            ?.lowercase(Locale.ROOT)
            .orEmpty()
        if (tag.isNotBlank() && tag != "system") {
            return tag.startsWith("ru")
        }
        val device = context.resources.configuration.locales.get(0)
        return device?.language?.lowercase(Locale.ROOT)
            ?.startsWith("ru") == true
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

/** Feature F5b: user dismissed the capsule; consume period. */
internal class NowBriefDismissReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        NowBriefCapsule.markDismissed(
            context,
            intent?.getStringExtra(NowBriefCapsule.EXTRA_PERIOD_KEY)
        )
    }
}
