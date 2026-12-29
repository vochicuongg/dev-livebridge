package com.kakao.taxi.liveupdate

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.health.connect.AggregateRecordsRequest
import android.health.connect.HealthConnectManager
import android.health.connect.HealthPermissions
import android.health.connect.ReadRecordsRequestUsingFilters
import android.health.connect.TimeInstantRangeFilter
import android.health.connect.datatypes.ActiveCaloriesBurnedRecord
import android.health.connect.datatypes.AggregationType
import android.health.connect.datatypes.HydrationRecord
import android.health.connect.datatypes.SleepSessionRecord
import android.health.connect.datatypes.StepsRecord
import android.health.connect.datatypes.units.Energy
import android.health.connect.datatypes.units.Volume
import android.os.Bundle
import android.os.OutcomeReceiver
import android.util.Log
import android.widget.TextView
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

/**
 * F79 Health & Wellness insights.
 *
 * REA boundary: Energy Score already comes from the
 * Samsung Health Data SDK in NowBriefEnergy. Sleep,
 * steps, active calories and hydration are read from
 * Android Health Connect (framework API, minSdk 35);
 * Samsung Health data appears here only when the user
 * has enabled Samsung Health -> Health Connect sync.
 * No Samsung Health provider/widget/notification is
 * scraped. Medication schedules and stress have no
 * legitimate local source in either SDK surface used
 * here, so no such line is invented.
 */
object NowBriefHealth {
    private const val TAG = "LiveUpdateListener"

    val PERMISSIONS = listOf(
        HealthPermissions.READ_SLEEP,
        HealthPermissions.READ_STEPS,
        HealthPermissions.READ_ACTIVE_CALORIES_BURNED,
        HealthPermissions.READ_HYDRATION
    )

    private val directExecutor = Executor { it.run() }

    fun statusMap(context: Context): Map<String, Any?> {
        val granted = PERMISSIONS.filter {
            context.checkSelfPermission(it) ==
                PackageManager.PERMISSION_GRANTED
        }
        val manager = manager(context)
        if (manager == null) {
            return mapOf(
                "state" to "unavailable",
                "granted" to granted
            )
        }
        if (granted.isEmpty()) {
            return mapOf(
                "state" to "permission_needed",
                "granted" to granted
            )
        }
        return try {
            read(context, manager, granted)
        } catch (t: Throwable) {
            Log.w(TAG, "NowBrief health read failed", t)
            mapOf(
                "state" to "error",
                "granted" to granted
            )
        }
    }

    fun openPermissions(context: Context): Boolean = try {
        val intent = Intent(
            HealthConnectManager
                .ACTION_MANAGE_HEALTH_PERMISSIONS
        ).putExtra(Intent.EXTRA_PACKAGE_NAME, context.packageName)
        if (context !is Activity) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    } catch (t: Throwable) {
        Log.w(TAG, "NowBrief health permissions open failed", t)
        false
    }

    private fun manager(context: Context): HealthConnectManager? =
        try {
            context.getSystemService(HealthConnectManager::class.java)
        } catch (_: Throwable) {
            null
        }

    private fun <T, E : Throwable> await(
        block: (OutcomeReceiver<T, E>) -> Unit
    ): T? {
        val latch = CountDownLatch(1)
        var value: T? = null
        var failure: Throwable? = null
        block(object : OutcomeReceiver<T, E> {
            override fun onResult(result: T) {
                value = result
                latch.countDown()
            }

            override fun onError(error: E) {
                failure = error
                latch.countDown()
            }
        })
        if (!latch.await(8, TimeUnit.SECONDS)) {
            throw IllegalStateException("health connect timeout")
        }
        failure?.let { throw it }
        return value
    }

    private fun range(start: Instant, end: Instant) =
        TimeInstantRangeFilter.Builder()
            .setStartTime(start)
            .setEndTime(end)
            .build()

    private fun <T> aggregate(
        manager: HealthConnectManager,
        type: AggregationType<T>,
        start: Instant,
        end: Instant
    ): T? {
        val request = AggregateRecordsRequest.Builder<T>(
            range(start, end)
        ).addAggregationType(type).build()
        val response = await { receiver ->
            manager.aggregate(request, directExecutor, receiver)
        }
        return response?.get(type)
    }

