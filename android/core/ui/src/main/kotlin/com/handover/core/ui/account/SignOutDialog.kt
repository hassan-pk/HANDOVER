package com.handover.core.ui.account

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.ui.R

/**
 * Asks before signing out, which deletes everything stored on this phone. When records never reached
 * the server ([waiting] to be sent, or [refused] by it) it says how many would be lost, and staying
 * is the main choice.
 */
@Composable
fun SignOutDialog(waiting: Int, refused: Int, onSignOut: () -> Unit, onDismiss: () -> Unit) {
    val unsent = waiting + refused
    if (unsent == 0) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.sign_out_title)) },
            text = { Text(stringResource(R.string.sign_out_message)) },
            confirmButton = { HoButton(stringResource(R.string.sign_out_confirm), onSignOut, fullWidth = false) },
            dismissButton = { HoButton(stringResource(R.string.sign_out_cancel), onDismiss, style = HoButtonStyle.Text, fullWidth = false) },
        )
        return
    }
    val message = listOfNotNull(
        if (waiting > 0) pluralStringResource(R.plurals.sign_out_waiting, waiting, waiting) else null,
        if (refused > 0) pluralStringResource(R.plurals.sign_out_refused, refused, refused) else null,
        pluralStringResource(R.plurals.sign_out_loss, unsent),
    ).joinToString(" ")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pluralStringResource(R.plurals.sign_out_unsent_title, unsent, unsent)) },
        text = { Text(message) },
        confirmButton = { HoButton(stringResource(R.string.sign_out_stay), onDismiss) },
        dismissButton = {
            HoButton(pluralStringResource(R.plurals.sign_out_and_lose, unsent, unsent), onSignOut, style = HoButtonStyle.TextDestructive)
        },
    )
}
