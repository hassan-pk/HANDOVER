package com.handover.core.camera.qr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QrCodeGeneratorTest {
    private val content = QrPayload.assetUri("Xy7_k2Lm9QpR4tVw8zA1bC")

    @Test fun `matrix includes the quiet zone`() {
        val matrix = QrCodeGenerator.encode(content)
        // 35 characters at level M fits version 3 (29 modules) + 2 * 4 quiet zone.
        assertEquals(29 + 8, matrix.size)
        for (i in 0 until matrix.size) for (q in 0 until 4) {
            assertFalse(matrix[i, q])
            assertFalse(matrix[q, i])
            assertFalse(matrix[i, matrix.size - 1 - q])
            assertFalse(matrix[matrix.size - 1 - q, i])
        }
        // Top-left finder pattern starts right after the quiet zone.
        assertTrue(matrix[4, 4])
    }

    @Test fun `quiet zone is configurable`() {
        assertEquals(29 + 2, QrCodeGenerator.encode(content, quietZoneModules = 1).size)
    }

    @Test fun `pixels use whole-module scaling centred in the image`() {
        val matrix = QrCodeGenerator.encode(content)
        val size = 100 // 37 modules -> 2 px per module, 26 px leftover -> 13 px extra margin each side
        val black = 1
        val white = 0
        val pixels = QrCodeGenerator.toPixels(matrix, size, foreground = black, background = white)
        assertEquals(size * size, pixels.size)
        val offset = 13
        for (my in 0 until matrix.size) for (mx in 0 until matrix.size) {
            val expected = if (matrix[mx, my]) black else white
            for (dy in 0 until 2) for (dx in 0 until 2) {
                assertEquals(expected, pixels[(offset + my * 2 + dy) * size + offset + mx * 2 + dx])
            }
        }
        assertEquals(white, pixels[0])
        assertEquals(white, pixels[size * size - 1])
    }

    @Test(expected = IllegalArgumentException::class)
    fun `too small an image is rejected`() {
        QrCodeGenerator.toPixels(QrCodeGenerator.encode(content), 20)
    }
}
