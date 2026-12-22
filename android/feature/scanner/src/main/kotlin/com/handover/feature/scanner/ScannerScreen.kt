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
import androidx.compose.material.icons.outlined.CloudOff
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.handover.core.camera.permission.CameraPermissionGate
import com.handover.core.camera.permission.rememberCameraPermissionState
import com.handover.core.camera.qr.QrScannerView
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.HoIconButton
import com.handover.core.designsystem.component.HoIconButtonStyle
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.illustration.ItemArt
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.designsystem.theme.isLargeText
import com.handover.core.ui.asset.AssetPicture
import com.handover.core.ui.asset.PictureSize
import com.handover.core.ui.asset.explanation
import com.handover.core.ui.label
import com.handover.core.ui.message
import com.handover.core.ui.system.ProvideScreenScope
import com.handover.core.ui.system.StatusBarIcons
import com.handover.core.ui.system.announced
import com.handover.core.ui.system.sharedAssetPicture
import com.handover.core.ui.time.momentLabel
import java.io.File
import kotlinx.serialization.Serializable

/**
 * The full-screen scanner. [token] is set when the app was opened with a `handover://a/<token>`
 * link (or `https://<domain>/a/<token>`); the property name matches [ScannerViewModel.TOKEN_ARG].
 */
@Serializable
data class ScannerRoute(val token: String? = null)

/**
 * [onAssetResolved] opens the asset, [onHandOver] starts handing it over and [onRespond] answers a
 * handover of it; the caller should replace the scanner with any of them.
 */
fun NavGraphBuilder.scannerScreen(
    onClose: () -> Unit,
    onAssetResolved: (assetKey: String) -> Unit,
    onHandOver: (assetKey: String) -> Unit,
    onRespond: (handoverKey: String) -> Unit = {},
) {
    composable<ScannerRoute> {
        ProvideScreenScope(this) { ScannerRoute(onClose = onClose, onAssetResolved = onAssetResolved, onHandOver = onHandOver, onRespond = onRespond) }
    }
}

@Composable
internal fun ScannerRoute(
    onClose: () -> Unit,
    onAssetResolved: (String) -> Unit,
    onHandOver: (String) -> Unit,
    onRespond: (String) -> Unit = {},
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
        }
    }
    LaunchedEffect(uiState.found != null) { if (uiState.found != null) haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
    ScannerScreen(
        uiState = uiState,
        onScanned = viewModel::onScanned,
        onScanAgain = viewModel::scanAgain,
        onRetry = viewModel::retry,
        onClose = onClose,
        onOpenAsset = onAssetResolved,
        onHandOver = onHandOver,
        onRespond = onRespond,
    )
}

/**
 * What the panel over the camera shows. [spoken] is what a screen reader says when it appears and
 * reads for the panel; the same words inside [content] are hidden from it, or it would say them twice.
 */
private class Panel(val spoken: String, val content: @Composable () -> Unit)

@Composable
internal fun ScannerScreen(
    uiState: ScannerUiState,
    onScanned: (String) -> Unit,
    onScanAgain: () -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    onOpenAsset: (String) -> Unit,
    onHandOver: (String) -> Unit,
    onRespond: (String) -> Unit = {},
) {
    var cameraFailed by rememberSaveable { mutableStateOf(false) }
    val title = stringResource(R.string.scanner_title)
    val permission = rememberCameraPermissionState()
    // On the page that asks for the camera; everything else is on the picture or on black.
    val onPage = !uiState.fromLink && !permission.isGranted
    StatusBarIcons(light = !onPage || MaterialTheme.colorScheme.background.luminance() < 0.5f, wholeScreen = true)
    Box(Modifier.fillMaxSize().background(Color.Black).semantics { paneTitle = title; isTraversalGroup = true }) {
        if (!uiState.fromLink) {
            CameraPermissionGate(
                modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding(),
                state = permission,
            ) {
                QrScannerView(
                    onScanned = onScanned,
                    enabled = uiState.state == ScanState.Scanning,
                    onError = { cameraFailed = true },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        HoIconButton(
            HoIcons.Close,
            stringResource(R.string.scanner_close),
            onClose,
            style = if (onPage) HoIconButtonStyle.Soft else HoIconButtonStyle.Glass,
            // Drawn last to be on top, but the first thing on the screen for a screen reader.
            modifier = Modifier.semantics { isTraversalGroup = true; traversalIndex = -1f }.safeDrawingPadding().padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        )
        val panel = panelFor(uiState, cameraFailed, onScanAgain, onRetry, onOpenAsset, onHandOver, onRespond)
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
                    .semantics { heading() }
                    .announced(shown?.spoken.orEmpty()),
            ) {
                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) { shown?.content?.invoke() }
            }
        }
    }
}

