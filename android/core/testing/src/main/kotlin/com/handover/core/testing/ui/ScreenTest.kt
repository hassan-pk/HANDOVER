package com.handover.core.testing.ui

import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import com.handover.core.designsystem.theme.HandoverTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.robolectric.annotation.GraphicsMode

/**
 * Draws whole screens with Robolectric's native graphics: in light, dark and with text at twice its
 * size. Each picture is written to the module's `build/outputs/screens/` for a person to look at;
 * they are not golden images. What fails the test is a screen that crashes in any of them, or
 * a control that has no name for a screen reader or is smaller than 48 dp.
 *
 * Run with `@RunWith(AndroidJUnit4::class)`; set the screen size with `@Config(qualifiers = …)`.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class ScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private data class Look(
        val suffix: String,
        val dark: Boolean = false,
        val fontScale: Float = 1f,
        val width: Dp = Dp.Unspecified,
        val reduceMotion: Boolean = true,
    )

    /**
     * Call once per test. [smallPhone] adds a picture 320 dp wide, the narrowest phone in use.
     * [withMotion] adds one with normal motion once everything has come to rest, for screens that
     * show something else then, such as the slider instead of a plain button. With [dialog] the picture
     * is of the open dialog, which is a window of its own, and not of the screen behind it.
     */
    protected fun draw(name: String, smallPhone: Boolean = false, withMotion: Boolean = false, dialog: Boolean = false, content: @Composable () -> Unit) {
        val looks = buildList {
            add(Look("light"))
            add(Look("dark", dark = true))
            add(Look("large-text", fontScale = 2f))
            if (smallPhone) add(Look("small", width = 320.dp))
            if (withMotion) add(Look("motion", reduceMotion = false))
        }
        var look by mutableStateOf(looks.first())
        compose.setContent {
            key(look) {
                val density = LocalDensity.current
                if (dialog) WindowFontScale(look.fontScale)
                CompositionLocalProvider(LocalDensity provides Density(density.density, look.fontScale)) {
                    HandoverTheme(darkTheme = look.dark, reduceMotion = look.reduceMotion) {
                        // As HandoverRoot does; it also sets the colour of plain text.
                        Surface(if (look.width.isSpecified) Modifier.width(look.width).fillMaxHeight() else Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
                    }
                }
            }
        }
        val problems = mutableListOf<String>()
        looks.forEach {
            // Some animations never end, so with motion the clock is moved by hand.
            compose.mainClock.autoAdvance = it.reduceMotion
            look = it
            if (it.reduceMotion) {
                compose.waitForIdle()
            } else {
                // Nothing else tells the composition about the new look while the clock stands still.
                Snapshot.sendApplyNotifications()
                compose.mainClock.advanceTimeBy(AT_REST_MILLIS)
            }
            save("$name-${it.suffix}", if (dialog) compose.onNode(isDialog()) else compose.onRoot())
            problems += compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().mapNotNull { node -> node.problem()?.let { p -> "${it.suffix}: $p" } }
        }
        assertEquals("Controls of $name", emptyList<String>(), problems)
    }

    /** A dialog takes the size of its text from the activity, not from the composition that opened it. */
    @Composable
    private fun WindowFontScale(fontScale: Float) {
        val resources = LocalResources.current
        val configuration = LocalConfiguration.current
        remember {
            @Suppress("DEPRECATION")
            Configuration(configuration).also {
                it.fontScale = fontScale
                resources.updateConfiguration(it, null)
            }
        }
    }

    private fun save(name: String, drawn: SemanticsNodeInteraction) {
        val picture = drawn.captureToImage().asAndroidBitmap()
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

    private companion object {
        const val AT_REST_MILLIS = 5_000L
    }
}
