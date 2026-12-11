package com.handover.core.ui.condition

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Sizes
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.model.AssetCondition
import com.handover.core.ui.R
import com.handover.core.ui.colors
import com.handover.core.ui.label
import com.handover.core.ui.tone

/**
 * Pick an [AssetCondition]. Each option shows its label plus a colour dot (never colour alone);
 * the selected chip takes its tone's container colour. When [previous] is known, a
 * "Same as before: Good" quick action selects it in one tap, which is the fast path of a handover.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConditionSelector(
    selected: AssetCondition?,
    onSelect: (AssetCondition) -> Unit,
    modifier: Modifier = Modifier,
    previous: AssetCondition? = null,
    enabled: Boolean = true,
    options: List<AssetCondition> = AssetCondition.entries,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        if (previous != null && previous != selected) {
            AssistChip(
                onClick = { onSelect(previous) },
                enabled = enabled,
                label = { Text(stringResource(R.string.ui_condition_same_as_before, previous.label())) },
                leadingIcon = { Icon(Icons.Outlined.History, contentDescription = null, Modifier.size(Sizes.iconSm)) },
            )
        }
        FlowRow(
            modifier = Modifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            options.forEach { condition ->
                val tone = condition.tone.colors()
                val isSelected = condition == selected
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelect(condition) },
                    enabled = enabled,
                    label = { Text(condition.label()) },
                    leadingIcon = { Box(Modifier.padding(start = Spacing.xs).size(8.dp).background(tone.accent, CircleShape)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = tone.container,
                        selectedLabelColor = tone.onContainer,
                    ),
                    modifier = Modifier.semantics { role = Role.RadioButton },
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun ConditionSelectorPreview() = HandoverTheme {
    ConditionSelector(
        selected = AssetCondition.Fair,
        onSelect = {},
        previous = AssetCondition.Good,
        modifier = Modifier.padding(Spacing.lg),
    )
}

@Preview(showBackground = true)
@Composable
private fun ConditionSelectorDamagedPreview() = HandoverTheme(darkTheme = true) {
    ConditionSelector(selected = AssetCondition.Damaged, onSelect = {}, modifier = Modifier.padding(Spacing.lg))
}
