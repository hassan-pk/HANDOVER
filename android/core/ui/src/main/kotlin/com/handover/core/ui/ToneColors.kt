package com.handover.core.ui

import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.error
import com.handover.core.designsystem.component.StatusTone
import com.handover.core.designsystem.theme.HandoverTheme

/** Accent, container and on-container colours for a [StatusTone], mirroring StatusChip. */
@Immutable
internal data class ToneColors(val accent: Color, val container: Color, val onContainer: Color)

@Composable
@ReadOnlyComposable
internal fun StatusTone.colors(): ToneColors {
    val status = HandoverTheme.statusColors
    val scheme = MaterialTheme.colorScheme
    return when (this) {
        StatusTone.Neutral -> ToneColors(scheme.onSurfaceVariant, scheme.surfaceVariant, scheme.onSurfaceVariant)
        StatusTone.Info -> ToneColors(status.info, status.infoContainer, status.onInfoContainer)
        StatusTone.Success -> ToneColors(status.success, status.successContainer, status.onSuccessContainer)
        StatusTone.Warning -> ToneColors(status.warning, status.warningContainer, status.onWarningContainer)
        StatusTone.Error -> ToneColors(scheme.error, scheme.errorContainer, scheme.onErrorContainer)
    }
}
