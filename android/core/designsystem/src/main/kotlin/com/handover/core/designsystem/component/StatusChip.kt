package com.handover.core.designsystem.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing

enum class StatusTone { Neutral, Info, Success, Warning, Error }

/** A status label. It always shows text, so meaning never depends on colour alone. */
@Composable
fun StatusChip(text: String, tone: StatusTone, modifier: Modifier = Modifier) {
    val (containerTarget, contentTarget) = toneColors(tone)
    // A status that changes (Pending → Recorded) blends to its new colour instead of flashing.
    val fade = HandoverTheme.motion.gentle<Color>()
    val container by animateColorAsState(containerTarget, fade, label = "chip-container")
    val content by animateColorAsState(contentTarget, fade, label = "chip-content")
    Row(
        modifier = modifier
            .background(container, MaterialTheme.shapes.extraSmall)
            .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).background(content, CircleShape))
        Text(text, style = MaterialTheme.typography.labelMedium, color = content)
    }
}

@Composable
private fun toneColors(tone: StatusTone): Pair<Color, Color> {
    val status = HandoverTheme.statusColors
    val scheme = MaterialTheme.colorScheme
    return when (tone) {
        StatusTone.Neutral -> scheme.surfaceVariant to scheme.onSurfaceVariant
        StatusTone.Info -> status.infoContainer to status.onInfoContainer
        StatusTone.Success -> status.successContainer to status.onSuccessContainer
        StatusTone.Warning -> status.warningContainer to status.onWarningContainer
        StatusTone.Error -> scheme.errorContainer to scheme.onErrorContainer
    }
}
