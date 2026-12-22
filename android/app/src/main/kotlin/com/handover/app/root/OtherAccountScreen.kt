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

/**
 * Someone signed in on a phone that still holds records of another account. Says how many, and
 * nothing about whose they are. Keeping them is the main choice; deleting them asks once more.
 */
@Composable
internal fun OtherAccountScreen(unsentRecords: Int, isBusy: Boolean, onUseOtherAccount: () -> Unit, onDelete: () -> Unit) {
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(Spacing.screen),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        EmptyState(
            icon = HoIcons.Lock,
            title = stringResource(R.string.other_account_title),
            message = pluralStringResource(R.plurals.other_account_message, unsentRecords, unsentRecords),
            scrolls = false,
        )
        HoButton(stringResource(R.string.other_account_sign_in), onUseOtherAccount, enabled = !isBusy)
        HoButton(
            pluralStringResource(R.plurals.other_account_delete, unsentRecords),
            { confirmDelete = true },
            style = HoButtonStyle.TextDestructive,
            enabled = !isBusy,
            loading = isBusy,
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(pluralStringResource(R.plurals.other_account_confirm_title, unsentRecords, unsentRecords)) },
            text = { Text(pluralStringResource(R.plurals.other_account_confirm_message, unsentRecords)) },
            confirmButton = { HoButton(pluralStringResource(R.plurals.other_account_keep, unsentRecords), { confirmDelete = false }) },
            dismissButton = {
                HoButton(
                    stringResource(R.string.other_account_confirm_delete),
                    {
                        confirmDelete = false
                        onDelete()
                    },
                    style = HoButtonStyle.TextDestructive,
                )
            },
        )
    }
}
