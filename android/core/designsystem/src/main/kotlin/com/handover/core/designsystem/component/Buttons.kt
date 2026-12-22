package com.handover.core.designsystem.component

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.R
import com.handover.core.designsystem.motion.focusRing
import com.handover.core.designsystem.motion.pressScale
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Sizes
import com.handover.core.designsystem.theme.Spacing

/**
 * [Primary] is the one main action of a screen; [Secondary] a quiet filled alternative; [Text] the
 * least prominent. [Glass] and [Inverse] are the secondary and primary actions on a coloured field
 * (a hero, the "on record" screen, the scanner); [GlassOnInk] is [Glass] where that field is almost
 * black. [TextDestructive] throws something away: discard, remove, sign out with a loss.
 */
enum class HoButtonStyle { Primary, Secondary, Text, TextDestructive, Destructive, Glass, GlassOnInk, Inverse }

/** For a [HoButtonStyle.Text] button at the edge of the page: its words line up with that edge. */
enum class HoButtonEdge { None, Start, End }

/**
 * The app's single button component. While [loading] is true the button is disabled and shows a
 * spinner, so a double tap can never submit twice.
 */
@Composable
fun HoButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: HoButtonStyle = HoButtonStyle.Primary,
    enabled: Boolean = true,
    loading: Boolean = false,
    leadingIcon: ImageVector? = null,
    fullWidth: Boolean = true,
    edge: HoButtonEdge = HoButtonEdge.None,
) {
    // Press feedback: a subtle spring scale, observed from the button's own interactions.
    val interactionSource = remember { MutableInteractionSource() }
    val scheme = MaterialTheme.colorScheme
    val brand = HandoverTheme.brand
    val busy = stringResource(R.string.ds_loading)
    val onColor = style == HoButtonStyle.Glass || style == HoButtonStyle.GlassOnInk || style == HoButtonStyle.Inverse
    val sized = modifier
        .offset(
            x = when (edge) {
                HoButtonEdge.None -> 0.dp
                HoButtonEdge.Start -> -Spacing.lg
                HoButtonEdge.End -> Spacing.lg
            },
        )
        .pressScale(interactionSource)
        .focusRing(interactionSource, MaterialTheme.shapes.medium, if (onColor) Color.White else scheme.onBackground)
        .heightIn(min = Sizes.buttonHeight)
        .then(if (fullWidth) Modifier.fillMaxWidth() else Modifier)
        .semantics { if (loading) stateDescription = busy }
    val isEnabled = enabled && !loading
    val padding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.md)
    val content: @Composable () -> Unit = { ButtonContent(text, loading, leadingIcon) }

    if (style == HoButtonStyle.Text || style == HoButtonStyle.TextDestructive) {
        val colors = ButtonDefaults.textButtonColors(contentColor = if (style == HoButtonStyle.Text) scheme.primary else scheme.error)
        TextButton(onClick, sized, isEnabled, shape = MaterialTheme.shapes.medium, colors = colors, contentPadding = padding, interactionSource = interactionSource) {
            content()
        }
        return
    }
    val (container, onContainer) = when (style) {
        HoButtonStyle.Secondary -> brand.quiet to scheme.onSurface
        HoButtonStyle.Destructive -> scheme.error to scheme.onError
        HoButtonStyle.Glass -> GLASS to Color.White
        HoButtonStyle.GlassOnInk -> GLASS_ON_INK to Color.White
        HoButtonStyle.Inverse -> Color.White to INVERSE_INK
        else -> brand.fill to brand.onFill
    }
    // While loading the button keeps its colour: it is busy, not unavailable.
    val colors = ButtonDefaults.buttonColors(
        containerColor = container,
        contentColor = onContainer,
        disabledContainerColor = if (loading) container else scheme.onSurface.copy(alpha = 0.10f),
        disabledContentColor = if (loading) onContainer else scheme.onSurface.copy(alpha = 0.45f),
    )
    Button(
        onClick, sized, isEnabled,
        shape = MaterialTheme.shapes.medium,
        colors = colors,
        contentPadding = padding,
        interactionSource = interactionSource,
    ) { content() }
}

/** Dark, not light: white words on it reach 4.5:1 on every coloured field (6.7:1 on the green one). */
private val GLASS = Color.Black.copy(alpha = 0.18f)

/** On ink a darker tile could not be seen; white words on this one are still well above 4.5:1. */
private val GLASS_ON_INK = Color.White.copy(alpha = 0.14f)
private val INVERSE_INK = Color(0xFF0C1633)

@Composable
private fun ButtonContent(text: String, loading: Boolean, leadingIcon: ImageVector?) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
        when {
            loading -> CircularProgressIndicator(
                modifier = Modifier.size(Sizes.iconSm),
                strokeWidth = 2.dp,
                color = LocalContentColor.current,
            )
            leadingIcon != null -> Icon(leadingIcon, contentDescription = null, modifier = Modifier.size(Sizes.iconSm))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}

@Preview
@Composable
private fun HoButtonPreview() = HandoverTheme {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        HoButton("Hand over", {})
        HoButton("Submitting", {}, loading = true)
        HoButton("Cancel", {}, style = HoButtonStyle.Secondary)
        HoButton("Reject", {}, style = HoButtonStyle.Destructive)
    }
}
