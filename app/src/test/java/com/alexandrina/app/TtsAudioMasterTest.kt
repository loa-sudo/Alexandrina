package com.alexandrina.app

import com.alexandrina.app.service.PcmAudioBuffer
import com.alexandrina.app.service.TtsAudioMaster
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

class TtsAudioMasterTest {

    private fun makeSine(sampleRate: Int, freqHz: Double, frames: Int, amplitude: Double = 0.9): PcmAudioBuffer {
        val samples = ShortArray(frames) { i ->
            (sin(2.0 * PI * freqHz * i / sampleRate) * amplitude * 32767.0).roundToInt().toShort()
        }
        return PcmAudioBuffer(samples = samples, sampleRate = sampleRate, channels = 1)
    }

    @Test
    fun roundTripsWavEncodingAndDecoding() {
        val original = makeSine(sampleRate = 22050, freqHz = 440.0, frames = 2205, amplitude = 0.5)
        val wav = TtsAudioMaster.encodeWavBytes(original)
        val decoded = TtsAudioMaster.decodeWavBytes(wav)
        assertNotNull(decoded)
        assertEquals(original.sampleRate, decoded!!.sampleRate)
        assertEquals(original.channels, decoded.channels)
        assertEquals(original.samples.size, decoded.samples.size)
        assertEquals(original.samples[100], decoded.samples[100])
    }

    @Test
    fun mastersWarmNightClearAndDirectPresetsWithFadesAndSilenceTail() {
        val sr = 22050
        val raw = makeSine(sampleRate = sr, freqHz = 5500.0, frames = 4410, amplitude = 0.98)
        val silenceTailMs = 150L
        val expectedTailFrames = ((sr * silenceTailMs) / 1000L).toInt()

        for (preset in listOf("WARM", "NIGHT", "CLEAR", "DIRECT")) {
            val mastered = TtsAudioMaster.masterClause(raw, preset, silenceTailMs)
            assertEquals(sr, mastered.sampleRate)
            assertEquals(1, mastered.channels)
            // Cosine fade-in starts near zero (no digital pop)
            assertTrue("Expected fade-in near zero for $preset", abs(mastered.samples.first().toInt()) < 50)
            // Exact trailing zero samples for breathing room
            assertTrue(mastered.samples.size > expectedTailFrames)
            val tailSlice = mastered.samples.copyOfRange(mastered.samples.size - expectedTailFrames, mastered.samples.size)
            assertTrue("Expected silent tail for $preset", tailSlice.all { it.toInt() == 0 })
            // Soft limiter keeps high-amplitude signals strictly within 16-bit bounds
            assertTrue(mastered.samples.all { it in Short.MIN_VALUE..Short.MAX_VALUE })
        }

        // High-frequency 5.5 kHz energy should be attenuated in NIGHT relative to DIRECT
        val directEnergy = TtsAudioMaster.masterClause(raw, "DIRECT", 0L).samples.sumOf { abs(it.toLong()) }
        val nightEnergy = TtsAudioMaster.masterClause(raw, "NIGHT", 0L).samples.sumOf { abs(it.toLong()) }
        assertTrue("Expected NIGHT preset to attenuate harsh 5.5kHz energy", nightEnergy < directEnergy)
    }

    @Test
    fun concatenatesClauseBuffersAccurately() {
        val a = makeSine(22050, 300.0, 500, 0.4)
        val b = makeSine(22050, 500.0, 700, 0.4)
        val merged = TtsAudioMaster.concatBuffers(listOf(a, b))
        assertNotNull(merged)
        assertEquals(1200, merged!!.samples.size)
        assertEquals(a.samples[50], merged.samples[50])
        assertEquals(b.samples[50], merged.samples[550])
    }
}
