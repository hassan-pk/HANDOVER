package com.handover.core.designsystem.theme

import android.provider.Settings
import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.handover.core.designsystem.R

/**
 * Onest (SIL Open Font License, see `core/designsystem/licenses/Onest-OFL.txt`), one variable file
 * for every weight. It covers Latin and Cyrillic; Android falls back to the system font for any
 * other script, so names in Arabic, Urdu or Chinese still render.
 */
@OptIn(ExperimentalTextApi::class)
private val Onest = FontFamily(
    listOf(400, 500, 600, 650, 700, 800).map { weight ->
        Font(R.font.onest, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
    },
)

private fun style(size: Int, line: Int, weight: Int, tracking: Double = 0.0, lineBreak: LineBreak = LineBreak.Unspecified) = TextStyle(
    fontFamily = Onest,
    fontWeight = FontWeight(weight),
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = tracking.em,
    lineBreak = lineBreak,
)

/** Large text breaks into lines of similar length, instead of leaving one word on the last line. */
private fun headline(size: Int, line: Int, tracking: Double) = style(size, line, 700, tracking, LineBreak.Heading)

internal val HandoverTypography = Typography(
    displaySmall = headline(34, 40, -0.025),
    headlineLarge = headline(32, 38, -0.025),
    headlineMedium = headline(28, 34, -0.02),
    headlineSmall = headline(24, 30, -0.02),
    titleLarge = headline(20, 26, -0.01),
    titleMedium = style(17, 23, 700, -0.005, LineBreak.Heading),
    titleSmall = style(15, 20, 600, lineBreak = LineBreak.Heading),
    bodyLarge = style(16, 24, 400),
    bodyMedium = style(14, 20, 400),
    bodySmall = style(13, 18, 400),
    labelLarge = style(16, 20, 650),
    labelMedium = style(13, 18, 600),
    labelSmall = style(12, 16, 600),
)
