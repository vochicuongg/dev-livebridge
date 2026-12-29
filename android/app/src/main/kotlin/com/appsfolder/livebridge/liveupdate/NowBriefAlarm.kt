package com.kakao.taxi.liveupdate

import android.app.AlarmManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.AlarmClock
import java.util.Calendar

/**
 * F60 morning-alarm card, Samsung Clock only.
 *
 * REA (FEATURE-REA sec. AG): Smart Suggestions has a
 * native TomorrowAlarm / MorningAlarmTurnOff /
 * SleepScheduleAlarm card family, but its alarm data
 * arrives through Samsung's Moneta/PDE pipeline, which
 * a third-party app cannot read. Samsung Clock's own
 * alarm provider is gated by its READ_ALARM custom
 * permission; LiveBridge does not query it.
 *
 * The legitimate public route is Android's
 * [AlarmManager.getNextAlarmClock]: the system reports
 * the next alarm-clock trigger and the PendingIntent
 * that shows it. The card only uses that trigger when
 * the PendingIntent creator package is Samsung Clock
 * ([SAMSUNG_CLOCK_PACKAGE]); another app's alarm is
 * never presented as Samsung Clock data. The public
 * API exposes only the next alarm, not Samsung Clock's
 * full list, so no total alarm count is claimed.
 *
 * Known caveat: Samsung Routines/Sleep Mode can inject
 * a next-alarm entry under the Samsung Clock package.
 * The morning window below (before noon) keeps night
 * routine triggers off this card, but a morning routine
 * trigger cannot be distinguished from a real alarm
 * through the public API.
 */
internal object NowBriefAlarm {
    const val SAMSUNG_CLOCK_PACKAGE =
        "com.sec.android.app.clockpackage"

    fun statusMap(context: Context): Map<String, Any> {
        val installed = isSamsungClockInstalled(context)
        val manager = context.getSystemService(
            Context.ALARM_SERVICE
        ) as? AlarmManager
        val next = manager?.nextAlarmClock
        if (next == null) {
            return mapOf(
                "state" to if (installed) {
                    "no_alarm"
                } else {
                    "clock_missing"
                },
                "samsungClockInstalled" to installed
            )
        }
        val creator = next.showIntent?.creatorPackage ?: ""
        if (creator != SAMSUNG_CLOCK_PACKAGE) {
            return mapOf(
                "state" to "next_alarm_other_app",
                "samsungClockInstalled" to installed
            )
        }
        val triggerAt = next.triggerTime
        val calendar = Calendar.getInstance().apply {
            timeInMillis = triggerAt
        }
        val morning =
            calendar.get(Calendar.HOUR_OF_DAY) < 12
        return mapOf(
            "state" to if (morning) {
                "morning_alarm"
            } else {
                "next_alarm_not_morning"
            },
            "samsungClockInstalled" to installed,
            "triggerAt" to triggerAt,
            // Only the next alarm is knowable through the
            // public API; this is a known-next count, not
            // Samsung Clock's total alarm count.
            "knownNextCount" to 1
        )
    }

    /**
     * Open Samsung Clock directly on its Alarm tab.
     *
     * REA (Smart Suggestions 7.3.31.4, classes15.dex;
     * F65 bytecode re-check): every native alarm route
     * (TomorrowMorningAlarmDocumentBuilder,
     * AlarmSuggestionAction, SleepScheduleAlarm and the
     * full-view change-alarm button) builds ACTION_MAIN +
     * CATEGORY_LAUNCHER with an explicit
     * com.sec.android.app.clockpackage.ClockPackage
     * component, flags NEW_TASK|CLEAR_TASK,
     * putExtra("clockpackage.select.tab", 0) and
     * putExtra("fromBriefWidget", true). The const/4
     * value is 0, not 1: F62 sent 1 and Cường's Flip5
     * opened World Clock, confirming tab 1 is World
     * Clock and tab 0 is Alarm.
     *
     * Fallbacks stay honest and ordered: standard
     * SHOW_ALARMS pinned to Samsung Clock, the system
     * show intent for the actual next Samsung alarm,
     * then the Clock launcher. False means Samsung
     * Clock could not be opened at all.
     */
    fun openSamsungClock(context: Context): Boolean {
        val alarmTab = Intent(Intent.ACTION_MAIN)
            .setComponent(
                ComponentName(
                    SAMSUNG_CLOCK_PACKAGE,
                    "$SAMSUNG_CLOCK_PACKAGE.ClockPackage"
                )
            )
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .putExtra("clockpackage.select.tab", 0)
            .putExtra("fromBriefWidget", true)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TASK
            )
        if (runCatching {
                context.startActivity(alarmTab)
                true
            }.getOrDefault(false)
        ) {
            return true
        }
        val showAlarms = Intent(AlarmClock.ACTION_SHOW_ALARMS)
            .setPackage(SAMSUNG_CLOCK_PACKAGE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching {
                context.startActivity(showAlarms)
                true
            }.getOrDefault(false)
        ) {
            return true
        }
        val manager = context.getSystemService(
            Context.ALARM_SERVICE
        ) as? AlarmManager
        val next = manager?.nextAlarmClock
        if (next?.showIntent?.creatorPackage ==
            SAMSUNG_CLOCK_PACKAGE
        ) {
            val sent = runCatching {
                next.showIntent.send()
                true
            }.getOrDefault(false)
            if (sent) return true
        }
        val launch = context.packageManager
            .getLaunchIntentForPackage(SAMSUNG_CLOCK_PACKAGE)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: return false
        return runCatching {
            context.startActivity(launch)
            true
        }.getOrDefault(false)
    }

    private fun isSamsungClockInstalled(
        context: Context
    ): Boolean = try {
        context.packageManager.getPackageInfo(
            SAMSUNG_CLOCK_PACKAGE,
            0
        )
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }
}
