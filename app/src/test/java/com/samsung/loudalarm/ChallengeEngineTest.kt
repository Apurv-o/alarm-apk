package com.samsung.loudalarm

import com.samsung.loudalarm.challenge.ChallengeEngine
import com.samsung.loudalarm.challenge.ShakeTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ChallengeEngineTest {

    @Test
    fun generatedMathProblemsArePositiveAndValid() {
        val rng = Random(42)
        repeat(100) {
            val med = ChallengeEngine.generateMathProblem(hard = false, random = rng)
            assertTrue("Medium problem must be positive: ${med.expression}", med.answer > 0)
            val hard = ChallengeEngine.generateMathProblem(hard = true, random = rng)
            assertTrue("Hard problem must be positive: ${hard.expression}", hard.answer > 0)
        }
    }

    @Test
    fun shakeTrackerIgnoresGentleMovementAndDebouncesRapidSamples() {
        val tracker = ShakeTracker(targetCount = 3, dynamicAccelThreshold = 13.0f, debounceMillis = 200L)

        // Resting gravity ~9.81 m/s^2 should not count
        assertFalse(tracker.onAccelerometerSample(0f, 9.81f, 0f, 1000L))
        // Gentle tap (15 m/s^2 -> net 5.2) should not count
        assertFalse(tracker.onAccelerometerSample(0f, 15.0f, 0f, 1100L))
        assertEquals(0, tracker.currentCount)

        // Strong shake (28 m/s^2 -> net 18.2) counts
        assertTrue(tracker.onAccelerometerSample(28.0f, 0f, 0f, 1200L))
        // Sample 50ms later is debounced
        assertFalse(tracker.onAccelerometerSample(28.0f, 0f, 0f, 1250L))
        assertEquals(1, tracker.currentCount)

        // Two more valid shakes complete challenge
        assertTrue(tracker.onAccelerometerSample(0f, 26.0f, 0f, 1450L))
        assertTrue(tracker.onAccelerometerSample(0f, 0f, 29.0f, 1700L))
        assertTrue(tracker.isComplete)
        assertEquals(3, tracker.currentCount)
    }
}
