package com.samsung.loudalarm.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.format.DateFormat
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import com.samsung.loudalarm.R
import com.samsung.loudalarm.audio.AlarmAudioEngine
import com.samsung.loudalarm.data.AlarmRepository
import com.samsung.loudalarm.databinding.ActivityAlarmEditBinding
import com.samsung.loudalarm.model.AlarmItem
import com.samsung.loudalarm.model.BoostLevel
import com.samsung.loudalarm.model.ChallengeDifficulty
import com.samsung.loudalarm.model.ChallengeType
import com.samsung.loudalarm.model.SirenType
import com.samsung.loudalarm.model.SnoozePolicy
import com.samsung.loudalarm.scheduler.AlarmScheduler
import java.util.Calendar
import java.util.Locale

class AlarmEditActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAlarmEditBinding
    private lateinit var repo: AlarmRepository
    private lateinit var previewEngine: AlarmAudioEngine

    private var existingAlarm: AlarmItem? = null
    private var selectedHour = 6
    private var selectedMinute = 30
    private val selectedDays = mutableSetOf<Int>()
    private var selectedSiren = SirenType.OVERDRIVE_SIREN
    private var customAudioUri: String? = null
    private var customAudioName: String? = null
    private var selectedBoost = BoostLevel.OVERDRIVE
    private var selectedChallenge = ChallengeType.MATH
    private var selectedDifficulty = ChallengeDifficulty.MEDIUM
    private var selectedSnooze = SnoozePolicy.NO_SNOOZE
    private var isPreviewing = false

    private val audioPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        customAudioUri = uri.toString()
        customAudioName = queryDisplayName(uri) ?: "Custom Audio"
        binding.chipGroupSiren.clearCheck()
        updateCustomAudioLabel()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAlarmEditBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repo = AlarmRepository(this)
        previewEngine = AlarmAudioEngine(this)

        val editId = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, -1)
        if (editId != -1) {
            existingAlarm = repo.getById(editId)
        }

        existingAlarm?.let { alarm ->
            selectedHour = alarm.hour
            selectedMinute = alarm.minute
            selectedDays.addAll(alarm.repeatDays)
            selectedSiren = alarm.sirenType
            customAudioUri = alarm.customAudioUri
            customAudioName = alarm.customAudioName
            selectedBoost = alarm.boostLevel
            selectedChallenge = alarm.challengeType
            selectedDifficulty = alarm.challengeDifficulty
            selectedSnooze = alarm.snoozePolicy

            binding.etLabel.setText(alarm.label)
            binding.swForceVolume.isChecked = alarm.forceMaxVolume
            binding.swForceSpeaker.isChecked = alarm.forceSpeaker
            binding.swFlashlight.isChecked = alarm.flashlightStrobe
            binding.swVibrate.isChecked = alarm.vibrate
            binding.btnDeleteAlarm.visibility = View.VISIBLE
            binding.tvEditTitle.text = "Edit Loud Alarm"
        } ?: run {
            binding.etLabel.setText("Heavy-Sleeper Alarm")
        }

        updateTimeDisplay()
        updateCustomAudioLabel()
        buildDayChips()
        buildSirenChips()
        buildBoostChips()
        buildChallengeChips()
        buildDifficultyChips()
        buildSnoozeChips()

        binding.cardPickTime.setOnClickListener { openTimePicker() }
        binding.btnCancel.setOnClickListener { finish() }
        binding.btnSave.setOnClickListener { saveAlarm() }
        binding.btnPickCustomAudio.setOnClickListener {
            audioPickerLauncher.launch(arrayOf("audio/*"))
        }
        binding.btnPreviewSound.setOnClickListener { togglePreview() }
        binding.btnDeleteAlarm.setOnClickListener {
            existingAlarm?.let { alarm ->
                MaterialAlertDialogBuilder(this)
                    .setTitle("Delete Alarm?")
                    .setMessage("Remove \"${alarm.label}\"?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete") { _, _ ->
                        AlarmScheduler.cancelAlarm(this, alarm.id)
                        repo.delete(alarm.id)
                        finish()
                    }
                    .show()
            }
        }
    }

    override fun onPause() {
        super.onPause()
        stopPreview()
    }

    override fun onDestroy() {
        super.onDestroy()
        stopPreview()
    }

    private fun openTimePicker() {
        val is24h = DateFormat.is24HourFormat(this)
        val picker = MaterialTimePicker.Builder()
            .setTimeFormat(if (is24h) TimeFormat.CLOCK_24H else TimeFormat.CLOCK_12H)
            .setHour(selectedHour)
            .setMinute(selectedMinute)
            .setTitleText("Set Loud Alarm Time")
            .build()

        picker.addOnPositiveButtonClickListener {
            selectedHour = picker.hour
            selectedMinute = picker.minute
            updateTimeDisplay()
        }
        picker.show(supportFragmentManager, "time_picker")
    }

    private fun updateTimeDisplay() {
        val is24h = DateFormat.is24HourFormat(this)
        binding.tvPickedTime.text = if (is24h) {
            String.format(Locale.US, "%02d:%02d", selectedHour, selectedMinute)
        } else {
            val amPm = if (selectedHour < 12) "AM" else "PM"
            val h12 = if (selectedHour % 12 == 0) 12 else selectedHour % 12
            String.format(Locale.US, "%d:%02d %s", h12, selectedMinute, amPm)
        }
    }

    private fun updateCustomAudioLabel() {
        binding.tvCustomAudioName.text = if (!customAudioUri.isNullOrBlank()) {
            "Custom sound active: ${customAudioName ?: "Selected audio"} (tap a siren chip above to switch back)"
        } else {
            "Built-in high-SPL siren: ${selectedSiren.displayName}"
        }
    }

    private fun buildDayChips() {
        val days = listOf(
            Calendar.MONDAY to "Mon",
            Calendar.TUESDAY to "Tue",
            Calendar.WEDNESDAY to "Wed",
            Calendar.THURSDAY to "Thu",
            Calendar.FRIDAY to "Fri",
            Calendar.SATURDAY to "Sat",
            Calendar.SUNDAY to "Sun"
        )
        days.forEach { (calDay, label) ->
            val chip = createFilterChip(binding.chipGroupDays, label, calDay in selectedDays) { checked ->
                if (checked) selectedDays.add(calDay) else selectedDays.remove(calDay)
            }
            binding.chipGroupDays.addView(chip)
        }
    }

    private fun buildSirenChips() {
        SirenType.entries.forEach { siren ->
            val checkedInit = customAudioUri == null && siren == selectedSiren
            lateinit var chip: Chip
            chip = createFilterChip(binding.chipGroupSiren, siren.displayName, checkedInit) { checked ->
                if (checked) {
                    selectedSiren = siren
                    customAudioUri = null
                    customAudioName = null
                    updateCustomAudioLabel()
                } else if (customAudioUri == null && selectedSiren == siren) {
                    chip.isChecked = true
                }
            }
            binding.chipGroupSiren.addView(chip)
        }
    }

    private fun buildBoostChips() {
        BoostLevel.entries.forEach { boost ->
            val chip = createFilterChip(binding.chipGroupBoost, boost.label, boost == selectedBoost) { checked ->
                if (checked) selectedBoost = boost
            }
            binding.chipGroupBoost.addView(chip)
        }
    }

    private fun buildChallengeChips() {
        ChallengeType.entries.forEach { ch ->
            val chip = createFilterChip(binding.chipGroupChallenge, ch.label, ch == selectedChallenge) { checked ->
                if (checked) selectedChallenge = ch
            }
            binding.chipGroupChallenge.addView(chip)
        }
    }

    private fun buildDifficultyChips() {
        ChallengeDifficulty.entries.forEach { diff ->
            val chip = createFilterChip(binding.chipGroupDifficulty, diff.label, diff == selectedDifficulty) { checked ->
                if (checked) selectedDifficulty = diff
            }
            binding.chipGroupDifficulty.addView(chip)
        }
    }

    private fun buildSnoozeChips() {
        SnoozePolicy.entries.forEach { snooze ->
            val chip = createFilterChip(binding.chipGroupSnooze, snooze.label, snooze == selectedSnooze) { checked ->
                if (checked) selectedSnooze = snooze
            }
            binding.chipGroupSnooze.addView(chip)
        }
    }

    private fun createFilterChip(
        parent: com.google.android.material.chip.ChipGroup,
        text: String,
        isCheckedInit: Boolean,
        onToggle: (Boolean) -> Unit
    ): Chip {
        val chip = layoutInflater.inflate(R.layout.item_filter_chip, parent, false) as Chip
        return chip.apply {
            this.text = text
            isChecked = isCheckedInit
            setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
        }
    }

    private fun togglePreview() {
        if (isPreviewing) {
            stopPreview()
            return
        }
        isPreviewing = true
        binding.btnPreviewSound.text = "Stop Preview"
        previewEngine.startPreview(
            sirenType = selectedSiren,
            customAudioUri = customAudioUri,
            boostLevel = selectedBoost,
            forceSpeaker = binding.swForceSpeaker.isChecked,
            durationMs = 3_000L
        ) {
            isPreviewing = false
            binding.btnPreviewSound.text = "Preview 3s"
        }
    }

    private fun stopPreview() {
        previewEngine.stop()
        isPreviewing = false
        binding.btnPreviewSound.text = "Preview 3s"
    }

    private fun saveAlarm() {
        val labelText = binding.etLabel.text?.toString()?.trim().orEmpty()
        val id = existingAlarm?.id ?: repo.nextAlarmId()
        val alarm = AlarmItem(
            id = id,
            hour = selectedHour,
            minute = selectedMinute,
            label = if (labelText.isEmpty()) "Heavy-Sleeper Alarm" else labelText,
            enabled = true,
            repeatDays = selectedDays.toSet(),
            sirenType = selectedSiren,
            customAudioUri = customAudioUri,
            customAudioName = customAudioName,
            boostLevel = selectedBoost,
            forceMaxVolume = binding.swForceVolume.isChecked,
            forceSpeaker = binding.swForceSpeaker.isChecked,
            flashlightStrobe = binding.swFlashlight.isChecked,
            vibrate = binding.swVibrate.isChecked,
            challengeType = selectedChallenge,
            challengeDifficulty = selectedDifficulty,
            snoozePolicy = selectedSnooze,
            oneShotTriggerAtMillis = null,
            snoozesUsed = 0
        )
        repo.upsert(alarm)
        val triggerAt = AlarmScheduler.scheduleAlarm(this, alarm)
        if (triggerAt != null) {
            val left = AlarmScheduler.formatDurationUntil(triggerAt)
            Toast.makeText(this, "Alarm set for $left from now", Toast.LENGTH_SHORT).show()
        }
        finish()
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        }.getOrNull()
    }
}
