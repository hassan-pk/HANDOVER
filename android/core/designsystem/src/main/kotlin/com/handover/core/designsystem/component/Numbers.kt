package com.handover.core.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import com.handover.core.designsystem.theme.HandoverTheme
import kotlin.math.roundToInt

/**
 * A number that counts up to [value] the first time it is shown and rolls to the new one when it
 * changes. Accessibility services only ever hear the real value, never the numbers on the way.
 */
@Composable
fun CountUpText(value: Int, style: TextStyle, modifier: Modifier = Modifier, color: Color = LocalContentColor.current) {
    val motion = HandoverTheme.motion
    var shown by rememberSaveable { mutableIntStateOf(0) }
    val counter = remember { Animatable(if (motion.reduced) value.toFloat() else shown.toFloat()) }
    LaunchedEffect(value, motion) {
        shown = value
        counter.animateTo(value.toFloat(), motion.unroll())
    }
    Text(
        counter.value.roundToInt().toString(),
        style = style,
        color = color,
        maxLines = 1,
        modifier = modifier.clearAndSetSemantics { text = AnnotatedString(value.toString()) },
    )
}
