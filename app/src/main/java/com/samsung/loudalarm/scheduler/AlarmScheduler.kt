package com.samsung.loudalarm.scheduler

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.samsung.loudalarm.data.AlarmRepository
import com.samsung.loudalarm.model.AlarmItem
import com.samsung.loudalarm.ui.MainActivity
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.max

object AlarmScheduler {

    const val EXTRA_ALARM_ID = "extra_alarm_id"
    const val EXTRA_IS_TEST = "extra_is_test"

    fun computeNextTriggerMillis(
        alarm: AlarmItem,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long {
        val oneShot = alarm.oneShotTriggerAtMillis
        if (oneShot != null && oneShot > nowMillis) {
            return oneShot
        }

        val candidate = Calendar.getInstance(timeZone).apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, alarm.hour)
            set(Calendar.MINUTE, alarm.minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        if (alarm.repeatDays.isEmpty()) {
            if (candidate.timeInMillis <= nowMillis) {
                candidate.add(Calendar.DAY_OF_YEAR, 1)
            }
            return candidate.timeInMillis
        }

        for (dayOffset in 0..7) {
            val check = (candidate.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, dayOffset)
            }
            val dow = check.get(Calendar.DAY_OF_WEEK)
            if (dow in alarm.repeatDays && check.timeInMillis > nowMillis) {
                return check.timeInMillis
            }
        }

        candidate.add(Calendar.DAY_OF_YEAR, 1)
        return candidate.timeInMillis
    }

    fun scheduleAlarm(context: Context, alarm: AlarmItem): Long? {
        if (!alarm.enabled) {
            cancelAlarm(context, alarm.id)
            return null
        }

        val triggerAt = computeNextTriggerMillis(alarm)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val fireIntent = buildFirePendingIntent(context, alarm.id)
        val showIntent = PendingIntent.getActivity(
            context,
            alarm.id,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        try {
            // setAlarmClock wakes Samsung One UI out of Deep Doze and grants FGS exemption
            val info = AlarmManager.AlarmClockInfo(triggerAt, showIntent)
            alarmManager.setAlarmClock(info, fireIntent)
        } catch (_: SecurityException) {
            try {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAt,
                    fireIntent
                )
            } catch (_: SecurityException) {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAt,
                    fireIntent
                )
            }
        }
        return triggerAt
    }

    fun cancelAlarm(context: Context, alarmId: Int) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(buildFirePendingIntent(context, alarmId))
    }

    fun rescheduleAll(context: Context) {
        val repo = AlarmRepository(context)
        repo.getAll().forEach { alarm ->
            if (alarm.enabled) {
                scheduleAlarm(context, alarm)
            } else {
                cancelAlarm(context, alarm.id)
            }
        }
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return alarmManager.canScheduleExactAlarms()
    }

    fun findNextUpcoming(alarms: List<AlarmItem>, nowMillis: Long = System.currentTimeMillis()): Pair<AlarmItem, Long>? {
        return alarms
            .filter { it.enabled }
            .map { it to computeNextTriggerMillis(it, nowMillis) }
            .minByOrNull { it.second }
    }

    fun formatDurationUntil(triggerAtMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
        val diffMillis = max(0L, triggerAtMillis - nowMillis)
        val totalMinutes = (diffMillis + 59_999L) / 60_000L
        if (totalMinutes <= 1L) return "less than 1 min"
        val days = totalMinutes / (24 * 60)
        val hours = (totalMinutes % (24 * 60)) / 60
        val mins = totalMinutes % 60
        return buildString {
            if (days > 0) append("${days}d ")
            if (hours > 0) append("${hours}h ")
            if (mins > 0 || (days == 0L && hours == 0L)) append("${mins}m")
        }.trim()
    }

    private fun buildFirePendingIntent(context: Context, alarmId: Int): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = "com.samsung.loudalarm.ACTION_FIRE_ALARM"
            putExtra(EXTRA_ALARM_ID, alarmId)
        }
        return PendingIntent.getBroadcast(
            context,
            alarmId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
