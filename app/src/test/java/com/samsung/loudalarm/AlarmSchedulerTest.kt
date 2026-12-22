package com.samsung.loudalarm

import com.samsung.loudalarm.model.AlarmItem
import com.samsung.loudalarm.model.BoostLevel
import com.samsung.loudalarm.model.ChallengeDifficulty
import com.samsung.loudalarm.model.ChallengeType
import com.samsung.loudalarm.model.SirenType
import com.samsung.loudalarm.model.SnoozePolicy
import com.samsung.loudalarm.scheduler.AlarmScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class AlarmSchedulerTest {

    private val utc = TimeZone.getTimeZone("UTC")

    private fun utcTime(year: Int, monthZeroBased: Int, day: Int, hour: Int, minute: Int): Long {
        return Calendar.getInstance(utc).apply {
            set(year, monthZeroBased, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun oneShotAlarmLaterTodaySchedulesSameDay() {
        val now = utcTime(2026, Calendar.DECEMBER, 22, 6, 0)
        val alarm = AlarmItem(id = 1, hour = 7, minute = 30)
        val trigger = AlarmScheduler.computeNextTriggerMillis(alarm, now, utc)
        assertEquals(utcTime(2026, Calendar.DECEMBER, 22, 7, 30), trigger)
    }

    @Test
    fun oneShotAlarmPassedTodaySchedulesTomorrow() {
        val now = utcTime(2026, Calendar.DECEMBER, 22, 8, 0)
        val alarm = AlarmItem(id = 1, hour = 7, minute = 30)
        val trigger = AlarmScheduler.computeNextTriggerMillis(alarm, now, utc)
        assertEquals(utcTime(2026, Calendar.DECEMBER, 23, 7, 30), trigger)
    }

    @Test
    fun repeatingAlarmFindsNextMatchingDayOfWeek() {
        // 2026-12-22 is Tuesday
        val now = utcTime(2026, Calendar.DECEMBER, 22, 9, 0)
        val alarm = AlarmItem(
            id = 2,
            hour = 6,
            minute = 30,
            repeatDays = setOf(Calendar.THURSDAY, Calendar.SATURDAY)
        )
        val trigger = AlarmScheduler.computeNextTriggerMillis(alarm, now, utc)
        assertEquals(utcTime(2026, Calendar.DECEMBER, 24, 6, 30), trigger)
    }

    @Test
    fun explicitOneShotTimestampTakesPriorityWhenFuture() {
        val now = 1_700_000_000_000L
        val target = now + 15 * 60_000L
        val alarm = AlarmItem(id = 3, hour = 6, minute = 0, oneShotTriggerAtMillis = target)
        assertEquals(target, AlarmScheduler.computeNextTriggerMillis(alarm, now, utc))
    }

    @Test
    fun alarmItemJsonRoundTripPreservesAllFields() {
        val original = AlarmItem(
            id = 105,
            hour = 5,
            minute = 45,
            label = "Flight Wakeup",
            enabled = true,
            repeatDays = setOf(Calendar.MONDAY, Calendar.WEDNESDAY),
            sirenType = SirenType.CHAOS_CYCLE,
            customAudioUri = "content://media/audio/42",
            customAudioName = "siren.mp3",
            boostLevel = BoostLevel.OVERDRIVE,
            forceMaxVolume = true,
            forceSpeaker = true,
            flashlightStrobe = false,
            vibrate = true,
            challengeType = ChallengeType.MATH_AND_SHAKE,
            challengeDifficulty = ChallengeDifficulty.HARD,
            snoozePolicy = SnoozePolicy.NO_SNOOZE,
            oneShotTriggerAtMillis = 1_800_000_000_000L,
            snoozesUsed = 1
        )
        val parsed = AlarmItem.fromJson(original.toJson())
        assertEquals(original, parsed)
    }

    @Test
    fun durationFormattingIsHumanReadable() {
        val now = 1_000_000L
        assertEquals("less than 1 min", AlarmScheduler.formatDurationUntil(now + 10_000L, now))
        assertEquals("1h 30m", AlarmScheduler.formatDurationUntil(now + 90 * 60_000L, now))
        assertTrue(AlarmScheduler.formatDurationUntil(now + 26 * 3600_000L, now).startsWith("1d "))
    }
}
