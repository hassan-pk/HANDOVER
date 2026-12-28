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
 * the server ([waiting] to be sent, or [refused] by it, of which [unexplained] failed without a refusal)
 * or handovers are [unfinished], it says how many would be lost, and staying is the main choice.
 */
@Composable
fun SignOutDialog(waiting: Int, refused: Int, unexplained: Int = 0, unfinished: Int = 0, onSignOut: () -> Unit, onDismiss: () -> Unit) {
    val total = waiting + refused + unfinished
    if (total == 0) {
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
        (refused - unexplained).takeIf { it > 0 }?.let { pluralStringResource(R.plurals.sign_out_refused, it, it) },
        if (unexplained > 0) pluralStringResource(R.plurals.sign_out_unexplained, unexplained, unexplained) else null,
        if (unfinished > 0) pluralStringResource(R.plurals.sign_out_unfinished, unfinished, unfinished) else null,
        pluralStringResource(R.plurals.sign_out_loss, total),
    ).joinToString(" ")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sign_out_unsent_title, workLeft(waiting + refused, unfinished))) },
        text = { Text(message) },
        confirmButton = { HoButton(stringResource(R.string.sign_out_stay), onDismiss) },
        dismissButton = {
            HoButton(pluralStringResource(R.plurals.sign_out_and_lose, total), onSignOut, style = HoButtonStyle.TextDestructive)
        },
    )
}

/** "2 records and 1 unfinished handover": what is only on this phone, for a sentence. At least one of them is not zero. */
@Composable
fun workLeft(records: Int, unfinished: Int): String {
    val unsent = pluralStringResource(R.plurals.work_left_records, records, records)
    val begun = pluralStringResource(R.plurals.work_left_unfinished, unfinished, unfinished)
    return when {
        unfinished == 0 -> unsent
        records == 0 -> begun
        else -> stringResource(R.string.work_left_both, unsent, begun)
    }
}
