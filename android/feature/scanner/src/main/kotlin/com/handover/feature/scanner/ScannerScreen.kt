package com.handover.feature.scanner

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.handover.core.camera.permission.CameraPermissionGate
import com.handover.core.camera.qr.QrScannerView
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.ui.message
import kotlinx.serialization.Serializable

/**
 * The full-screen scanner. [token] is set when the app was opened with a `handover://a/<token>`
 * link (or `https://<domain>/a/<token>`); the property name matches [ScannerViewModel.TOKEN_ARG].
 */
@Serializable
data class ScannerRoute(val token: String? = null)

/** [onAssetResolved] opens the asset; the caller should replace the scanner with it. */
fun NavGraphBuilder.scannerScreen(onClose: () -> Unit, onAssetResolved: (assetKey: String) -> Unit) {
    composable<ScannerRoute> { ScannerRoute(onClose = onClose, onAssetResolved = onAssetResolved) }
}

@Composable
internal fun ScannerRoute(
    onClose: () -> Unit,
    onAssetResolved: (String) -> Unit,
    viewModel: ScannerViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(uiState.state) {
        (uiState.state as? ScanState.Resolved)?.let {
            viewModel.onResolvedHandled()
            onAssetResolved(it.assetKey)
        }
    }
    ScannerScreen(
        uiState = uiState,
        onScanned = viewModel::onScanned,
        onScanAgain = viewModel::scanAgain,
        onRetry = viewModel::retry,
        onClose = onClose,
    )
}

@Composable
internal fun ScannerScreen(
    uiState: ScannerUiState,
    onScanned: (String) -> Unit,
    onScanAgain: () -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit,
) {
    var cameraFailed by rememberSaveable { mutableStateOf(false) }
    val title = stringResource(R.string.scanner_title)
    Box(Modifier.fillMaxSize().background(Color.Black).semantics { paneTitle = title }) {
        if (!uiState.fromLink) {
            CameraPermissionGate(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
                QrScannerView(
                    onScanned = onScanned,
                    enabled = uiState.state == ScanState.Scanning,
                    onError = { cameraFailed = true },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        FilledTonalIconButton(onClick = onClose, modifier = Modifier.safeDrawingPadding().padding(Spacing.lg)) {
            Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.scanner_close))
        }
        val panel: (@Composable () -> Unit)? = when (val state = uiState.state) {
            ScanState.Scanning -> if (cameraFailed) {
                { Message(stringResource(R.string.scanner_failed_title), stringResource(R.string.scanner_camera_failed)) }
            } else {
                null
            }
            is ScanState.Resolved, ScanState.Resolving -> { { Resolving() } }
            ScanState.NotAnAssetCode -> {
                { Message(stringResource(R.string.scanner_not_asset_title), stringResource(R.string.scanner_not_asset_message), onScanAgain) }
            }
            ScanState.NotFound -> {
                { Message(stringResource(R.string.scanner_not_found_title), stringResource(R.string.scanner_not_found_message), onScanAgain) }
            }
            ScanState.OfflineUnknown -> {
                {
                    Message(
                        stringResource(R.string.scanner_offline_title),
                        stringResource(R.string.scanner_offline_message),
                        onScanAgain,
                        retryLabel = stringResource(R.string.scanner_try_again),
                        onRetry = onRetry,
                    )
                }
            }
            is ScanState.Failed -> {
                {
                    Message(
                        stringResource(R.string.scanner_failed_title),
                        state.error.message(),
                        onScanAgain,
                        retryLabel = stringResource(R.string.scanner_try_again),
                        onRetry = onRetry,
                    )
                }
            }
        }
        if (panel != null) {
            Surface(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().safeDrawingPadding().padding(Spacing.lg)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
            ) {
                Box(Modifier.padding(Spacing.xl)) { panel() }
            }
        }
    }
}

@Composable
private fun Resolving() {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        CircularProgressIndicator()
        Text(stringResource(R.string.scanner_resolving), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun Message(
    title: String,
    message: String,
    onScanAgain: (() -> Unit)? = null,
    retryLabel: String? = null,
    onRetry: (() -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (retryLabel != null && onRetry != null) HoButton(retryLabel, onRetry)
        if (onScanAgain != null) {
            HoButton(
                stringResource(R.string.scanner_scan_again),
                onScanAgain,
                style = if (onRetry != null) HoButtonStyle.Text else HoButtonStyle.Primary,
            )
        }
    }
}

@Preview
@Composable
private fun ScannerNotFoundPreview() = HandoverTheme {
    ScannerScreen(ScannerUiState(ScanState.NotFound, fromLink = true), {}, {}, {}, {})
}
