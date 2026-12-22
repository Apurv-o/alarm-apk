package com.samsung.loudalarm.audio

import com.samsung.loudalarm.model.SirenType
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.tanh

object SirenSynthesizer {

    const val SAMPLE_RATE = 44_100

    fun generateLoopPcm16(type: SirenType): ShortArray {
        return when (type) {
            SirenType.OVERDRIVE_SIREN -> generateOverdriveSiren()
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

    /**
     * Converts mono PCM-16 loop into stereo interleaved PCM-16 bytes
     * so Samsung dual stereo speakers (earpiece + bottom speaker) both run at full power.
     */
    fun monoToStereoByteArray(samples: ShortArray): ByteArray {
        val out = ByteArray(samples.size * 4)
        for (i in samples.indices) {
            val s = samples[i].toInt()
            val lo = (s and 0xFF).toByte()
            val hi = ((s ushr 8) and 0xFF).toByte()
            val base = i * 4
            out[base] = lo
            out[base + 1] = hi
            out[base + 2] = lo
            out[base + 3] = hi
        }
        return out
    }

    fun softClipSample(raw: Double): Short {
        // High-drive soft saturation pushes RMS loudness near square-wave ceiling without harsh wrap clipping
        val limited = tanh(raw * 4.2) * 32_700.0
        return limited.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
    }

    private fun generateOverdriveSiren(): ShortArray {
        val durationSec = 2.0
        val total = (SAMPLE_RATE * durationSec).toInt()
        val out = ShortArray(total)
        var phase1 = 0.0
        var phase2 = 0.0

        for (i in 0 until total) {
            val t = i.toDouble() / SAMPLE_RATE
            val sweepPos = t % 1.0
            val norm = if (sweepPos < 0.5) sweepPos * 2.0 else (1.0 - sweepPos) * 2.0
            val freq = 1150.0 + norm * 2250.0
            phase1 += 2.0 * PI * freq / SAMPLE_RATE
            phase2 += 2.0 * PI * (freq * 1.498) / SAMPLE_RATE

            val sq1 = if (sin(phase1) >= 0.0) 1.0 else -1.0
            val sq2 = if (sin(phase2) >= 0.0) 0.7 else -0.7
            val flutter = 0.90 + 0.10 * (if (sin(2.0 * PI * 10.0 * t) >= 0.0) 1.0 else -1.0)
            out[i] = softClipSample((sq1 + sq2 + 0.45 * sin(2.0 * phase1)) * flutter * 1.4)
        }
        return out
    }

    private fun generateNuclearSiren(): ShortArray {
        val durationSec = 3.0
        val total = (SAMPLE_RATE * durationSec).toInt()
        val out = ShortArray(total)
        var phase1 = 0.0
        var phase2 = 0.0

        for (i in 0 until total) {
            val t = i.toDouble() / SAMPLE_RATE
            val sweepPos = t % 1.5
            val norm = if (sweepPos < 0.75) sweepPos / 0.75 else (1.5 - sweepPos) / 0.75
            val freq = 950.0 + norm * 2250.0
            phase1 += 2.0 * PI * freq / SAMPLE_RATE
            phase2 += 2.0 * PI * (freq * 1.5) / SAMPLE_RATE

            val sq = if (sin(phase1) >= 0.0) 0.75 else -0.75
            val wave = sq + 0.45 * sin(phase1) + 0.35 * sin(2.0 * phase1) + 0.35 * sin(phase2)
            val pulse = 0.88 + 0.12 * sin(2.0 * PI * 7.5 * t)
            out[i] = softClipSample(wave * pulse * 1.5)
        }
        return out
    }

    private fun generateKlaxonHorn(): ShortArray {
        val durationSec = 1.6
        val total = (SAMPLE_RATE * durationSec).toInt()
        val out = ShortArray(total)

        for (i in 0 until total) {
            val t = i.toDouble() / SAMPLE_RATE
            // Tight 3-blast cycle with minimal silent breathers for maximum RMS power
            val on = (t < 0.42) || (t in 0.49..0.91) || (t in 0.98..1.48)
            if (!on) {
                out[i] = 0
                continue
            }
            val f1 = sin(2.0 * PI * 1420.0 * t)
            val f2 = sin(2.0 * PI * 2130.0 * t)
            val f3 = sin(2.0 * PI * 2840.0 * t)
            val buzz = if (sin(2.0 * PI * 710.0 * t) >= 0.0) 0.80 else -0.80
            val combined = 0.55 * f1 + 0.50 * f2 + 0.45 * f3 + buzz
            out[i] = softClipSample(combined * 1.6)
        }
        return out
    }

    private fun generatePiezoBuzzer(): ShortArray {
        val durationSec = 1.0
        val total = (SAMPLE_RATE * durationSec).toInt()
        val out = ShortArray(total)

        for (i in 0 until total) {
            val t = i.toDouble() / SAMPLE_RATE
            val slot = (t / 0.0625).toInt()
            if (slot == 15) {
                out[i] = 0
                continue
            }
            val freq = if (slot % 2 == 0) 2680.0 else 3380.0
            val square = if (sin(2.0 * PI * freq * t) >= 0.0) 1.0 else -1.0
            val overtone = if (sin(2.0 * PI * (freq * 1.25) * t) >= 0.0) 0.45 else -0.45
            out[i] = softClipSample((square + overtone) * 1.6)
        }
        return out
    }

    private fun generateEmergencyAlert(): ShortArray {
        val durationSec = 2.0
        val total = (SAMPLE_RATE * durationSec).toInt()
        val out = ShortArray(total)
        var phase = 0.0

        for (i in 0 until total) {
            val t = i.toDouble() / SAMPLE_RATE
            val sample = if (t < 1.0) {
                val local = t % 0.25
                if (local > 0.21) {
                    0.0
                } else {
                    val freq = 1700.0 + (local / 0.21) * 1850.0
                    phase += 2.0 * PI * freq / SAMPLE_RATE
                    val sq = if (sin(phase) >= 0.0) 0.85 else -0.85
                    sq + 0.55 * sin(2.0 * phase)
                }
            } else if (t < 1.90) {
                val a = if (sin(2.0 * PI * 1880.0 * t) >= 0.0) 0.85 else -0.85
                val b = sin(2.0 * PI * 2460.0 * t) * 0.85
                a + b
            } else {
                0.0
            }
            out[i] = softClipSample(sample * 1.55)
        }
        return out
    }

    private fun generateChaosCycle(): ShortArray {
        val overdrive = generateOverdriveSiren()
        val klaxon = generateKlaxonHorn()
        val piezo = generatePiezoBuzzer()
        val emergency = generateEmergencyAlert()

        val combined = ShortArray(overdrive.size + klaxon.size + piezo.size + emergency.size)
        var pos = 0
        overdrive.copyInto(combined, pos); pos += overdrive.size
        klaxon.copyInto(combined, pos); pos += klaxon.size
        piezo.copyInto(combined, pos); pos += piezo.size
        emergency.copyInto(combined, pos)
        return combined
    }
}
