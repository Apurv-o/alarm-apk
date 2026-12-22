package com.samsung.loudalarm.data

import android.content.Context
import android.content.SharedPreferences
import com.samsung.loudalarm.model.AlarmItem
import com.samsung.loudalarm.model.BoostLevel
import com.samsung.loudalarm.model.ChallengeDifficulty
import com.samsung.loudalarm.model.ChallengeType
import com.samsung.loudalarm.model.SirenType
import com.samsung.loudalarm.model.SnoozePolicy
import org.json.JSONArray
import java.util.Calendar

class AlarmRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.createDeviceProtectedStorageContext()
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    init {
        if (!prefs.getBoolean(KEY_SEEDED, false)) {
            prefs.edit().putBoolean(KEY_SEEDED, true).apply()
            val sample = AlarmItem(
                id = nextAlarmId(),
                hour = 6,
                minute = 30,
                label = "Morning Blast (Sample)",
                enabled = false,
                repeatDays = setOf(
                    Calendar.MONDAY,
                    Calendar.TUESDAY,
                    Calendar.WEDNESDAY,
                    Calendar.THURSDAY,
                    Calendar.FRIDAY
                ),
                sirenType = SirenType.OVERDRIVE_SIREN,
                boostLevel = BoostLevel.OVERDRIVE,
                forceMaxVolume = true,
                forceSpeaker = true,
                flashlightStrobe = true,
                vibrate = true,
                challengeType = ChallengeType.MATH,
                challengeDifficulty = ChallengeDifficulty.MEDIUM,
                snoozePolicy = SnoozePolicy.NO_SNOOZE
            )
            upsert(sample)
        }
    }

    fun getAll(): List<AlarmItem> {
        val raw = prefs.getString(KEY_ALARMS, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    add(AlarmItem.fromJson(arr.getJSONObject(i)))
                }
            }.sortedWith(compareBy<AlarmItem> { it.hour }.thenBy { it.minute }.thenBy { it.id })
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun getById(id: Int): AlarmItem? = getAll().firstOrNull { it.id == id }

    fun upsert(alarm: AlarmItem) {
        val list = getAll().toMutableList()
        val idx = list.indexOfFirst { it.id == alarm.id }
        if (idx >= 0) {
            list[idx] = alarm
        } else {
            list.add(alarm)
        }
        saveAll(list)
    }

    fun delete(id: Int) {
        val list = getAll().filterNot { it.id == id }
        saveAll(list)
    }

    fun nextAlarmId(): Int {
        val current = prefs.getInt(KEY_NEXT_ID, 100)
        prefs.edit().putInt(KEY_NEXT_ID, current + 1).apply()
        return current
    }

    private fun saveAll(list: List<AlarmItem>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs.edit().putString(KEY_ALARMS, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "thunderwake_alarms_v1"
        private const val KEY_ALARMS = "alarms_json"
        private const val KEY_NEXT_ID = "next_alarm_id"
        private const val KEY_SEEDED = "has_seeded_default"
    }
}
