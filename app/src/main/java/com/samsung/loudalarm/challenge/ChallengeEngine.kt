package com.samsung.loudalarm.challenge

import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random

data class MathProblem(
    val expression: String,
    val answer: Int
)

object ChallengeEngine {

    fun generateMathProblem(hard: Boolean, random: Random = Random.Default): MathProblem {
        return if (!hard) {
            val pattern = random.nextInt(3)
            when (pattern) {
                0 -> {
                    val a = random.nextInt(14, 48)
                    val b = random.nextInt(15, 49)
                    MathProblem("$a + $b = ?", a + b)
                }
                1 -> {
                    val a = random.nextInt(6, 15)
                    val b = random.nextInt(4, 10)
                    val c = random.nextInt(5, 25)
                    MathProblem("$a × $b + $c = ?", a * b + c)
                }
                else -> {
                    val a = random.nextInt(45, 99)
                    val b = random.nextInt(14, 39)
                    MathProblem("$a − $b = ?", a - b)
                }
            }
        } else {
            val pattern = random.nextInt(2)
            if (pattern == 0) {
                val a = random.nextInt(12, 26)
                val b = random.nextInt(6, 13)
                val c = random.nextInt(15, 59)
                MathProblem("$a × $b + $c = ?", a * b + c)
            } else {
                val a = random.nextInt(14, 28)
                val b = random.nextInt(6, 12)
                val c = random.nextInt(12, 45)
                MathProblem("$a × $b − $c = ?", a * b - c)
            }
        }
    }
}

class ShakeTracker(
    val targetCount: Int,
    private val dynamicAccelThreshold: Float = 13.0f,
    private val debounceMillis: Long = 170L
) {
    var currentCount: Int = 0
        private set

    private var lastShakeTimeMillis: Long = 0L

    val isComplete: Boolean
        get() = currentCount >= targetCount

    fun onAccelerometerSample(x: Float, y: Float, z: Float, nowMillis: Long): Boolean {
        if (isComplete) return false
        val magnitude = sqrt((x * x + y * y + z * z).toDouble()).toFloat()
        val netDynamic = abs(magnitude - GRAVITY_EARTH)
        if (netDynamic >= dynamicAccelThreshold && (nowMillis - lastShakeTimeMillis) >= debounceMillis) {
            lastShakeTimeMillis = nowMillis
            currentCount++
            return true
        }
        return false
    }

    companion object {
        private const val GRAVITY_EARTH = 9.80665f
    }
}
