package com.handover.feature.scanner

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.handover.core.camera.permission.CameraPermissionGate
import com.handover.core.camera.qr.QrScannerView
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.HoIconButton
import com.handover.core.designsystem.component.HoIconButtonStyle
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.illustration.ItemArt
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.ui.asset.AssetPicture
import com.handover.core.ui.asset.PictureSize
import com.handover.core.ui.label
import com.handover.core.ui.message
import com.handover.core.ui.system.ProvideScreenScope
import com.handover.core.ui.system.StatusBarIcons
import com.handover.core.ui.system.sharedAssetPicture
import java.io.File
import kotlinx.serialization.Serializable

/**
 * The full-screen scanner. [token] is set when the app was opened with a `handover://a/<token>`
 * link (or `https://<domain>/a/<token>`); the property name matches [ScannerViewModel.TOKEN_ARG].
 */
@Serializable
data class ScannerRoute(val token: String? = null)

/**
 * [onAssetResolved] opens the asset and [onHandOver] starts handing it over; the caller should
 * replace the scanner with either.
 */
fun NavGraphBuilder.scannerScreen(onClose: () -> Unit, onAssetResolved: (assetKey: String) -> Unit, onHandOver: (assetKey: String) -> Unit) {
    composable<ScannerRoute> {
        ProvideScreenScope(this) { ScannerRoute(onClose = onClose, onAssetResolved = onAssetResolved, onHandOver = onHandOver) }
    }
}

@Composable
internal fun ScannerRoute(
    onClose: () -> Unit,
    onAssetResolved: (String) -> Unit,
    onHandOver: (String) -> Unit,
    viewModel: ScannerViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(uiState.state, uiState.fromLink) {
        val resolved = uiState.state as? ScanState.Resolved ?: return@LaunchedEffect
        if (uiState.fromLink) {
            // The person already chose this asset by opening its link.
            viewModel.onResolvedHandled()
            onAssetResolved(resolved.assetKey)
        } else {
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        }
    }
    ScannerScreen(
        uiState = uiState,
        onScanned = viewModel::onScanned,
        onScanAgain = viewModel::scanAgain,
        onRetry = viewModel::retry,
        onClose = onClose,
        onOpenAsset = onAssetResolved,
        onHandOver = onHandOver,
    )
}

@Composable
internal fun ScannerScreen(
    uiState: ScannerUiState,
    onScanned: (String) -> Unit,
    onScanAgain: () -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    onOpenAsset: (String) -> Unit,
    onHandOver: (String) -> Unit,
) {
    var cameraFailed by rememberSaveable { mutableStateOf(false) }
    val title = stringResource(R.string.scanner_title)
    StatusBarIcons(light = true)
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
        // Dark enough to be seen on the camera picture and on the permission page.
        HoIconButton(
            HoIcons.Close,
            stringResource(R.string.scanner_close),
            onClose,
            style = HoIconButtonStyle.Raised,
            modifier = Modifier.safeDrawingPadding().padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        )
        val panel: (@Composable () -> Unit)? = when (val state = uiState.state) {
            ScanState.Scanning -> if (cameraFailed) {
                { Message(stringResource(R.string.scanner_failed_title), stringResource(R.string.scanner_camera_failed)) }
            } else {
                null
            }
            is ScanState.Resolved, ScanState.Resolving -> {
                {
                    val found = uiState.found
                    if (found == null) Resolving() else Found(found, onScanAgain, onOpenAsset, onHandOver)
                }
            }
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
        val motion = HandoverTheme.motion
        AnimatedVisibility(
            visible = panel != null,
            enter = slideInVertically(motion.offset) { it } + fadeIn(motion.fade),
            exit = slideOutVertically(motion.offset) { it } + fadeOut(motion.fade),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            // Keeps what it said while it slides away.
            var shown by remember { mutableStateOf(panel) }
            if (panel != null) shown = panel
            Box(
                Modifier.fillMaxWidth().safeDrawingPadding().padding(Spacing.md)
                    .background(HandoverTheme.brand.raised, MaterialTheme.shapes.extraLarge)
                    .animateContentSize(motion.size)
                    .padding(18.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            ) {
                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) { shown?.invoke() }
            }
        }
    }
}

/** What the label belongs to, and the two things people do next. */
@Composable
private fun Found(found: FoundAsset, onScanAgain: () -> Unit, onOpenAsset: (String) -> Unit, onHandOver: (String) -> Unit) {
    val asset = found.asset
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box {
                AssetPicture(
                    ItemArt.forAsset(asset.category, asset.name),
                    photo = asset.thumbnailPath?.let(::File),
                    size = PictureSize.card,
                    modifier = Modifier.sharedAssetPicture(asset.key),
                )
                Box(
                    Modifier.align(Alignment.BottomEnd).offset(6.dp, 6.dp).size(28.dp)
                        .background(HandoverTheme.brand.raised, CircleShape).padding(3.dp)
                        .background(HandoverTheme.brand.seal, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(HoIcons.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                Text(asset.name, style = MaterialTheme.typography.titleLarge)
                val status = asset.holderName?.let { stringResource(R.string.scanner_with, it) } ?: asset.status.label()
                Text(
                    stringResource(R.string.scanner_status_condition, status, asset.condition.label().lowercase()),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HoIconButton(HoIcons.Close, stringResource(R.string.scanner_scan_again), onScanAgain)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            HoButton(
                stringResource(R.string.scanner_details),
                { onOpenAsset(asset.key) },
                style = if (found.canHandOver) HoButtonStyle.Secondary else HoButtonStyle.Primary,
                modifier = Modifier.weight(1f),
            )
            if (found.canHandOver) {
                HoButton(stringResource(R.string.scanner_hand_over), { onHandOver(asset.key) }, modifier = Modifier.weight(1.3f))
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
        Text(title, style = MaterialTheme.typography.titleLarge)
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
    ScannerScreen(ScannerUiState(ScanState.NotFound, fromLink = true), {}, {}, {}, {}, {}, {})
}
