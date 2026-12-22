package com.handover.core.ui.asset

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.handover.core.model.HandoverBlock
import com.handover.core.ui.R

/**
 * Why an asset cannot be handed over now, or null when its status says enough. [managers] are the
 * people who can give it out, for a member who may not.
 */
@Composable
fun HandoverBlock.explanation(managers: List<String> = emptyList()): String? = when (this) {
    HandoverBlock.PendingHandover -> stringResource(R.string.ui_asset_handover_pending)
    HandoverBlock.HeldBySomeoneElse -> stringResource(R.string.ui_asset_held_by_other)
    HandoverBlock.AssetNotRecorded -> stringResource(R.string.ui_asset_not_recorded)
    HandoverBlock.IssueNeedsManager -> when (managers.size) {
        0 -> stringResource(R.string.ui_asset_ask_manager)
        1 -> stringResource(R.string.ui_asset_ask_person, managers[0])
        else -> stringResource(R.string.ui_asset_ask_either, managers[0], managers[1])
    }
    HandoverBlock.AssetNotAvailable, HandoverBlock.NotHolder -> null
}
