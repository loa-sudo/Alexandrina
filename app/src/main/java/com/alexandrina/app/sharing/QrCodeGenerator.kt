package com.alexandrina.app.sharing

import android.graphics.Bitmap
import android.graphics.Color

/**
 * Pure-Kotlin ISO/IEC 18004 Byte-mode QR Code matrix generator (ECC Level L, Versions 1..6,
 * single-block ECC except V6=2 blocks — we support Versions 1..5 cleanly up to 106 UTF-8 bytes
 * which easily holds local Wi-Fi URLs like http://192.168.1.42:49215/a8f2c1b0).
 * Also supports Version 6 single-call? Let's include Versions 1..6 with proper RS block table!
 */
object QrCodeGenerator {

    private data class VersionSpec(
        val version: Int,
        val totalCodewords: Int,
        val dataCodewords: Int,
        val ecPerBlock: Int,
        val alignmentCenters: IntArray
    )

    // ISO/IEC 18004 ECC Level L — single-block versions 1..5 (up to 106 bytes)
    private val VERSION_SPECS = listOf(
        VersionSpec(1, 26, 19, 7, intArrayOf()),
        VersionSpec(2, 44, 34, 10, intArrayOf(6, 18)),
        VersionSpec(3, 70, 55, 15, intArrayOf(6, 22)),
        VersionSpec(4, 100, 80, 20, intArrayOf(6, 26)),
        VersionSpec(5, 134, 108, 26, intArrayOf(6, 30))
    )

