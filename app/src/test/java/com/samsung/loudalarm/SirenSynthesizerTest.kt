package com.samsung.loudalarm

import com.samsung.loudalarm.audio.SirenSynthesizer
import com.samsung.loudalarm.model.SirenType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SirenSynthesizerTest {

    @Test
    fun allSirenTypesGenerateLoudBoundedPcm16Loops() {
        SirenType.entries.forEach { siren ->
            val samples = SirenSynthesizer.generateLoopPcm16(siren)
            assertTrue("${siren.name} must contain at least 1s of audio", samples.size >= SirenSynthesizer.SAMPLE_RATE)

            var maxAbs = 0
            var energySum = 0.0
            for (s in samples) {
                val a = abs(s.toInt())
                if (a > maxAbs) maxAbs = a
                energySum += s.toDouble() * s.toDouble()
            }
            val rms = kotlin.math.sqrt(energySum / samples.size)
            assertTrue("${siren.name} peak amplitude should be high ($maxAbs)", maxAbs > 20_000)
            assertTrue("${siren.name} RMS energy should be high ($rms)", rms > 8_000.0)

            val bytes = SirenSynthesizer.pcm16ToByteArray(samples)
            assertEquals(samples.size * 2, bytes.size)
        }
    }
}
