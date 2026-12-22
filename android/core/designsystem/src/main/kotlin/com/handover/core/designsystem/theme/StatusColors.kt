package com.handover.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Semantic status colours that Material 3's ColorScheme does not provide. */
@Immutable
data class StatusColors(
    val success: Color,
    val onSuccessContainer: Color,
    val successContainer: Color,
    val warning: Color,
    val onWarningContainer: Color,
    val warningContainer: Color,
    val info: Color,
    val onInfoContainer: Color,
    val infoContainer: Color,
)

internal val LightStatusColors = StatusColors(
    success = Green600,
    onSuccessContainer = SuccessText,
    successContainer = Success050,
    warning = AttentionText,
    onWarningContainer = AttentionText,
    warningContainer = Attention050,
    info = Cobalt,
    onInfoContainer = Cobalt800,
    infoContainer = Cobalt050,
)

internal val DarkStatusColors = StatusColors(
    success = Green300,
    onSuccessContainer = Green300,
    successContainer = Green950,
    warning = Attention300,
    onWarningContainer = Attention300,
    warningContainer = Attention950,
    info = CobaltSoft,
    onInfoContainer = CobaltSoft,
    infoContainer = Cobalt900,
)

internal val LocalStatusColors = staticCompositionLocalOf { LightStatusColors }
