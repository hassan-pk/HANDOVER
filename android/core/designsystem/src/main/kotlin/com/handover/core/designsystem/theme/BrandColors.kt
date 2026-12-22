package com.handover.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Brand surfaces that Material 3's ColorScheme has no role for. Text on `x` always uses `onX`.
 *
 * - [fill]: the filled primary button (the same cobalt in both themes, unlike `primary`, which is
 *   a lighter tint in the dark theme because it is also a text colour there);
 * - [hero]: the coloured top of Home, Profile and the sign-in screens;
 * - [action]: the coral of the Scan button and of "needs you" dots;
 * - [seal]: the full-screen "on record" confirmation; [sealGlow] is the burst behind it;
 * - [dock]: the floating navigation bar;
 * - [quiet]: chips and secondary buttons. A tint rather than a solid colour, so that they keep
 *   their shape on the page, on a grey card and on a raised panel alike;
 * - [shadow]: solid, because Android applies its own (low) shadow strength on top of it.
 */
@Immutable
data class BrandColors(
    val fill: Color,
    val onFill: Color,
    val hero: Color,
    val onHero: Color,
    val onHeroMuted: Color,
    val action: Color,
    val onAction: Color,
    val seal: Color,
    val sealGlow: Color,
    val onSeal: Color,
    val dock: Color,
    val onDock: Color,
    val onDockMuted: Color,
    /** Cards that sit on top of a hero or on a [Color] field: white, or raised night. */
    val raised: Color,
    val shadow: Color,
    val quiet: Color,
)

internal val LightBrandColors = BrandColors(
    fill = Cobalt,
    onFill = White,
    hero = Cobalt,
    onHero = White,
    onHeroMuted = Color(0xFFDDE5FF),
    action = Coral,
    onAction = CoralInk,
    seal = Green600,
    sealGlow = Green700,
    onSeal = White,
    dock = Ink,
    onDock = White,
    onDockMuted = Color(0xFFB9C3E2),
    raised = White,
    shadow = Ink,
    quiet = Color(0x145069B4),
)

internal val DarkBrandColors = LightBrandColors.copy(
    hero = CobaltDeep,
    onHeroMuted = Color(0xFFD5DFFF),
    dock = NightStrong,
    raised = NightRaised,
    shadow = Color.Black,
    quiet = Color(0x24617BDA),
)

internal val LocalBrandColors = staticCompositionLocalOf { LightBrandColors }

/** The six steps of the condition scale, worst first. Always shown together with the step's name. */
val ConditionScaleColors: List<Color> = listOf(
    Color(0xFFD3322B), Color(0xFFF0642F), Color(0xFFF0962B), Color(0xFFDCB51C), Color(0xFF4DB07F), Color(0xFF12805C),
)
