package com.handover.core.ui.signature

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.designsystem.theme.HandoverTheme
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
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

    // ── What counts as a signature ───────────────────────────────────────────

    private val padName = "Signature pad. Draw your signature with your finger or a stylus."

    @Test
    fun aDotOrATinySlipIsNotASignature() {
        lateinit var pad: SignaturePadState
        compose.setContent {
            HandoverTheme {
                pad = rememberSignaturePadState()
                SignaturePad(pad)
            }
        }
        compose.onNodeWithContentDescription(padName).performTouchInput { click(center) }
        compose.onNodeWithContentDescription(padName).performTouchInput { swipe(center, center + Offset(12f, 0f)) }
        compose.waitForIdle()
        assertTrue(pad.isEmpty)
        assertNull(pad.pngOrNull())
        // It can still be wiped off.
        compose.onNodeWithText("Clear").assertIsEnabled()

        compose.onNodeWithContentDescription(padName).performTouchInput { swipe(centerLeft, centerRight) }
        compose.waitForIdle()
        assertFalse(pad.isEmpty)
        assertNotNull(pad.pngOrNull())
    }

    @Test
    fun aHiddenPadScrollsInsteadOfDrawingUntilItIsInView() {
        val pad = SignaturePadState(emptyList())
        val scroll = ScrollState(0)
        compose.setContent {
            HandoverTheme {
                Column(Modifier.height(300.dp).verticalScroll(scroll)) {
                    Spacer(Modifier.height(200.dp))
                    SignaturePad(pad)
                    Spacer(Modifier.height(400.dp))
                }
            }
        }
        val node = compose.onNodeWithContentDescription(padName)
        node.performTouchInput { swipe(topCenter + Offset(0f, 40f), topCenter + Offset(0f, 5f)) }
        compose.waitForIdle()
        assertTrue("a swipe on the hidden pad must scroll", scroll.value > 0)
        assertTrue(pad.strokes.isEmpty())

        node.performTouchInput { click(topCenter + Offset(0f, 10f)) }
        compose.waitForIdle()
        node.performTouchInput { swipe(centerLeft, centerRight) }
        compose.waitForIdle()
        assertEquals(1, pad.strokes.size)
    }

    // ── A typed name ─────────────────────────────────────────────────────────

    private fun typed(name: String) = SignaturePadState(emptyList(), mode = SignatureMode.Typed, name = name)

    @Test
    fun blanksDotsAndInvisibleCharactersAreNoName() {
        listOf("", "   ", "\u00A0", "\u200B", ".", "- -", "O", "Ø", "e\u0301", "O.").forEach {
            assertTrue("\"$it\"", typed(it).isEmpty)
            assertNull(typed(it).pngOrNull())
        }
        listOf("Omar", "Bo", "Ng", "Øy", "O K", "李", "이", "سارة", "सी").forEach { assertFalse(it, typed(it).isEmpty) }
    }

    @Test
    fun aTypedNameIsExportedWithItsCaptionBelow() {
        val bitmap = typed("Omar Said").export()
        assertEquals(SignatureExport.WIDTH to SignatureExport.HEIGHT, bitmap.width to bitmap.height)
        val dark = bitmap.darkPixels()
        val captionTop = SignatureExport.HEIGHT - 100
        assertTrue("the name", dark.count { it.second < captionTop - 20 } > 2_000)
        assertTrue("the caption", dark.count { it.second > captionTop } > 300)
        save("typed-short", bitmap)
    }

    @Test
    fun longNamesAndOtherScriptsStayInsideThePicture() {
        mapOf(
            "long" to "Maria Fernanda de los Angeles Rodriguez Castellanos-Echeverria y Montenegro Ruiz",
            "one-word" to "Wolfeschlegelsteinhausenbergerdorffwelchevoralternwarengewissenhaft",
            "arabic" to "عبد الرحمن بن محمد الخطيب",
            "chinese" to "欧阳明华",
            "devanagari" to "श्रीनिवास रामानुजन",
        ).forEach { (key, name) ->
            val bitmap = typed(name).export()
            save("typed-$key", bitmap)
            val dark = bitmap.darkPixels()
            assertTrue(key, dark.size > 1_000)
            assertTrue(key, dark.all { (x, y) -> x in 4 until bitmap.width - 4 && y in 4 until bitmap.height - 4 })
        }
    }

    private fun save(name: String, bitmap: Bitmap) {
        val file = java.io.File("build/outputs/screens", "$name.png").apply { parentFile?.mkdirs() }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun switchingToTypingDoesNotSendTheDrawingAndBack() {
        val pad = state(listOf(10f to 60f, 80f to 20f, 150f to 100f, 290f to 50f))
        compose.setContent { HandoverTheme { SignaturePad(pad) } }
        val drawing = pad.exportPng()

        compose.onNodeWithText("Type your name instead").performClick()
        // The field starts empty, so nothing is signed until the person types.
        assertTrue(pad.isEmpty)
        assertNull(pad.pngOrNull())
        compose.onNode(hasSetTextAction()).performTextInput("Omar Said")
        compose.waitForIdle()
        assertFalse(pad.isEmpty)
        assertArrayEquals(typed("Omar Said").exportPng(), pad.pngOrNull())

        compose.onNodeWithText("Draw a signature instead").performClick()
        assertArrayEquals(drawing, pad.pngOrNull())
    }

    @Test
    fun aTypedNameAndTheDrawingSurviveRecreation() {
        val restoration = StateRestorationTester(compose)
        lateinit var pad: SignaturePadState
        restoration.setContent {
            HandoverTheme {
                pad = rememberSignaturePadState()
                SignaturePad(pad)
            }
        }
        compose.onNodeWithContentDescription(padName).performTouchInput { swipe(centerLeft, centerRight) }
        compose.onNodeWithText("Type your name instead").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Omar Said")
        compose.waitForIdle()
        val before = pad

        restoration.emulateSavedInstanceStateRestore()

        assertNotSame(before, pad)
        assertEquals(SignatureMode.Typed, pad.mode)
        compose.onNodeWithText("Omar Said").assertExists()
        assertArrayEquals(before.pngOrNull(), pad.pngOrNull())
        assertEquals(1, pad.strokes.size)
    }

    // ── What it stands for ───────────────────────────────────────────────────

    @Test
    fun aSignatureCountsOnlyForWhatWasSigned() {
        val restoration = StateRestorationTester(compose)
        var content by mutableStateOf<String?>("Laptop to Mia")
        lateinit var pad: SignaturePadState
        restoration.setContent {
            HandoverTheme {
                pad = rememberSignaturePadState(content)
                SignaturePad(pad)
            }
        }
        val message = "Something changed after you signed, so your signature was removed. Please sign again."
        fun sign() {
            compose.onNodeWithContentDescription(padName).performTouchInput { swipe(centerLeft, centerRight) }
            compose.waitForIdle()
        }
        sign()
        // Not known for a moment, then the same: also after the app was ended in between.
        content = null
        compose.waitForIdle()
        restoration.emulateSavedInstanceStateRestore()
        content = "Laptop to Mia"
        compose.waitForIdle()
        assertFalse(pad.isEmpty)

        content = "Laptop to Ben"
        compose.waitForIdle()
        assertTrue(pad.isEmpty)
        assertNull(pad.pngOrNull())
        compose.onNodeWithText(message).assertExists()

        sign()
        assertFalse(pad.isEmpty)
        compose.onNodeWithText(message).assertDoesNotExist()
        // Clearing it oneself needs no explanation.
        compose.onNodeWithText("Clear").performClick()
        compose.onNodeWithText(message).assertDoesNotExist()
        content = "Laptop to Omar"
        compose.waitForIdle()
        compose.onNodeWithText(message).assertDoesNotExist()
    }
}