@Composable
private fun panelFor(
    uiState: ScannerUiState,
    cameraFailed: Boolean,
    onScanAgain: () -> Unit,
    onRetry: () -> Unit,
    onOpenAsset: (String) -> Unit,
    onHandOver: (String) -> Unit,
    onRespond: (String) -> Unit,
): Panel? = when (val state = uiState.state) {
    ScanState.Scanning -> if (cameraFailed) {
        messagePanel(stringResource(R.string.scanner_failed_title), stringResource(R.string.scanner_camera_failed))
    } else {
        null
    }
    is ScanState.Resolved, ScanState.Resolving -> {
        val found = uiState.found
        when {
            found != null -> Panel(listOfNotNull(found.asset.name, found.summary(), found.hint(uiState.isUpToDate), uiState.ageNote()).joinToString(". ") { it.removeSuffix(".") } + ".") {
                Found(found, uiState, onScanAgain, onOpenAsset, onHandOver, onRespond)
            }
            uiState.isMissing -> messagePanel(
                stringResource(R.string.scanner_missing_title), stringResource(R.string.scanner_missing_message), onScanAgain, onRetry,
            )
            else -> Panel(stringResource(R.string.scanner_resolving)) { Resolving() }
        }
    }
    ScanState.NotAnAssetCode -> messagePanel(stringResource(R.string.scanner_not_asset_title), stringResource(R.string.scanner_not_asset_message), onScanAgain)
    ScanState.NotFound -> messagePanel(stringResource(R.string.scanner_not_found_title), stringResource(R.string.scanner_not_found_message), onScanAgain)
    ScanState.OfflineUnknown ->
        messagePanel(stringResource(R.string.scanner_offline_title), stringResource(R.string.scanner_offline_message), onScanAgain, onRetry)
    is ScanState.Failed -> messagePanel(stringResource(R.string.scanner_failed_title), state.error.message(), onScanAgain, onRetry)
}

private fun messagePanel(title: String, message: String, onScanAgain: (() -> Unit)? = null, onRetry: (() -> Unit)? = null) =
    Panel("$title. $message") { Message(title, message, onScanAgain, onRetry) }

/** That the card shows what the phone knew last, and since when; null while it is up to date. */
@Composable
private fun ScannerUiState.ageNote(): String? {
    if (isUpToDate != false) return null
    val why = stringResource(if (isOffline) R.string.scanner_offline_note else R.string.scanner_unchecked_note)
    val since = lastCheckedAt?.let { stringResource(R.string.scanner_last_checked, momentLabel(it)) } ?: stringResource(R.string.scanner_may_be_old)
    return "$why $since"
}

/** Who has it and how it is. */
@Composable
private fun FoundAsset.summary(): String {
    val status = asset.holderName?.let { stringResource(R.string.scanner_with, it) } ?: asset.status.label()
    return stringResource(R.string.scanner_status_condition, status, asset.condition.label().lowercase())
}

/**
 * What the user can do with it, if that needs words. Until the server has answered, a handover to
 * the user may be on its way here, so the reason why they can't have the item is not given yet.
 */
