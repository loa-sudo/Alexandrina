package com.alexandrina.app

import com.alexandrina.app.sharing.QrCodeGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QrCodeGeneratorTest {

    @Test
    fun `qr matrix encodes local wifi url with valid dimensions and finder patterns`() {
        val url = "http://192.168.1.42:49215/a8f2c1b0"
        val matrix = QrCodeGenerator.encodeToMatrix(url)
        val n = matrix.size
        // Version 2 = 25x25, Version 3 = 29x29, Version 4 = 33x33
        assertTrue("Expected valid QR dimension, got $n", n in listOf(21, 25, 29, 33, 37))
        matrix.forEach { row -> assertEquals(n, row.size) }

        // Check all 3 finder patterns (7x7 outer border & 3x3 center dark)
        val origins = listOf(0 to 0, 0 to n - 7, n - 7 to 0)
        for ((top, left) in origins) {
            for (i in 0..6) {
                assertTrue(matrix[top][left + i])
                assertTrue(matrix[top + 6][left + i])
                assertTrue(matrix[top + i][left])
                assertTrue(matrix[top + i][left + 6])
            }
            for (r in 2..4) {
                for (c in 2..4) {
                    assertTrue(matrix[top + r][left + c])
                }
            }
        }
    }

    @Test
    fun `format bits match ISO 18004 standard for ECC L and mask 0`() {
        // ISO/IEC 18004 Table C.1: ECC L (01) + Mask 0 (000) -> 111011111000100 (0x77C4)
        val format = QrCodeGenerator.computeFormatBits(eccLevelBits = 0b01, maskId = 0b000)
        assertEquals(0x77C4, format)
    }

    @Test
    fun `reed solomon produces expected parity length and non-trivial bytes`() {
        val payload = byteArrayOf(0x40, 0xD2.toByte(), 0x75, 0x47, 0x76, 0x17, 0x32, 0x06)
        val ecc = QrCodeGenerator.computeReedSolomonEcc(payload, 10)
        assertEquals(10, ecc.size)
        assertTrue("ECC parity must contain non-zero bytes", ecc.any { it.toInt() != 0 })
    }
}
