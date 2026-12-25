package com.alexandrina.app.service

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

data class PcmAudioBuffer(
    val samples: ShortArray,
    val sampleRate: Int,
    val channels: Int
)

/**
 * Intuitive 4-parameter sound enhancer configuration mapped from the 3 quick profiles
 * (Cálido, Noche, Nítido) or fine-tuned by the user in "Mejorar sonido".
 */
data class SoundEnhancerConfig(
    val preset: String = "WARM",
    val warmth: Float = 0.62f,        // 0..1 -> low-shelf body around 185 Hz
    val antiMetallic: Float = 0.65f,  // 0..1 -> notch 3.45 kHz + high-shelf de-esser 4.5 kHz
    val roomAmbience: Float = 0.25f   // 0..1 -> warm damped early reflections (17/29/43 ms)
) {
    companion object {
        fun fromPreset(preset: String): SoundEnhancerConfig = when (preset.uppercase()) {
            "NIGHT" -> SoundEnhancerConfig(
                preset = "NIGHT",
                warmth = 0.55f,
                antiMetallic = 0.88f,
                roomAmbience = 0.20f
            )
            "CLEAR" -> SoundEnhancerConfig(
                preset = "CLEAR",
                warmth = 0.28f,
                antiMetallic = 0.35f,
                roomAmbience = 0.08f
            )
            "DIRECT" -> SoundEnhancerConfig(
                preset = "DIRECT",
                warmth = 0f,
                antiMetallic = 0f,
                roomAmbience = 0f
            )
            else -> SoundEnhancerConfig(
                preset = "WARM",
                warmth = 0.62f,
                antiMetallic = 0.65f,
                roomAmbience = 0.25f
            )
        }
    }
}

/**
 * Pure-Kotlin, zero-dependency acoustic mastering processor for Android & neural TTS output.
 *
 * Adds warm low-mid body, tames metallic/harsh sibilance (3.45 kHz & 4.5 kHz), gently adds
 * warm damped early-reflection room ambience so dry voices breathe naturally, trims engine
 * silence padding, applies soft limiting and click-free fades, and pads exact pauses.
 */
object TtsAudioMaster {
    private const val SILENCE_THRESHOLD = 18
    private const val TRIM_MARGIN_MS = 12L
    private const val FADE_IN_MS = 10L
    private const val FADE_OUT_MS = 14L

    private class Biquad(
        private val b0: Double,
        private val b1: Double,
        private val b2: Double,
        private val a1: Double,
        private val a2: Double
    ) {
        private var z1 = 0.0
        private var z2 = 0.0

        fun process(input: Double): Double {
            val out = b0 * input + z1
            z1 = b1 * input - a1 * out + z2
            z2 = b2 * input - a2 * out
            return out
        }

        companion object {
            fun lowShelf(sampleRate: Int, freqHz: Double, gainDb: Double, slope: Double = 0.9): Biquad {
                val a = 10.0.pow(gainDb / 40.0)
                val w0 = 2.0 * PI * freqHz / sampleRate.coerceAtLeast(8000)
                val cosW = cos(w0)
                val sinW = sin(w0)
                val alpha = sinW / 2.0 * sqrt((a + 1.0 / a) * (1.0 / slope - 1.0) + 2.0)
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha

                val b0 = a * ((a + 1.0) - (a - 1.0) * cosW + twoSqrtAAlpha)
                val b1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosW)
                val b2 = a * ((a + 1.0) - (a - 1.0) * cosW - twoSqrtAAlpha)
                val a0 = (a + 1.0) + (a - 1.0) * cosW + twoSqrtAAlpha
                val a1 = -2.0 * ((a - 1.0) + (a + 1.0) * cosW)
                val a2 = (a + 1.0) + (a - 1.0) * cosW - twoSqrtAAlpha
                return Biquad(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
            }

            fun highShelf(sampleRate: Int, freqHz: Double, gainDb: Double, slope: Double = 0.9): Biquad {
                val a = 10.0.pow(gainDb / 40.0)
                val w0 = 2.0 * PI * freqHz / sampleRate.coerceAtLeast(8000)
                val cosW = cos(w0)
                val sinW = sin(w0)
                val alpha = sinW / 2.0 * sqrt((a + 1.0 / a) * (1.0 / slope - 1.0) + 2.0)
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha

                val b0 = a * ((a + 1.0) + (a - 1.0) * cosW + twoSqrtAAlpha)
                val b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW)
                val b2 = a * ((a + 1.0) + (a - 1.0) * cosW - twoSqrtAAlpha)
                val a0 = (a + 1.0) - (a - 1.0) * cosW + twoSqrtAAlpha
                val a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosW)
                val a2 = (a + 1.0) - (a - 1.0) * cosW - twoSqrtAAlpha
                return Biquad(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
            }

            fun peaking(sampleRate: Int, freqHz: Double, gainDb: Double, q: Double = 1.0): Biquad {
                val a = 10.0.pow(gainDb / 40.0)
                val w0 = 2.0 * PI * freqHz / sampleRate.coerceAtLeast(8000)
                val cosW = cos(w0)
                val alpha = sin(w0) / (2.0 * q)

                val b0 = 1.0 + alpha * a
                val b1 = -2.0 * cosW
                val b2 = 1.0 - alpha * a
                val a0 = 1.0 + alpha / a
                val a1 = -2.0 * cosW
                val a2 = 1.0 - alpha / a
                return Biquad(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
            }
        }
    }

