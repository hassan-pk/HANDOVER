package com.handover.core.camera.qr

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** A square grid of QR modules, including the quiet zone. `true` is a dark module. */
class QrMatrix internal constructor(val size: Int, private val modules: BooleanArray) {
    operator fun get(x: Int, y: Int): Boolean = modules[y * size + x]
}

/**
 * Generates QR codes with ZXing (generation only, no camera code). Error correction level M
 * (~15 % recovery) balances density against scuffed labels; the quiet zone defaults to the 4 modules
 * the QR specification requires.
 */
object QrCodeGenerator {
    const val DEFAULT_QUIET_ZONE = 4
    const val DEFAULT_SIZE_PX = 512

    /** Encodes [content] into a module matrix. Pure JVM; unit-testable. */
    fun encode(content: String, quietZoneModules: Int = DEFAULT_QUIET_ZONE): QrMatrix {
        require(content.isNotEmpty()) { "QR content must not be empty" }
        require(quietZoneModules >= 0) { "Quiet zone must not be negative" }
        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN to quietZoneModules,
            EncodeHintType.CHARACTER_SET to Charsets.UTF_8.name(),
        )
        // Size 0 asks ZXing for exactly one pixel per module; scaling is done in [toPixels].
        val bits = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, hints)
        val size = bits.width
        return QrMatrix(size, BooleanArray(size * size) { i -> bits[i % size, i / size] })
    }

    /**
     * Renders [matrix] into a [sizePx]×[sizePx] ARGB pixel array. Every module is a whole number of
     * pixels (crisp edges for printing); leftover pixels are split evenly as extra background margin.
     */
    fun toPixels(matrix: QrMatrix, sizePx: Int, foreground: Int = BLACK, background: Int = WHITE): IntArray {
        require(sizePx >= matrix.size) { "sizePx ($sizePx) is smaller than the QR code (${matrix.size} modules)" }
        val module = sizePx / matrix.size
        val offset = (sizePx - module * matrix.size) / 2
        val pixels = IntArray(sizePx * sizePx) { background }
        for (my in 0 until matrix.size) for (mx in 0 until matrix.size) {
            if (!matrix[mx, my]) continue
            val x0 = offset + mx * module
            val y0 = offset + my * module
            for (y in y0 until y0 + module) pixels.fill(foreground, y * sizePx + x0, y * sizePx + x0 + module)
        }
        return pixels
    }

    /** A ready-to-draw QR bitmap for [content], e.g. `QrPayload.assetUri(token)`. */
    fun bitmap(
        content: String,
        sizePx: Int = DEFAULT_SIZE_PX,
        quietZoneModules: Int = DEFAULT_QUIET_ZONE,
        foreground: Int = BLACK,
        background: Int = WHITE,
    ): Bitmap {
        val matrix = encode(content, quietZoneModules)
        val bitmap = createBitmap(sizePx, sizePx)
        bitmap.setPixels(toPixels(matrix, sizePx, foreground, background), 0, sizePx, 0, 0, sizePx, sizePx)
        return bitmap
    }

    private const val BLACK = 0xFF000000.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()
}
