package com.handover.core.designsystem.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.theme.HandoverTheme

enum class StatusTone { Neutral, Info, Success, Warning, Error }

/** A status label. It always shows text, so meaning never depends on colour alone. */
@Composable
fun StatusChip(text: String, tone: StatusTone, modifier: Modifier = Modifier) {
    val (containerTarget, contentTarget) = tone.colors()
    // A status that changes (Pending → Recorded) blends to its new colour instead of flashing.
    val fade = HandoverTheme.motion.gentle<Color>()
    val container by animateColorAsState(containerTarget, fade, label = "chip-container")
    val content by animateColorAsState(contentTarget, fade, label = "chip-content")
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = content,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .background(container, MaterialTheme.shapes.extraSmall)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

/** The colours of a [StatusChip] in this tone. */
@Immutable
data class ToneColors(val container: Color, val onContainer: Color)

@Composable
fun StatusTone.colors(): ToneColors {
    val status = HandoverTheme.statusColors
    val scheme = MaterialTheme.colorScheme
    return when (this) {
        StatusTone.Neutral -> ToneColors(scheme.surfaceVariant, scheme.onSurfaceVariant)
        StatusTone.Info -> ToneColors(status.infoContainer, status.onInfoContainer)
        StatusTone.Success -> ToneColors(status.successContainer, status.onSuccessContainer)
        StatusTone.Warning -> ToneColors(status.warningContainer, status.onWarningContainer)
        StatusTone.Error -> ToneColors(scheme.errorContainer, scheme.onErrorContainer)
    }
}