@Composable
private fun FoundAsset.hint(isUpToDate: Boolean?): String? = when {
    respondTo != null -> stringResource(R.string.scanner_for_you)
    block == null -> null
    isUpToDate == null -> stringResource(R.string.scanner_checking)
    else -> block.explanation(managers)
}

/** What the label belongs to, and what people do next. */
@Composable
private fun Found(
    found: FoundAsset,
    uiState: ScannerUiState,
    onScanAgain: () -> Unit,
    onOpenAsset: (String) -> Unit,
    onHandOver: (String) -> Unit,
    onRespond: (String) -> Unit,
) {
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
                // The tick says "the server confirmed this just now".
                if (uiState.isUpToDate == true) {
                    Box(
                        Modifier.align(Alignment.BottomEnd).offset(6.dp, 6.dp).size(28.dp)
                            .background(HandoverTheme.brand.raised, CircleShape).padding(3.dp)
                            .background(HandoverTheme.brand.seal, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(HoIcons.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                    }
                }
            }
            Column(Modifier.weight(1f).clearAndSetSemantics {}, verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                Text(asset.name, style = MaterialTheme.typography.titleLarge)
                Text(found.summary(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HoIconButton(HoIcons.Close, stringResource(R.string.scanner_scan_again), onScanAgain)
        }
        found.hint(uiState.isUpToDate)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.clearAndSetSemantics {}) }
        uiState.ageNote()?.let { note ->
            Row(Modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                Icon(HoIcons.CloudOff, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        FoundActions(found, onOpenAsset, onHandOver, onRespond)
    }
}

@Composable
private fun FoundActions(found: FoundAsset, onOpenAsset: (String) -> Unit, onHandOver: (String) -> Unit, onRespond: (String) -> Unit) {
    val main: Pair<String, () -> Unit>? = when {
        found.respondTo != null -> stringResource(R.string.scanner_respond) to { onRespond(found.respondTo) }
        found.canHandOver -> stringResource(R.string.scanner_hand_over) to { onHandOver(found.asset.key) }
        else -> null
    }
    val details: @Composable (Modifier) -> Unit = {
        HoButton(
            stringResource(R.string.scanner_details),
            { onOpenAsset(found.asset.key) },
            style = if (main != null) HoButtonStyle.Secondary else HoButtonStyle.Primary,
            modifier = it,
        )
    }
    when {
        main == null -> details(Modifier)
        // The longer label needs the whole width of a small phone.
        found.respondTo != null || isLargeText() -> Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            HoButton(main.first, main.second)
            details(Modifier)
        }
        else -> Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            details(Modifier.weight(1f))
            HoButton(main.first, main.second, modifier = Modifier.weight(1.3f))
        }
    }
}

@Composable
private fun Resolving() {
    Column(
        Modifier.fillMaxWidth().clearAndSetSemantics {},
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        CircularProgressIndicator()
        Text(stringResource(R.string.scanner_resolving), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun Message(
    title: String,
    message: String,
    onScanAgain: (() -> Unit)?,
    onRetry: (() -> Unit)?,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Column(Modifier.clearAndSetSemantics {}, verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (onRetry != null) HoButton(stringResource(R.string.scanner_try_again), onRetry, modifier = Modifier.padding(top = Spacing.sm))
        if (onScanAgain != null) {
            HoButton(
                stringResource(R.string.scanner_scan_again),
                onScanAgain,
                style = if (onRetry != null) HoButtonStyle.Text else HoButtonStyle.Primary,
                modifier = if (onRetry != null) Modifier else Modifier.padding(top = Spacing.sm),
            )
        }
    }
}

@Preview
@Composable
private fun ScannerNotFoundPreview() = HandoverTheme {
    ScannerScreen(ScannerUiState(ScanState.NotFound, fromLink = true), {}, {}, {}, {}, {}, {})
}
