package com.samsung.loudalarm.model

import org.json.JSONArray
import org.json.JSONObject

enum class SirenType(val displayName: String) {
    OVERDRIVE_SIREN("Overdrive Air-Raid (Max SPL)"),
    NUCLEAR_SIREN("Nuclear Raid Siren"),
    KLAXON_HORN("Industrial Klaxon"),
    PIEZO_BUZZER("Shrill Piezo Buzzer"),
    EMERGENCY_ALERT("Emergency Sweep"),
    CHAOS_CYCLE("Anti-Adapt Chaos");

    companion object {
        fun fromName(value: String?): SirenType =
            entries.firstOrNull { it.name == value } ?: OVERDRIVE_SIREN
    }
}

enum class BoostLevel(
    val label: String,
    val gainMillibels: Int,
    val preGainDb: Float,
    val presenceEqDb: Float
) {
    STANDARD("Standard (+6 dB)", 600, 3f, 2f),
    HIGH("Loud (+16 dB)", 1600, 8f, 5f),
    EXTREME("Extreme (+24 dB)", 2400, 12f, 8f),
    OVERDRIVE("OVERDRIVE (+32 dB)", 3200, 16f, 10f);

    companion object {
        fun fromName(value: String?): BoostLevel =
            entries.firstOrNull { it.name == value } ?: OVERDRIVE
    }
}

enum class ChallengeType(val label: String) {
    MATH("Math Equations"),
    SHAKE("Vigorous Shake"),
    MATH_AND_SHAKE("Math + Shake Combo");

    companion object {
        fun fromName(value: String?): ChallengeType =
            entries.firstOrNull { it.name == value } ?: MATH
    }
}

enum class ChallengeDifficulty(
    val label: String,
    val mathCount: Int,
    val shakeTarget: Int,
    val hardMath: Boolean
) {
    MEDIUM("Medium (2 Math / 25 Shakes)", 2, 25, false),
    HARD("Brutal (4 Math / 45 Shakes)", 4, 45, true);

    companion object {
        fun fromName(value: String?): ChallengeDifficulty =
            entries.firstOrNull { it.name == value } ?: MEDIUM
    }
}

enum class SnoozePolicy(
    val label: String,
    val allowSnooze: Boolean,
    val snoozeMinutes: Int,
    val maxSnoozes: Int
) {
    NO_SNOOZE("No Snooze (Heavy Sleeper)", false, 0, 0),
    EMERGENCY_ONCE("1x 3-Min Emergency Only", true, 3, 1);

    companion object {
        fun fromName(value: String?): SnoozePolicy =
            entries.firstOrNull { it.name == value } ?: NO_SNOOZE
    }
}

data class AlarmItem(
    val id: Int,
    val hour: Int,
    val minute: Int,
    val label: String = "Heavy-Sleeper Alarm",
    val enabled: Boolean = true,
    val repeatDays: Set<Int> = emptySet(),
    val sirenType: SirenType = SirenType.OVERDRIVE_SIREN,
    val customAudioUri: String? = null,
    val customAudioName: String? = null,
    val boostLevel: BoostLevel = BoostLevel.OVERDRIVE,
    val forceMaxVolume: Boolean = true,
    val forceSpeaker: Boolean = true,
    val flashlightStrobe: Boolean = true,
    val vibrate: Boolean = true,
    val challengeType: ChallengeType = ChallengeType.MATH,
    val challengeDifficulty: ChallengeDifficulty = ChallengeDifficulty.MEDIUM,
    val snoozePolicy: SnoozePolicy = SnoozePolicy.NO_SNOOZE,
    val oneShotTriggerAtMillis: Long? = null,
    val snoozesUsed: Int = 0
) {
    fun toJson(): JSONObject {
        val daysArr = JSONArray()
        repeatDays.sorted().forEach { daysArr.put(it) }
        return JSONObject().apply {
            put("id", id)
            put("hour", hour)
            put("minute", minute)
            put("label", label)
            put("enabled", enabled)
            put("repeatDays", daysArr)
            put("sirenType", sirenType.name)
            put("customAudioUri", customAudioUri ?: JSONObject.NULL)
            put("customAudioName", customAudioName ?: JSONObject.NULL)
            put("boostLevel", boostLevel.name)
            put("forceMaxVolume", forceMaxVolume)
            put("forceSpeaker", forceSpeaker)
            put("flashlightStrobe", flashlightStrobe)
            put("vibrate", vibrate)
            put("challengeType", challengeType.name)
            put("challengeDifficulty", challengeDifficulty.name)
            put("snoozePolicy", snoozePolicy.name)
            put("oneShotTriggerAtMillis", oneShotTriggerAtMillis ?: JSONObject.NULL)
            put("snoozesUsed", snoozesUsed)
        }
    }

    companion object {
        fun fromJson(obj: JSONObject): AlarmItem {
            val daysSet = mutableSetOf<Int>()
            val arr = obj.optJSONArray("repeatDays")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    daysSet.add(arr.getInt(i))
                }
            }
            val uriRaw = obj.opt("customAudioUri")
            val nameRaw = obj.opt("customAudioName")
            val oneShotRaw = obj.opt("oneShotTriggerAtMillis")
            return AlarmItem(
                id = obj.getInt("id"),
                hour = obj.getInt("hour").coerceIn(0, 23),
                minute = obj.getInt("minute").coerceIn(0, 59),
                label = obj.optString("label", "Heavy-Sleeper Alarm"),
                enabled = obj.optBoolean("enabled", true),
                repeatDays = daysSet,
                sirenType = SirenType.fromName(obj.optString("sirenType")),
                customAudioUri = if (uriRaw == null || uriRaw == JSONObject.NULL) null else uriRaw.toString(),
                customAudioName = if (nameRaw == null || nameRaw == JSONObject.NULL) null else nameRaw.toString(),
                boostLevel = BoostLevel.fromName(obj.optString("boostLevel")),
                forceMaxVolume = obj.optBoolean("forceMaxVolume", true),
                forceSpeaker = obj.optBoolean("forceSpeaker", true),
                flashlightStrobe = obj.optBoolean("flashlightStrobe", true),
                vibrate = obj.optBoolean("vibrate", true),
                challengeType = ChallengeType.fromName(obj.optString("challengeType")),
                challengeDifficulty = ChallengeDifficulty.fromName(obj.optString("challengeDifficulty")),
                snoozePolicy = SnoozePolicy.fromName(obj.optString("snoozePolicy")),
                oneShotTriggerAtMillis = if (oneShotRaw == null || oneShotRaw == JSONObject.NULL) null else (oneShotRaw as Number).toLong(),
                snoozesUsed = obj.optInt("snoozesUsed", 0)
            )
        }
    }
}
