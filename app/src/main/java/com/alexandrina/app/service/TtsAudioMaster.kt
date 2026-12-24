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
 * Pure-Kotlin, zero-dependency acoustic mastering processor for Android TTS output.
 *
 * Removes harsh metallic sibilance, adds warm low-mid body for long audiobook sessions,
 * trims unpredictable engine silence padding, applies soft limiting and click-free fades,
 * and appends sample-accurate breathing room between clauses and paragraphs.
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

    fun masterClause(
        buffer: PcmAudioBuffer,
        preset: String,
        postSilenceMs: Long
    ): PcmAudioBuffer {
        val ch = buffer.channels.coerceIn(1, 2)
        val sr = buffer.sampleRate.coerceIn(8000, 96000)
        val src = buffer.samples
        val totalFrames = src.size / ch
        if (totalFrames == 0) return buffer

        // 1. Trim excessive engine leading/trailing digital silence while keeping a 12ms breath margin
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

        val silenceFrames = ((sr * postSilenceMs.coerceIn(0L, 2500L)) / 1000L).toInt()
        val out = ShortArray((voicedFrames + silenceFrames) * ch)

        // 2. Build 2-stage RBJ biquad EQ chain per channel based on preset
        val normalizedPreset = preset.uppercase()
        val stage1: Array<Biquad>?
        val stage2: Array<Biquad>?
        when (normalizedPreset) {
            "WARM" -> {
                stage1 = Array(ch) { Biquad.lowShelf(sr, 190.0, +2.8) }
                stage2 = Array(ch) { Biquad.highShelf(sr, 4800.0, -3.8) }
            }
            "NIGHT" -> {
                stage1 = Array(ch) { Biquad.lowShelf(sr, 180.0, +2.2) }
                stage2 = Array(ch) { Biquad.highShelf(sr, 3800.0, -5.5) }
            }
            "CLEAR" -> {
                stage1 = Array(ch) { Biquad.peaking(sr, 2300.0, +1.8, q = 1.0) }
                stage2 = Array(ch) { Biquad.highShelf(sr, 6200.0, -2.0) }
            }
            else -> {
                stage1 = null
                stage2 = null
            }
        }

        val fadeInFrames = minOf(((sr * FADE_IN_MS) / 1000L).toInt().coerceAtLeast(1), voicedFrames / 2)
        val fadeOutFrames = minOf(((sr * FADE_OUT_MS) / 1000L).toInt().coerceAtLeast(1), voicedFrames / 2)

        for (i in 0 until voicedFrames) {
            // Cosine click-free fade envelope
            val env = when {
                fadeInFrames > 1 && i < fadeInFrames -> 0.5 * (1.0 - cos(PI * i / fadeInFrames))
                fadeOutFrames > 1 && i >= voicedFrames - fadeOutFrames -> {
                    val rem = voicedFrames - 1 - i
                    0.5 * (1.0 - cos(PI * rem / fadeOutFrames))
                }
                else -> 1.0
            }

            val srcFrame = trimStart + i
            for (c in 0 until ch) {
                var x = src[srcFrame * ch + c] / 32768.0
                if (stage1 != null && stage2 != null) {
                    x = stage2[c].process(stage1[c].process(x))
                }
                // Soft-knee peak limiter prevents harsh clipping after low-shelf warmth boost
                val limited = if (abs(x) > 0.85) {
                    val sign = if (x >= 0.0) 1.0 else -1.0
                    sign * (0.85 + 0.15 * tanh((abs(x) - 0.85) / 0.15))
                } else {
                    x
                }
                val finalSample = (limited * env * 32767.0).roundToInt().coerceIn(-32768, 32767)
                out[i * ch + c] = finalSample.toShort()
            }
        }

        // Trailing silence frames are already initialized to 0 in ShortArray
        return PcmAudioBuffer(samples = out, sampleRate = sr, channels = ch)
    }

    fun concatBuffers(buffers: List<PcmAudioBuffer>): PcmAudioBuffer? {
        val nonEmpty = buffers.filter { it.samples.isNotEmpty() }
        if (nonEmpty.isEmpty()) return null
        if (nonEmpty.size == 1) return nonEmpty.first()

        val targetRate = nonEmpty.first().sampleRate
        val targetCh = nonEmpty.first().channels

        val converted = nonEmpty.map { buf ->
            if (buf.sampleRate == targetRate && buf.channels == targetCh) buf
            else resampleAndMatchChannels(buf, targetRate, targetCh)
        }

        val totalLen = converted.sumOf { it.samples.size }
        val merged = ShortArray(totalLen)
        var offset = 0
        for (buf in converted) {
            buf.samples.copyInto(merged, destinationOffset = offset)
            offset += buf.samples.size
        }
        return PcmAudioBuffer(samples = merged, sampleRate = targetRate, channels = targetCh)
    }

    private fun resampleAndMatchChannels(
        src: PcmAudioBuffer,
        targetRate: Int,
        targetCh: Int
    ): PcmAudioBuffer {
        val srcFrames = src.samples.size / src.channels
        if (srcFrames == 0) return PcmAudioBuffer(ShortArray(0), targetRate, targetCh)
        val outFrames = ((srcFrames.toLong() * targetRate) / src.sampleRate).toInt().coerceAtLeast(1)
        val out = ShortArray(outFrames * targetCh)
        val ratio = (srcFrames - 1).toDouble() / (outFrames - 1).coerceAtLeast(1)

        for (i in 0 until outFrames) {
            val fIdx = i * ratio
            val i0 = fIdx.toInt().coerceIn(0, srcFrames - 1)
            val i1 = (i0 + 1).coerceIn(0, srcFrames - 1)
            val frac = fIdx - i0

            val mono0 = if (src.channels == 1) src.samples[i0].toDouble()
            else (src.samples[i0 * 2] + src.samples[i0 * 2 + 1]) * 0.5
            val mono1 = if (src.channels == 1) src.samples[i1].toDouble()
            else (src.samples[i1 * 2] + src.samples[i1 * 2 + 1]) * 0.5
            val sample = (mono0 + (mono1 - mono0) * frac).roundToInt().coerceIn(-32768, 32767).toShort()
            for (c in 0 until targetCh) {
                out[i * targetCh + c] = sample
            }
        }
        return PcmAudioBuffer(out, targetRate, targetCh)
    }
}
