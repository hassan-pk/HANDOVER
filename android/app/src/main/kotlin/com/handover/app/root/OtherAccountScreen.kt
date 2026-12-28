package com.handover.app.root

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.handover.app.R
import com.handover.core.designsystem.component.EmptyState
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.ui.account.workLeft

/**
 * Someone signed in on a phone that still holds unsent records or unfinished handovers of another account.
 * Says how many, and nothing about whose they are. Keeping them is the main choice; deleting them asks once more.
 */
@Composable
internal fun OtherAccountScreen(unsentRecords: Int, unfinished: Int, isBusy: Boolean, onUseOtherAccount: () -> Unit, onDelete: () -> Unit) {
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(Spacing.screen),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        EmptyState(
            icon = HoIcons.Lock,
            title = stringResource(R.string.other_account_title),
            message = otherAccountMessage(unsentRecords, unfinished),
            scrolls = false,
        )
        HoButton(stringResource(R.string.other_account_sign_in), onUseOtherAccount, enabled = !isBusy)
        HoButton(
            pluralStringResource(R.plurals.other_account_delete, unsentRecords + unfinished),
            { confirmDelete = true },
            style = HoButtonStyle.TextDestructive,
            enabled = !isBusy,
            loading = isBusy,
        )
    }
    if (confirmDelete) {
        DeleteWorkDialog(
            unsentRecords, unfinished,
            onDelete = {
                confirmDelete = false
                onDelete()
            },
            onKeep = { confirmDelete = false },
        )
    }
}

@Composable
internal fun DeleteWorkDialog(unsentRecords: Int, unfinished: Int, onDelete: () -> Unit, onKeep: () -> Unit) {
    val total = unsentRecords + unfinished
    AlertDialog(
        onDismissRequest = onKeep,
        title = { Text(stringResource(R.string.other_account_confirm_title, workLeft(unsentRecords, unfinished))) },
        text = { Text(pluralStringResource(R.plurals.other_account_confirm_message, total)) },
        confirmButton = { HoButton(pluralStringResource(R.plurals.other_account_keep, total), onKeep) },
        dismissButton = { HoButton(stringResource(R.string.other_account_confirm_delete), onDelete, style = HoButtonStyle.TextDestructive) },
    )
}

@Composable
private fun otherAccountMessage(unsentRecords: Int, unfinished: Int): String = when {
    unfinished == 0 -> pluralStringResource(R.plurals.other_account_message, unsentRecords, unsentRecords)
    unsentRecords == 0 -> pluralStringResource(R.plurals.other_account_unfinished_message, unfinished, unfinished)
    else -> stringResource(
        R.string.other_account_both_message,
        pluralStringResource(R.plurals.other_account_not_sent, unsentRecords, unsentRecords),
        pluralStringResource(R.plurals.other_account_unfinished, unfinished, unfinished),
    )
}
