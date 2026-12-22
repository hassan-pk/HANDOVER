package com.handover.app.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.app.navigation.TopLevelDestination
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.testing.ui.ScreenTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The bottom bar. A plain [Application], because the real one needs Hilt's whole graph. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h200dp-xhdpi", application = Application::class)
class DockRobolectricTest : ScreenTest() {

    @Test
    fun looks() = draw("dock") {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            // A list that goes on behind the bar.
            Column(Modifier.fillMaxSize()) { repeat(9) { Text("Receipt Drill, AST-0002, 4:31 PM", Modifier.padding(horizontal = 20.dp)) } }
            Dock(TopLevelDestination.Home, {}, {})
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h200dp-xhdpi")
    fun looksOnASmallPhone() = draw("dock-small") {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) { Dock(TopLevelDestination.Handovers, {}, {}) }
    }

    @Test
    fun tabsAndTheScanButtonDoWhatTheySay() {
        val opened = mutableListOf<String>()
        compose.setContent { HandoverTheme { Dock(TopLevelDestination.Home, { opened += it.name }, { opened += "scan" }) } }

        compose.onNodeWithText("Home").assertIsSelected()
        compose.onNodeWithText("Handovers").performClick()
        compose.onNodeWithContentDescription("Scan QR code").performClick()

        assertEquals(listOf("Handovers", "scan"), opened)
    }

    @Test
    @Config(qualifiers = "w412dp-h600dp-xhdpi")
    fun holdingATabShowsItsNameInFullSizeWithLargeText() {
        val opened = mutableListOf<String>()
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                HandoverTheme { Dock(TopLevelDestination.Home, { opened += it.name }, {}) }
            }
        }
        val popup = compose.onAllNodes(isPopup())
        popup.assertCountEquals(0)

        compose.onNodeWithText("Handovers").performTouchInput { longClick() }
        popup.assertCountEquals(1)
        compose.mainClock.advanceTimeBy(3_000)
        popup.assertCountEquals(0)
        assertEquals(emptyList<String>(), opened)
    }
}
