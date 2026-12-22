package com.samsung.loudalarm.ui

import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.samsung.loudalarm.databinding.ItemAlarmBinding
import com.samsung.loudalarm.model.AlarmItem
import java.util.Calendar
import java.util.Locale

class AlarmAdapter(
    private val onItemClick: (AlarmItem) -> Unit,
    private val onToggle: (AlarmItem, Boolean) -> Unit,
    private val onDelete: (AlarmItem) -> Unit
) : ListAdapter<AlarmItem, AlarmAdapter.AlarmViewHolder>(DIFF_CALLBACK) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AlarmViewHolder {
        val binding = ItemAlarmBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return AlarmViewHolder(binding)
    }

    override fun onBindViewHolder(holder: AlarmViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class AlarmViewHolder(
        private val binding: ItemAlarmBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(alarm: AlarmItem) {
            val ctx = binding.root.context
            val is24h = DateFormat.is24HourFormat(ctx)
            if (is24h) {
                binding.tvTime.text = String.format(Locale.US, "%02d:%02d", alarm.hour, alarm.minute)
                binding.tvAmPm.visibility = View.GONE
            } else {
                val amPm = if (alarm.hour < 12) "AM" else "PM"
                val h12 = when (val h = alarm.hour % 12) {
                    0 -> 12
                    else -> h
                }
                binding.tvTime.text = String.format(Locale.US, "%d:%02d", h12, alarm.minute)
                binding.tvAmPm.text = amPm
                binding.tvAmPm.visibility = View.VISIBLE
            }

            binding.tvLabel.text = alarm.label
            binding.tvScheduleSummary.text = formatRepeatSummary(alarm)
            binding.tvFeatureBadges.text = formatBadges(alarm)

            val alpha = if (alarm.enabled) 1.0f else 0.52f
            binding.tvTime.alpha = alpha
            binding.tvAmPm.alpha = alpha
            binding.tvLabel.alpha = alpha

            binding.switchEnabled.setOnCheckedChangeListener(null)
            binding.switchEnabled.isChecked = alarm.enabled
            binding.switchEnabled.setOnCheckedChangeListener { _, isChecked ->
                onToggle(alarm, isChecked)
            }

            binding.btnDelete.setOnClickListener { onDelete(alarm) }
            binding.root.setOnClickListener { onItemClick(alarm) }
        }

        private fun formatRepeatSummary(alarm: AlarmItem): String {
            if (alarm.repeatDays.isEmpty()) {
                return if (alarm.snoozesUsed > 0) "Snoozed • One-time" else "One-time alarm"
            }
            val weekdays = setOf(
                Calendar.MONDAY,
                Calendar.TUESDAY,
                Calendar.WEDNESDAY,
                Calendar.THURSDAY,
                Calendar.FRIDAY
            )
            val weekend = setOf(Calendar.SATURDAY, Calendar.SUNDAY)
            return when (alarm.repeatDays) {
                weekdays + weekend -> "Every day"
                weekdays -> "Weekdays (Mon–Fri)"
                weekend -> "Weekends (Sat–Sun)"
                else -> {
                    val order = listOf(
                        Calendar.MONDAY to "Mon",
                        Calendar.TUESDAY to "Tue",
                        Calendar.WEDNESDAY to "Wed",
                        Calendar.THURSDAY to "Thu",
                        Calendar.FRIDAY to "Fri",
                        Calendar.SATURDAY to "Sat",
                        Calendar.SUNDAY to "Sun"
                    )
                    order.filter { it.first in alarm.repeatDays }.joinToString(", ") { it.second }
                }
            }
        }

        private fun formatBadges(alarm: AlarmItem): String {
            val parts = mutableListOf<String>()
            parts.add(alarm.customAudioName ?: alarm.sirenType.displayName)
            if (alarm.boostLevel.gainMillibels > 0) {
                parts.add("+${alarm.boostLevel.gainMillibels / 100}dB")
            }
            parts.add(alarm.challengeType.label)
            if (!alarm.snoozePolicy.allowSnooze) {
                parts.add("No Snooze")
            }
            if (alarm.flashlightStrobe) {
                parts.add("Strobe")
            }
            return parts.joinToString(" • ")
        }
    }

    companion object {
        private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<AlarmItem>() {
            override fun areItemsTheSame(oldItem: AlarmItem, newItem: AlarmItem): Boolean =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: AlarmItem, newItem: AlarmItem): Boolean =
                oldItem == newItem
        }
    }
}
