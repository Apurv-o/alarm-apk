package com.samsung.loudalarm.scheduler

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.samsung.loudalarm.data.AlarmRepository
import com.samsung.loudalarm.service.AlarmRingService

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val alarmId = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, -1)
        if (alarmId == -1) return

        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val cpuWakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "ThunderWake:ReceiverWakeLock"
        ).apply {
            acquire(15_000L)
        }

        try {
            val repo = AlarmRepository(context)
            val alarm = repo.getById(alarmId)
            if (alarm != null) {
                if (alarm.repeatDays.isEmpty()) {
                    // One-shot or snoozed alarm: mark disabled once triggered
                    repo.upsert(
                        alarm.copy(
                            enabled = false,
                            oneShotTriggerAtMillis = null
                        )
                    )
                } else {
                    // Repeating alarm: immediately schedule the next occurrence
                    val cleanRepeat = alarm.copy(
                        oneShotTriggerAtMillis = null,
                        snoozesUsed = 0
                    )
                    repo.upsert(cleanRepeat)
                    AlarmScheduler.scheduleAlarm(context, cleanRepeat)
                }
            }

            val serviceIntent = Intent(context, AlarmRingService::class.java).apply {
                action = AlarmRingService.ACTION_START_ALARM
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                putExtra(AlarmScheduler.EXTRA_IS_TEST, false)
            }
            ContextCompat.startForegroundService(context, serviceIntent)
        } finally {
            if (cpuWakeLock.isHeld) {
                cpuWakeLock.release()
            }
        }
    }
}