    private val GF_EXP = IntArray(512)
    private val GF_LOG = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            GF_EXP[i] = x
            GF_LOG[x] = i
            x = x shl 1
            if (x and 0x100 != 0) x = x xor 0x11D
        }
        for (i in 255 until 512) {
            GF_EXP[i] = GF_EXP[i - 255]
        }
    }

    private fun gfMul(a: Int, b: Int): Int {
        if (a == 0 || b == 0) return 0
        return GF_EXP[GF_LOG[a] + GF_LOG[b]]
    }

    fun computeReedSolomonEcc(data: ByteArray, eccLen: Int): ByteArray {
        var gen = intArrayOf(1)
        for (i in 0 until eccLen) {
            val next = IntArray(gen.size + 1)
            val root = GF_EXP[i]
            for (j in gen.indices) {
                next[j] = next[j] xor gen[j]
                next[j + 1] = next[j + 1] xor gfMul(gen[j], root)
            }
            gen = next
        }
        val rem = IntArray(eccLen)
        for (b in data) {
            val factor = (b.toInt() and 0xFF) xor rem[0]
            System.arraycopy(rem, 1, rem, 0, eccLen - 1)
            rem[eccLen - 1] = 0
            for (j in 0 until eccLen) {
                rem[j] = rem[j] xor gfMul(gen[j + 1], factor)
            }
        }
        return ByteArray(eccLen) { rem[it].toByte() }
    }

    fun encodeToMatrix(content: String): Array<BooleanArray> {
        val bytes = content.toByteArray(Charsets.UTF_8)
        // Byte mode overhead: 4 bits mode + 8 bits length (versions 1..9) + 4 bits terminator -> max dataCodewords - 2 bytes
        val spec = VERSION_SPECS.firstOrNull { bytes.size + 2 <= it.dataCodewords }
            ?: throw IllegalArgumentException("Contenido demasiado largo para QR (máx. 106 bytes): ${bytes.size}")

        val size = 17 + 4 * spec.version
        val dataBits = StringBuilder(spec.dataCodewords * 8)
        dataBits.append("0100") // Byte mode
        dataBits.append(bytes.size.toString(2).padStart(8, '0'))
        for (b in bytes) {
            dataBits.append((b.toInt() and 0xFF).toString(2).padStart(8, '0'))
        }
        val maxBits = spec.dataCodewords * 8
        val terminator = minOf(4, maxBits - dataBits.length)
        repeat(terminator) { dataBits.append('0') }
        while (dataBits.length % 8 != 0) dataBits.append('0')

        val dataBytes = ByteArray(spec.dataCodewords)
        var byteIdx = 0
        var bitIdx = 0
        while (bitIdx + 8 <= dataBits.length && byteIdx < dataBytes.size) {
            dataBytes[byteIdx++] = dataBits.substring(bitIdx, bitIdx + 8).toInt(2).toByte()
            bitIdx += 8
        }
        var padToggle = true
        while (byteIdx < dataBytes.size) {
            dataBytes[byteIdx++] = (if (padToggle) 0xEC else 0x11).toByte()
            padToggle = !padToggle
        }

        val eccBytes = computeReedSolomonEcc(dataBytes, spec.ecPerBlock)
        val fullCodewords = ByteArray(dataBytes.size + eccBytes.size)
        dataBytes.copyInto(fullCodewords, 0)
        eccBytes.copyInto(fullCodewords, dataBytes.size)

        val matrix = Array(size) { BooleanArray(size) }
        val reserved = Array(size) { BooleanArray(size) }

        fun placeFinder(top: Int, left: Int) {
            for (r in -1..7) {
                for (c in -1..7) {
                    val rr = top + r
                    val cc = left + c
                    if (rr !in 0 until size || cc !in 0 until size) continue
                    val isBorder = r in 0..6 && c in 0..6 && (r == 0 || r == 6 || c == 0 || c == 6)
                    val isCenter = r in 2..4 && c in 2..4
                    matrix[rr][cc] = isBorder || isCenter
                    reserved[rr][cc] = true
                }
            }
        }

        placeFinder(0, 0)
        placeFinder(0, size - 7)
        placeFinder(size - 7, 0)

        // Timing patterns
        for (i in 8 until size - 8) {
            val dark = (i % 2 == 0)
            matrix[6][i] = dark; reserved[6][i] = true
            matrix[i][6] = dark; reserved[i][6] = true
        }

        // Alignment patterns
        val centers = spec.alignmentCenters
        for (rCenter in centers) {
            for (cCenter in centers) {
                if (reserved[rCenter][cCenter]) continue
                for (r in -2..2) {
                    for (c in -2..2) {
                        val rr = rCenter + r
                        val cc = cCenter + c
                        val dark = kotlin.math.max(kotlin.math.abs(r), kotlin.math.abs(c)) != 1
                        matrix[rr][cc] = dark
                        reserved[rr][cc] = true
                    }
                }
            }
        }

        // Dark module
        matrix[4 * spec.version + 9][8] = true
        reserved[4 * spec.version + 9][8] = true

        // Reserve format info areas
        for (i in 0..8) {
            if (!reserved[8][i]) reserved[8][i] = true
            if (!reserved[i][8]) reserved[i][8] = true
        }
        for (i in 0..7) {
            reserved[8][size - 1 - i] = true
            if (i < 7) reserved[size - 1 - i][8] = true
        }

        // Place data + ECC bits in zig-zag columns, applying mask 0: (row + col) % 2 == 0
        var bitPtr = 0
        val totalBits = fullCodewords.size * 8
        var col = size - 1
        var upward = true
        while (col > 0) {
            if (col == 6) col--
            for (step in 0 until size) {
                val r = if (upward) size - 1 - step else step
                for (dx in 0..1) {
                    val c = col - dx
                    if (reserved[r][c]) continue
                    val rawBit = if (bitPtr < totalBits) {
                        val b = fullCodewords[bitPtr / 8].toInt() and 0xFF
                        ((b ushr (7 - (bitPtr % 8))) and 1) == 1
                    } else false
                    bitPtr++
                    val masked = if ((r + c) % 2 == 0) !rawBit else rawBit
                    matrix[r][c] = masked
                }
            }
            col -= 2
            upward = !upward
        }

        // Format info for ECC Level L (01) + Mask 0 (000) -> 15-bit BCH masked with 0x5412 = 0x77C4
        val formatBits = computeFormatBits(eccLevelBits = 0b01, maskId = 0b000)
        for (i in 0..14) {
            val bit = ((formatBits ushr i) and 1) == 1
            // First copy (around top-left)
            when {
                i < 6 -> matrix[i][8] = bit
                i < 8 -> matrix[i + 1][8] = bit
                else -> matrix[size - 15 + i][8] = bit
            }
            // Second copy (top-right and bottom-left)
            when {
                i < 8 -> matrix[8][size - 1 - i] = bit
                i < 9 -> matrix[8][15 - i] = bit
                else -> matrix[8][14 - i] = bit
            }
        }
        return matrix
    }

    /**
     * Computes the 15-bit BCH format string for ISO/IEC 18004, XORed with mask 0x5412.
     */
    fun computeFormatBits(eccLevelBits: Int, maskId: Int): Int {
        val data = ((eccLevelBits and 0b11) shl 3) or (maskId and 0b111)
        var rem = data shl 10
        val poly = 0b10100110111
        for (i in 14 downTo 10) {
            if ((rem ushr i) and 1 != 0) {
                rem = rem xor (poly shl (i - 10))
            }
        }
        val combined = (data shl 10) or rem
        return combined xor 0x5412
    }

    fun renderQrBitmap(
        content: String,
        sizePx: Int = 640,
        darkColor: Int = Color.parseColor("#1F1B18"),
        lightColor: Int = Color.parseColor("#FAF9F6"),
        quietZoneModules: Int = 4
    ): Bitmap {
        val matrix = encodeToMatrix(content)
        val n = matrix.size
        val totalModules = n + quietZoneModules * 2
        val scale = (sizePx / totalModules).coerceAtLeast(1)
        val actualSize = totalModules * scale
        val pixels = IntArray(actualSize * actualSize) { lightColor }

        for (r in 0 until n) {
            for (c in 0 until n) {
                if (matrix[r][c]) {
                    val y0 = (r + quietZoneModules) * scale
                    val x0 = (c + quietZoneModules) * scale
                    for (dy in 0 until scale) {
                        val rowOffset = (y0 + dy) * actualSize + x0
                        for (dx in 0 until scale) {
                            pixels[rowOffset + dx] = darkColor
                        }
                    }
                }
            }
        }
        val bmp = Bitmap.createBitmap(actualSize, actualSize, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, actualSize, 0, 0, actualSize, actualSize)
        return bmp
    }
}
