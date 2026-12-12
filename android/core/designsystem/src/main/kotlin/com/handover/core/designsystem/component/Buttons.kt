package com.handover.core.designsystem.component

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.motion.pressScale
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Sizes
import com.handover.core.designsystem.theme.Spacing

enum class HoButtonStyle { Primary, Secondary, Text, Destructive }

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
) {
    // Press feedback: a subtle spring scale, observed from the button's own interactions.
    val interactionSource = remember { MutableInteractionSource() }
    val sized = modifier
        .pressScale(interactionSource)
        .heightIn(min = Sizes.buttonHeight)
        .then(if (fullWidth) Modifier.fillMaxWidth() else Modifier)
        .semantics { if (loading) stateDescription = "Loading" }
    val isEnabled = enabled && !loading
    val padding = PaddingValues(horizontal = Spacing.xl, vertical = Spacing.md)
    val content: @Composable () -> Unit = { ButtonContent(text, loading, leadingIcon) }

    when (style) {
        HoButtonStyle.Primary -> Button(onClick, sized, isEnabled, contentPadding = padding, interactionSource = interactionSource) { content() }
        HoButtonStyle.Destructive -> Button(
            onClick, sized, isEnabled,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
            ),
            contentPadding = padding,
            interactionSource = interactionSource,
        ) { content() }
        HoButtonStyle.Secondary -> OutlinedButton(onClick, sized, isEnabled, contentPadding = padding, interactionSource = interactionSource) { content() }
        HoButtonStyle.Text -> TextButton(onClick, sized, isEnabled, contentPadding = padding, interactionSource = interactionSource) { content() }
    }
}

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
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

@Preview
@Composable
private fun HoButtonPreview() = HandoverTheme {
    androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        HoButton("Hand over", {})
        HoButton("Submitting", {}, loading = true)
        HoButton("Cancel", {}, style = HoButtonStyle.Secondary)
        HoButton("Reject", {}, style = HoButtonStyle.Destructive)
    }
}
