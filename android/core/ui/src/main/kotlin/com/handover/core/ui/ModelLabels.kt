package com.handover.core.ui

import androidx.annotation.StringRes
import androidx.compose.material.icons.outlined.Info
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.res.stringResource
import com.handover.core.designsystem.component.StatusTone
import com.handover.core.model.AssetCondition
import com.handover.core.model.AssetStatus
import com.handover.core.model.DiscrepancyType

// User-facing labels and tones for domain enums. Screens should use these instead of `name`,
// so wording stays consistent and translatable.

@get:StringRes
val AssetCondition.labelRes: Int
    get() = when (this) {
        AssetCondition.New -> R.string.ui_condition_new
        AssetCondition.Good -> R.string.ui_condition_good
        AssetCondition.Fair -> R.string.ui_condition_fair
        AssetCondition.Poor -> R.string.ui_condition_poor
        AssetCondition.Damaged -> R.string.ui_condition_damaged
        AssetCondition.Unusable -> R.string.ui_condition_unusable
    }

/** What the step looks like in real life, so two people choose the same one. */
@get:StringRes
val AssetCondition.descriptionRes: Int
    get() = when (this) {
        AssetCondition.New -> R.string.ui_condition_new_description
        AssetCondition.Good -> R.string.ui_condition_good_description
        AssetCondition.Fair -> R.string.ui_condition_fair_description
        AssetCondition.Poor -> R.string.ui_condition_poor_description
        AssetCondition.Damaged -> R.string.ui_condition_damaged_description
        AssetCondition.Unusable -> R.string.ui_condition_unusable_description
    }

/** Colour hint for a condition: new/good read as healthy, damaged/unusable as a problem. */
val AssetCondition.tone: StatusTone
    get() = when (this) {
        AssetCondition.New, AssetCondition.Good -> StatusTone.Success
        AssetCondition.Fair -> StatusTone.Neutral
        AssetCondition.Poor -> StatusTone.Warning
        AssetCondition.Damaged, AssetCondition.Unusable -> StatusTone.Error
    }

@get:StringRes
val AssetStatus.labelRes: Int
    get() = when (this) {
        AssetStatus.Available -> R.string.ui_asset_status_available
        AssetStatus.Assigned -> R.string.ui_asset_status_assigned
        AssetStatus.Maintenance -> R.string.ui_asset_status_maintenance
        AssetStatus.Retired -> R.string.ui_asset_status_retired
        AssetStatus.Lost -> R.string.ui_asset_status_lost
    }

val AssetStatus.tone: StatusTone
    get() = when (this) {
        AssetStatus.Available -> StatusTone.Success
        AssetStatus.Assigned -> StatusTone.Info
        AssetStatus.Maintenance -> StatusTone.Warning
        AssetStatus.Retired -> StatusTone.Neutral
        AssetStatus.Lost -> StatusTone.Error
    }

@get:StringRes
val DiscrepancyType.labelRes: Int
    get() = when (this) {
        DiscrepancyType.Damage -> R.string.ui_discrepancy_damage
        DiscrepancyType.MissingAccessory -> R.string.ui_discrepancy_missing_accessory
        DiscrepancyType.WrongItem -> R.string.ui_discrepancy_wrong_item
        DiscrepancyType.SerialMismatch -> R.string.ui_discrepancy_serial_mismatch
        DiscrepancyType.Other -> R.string.ui_discrepancy_other
    }

@Composable
@ReadOnlyComposable
fun AssetCondition.label(): String = stringResource(labelRes)

@Composable
@ReadOnlyComposable
fun AssetStatus.label(): String = stringResource(labelRes)

@Composable
@ReadOnlyComposable
fun DiscrepancyType.label(): String = stringResource(labelRes)
