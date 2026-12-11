package com.handover.core.camera.qr

import android.content.Context
import android.content.pm.ProviderInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.handover.core.camera.label.QrLabelExporter
import com.handover.core.camera.label.QrLabelRenderer
import com.handover.core.camera.share.HandoverFileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.GraphicsMode

/** QR codes and printable labels drawn with real Android graphics, then read back with ZXing. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class QrRoundTripRobolectricTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val token = "Xy7_k2Lm9QpR4tVw8zA1bC"
    private val payload = QrPayload.assetUri(token)

    private fun decode(bitmap: Bitmap): String {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val source = RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
        val hints = mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.TRY_HARDER to true)
        return MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source)), hints).text
    }

    @Test
    fun aGeneratedQrBitmapDecodesToItsPayload() {
        val bitmap = QrCodeGenerator.bitmap(payload)

        assertEquals(QrCodeGenerator.DEFAULT_SIZE_PX, bitmap.width)
        assertEquals(QrCodeGenerator.DEFAULT_SIZE_PX, bitmap.height)
        assertEquals(payload, decode(bitmap))
        assertEquals(token, QrPayload.parse(decode(bitmap))?.token)
        // Quiet zone: the corners are background.
        assertEquals(Color.WHITE, bitmap.getPixel(0, 0))
        assertEquals(Color.WHITE, bitmap.getPixel(bitmap.width - 1, bitmap.height - 1))
    }

    @Test
    fun smallAndOddSizesStillDecode() {
        // From 2 px per module up (37 modules here); at 1 px per module ZXing itself cannot read the image back.
        val failing = listOf(74, 97, 111, 200, 333).filter { size -> runCatching { decode(QrCodeGenerator.bitmap(payload, size)) }.getOrNull() != payload }
        assertEquals(emptyList<Int>(), failing)
    }

    @Test
    fun aLabelHasTheRequestedWidthAQrThatScansAndRoomForTheText() {
        val label = QrLabelRenderer.render(payload, "MacBook Pro 14\" (2024)", "LAP-0042")

        assertEquals(QrLabelRenderer.DEFAULT_WIDTH_PX, label.width)
        // padding (30) + QR (540) + text below: taller than wide.
        assertTrue("height ${label.height}", label.height > label.width)
        assertEquals(payload, decode(label))
        assertEquals(Color.WHITE, label.getPixel(0, 0))
        // The name is drawn under the QR code: dark pixels exist below it.
        val textTop = 30 + 540
        var dark = 0
        for (y in textTop until label.height) for (x in 0 until label.width) if (Color.red(label.getPixel(x, y)) < 100) dark++
        assertTrue("no text drawn under the QR code", dark > 100)
    }

    @Test
    fun aVeryLongNameIsEllipsisedNotGrowingTheLabelPastTwoLines() {
        val short = QrLabelRenderer.render(payload, "Laptop", "LAP-1")
        val twoLines = QrLabelRenderer.render(payload, "A rather long asset name that wraps", "LAP-1")
        val huge = QrLabelRenderer.render(payload, "Very long name ".repeat(40), "LAP-1")

        assertTrue(twoLines.height > short.height)
        assertEquals(twoLines.height, huge.height)
        assertEquals(payload, decode(huge))
    }

    @Test
    fun labelsScaleWithTheRequestedWidth() {
        val label = QrLabelRenderer.render(payload, "Laptop", "LAP-1", widthPx = 1200)
        assertEquals(1200, label.width)
        assertEquals(payload, decode(label))
    }

    /** On a device the system creates the provider at process start; Robolectric needs it set up. */
    private fun startFileProvider() {
        Robolectric.buildContentProvider(HandoverFileProvider::class.java).create(
            ProviderInfo().apply {
                authority = "${context.packageName}.fileprovider"
                grantUriPermissions = true
            },
        )
    }

    @Test
    fun anExportedPngLabelIsSharedThroughTheFileProviderAndScans() = runTest {
        startFileProvider()

        val uri = QrLabelExporter(context, Dispatchers.Unconfined).exportPng(token, "Laptop", "LAP/0042")

        assertEquals("content", uri.scheme)
        assertEquals("${context.packageName}.fileprovider", uri.authority)
        assertTrue(uri.lastPathSegment!!.endsWith(".png"))
        assertTrue("unsafe characters are removed from the file name", "/" !in uri.lastPathSegment!!.removePrefix("label-"))
        val bitmap = context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) }
        assertEquals(QrLabelRenderer.DEFAULT_WIDTH_PX, bitmap.width)
        assertEquals(payload, decode(bitmap))
    }

    // exportPdf() is not tested here: Robolectric has no native PdfDocument (startPage fails with
    // "document is closed"). It shares the FileProvider path covered above.
}
