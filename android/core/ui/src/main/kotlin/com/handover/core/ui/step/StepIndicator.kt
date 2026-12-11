package com.handover.core.ui.step

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.ui.R

/**
 * Wizard progress: "Step 2 of 4 · Receiver", a linear bar, and (when [showLabels]) every step label
 * with completed and current steps emphasised. [currentStep] is zero-based and clamped to [steps].
 */
@Composable
fun StepIndicator(
    steps: List<String>,
    currentStep: Int,
    modifier: Modifier = Modifier,
    showLabels: Boolean = true,
) {
    require(steps.isNotEmpty()) { "StepIndicator needs at least one step" }
    val index = currentStep.coerceIn(0, steps.lastIndex)
    val title = stringResource(R.string.ui_step_title, index + 1, steps.size, steps[index])
    val fraction = (index + 1).toFloat() / steps.size

    Column(
        modifier
            .fillMaxWidth()
            .clearAndSetSemantics {
                contentDescription = title
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f, steps.size - 1)
            },
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(), drawStopIndicator = {})
        if (showLabels && steps.size > 1) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                steps.forEachIndexed { i, label ->
                    Text(
                        label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (i == index) FontWeight.Bold else FontWeight.Normal,
                        color = if (i <= index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = when (i) {
                            0 -> TextAlign.Start
                            steps.lastIndex -> TextAlign.End
                            else -> TextAlign.Center
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun StepIndicatorPreview() = HandoverTheme {
    StepIndicator(
        steps = listOf("Asset", "Receiver", "Inspection", "Review"),
        currentStep = 1,
        modifier = Modifier.padding(Spacing.lg),
    )
}
