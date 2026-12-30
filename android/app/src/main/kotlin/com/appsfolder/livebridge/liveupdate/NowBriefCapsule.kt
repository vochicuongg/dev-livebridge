package com.kakao.taxi.liveupdate

import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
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
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.util.Log
import android.widget.RemoteViews
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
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
    private const val KEY_CHIP_BG_COLOR =
        "${ONGOING_PREFIX}chipBgColor"
    private const val KEY_CHIP_ICON = "${ONGOING_PREFIX}chipIcon"
    private const val KEY_CHIP_EXPANDED_TEXT =
        "${ONGOING_PREFIX}chipExpandedText"
    private const val KEY_FIRST_ICON = "${ONGOING_PREFIX}firstIcon"
    private const val KEY_NOWBAR_ICON = "${ONGOING_PREFIX}nowbarIcon"
    private const val KEY_NOWBAR_PRIMARY_INFO =
        "${ONGOING_PREFIX}nowbarPrimaryInfo"
    private const val KEY_SECONDARY_INFO =
        "${ONGOING_PREFIX}secondaryInfo"
    private const val KEY_NOWBAR_SECONDARY_INFO =
        "${ONGOING_PREFIX}nowbarSecondaryInfo"
    private const val KEY_CHRONOMETER_REMOTE_VIEW =
        "${ONGOING_PREFIX}chronometerRemoteView"
    private const val KEY_CHRONOMETER_POSITION =
        "${ONGOING_PREFIX}chronometerRemoteViewPosition"
    private const val KEY_CHRONOMETER_TAG =
        "${ONGOING_PREFIX}chronometerRemoteViewTag"
    private const val KEY_NOWBAR_CHRONOMETER_POSITION =
        "${ONGOING_PREFIX}nowbarChronometerPosition"
    private const val KEY_SUB_SCREEN_NOWBAR_REMOTE_VIEW =
        "${ONGOING_PREFIX}subScreenNowbarRemoteView"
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
    private const val CAPSULE_STYLE_VERSION = 52

    /** Post, refresh or cancel the capsule to match prefs + policy. */
    fun sync(context: Context) = sync(context, transitionStep = false)

    private fun sync(context: Context, transitionStep: Boolean) {
        val appContext = context.applicationContext
        // F88 amendment: a boundary sync starts the
        // stepwise colour crossfade shared by pill and
        // widget (see NowBriefPeriodTransition for the
        // platform limits). Steps re-post the same
        // notification id / redraw widgets with eased
        // colours; text already names the new period.
        // A dismiss/open during the crossfade still
        // consumes via shouldPost below, so a step can
        // never resurrect a consumed pill.
        if (!transitionStep &&
            NowBriefPeriodTransition.beginIfBoundary(
                appContext, LocalDateTime.now()
            )
        ) {
            val handler = Handler(Looper.getMainLooper())
            for (delay in NowBriefPeriodTransition.STEP_DELAYS_MS) {
                handler.postDelayed(
                    { sync(appContext, transitionStep = true) },
                    delay
                )
            }
        }
        // F87: app resume / period boundary also
        // captures a just-published Energy Score and
        // rescans device batteries (both throttled,
        // background threads, widget redrawn on change)
        // so neither waits for the Brief page to open.
        if (!transitionStep) {
            runCatching { NowBriefEnergy.refreshBackground(appContext) }
            runCatching { refreshDevicesForWidget(appContext) }
        }
        // F63: home widgets follow period/highlight too.
        runCatching { NowBriefWidget.updateAll(appContext) }
        if (!transitionStep) {
            // F66: period/app sync is also a legitimate
            // 30-minute weather-check trigger; native
            // throttling + fresh-fix rules live in weather.
            runCatching { NowBriefWeather.refreshPeriodic(appContext) }
        }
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
        Log.i(
            TAG,
            "NowBrief sync period=${NowBriefPolicy.periodAt(now)} " +
                "key=${NowBriefPolicy.periodKey(now)}"
        )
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
     * F16 instant snapshot for the Brief page: phone
     * battery, daily usage and the cached weather, plus
     * the last scanned device list (or the fresh Samsung
     * Battery widget Watch/Fit entry before any scan).
     * No Bluetooth scan and no network here, so the page
     * renders at once; devicesMap() refreshes the device
     * card in parallel. Unavailable sources come back
     * null/empty — honest empty states, never invented.
     */
    @Volatile
    private var cachedDeviceMaps: List<Map<String, Any?>>? = null

    // F87: when the cache above was scanned. Before,
    // it had no timestamp and no expiry: the widget
    // highlight read it on every 30-minute redraw and
    // re-showed the same percent (Watch FE 28%)
    // indefinitely while the process lived, because
    // nothing outside the open Brief page rescanned.
    @Volatile
    private var cachedDeviceMapsAtMs = 0L

    @Volatile
    private var lastWidgetDeviceScanMs = 0L

    /** Widget device evidence older than this is stale. */
    private const val WIDGET_DEVICE_FRESH_MS = 45 * 60_000L

    fun dataMap(
        context: Context,
        includeWellbeing: Boolean = true
    ): Map<String, Any?> {
        val appContext = context.applicationContext
        val battery = phoneBattery(appContext)
        val data = mutableMapOf<String, Any?>(
            "phoneBatteryLevel" to battery?.first,
            "phoneCharging" to (battery?.second ?: false),
            "devices" to (cachedDeviceMaps
                ?: widgetFallbackMaps(appContext, emptySet())),
            "weather" to NowBriefWeather.statusMap(appContext)
        )
        // F54: UsageStats query is the expensive part of
        // the snapshot; entry skips it and the Wellbeing
        // card loads it when it reaches the viewport.
        if (includeWellbeing) {
            data["wellbeing"] = wellbeingMap(appContext)
        }
        return data
    }

    /**
     * F16 device scan, called on a background thread from
     * its own channel so it never blocks the page. Result
     * is cached for the next instant snapshot.
     */
    fun devicesMap(context: Context): List<Map<String, Any?>> {
        val appContext = context.applicationContext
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
                // F20: exact per-model Buds icon route;
                // UNKNOWN stays UNKNOWN, never guessed.
                "budsModel" to device.budsModel?.name,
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
        deviceMaps += widgetFallbackMaps(
            appContext, devices.map { it.kind }.toSet()
        )
        val before = widgetDeviceSignature(cachedDeviceMaps)
        cachedDeviceMaps = deviceMaps
        cachedDeviceMapsAtMs = System.currentTimeMillis()
        // F87: a percent/charging/connect change found
        // by any scan (Brief live tick, widget wake,
        // resume) redraws the widget at once instead
        // of waiting for its 30-minute period. Unchanged
        // scans (15s tick while Brief is open) do not
        // churn RemoteViews.
        if (widgetDeviceSignature(deviceMaps) != before) {
            runCatching {
                NowBriefWidget.updateAll(appContext)
            }
        }
        return deviceMaps
    }

    private fun widgetDeviceSignature(
        maps: List<Map<String, Any?>>?
    ): String = maps.orEmpty().joinToString(";") { map ->
        val levels = listOf(
            "batteryLevel", "budsBatteryLeft",
            "budsBatteryRight", "budsBatteryCase"
        ).mapNotNull { (map[it] as? Number)?.toInt() }
        "${map["name"]}|${levels.minOrNull()}|" +
            "${map["charging"] == true}"
    }

    /**
     * F87: device list the widget highlight may use.
     * A scan younger than [WIDGET_DEVICE_FRESH_MS] is
     * real evidence; older than that the highlight
     * must not keep quoting it, so only the Samsung
     * Battery widget fallback (itself freshness-gated)
     * remains until the rescan below lands.
     */
    fun widgetDevices(
        context: Context
    ): List<Map<String, Any?>> {
        val cached = cachedDeviceMaps
        val age = System.currentTimeMillis() -
            cachedDeviceMapsAtMs
        if (cached != null && age <= WIDGET_DEVICE_FRESH_MS) {
            return cached
        }
        return widgetFallbackMaps(
            context.applicationContext, emptySet()
        )
    }

    /**
     * F87: throttled background rescan for the widget
     * (30-minute widget wake, capsule sync on resume /
     * period boundary). At most once per 10 minutes;
     * devicesMap redraws the widget itself when the
     * percent/charging/connect signature changes, so
     * recovery above 35%, charging and disconnect all
     * re-rank promptly instead of at period end.
     */
    fun refreshDevicesForWidget(context: Context) {
        val appContext = context.applicationContext
        val nowMs = System.currentTimeMillis()
        synchronized(this) {
            if (nowMs - lastWidgetDeviceScanMs < 10 * 60_000L) {
                return
            }
            lastWidgetDeviceScanMs = nowMs
        }
        Thread {
            runCatching { devicesMap(appContext) }
        }.apply {
            isDaemon = true
            name = "now-brief-widget-devices"
            start()
        }
    }

    /** Fresh widget Watch/Fit entries for kinds not scanned. */
    private fun widgetFallbackMaps(
        context: Context,
        presentKinds: Set<ConnectedDeviceKind>
    ): List<Map<String, Any?>> {
        val result = mutableListOf<Map<String, Any?>>()
        for ((kind, genericName) in listOf(
            ConnectedDeviceKind.WATCH to "Galaxy Watch",
            ConnectedDeviceKind.BAND to "Galaxy Fit"
        )) {
            if (kind in presentKinds) continue
            val level = SamsungBatteryWidgetHost.level(
                context, kind
            ) ?: continue
            result.add(
                mapOf<String, Any?>(
                    "name" to genericName,
                    "kind" to kind.name,
                    "budsModel" to null,
                    "batteryLevel" to level,
                    "charging" to SamsungBatteryWidgetHost.charging(
                        context, kind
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
        return result
    }

    private fun phoneBattery(context: Context): Pair<Int, Boolean>? {
        val intent = runCatching {
            context.registerReceiver(
                null,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            )
        }.getOrNull() ?: return null
        return phoneBattery(intent)
    }

    private fun phoneBattery(intent: Intent): Pair<Int, Boolean>? {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0) return null
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL ||
            plugged != 0
        return (level * 100 / scale) to charging
    }

    /**
     * F19 live phone battery for the open Brief page.
     * [intent] is the ACTION_BATTERY_CHANGED broadcast when
     * the caller has one; null reads the sticky intent.
     * POWER_CONNECTED/DISCONNECTED can land before the
     * sticky status flips, so the caller may force the
     * charging flag from the power event itself.
     */
    fun phoneBatteryMap(
        context: Context,
        intent: Intent? = null,
        chargingOverride: Boolean? = null
    ): Map<String, Any?>? {
        val battery = if (intent != null) {
            phoneBattery(intent)
        } else {
            phoneBattery(context.applicationContext)
        } ?: return null
        return mapOf(
            "phoneBatteryLevel" to battery.first,
            "phoneCharging" to (chargingOverride ?: battery.second)
        )
    }

    /**
     * F19 Digital Wellbeing card (native category; the
     * data-usage card had no native counterpart and Cường
     * ordered it out). Real UsageStats only: today's
     * foreground time summed per package since midnight,
     * plus the most-used app. Without Usage Access the
     * map says so honestly and carries no numbers; the
     * card tap opens system settings to grant it.
     */
    fun wellbeingMap(context: Context): Map<String, Any?> {
        val appContext = context.applicationContext
        if (!hasUsageAccess(appContext)) {
            return mapOf("permissionGranted" to false)
        }
        val manager = appContext.getSystemService(
            Context.USAGE_STATS_SERVICE
        ) as? UsageStatsManager
            ?: return mapOf("permissionGranted" to false)
        val now = System.currentTimeMillis()
        val midnight = java.time.LocalDate.now()
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant().toEpochMilli()
        // F69 audit: INTERVAL_DAILY buckets that started
        // yesterday carry yesterday's foreground time in
        // totalTimeInForeground; summing whole buckets
        // (the old route) counted last evening as today's
        // screen time, worst in the early morning. Sum
        // real foreground intervals from UsageEvents
        // instead, clamped to [midnight, now]. The 24h
        // lookback catches an app resumed before midnight
        // and still open; its interval then starts at
        // midnight, and yesterday's closed intervals
        // clamp to zero. Samsung's own bucket boundaries
        // and app exclusions are not in the REA, so none
        // are invented here.
        val byPackage = runCatching {
            foregroundToday(manager, midnight, now)
        }.getOrElse {
            // Events unavailable: fall back to the daily
            // buckets rather than showing nothing.
            val stats = manager.queryUsageStats(
                UsageStatsManager.INTERVAL_DAILY, midnight, now
            ).orEmpty()
            val fallback = mutableMapOf<String, Long>()
            for (stat in stats) {
                if (stat.totalTimeInForeground <= 0L) continue
                if (stat.lastTimeUsed < midnight) continue
                fallback[stat.packageName] =
                    (fallback[stat.packageName] ?: 0L) +
                        stat.totalTimeInForeground
            }
            fallback
        }
        val total = byPackage.values.sum()
        val top = byPackage.maxByOrNull { it.value }
        val topName = top?.let { (pkg, _) ->
            runCatching {
                val pm = appContext.packageManager
                pm.getApplicationLabel(
                    pm.getApplicationInfo(pkg, 0)
                ).toString()
            }.getOrNull() ?: pkg
        }
        return mapOf(
            "permissionGranted" to true,
            "screenTimeMs" to total,
            "topAppName" to topName,
            "topAppMs" to top?.value,
            "topAppShare" to if (total > 0 && top != null) {
                top.value.toDouble() / total.toDouble()
            } else {
                null
            }
        )
    }

    /**
     * F69: today's foreground time per package from
     * UsageEvents. Resumed activity classes are tracked
     * per package so multi-activity apps close their
     * interval only when the last activity pauses/stops,
     * and a STOPPED after PAUSED is a no-op. Intervals
     * clamp to [midnight, now]; still-open intervals
     * close at [now].
     */
    private fun foregroundToday(
        manager: UsageStatsManager,
        midnight: Long,
        now: Long
    ): Map<String, Long> {
        val events = manager.queryEvents(
            midnight - 24L * 60 * 60 * 1000, now
        )
        val totals = mutableMapOf<String, Long>()
        val openSince = mutableMapOf<String, Long>()
        val openClasses =
            mutableMapOf<String, MutableSet<String>>()
        val event = UsageEvents.Event()
        fun close(pkg: String, end: Long) {
            val start = openSince.remove(pkg) ?: return
            val from = maxOf(start, midnight)
            val to = minOf(end, now)
            if (to > from) {
                totals[pkg] = (totals[pkg] ?: 0L) + (to - from)
            }
        }
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val pkg = event.packageName ?: continue
            val cls = event.className ?: pkg
            when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    val classes = openClasses.getOrPut(pkg) {
                        mutableSetOf()
                    }
                    if (classes.isEmpty()) {
                        openSince[pkg] = event.timeStamp
                    }
                    classes.add(cls)
                }
                UsageEvents.Event.ACTIVITY_PAUSED,
                UsageEvents.Event.ACTIVITY_STOPPED -> {
                    val classes = openClasses[pkg] ?: continue
                    classes.remove(cls)
                    if (classes.isEmpty()) {
                        openClasses.remove(pkg)
                        close(pkg, event.timeStamp)
                    }
                }
            }
        }
        for (pkg in openSince.keys.toList()) {
            close(pkg, now)
        }
        return totals.filterValues { it > 0L }
    }

    fun hasUsageAccess(context: Context): Boolean {
        val appContext = context.applicationContext
        val ops = appContext.getSystemService(
            Context.APP_OPS_SERVICE
        ) as? AppOpsManager ?: return false
        val mode = runCatching {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(),
                appContext.packageName
            )
        }.getOrDefault(AppOpsManager.MODE_ERRORED)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun build(context: Context, now: LocalDateTime): Notification {
        val period = NowBriefPolicy.periodAt(now)
        // F42 (Cường's reference image): the pill is ONE
        // line per period — Morning brief / Good
        // Afternoon / Evening brief / Late night recap
        // (vi REA strings) with the period disc; the
        // expanded card reads Now Brief / Get today's
        // highlight. Colour stays system/F4 chip colour:
        // the F5 gradient RemoteView double-rendered on
        // device and is not revived.
        val pillText = pillText(context, period)
        val title = "Now Brief"
        val subtitle = highlightText(context)
        val contentIntent = PendingIntent.getActivity(
            context,
            REQUEST_CODE_OPEN,
            Intent(context, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION
                )
                putExtra(MainActivity.EXTRA_DESTINATION, DESTINATION)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )
        // F88: during the boundary crossfade the disc
        // and chip colour ease from the old period;
        // geometry, text slots and intents are the
        // proven Samsung-default ones, untouched.
        val transition = NowBriefPeriodTransition.frame()
        val transitionBitmap = transition?.let {
            fallbackDiscBitmap(it.from, it.to, it.fraction)
        }
        val chipIcon = if (transitionBitmap != null) {
            CapsuleIcon(
                icon = Icon.createWithBitmap(transitionBitmap),
                bitmap = transitionBitmap
            )
        } else {
            capsuleIcon(context, period)
        }
        val chipBg = if (transition != null) {
            NowBriefPeriodTransition.lerpColor(
                chipColor(transition.from),
                chipColor(transition.to),
                transition.fraction
            )
        } else {
            chipColor(period)
        }
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_now_brief_sunrise)
            .setContentTitle(title)
            .setColor(chipBg)
            // F49: framework text is the expanded-card
            // subtitle. The unexpanded lock pill is kept
            // one-line by the AOD simple layout selected
            // in buildSamsungExtras, not by starving the
            // subtitle slots (F44/F45/F47 device evidence:
            // emptying one slot only made Samsung fall
            // back to another).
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
            // No custom RemoteView: the F5 gradient pill
            // double-rendered on device and stays removed.
        // Feature F8: core-ktx 1.17 NotificationCompat has
        // no setLargeIcon(IconCompat) and IconCompat has no
        // createWithIcon, so IconCompat is gone entirely.
        // The shade-card large icon is a Bitmap decoded
        // from the native drawable itself (untinted,
        // gradient disc intact); setLargeIcon(Bitmap) is
        // the overload this core version provides.
        // F10: large icon is ALWAYS the disc bitmap (native
        // decode, or measured fallback) — never absent, so
        // Samsung cannot fall back to the small-icon glyph
        // squircle at the expanded-card head.
        builder.setLargeIcon(transitionBitmap ?: fallbackDiscBitmap(period))
        val notification = builder.build()
        if (SamsungLiveUpdateReparser.isSamsungDevice()) {
            // Samsung reads the ongoing-activity slots from
            // notification.extras; write them directly after
            // build() with the framework Icon.
            notification.extras.putAll(
                buildSamsungExtras(
                    context = context,
                    pillText = pillText,
                    title = title,
                    subtitle = subtitle,
                    icon = chipIcon.icon,
                    iconBitmap = chipIcon.bitmap,
                    chipBackgroundColor = chipBg
                )
            )
        }
        if (!SamsungLiveUpdateReparser.isSamsungDevice()) {
            return notification
        }
        val eligible =
            SamsungOneUi7NowBarCompat.markEligible(notification)
        // Feature F14 (device evidence 29/12 04:35): the
        // expanded-card head renders the SMALL icon, never
        // firstIcon/largeIcon (SystemUI REA: firstIcon is
        // stored, not bound). showSmallIcon=false made
        // Samsung fall back to the LiveBridge app icon;
        // =true drew the sunrise glyph squircle. The route
        // Buds/Watch prove on this device (Rounds 81-82,
        // LiveUpdateNotifier): swap the small icon after
        // build() through Notification.Builder
        // .recoverBuilder(...).setSmallIcon(Icon) with the
        // disc bitmap, then re-mark eligibility (Round 403:
        // recoverBuilder drops Samsung semFlags). Chip/
        // nowbar extras already carry the same disc, so
        // pill/chip rendering is unchanged.
        // F53 REA (SystemUI pa3q Android 16,
        // OngoingActivityLayoutUtil): the expanded head
        // is a 44dp NotificationRowIconView with 9dp
        // padding, so the small-icon bitmap only ever
        // fills the central 26dp; the ring is Samsung's
        // own badge background. A non-grayscale bitmap
        // forces that background white (tint overwritten
        // to -1), whatever setColor says, and no bitmap
        // geometry can cover the padding ring: the F51
        // enlarged disc (r=0.60) was clipped by the 26dp
        // box into the octagon Cường saw. Buds/Watch
        // look full-size only because their white glyph
        // is grayscale, so the 44dp background itself is
        // tinted with the notification colour; the same
        // branch would colour-filter this gradient disc
        // to a flat #FAFAFA silhouette. So: plain disc
        // at r=0.50, round and unclipped inside Samsung's
        // white squircle — the native treatment for a
        // colour small icon. Full-bleed round with no
        // frame would need a custom expanded RemoteView
        // replacing the proven Samsung head; not done
        // without Cường choosing that trade. Chip/nowbar
        // extras keep the same plain disc, so the proven
        // lock pill and chip render exactly as before.
        val rebuilt = Notification.Builder
            .recoverBuilder(context, eligible)
            .setSmallIcon(
                Icon.createWithBitmap(
                    transitionBitmap ?: fallbackDiscBitmap(period)
                )
            )
            .build()
        val finalNotification =
            SamsungOneUi7NowBarCompat.markEligible(rebuilt)
        // F49 log proof: read the extras back AFTER
        // recoverBuilder + eligibility marking, i.e. the
        // exact bundle Samsung receives. F47's failure
        // (period title + highlight subtitle) could not
        // be diagnosed from builder inputs alone.
        val ex = finalNotification.extras
        Log.i(
            TAG,
            "NowBrief F53 extras primary=" +
                ex.getCharSequence(KEY_PRIMARY_INFO) +
                " secondary=" +
                ex.getCharSequence(KEY_SECONDARY_INFO) +
                " nowbarPrimary=" +
                ex.getString(KEY_NOWBAR_PRIMARY_INFO) +
                " nowbarSecondary=" +
                ex.getString(KEY_NOWBAR_SECONDARY_INFO) +
                " chip=" +
                ex.getCharSequence(KEY_CHIP_EXPANDED_TEXT)
                    ?.toString()?.replace("\n", "\\n") +
                " chronometerPos=" +
                ex.getInt(KEY_CHRONOMETER_POSITION, -1) +
                " nowbarChronometerPos=" +
                ex.getInt(
                    KEY_NOWBAR_CHRONOMETER_POSITION, -1
                ) +
                " chronometerView=" +
                ex.containsKey(KEY_CHRONOMETER_REMOTE_VIEW) +
                " subScreenView=" + ex.containsKey(
                    KEY_SUB_SCREEN_NOWBAR_REMOTE_VIEW
                ) +
                " frameworkTitle=" +
                ex.getCharSequence("android.title") +
                " frameworkText=" +
                ex.getCharSequence("android.text") +
                " smallIconType=" +
                finalNotification.smallIcon?.type
        )
        return finalNotification
    }

    private fun buildSamsungExtras(
        context: Context,
        pillText: String,
        title: String,
        subtitle: String,
        icon: Icon,
        iconBitmap: Bitmap,
        chipBackgroundColor: Int
    ): Bundle {
        // F49 deep REA (SystemUI One UI 7/8 dex + AOD
        // service 8.9.67.3 dex/layouts, 29/12/2026):
        //
        // Why F47 showed period + highlight: AOD's
        // normal-card bind is title =
        // nowbarPrimaryInfo ?: primaryInfo, subtitle =
        // nowbarSecondaryInfo ?: secondaryInfo, and its
        // layout chooser picks the two-line default
        // layout whenever either secondary slot is
        // non-empty. F47 put the highlight in
        // nowbarSecondaryInfo, so the subtitle was
        // guaranteed; emptying it (F44) only fell back
        // to secondaryInfo/framework text. No text slot
        // can express "subtitle only when expanded".
        //
        // The layout chooser has an earlier branch:
        // nowbarChronometerPosition == 2 selects
        // nowbar_ongoing_simple_content before it ever
        // looks at the secondary slots. That layout has
        // ONE TextView (nowbar_main_text_on_normal_card,
        // gravity center_vertical in a center-gravity
        // parent), so the period Title sits vertically
        // centred like other one-title Now Bars.
        //
        // F51/F52 REA (SystemUI One UI 8 + AOD 8.9.67.3
        // dex, 29/12/2026): the two surfaces bind
        // different slots, so both exact states fit one
        // notification. Unexpanded AOD normal content
        // binds nowbarPrimaryInfo (period) in the simple
        // one-line layout above. Expanded content is a
        // separate root: AOD crossfades normal alpha to
        // the expand root, whose view is
        // nowbarExpandRemoteView when present, otherwise
        // SystemUI's own ongoing_normal_view built by
        // OngoingActivityLayoutCreatorImpl.createExpandView
        // from primaryInfo/secondaryInfo. We supply no
        // nowbarExpandRemoteView, so the expanded head is
        // Samsung-default geometry with primaryInfo=
        // "Now Brief" and secondaryInfo=highlight; the
        // F49/F50 chronometerRemoteView redraw is gone.
        // Expanded icon is that layout's
        // NotificationRowIconView bound to the small icon
        // (showSmallIcon=true), hence the enlarged plain
        // disc small-icon swap in build().
        //
        // Standby (folded cover / sublauncher): the same
        // simple layout would hide the subtitle there
        // too, but subScreenNowbarRemoteView is the
        // sub-screen-only slot: sublauncher hides its
        // normal content and shows this view instead
        // (applyCardContent), while the main-screen AOD
        // never reads it. It carries period + highlight,
        // restoring the standby subtitle. chipExpandedText
        // also carries both lines (Buds Round 448 route)
        // for the standby chip surface.
        //
        // nowbar*Info are read by SystemUI with
        // Bundle.getString, so they are written with
        // putString, not putCharSequence.
        val standby = RemoteViews(
            context.packageName,
            R.layout.notification_now_brief_standby
        ).apply {
            setImageViewBitmap(
                R.id.now_brief_standby_icon,
                iconBitmap
            )
            setTextViewText(
                R.id.now_brief_standby_title,
                pillText
            )
            setTextViewText(
                R.id.now_brief_standby_subtitle,
                subtitle
            )
        }
        return Bundle().apply {
            putInt(KEY_STYLE, STYLE_DEFAULT)
            putCharSequence(KEY_PRIMARY_INFO, title)
            putCharSequence(KEY_SECONDARY_INFO, subtitle)
            putCharSequence(
                KEY_CHIP_EXPANDED_TEXT,
                "$pillText\n$subtitle"
            )
            putString(KEY_NOWBAR_PRIMARY_INFO, pillText)
            putString(KEY_NOWBAR_SECONDARY_INFO, subtitle)
            // AOD simple (one-line, centred) layout for
            // the unexpanded pill; see header comment.
            putInt(KEY_NOWBAR_CHRONOMETER_POSITION, 2)
            putParcelable(
                KEY_SUB_SCREEN_NOWBAR_REMOTE_VIEW,
                standby
            )
            putInt(KEY_CHIP_BG_COLOR, chipBackgroundColor)
            // F14 device evidence (29/12 04:35): with
            // showSmallIcon=false Samsung fell back to the
            // LiveBridge app icon at the expanded-card head
            // (firstIcon/largeIcon are not bound there).
            // Keep it true and swap the small icon itself
            // to the disc bitmap after build() (see above),
            // exactly as Buds/Watch do.
            putBoolean(KEY_SHOW_SMALL_ICON, true)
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
        val bitmap: Bitmap
    )

    /** F64: widget reuses the same runtime native-icon
     *  lookup / measured fallback as the capsule. */
    internal fun widgetIconBitmap(
        context: Context,
        period: NowBriefPeriod
    ): Bitmap {
        val transition = NowBriefPeriodTransition.frame()
        if (transition != null) {
            return fallbackDiscBitmap(
                transition.from, transition.to, transition.fraction
            )
        }
        return capsuleIcon(context, period).bitmap
    }

    private fun capsuleIcon(
        context: Context,
        period: NowBriefPeriod
    ): CapsuleIcon {
        // F9 REA (resources.arsc parsed directly): the icon
        // is drawable/brief_activity_icon_<period>, a single
        // 114x114 PNG at default density (morning res/bi1.png,
        // afternoon res/uZz.png, evening res/21N.png in
        // 7.3.31.4) — so "drawable" was never the wrong type.
        // Cường's F8 screenshot still showed the fallback,
        // meaning the installed package/resource could not be
        // read on his Flip5 (absent/disabled package, or a
        // build whose resource names differ). Try every
        // evidenced route and log each attempt so the next
        // device test proves which one hits.
        val names = when (period) {
            NowBriefPeriod.MORNING -> listOf(
                "brief_activity_icon_morning",
                "brief_activity_icon_afternoon",
                "brief_activity_icon_evening",
                "brief_activity_icon_onboarding"
            )
            NowBriefPeriod.MIDDAY,
            NowBriefPeriod.AFTERNOON -> listOf(
                "brief_activity_icon_afternoon",
                "brief_activity_icon_morning",
                "brief_activity_icon_evening",
                "brief_activity_icon_onboarding"
            )
            NowBriefPeriod.EVENING,
            NowBriefPeriod.NIGHT -> listOf(
                "brief_activity_icon_evening",
                "brief_activity_icon_afternoon",
                "brief_activity_icon_morning",
                "brief_activity_icon_onboarding"
            )
        }
        runCatching {
            val info = context.packageManager.getPackageInfo(
                SMART_SUGGESTIONS_PACKAGE, 0
            )
            Log.i(
                TAG,
                "NowBrief icon package present " +
                    "version=${info.versionName} " +
                    "code=${info.longVersionCode} " +
                    "enabled=${info.applicationInfo?.enabled}"
            )
        }.onFailure {
            Log.i(TAG, "NowBrief icon package absent: $it")
        }
        val resourceSets = listOf(
            "packageContext" to runCatching {
                context.createPackageContext(
                    SMART_SUGGESTIONS_PACKAGE,
                    Context.CONTEXT_IGNORE_SECURITY
                ).resources
            }.onFailure {
                Log.i(TAG, "NowBrief icon packageContext failed: $it")
            }.getOrNull(),
            "resourcesForApplication" to runCatching {
                context.packageManager.getResourcesForApplication(
                    SMART_SUGGESTIONS_PACKAGE
                )
            }.onFailure {
                Log.i(
                    TAG,
                    "NowBrief icon resourcesForApplication " +
                        "failed: $it"
                )
            }.getOrNull()
        )
        for ((route, resources) in resourceSets) {
            if (resources == null) continue
            for (name in names) {
                for (type in listOf("drawable", "mipmap")) {
                    val id = resources.getIdentifier(
                        name, type, SMART_SUGGESTIONS_PACKAGE
                    )
                    Log.i(
                        TAG,
                        "NowBrief icon lookup route=$route " +
                            "period=$period $type/$name id=$id"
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
                                ?: fallbackDiscBitmap(period)
                        )
                    }
                }
            }
        }
        // Fallback measured from the native PNG itself
        // (FEATURE-REA.md section K): gradient disc + white
        // dome/bars, drawn by LiveBridge — no Samsung asset
        // in the repo, and no more solid blue squircle.
        Log.i(TAG, "NowBrief icon: native absent, disc fallback")
        val bitmap = fallbackDiscBitmap(period)
        return CapsuleIcon(
            icon = Icon.createWithBitmap(bitmap),
            bitmap = bitmap
        )
    }

    /**
     * Gradient-disc fallback from REA measurements of the
     * native 114x114 icon: vertical gradient stops sampled
     * from the PNG, white dome (x 27..86, top y 24, base
     * y 60), horizon bar (x 19..94, y 54..60), mid bar
     * (x 32..81, y 69..74), short bar (x 48..65, y 83..88),
     * lower bars at reduced white alpha as in the original.
     */
    private fun fallbackDiscBitmap(
        period: NowBriefPeriod
    ): Bitmap = fallbackDiscBitmap(period, period, 1f)

    private fun fallbackDiscBitmap(
        from: NowBriefPeriod,
        to: NowBriefPeriod,
        fraction: Float
    ): Bitmap {
        val size = 228
        val scale = size / 114f
        val bitmap = Bitmap.createBitmap(
            size, size, Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(bitmap)
        fun stopsFor(period: NowBriefPeriod): IntArray = when (period) {
            NowBriefPeriod.MORNING -> intArrayOf(
                0xFF38C7DE.toInt(), 0xFF32B1FC.toInt(),
                0xFF458CFF.toInt()
            )
            NowBriefPeriod.MIDDAY,
            NowBriefPeriod.AFTERNOON -> intArrayOf(
                0xFFEBD175.toInt(), 0xFF7DD0A4.toInt(),
                0xFF2FD4D9.toInt()
            )
            NowBriefPeriod.EVENING,
            NowBriefPeriod.NIGHT -> intArrayOf(
                0xFFF5CC99.toInt(), 0xFFED69DD.toInt(),
                0xFF9554F4.toInt()
            )
        }
        val fromStops = stopsFor(from)
        val toStops = stopsFor(to)
        val stops = IntArray(fromStops.size) { i ->
            NowBriefPeriodTransition.lerpColor(
                fromStops[i], toStops[i], fraction
            )
        }
        val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, size.toFloat(), stops, null,
                Shader.TileMode.CLAMP
            )
        }
        // F53: r = size/2 exactly. Anything larger is
        // clipped by Samsung's 26dp expanded-icon box
        // into flat sides (the F51 octagon).
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, disc)
        val white = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
        }
        // Dome: half-disc centred x=56.5, base y=60, r=29.5.
        canvas.drawArc(
            RectF(
                27f * scale, 30.5f * scale,
                86f * scale, 89.5f * scale
            ),
            180f, 180f, true, white
        )
        fun bar(
            x0: Float, x1: Float, y0: Float, y1: Float,
            alpha: Int
        ) {
            white.alpha = alpha
            val r = (y1 - y0) / 2f * scale
            canvas.drawRoundRect(
                RectF(
                    x0 * scale, y0 * scale,
                    x1 * scale, y1 * scale
                ),
                r, r, white
            )
            white.alpha = 255
        }
        bar(19f, 94f, 54f, 60f, 235)
        bar(32f, 81f, 69f, 74f, 200)
        bar(48f, 65f, 83f, 88f, 200)
        return bitmap
    }

    /** F4 per-period chip colour, restored in F9. */
    private fun chipColor(period: NowBriefPeriod): Int = when (period) {
        NowBriefPeriod.MORNING -> 0xFF38B6F6.toInt()
        NowBriefPeriod.MIDDAY,
        NowBriefPeriod.AFTERNOON -> 0xFF3EC6B8.toInt()
        NowBriefPeriod.EVENING -> 0xFFB07FE8.toInt()
        NowBriefPeriod.NIGHT -> 0xFF8B6FE8.toInt()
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

    /** F42 pill line. English is the reference image
     * verbatim; Vietnamese is the REA greeting strings
     * (greeting_morning_1 / early_afternoon_1 /
     * evening_2 / night_1). Midday shares the afternoon
     * line — the image has four periods, clone has
     * five. Russian is our translation. */
    private fun pillText(
        context: Context,
        period: NowBriefPeriod
    ): String {
        val lang = appLanguage(context)
        return when (period) {
            NowBriefPeriod.MORNING -> when (lang) {
                "vi" -> "Tóm tắt buổi sáng"
                "ru" -> "Утренний брифинг"
                else -> "Morning brief"
            }
            NowBriefPeriod.MIDDAY,
            NowBriefPeriod.AFTERNOON -> when (lang) {
                "vi" -> "Chiều vui vẻ"
                "ru" -> "Добрый день"
                else -> "Good Afternoon"
            }
            NowBriefPeriod.EVENING -> when (lang) {
                "vi" -> "Tóm tắt buổi tối"
                "ru" -> "Вечерний брифинг"
                else -> "Evening brief"
            }
            NowBriefPeriod.NIGHT -> when (lang) {
                "vi" -> "Tổng kết đêm muộn"
                "ru" -> "Итоги поздней ночи"
                else -> "Late night recap"
            }
        }
    }

    /** Expanded-card subtitle: REA greeting_sub_title
     * vi "Tin nổi bật hôm nay", image en "Get today's
     * highlight". */
    private fun highlightText(context: Context): String =
        when (appLanguage(context)) {
            "vi" -> "Tin nổi bật hôm nay"
            "ru" -> "Главное за сегодня"
            else -> "Get today's highlight"
        }

    private fun appLanguage(context: Context): String {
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
        // F39: use an exact boundary alarm only when Android
        // already allows it; never request a new permission.
        // Otherwise keep the inexact idle alarm. Either way
        // sync() computes the period from the real clock when
        // it runs, so a late wake cannot post a stale label.
        runCatching {
            if (alarmManager.canScheduleExactAlarms()) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAt,
                    alarmPendingIntent(context)
                )
            } else {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAt,
                    alarmPendingIntent(context)
                )
            }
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
