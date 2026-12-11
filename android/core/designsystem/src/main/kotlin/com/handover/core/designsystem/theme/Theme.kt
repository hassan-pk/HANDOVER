package com.handover.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable

private val LightColors = lightColorScheme(
    primary = Blue600,
    onPrimary = Surface,
    primaryContainer = Blue050,
    onPrimaryContainer = Blue700,
    secondary = Navy900,
    onSecondary = Surface,
    secondaryContainer = Navy100,
    onSecondaryContainer = Navy900,
    tertiary = Navy700,
    onTertiary = Surface,
    background = Background,
    onBackground = Navy900,
    surface = Surface,
    onSurface = Navy900,
    surfaceVariant = SurfaceVariant,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = Surface,
    surfaceContainerLow = Surface,
    surfaceContainer = Surface,
    surfaceContainerHigh = SurfaceVariant,
    surfaceContainerHighest = SurfaceVariant,
    outline = Outline,
    outlineVariant = OutlineVariant,
    error = Red700,
    onError = Surface,
    errorContainer = Red050,
    onErrorContainer = Red700,
)

private val DarkColors = darkColorScheme(
    primary = Blue300,
    onPrimary = Navy900,
    primaryContainer = Blue700,
    onPrimaryContainer = Blue050,
    secondary = Navy100,
    onSecondary = Navy900,
    secondaryContainer = Navy700,
    onSecondaryContainer = Navy100,
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainerLowest = DarkBackground,
    surfaceContainerLow = DarkSurface,
    surfaceContainer = DarkSurface,
    surfaceContainerHigh = DarkSurfaceVariant,
    surfaceContainerHighest = DarkSurfaceVariant,
    outline = DarkOutline,
    outlineVariant = DarkOutline,
    error = Red300,
    onError = Red900,
    errorContainer = Red900,
    onErrorContainer = Red300,
)

/**
 * The Handover theme. Dynamic colour is intentionally not used: the brand palette is part of
 * what makes receipts and screens recognisable across devices.
 */
@Composable
fun HandoverTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalStatusColors provides if (darkTheme) DarkStatusColors else LightStatusColors) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = HandoverTypography,
            shapes = HandoverShapes,
            content = content,
        )
    }
}

/** Access to Handover-specific theme values: `HandoverTheme.statusColors.success`. */
object HandoverTheme {
    val statusColors: StatusColors
        @Composable @ReadOnlyComposable get() = LocalStatusColors.current
}
