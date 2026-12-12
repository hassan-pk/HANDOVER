package com.handover.core.designsystem.motion

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.designsystem.component.LiquidDropletFab
import com.handover.core.designsystem.component.LiquidExtendedFab
import com.handover.core.designsystem.component.liquidBridge
import com.handover.core.designsystem.component.rememberLiquidFabState
import com.handover.core.designsystem.theme.HandoverTheme
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Renders frames of the liquid FAB with Robolectric's native graphics and writes them to
 * `build/outputs/motion-frames/` for a human to look at (they are not golden images: this only
 * asserts that the bridge changes the picture). Real-device smoothness cannot be judged here.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h640dp-xhdpi")
class LiquidFabFramesRobolectricTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun captureAPressAndRelease() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            HandoverTheme(reduceMotion = false) {
                Box(Modifier.size(260.dp, 200.dp).background(MaterialTheme.colorScheme.background).testTag("stage"), contentAlignment = Alignment.BottomEnd) {
                    val state = rememberLiquidFabState(emerge = true)
                    val color = FloatingActionButtonDefaults.containerColor
                    Column(
                        Modifier.padding(16.dp).liquidBridge(state, color, HandoverTheme.motion),
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
                    ) {
                        LiquidDropletFab(state, onClick = {}, containerColor = color) { Icon(Icons.Outlined.QrCodeScanner, contentDescription = "Scan") }
                        LiquidExtendedFab(
                            state = state,
                            onClick = {},
                            expanded = true,
                            containerColor = color,
                            modifier = Modifier.semantics { contentDescription = "Add asset" },
                            icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                            text = { Text("Add asset", Modifier.clearAndSetSemantics {}) },
                        )
                    }
                }
            }
        }
        val dir = File("build/outputs/motion-frames").apply { mkdirs() }
        fun save(name: String): Bitmap {
            val bitmap = compose.onNodeWithTag("stage").captureToImage().asAndroidBitmap()
            File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            return bitmap
        }
        // Emergence: the droplet leaves the body.
        listOf(0L, 48L, 96L, 160L).forEachIndexed { i, t ->
            compose.mainClock.advanceTimeBy(if (i == 0) 16 else t - listOf(0L, 48L, 96L, 160L)[i - 1])
            save("emerge_%03dms".format(t))
        }
        compose.mainClock.advanceTimeBy(1_000)
        val rest = save("rest")

        val fab = compose.onNodeWithContentDescription("Add asset")
        fab.performTouchInput { down(centerRight - androidx.compose.ui.geometry.Offset(40f, 0f)) }
        compose.mainClock.advanceTimeBy(250)
        val pressed = save("pressed")
        fab.performTouchInput { up() }
        for (t in 1..12) {
            compose.mainClock.advanceTimeBy(32)
            save("release_%03dms".format(t * 32))
        }
        // The press visibly deforms the liquid (squash, droplet pulled in, bridge drawn).
        assertFalse(rest.sameAs(pressed))
    }
}