    fun decodeWavFile(file: File): PcmAudioBuffer? {
        if (!file.exists() || file.length() < 44L) return null
        return runCatching { decodeWavBytes(file.readBytes()) }.getOrNull()
    }

    fun decodeWavBytes(bytes: ByteArray): PcmAudioBuffer? {
        if (bytes.size < 44) return null
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

        if (bytes[0] != 'R'.code.toByte() || bytes[1] != 'I'.code.toByte() ||
            bytes[2] != 'F'.code.toByte() || bytes[3] != 'F'.code.toByte()
        ) return null
        if (bytes[8] != 'W'.code.toByte() || bytes[9] != 'A'.code.toByte() ||
            bytes[10] != 'V'.code.toByte() || bytes[11] != 'E'.code.toByte()
        ) return null

        var audioFormat = 0
        var channels = 1
        var sampleRate = 22050
        var bitsPerSample = 16
        var dataOffset = -1
        var dataSize = 0

        var pos = 12
        while (pos + 8 <= bytes.size) {
            val chunkId = String(bytes, pos, 4, Charsets.US_ASCII)
            val chunkSize = bb.getInt(pos + 4).coerceAtLeast(0)
            val contentPos = pos + 8
            if (chunkId == "fmt " && contentPos + 16 <= bytes.size) {
                audioFormat = bb.getShort(contentPos).toInt() and 0xFFFF
                channels = (bb.getShort(contentPos + 2).toInt() and 0xFFFF).coerceIn(1, 2)
                sampleRate = bb.getInt(contentPos + 4).coerceIn(8000, 96000)
                bitsPerSample = bb.getShort(contentPos + 14).toInt() and 0xFFFF
            } else if (chunkId == "data") {
                dataOffset = contentPos
                dataSize = minOf(chunkSize, bytes.size - contentPos).coerceAtLeast(0)
                break
            }
            val paddedSize = chunkSize + (chunkSize and 1)
            if (paddedSize < 0) break
            pos = contentPos + paddedSize
        }

        if (dataOffset < 0 || dataSize <= 0) return null

        val samples = when {
            audioFormat == 1 && bitsPerSample == 16 -> {
                val count = dataSize / 2
                if (count == 0) return null
                ShortArray(count) { i -> bb.getShort(dataOffset + i * 2) }
            }
            audioFormat == 1 && bitsPerSample == 8 -> {
                ShortArray(dataSize) { i ->
                    val unsigned = bytes[dataOffset + i].toInt() and 0xFF
                    ((unsigned - 128) shl 8).toShort()
                }
            }
            audioFormat == 3 && bitsPerSample == 32 -> {
                val count = dataSize / 4
                if (count == 0) return null
                ShortArray(count) { i ->
                    val f = bb.getFloat(dataOffset + i * 4).coerceIn(-1f, 1f)
                    (f * 32767f).roundToInt().toShort()
                }
            }
            else -> return null
        }

        return PcmAudioBuffer(samples = samples, sampleRate = sampleRate, channels = channels)
    }

    fun encodeWavBytes(buffer: PcmAudioBuffer): ByteArray {
        val dataBytes = buffer.samples.size * 2
        val totalSize = 44 + dataBytes
        val out = ByteArray(totalSize)
        val bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)

