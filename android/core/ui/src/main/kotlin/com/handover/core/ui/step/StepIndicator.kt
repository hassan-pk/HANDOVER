package com.handover.core.ui.step

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.ui.R

/**
 * Wizard progress: one bar per step, filled up to the current one. The new bar fills from its
 * start when the step changes. Screen readers hear "Step 2 of 4 · Receiver", also when it changes.
 */
@Composable
fun StepIndicator(steps: List<String>, currentStep: Int, modifier: Modifier = Modifier) {
    require(steps.isNotEmpty()) { "StepIndicator needs at least one step" }
    val index = currentStep.coerceIn(0, steps.lastIndex)
    val title = stringResource(R.string.ui_step_title, index + 1, steps.size, steps[index])
    val motion = HandoverTheme.motion
    val filled = remember { Animatable(index + if (motion.reduced) 1f else 0f) }
    LaunchedEffect(index, motion) { filled.animateTo(index + 1f, motion.gentle()) }
    val track = MaterialTheme.colorScheme.outlineVariant
    val fill = MaterialTheme.colorScheme.primary
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(
        modifier
            .fillMaxWidth()
            .height(6.dp)
            .clearAndSetSemantics {
                contentDescription = title
                liveRegion = LiveRegionMode.Polite
                progressBarRangeInfo = ProgressBarRangeInfo((index + 1f) / steps.size, 0f..1f, steps.size - 1)
            },
    ) {
        val gap = 6.dp.toPx()
        val each = (size.width - gap * (steps.size - 1)) / steps.size
        val radius = CornerRadius(size.height / 2)
        steps.indices.forEach { i ->
            val x = (each + gap) * (if (rtl) steps.lastIndex - i else i)
            drawRoundRect(track, Offset(x, 0f), Size(each, size.height), radius)
            val part = (filled.value - i).coerceIn(0f, 1f)
            if (part > 0f) {
                val width = (each * part).coerceAtLeast(size.height)
                drawRoundRect(fill, Offset(if (rtl) x + each - width else x, 0f), Size(width, size.height), radius)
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
