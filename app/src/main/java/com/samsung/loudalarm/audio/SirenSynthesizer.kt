package com.samsung.loudalarm.audio

import com.samsung.loudalarm.model.SirenType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.tanh

object SirenSynthesizer {

    const val SAMPLE_RATE = 44_100

    fun generateLoopPcm16(type: SirenType): ShortArray {
        return when (type) {
            SirenType.NUCLEAR_SIREN -> generateNuclearSiren()
            SirenType.KLAXON_HORN -> generateKlaxonHorn()
            SirenType.PIEZO_BUZZER -> generatePiezoBuzzer()
            SirenType.EMERGENCY_ALERT -> generateEmergencyAlert()
            SirenType.CHAOS_CYCLE -> generateChaosCycle()
        }
    }

    fun pcm16ToByteArray(samples: ShortArray): ByteArray {
        val out = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val s = samples[i].toInt()
            out[i * 2] = (s and 0xFF).toByte()
            out[i * 2 + 1] = ((s ushr 8) and 0xFF).toByte()
        }
        return out
    }

    fun softClipSample(raw: Double): Short {
        val limited = tanh(raw * 2.1) * 32_200.0
        return limited.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
    }

    private fun generateNuclearSiren(): ShortArray {
        val durationSec = 4.0
        val total = (SAMPLE_RATE * durationSec).toInt()
        val out = ShortArray(total)
        var phase1 = 0.0
        var phase2 = 0.0

        for (i in 0 until total) {
            val t = i.toDouble() / SAMPLE_RATE
            // Smooth triangle sweep between 760 Hz and 2750 Hz
            val sweepPos = (t % 2.0)
            val norm = if (sweepPos < 1.0) sweepPos else (2.0 - sweepPos)
            val freq = 760.0 + norm * 1990.0
            phase1 += 2.0 * PI * freq / SAMPLE_RATE
            phase2 += 2.0 * PI * (freq * 1.5) / SAMPLE_RATE

            // Rich harmonic waveform targeting phone speaker efficiency band
            val wave = 0.65 * sin(phase1) + 0.30 * sin(2.0 * phase1) + 0.25 * sin(phase2)
            // Urgent amplitude pulse at 6 Hz
            val pulse = 0.78 + 0.22 * sin(2.0 * PI * 6.0 * t)
            out[i] = softClipSample(wave * pulse * 1.25)
        }
        return out
    }

    private fun generateKlaxonHorn(): ShortArray {
        val durationSec = 2.0
        val total = (SAMPLE_RATE * durationSec).toInt()
        val out = ShortArray(total)

        for (i in 0 until total) {
            val t = i.toDouble() / SAMPLE_RATE
            // 3 harsh horn blasts followed by brief gap
            val on = (t < 0.36) || (t in 0.48..0.84) || (t in 0.96..1.45)
            if (!on) {
                out[i] = 0
                continue
            }
            // Dissonant harmonic stack in 1.3–3.2 kHz phone speaker sweet spot
            val f1 = sin(2.0 * PI * 1380.0 * t)
            val f2 = sin(2.0 * PI * 2070.0 * t)
            val f3 = sin(2.0 * PI * 2760.0 * t)
            val buzz = if (sin(2.0 * PI * 690.0 * t) >= 0.0) 0.45 else -0.45
            val combined = 0.45 * f1 + 0.40 * f2 + 0.30 * f3 + buzz
            out[i] = softClipSample(combined * 1.35)
        }
        return out
    }

    private fun generatePiezoBuzzer(): ShortArray {
        val durationSec = 1.2
        val total = (SAMPLE_RATE * durationSec).toInt()
        val out = ShortArray(total)

        for (i in 0 until total) {
            val t = i.toDouble() / SAMPLE_RATE
            val slot = (t / 0.075).toInt()
            if (slot % 2 == 1 && slot > 11) {
                out[i] = 0
                continue
            }
            val freq = if (slot % 2 == 0) 2650.0 else 3350.0
            val square = if (sin(2.0 * PI * freq * t) >= 0.0) 1.0 else -1.0
            val overtone = sin(2.0 * PI * (freq * 1.25) * t) * 0.35
            out[i] = softClipSample((square * 0.85 + overtone) * 1.3)
        }
        return out
    }

    private fun generateEmergencyAlert(): ShortArray {
        val durationSec = 2.4
        val total = (SAMPLE_RATE * durationSec).toInt()
        val out = ShortArray(total)
        var phase = 0.0

        for (i in 0 until total) {
            val t = i.toDouble() / SAMPLE_RATE
            val sample = if (t < 1.2) {
                // Rapid rising chirps (4 chirps in 1.2s)
                val local = t % 0.30
                if (local > 0.24) {
                    0.0
                } else {
                    val freq = 1650.0 + (local / 0.24) * 1750.0
                    phase += 2.0 * PI * freq / SAMPLE_RATE
                    sin(phase) + 0.4 * sin(2.0 * phase)
                }
            } else if (t < 2.1) {
                // Dual-tone emergency broadcast style
                val a = sin(2.0 * PI * 1850.0 * t)
                val b = sin(2.0 * PI * 2420.0 * t)
                (a + b) * 0.85
            } else {
                0.0
            }
            out[i] = softClipSample(sample * 1.3)
        }
        return out
    }

    private fun generateChaosCycle(): ShortArray {
        // Combine segments from multiple distinct acoustic patterns so the brain can't tune it out
        val klaxon = generateKlaxonHorn()
        val piezo = generatePiezoBuzzer()
        val emergency = generateEmergencyAlert()
        val dive = ShortArray(SAMPLE_RATE * 2)
        var phase = 0.0
        for (i in dive.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            val local = t % 0.5
            val freq = 3200.0 - (local / 0.5) * 2100.0
            phase += 2.0 * PI * freq / SAMPLE_RATE
            val raw = 0.8 * sin(phase) + 0.4 * (if (sin(phase) >= 0) 1.0 else -1.0)
            dive[i] = softClipSample(raw * 1.3)
        }

        val combined = ShortArray(klaxon.size + piezo.size + emergency.size + dive.size)
        var pos = 0
        klaxon.copyInto(combined, pos); pos += klaxon.size
        piezo.copyInto(combined, pos); pos += piezo.size
        emergency.copyInto(combined, pos); pos += emergency.size
        dive.copyInto(combined, pos)
        return combined
    }
}