        bb.put("RIFF".toByteArray(Charsets.US_ASCII))
        bb.putInt(36 + dataBytes)
        bb.put("WAVE".toByteArray(Charsets.US_ASCII))
        bb.put("fmt ".toByteArray(Charsets.US_ASCII))
        bb.putInt(16)
        bb.putShort(1) // PCM
        bb.putShort(buffer.channels.toShort())
        bb.putInt(buffer.sampleRate)
        val byteRate = buffer.sampleRate * buffer.channels * 2
        bb.putInt(byteRate)
        bb.putShort((buffer.channels * 2).toShort())
        bb.putShort(16)
        bb.put("data".toByteArray(Charsets.US_ASCII))
        bb.putInt(dataBytes)
        for (s in buffer.samples) {
            bb.putShort(s)
        }
        return out
    }

    /**
     * Backward-compatible preset-only mastering overload.
     */
    fun masterClause(
        buffer: PcmAudioBuffer,
        preset: String,
        postSilenceMs: Long
    ): PcmAudioBuffer = masterClause(
        buffer = buffer,
        config = SoundEnhancerConfig.fromPreset(preset),
        postSilenceMs = postSilenceMs
    )

    /**
     * Full 4-control mastering pipeline: warmth low-shelf, anti-metallic notch + de-esser,
     * optional clarity boost, warm damped early-reflection room ambience, soft limiter, and fades.
     */
    fun masterClause(
        buffer: PcmAudioBuffer,
        config: SoundEnhancerConfig,
        postSilenceMs: Long
    ): PcmAudioBuffer {
        val ch = buffer.channels.coerceIn(1, 2)
        val sr = buffer.sampleRate.coerceIn(8000, 96000)
        val src = buffer.samples
        val totalFrames = src.size / ch
        if (totalFrames == 0) return buffer

        val warmth = config.warmth.coerceIn(0f, 1f).toDouble()
        val antiMetallic = config.antiMetallic.coerceIn(0f, 1f).toDouble()
        val room = config.roomAmbience.coerceIn(0f, 1f).toDouble()
        val isDirect = config.preset.equals("DIRECT", ignoreCase = true)

        // 1. Trim excessive engine leading/trailing digital silence while keeping 12ms breath margin
        val marginFrames = ((sr * TRIM_MARGIN_MS) / 1000L).toInt()
        var firstFrame = 0
        while (firstFrame < totalFrames) {
            var loud = false
            for (c in 0 until ch) {
                if (abs(src[firstFrame * ch + c].toInt()) >= SILENCE_THRESHOLD) {
                    loud = true
                    break
                }
            }
            if (loud) break
            firstFrame++
        }
        var lastFrame = totalFrames - 1
        while (lastFrame > firstFrame) {
            var loud = false
            for (c in 0 until ch) {
                if (abs(src[lastFrame * ch + c].toInt()) >= SILENCE_THRESHOLD) {
                    loud = true
                    break
                }
            }
            if (loud) break
            lastFrame--
        }
        val trimStart = if (firstFrame >= totalFrames) 0 else (firstFrame - marginFrames).coerceAtLeast(0)
        val trimEnd = if (firstFrame >= totalFrames) totalFrames - 1 else (lastFrame + marginFrames).coerceAtMost(totalFrames - 1)
        val voicedFrames = (trimEnd - trimStart + 1).coerceAtLeast(1)

        // Short tail only when room ambience is active so reflections decay smoothly into the pause
        val tailFrames = if (!isDirect && room > 0.02) (sr * 43L / 1000L).toInt() else 0
        val silenceFrames = ((sr * postSilenceMs.coerceIn(0L, 2500L)) / 1000L).toInt()
        val totalOutFrames = voicedFrames + silenceFrames
        val out = ShortArray(totalOutFrames * ch)

        // 2. Build biquad chain per channel
        val warmShelf = if (!isDirect && warmth > 0.02) {
            Array(ch) { Biquad.lowShelf(sr, 185.0, warmth * 5.2) }
        } else null
        val metallicNotch = if (!isDirect && antiMetallic > 0.02) {
            Array(ch) { Biquad.peaking(sr, 3450.0, -antiMetallic * 4.4, q = 1.35) }
        } else null
        val deEsserShelf = if (!isDirect && antiMetallic > 0.02) {
            Array(ch) { Biquad.highShelf(sr, 4500.0, -antiMetallic * 7.2) }
        } else null
        val clarityPeak = if (!isDirect && config.preset.equals("CLEAR", ignoreCase = true)) {
            Array(ch) { Biquad.peaking(sr, 2300.0, +1.6, q = 1.05) }
        } else null

        val fadeInFrames = ((sr * FADE_IN_MS) / 1000L).toInt().coerceAtMost(voicedFrames / 2)
        val fadeOutFrames = ((sr * FADE_OUT_MS) / 1000L).toInt().coerceAtMost(voicedFrames / 2)

        // 3. Intermediate float buffer for EQ + fades (plus optional room reflection tail)
        val dryFrames = minOf(totalOutFrames, voicedFrames + tailFrames)
        val eqBuf = FloatArray(dryFrames * ch)
        for (i in 0 until voicedFrames) {
            val srcIdx = (trimStart + i) * ch
            var env = 1.0
            if (fadeInFrames > 0 && i < fadeInFrames) {
                env *= 0.5 * (1.0 - cos(PI * i / fadeInFrames))
            }
            val distEnd = voicedFrames - 1 - i
            if (fadeOutFrames > 0 && distEnd < fadeOutFrames) {
                env *= 0.5 * (1.0 - cos(PI * distEnd / fadeOutFrames))
            }
            for (c in 0 until ch) {
                var x = src[srcIdx + c].toDouble() / 32768.0
                if (warmShelf != null) x = warmShelf[c].process(x)
                if (metallicNotch != null) x = metallicNotch[c].process(x)
                if (deEsserShelf != null) x = deEsserShelf[c].process(x)
                if (clarityPeak != null) x = clarityPeak[c].process(x)
                eqBuf[i * ch + c] = (x * env).toFloat()
            }
        }

        // 4. Warm early-reflections room ambience (17 ms, 29 ms, 43 ms) with 1-pole low-pass at ~2.6 kHz
        val useRoom = !isDirect && room > 0.02
        val d1 = (sr * 17L / 1000L).toInt().coerceAtLeast(1)
        val d2 = (sr * 29L / 1000L).toInt().coerceAtLeast(1)
        val d3 = (sr * 43L / 1000L).toInt().coerceAtLeast(1)
        val lpAlpha = (1.0 - kotlin.math.exp(-2.0 * PI * 2600.0 / sr)).coerceIn(0.05, 0.95)
        val lpState = DoubleArray(ch)
        val wetMix = if (useRoom) room * 0.16 else 0.0

        val normFactor = 1.0 / tanh(1.08)
        for (i in 0 until dryFrames) {
            val base = i * ch
            for (c in 0 until ch) {
                var sample = eqBuf[base + c].toDouble()
                if (useRoom) {
                    val tap1 = if (i >= d1) eqBuf[(i - d1) * ch + c].toDouble() else 0.0
                    val tap2 = if (i >= d2) eqBuf[(i - d2) * ch + c].toDouble() else 0.0
                    val tap3 = if (i >= d3) eqBuf[(i - d3) * ch + c].toDouble() else 0.0
                    val reflection = tap1 * 0.50 + tap2 * 0.32 + tap3 * 0.18
                    lpState[c] += lpAlpha * (reflection - lpState[c])
                    sample += lpState[c] * wetMix
                }
                val limited = tanh(sample * 1.08) * normFactor
                out[base + c] = (limited * 32767.0).roundToInt().coerceIn(-32768, 32767).toShort()
            }
        }

        return PcmAudioBuffer(samples = out, sampleRate = sr, channels = ch)
    }

    fun concatBuffers(parts: List<PcmAudioBuffer>): PcmAudioBuffer? {
        if (parts.isEmpty()) return null
        if (parts.size == 1) return parts.first()
        val ref = parts.first()
        val targetSr = ref.sampleRate
        val targetCh = ref.channels.coerceIn(1, 2)

        val converted = parts.map { part ->
            if (part.sampleRate == targetSr && part.channels == targetCh) {
                part.samples
            } else {
                resampleAndMatchChannels(part, targetSr, targetCh)
            }
        }
        val total = converted.sumOf { it.size }
        val joined = ShortArray(total)
        var offset = 0
        for (arr in converted) {
            arr.copyInto(joined, destinationOffset = offset)
            offset += arr.size
        }
        return PcmAudioBuffer(samples = joined, sampleRate = targetSr, channels = targetCh)
    }

    private fun resampleAndMatchChannels(
        src: PcmAudioBuffer,
        targetSr: Int,
        targetCh: Int
    ): ShortArray {
        val srcCh = src.channels.coerceIn(1, 2)
        val srcFrames = src.samples.size / srcCh
        if (srcFrames == 0) return ShortArray(0)
        val ratio = src.sampleRate.toDouble() / targetSr.toDouble()
        val dstFrames = (srcFrames / ratio).roundToInt().coerceAtLeast(1)
        val out = ShortArray(dstFrames * targetCh)

        for (i in 0 until dstFrames) {
            val pos = i * ratio
            val idx0 = pos.toInt().coerceIn(0, srcFrames - 1)
            val idx1 = (idx0 + 1).coerceAtMost(srcFrames - 1)
            val frac = pos - idx0

            val mono = if (srcCh == 2) {
                val s0 = (src.samples[idx0 * 2] + src.samples[idx0 * 2 + 1]) * 0.5
                val s1 = (src.samples[idx1 * 2] + src.samples[idx1 * 2 + 1]) * 0.5
                s0 + (s1 - s0) * frac
            } else {
                val s0 = src.samples[idx0].toDouble()
                val s1 = src.samples[idx1].toDouble()
                s0 + (s1 - s0) * frac
            }
            val sample = mono.roundToInt().coerceIn(-32768, 32767).toShort()
            for (c in 0 until targetCh) {
                out[i * targetCh + c] = sample
            }
        }
        return out
    }
}
