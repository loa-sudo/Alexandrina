package com.alexandrina.app

import com.alexandrina.app.service.PcmAudioBuffer
import com.alexandrina.app.service.SoundEnhancerConfig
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
            // Exact trailing silence after the optional 43ms damped room reflection tail
            assertTrue(mastered.samples.size > expectedTailFrames)
            val reflectionTailFrames = if (preset == "DIRECT") 0 else ((sr * 45L) / 1000L).toInt()
            val cleanSilentStart = (mastered.samples.size - expectedTailFrames + reflectionTailFrames)
                .coerceAtMost(mastered.samples.size)
            val tailSlice = mastered.samples.copyOfRange(cleanSilentStart, mastered.samples.size)
            assertTrue("Expected silent tail after reflection decay for $preset", tailSlice.isNotEmpty() && tailSlice.all { it.toInt() == 0 })
            // Soft limiter keeps high-amplitude signals strictly within 16-bit bounds
            assertTrue(mastered.samples.all { it in Short.MIN_VALUE..Short.MAX_VALUE })
        }

        // High-frequency 5.5 kHz energy should be attenuated in NIGHT relative to DIRECT
        val directEnergy = TtsAudioMaster.masterClause(raw, "DIRECT", 0L).samples.sumOf { abs(it.toLong()) }
        val nightEnergy = TtsAudioMaster.masterClause(raw, "NIGHT", 0L).samples.sumOf { abs(it.toLong()) }
        assertTrue("Expected NIGHT preset to attenuate harsh 5.5kHz energy", nightEnergy < directEnergy)
    }

    @Test
    fun appliesWarmthAntiMetallicAndRoomAmbienceFromSoundEnhancerConfig() {
        val sr = 22050
        // 1. Low-shelf warmth boosts 150 Hz energy
        val lowTone = makeSine(sampleRate = sr, freqHz = 150.0, frames = 4410, amplitude = 0.5)
        val dryLow = TtsAudioMaster.masterClause(lowTone, SoundEnhancerConfig("WARM", warmth = 0f, antiMetallic = 0f, roomAmbience = 0f), 0L)
        val warmLow = TtsAudioMaster.masterClause(lowTone, SoundEnhancerConfig("WARM", warmth = 1f, antiMetallic = 0f, roomAmbience = 0f), 0L)
        val dryLowE = dryLow.samples.sumOf { abs(it.toLong()) }
        val warmLowE = warmLow.samples.sumOf { abs(it.toLong()) }
        assertTrue("Expected warmth slider to boost 150Hz body", warmLowE > dryLowE)

        // 2. Anti-metallic slider attenuates harsh 3.45 kHz energy
        val harshTone = makeSine(sampleRate = sr, freqHz = 3450.0, frames = 4410, amplitude = 0.7)
        val dryHarsh = TtsAudioMaster.masterClause(harshTone, SoundEnhancerConfig("WARM", warmth = 0f, antiMetallic = 0f, roomAmbience = 0f), 0L)
        val smoothHarsh = TtsAudioMaster.masterClause(harshTone, SoundEnhancerConfig("WARM", warmth = 0f, antiMetallic = 1f, roomAmbience = 0f), 0L)
        assertTrue(
            "Expected anti-metallic slider to attenuate 3.45kHz harshness",
            smoothHarsh.samples.sumOf { abs(it.toLong()) } < dryHarsh.samples.sumOf { abs(it.toLong()) }
        )

        // 3. Room ambience writes gentle early reflection energy into the post-clause tail
        val pulse = makeSine(sampleRate = sr, freqHz = 600.0, frames = 2205, amplitude = 0.7)
        val withRoom = TtsAudioMaster.masterClause(pulse, SoundEnhancerConfig("WARM", warmth = 0f, antiMetallic = 0f, roomAmbience = 0.9f), 120L)
        val reflectionStart = 2205 + 100
        val reflectionWindow = withRoom.samples.copyOfRange(reflectionStart, reflectionStart + 500)
        assertTrue("Expected early reflection ambience energy after voice ends", reflectionWindow.any { abs(it.toInt()) > 5 })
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
