package com.handover.feature.scanner.robolectric

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.testing.data.asset
import com.handover.core.testing.ui.ScreenTest
import com.handover.feature.scanner.FoundAsset
import com.handover.feature.scanner.ScanState
import com.handover.feature.scanner.ScannerScreen
import com.handover.feature.scanner.ScannerUiState
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The scanner's cards, drawn without a camera. See [ScreenTest]. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h915dp-xhdpi")
class ScannerScreensRobolectricTest : ScreenTest() {

    private fun scanner(name: String, state: ScannerUiState) = draw(name) { ScannerScreen(state, {}, {}, {}, {}, {}, {}) }

    // fromLink keeps the camera (and its permission page) out of the picture.
    @Test
    fun found() = scanner(
        "scanner-found",
        ScannerUiState(ScanState.Resolved("a"), FoundAsset(asset("a", name = "Hilti TE 30", category = "Power tool"), canHandOver = true), fromLink = true),
    )

    @Test fun notFound() = scanner("scanner-not-found", ScannerUiState(ScanState.NotFound, fromLink = true))
    @Test fun offline() = scanner("scanner-offline", ScannerUiState(ScanState.OfflineUnknown, fromLink = true))
    @Test fun askingForTheCamera() = scanner("scanner-permission", ScannerUiState())
}
