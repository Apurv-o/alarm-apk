package com.samsung.loudalarm.ui

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.samsung.loudalarm.R
import com.samsung.loudalarm.challenge.ChallengeEngine
import com.samsung.loudalarm.challenge.MathProblem
import com.samsung.loudalarm.challenge.ShakeTracker
import com.samsung.loudalarm.data.AlarmRepository
import com.samsung.loudalarm.databinding.ActivityAlarmRingBinding
import com.samsung.loudalarm.model.AlarmItem
import com.samsung.loudalarm.model.ChallengeDifficulty
import com.samsung.loudalarm.model.ChallengeType
import com.samsung.loudalarm.scheduler.AlarmScheduler
import com.samsung.loudalarm.service.AlarmRingService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AlarmRingActivity : AppCompatActivity(), SensorEventListener {

    private lateinit var binding: ActivityAlarmRingBinding
    private lateinit var alarm: AlarmItem
    private var isTestRun = false
    private var challengeSolved = false

    private var pulseAnimator: ValueAnimator? = null
    private val uiHandler = Handler(Looper.getMainLooper())

    // Challenge state
    private var totalMathProblems = 2
    private var solvedMathCount = 0
    private var currentProblem: MathProblem? = null
    private val typedInput = StringBuilder()

    private var sensorManager: SensorManager? = null
    private var accelerometer: Sensor? = null
    private var shakeTracker: ShakeTracker? = null
    private var inShakeStage = false

    private val clockTick = object : Runnable {
        override fun run() {
            val pattern = if (DateFormat.is24HourFormat(this@AlarmRingActivity)) "HH:mm" else "h:mm a"
            binding.tvRingTime.text = SimpleDateFormat(pattern, Locale.getDefault()).format(Date())
            uiHandler.postDelayed(this, 1_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableLockscreenWakeup()

        binding = ActivityAlarmRingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Heavy-sleeper protection: Back button cannot silence or escape alarm
            }
        })

        loadAlarmFromIntent(intent)
        setupVisuals()
        setupKeypad()
        startChallengeFlow()
        startBackgroundPulse()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!challengeSolved) {
            loadAlarmFromIntent(intent)
            setupVisuals()
        }
    }

    override fun onResume() {
        super.onResume()
        uiHandler.post(clockTick)
        if (inShakeStage) {
            registerShakeSensor()
        }
    }

    override fun onPause() {
        super.onPause()
        uiHandler.removeCallbacks(clockTick)
        unregisterShakeSensor()
    }

    override fun onStop() {
        super.onStop()
        if (!challengeSolved && AlarmRingService.isRinging && !isChangingConfigurations) {
            uiHandler.postDelayed({
                if (!challengeSolved && AlarmRingService.isRinging) {
                    AlarmRingService.relaunchUiIfRinging(applicationContext)
                }
            }, 1_200L)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        pulseAnimator?.cancel()
        unregisterShakeSensor()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        return when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_MUTE,
            KeyEvent.KEYCODE_HEADSETHOOK,
            KeyEvent.KEYCODE_CAMERA -> true
            else -> super.dispatchKeyEvent(event)
        }
    }

    private fun enableLockscreenWakeup() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
            )
        }
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_ALLOW_LOCK_WHILE_SCREEN_ON
        )
    }

    private fun loadAlarmFromIntent(srcIntent: Intent) {
        val alarmId = srcIntent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, -1)
        isTestRun = srcIntent.getBooleanExtra(AlarmScheduler.EXTRA_IS_TEST, false)
        val repo = AlarmRepository(this)
        alarm = repo.getById(alarmId) ?: AlarmItem(
            id = if (alarmId > 0) alarmId else 9999,
            hour = 7,
            minute = 0,
            label = if (isTestRun) "TEST BLAST" else "Wake Up Now!"
        )
    }

    private fun setupVisuals() {
        binding.tvRingLabel.text = if (isTestRun) "TEST RUN: ${alarm.label}" else alarm.label

        val badges = mutableListOf<String>()
        if (alarm.forceMaxVolume) badges.add("VOLUME LOCKED 100%")
        if (alarm.forceSpeaker) badges.add("SPEAKER FORCED")
        if (alarm.flashlightStrobe) badges.add("STROBE")
        if (!alarm.snoozePolicy.allowSnooze) badges.add("NO SNOOZE")
        binding.tvRingBadges.text = badges.joinToString(" • ")

        val canSnooze = !isTestRun &&
            alarm.snoozePolicy.allowSnooze &&
            alarm.snoozesUsed < alarm.snoozePolicy.maxSnoozes

        if (canSnooze) {
            val remaining = alarm.snoozePolicy.maxSnoozes - alarm.snoozesUsed
            binding.btnEmergencySnooze.visibility = View.VISIBLE
            binding.btnEmergencySnooze.text =
                "Emergency Snooze (${alarm.snoozePolicy.snoozeMinutes} min • ${remaining}x left)"
            binding.btnEmergencySnooze.setOnClickListener {
                challengeSolved = true
                AlarmRingService.snoozeAlarm(this)
                finishAndRemoveTask()
            }
        } else {
            binding.btnEmergencySnooze.visibility = View.GONE
        }
    }

    private fun startChallengeFlow() {
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        // If device has no accelerometer sensor, gracefully fall back to Math challenge
        val effectiveType = if (accelerometer == null && alarm.challengeType != ChallengeType.MATH) {
            ChallengeType.MATH
        } else {
            alarm.challengeType
        }

        totalMathProblems = if (isTestRun) 1 else alarm.challengeDifficulty.mathCount
        val shakeTarget = if (isTestRun) 10 else alarm.challengeDifficulty.shakeTarget

        when (effectiveType) {
            ChallengeType.MATH -> {
                inShakeStage = false
                showMathStage()
            }
            ChallengeType.SHAKE -> {
                inShakeStage = true
                shakeTracker = ShakeTracker(shakeTarget)
                showShakeStage()
            }
            ChallengeType.MATH_AND_SHAKE -> {
                inShakeStage = false
                shakeTracker = ShakeTracker(shakeTarget)
                showMathStage()
            }
        }
    }

    private fun showMathStage() {
        binding.layoutMathChallenge.visibility = View.VISIBLE
        binding.layoutShakeChallenge.visibility = View.GONE
        solvedMathCount = 0
        nextMathProblem()
    }

    private fun nextMathProblem() {
        val hard = alarm.challengeDifficulty == ChallengeDifficulty.HARD && !isTestRun
        val problem = ChallengeEngine.generateMathProblem(hard)
        currentProblem = problem
        typedInput.clear()
        binding.tvMathInput.text = ""
        binding.tvMathFeedback.text = ""
        binding.tvMathQuestion.text = problem.expression

        val stageLabel = if (alarm.challengeType == ChallengeType.MATH_AND_SHAKE && accelerometer != null) {
            "STEP 1 (MATH ${solvedMathCount + 1} OF $totalMathProblems)"
        } else {
            "MATH CHALLENGE ${solvedMathCount + 1} OF $totalMathProblems"
        }
        binding.tvChallengeStep.text = stageLabel
    }

    private fun setupKeypad() {
        val digits = listOf(
            binding.key0 to "0",
            binding.key1 to "1",
            binding.key2 to "2",
            binding.key3 to "3",
            binding.key4 to "4",
            binding.key5 to "5",
            binding.key6 to "6",
            binding.key7 to "7",
            binding.key8 to "8",
            binding.key9 to "9"
        )
        digits.forEach { (btn, d) ->
            btn.setOnClickListener {
                if (typedInput.length < 6) {
                    typedInput.append(d)
                    binding.tvMathInput.text = typedInput.toString()
                    binding.tvMathFeedback.text = ""
                }
            }
        }

        binding.keyClear.setOnClickListener {
            typedInput.clear()
            binding.tvMathInput.text = ""
            binding.tvMathFeedback.text = ""
        }

        binding.keySubmit.setOnClickListener {
            val entered = typedInput.toString().toIntOrNull()
            val expected = currentProblem?.answer
            if (entered == null || expected == null) {
                binding.tvMathFeedback.text = "Type a number first"
                return@setOnClickListener
            }

            if (entered == expected) {
                solvedMathCount++
                if (solvedMathCount >= totalMathProblems) {
                    if (alarm.challengeType == ChallengeType.MATH_AND_SHAKE && shakeTracker != null) {
                        inShakeStage = true
                        showShakeStage()
                    } else {
                        completeChallengeAndDismiss()
                    }
                } else {
                    nextMathProblem()
                }
            } else {
                typedInput.clear()
                binding.tvMathInput.text = ""
                binding.tvMathFeedback.text = "WRONG ANSWER! Try again"
            }
        }
    }

    private fun showShakeStage() {
        binding.layoutMathChallenge.visibility = View.GONE
        binding.layoutShakeChallenge.visibility = View.VISIBLE
        val tracker = shakeTracker ?: ShakeTracker(25).also { shakeTracker = it }
        binding.tvChallengeStep.text = if (alarm.challengeType == ChallengeType.MATH_AND_SHAKE) {
            "STEP 2: SHAKE CHALLENGE"
        } else {
            "VIGOROUS SHAKE CHALLENGE"
        }
        binding.progressShake.max = tracker.targetCount
        updateShakeUi(tracker)
        registerShakeSensor()
    }

    private fun updateShakeUi(tracker: ShakeTracker) {
        binding.tvShakeCount.text = "${tracker.currentCount} / ${tracker.targetCount}"
        binding.progressShake.setProgress(tracker.currentCount, true)
    }

    private fun registerShakeSensor() {
        val acc = accelerometer ?: return
        sensorManager?.registerListener(this, acc, SensorManager.SENSOR_DELAY_GAME)
    }

    private fun unregisterShakeSensor() {
        sensorManager?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!inShakeStage || challengeSolved) return
        val tracker = shakeTracker ?: return
        val counted = tracker.onAccelerometerSample(
            x = event.values[0],
            y = event.values[1],
            z = event.values[2],
            nowMillis = System.currentTimeMillis()
        )
        if (counted) {
            updateShakeUi(tracker)
            if (tracker.isComplete) {
                completeChallengeAndDismiss()
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun completeChallengeAndDismiss() {
        if (challengeSolved) return
        challengeSolved = true
        unregisterShakeSensor()

        if (!isTestRun && alarm.snoozesUsed > 0) {
            AlarmRepository(this).upsert(alarm.copy(snoozesUsed = 0))
        }

        AlarmRingService.stopAlarm(this)
        val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (km.isKeyguardLocked) {
            runCatching { km.requestDismissKeyguard(this, null) }
        }
        finishAndRemoveTask()
    }

    private fun startBackgroundPulse() {
        val dark = ContextCompat.getColor(this, R.color.ring_bg_dark)
        val pulse = ContextCompat.getColor(this, R.color.ring_bg_pulse)
        pulseAnimator = ValueAnimator.ofObject(ArgbEvaluator(), dark, pulse).apply {
            duration = 650L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { anim ->
                binding.rootRingLayout.setBackgroundColor(anim.animatedValue as Int)
            }
            start()
        }
    }
}
