package com.handover.core.ui.signature

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.geometry.Offset
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.designsystem.theme.HandoverTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/** The signature image that is uploaded, rendered with real Android graphics, and the pad's touch handling. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SignatureExportRobolectricTest {

    @get:Rule
    val compose = createComposeRule()

    private fun state(vararg strokes: List<Pair<Float, Float>>) =
        SignaturePadState(strokes.map { points -> SignatureStroke(points.map { (x, y) -> SignaturePoint(x, y) }) })

    private fun Bitmap.darkPixels(): List<Pair<Int, Int>> = buildList {
        for (y in 0 until height) for (x in 0 until width) if (Color.red(getPixel(x, y)) < 128) add(x to y)
    }

    @Test
    fun anEmptySignatureExportsAWhiteImageOfTheUploadSize() {
        val bitmap = state().export()

        assertEquals(SignatureExport.WIDTH, bitmap.width)
        assertEquals(SignatureExport.HEIGHT, bitmap.height)
        assertTrue(bitmap.darkPixels().isEmpty())
        assertEquals(Color.WHITE, bitmap.getPixel(0, 0))
    }

    @Test
    fun strokesAreBlackOnWhiteScaledToFitInsideThePadding() {
        // Drawn on a small pad (about 300 x 120 px), exported at 1000 x 400.
        val bitmap = state(listOf(10f to 60f, 80f to 20f, 150f to 100f, 290f to 50f)).export()

        val dark = bitmap.darkPixels()
        assertTrue("ink expected", dark.size > 1_000)
        val margin = SignatureExport.PADDING.toInt()
        assertTrue(dark.all { (x, y) -> x >= margin && y >= margin && x < bitmap.width - margin && y < bitmap.height - margin })
        // Scaled up to use the width (the mark is wider than tall).
        assertTrue(dark.maxOf { it.first } - dark.minOf { it.first } > 800)
        listOf(0 to 0, bitmap.width - 1 to 0, 0 to bitmap.height - 1, bitmap.width - 1 to bitmap.height - 1).forEach { (x, y) ->
            assertEquals(Color.WHITE, bitmap.getPixel(x, y))
        }
    }

    @Test
    fun aSingleTapLeavesAVisibleDot() {
        val dark = state(listOf(50f to 50f)).export().darkPixels()
        assertTrue("a dot must not export as a blank image", dark.isNotEmpty())
    }

    @Test
    fun thePngBytesDecodeToTheSameSize() {
        val png = state(listOf(0f to 0f, 100f to 40f)).exportPng()

        assertEquals(0x89.toByte(), png[0])
        assertEquals("PNG", String(png, 1, 3, Charsets.US_ASCII))
        val decoded = BitmapFactory.decodeByteArray(png, 0, png.size)
        assertEquals(SignatureExport.WIDTH, decoded.width)
        assertEquals(SignatureExport.HEIGHT, decoded.height)
        assertTrue(decoded.darkPixels().isNotEmpty())
    }

    @Test
    fun aCustomSizeIsHonoured() {
        val bitmap = state(listOf(0f to 0f, 10f to 10f)).export(width = 300, height = 120)
        assertEquals(300 to 120, bitmap.width to bitmap.height)
    }

    @Test
    fun drawingOnThePadRecordsAStrokeAndClearRemovesIt() {
        val pad = SignaturePadState(emptyList())
        compose.setContent { HandoverTheme { SignaturePad(pad) } }
        compose.onNodeWithText("Clear").assertIsNotEnabled()

        compose.onNodeWithContentDescription("Signature pad. Draw your signature with your finger or a stylus.")
            .performTouchInput { swipe(Offset(20f, 40f), Offset(width - 20f, height - 40f), durationMillis = 300) }
        compose.waitForIdle()

        assertFalse(pad.isEmpty)
        assertEquals(1, pad.strokes.size)
        assertTrue(pad.strokes.single().points.size > 2)
        assertTrue(pad.export().darkPixels().isNotEmpty())

        compose.onNodeWithText("Clear").assertIsEnabled().performClick()
        compose.waitForIdle()
        assertTrue(pad.isEmpty)
    }

    @Test
    fun aDisabledPadIgnoresTouches() {
        val pad = SignaturePadState(emptyList())
        compose.setContent { HandoverTheme { SignaturePad(pad, enabled = false) } }

        compose.onNodeWithContentDescription("Signature pad. Draw your signature with your finger or a stylus.")
            .performTouchInput { swipe(Offset(20f, 40f), Offset(width - 20f, height - 40f)) }
        compose.waitForIdle()

        assertTrue(pad.isEmpty)
    }
}
