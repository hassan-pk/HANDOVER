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
    success = Green700,
    onSuccessContainer = Green700,
    successContainer = Green050,
    warning = Amber700,
    onWarningContainer = Amber700,
    warningContainer = Amber050,
    info = Blue700,
    onInfoContainer = Blue700,
    infoContainer = Blue050,
)

internal val DarkStatusColors = StatusColors(
    success = Green300,
    onSuccessContainer = Green300,
    successContainer = Green900,
    warning = Amber300,
    onWarningContainer = Amber300,
    warningContainer = Amber900,
    info = Blue300,
    onInfoContainer = Blue300,
    infoContainer = Navy700,
)

internal val LocalStatusColors = staticCompositionLocalOf { LightStatusColors }
