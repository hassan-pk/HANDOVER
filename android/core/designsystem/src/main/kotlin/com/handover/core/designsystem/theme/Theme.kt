package com.handover.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import com.handover.core.designsystem.motion.HandoverMotion
import com.handover.core.designsystem.motion.LocalHandoverMotion
import com.handover.core.designsystem.motion.rememberReducedMotion

private val LightColors = lightColorScheme(
    primary = Cobalt,
    onPrimary = White,
    primaryContainer = Cobalt050,
    onPrimaryContainer = Cobalt800,
    secondary = Ink,
    onSecondary = White,
    secondaryContainer = Mist,
    onSecondaryContainer = Ink,
    tertiary = Coral,
    onTertiary = CoralInk,
    background = White,
    onBackground = Ink,
    surface = White,
    onSurface = Ink,
    surfaceVariant = Mist,
    onSurfaceVariant = Slate,
    surfaceTint = Cobalt,
    surfaceContainerLowest = White,
    surfaceContainerLow = White,
    surfaceContainer = White,
    surfaceContainerHigh = White,
    surfaceContainerHighest = Mist,
    outline = LineStrong,
    outlineVariant = Line,
    error = Red600,
    onError = White,
    errorContainer = Red050,
    onErrorContainer = Red700,
)

private val DarkColors = darkColorScheme(
    primary = CobaltSoft,
    onPrimary = Ink,
    primaryContainer = Cobalt900,
    onPrimaryContainer = CobaltSoft,
    secondary = Snow,
    onSecondary = Ink,
    secondaryContainer = NightStrong,
    onSecondaryContainer = Snow,
    tertiary = Coral,
    onTertiary = CoralInk,
    background = Night,
    onBackground = Snow,
    surface = Night,
    onSurface = Snow,
    surfaceVariant = NightRaised,
    onSurfaceVariant = Fog,
    surfaceTint = CobaltSoft,
    surfaceContainerLowest = Night,
    surfaceContainerLow = NightRaised,
    surfaceContainer = NightRaised,
    surfaceContainerHigh = NightRaised,
    surfaceContainerHighest = NightStrong,
    outline = NightLineStrong,
    outlineVariant = NightLine,
    error = Red300,
    onError = Red950,
    errorContainer = Red950,
    onErrorContainer = Red300,
)

/**
 * The Handover theme. Dynamic colour is intentionally not used: the brand palette is part of
 * what makes receipts and screens recognisable across devices.
 *
 * Also provides the motion scheme ([HandoverTheme.motion]). [reduceMotion] defaults to the
 * system settings (animator duration scale 0, "Remove animations", TalkBack); pass a value to
 * force it, e.g. in tests.
 */
@Composable
fun HandoverTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    reduceMotion: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val reduced = reduceMotion ?: rememberReducedMotion()
    CompositionLocalProvider(
        LocalStatusColors provides if (darkTheme) DarkStatusColors else LightStatusColors,
        LocalBrandColors provides if (darkTheme) DarkBrandColors else LightBrandColors,
        LocalHandoverMotion provides if (reduced) HandoverMotion.Reduced else HandoverMotion.Standard,
    ) {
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

    /** Hero, dock, coral action and "on record" colours. */
    val brand: BrandColors
        @Composable @ReadOnlyComposable get() = LocalBrandColors.current

    /** Spring tokens as animation specs, already switched for reduced motion. */
    val motion: HandoverMotion
        @Composable @ReadOnlyComposable get() = LocalHandoverMotion.current
}
