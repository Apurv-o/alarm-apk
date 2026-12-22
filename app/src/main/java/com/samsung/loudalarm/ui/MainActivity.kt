package com.samsung.loudalarm.ui

import android.Manifest
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.samsung.loudalarm.R
import com.samsung.loudalarm.data.AlarmRepository
import com.samsung.loudalarm.databinding.ActivityMainBinding
import com.samsung.loudalarm.model.AlarmItem
import com.samsung.loudalarm.model.BoostLevel
import com.samsung.loudalarm.model.ChallengeDifficulty
import com.samsung.loudalarm.model.ChallengeType
import com.samsung.loudalarm.model.SirenType
import com.samsung.loudalarm.model.SnoozePolicy
import com.samsung.loudalarm.scheduler.AlarmScheduler
import com.samsung.loudalarm.service.AlarmRingService
import com.samsung.loudalarm.util.SamsungPermissionHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var repo: AlarmRepository
    private lateinit var adapter: AlarmAdapter

    private val handler = Handler(Looper.getMainLooper())
    private var checklistExpanded = true
    private var userToggledChecklist = false

    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        refreshSamsungChecklist()
    }

    private val countdownTicker = object : Runnable {
        override fun run() {
            updateNextBanner()
            handler.postDelayed(this, 15_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repo = AlarmRepository(this)

        adapter = AlarmAdapter(
            onItemClick = { alarm ->
                startActivity(
                    Intent(this, AlarmEditActivity::class.java).apply {
                        putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarm.id)
                    }
                )
            },
            onToggle = { alarm, enabled ->
                val updated = alarm.copy(
                    enabled = enabled,
                    oneShotTriggerAtMillis = null,
                    snoozesUsed = 0
                )
                repo.upsert(updated)
                val triggerAt = AlarmScheduler.scheduleAlarm(this, updated)
                if (triggerAt != null) {
                    val left = AlarmScheduler.formatDurationUntil(triggerAt)
                    Toast.makeText(this, "Alarm rings in $left", Toast.LENGTH_SHORT).show()
                }
                refreshAlarms()
            },
            onDelete = { alarm ->
                MaterialAlertDialogBuilder(this)
                    .setTitle("Delete Alarm?")
                    .setMessage("Remove \"${alarm.label}\"?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete") { _, _ ->
                        AlarmScheduler.cancelAlarm(this, alarm.id)
                        repo.delete(alarm.id)
                        refreshAlarms()
                    }
                    .show()
            }
        )

        binding.rvAlarms.layoutManager = LinearLayoutManager(this)
        binding.rvAlarms.adapter = adapter

        binding.fabAddAlarm.setOnClickListener {
            startActivity(Intent(this, AlarmEditActivity::class.java))
        }

        binding.btnQuickTimer.setOnClickListener {
            showQuickTimerDialog()
        }

        binding.btnTestBlast.setOnClickListener {
            launchTestAlarm()
        }

        setupChecklistButtons()
    }

    override fun onResume() {
        super.onResume()
        if (AlarmRingService.isRinging) {
            startActivity(
                Intent(this, AlarmRingActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                    putExtra(AlarmScheduler.EXTRA_ALARM_ID, AlarmRingService.activeAlarmId)
                    putExtra(AlarmScheduler.EXTRA_IS_TEST, AlarmRingService.activeIsTest)
                }
            )
            return
        }
        refreshAlarms()
        refreshSamsungChecklist()
        handler.post(countdownTicker)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(countdownTicker)
    }

    private fun refreshAlarms() {
        val list = repo.getAll()
        adapter.submitList(list)
        binding.layoutEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        binding.rvAlarms.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
        updateNextBanner()
    }

    private fun updateNextBanner() {
        val alarms = repo.getAll()
        val next = AlarmScheduler.findNextUpcoming(alarms)
        if (next == null) {
            binding.tvNextCountdown.text = "No active alarms"
            binding.tvNextDetail.text = "Tap + New Alarm or Quick Timer to set a loud wake-up"
            return
        }
        val (alarm, triggerAt) = next
        val duration = AlarmScheduler.formatDurationUntil(triggerAt)
        val fmtPattern = if (DateFormat.is24HourFormat(this)) "EEE HH:mm" else "EEE h:mm a"
        val whenStr = SimpleDateFormat(fmtPattern, Locale.getDefault()).format(Date(triggerAt))
        binding.tvNextCountdown.text = "In $duration"
        binding.tvNextDetail.text = "$whenStr • ${alarm.label} (${alarm.challengeType.label})"
    }

    private fun setupChecklistButtons() {
        binding.rowSamsungHeader.setOnClickListener {
            userToggledChecklist = true
            checklistExpanded = !checklistExpanded
            applyChecklistVisibility()
        }

        binding.btnPermNotifications.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        binding.btnPermExactAlarm.setOnClickListener {
            runCatching { startActivity(SamsungPermissionHelper.exactAlarmSettingsIntent(this)) }
        }
        binding.btnPermFullScreen.setOnClickListener {
            runCatching { startActivity(SamsungPermissionHelper.fullScreenIntentSettings(this)) }
        }
        binding.btnPermBattery.setOnClickListener {
            runCatching { startActivity(SamsungPermissionHelper.ignoreBatteryOptimizationIntent(this)) }
        }
        binding.btnPermDnd.setOnClickListener {
            runCatching { startActivity(SamsungPermissionHelper.dndPolicySettingsIntent()) }
        }
        binding.btnOpenAppInfo.setOnClickListener {
            Toast.makeText(this, getString(R.string.samsung_checklist_tip), Toast.LENGTH_LONG).show()
            runCatching { startActivity(SamsungPermissionHelper.appInfoIntent(this)) }
        }
    }

    private fun refreshSamsungChecklist() {
        val status = SamsungPermissionHelper.checkReadiness(this)
        if (!userToggledChecklist) {
            checklistExpanded = !status.allReady
        }
        applyChecklistVisibility()

        if (status.allReady) {
            binding.cardSamsungStatus.strokeColor = ContextCompat.getColor(this, R.color.emerald_ok)
            binding.tvSamsungSummary.text = "5/5 Ready — Samsung One UI permissions granted"
            binding.tvSamsungSummary.setTextColor(ContextCompat.getColor(this, R.color.emerald_ok))
        } else {
            binding.cardSamsungStatus.strokeColor = ContextCompat.getColor(this, R.color.amber_accent)
            binding.tvSamsungSummary.text = "${status.passedCount}/5 Ready — tap items below for reliable wake-up"
            binding.tvSamsungSummary.setTextColor(ContextCompat.getColor(this, R.color.amber_accent))
        }

        stylePermButton(binding.btnPermNotifications, status.notificationsGranted, "1. Alarm Notifications")
        stylePermButton(binding.btnPermExactAlarm, status.exactAlarmGranted, "2. Exact Alarms & Reminders")
        stylePermButton(binding.btnPermFullScreen, status.fullScreenGranted, "3. Full-Screen Lockscreen Alert")
        stylePermButton(binding.btnPermBattery, status.batteryUnrestricted, "4. Battery Unrestricted (Ignore Doze)")
        stylePermButton(binding.btnPermDnd, status.dndPolicyGranted, "5. Volume Override Over DND")
    }

    private fun stylePermButton(button: com.google.android.material.button.MaterialButton, ok: Boolean, title: String) {
        if (ok) {
            button.text = "[OK] $title"
            button.setTextColor(ContextCompat.getColor(this, R.color.emerald_ok))
            button.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.emerald_glow))
        } else {
            button.text = "[TAP TO FIX] $title"
            button.setTextColor(ContextCompat.getColor(this, R.color.amber_accent))
            button.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.surface_elevated))
        }
    }

    private fun applyChecklistVisibility() {
        binding.layoutSamsungChecks.visibility = if (checklistExpanded) View.VISIBLE else View.GONE
        binding.tvSamsungToggle.text = if (checklistExpanded) "Hide" else "Show"
    }

    private fun showQuickTimerDialog() {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_quick_timer, null)
        val chipGroup = dialogView.findViewById<com.google.android.material.chip.ChipGroup>(R.id.chipGroupQuickMinutes)
        val etCustom = dialogView.findViewById<TextInputEditText>(R.id.etCustomMinutes)

        MaterialAlertDialogBuilder(this)
            .setTitle("Quick Loud Nap / Timer")
            .setView(dialogView)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Start Loud Timer") { _, _ ->
                val customMins = etCustom.text?.toString()?.trim()?.toIntOrNull()
                val mins = customMins ?: when (chipGroup.checkedChipId) {
                    R.id.chip10m -> 10
                    R.id.chip15m -> 15
                    R.id.chip30m -> 30
                    R.id.chip45m -> 45
                    R.id.chip60m -> 60
                    R.id.chip120m -> 120
                    else -> 15
                }
                if (mins <= 0) {
                    Toast.makeText(this, "Enter at least 1 minute", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val triggerAt = System.currentTimeMillis() + mins * 60_000L
                val cal = java.util.Calendar.getInstance().apply { timeInMillis = triggerAt }
                val quickAlarm = AlarmItem(
                    id = repo.nextAlarmId(),
                    hour = cal.get(java.util.Calendar.HOUR_OF_DAY),
                    minute = cal.get(java.util.Calendar.MINUTE),
                    label = "Quick Timer (${mins}m)",
                    enabled = true,
                    repeatDays = emptySet(),
                    sirenType = SirenType.OVERDRIVE_SIREN,
                    boostLevel = BoostLevel.OVERDRIVE,
                    forceMaxVolume = true,
                    forceSpeaker = true,
                    flashlightStrobe = true,
                    vibrate = true,
                    challengeType = ChallengeType.MATH,
                    challengeDifficulty = ChallengeDifficulty.MEDIUM,
                    snoozePolicy = SnoozePolicy.NO_SNOOZE,
                    oneShotTriggerAtMillis = triggerAt
                )
                repo.upsert(quickAlarm)
                AlarmScheduler.scheduleAlarm(this, quickAlarm)
                refreshAlarms()
                Toast.makeText(this, "Loud timer set for $mins min!", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun launchTestAlarm() {
        val sampleAlarm = repo.getAll().firstOrNull()
        val id = sampleAlarm?.id ?: 9999
        val intent = Intent(this, AlarmRingService::class.java).apply {
            action = AlarmRingService.ACTION_START_ALARM
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, id)
            putExtra(AlarmScheduler.EXTRA_IS_TEST, true)
        }
        ContextCompat.startForegroundService(this, intent)
    }
}
