package com.handover.core.designsystem.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.handover.core.designsystem.motion.PRESSED_SCALE_LARGE
import com.handover.core.designsystem.motion.pressScale
import com.handover.core.designsystem.theme.Spacing

/** Flat, outlined card used for list items and grouped content. Clickable when [onClick] is set. */
@Composable
fun HoCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface)
    val border = BorderStroke(CardDefaults.outlinedCardBorder().width, MaterialTheme.colorScheme.outlineVariant)
    val inner: @Composable ColumnScope.() -> Unit = { Column(Modifier.padding(Spacing.lg), content = content) }
    if (onClick != null) {
        val interactionSource = remember { MutableInteractionSource() }
        OutlinedCard(
            onClick = onClick,
            modifier = modifier.pressScale(interactionSource, PRESSED_SCALE_LARGE).fillMaxWidth(),
            colors = colors,
            border = border,
            interactionSource = interactionSource,
            content = inner,
        )
    } else {
        OutlinedCard(modifier = modifier.fillMaxWidth(), colors = colors, border = border, content = inner)
    }
}

/** Small uppercase heading that separates groups of content on a screen. */
@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(vertical = Spacing.sm),
    )
}

