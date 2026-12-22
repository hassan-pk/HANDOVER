package com.handover.app.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) { Dock(TopLevelDestination.Home, {}, {}) }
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
}
