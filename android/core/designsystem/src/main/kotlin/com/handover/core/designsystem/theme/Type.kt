package com.handover.core.designsystem.theme

import android.provider.Settings
import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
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

private fun style(size: Int, line: Int, weight: Int, tracking: Double = 0.0) = TextStyle(
    fontFamily = Onest,
    fontWeight = FontWeight(weight),
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = tracking.em,
)

internal val HandoverTypography = Typography(
    displaySmall = style(34, 40, 700, -0.025),
    headlineLarge = style(32, 38, 700, -0.025),
    headlineMedium = style(28, 34, 700, -0.02),
    headlineSmall = style(24, 30, 700, -0.02),
    titleLarge = style(20, 26, 700, -0.01),
    titleMedium = style(17, 23, 700, -0.005),
    titleSmall = style(15, 20, 600),
    bodyLarge = style(16, 24, 400),
    bodyMedium = style(14, 20, 400),
    bodySmall = style(13, 18, 400),
    labelLarge = style(16, 20, 650),
    labelMedium = style(13, 18, 600),
    labelSmall = style(12, 16, 600),
)
