package com.handover.core.testing.ui

import android.graphics.Bitmap
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.theme.HandoverTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Draws whole screens with Robolectric's native graphics: in light, dark and with text at twice its
 * size. Each picture is written to the module's `build/outputs/screens/` for a person to look at;
 * they are not golden images. What fails the test is a screen that crashes in any of the three, or
 * a control that has no name for a screen reader or is smaller than 48 dp.
 *
 * Run with `@RunWith(AndroidJUnit4::class)`; set the screen size with `@Config(qualifiers = …)`.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class ScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private enum class Look(val suffix: String, val dark: Boolean, val fontScale: Float) {
        Light("light", false, 1f),
        Dark("dark", true, 1f),
        LargeText("large-text", false, 2f),
    }

    /** Call once per test. */
    protected fun draw(name: String, content: @Composable () -> Unit) {
        var look by mutableStateOf(Look.Light)
        compose.setContent {
            key(look) {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, look.fontScale)) {
                    HandoverTheme(darkTheme = look.dark, reduceMotion = true) {
                        // As HandoverRoot does; it also sets the colour of plain text.
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
                    }
                }
            }
        }
        val problems = mutableListOf<String>()
        Look.entries.forEach {
            look = it
            compose.waitForIdle()
            save("$name-${it.suffix}")
            problems += compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().mapNotNull { node -> node.problem()?.let { p -> "${it.suffix}: $p" } }
        }
        assertEquals("Controls of $name", emptyList<String>(), problems)
    }

    private fun save(name: String) {
        val picture = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = File("build/outputs/screens", "$name.png").apply { parentFile?.mkdirs() }
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun SemanticsNode.problem(): String? {
        val config = config
        val name = listOfNotNull(
            config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(),
            config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text },
            config.getOrNull(SemanticsProperties.EditableText)?.text,
            config.getOrNull(SemanticsActions.OnClick)?.label,
        ).filter { it.isNotBlank() }.joinToString()
        val bounds = boundsInRoot
        val isCut = bounds.width < size.width - 1 || bounds.height < size.height - 1
        val smallest = with(layoutInfo.density) { 47.5.dp.toPx() }
        val touch = touchBoundsInRoot
        return when {
            name.isBlank() -> "a control without a name at $bounds"
            !isCut && (touch.width < smallest || touch.height < smallest) -> "\"$name\" is too small to touch: ${touch.width} x ${touch.height}"
            else -> null
        }
    }
}