    private fun read(
        context: Context,
        manager: HealthConnectManager,
        granted: List<String>
    ): Map<String, Any?> {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val dayStart = today.atStartOfDay(zone).toInstant()
        val now = Instant.now()
        val out = mutableMapOf<String, Any?>(
            "state" to "ok",
            "granted" to granted,
            "fetchedAt" to System.currentTimeMillis()
        )

        if (HealthPermissions.READ_STEPS in granted) {
            out["stepsToday"] = aggregate(
                manager, StepsRecord.STEPS_COUNT_TOTAL, dayStart, now
            )
            val weekStart = today.minusDays(7)
                .atStartOfDay(zone).toInstant()
            val weekSteps = aggregate(
                manager, StepsRecord.STEPS_COUNT_TOTAL,
                weekStart, dayStart
            )
            out["stepsPrev7Total"] = weekSteps
        }
        if (HealthPermissions.READ_ACTIVE_CALORIES_BURNED in granted) {
            val energy: Energy? = aggregate(
                manager,
                ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL,
                dayStart,
                now
            )
            out["activeCalories"] = energy?.inCalories
        }
        if (HealthPermissions.READ_HYDRATION in granted) {
            val volume: Volume? = aggregate(
                manager, HydrationRecord.VOLUME_TOTAL, dayStart, now
            )
            out["hydrationLiters"] = volume?.inLiters
        }
        if (HealthPermissions.READ_SLEEP in granted) {
            // Last eight nights: latest completed session
            // plus bedtime regularity. Sessions still in
            // progress (end in the future) are ignored.
            val start = today.minusDays(8)
                .atStartOfDay(zone).toInstant()
            val request = ReadRecordsRequestUsingFilters
                .Builder(SleepSessionRecord::class.java)
                .setTimeRangeFilter(range(start, now))
                .setAscending(false)
                .setPageSize(20)
                .build()
            val response = await { receiver ->
                manager.readRecords(request, directExecutor, receiver)
            }
            val sessions = response?.records.orEmpty()
                .filter { !it.endTime.isAfter(now) }
                .sortedByDescending { it.endTime }
            val latest = sessions.firstOrNull()
            if (latest != null) {
                fun stageMinutes(vararg types: Int): Long =
                    latest.stages.filter { it.type in types }
                        .sumOf {
                            java.time.Duration.between(
                                it.startTime, it.endTime
                            ).toMinutes()
                        }
                val awake = stageMinutes(
                    SleepSessionRecord.StageType.STAGE_TYPE_AWAKE,
                    SleepSessionRecord.StageType
                        .STAGE_TYPE_AWAKE_IN_BED,
                    SleepSessionRecord.StageType
                        .STAGE_TYPE_AWAKE_OUT_OF_BED
                )
                val total = java.time.Duration.between(
                    latest.startTime, latest.endTime
                ).toMinutes()
                out["sleepMinutes"] = (total - awake).coerceAtLeast(0)
                out["sleepDeepMinutes"] = stageMinutes(
                    SleepSessionRecord.StageType
                        .STAGE_TYPE_SLEEPING_DEEP
                )
                out["sleepStartMs"] = latest.startTime.toEpochMilli()
                out["sleepEndMs"] = latest.endTime.toEpochMilli()
                // Bedtime minutes from 18:00, so 23:30 and
                // 00:30 compare on one axis.
                fun bedtimeAxis(instant: Instant): Long {
                    val local = instant.atZone(zone)
                    var minutes = local.hour * 60L + local.minute
                    if (minutes < 12 * 60) minutes += 24 * 60
                    return minutes
                }
                val bedtimes = sessions.drop(1).take(7)
                    .map { bedtimeAxis(it.startTime) }.sorted()
                if (bedtimes.size >= 3) {
                    out["sleepBedtimeMedianAxis"] =
                        bedtimes[bedtimes.size / 2]
                    out["sleepBedtimeAxis"] =
                        bedtimeAxis(latest.startTime)
                }
            }
        }

        val hasData = listOf(
            "stepsToday", "activeCalories", "hydrationLiters",
            "sleepMinutes"
        ).any { out[it] != null }
        if (!hasData) out["state"] = "no_data"
        return out
    }
}

/** Health Connect privacy-policy rationale target. */
class HealthPermissionsRationaleActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val vi = Locale.getDefault().language == "vi"
        val text = TextView(this).apply {
            text = if (vi) {
                "Now Brief chỉ đọc giấc ngủ, bước chân, " +
                    "calo vận động và lượng nước từ Health " +
                    "Connect để tạo các dòng tóm tắt sức " +
                    "khỏe ngay trên máy. Dữ liệu không rời " +
                    "khỏi thiết bị và bạn có thể thu hồi " +
                    "quyền bất cứ lúc nào trong Health Connect."
            } else {
                "Now Brief reads only sleep, steps, active " +
                    "calories and hydration from Health " +
                    "Connect to build on-device health " +
                    "summaries. The data does not leave " +
                    "this device and access can be revoked " +
                    "any time in Health Connect."
            }
            textSize = 16f
            setPadding(48, 48, 48, 48)
        }
        setContentView(text)
    }
}
