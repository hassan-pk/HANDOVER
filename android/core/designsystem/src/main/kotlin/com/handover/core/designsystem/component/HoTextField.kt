package com.handover.core.designsystem.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.R
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.designsystem.theme.isLargeText

/**
 * Labelled text field backed by a [TextFieldState] (owned by the ViewModel or screen state holder):
 * a filled rounded block with the label above the value, and a cobalt outline while it has focus.
 * A non-null [error] marks the field invalid and replaces [supportingText].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HoTextField(
    state: TextFieldState,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    supportingText: String? = null,
    error: String? = null,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    lineLimits: TextFieldLineLimits = TextFieldLineLimits.SingleLine,
    inputTransformation: InputTransformation? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onKeyboardAction: KeyboardActionHandler? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    interactionSource: MutableInteractionSource? = null,
    onRaised: Boolean = false,
) {
    val interactions = interactionSource ?: remember { MutableInteractionSource() }
    BasicTextField(
        state = state,
        modifier = modifier.fieldLayout(error),
        enabled = enabled,
        readOnly = readOnly,
        inputTransformation = inputTransformation,
        textStyle = valueStyle(enabled),
        keyboardOptions = keyboardOptions,
        onKeyboardAction = onKeyboardAction,
        lineLimits = lineLimits,
        interactionSource = interactions,
        cursorBrush = cursor(error),
        decorator = fieldDecorator(
            state, label, enabled, lineLimits, interactions, placeholder, error ?: supportingText, error != null, leadingIcon, trailingIcon, onRaised,
        ),
    )
}

/**
 * Password field: obscured text, no copy, no suggestions. The eye at its end shows the password
 * until it is tapped again; pass [trailingIcon] and [textObfuscationMode] to control that yourself.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HoSecureTextField(
    state: TextFieldState,
    label: String,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    error: String? = null,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onKeyboardAction: KeyboardActionHandler? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    textObfuscationMode: TextObfuscationMode = TextObfuscationMode.RevealLastTyped,
) {
    val interactions = remember { MutableInteractionSource() }
    var revealed by rememberSaveable { mutableStateOf(false) }
    val eye: @Composable () -> Unit = trailingIcon ?: {
        IconButton(onClick = { revealed = !revealed }) {
            Icon(
                if (revealed) HoIcons.EyeOff else HoIcons.Eye,
                contentDescription = stringResource(if (revealed) R.string.ds_hide_password else R.string.ds_show_password),
                modifier = Modifier.size(22.dp),
            )
        }
    }
    BasicSecureTextField(
        state = state,
        modifier = modifier.fieldLayout(error),
        enabled = enabled,
        textObfuscationMode = if (trailingIcon == null && revealed) TextObfuscationMode.Visible else textObfuscationMode,
        textStyle = valueStyle(enabled),
        keyboardOptions = keyboardOptions,
        onKeyboardAction = onKeyboardAction,
        interactionSource = interactions,
        cursorBrush = cursor(error),
        decorator = fieldDecorator(
            state, label, enabled, TextFieldLineLimits.SingleLine, interactions, null, error ?: supportingText, error != null, null, eye,
        ),
    )
}

/**
 * Search over the content below it: a flat bar with a magnifier, lower than a form field and
 * without a floating label. [label] stands in the empty field ([placeholder] can replace it there)
 * and always names the field for a screen reader. A cross appears at the end to empty it, unless
 * [trailingIcon] takes its place.
 */
