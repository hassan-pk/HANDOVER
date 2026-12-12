package com.handover.feature.handover.success

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.LoadingState
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Sizes
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.model.SyncState
import com.handover.core.ui.ConfirmationMark
import com.handover.core.ui.message
import com.handover.core.ui.receipt.ReceiptStatusBanner
import com.handover.core.ui.syncErrorMessageRes
import com.handover.feature.handover.R
import com.handover.feature.handover.common.partiesLine
import com.handover.feature.handover.common.receiptSyncState

@Composable
internal fun HandoverSuccessRoute(
    onDone: () -> Unit,
    onViewHandover: (handoverKey: String) -> Unit,
    onResubmit: (draftId: String) -> Unit,
    viewModel: HandoverSuccessViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val event = uiState.event
    val failure = (event as? SuccessEvent.Failed)?.error?.message()
    LaunchedEffect(event) {
        when (event) {
            null -> return@LaunchedEffect
            is SuccessEvent.Resubmit -> onResubmit(event.draftId)
            SuccessEvent.Discarded -> onDone()
            is SuccessEvent.Failed -> failure?.let { snackbarHostState.showSnackbar(it) }
        }
        viewModel.onEventHandled()
    }
    BackHandler(onBack = onDone)
    HandoverSuccessScreen(
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        onDone = onDone,
        onViewHandover = { uiState.handover?.key?.let(onViewHandover) },
        onRetry = viewModel::retry,
        onResubmit = viewModel::editAndResubmit,
        onDiscard = viewModel::discard,
    )
}

@Composable
internal fun HandoverSuccessScreen(
    uiState: HandoverSuccessUiState,
    onDone: () -> Unit,
    onViewHandover: () -> Unit,
    onRetry: () -> Unit,
    onResubmit: () -> Unit,
    onDiscard: () -> Unit,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    Scaffold(containerColor = MaterialTheme.colorScheme.background, snackbarHost = { SnackbarHost(snackbarHostState) }) { padding ->
        val handover = uiState.handover
        if (uiState.isLoading) {
            LoadingState(Modifier.padding(padding))
            return@Scaffold
        }
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(Spacing.screen),
            verticalArrangement = Arrangement.spacedBy(Spacing.lg, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val (icon, tint) = when (handover?.syncState) {
                SyncState.Recorded -> Icons.Outlined.CheckCircle to HandoverTheme.statusColors.success
                SyncState.Failed -> Icons.Outlined.ErrorOutline to MaterialTheme.colorScheme.error
                else -> Icons.Outlined.CloudUpload to MaterialTheme.colorScheme.primary
            }
            // Pops in; a ring ripples out once the server has confirmed the handover.
            ConfirmationMark(
                icon = icon,
                tint = tint,
                celebrate = handover?.syncState == SyncState.Recorded,
                size = Sizes.iconLg * 2,
            )
            Text(
                stringResource(
                    when {
                        handover == null -> R.string.success_title_gone
                        uiState.isResponse -> R.string.success_title_response
                        else -> R.string.success_title
                    },
                ),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            if (handover != null) {
                Text(
                    listOfNotNull(handover.assetName, partiesLine(handover, null)).joinToString("\n"),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
                ReceiptStatusBanner(
                    state = handover.receiptSyncState,
                    detail = when (handover.syncState) {
                        SyncState.Pending -> stringResource(R.string.success_pending_detail)
                        SyncState.Recorded -> stringResource(if (uiState.isResponse) R.string.success_recorded_response else R.string.success_recorded_detail)
                        SyncState.Failed -> stringResource(syncErrorMessageRes(handover.syncErrorCode))
                    },
                )
                if (handover.syncState == SyncState.Failed) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        if (uiState.canResubmit) {
                            HoButton(stringResource(R.string.details_edit_resubmit), onResubmit, fullWidth = false, loading = uiState.isWorking)
                        } else {
                            HoButton(stringResource(R.string.details_retry), onRetry, fullWidth = false)
                        }
                        HoButton(stringResource(R.string.details_discard), onDiscard, style = HoButtonStyle.Text, fullWidth = false)
                    }
                }
                HoButton(stringResource(R.string.success_view), onViewHandover, style = HoButtonStyle.Secondary)
            }
            HoButton(stringResource(R.string.success_done), onDone)
        }
    }
}
