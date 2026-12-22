package com.samsung.loudalarm.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import com.samsung.loudalarm.R
import com.samsung.loudalarm.audio.AlarmAudioEngine
import com.samsung.loudalarm.data.AlarmRepository
import com.samsung.loudalarm.model.AlarmItem
import com.samsung.loudalarm.scheduler.AlarmScheduler
import com.samsung.loudalarm.ui.AlarmRingActivity

class AlarmRingService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var audioEngine: AlarmAudioEngine
    private var wakeLock: PowerManager.WakeLock? = null
    private var vibrator: Vibrator? = null
    private var cameraManager: CameraManager? = null
    private var rearFlashCameraId: String? = null
    private var torchIsOn = false
    private var strobeActive = false
    private var currentAlarm: AlarmItem? = null
    private var isTestRun = false

    private val strobeRunnable = object : Runnable {
        override fun run() {
            if (!strobeActive) return
            val camId = rearFlashCameraId ?: return
            torchIsOn = !torchIsOn
            runCatching { cameraManager?.setTorchMode(camId, torchIsOn) }
            val nextDelay = if (torchIsOn) 110L else 90L
            handler.postDelayed(this, nextDelay)
        }
    }

    override fun onCreate() {
        super.onCreate()
        audioEngine = AlarmAudioEngine(this)
        cameraManager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        rearFlashCameraId = findRearFlashCameraId()
        vibrator = resolveVibrator()
        createAlarmChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        when (intent.action) {
            ACTION_STOP_ALARM -> {
                stopAllAndFinish()
                return START_NOT_STICKY
            }
            ACTION_SNOOZE_ALARM -> {
                handleSnooze()
                return START_NOT_STICKY
            }
            ACTION_RELAUNCH_UI -> {
                if (isRinging) {
                    launchRingActivity()
                } else {
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            ACTION_START_ALARM -> {
                // Proceed to start alarm below
            }
            else -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val alarmId = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, -1)
        isTestRun = intent.getBooleanExtra(AlarmScheduler.EXTRA_IS_TEST, false)

        val repo = AlarmRepository(this)
        val alarm = repo.getById(alarmId) ?: AlarmItem(
            id = if (alarmId > 0) alarmId else 9999,
            hour = 7,
            minute = 0,
            label = if (isTestRun) "Test Loud Alarm Blast" else "Wake Up Now!"
        )
        currentAlarm = alarm
        activeAlarmId = alarm.id
        activeIsTest = isTestRun
        isRinging = true

        acquireCpuWakeLock()
        startForegroundNotification(alarm)

        audioEngine.startAlarm(alarm)
        if (alarm.vibrate) {
            startMaxVibration()
        }
        if (alarm.flashlightStrobe) {
            startFlashStrobe()
        }

        launchRingActivity()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        cleanupHardware()
        isRinging = false
        activeAlarmId = -1
        activeIsTest = false
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundNotification(alarm: AlarmItem) {
        val fullScreenIntent = Intent(this, AlarmRingActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarm.id)
            putExtra(AlarmScheduler.EXTRA_IS_TEST, isTestRun)
        }
        val fullScreenPendingIntent = PendingIntent.getActivity(
            this,
            alarm.id + 10_000,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (isTestRun) "TEST BLAST: ${alarm.label}" else alarm.label
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(title)
            .setContentText("Tap to complete wake-up challenge")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(fullScreenPendingIntent)
            .setFullScreenIntent(fullScreenPendingIntent, true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun launchRingActivity() {
        val alarm = currentAlarm ?: return
        val uiIntent = Intent(this, AlarmRingActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarm.id)
            putExtra(AlarmScheduler.EXTRA_IS_TEST, isTestRun)
        }
        runCatching { startActivity(uiIntent) }
    }

    private fun handleSnooze() {
        val alarm = currentAlarm
        if (alarm != null && alarm.snoozePolicy.allowSnooze && alarm.snoozesUsed < alarm.snoozePolicy.maxSnoozes) {
            val snoozeAt = System.currentTimeMillis() + alarm.snoozePolicy.snoozeMinutes * 60_000L
            val snoozedAlarm = alarm.copy(
                enabled = true,
                oneShotTriggerAtMillis = snoozeAt,
                snoozesUsed = alarm.snoozesUsed + 1
            )
            AlarmRepository(this).upsert(snoozedAlarm)
            AlarmScheduler.scheduleAlarm(this, snoozedAlarm)
        }
        stopAllAndFinish()
    }

    private fun stopAllAndFinish() {
        cleanupHardware()
        isRinging = false
        activeAlarmId = -1
        activeIsTest = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun cleanupHardware() {
        strobeActive = false
        handler.removeCallbacks(strobeRunnable)
        rearFlashCameraId?.let { id ->
            runCatching { cameraManager?.setTorchMode(id, false) }
        }
        torchIsOn = false

        runCatching { vibrator?.cancel() }
        runCatching { audioEngine.stop() }
        wakeLock?.let { wl ->
            if (wl.isHeld) {
                runCatching { wl.release() }
            }
        }
        wakeLock = null
    }

    private fun acquireCpuWakeLock() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (wakeLock?.isHeld == true) return
        wakeLock = pm.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "ThunderWake:AlarmServiceWakeLock"
        ).apply {
            acquire(15 * 60_000L)
        }
    }

    private fun startMaxVibration() {
        val vib = vibrator ?: return
        val timings = longArrayOf(0, 500, 120, 500, 120, 800, 180)
        val amplitudes = intArrayOf(0, 255, 0, 255, 0, 255, 0)
        val effect = VibrationEffect.createWaveform(timings, amplitudes, 0)

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val attrs = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_ALARM)
                    .build()
                vib.vibrate(effect, attrs)
            } else {
                @Suppress("DEPRECATION")
                val audioAttrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                @Suppress("DEPRECATION")
                vib.vibrate(effect, audioAttrs)
            }
        }
    }

    private fun startFlashStrobe() {
        if (rearFlashCameraId == null) return
        strobeActive = true
        handler.post(strobeRunnable)
    }

    private fun findRearFlashCameraId(): String? {
        val cm = cameraManager ?: return null
        return runCatching {
            cm.cameraIdList.firstOrNull { id ->
                val chars = cm.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val isBack = chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                hasFlash && isBack
            } ?: cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrNull()
    }

    private fun resolveVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vm.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
    }

    private fun createAlarmChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.channel_alarm_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = getString(R.string.channel_alarm_desc)
            setBypassDnd(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(null, null)
            enableVibration(false)
        }
        nm.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "thunderwake_loud_alarm_channel"
        const val NOTIFICATION_ID = 1001

        const val ACTION_START_ALARM = "com.samsung.loudalarm.START_ALARM"
        const val ACTION_STOP_ALARM = "com.samsung.loudalarm.STOP_ALARM"
        const val ACTION_SNOOZE_ALARM = "com.samsung.loudalarm.SNOOZE_ALARM"
        const val ACTION_RELAUNCH_UI = "com.samsung.loudalarm.RELAUNCH_UI"

        @Volatile
        var isRinging: Boolean = false
            private set

        @Volatile
        var activeAlarmId: Int = -1
            private set

        @Volatile
        var activeIsTest: Boolean = false
            private set

        fun stopAlarm(context: Context) {
            if (!isRinging) return
            val intent = Intent(context, AlarmRingService::class.java).apply {
                action = ACTION_STOP_ALARM
            }
            runCatching { context.startService(intent) }
        }

        fun snoozeAlarm(context: Context) {
            if (!isRinging) return
            val intent = Intent(context, AlarmRingService::class.java).apply {
                action = ACTION_SNOOZE_ALARM
            }
            runCatching { context.startService(intent) }
        }

        fun relaunchUiIfRinging(context: Context) {
            if (!isRinging) return
            val intent = Intent(context, AlarmRingService::class.java).apply {
                action = ACTION_RELAUNCH_UI
            }
            runCatching { context.startService(intent) }
        }
    }
}
