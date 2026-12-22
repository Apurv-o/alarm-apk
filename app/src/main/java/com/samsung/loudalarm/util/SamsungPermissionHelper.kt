package com.samsung.loudalarm.util

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.samsung.loudalarm.scheduler.AlarmScheduler

data class SamsungReadiness(
    val notificationsGranted: Boolean,
    val exactAlarmGranted: Boolean,
    val fullScreenGranted: Boolean,
    val batteryUnrestricted: Boolean,
    val dndPolicyGranted: Boolean
) {
    val passedCount: Int
        get() = listOf(
            notificationsGranted,
            exactAlarmGranted,
            fullScreenGranted,
            batteryUnrestricted,
            dndPolicyGranted
        ).count { it }

    val allReady: Boolean
        get() = passedCount == 5
}

object SamsungPermissionHelper {

    fun checkReadiness(context: Context): SamsungReadiness {
        val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val exactOk = AlarmScheduler.canScheduleExactAlarms(context)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val fullScreenOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            nm.canUseFullScreenIntent()
        } else {
            true
        }

        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val batteryOk = pm.isIgnoringBatteryOptimizations(context.packageName)

        val dndOk = nm.isNotificationPolicyAccessGranted

        return SamsungReadiness(
            notificationsGranted = notifOk,
            exactAlarmGranted = exactOk,
            fullScreenGranted = fullScreenOk,
            batteryUnrestricted = batteryOk,
            dndPolicyGranted = dndOk
        )
    }

    fun exactAlarmSettingsIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:${context.packageName}")
            }
        } else {
            appInfoIntent(context)
        }
    }

    fun fullScreenIntentSettings(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                data = Uri.parse("package:${context.packageName}")
            }
        } else {
            appInfoIntent(context)
        }
    }

    fun ignoreBatteryOptimizationIntent(context: Context): Intent {
        return Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
    }

    fun dndPolicySettingsIntent(): Intent {
        return Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
    }

    fun appInfoIntent(context: Context): Intent {
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
    }
}