@Composable
fun HoSearchField(
    state: TextFieldState,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
    onKeyboardAction: KeyboardActionHandler? = null,
    leadingIcon: @Composable () -> Unit = { Icon(HoIcons.Search, contentDescription = null, modifier = Modifier.size(22.dp)) },
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val interactions = remember { MutableInteractionSource() }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    BasicTextField(
        state = state,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        textStyle = valueStyle(enabled),
        keyboardOptions = keyboardOptions,
        onKeyboardAction = onKeyboardAction,
        lineLimits = TextFieldLineLimits.SingleLine,
        interactionSource = interactions,
        cursorBrush = cursor(null),
        decorator = { innerTextField ->
            val isEmpty = state.text.isEmpty()
            Box(Modifier.heightIn(min = 56.dp), propagateMinConstraints = true) {
                Box(Modifier.matchParentSize(), propagateMinConstraints = true) { FieldContainer(interactions, isError = false) }
                Row(Modifier.padding(start = 18.dp, end = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                    CompositionLocalProvider(LocalContentColor provides quiet) {
                        leadingIcon()
                        Box(Modifier.weight(1f).padding(start = Spacing.md, top = Spacing.sm, end = Spacing.sm, bottom = Spacing.sm), contentAlignment = Alignment.CenterStart) {
                            // Stays in the tree while the field has text, so that the field keeps its name.
                            Text(
                                placeholder ?: label,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = if (isLargeText()) 2 else 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .drawWithContent { if (isEmpty) drawContent() }
                                    .clearAndSetSemantics { text = AnnotatedString(label) },
                            )
                            innerTextField()
                        }
                        when {
                            trailingIcon != null -> trailingIcon()
                            !isEmpty && enabled -> IconButton(onClick = { state.clearText() }) {
                                Icon(HoIcons.Close, contentDescription = stringResource(R.string.ds_clear_search), modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        },
    )
}

/** A field that shows [value] and cannot be typed in: the anchor of a dropdown, or fixed information. */
@Composable
fun HoValueField(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    enabled: Boolean = true,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val state = remember(value) { TextFieldState(value) }
    HoTextField(state, label, modifier, supportingText = supportingText, enabled = enabled, readOnly = true, trailingIcon = trailingIcon)
}

private fun Modifier.fieldLayout(message: String?): Modifier = this
    .then(if (message != null) Modifier.semantics { error(message) } else Modifier)
    .fillMaxWidth()
    .defaultMinSize(minHeight = 64.dp)

@Composable
private fun valueStyle(enabled: Boolean): TextStyle {
    val color = MaterialTheme.colorScheme.onSurface
    return MaterialTheme.typography.bodyLarge.copy(
        fontWeight = FontWeight(500),
        color = if (enabled) color else color.copy(alpha = 0.5f),
    )
}

@Composable
private fun cursor(error: String?) = SolidColor(if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)

@Composable
private fun fieldColors(): TextFieldColors {
    val scheme = MaterialTheme.colorScheme
    return TextFieldDefaults.colors(
        focusedLabelColor = scheme.onSurfaceVariant,
        unfocusedLabelColor = scheme.onSurfaceVariant,
        errorLabelColor = scheme.error,
        focusedPlaceholderColor = scheme.onSurfaceVariant,
        unfocusedPlaceholderColor = scheme.onSurfaceVariant,
        focusedLeadingIconColor = scheme.onSurfaceVariant,
        unfocusedLeadingIconColor = scheme.onSurfaceVariant,
        focusedTrailingIconColor = scheme.onSurface,
        unfocusedTrailingIconColor = scheme.onSurfaceVariant,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun fieldDecorator(
    state: TextFieldState,
    label: String,
    enabled: Boolean,
    lineLimits: TextFieldLineLimits,
    interactions: InteractionSource,
    placeholder: String?,
    supporting: String?,
    isError: Boolean,
    leadingIcon: (@Composable () -> Unit)?,
    trailingIcon: (@Composable () -> Unit)?,
    onRaised: Boolean = false,
): TextFieldDecorator = TextFieldDefaults.decorator(
    state = state,
    enabled = enabled,
    lineLimits = lineLimits,
    outputTransformation = null,
    interactionSource = interactions,
    label = { Text(label) },
    placeholder = placeholder?.let { { Text(it) } },
    leadingIcon = leadingIcon,
    trailingIcon = trailingIcon,
    supportingText = supporting?.let { { Text(it) } },
    isError = isError,
    colors = fieldColors(),
    contentPadding = PaddingValues(horizontal = 18.dp, vertical = Spacing.md),
    container = { FieldContainer(interactions, isError, onRaised) },
)

/** The filled block; its outline fades in with focus and turns red with an error. */
@Composable
private fun FieldContainer(interactions: InteractionSource, isError: Boolean, onRaised: Boolean = false) {
    val focused by interactions.collectIsFocusedAsState()
    val scheme = MaterialTheme.colorScheme
    val outline by animateColorAsState(
        when {
            isError -> scheme.error
            focused -> scheme.primary
            else -> Color.Transparent
        },
        HandoverTheme.motion.gentle(),
        label = "field-outline",
    )
    Box(
        Modifier
            .background(if (onRaised) scheme.surfaceContainerHighest else scheme.surfaceVariant, MaterialTheme.shapes.medium)
            .border(2.dp, outline, MaterialTheme.shapes.medium),
    )
}
